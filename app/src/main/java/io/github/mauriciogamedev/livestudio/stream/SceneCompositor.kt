package io.github.mauriciogamedev.livestudio.stream

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Typeface
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Surface
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.github.mauriciogamedev.livestudio.data.LayerKind
import io.github.mauriciogamedev.livestudio.data.Scene
import io.github.mauriciogamedev.livestudio.data.SceneLayer
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Builds the outgoing video independently from the Live Studio activity.
 *
 * MediaProjection is routed to an ImageReader. Those frames are drawn only in
 * the selected CAPTURE rectangle. The completed scene is then rendered into
 * RootEncoder's NoVideoSource SurfaceTexture, so the editor UI is never used
 * as the encoder's source.
 */
class SceneCompositor(
    private val context: Context,
    private val projection: MediaProjection,
    private val encoderTexture: android.graphics.SurfaceTexture,
    private val scene: Scene,
    private val config: StreamConfig,
    private val editorCanvasWidthPx: Int,
    private val editorCanvasHeightPx: Int,
    private val initialPrivacyImageUri: String?
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var renderThread: HandlerThread? = null
    private var renderHandler: Handler? = null
    private var outputSurface: Surface? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    @Volatile private var running = false
    @Volatile private var privacyScreenEnabled = false
    private var privacyImageUri: String? = initialPrivacyImageUri
    private var privacyImageBitmap: Bitmap? = null

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val capturePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val staticBitmaps = mutableMapOf<String, Bitmap>()
    private val captureLock = Any()
    private var captureBitmap: Bitmap? = null
    private val webLock = Any()
    private val webSources = mutableMapOf<String, WebSource>()
    private val captureBytes = ByteArray(CAPTURE_WIDTH * CAPTURE_HEIGHT * 4)
    private val renderLock = Any()
    @Volatile private var rendererFps = 0
    @Volatile private var lastRenderDurationMs = 0L
    @Volatile private var missedFrameDeadlines = 0L
    private var nextFrameUptimeMs = 0L
    private var renderWindowStartedAtMs = 0L
    private var renderWindowFrameCount = 0

    data class RendererStats(
        val fps: Int,
        val lastFrameDurationMs: Long,
        val missedFrameDeadlines: Long
    )

    fun getRendererStats(): RendererStats = RendererStats(
        fps = rendererFps,
        lastFrameDurationMs = lastRenderDurationMs,
        missedFrameDeadlines = missedFrameDeadlines
    )

    private data class WebSource(
        val layer: SceneLayer,
        val view: WebView,
        val bitmap: Bitmap,
        val bitmapCanvas: Canvas
    )

    private val renderRunnable = object : Runnable {
        override fun run() {
            if (!running) return

            val frameStartedAtMs = SystemClock.uptimeMillis()
            renderFrame()
            val frameFinishedAtMs = SystemClock.uptimeMillis()
            lastRenderDurationMs = (frameFinishedAtMs - frameStartedAtMs).coerceAtLeast(0L)
            updateRendererFps(frameFinishedAtMs)

            // Use an absolute 30 FPS timeline. Waiting 33 ms after each render adds
            // render time to every interval and silently reduces output FPS under load.
            if (nextFrameUptimeMs == 0L) nextFrameUptimeMs = frameStartedAtMs
            nextFrameUptimeMs += FRAME_INTERVAL_MS
            if (nextFrameUptimeMs <= frameFinishedAtMs) {
                val missed = ((frameFinishedAtMs - nextFrameUptimeMs) / FRAME_INTERVAL_MS) + 1L
                missedFrameDeadlines += missed
                nextFrameUptimeMs += missed * FRAME_INTERVAL_MS
            }
            renderHandler?.postAtTime(this, nextFrameUptimeMs)
        }
    }

    private fun updateRendererFps(frameFinishedAtMs: Long) {
        if (renderWindowStartedAtMs == 0L) renderWindowStartedAtMs = frameFinishedAtMs
        renderWindowFrameCount++
        val elapsed = frameFinishedAtMs - renderWindowStartedAtMs
        if (elapsed >= 1_000L) {
            rendererFps = (renderWindowFrameCount * 1_000f / elapsed).roundToInt()
            renderWindowFrameCount = 0
            renderWindowStartedAtMs = frameFinishedAtMs
        }
    }

    private val webRefreshRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            refreshWebSnapshots()
            mainHandler.postDelayed(this, WEB_REFRESH_INTERVAL_MS)
        }
    }

    /** Load or clear a user-selected privacy image without restarting RTMP. */
    fun setPrivacyImageUri(uri: String?) {
        privacyImageUri = uri
        renderHandler?.post {
            if (!running) return@post
            synchronized(renderLock) {
                if (!running) return@synchronized
                val replacement = uri?.let(::decodeImage)
                val previous = privacyImageBitmap
                privacyImageBitmap = replacement
                if (previous !== replacement && previous != null && !previous.isRecycled) previous.recycle()
                if (privacyScreenEnabled) renderFrame()
            }
        }
    }

    /** Immediately replaces the outgoing scene with a neutral privacy slate. */
    fun setPrivacyScreenEnabled(enabled: Boolean) {
        privacyScreenEnabled = enabled
        renderHandler?.post {
            if (running) renderFrame()
        }
    }

    fun start() {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "SceneCompositor.start must be called from the main thread."
        }
        check(!running) { "SceneCompositor is already running." }

        encoderTexture.setDefaultBufferSize(config.width, config.height)
        outputSurface = Surface(encoderTexture)

        prepareStaticSources()
        prepareWebSources()
        privacyImageBitmap = privacyImageUri?.let(::decodeImage)

        renderThread = HandlerThread("LiveStudioSceneRenderer").also { it.start() }
        renderHandler = Handler(renderThread!!.looper)

        val captureLayer = scene.layers.firstOrNull {
            it.visible && it.kind == LayerKind.CAPTURE
        }
        if (captureLayer != null) {
            val reader = ImageReader.newInstance(
                CAPTURE_WIDTH,
                CAPTURE_HEIGHT,
                PixelFormat.RGBA_8888,
                3
            )
            imageReader = reader
            reader.setOnImageAvailableListener({ source -> copyLatestCaptureFrame(source) }, renderHandler)

            virtualDisplay = projection.createVirtualDisplay(
                "LiveStudioGameCapture",
                CAPTURE_WIDTH,
                CAPTURE_HEIGHT,
                context.resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                renderHandler
            ) ?: throw IllegalStateException("Não foi possível iniciar a captura da fonte de jogo.")
        }

        rendererFps = 0
        lastRenderDurationMs = 0L
        missedFrameDeadlines = 0L
        nextFrameUptimeMs = 0L
        renderWindowStartedAtMs = 0L
        renderWindowFrameCount = 0
        running = true
        mainHandler.post(webRefreshRunnable)
        renderHandler?.post(renderRunnable)
    }

    private fun prepareStaticSources() {
        scene.layers.filter { it.visible }.forEach { layer ->
            when (layer.kind) {
                LayerKind.IMAGE -> decodeImage(layer.content)?.let { staticBitmaps[layer.id] = it }
                LayerKind.QR -> createQrBitmap(layer.content)?.let { staticBitmaps[layer.id] = it }
                else -> Unit
            }
        }
    }

    private fun decodeImage(value: String): Bitmap? {
        return runCatching {
            val uri = Uri.parse(value)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            val maxDimension = 2048
            var sampleSize = 1
            while (
                bounds.outWidth / sampleSize > maxDimension ||
                bounds.outHeight / sampleSize > maxDimension
            ) {
                sampleSize *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            }
        }.getOrNull()
    }

    private fun createQrBitmap(value: String): Bitmap? {
        if (value.isBlank()) return null
        return runCatching {
            val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 512, 512)
            Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888).apply {
                for (x in 0 until matrix.width) {
                    for (y in 0 until matrix.height) {
                        setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
                    }
                }
            }
        }.getOrNull()
    }

    private fun prepareWebSources() {
        // Match the exact pixel viewport used by ScenePreviewView. Rendering the
        // stream WebView at only 720x1280 made its CSS viewport smaller than the
        // editor's, so fixed-size web content looked over-zoomed on the live.
        val designWidth = if (scene.portrait) 720 else 1280
        val designHeight = if (scene.portrait) 1280 else 720
        val viewportWidth = editorCanvasWidthPx.takeIf { it > 0 } ?: designWidth
        val viewportHeight = editorCanvasHeightPx.takeIf { it > 0 } ?: designHeight

        scene.layers.filter {
            it.visible && (it.kind == LayerKind.WEB || it.kind == LayerKind.CHAT) && it.content.isNotBlank()
        }.forEach { layer ->
            val width = (viewportWidth * layer.width).roundToInt().coerceIn(64, viewportWidth.coerceAtLeast(64))
            val height = (viewportHeight * layer.height).roundToInt().coerceIn(48, viewportHeight.coerceAtLeast(48))
            val view = WebView(context).apply {
                setBackgroundColor(Color.TRANSPARENT)
                setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.setSupportZoom(true)
                setInitialScale((layer.contentZoom.coerceIn(0.5f, 3f) * 100f).roundToInt())
                webViewClient = WebViewClient()
                webChromeClient = WebChromeClient()
                measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
                )
                layout(0, 0, width, height)
                loadUrl(normalizeUrl(layer.content.trim()))
            }
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            webSources[layer.id] = WebSource(layer, view, bitmap, Canvas(bitmap))
        }
    }

    private fun normalizeUrl(value: String): String =
        if (value.startsWith("https://", true) || value.startsWith("http://", true)) value
        else "https://$value"

    private fun refreshWebSnapshots() {
        webSources.values.forEach { source ->
            if (source.bitmap.isRecycled) return@forEach
            runCatching {
                synchronized(webLock) {
                    source.bitmapCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                    source.view.draw(source.bitmapCanvas)
                }
            }
        }
    }

    private fun copyLatestCaptureFrame(reader: ImageReader) {
        synchronized(renderLock) {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        try {
            val plane = image.planes.firstOrNull() ?: return
            val pixelStride = plane.pixelStride
            if (pixelStride < 4) return
            val rowBytes = image.width * 4
            val bytes = captureBytes
            val source = plane.buffer.duplicate()
            for (row in 0 until image.height) {
                val sourceOffset = row * plane.rowStride
                if (sourceOffset + rowBytes > source.limit()) break
                source.position(sourceOffset)
                source.get(bytes, row * rowBytes, rowBytes)
            }
            synchronized(captureLock) {
                val bitmap = captureBitmap?.takeIf {
                    !it.isRecycled && it.width == image.width && it.height == image.height
                } ?: Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888).also {
                    captureBitmap?.let { old -> if (!old.isRecycled) old.recycle() }
                    captureBitmap = it
                }
                bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
            }
        } catch (_: Exception) {
            // A single dropped capture frame must not terminate the outgoing scene renderer.
        } finally {
            image.close()
        }
        }
    }

    private fun renderFrame() {
        synchronized(renderLock) {
            val surface = outputSurface ?: return
            val canvas = try {
                surface.lockCanvas(null)
            } catch (_: Exception) {
                return
            }
            try {
                val outputWidth = canvas.width.toFloat()
                val outputHeight = canvas.height.toFloat()
                if (privacyScreenEnabled) {
                    drawPrivacyScreen(canvas, outputWidth, outputHeight)
                } else {
                    canvas.drawColor(Color.BLACK)
                    val designWidth = if (scene.portrait) 720f else 1280f
                    val designHeight = if (scene.portrait) 1280f else 720f
                    val sceneAspect = designWidth / designHeight
                    val outputAspect = outputWidth / outputHeight
                    val sceneRenderWidth = if (sceneAspect > outputAspect) outputWidth else outputHeight * sceneAspect
                    val sceneRenderHeight = if (sceneAspect > outputAspect) outputWidth / sceneAspect else outputHeight
                    val offsetX = (outputWidth - sceneRenderWidth) / 2f
                    val offsetY = (outputHeight - sceneRenderHeight) / 2f
                    canvas.save()
                    canvas.translate(offsetX, offsetY)
                    canvas.scale(sceneRenderWidth / designWidth, sceneRenderHeight / designHeight)
                    scene.layers.filter { it.visible }.forEach { layer ->
                        val destination = layerRect(layer, designWidth, designHeight)
                        when (layer.kind) {
                            LayerKind.IMAGE -> staticBitmaps[layer.id]?.let {
                                drawImage(canvas, it, destination, layer.fillsCanvas)
                            }
                            LayerKind.CAPTURE -> drawCapture(canvas, destination)
                            LayerKind.TEXT -> drawText(canvas, layer, destination)
                            LayerKind.QR -> staticBitmaps[layer.id]?.let {
                                drawImage(canvas, it, destination, centerCrop = false)
                            }
                            LayerKind.WEB, LayerKind.CHAT -> drawWeb(canvas, layer, destination)
                        }
                    }
                    canvas.restore()
                }
            } catch (_: Exception) {
                // Keep the encoder alive if one layer has invalid content or dimensions.
            } finally {
                runCatching { surface.unlockCanvasAndPost(canvas) }
            }
        }
    }

    private fun drawPrivacyScreen(canvas: Canvas, width: Float, height: Float) {
        canvas.drawColor(Color.rgb(8, 13, 21))
        val customImage = privacyImageBitmap
        if (customImage != null && !customImage.isRecycled) {
            // Preserve the complete selected image. A landscape banner is letterboxed,
            // not cropped or stretched to fill the portrait live canvas.
            drawImage(canvas, customImage, RectF(0f, 0f, width, height), centerCrop = false)
            return
        }
        val centerX = width / 2f
        val centerY = height / 2f
        val unit = min(width / 720f, height / 1280f)
        val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(19, 29, 43) }
        val brand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(112, 225, 181)
            textAlign = Paint.Align.CENTER
            textSize = 18f * unit
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = 34f * unit
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val subtitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(165, 179, 197)
            textAlign = Paint.Align.CENTER
            textSize = 18f * unit
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val cardBounds = RectF(
            width * 0.09f,
            centerY - 112f * unit,
            width * 0.91f,
            centerY + 112f * unit
        )
        canvas.drawRoundRect(cardBounds, 22f * unit, 22f * unit, card)
        canvas.drawText("LIVE STUDIO", centerX, centerY - 58f * unit, brand)
        canvas.drawText("TELA SEGURA ATIVA", centerX, centerY + 8f * unit, title)
        canvas.drawText("Seu conteúdo está oculto", centerX, centerY + 56f * unit, subtitle)
    }

    private fun layerRect(layer: SceneLayer, designWidth: Float, designHeight: Float): RectF {
        val width = designWidth * layer.width.coerceIn(0.05f, 1f)
        val height = designHeight * layer.height.coerceIn(0.05f, 1f)
        val centerX = designWidth * layer.centerX.coerceIn(0f, 1f)
        val centerY = designHeight * layer.centerY.coerceIn(0f, 1f)
        return RectF(
            (centerX - width / 2f).coerceAtLeast(0f),
            (centerY - height / 2f).coerceAtLeast(0f),
            (centerX + width / 2f).coerceAtMost(designWidth),
            (centerY + height / 2f).coerceAtMost(designHeight)
        )
    }

    private fun drawCapture(canvas: Canvas, destination: RectF) {
        val hasFrame = synchronized(captureLock) {
            val bitmap = captureBitmap
            if (bitmap != null && !bitmap.isRecycled) {
                canvas.drawBitmap(bitmap, null, destination, capturePaint)
                true
            } else false
        }
        if (!hasFrame) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(26, 35, 48) }
            canvas.drawRect(destination, paint)
            drawCenteredLabel(canvas, "AGUARDANDO CAPTURA DO JOGO", destination)
        }
    }

    private fun drawText(canvas: Canvas, layer: SceneLayer, destination: RectF) {
        val value = layer.content.ifBlank { layer.name }.trim()
        if (value.isBlank()) return
        val textWidth = max(1, destination.width().roundToInt() - 24)
        textPaint.textSize = min(48f, max(18f, destination.height() * 0.22f))
        val layout = StaticLayout.Builder.obtain(value, 0, value.length, textPaint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()
        canvas.save()
        canvas.clipRect(destination)
        canvas.translate(
            destination.centerX() - textWidth / 2f,
            destination.centerY() - layout.height / 2f
        )
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawCenteredLabel(canvas: Canvas, value: String, destination: RectF) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = min(26f, max(14f, destination.height() * 0.08f))
            typeface = Typeface.DEFAULT_BOLD
        }
        canvas.drawText(value, destination.centerX(), destination.centerY(), paint)
    }

    private fun drawWeb(canvas: Canvas, layer: SceneLayer, destination: RectF) {
        synchronized(webLock) {
            val source = webSources[layer.id] ?: return
            if (!source.bitmap.isRecycled) {
                canvas.drawBitmap(source.bitmap, null, destination, bitmapPaint)
            }
        }
    }

    private fun drawImage(canvas: Canvas, bitmap: Bitmap, destination: RectF, centerCrop: Boolean) {
        if (bitmap.isRecycled || destination.width() <= 0f || destination.height() <= 0f) return
        if (!centerCrop) {
            val scale = min(destination.width() / bitmap.width, destination.height() / bitmap.height)
            val width = bitmap.width * scale
            val height = bitmap.height * scale
            val fitted = RectF(
                destination.centerX() - width / 2f,
                destination.centerY() - height / 2f,
                destination.centerX() + width / 2f,
                destination.centerY() + height / 2f
            )
            canvas.drawBitmap(bitmap, null, fitted, bitmapPaint)
            return
        }

        val sourceRatio = bitmap.width.toFloat() / bitmap.height
        val destinationRatio = destination.width() / destination.height()
        val source = if (sourceRatio > destinationRatio) {
            val cropWidth = (bitmap.height * destinationRatio).roundToInt()
            val left = (bitmap.width - cropWidth) / 2
            android.graphics.Rect(left, 0, left + cropWidth, bitmap.height)
        } else {
            val cropHeight = (bitmap.width / destinationRatio).roundToInt()
            val top = (bitmap.height - cropHeight) / 2
            android.graphics.Rect(0, top, bitmap.width, top + cropHeight)
        }
        canvas.drawBitmap(bitmap, source, destination, bitmapPaint)
    }

    fun release() {
        running = false
        mainHandler.removeCallbacks(webRefreshRunnable)
        renderHandler?.removeCallbacks(renderRunnable)

        synchronized(renderLock) {
            virtualDisplay?.release()
            virtualDisplay = null
            imageReader?.setOnImageAvailableListener(null, null)
            runCatching { imageReader?.close() }
            imageReader = null

            runCatching { outputSurface?.release() }
            outputSurface = null
            privacyImageBitmap?.let { if (!it.isRecycled) it.recycle() }
            privacyImageBitmap = null

            synchronized(captureLock) {
                captureBitmap?.let { if (!it.isRecycled) it.recycle() }
                captureBitmap = null
            }
            staticBitmaps.values.forEach { bitmap ->
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            staticBitmaps.clear()
        }

        mainHandler.post {
            synchronized(webLock) {
                webSources.values.forEach { source ->
                    runCatching {
                        source.view.stopLoading()
                        source.view.loadUrl("about:blank")
                        source.view.removeAllViews()
                        source.view.destroy()
                    }
                    if (!source.bitmap.isRecycled) source.bitmap.recycle()
                }
                webSources.clear()
            }
        }

        renderThread?.quitSafely()
        renderThread = null
        renderHandler = null
    }

    companion object {
        private const val CAPTURE_WIDTH = 1280
        private const val CAPTURE_HEIGHT = 720
        private const val FRAME_INTERVAL_MS = 33L
        private const val WEB_REFRESH_INTERVAL_MS = 400L
    }
}
