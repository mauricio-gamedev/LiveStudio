package io.github.mauriciogamedev.livestudio.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import kotlin.math.roundToInt

class ScenePreviewView(context: Context) : FrameLayout(context) {
    var onLayerSelected: ((String) -> Unit)? = null
    var onLayerChanged: (() -> Unit)? = null

    private var scene: Scene? = null
    private var selectedLayerId: String? = null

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
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            child.foreground = selectionBackground(child.tag == selectedId)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            val layerId = child.tag as? String ?: continue
            val layer = scene?.layers?.firstOrNull { it.id == layerId } ?: continue
            child.layoutParams = layoutParamsFor(layer)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val portrait = scene?.portrait == true
        val height = if (portrait) width * 16 / 9 else width * 9 / 16
        val childWidth = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        val childHeight = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
        measureChildren(childWidth, childHeight)
        setMeasuredDimension(width, height)
    }

    private fun renderLayers() {
        removeAllViews()
        val currentScene = scene ?: return
        currentScene.layers.filter { it.visible }.forEach { layer ->
            val sourceView = createLayerView(layer)
            sourceView.tag = layer.id
            sourceView.isClickable = true
            sourceView.foreground = selectionBackground(layer.id == selectedLayerId)
            addView(sourceView, layoutParamsFor(layer))
            attachGestures(sourceView, layer)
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
                setPadding(10, 8, 10, 8)
            }
            LayerKind.WEB, LayerKind.CHAT -> WebView(context).apply {
                setBackgroundColor(Color.TRANSPARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.javaScriptCanOpenWindowsAutomatically = false
                webViewClient = WebViewClient()
                webChromeClient = WebChromeClient()
                val address = layer.content.trim()
                if (address.isNotEmpty()) loadUrl(normalizeUrl(address))
            }
            LayerKind.IMAGE -> ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(Color.argb(65, 0, 0, 0))
                runCatching { setImageURI(Uri.parse(layer.content)) }
            }
            LayerKind.QR -> ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(Color.WHITE)
                val bitmap = createQrBitmap(layer.content)
                if (bitmap != null) setImageBitmap(bitmap)
            }
            LayerKind.CAPTURE -> TextView(context).apply {
                text = "CAPTURA DE TELA\nFonte preparada para integração"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.rgb(35, 49, 67))
                setPadding(12, 12, 12, 12)
            }
        }
    }

    private fun layoutParamsFor(layer: SceneLayer): LayoutParams {
        val previewWidth = measuredWidth.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val previewHeight = measuredHeight.takeIf { it > 0 } ?: (previewWidth * if (scene?.portrait == true) 16f / 9f else 9f / 16f).roundToInt()
        val width = (previewWidth * layer.width).roundToInt().coerceAtLeast(48)
        val height = (previewHeight * layer.height).roundToInt().coerceAtLeast(36)
        val left = (previewWidth * layer.centerX - width / 2f).roundToInt()
        val top = (previewHeight * layer.centerY - height / 2f).roundToInt()
        return LayoutParams(width, height).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            leftMargin = left
            topMargin = top
        }
    }

    private fun attachGestures(view: View, layer: SceneLayer) {
        var downRawX = 0f
        var downRawY = 0f
        var startCenterX = layer.centerX
        var startCenterY = layer.centerY
        val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean = !layer.locked

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (layer.locked) return false
                // ScaleGestureDetector reports an incremental factor for each event.
                layer.width = (layer.width * detector.scaleFactor).coerceIn(0.10f, 0.96f)
                layer.height = (layer.height * detector.scaleFactor).coerceIn(0.08f, 0.90f)
                updateLayerLayout(view, layer)
                return true
            }
        })

        view.setOnTouchListener { touched, event ->
            scaleDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startCenterX = layer.centerX
                    startCenterY = layer.centerY
                    onLayerSelected?.invoke(layer.id)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!layer.locked && !scaleDetector.isInProgress && width > 0 && height > 0) {
                        layer.centerX = (startCenterX + (event.rawX - downRawX) / width).coerceIn(0.02f, 0.98f)
                        layer.centerY = (startCenterY + (event.rawY - downRawY) / height).coerceIn(0.02f, 0.98f)
                        updateLayerLayout(touched, layer)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    onLayerChanged?.invoke()
                    touched.performClick()
                    true
                }
                else -> true
            }
        }
    }

    private fun updateLayerLayout(view: View, layer: SceneLayer) {
        val params = layoutParamsFor(layer)
        view.layoutParams = params
        view.requestLayout()
    }

    private fun selectionBackground(selected: Boolean): GradientDrawable = GradientDrawable().apply {
        cornerRadius = 10f
        setColor(Color.TRANSPARENT)
        setStroke(if (selected) 3 else 1, if (selected) Color.rgb(112, 225, 181) else Color.argb(90, 255, 255, 255))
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
        else "https://$value"
}
