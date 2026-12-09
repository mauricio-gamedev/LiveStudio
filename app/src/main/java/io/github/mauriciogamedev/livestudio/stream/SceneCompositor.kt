package io.github.mauriciogamedev.livestudio.stream

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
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
    private val capturePlaceholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(26, 35, 48)
    }
    private val centeredLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val privacyCardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(19, 29, 43) }
    private val privacyBrandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(112, 225, 181)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val privacyTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    private val privacySubtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(165, 179, 197)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val designWidth = if (scene.portrait) 720f else 1280f
    private val designHeight = if (scene.portrait) 1280f else 720f
    private val visibleLayers = scene.layers.filter { it.visible }
    private val layerDestinations = visibleLayers.associate {
        it.id to layerRect(it, designWidth, designHeight)
    }
    private val staticBitmaps = mutableMapOf<String, Bitmap>()
    private val imageDestinations = mutableMapOf<String, RectF>()
    private val imageSourceRects = mutableMapOf<String, Rect>()
    private val textSources = mutableMapOf<String, TextSource>()
    private val captureLock = Any()
    private var captureBitmap: Bitmap? = null
    private val webLock = Any()
    private val webSources = mutableMapOf<String, WebSource>()
    private val captureBytes = ByteArray(CAPTURE_WIDTH * CAPTURE_HEIGHT * 4)
    private val capturePixelBuffer = ByteBuffer.wrap(captureBytes)
    private var lastCaptureCopyUptimeMs = 0L
    private val privacyCanvasBounds = RectF(0f, 0f, config.width.toFloat(), config.height.toFloat())
    private var privacyImageDestination: RectF? = null
    private val privacyCardBounds = RectF()
    private val renderLock = Any()
    @Volatile private var rendererFps = 0
    @Volatile private var lastRenderDurationMs = 0L
    @Volatile private var missedFrameDeadlines = 0L
    private var frameTimelineStartUptimeMs = 0L
    private var nextFrameIndex = 0L
    private var lastCaptureCopyUptimeNs = 0L
    private val captureCopyIntervalNanos = 1_000_000_000L / config.framesPerSecond.coerceAtLeast(1)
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

    private data class TextSource(
        val layout: StaticLayout,
        val textWidth: Int
    )

    private val renderRunnable = object : Runnable {
        override fun run() {
            if (!running) return

            val frameStartedAtMs = SystemClock.uptimeMillis()
            renderFrame()
            val frameFinishedAtMs = SystemClock.uptimeMillis()
            lastRenderDurationMs = (frameFinishedAtMs - frameStartedAtMs).coerceAtLeast(0L)
            updateRendererFps(frameFinishedAtMs)

            // Keep an absolute frame timeline. Integer-millisecond deadlines are
            // distributed from the rational FPS clock (1000/fps), so 60 FPS alternates
            // 16/17 ms intervals instead of drifting at a fixed rounded interval.
            if (frameTimelineStartUptimeMs == 0L) {
                frameTimelineStartUptimeMs = frameStartedAtMs
                nextFrameIndex = 1L
            } else {
                nextFrameIndex++
            }
            var nextDeadline = frameTimelineStartUptimeMs +
                (nextFrameIndex * 1_000L / config.framesPerSecond)
            if (nextDeadline <= frameFinishedAtMs) {
                val earliestFutureIndex =
                    ((frameFinishedAtMs - frameTimelineStartUptimeMs) * config.framesPerSecond / 1_000L) + 1L
                missedFrameDeadlines += (earliestFutureIndex - nextFrameIndex).coerceAtLeast(0L)
                nextFrameIndex = earliestFutureIndex
                nextDeadline = frameTimelineStartUptimeMs +
                    (nextFrameIndex * 1_000L / config.framesPerSecond)
            }
            renderHandler?.postAtTime(this, nextDeadline)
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
                privacyImageDestination = replacement?.let { fitRect(it, privacyCanvasBounds) }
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
        privacyImageDestination = privacyImageBitmap?.let { fitRect(it, privacyCanvasBounds) }

        renderThread = HandlerThread("LiveStudioSceneRenderer").also { it.start() }
        renderHandler = Handler(renderThread!!.looper)

        val captureLayer = scene.layers.firstOrNull {
            it.visible && it.kind == LayerKind.CAPTURE
        }
        if (captureLayer != null) {
            // Two buffers are sufficient for acquireLatestImage and avoid retaining
            // a third full-resolution RGBA frame while the renderer is busy.
            val reader = ImageReader.newInstance(
                CAPTURE_WIDTH,
                CAPTURE_HEIGHT,
                PixelFormat.RGBA_8888,
                2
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
        frameTimelineStartUptimeMs = 0L
        nextFrameIndex = 0L
        renderWindowStartedAtMs = 0L
        renderWindowFrameCount = 0
        lastCaptureCopyUptimeNs = 0L
        running = true
        mainHandler.post(webRefreshRunnable)
        renderHandler?.post(renderRunnable)
    }

    private fun prepareStaticSources() {
        visibleLayers.forEach { layer ->
            val destination = layerDestinations[layer.id] ?: return@forEach
            when (layer.kind) {
                LayerKind.IMAGE -> decodeImage(layer.content)?.let { bitmap ->
                    staticBitmaps[layer.id] = bitmap
                    if (layer.fillsCanvas) {
                        imageDestinations[layer.id] = destination
                        imageSourceRects[layer.id] = centerCropSourceRect(bitmap, destination)
                    } else {
                        imageDestinations[layer.id] = fitRect(bitmap, destination)
                    }
                }
                LayerKind.QR -> createQrBitmap(layer.content)?.let { bitmap ->
                    staticBitmaps[layer.id] = bitmap
                    imageDestinations[layer.id] = fitRect(bitmap, destination)
                }
                LayerKind.TEXT -> {
                    val value = layer.content.ifBlank { layer.name }.trim()
                    if (value.isNotBlank()) {
                        val textWidth = max(1, destination.width().roundToInt() - 24)
                        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.WHITE
                            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                            textAlign = Paint.Align.CENTER
                            textSize = min(48f, max(18f, destination.height() * 0.22f))
                        }
                        val layout = StaticLayout.Builder.obtain(value, 0, value.length, paint, textWidth)
                            .setAlignment(Layout.Alignment.ALIGN_CENTER)
                            .setIncludePad(false)
                            .build()
                        textSources[layer.id] = TextSource(layout, textWidth)
                    }
                }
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

        visibleLayers.filter {
            (it.kind == LayerKind.WEB || it.kind == LayerKind.CHAT) && it.content.isNotBlank()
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
            // The screen may produce 60 Hz frames, but the RTMP encoder consumes 30 Hz.
            // Always acquire/close the latest image to drain ImageReader, then copy at
            // most one frame per output interval instead of doing twice the memory work.
            val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
            try {
                val now = SystemClock.elapsedRealtimeNanos()
                if (lastCaptureCopyUptimeNs != 0L &&
                    now - lastCaptureCopyUptimeNs < captureCopyIntervalNanos
                ) return

                val plane = image.planes.firstOrNull() ?: return
                if (plane.pixelStride < 4) return
                val rowBytes = image.width * 4
                val source = plane.buffer.duplicate()
                var copiedRows = 0
                for (row in 0 until image.height) {
                    val sourceOffset = row * plane.rowStride
                    if (sourceOffset + rowBytes > source.limit()) break
                    source.position(sourceOffset)
                    source.get(captureBytes, row * rowBytes, rowBytes)
                    copiedRows++
                }
                // Do not publish a partially copied frame with stale rows from the prior one.
                if (copiedRows != image.height) return

                synchronized(captureLock) {
                    val bitmap = captureBitmap?.takeIf {
                        !it.isRecycled && it.width == image.width && it.height == image.height
                    } ?: Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888).also {
                        captureBitmap?.let { old -> if (!old.isRecycled) old.recycle() }
                        captureBitmap = it
                    }
                    capturePixelBuffer.position(0)
                    bitmap.copyPixelsFromBuffer(capturePixelBuffer)
                }
                lastCaptureCopyUptimeNs = now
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
                    val sceneAspect = designWidth / designHeight
                    val outputAspect = outputWidth / outputHeight
                    val sceneRenderWidth = if (sceneAspect > outputAspect) outputWidth else outputHeight * sceneAspect
                    val sceneRenderHeight = if (sceneAspect > outputAspect) outputWidth / sceneAspect else outputHeight
                    val offsetX = (outputWidth - sceneRenderWidth) / 2f
                    val offsetY = (outputHeight - sceneRenderHeight) / 2f
                    canvas.save()
                    canvas.translate(offsetX, offsetY)
                    canvas.scale(sceneRenderWidth / designWidth, sceneRenderHeight / designHeight)
                    visibleLayers.forEach { layer ->
                        val destination = layerDestinations[layer.id] ?: return@forEach
                        when (layer.kind) {
                            LayerKind.IMAGE, LayerKind.QR -> drawCachedImage(canvas, layer)
                            LayerKind.CAPTURE -> drawCapture(canvas, destination)
                            LayerKind.TEXT -> drawText(canvas, layer, destination)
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
        val imageDestination = privacyImageDestination
        if (customImage != null && !customImage.isRecycled && imageDestination != null) {
            // Preserve the complete selected image. Its FIT_CENTER bounds are calculated
            // once when the image changes, not allocated again on every output frame.
            canvas.drawBitmap(customImage, null, imageDestination, bitmapPaint)
            return
        }
        val centerX = width / 2f
        val centerY = height / 2f
        val unit = min(width / 720f, height / 1280f)
        privacyBrandPaint.textSize = 18f * unit
        privacyTitlePaint.textSize = 34f * unit
        privacySubtitlePaint.textSize = 18f * unit
        privacyCardBounds.set(
            width * 0.09f,
            centerY - 112f * unit,
            width * 0.91f,
            centerY + 112f * unit
        )
        canvas.drawRoundRect(privacyCardBounds, 22f * unit, 22f * unit, privacyCardPaint)
        canvas.drawText("LIVE STUDIO", centerX, centerY - 58f * unit, privacyBrandPaint)
        canvas.drawText("TELA SEGURA ATIVA", centerX, centerY + 8f * unit, privacyTitlePaint)
        canvas.drawText("Seu conteúdo está oculto", centerX, centerY + 56f * unit, privacySubtitlePaint)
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
            canvas.drawRect(destination, capturePlaceholderPaint)
            drawCenteredLabel(canvas, "AGUARDANDO CAPTURA DO JOGO", destination)
        }
    }

    private fun drawText(canvas: Canvas, layer: SceneLayer, destination: RectF) {
        val source = textSources[layer.id] ?: return
        canvas.save()
        canvas.clipRect(destination)
        canvas.translate(
            destination.centerX() - source.textWidth / 2f,
            destination.centerY() - source.layout.height / 2f
        )
        source.layout.draw(canvas)
        canvas.restore()
    }

    private fun drawCenteredLabel(canvas: Canvas, value: String, destination: RectF) {
        centeredLabelPaint.textSize = min(26f, max(14f, destination.height() * 0.08f))
        canvas.drawText(value, destination.centerX(), destination.centerY(), centeredLabelPaint)
    }

    private fun drawCachedImage(canvas: Canvas, layer: SceneLayer) {
        val bitmap = staticBitmaps[layer.id] ?: return
        val destination = imageDestinations[layer.id] ?: return
        canvas.drawBitmap(bitmap, imageSourceRects[layer.id], destination, bitmapPaint)
    }

    private fun drawWeb(canvas: Canvas, layer: SceneLayer, destination: RectF) {
        synchronized(webLock) {
            val source = webSources[layer.id] ?: return
            if (!source.bitmap.isRecycled) {
                canvas.drawBitmap(source.bitmap, null, destination, bitmapPaint)
            }
        }
    }

    private fun fitRect(bitmap: Bitmap, destination: RectF): RectF {
        val scale = min(
            destination.width() / bitmap.width,
            destination.height() / bitmap.height
        )
        val width = bitmap.width * scale
        val height = bitmap.height * scale
        return RectF(
            destination.centerX() - width / 2f,
            destination.centerY() - height / 2f,
            destination.centerX() + width / 2f,
            destination.centerY() + height / 2f
        )
    }

    private fun centerCropSourceRect(bitmap: Bitmap, destination: RectF): Rect {
        val sourceRatio = bitmap.width.toFloat() / bitmap.height
        val destinationRatio = destination.width() / destination.height()
        return if (sourceRatio > destinationRatio) {
            val cropWidth = (bitmap.height * destinationRatio).roundToInt().coerceIn(1, bitmap.width)
            val left = (bitmap.width - cropWidth) / 2
            Rect(left, 0, left + cropWidth, bitmap.height)
        } else {
            val cropHeight = (bitmap.width / destinationRatio).roundToInt().coerceIn(1, bitmap.height)
            val top = (bitmap.height - cropHeight) / 2
            Rect(0, top, bitmap.width, top + cropHeight)
        }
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
            imageDestinations.clear()
            imageSourceRects.clear()
            textSources.clear()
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
        private const val WEB_REFRESH_INTERVAL_MS = 400L
    }
}
