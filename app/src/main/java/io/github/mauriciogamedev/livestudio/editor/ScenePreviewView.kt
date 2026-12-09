package io.github.mauriciogamedev.livestudio.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.github.mauriciogamedev.livestudio.data.LayerKind
import io.github.mauriciogamedev.livestudio.data.Scene
import io.github.mauriciogamedev.livestudio.data.SceneLayer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Preview canvas for one scene. The overlay above each source owns editor
 * gestures so a WebView cannot consume drag and resize events.
 */
class ScenePreviewView(context: Context) : FrameLayout(context) {
    var onLayerSelected: ((String) -> Unit)? = null
    var onLayerChanged: (() -> Unit)? = null

    private var scene: Scene? = null
    private var selectedLayerId: String? = null
    private val layerContainers = linkedMapOf<String, LayerContainer>()

    init {
        setBackgroundColor(Color.rgb(16, 22, 32))
        clipChildren = true
        clipToPadding = true
    }

    fun setScene(newScene: Scene, selectedId: String?) {
        scene = newScene
        selectedLayerId = selectedId
        renderLayers()
    }

    fun setSelectedLayer(selectedId: String?) {
        selectedLayerId = selectedId
        layerContainers.forEach { (id, container) ->
            container.interactionOverlay.setSelection(id == selectedId, container.isLocked)
        }
    }

    /** Changes only the page content zoom; the layer's canvas bounds remain unchanged. */
    fun setLayerContentZoom(layerId: String, requestedZoom: Float): Float? {
        val layer = scene?.layers?.firstOrNull { it.id == layerId } ?: return null
        if (layer.kind != LayerKind.WEB && layer.kind != LayerKind.CHAT) return null

        val previous = layer.contentZoom.coerceIn(MIN_CONTENT_ZOOM, MAX_CONTENT_ZOOM)
        val updated = requestedZoom.coerceIn(MIN_CONTENT_ZOOM, MAX_CONTENT_ZOOM)
        if (kotlin.math.abs(updated - previous) < 0.001f) return updated

        layer.contentZoom = updated
        val factor = updated / previous
        (layerContainers[layerId]?.sourceView as? WebView)?.let { webView ->
            runCatching { webView.zoomBy(factor) }
        }
        return updated
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val heightSize = MeasureSpec.getSize(heightMeasureSpec)
        var targetWidth = if (widthMode == MeasureSpec.UNSPECIFIED) resources.displayMetrics.widthPixels else widthSize
        targetWidth = targetWidth.coerceAtLeast(1)
        val heightPerWidth = if (scene?.portrait == true) 16f / 9f else 9f / 16f
        var targetHeight = (targetWidth * heightPerWidth).roundToInt().coerceAtLeast(1)

        if (heightMode == MeasureSpec.AT_MOST && heightSize > 0 && targetHeight > heightSize) {
            targetHeight = heightSize
            targetWidth = (targetHeight / heightPerWidth).roundToInt().coerceAtLeast(1)
        } else if (heightMode == MeasureSpec.EXACTLY && heightSize > 0) {
            targetHeight = heightSize
            if (widthMode != MeasureSpec.EXACTLY) {
                targetWidth = (targetHeight / heightPerWidth).roundToInt().coerceAtLeast(1)
            }
        }

        setMeasuredDimension(targetWidth, targetHeight)
        for (index in 0 until childCount) {
            val container = getChildAt(index) as? LayerContainer ?: continue
            val id = container.tag as? String ?: continue
            val layer = scene?.layers?.firstOrNull { it.id == id } ?: continue
            container.layoutParams = layoutParamsFor(layer, targetWidth, targetHeight)
        }
        measureChildren(
            MeasureSpec.makeMeasureSpec(targetWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(targetHeight, MeasureSpec.EXACTLY)
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        layerContainers.forEach { (id, container) ->
            val layer = scene?.layers?.firstOrNull { it.id == id } ?: return@forEach
            container.translationX = 0f
            container.translationY = 0f
            container.scaleX = 1f
            container.scaleY = 1f
            container.layoutParams = layoutParamsFor(layer, w, h)
        }
    }

    private fun renderLayers() {
        layerContainers.values.forEach { container ->
            (container.getChildAt(0) as? WebView)?.let { webView ->
                runCatching {
                    webView.stopLoading()
                    webView.loadUrl("about:blank")
                    webView.removeAllViews()
                    webView.destroy()
                }
            }
        }
        removeAllViews()
        layerContainers.clear()
        val currentScene = scene ?: return

        currentScene.layers.filter { it.visible }.forEach { layer ->
            val container = LayerContainer(context).apply {
                tag = layer.id
                isLocked = layer.locked
                isClickable = true
            }
            val sourceView = createLayerView(layer)
            container.sourceView = sourceView
            container.addView(
                sourceView,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )

            val overlay = LayerInteractionOverlay(context)
            container.interactionOverlay = overlay
            overlay.setSelection(layer.id == selectedLayerId, layer.locked)
            container.addView(
                overlay,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )

            layerContainers[layer.id] = container
            attachGestures(container, overlay, layer)
            addView(container, layoutParamsFor(layer, measuredWidth, measuredHeight))
        }
        invalidate()
    }

    private fun createLayerView(layer: SceneLayer): View {
        return when (layer.kind) {
            LayerKind.TEXT -> TextView(context).apply {
                text = layer.content.ifBlank { "Seu texto" }
                textSize = 20f
                setTextColor(Color.WHITE)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                setShadowLayer(4f, 0f, 2f, Color.BLACK)
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }
            LayerKind.WEB, LayerKind.CHAT -> WebView(context).apply {
                setBackgroundColor(Color.TRANSPARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.setSupportZoom(true)
                setInitialScale((layer.contentZoom.coerceIn(MIN_CONTENT_ZOOM, MAX_CONTENT_ZOOM) * 100f).roundToInt())
                webViewClient = WebViewClient()
                webChromeClient = WebChromeClient()
                val address = layer.content.trim()
                if (address.isNotEmpty()) loadUrl(normalizeUrl(address))
            }
            LayerKind.IMAGE -> ImageView(context).apply {
                scaleType = if (layer.fillsCanvas) {
                    ImageView.ScaleType.CENTER_CROP
                } else {
                    ImageView.ScaleType.FIT_CENTER
                }
                setBackgroundColor(Color.TRANSPARENT)
                adjustViewBounds = false
                runCatching { setImageURI(Uri.parse(layer.content)) }
            }
            LayerKind.QR -> ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(Color.WHITE)
                createQrBitmap(layer.content)?.let { setImageBitmap(it) }
            }
            LayerKind.CAPTURE -> TextView(context).apply {
                text = "CAPTURA DO DISPOSITIVO\n16:9 • IMAGEM HORIZONTAL"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setBackgroundColor(Color.rgb(35, 49, 67))
                setPadding(dp(12), dp(12), dp(12), dp(12))
            }
        }
    }

    private fun layoutParamsFor(layer: SceneLayer, canvasWidth: Int, canvasHeight: Int): LayoutParams {
        val safeWidth = canvasWidth.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val safeHeight = canvasHeight.takeIf { it > 0 }
            ?: (safeWidth * if (scene?.portrait == true) 16f / 9f else 9f / 16f).roundToInt()
        val widthPx = (safeWidth * layer.width.coerceIn(0.08f, 1.0f)).roundToInt().coerceIn(1, safeWidth)
        val heightPx = (safeHeight * layer.height.coerceIn(0.05f, 1.0f)).roundToInt().coerceIn(1, safeHeight)
        val left = (safeWidth * layer.centerX - widthPx / 2f).roundToInt().coerceIn(0, safeWidth - widthPx)
        val top = (safeHeight * layer.centerY - heightPx / 2f).roundToInt().coerceIn(0, safeHeight - heightPx)
        return LayoutParams(widthPx, heightPx).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            leftMargin = left
            topMargin = top
        }
    }

    private fun attachGestures(container: LayerContainer, overlay: LayerInteractionOverlay, layer: SceneLayer) {
        var mode = GestureMode.NONE
        var downRawX = 0f
        var downRawY = 0f
        var startCenterX = layer.centerX
        var startCenterY = layer.centerY
        var startWidth = layer.width
        var startHeight = layer.height
        var resizeScale = 1f
        var zoomChanged = false
        val supportsContentZoom = layer.kind == LayerKind.WEB || layer.kind == LayerKind.CHAT

        val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                if (!supportsContentZoom || layer.locked) return false
                mode = GestureMode.CONTENT_ZOOM
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val previous = layer.contentZoom.coerceIn(MIN_CONTENT_ZOOM, MAX_CONTENT_ZOOM)
                val updated = (previous * detector.scaleFactor).coerceIn(MIN_CONTENT_ZOOM, MAX_CONTENT_ZOOM)
                if (kotlin.math.abs(updated - previous) >= 0.001f) {
                    val ratio = updated / previous
                    (container.sourceView as? WebView)?.let { webView ->
                        runCatching { webView.zoomBy(ratio) }
                    }
                    layer.contentZoom = updated
                    zoomChanged = true
                }
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                if (zoomChanged) onLayerChanged?.invoke()
                zoomChanged = false
                mode = GestureMode.NONE
            }
        })

        overlay.setOnTouchListener { touched, event ->
            val canvasWidth = this@ScenePreviewView.width.toFloat().coerceAtLeast(1f)
            val canvasHeight = this@ScenePreviewView.height.toFloat().coerceAtLeast(1f)

            if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                mode = if (supportsContentZoom && !layer.locked) {
                    GestureMode.CONTENT_ZOOM
                } else {
                    GestureMode.NONE
                }
            }
            scaleDetector.onTouchEvent(event)

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startCenterX = layer.centerX
                    startCenterY = layer.centerY
                    startWidth = layer.width
                    startHeight = layer.height
                    resizeScale = 1f
                    mode = when {
                        layer.locked -> GestureMode.NONE
                        overlay.hitResizeHandle(event.x, event.y) -> GestureMode.RESIZE
                        else -> GestureMode.MOVE
                    }
                    onLayerSelected?.invoke(layer.id)
                    this@ScenePreviewView.requestDisallowInterceptTouchEvent(true)
                    touched.isPressed = true
                    true
                }
                MotionEvent.ACTION_POINTER_DOWN,
                MotionEvent.ACTION_POINTER_UP -> true

                MotionEvent.ACTION_MOVE -> {
                    if (mode == GestureMode.CONTENT_ZOOM || scaleDetector.isInProgress) {
                        return@setOnTouchListener true
                    }
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    when (mode) {
                        GestureMode.MOVE -> {
                            container.translationX = dx
                            container.translationY = dy
                        }
                        GestureMode.RESIZE -> {
                            val startWidthPx = startWidth * canvasWidth
                            val startHeightPx = startHeight * canvasHeight
                            if (startWidthPx > 0f && startHeightPx > 0f) {
                                val scaleX = (startWidthPx + dx) / startWidthPx
                                val scaleY = (startHeightPx + dy) / startHeightPx
                                val useWidth = abs(dx) / startWidthPx >= abs(dy) / startHeightPx
                                val requested = if (useWidth) scaleX else scaleY
                                val minScale = max(0.08f / startWidth, 0.05f / startHeight)
                                val maxScale = min(1.0f / startWidth, 1.0f / startHeight)
                                resizeScale = requested.coerceIn(minScale, maxScale)
                                container.scaleX = resizeScale
                                container.scaleY = resizeScale
                            }
                        }
                        GestureMode.NONE,
                        GestureMode.CONTENT_ZOOM -> Unit
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    when (mode) {
                        GestureMode.MOVE -> {
                            layer.centerX = (startCenterX + dx / canvasWidth)
                                .coerceIn(layer.width / 2f, 1f - layer.width / 2f)
                            layer.centerY = (startCenterY + dy / canvasHeight)
                                .coerceIn(layer.height / 2f, 1f - layer.height / 2f)
                        }
                        GestureMode.RESIZE -> {
                            layer.width = (startWidth * resizeScale).coerceIn(0.08f, 1.0f)
                            layer.height = (startHeight * resizeScale).coerceIn(0.05f, 1.0f)
                            layer.centerX = layer.centerX.coerceIn(layer.width / 2f, 1f - layer.width / 2f)
                            layer.centerY = layer.centerY.coerceIn(layer.height / 2f, 1f - layer.height / 2f)
                        }
                        GestureMode.NONE,
                        GestureMode.CONTENT_ZOOM -> Unit
                    }
                    container.translationX = 0f
                    container.translationY = 0f
                    container.scaleX = 1f
                    container.scaleY = 1f
                    container.layoutParams = layoutParamsFor(layer, width, height)
                    container.requestLayout()
                    touched.isPressed = false
                    this@ScenePreviewView.requestDisallowInterceptTouchEvent(false)
                    if (mode != GestureMode.CONTENT_ZOOM) {
                        mode = GestureMode.NONE
                        onLayerChanged?.invoke()
                    }
                    touched.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    container.translationX = 0f
                    container.translationY = 0f
                    container.scaleX = 1f
                    container.scaleY = 1f
                    touched.isPressed = false
                    this@ScenePreviewView.requestDisallowInterceptTouchEvent(false)
                    if (zoomChanged) onLayerChanged?.invoke()
                    zoomChanged = false
                    mode = GestureMode.NONE
                    true
                }
                else -> true
            }
        }
    }

    private fun createQrBitmap(value: String): Bitmap? {
        if (value.isBlank()) return null
        return runCatching {
            val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 320, 320)
            Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888).apply {
                for (x in 0 until matrix.width) {
                    for (y in 0 until matrix.height) {
                        setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
                    }
                }
            }
        }.getOrNull()
    }

    private fun normalizeUrl(value: String): String =
        if (value.startsWith("https://", true) || value.startsWith("http://", true)) value
        else "https://" + value

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private enum class GestureMode { NONE, MOVE, RESIZE, CONTENT_ZOOM }

    private class LayerContainer(context: Context) : FrameLayout(context) {
        lateinit var interactionOverlay: LayerInteractionOverlay
        var sourceView: View? = null
        var isLocked: Boolean = false
    }

    private companion object {
        const val MIN_CONTENT_ZOOM = 0.5f
        const val MAX_CONTENT_ZOOM = 3.0f
    }

    private class LayerInteractionOverlay(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val handleLinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var selected = false
        private var locked = false

        init {
            isClickable = true
            isFocusable = true
            contentDescription = "Arraste para mover; use a alça inferior direita para redimensionar"
        }

        fun setSelection(selected: Boolean, locked: Boolean) {
            this.selected = selected
            this.locked = locked
            invalidate()
        }

        fun hitResizeHandle(x: Float, y: Float): Boolean {
            // The corner is a resize target even before this layer is selected;
            // this lets the first touch select and resize in the same gesture.
            if (locked) return false
            val hitSize = 68f * density
            return x >= width - hitSize && y >= height - hitSize
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val stroke = if (selected) 2.5f * density else 1f * density
            borderPaint.style = Paint.Style.STROKE
            borderPaint.strokeWidth = stroke
            borderPaint.color = if (selected) Color.rgb(112, 225, 181) else Color.argb(95, 255, 255, 255)
            canvas.drawRoundRect(
                RectF(stroke, stroke, width - stroke, height - stroke),
                8f * density,
                8f * density,
                borderPaint
            )
            if (selected && !locked) {
                val radius = 17f * density
                val centerX = width - radius - 2f * density
                val centerY = height - radius - 2f * density
                handlePaint.style = Paint.Style.FILL
                handlePaint.color = Color.rgb(112, 225, 181)
                canvas.drawCircle(centerX, centerY, radius, handlePaint)
                handleLinePaint.style = Paint.Style.STROKE
                handleLinePaint.strokeWidth = 2f * density
                handleLinePaint.strokeCap = Paint.Cap.ROUND
                handleLinePaint.color = Color.rgb(10, 27, 25)
                canvas.drawLine(centerX - 5f * density, centerY + 5f * density,
                    centerX + 5f * density, centerY - 5f * density, handleLinePaint)
                canvas.drawLine(centerX, centerY + 6f * density,
                    centerX + 6f * density, centerY, handleLinePaint)
            }
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }
}
