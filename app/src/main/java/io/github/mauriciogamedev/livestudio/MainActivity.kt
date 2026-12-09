package io.github.mauriciogamedev.livestudio

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.text.InputType
import android.widget.EditText
import android.widget.ImageView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.mauriciogamedev.livestudio.data.LayerKind
import io.github.mauriciogamedev.livestudio.data.Scene
import io.github.mauriciogamedev.livestudio.data.SceneLayer
import io.github.mauriciogamedev.livestudio.data.SceneRepository
import io.github.mauriciogamedev.livestudio.data.SceneSnapshotCodec
import io.github.mauriciogamedev.livestudio.data.StudioDocument
import io.github.mauriciogamedev.livestudio.editor.ScenePreviewView
import io.github.mauriciogamedev.livestudio.stream.LiveStreamService
import io.github.mauriciogamedev.livestudio.stream.PrivacyScreenImageStore
import io.github.mauriciogamedev.livestudio.stream.StreamAudioSettingsStore
import io.github.mauriciogamedev.livestudio.stream.StreamConfig
import io.github.mauriciogamedev.livestudio.stream.StreamCredentialStore

class MainActivity : Activity() {
    private lateinit var repository: SceneRepository
    private lateinit var document: StudioDocument
    private lateinit var preview: ScenePreviewView
    private lateinit var layersContainer: LinearLayout
    private lateinit var scenesContainer: LinearLayout
    private var selectedLayerId: String? = null
    private var pendingStreamSceneJson: String? = null
    private var pendingStreamCanvasWidthPx = 0
    private var pendingStreamCanvasHeightPx = 0
    private lateinit var streamStatusText: TextView
    private lateinit var streamDiagnosticsText: TextView
    private lateinit var streamActionButton: TextView
    private lateinit var privacyScreenButton: TextView
    private lateinit var privacyImageStatusText: TextView
    private lateinit var privacyImagePreview: ImageView
    private var privacyImagePreviewBitmap: Bitmap? = null
    private lateinit var microphoneSwitch: Switch
    private var streamReceiverRegistered = false

    private val streamStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == LiveStreamService.ACTION_STATUS || intent?.action == LiveStreamService.ACTION_DIAGNOSTICS) updateStreamPanel()
        }
    }

    private val background = Color.rgb(12, 16, 24)
    private val panel = Color.rgb(22, 29, 41)
    private val panelRaised = Color.rgb(31, 40, 55)
    private val accent = Color.rgb(112, 225, 181)
    private val textPrimary = Color.rgb(242, 246, 250)
    private val textSecondary = Color.rgb(155, 169, 187)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = SceneRepository(this)
        document = repository.load()
        buildScreen()
        refreshEditor()
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter().apply {
            addAction(LiveStreamService.ACTION_STATUS)
            addAction(LiveStreamService.ACTION_DIAGNOSTICS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(streamStatusReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(streamStatusReceiver, filter)
        }
        streamReceiverRegistered = true
        updateStreamPanel()
        refreshPrivacyImageControls()
    }

    override fun onPause() {
        saveDocument()
        if (streamReceiverRegistered) {
            runCatching { unregisterReceiver(streamStatusReceiver) }
            streamReceiverRegistered = false
        }
        super.onPause()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(this@MainActivity.background)
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(16), dp(10), dp(16), dp(24))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        content.addView(buildHeader())
        content.addView(buildSectionHeading("Pré-visualização", "EDITOR DE CENAS"), margins(top = 18, bottom = 10))

        val aspectRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        aspectRow.addView(label("Formato da cena", 12, textSecondary), LinearLayout.LayoutParams(0, dp(36), 1f))
        aspectRow.addView(chip("16:9", action = { setSceneAspect(false) }), margins(end = 8))
        aspectRow.addView(chip("9:16", action = { setSceneAspect(true) }))
        content.addView(aspectRow)

        preview = ScenePreviewView(this).apply {
            onLayerSelected = { id ->
                selectedLayerId = id
                updatePreviewSelection()
                refreshLayers()
            }
            onLayerChanged = {
                saveDocument()
                refreshLayers()
            }
        }
        content.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })

        content.addView(label("Toque para selecionar. Arraste o item para mover; puxe a alça verde no canto para redimensionar.", 11, textSecondary), margins(top = 8, bottom = 16))
        content.addView(buildSectionHeading("Adicionar fonte", "FONTES"), margins(bottom = 10))
        content.addView(buildSourcePicker())

        content.addView(buildSectionHeading("Camadas", "ORDEM DE COMPOSIÇÃO"), margins(top = 18, bottom = 8))
        layersContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(layersContainer)

        content.addView(buildSectionHeading("Cenas", "SEU PROJETO"), margins(top = 20, bottom = 8))
        val sceneScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        scenesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        sceneScroll.addView(scenesContainer)
        content.addView(sceneScroll)

        content.addView(buildFooter(), margins(top = 20))
        content.addView(buildStreamPanel(), margins(top = 18))
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun buildHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(8))
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(label("LIVE STUDIO", 20, textPrimary, bold = true))
        brand.addView(label("ESTÚDIO DE TRANSMISSÃO MOBILE", 9, textSecondary, bold = true), margins(top = 2))
        row.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(chip("VERSÃO 1.0", null, highlighted = true))
        return row
    }

    private fun buildSourcePicker(): View {
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val sources = listOf(
            "WEB" to { promptForContent(LayerKind.WEB) },
            "TEXTO" to { promptForContent(LayerKind.TEXT) },
            "IMAGEM" to { pickImage() },
            "FUNDO" to { pickImage(asBackground = true) },
            "QR CODE" to { promptForContent(LayerKind.QR) },
            "CAPTURA" to { addCaptureLayer() },
            "CHAT" to { promptForContent(LayerKind.CHAT) }
        )
        sources.forEachIndexed { index, pair ->
            row.addView(chip("＋ ${pair.first}", pair.second), margins(end = 8))
        }
        scroll.addView(row)
        return scroll
    }

    private fun buildFooter(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = rounded(panel, 14)
        }
        box.addView(label("ESTADO DA TRANSMISSÃO", 10, accent, bold = true))
        box.addView(label("Composição de cena • RTMP / RTMPS • 720p30 vertical", 13, textPrimary, bold = true), margins(top = 6))
        box.addView(label("A live envia somente a cena montada. A tela do jogo aparece apenas dentro da camada de captura 16:9; a interface do editor fica fora do vídeo.", 11, textSecondary), margins(top = 5))
        return box
    }

    private fun buildSectionHeading(title: String, overline: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(label(title, 17, textPrimary, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(label(overline, 9, textSecondary, bold = true))
        return row
    }

    private fun promptForContent(kind: LayerKind) {
        val input = EditText(this).apply {
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            hint = when (kind) {
                LayerKind.TEXT -> "Digite o texto que aparecerá na cena"
                LayerKind.WEB -> "https://seu-widget.com"
                LayerKind.QR -> "https://seu-link.com"
                LayerKind.CHAT -> "URL do widget de chat"
                else -> ""
            }
            if (kind != LayerKind.TEXT) setSingleLine(true)
        }
        val title = when (kind) {
            LayerKind.TEXT -> "Adicionar texto"
            LayerKind.WEB -> "Adicionar página web"
            LayerKind.QR -> "Gerar código QR"
            LayerKind.CHAT -> "Adicionar chat por URL"
            else -> "Adicionar fonte"
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Adicionar") { _, _ ->
                val value = input.text.toString().trim()
                if (value.isBlank()) {
                    toast("Digite um conteúdo antes de adicionar.")
                    return@setPositiveButton
                }
                val name = when (kind) {
                    LayerKind.TEXT -> value.take(22)
                    LayerKind.WEB -> "Página web"
                    LayerKind.QR -> "Código QR"
                    LayerKind.CHAT -> "Chat"
                    else -> kind.label
                }
                addLayer(SceneLayer(name = name, kind = kind, content = value))
            }
            .show()
    }

    private fun pickImage(asBackground: Boolean = false) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(
            intent,
            if (asBackground) REQUEST_BACKGROUND_IMAGE else REQUEST_IMAGE
        )
    }

    private fun pickPrivacyScreenImage() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_PRIVACY_SCREEN_IMAGE)
    }

    private fun applyPrivacyScreenImage(uri: Uri) {
        val persisted = runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (persisted.isFailure) {
            toast("Não foi possível manter o acesso à imagem. Escolha o arquivo novamente.")
            return
        }
        PrivacyScreenImageStore(this).save(uri.toString())
        refreshPrivacyImageControls()
        updateRunningPrivacyImage(uri.toString())
        toast("Imagem da Tela Segura salva.")
    }

    private fun clearPrivacyScreenImage() {
        PrivacyScreenImageStore(this).clear()
        refreshPrivacyImageControls()
        updateRunningPrivacyImage(null)
        toast("Tela Segura voltou para a imagem padrão.")
    }

    private fun refreshPrivacyImageControls() {
        if (!::privacyImageStatusText.isInitialized || !::privacyImagePreview.isInitialized) return
        val savedUri = PrivacyScreenImageStore(this).load()
        if (savedUri.isNullOrBlank()) {
            privacyImageStatusText.text = "Nenhuma imagem própria selecionada. A tela padrão será usada."
            setPrivacyImagePreviewBitmap(null)
            privacyImagePreview.visibility = View.GONE
        } else {
            privacyImageStatusText.text = "Imagem própria selecionada • proporção original preservada."
            privacyImagePreview.visibility = View.VISIBLE
            val previewBitmap = loadPrivacyImagePreview(Uri.parse(savedUri))
            setPrivacyImagePreviewBitmap(previewBitmap)
            if (previewBitmap == null) {
                privacyImageStatusText.text = "A imagem salva não está acessível. Escolha outro arquivo."
            }
        }
    }

    private fun loadPrivacyImagePreview(uri: Uri): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return@runCatching null
        }
        var sampleSize = 1
        val maxDimension = 1280
        while (bounds.outWidth / sampleSize > maxDimension || bounds.outHeight / sampleSize > maxDimension) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }.getOrNull()

    private fun setPrivacyImagePreviewBitmap(bitmap: Bitmap?) {
        val previous = privacyImagePreviewBitmap
        privacyImagePreviewBitmap = bitmap
        privacyImagePreview.setImageBitmap(bitmap)
        if (previous != null && previous !== bitmap && !previous.isRecycled) previous.recycle()
    }

    private fun updateRunningPrivacyImage(uri: String?) {
        val preferences = getSharedPreferences(LiveStreamService.STATUS_PREFERENCES, MODE_PRIVATE)
        val state = preferences.getString(LiveStreamService.KEY_STATUS, LiveStreamService.STATUS_IDLE)
        val active = state == LiveStreamService.STATUS_STREAMING ||
            state == LiveStreamService.STATUS_CONNECTING ||
            state == LiveStreamService.STATUS_PREPARING
        if (!active) return
        val updateIntent = Intent(this, LiveStreamService::class.java).apply {
            action = LiveStreamService.ACTION_SET_PRIVACY_IMAGE
            putExtra(LiveStreamService.EXTRA_PRIVACY_IMAGE_URI, uri)
        }
        startService(updateIntent)
    }

    @Deprecated("The simple picker callback is retained for broad Android compatibility in this starter.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_PRIVACY_SCREEN_IMAGE) {
            if (resultCode == RESULT_OK) data?.data?.let(::applyPrivacyScreenImage)
            return
        }
        if (requestCode == REQUEST_SCREEN_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                val serviceIntent = Intent(this, LiveStreamService::class.java).apply {
                    action = LiveStreamService.ACTION_START
                    putExtra(LiveStreamService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(LiveStreamService.EXTRA_PROJECTION_DATA, data)
                    putExtra(LiveStreamService.EXTRA_SCENE_JSON, pendingStreamSceneJson)
                    putExtra(LiveStreamService.EXTRA_CANVAS_WIDTH, pendingStreamCanvasWidthPx)
                    putExtra(LiveStreamService.EXTRA_CANVAS_HEIGHT, pendingStreamCanvasHeightPx)
                    putExtra(LiveStreamService.EXTRA_MICROPHONE_ENABLED, StreamAudioSettingsStore(this@MainActivity).isMicrophoneEnabled())
                }
                pendingStreamSceneJson = null
                pendingStreamCanvasWidthPx = 0
                pendingStreamCanvasHeightPx = 0
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent)
                } else {
                    startService(serviceIntent)
                }
            } else {
                pendingStreamSceneJson = null
                pendingStreamCanvasWidthPx = 0
                pendingStreamCanvasHeightPx = 0
                toast("Permissão de captura cancelada.")
            }
            return
        }
        if (
            (requestCode == REQUEST_IMAGE || requestCode == REQUEST_BACKGROUND_IMAGE) &&
            resultCode == RESULT_OK
        ) {
            val uri = data?.data ?: return
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            addImageLayer(uri, asBackground = requestCode == REQUEST_BACKGROUND_IMAGE)
        }
    }

    private fun addCaptureLayer() {
        val portraitCanvas = document.selectedScene()?.portrait == true
        addLayer(
            SceneLayer(
                name = "Captura de tela • 16:9",
                kind = LayerKind.CAPTURE,
                content = "capture-source-pending",
                centerX = 0.5f,
                centerY = 0.5f,
                width = 0.90f,
                height = if (portraitCanvas) 0.285f else 0.90f
            )
        )
        toast("Camada horizontal 16:9 adicionada à cena.")
    }

    private fun addLayer(layer: SceneLayer) {
        val scene = document.selectedScene() ?: return
        scene.layers.add(layer)
        selectedLayerId = layer.id
        saveDocument()
        refreshEditor()
    }

    private fun addImageLayer(uri: Uri, asBackground: Boolean) {
        val scene = document.selectedScene() ?: return
        val layer = SceneLayer(
            name = if (asBackground) "Plano de fundo" else "Imagem",
            kind = LayerKind.IMAGE,
            content = uri.toString(),
            centerX = 0.5f,
            centerY = 0.5f,
            width = if (asBackground) 1f else 0.45f,
            height = if (asBackground) 1f else 0.34f,
            fillsCanvas = asBackground
        )
        if (asBackground) {
            scene.layers.add(0, layer)
        } else {
            scene.layers.add(layer)
        }
        selectedLayerId = layer.id
        saveDocument()
        refreshEditor()
        toast(if (asBackground) "Plano de fundo aplicado em toda a cena." else "Imagem adicionada como camada.")
    }


    private fun setSceneAspect(portrait: Boolean) {
        val scene = document.selectedScene() ?: return
        scene.portrait = portrait
        scene.layers.filter { it.kind == LayerKind.CAPTURE }.forEach { layer ->
            layer.width = 0.90f
            layer.height = if (portrait) 0.285f else 0.90f
        }
        saveDocument()
        refreshEditor()
    }

    private fun createScene() {
        val scene = Scene(name = "Cena ${document.scenes.size + 1}")
        document.scenes.add(scene)
        document.selectedSceneId = scene.id
        selectedLayerId = null
        saveDocument()
        refreshEditor()
    }

    private fun selectScene(scene: Scene) {
        document.selectedSceneId = scene.id
        selectedLayerId = null
        saveDocument()
        refreshEditor()
    }

    private fun refreshEditor() {
        val scene = document.selectedScene() ?: return
        if (selectedLayerId == null || scene.layers.none { it.id == selectedLayerId }) selectedLayerId = scene.layers.lastOrNull()?.id
        preview.setScene(scene, selectedLayerId)
        refreshLayers()
        refreshScenes()
    }

    private fun updatePreviewSelection() {
        preview.setSelectedLayer(selectedLayerId)
    }

    private fun refreshLayers() {
        layersContainer.removeAllViews()
        val scene = document.selectedScene() ?: return
        layersContainer.addView(
            label("TOPO = FRENTE  •  FUNDO = ATRÁS", 10, textSecondary, bold = true),
            margins(bottom = 7)
        )
        if (scene.layers.isEmpty()) {
            layersContainer.addView(
                label("Nenhuma camada adicionada. Escolha uma fonte acima para começar.", 12, textSecondary),
                margins(top = 8, bottom = 8)
            )
            return
        }

        // The last item in Scene.layers is drawn last by FrameLayout and therefore sits in front.
        scene.layers.asReversed().forEachIndexed { displayIndex, layer ->
            val isSelected = layer.id == selectedLayerId
            val stackLabel = when {
                displayIndex == 0 -> "FRENTE"
                displayIndex == scene.layers.lastIndex -> "FUNDO"
                else -> "CAMADA " + (displayIndex + 1)
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(7), dp(8), dp(7))
                background = rounded(if (isSelected) Color.rgb(28, 53, 55) else panel, 12, if (isSelected) accent else Color.TRANSPARENT)
                setOnClickListener {
                    selectedLayerId = layer.id
                    updatePreviewSelection()
                    refreshLayers()
                }
            }
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(label(layer.name, 12, if (layer.visible) textPrimary else textSecondary, bold = true))
            info.addView(
                label(
                    layer.kind.label + " • " + stackLabel + if (layer.locked) " • bloqueada" else "",
                    9,
                    textSecondary
                ),
                margins(top = 2)
            )
            row.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(miniButton(if (layer.visible) "◉" else "○") {
                layer.visible = !layer.visible
                saveDocument()
                refreshEditor()
            }, margins(end = 3))
            row.addView(miniButton(if (layer.locked) "▣" else "□") {
                layer.locked = !layer.locked
                saveDocument()
                refreshLayers()
            }, margins(end = 3))
            row.addView(miniButton("↑") { moveLayer(layer, 1) }, margins(end = 3))
            row.addView(miniButton("↓") { moveLayer(layer, -1) }, margins(end = 3))
            row.addView(miniButton("×", danger = true) {
                scene.layers.removeAll { it.id == layer.id }
                if (selectedLayerId == layer.id) selectedLayerId = scene.layers.lastOrNull()?.id
                saveDocument()
                refreshEditor()
            })
            layersContainer.addView(row, margins(bottom = 6))
        }

        val selected = scene.layers.firstOrNull { it.id == selectedLayerId } ?: return
        val actionsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = rounded(panel, 12)
        }
        actionsPanel.addView(label("CAMADA SELECIONADA", 9, accent, bold = true))
        actionsPanel.addView(label(selected.name, 12, textPrimary, bold = true), margins(top = 3, bottom = 8))

        val centerButton = miniButton(
            if (selected.kind == LayerKind.CAPTURE) "CENTRALIZAR CAPTURA" else "CENTRALIZAR CAMADA"
        ) { centerSelectedLayer() }.apply { textSize = 10f }
        actionsPanel.addView(
            centerButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
        )

        if (selected.kind == LayerKind.IMAGE) {
            val imageSizeRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            imageSizeRow.addView(
                label("TAMANHO DA IMAGEM", 10, textSecondary, bold = true),
                LinearLayout.LayoutParams(0, dp(40), 1f)
            )
            imageSizeRow.addView(miniButton("−") { adjustSelectedLayerSize(0.9f) }, margins(end = 5))
            imageSizeRow.addView(miniButton("+") { adjustSelectedLayerSize(1.1f) }, margins(end = 5))
            actionsPanel.addView(imageSizeRow, margins(top = 7))
            actionsPanel.addView(
                miniButton(if (selected.fillsCanvas) "ATUALIZAR FUNDO DA CENA" else "USAR COMO PLANO DE FUNDO") {
                    setSelectedImageAsBackground()
                }.apply { textSize = 9f },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)).apply {
                    topMargin = dp(6)
                }
            )
            actionsPanel.addView(
                label(
                    if (selected.fillsCanvas)
                        "Imagem em preenchimento total. Reduza o tamanho para transformá-la em uma sobreposição."
                    else
                        "Use a alça verde ou os botões para redimensionar. O fundo preenche a cena sem deformar a imagem.",
                    10,
                    textSecondary
                ),
                margins(top = 4)
            )
        }

        if (selected.kind == LayerKind.WEB || selected.kind == LayerKind.CHAT) {
            val zoomRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            zoomRow.addView(
                label("ZOOM DO CONTEÚDO", 10, textSecondary, bold = true),
                LinearLayout.LayoutParams(0, dp(38), 1f)
            )
            zoomRow.addView(miniButton("−") { adjustSelectedContentZoom(-0.1f) }, margins(end = 5))
            zoomRow.addView(
                label((selected.contentZoom * 100f).toInt().toString() + "%", 12, textPrimary, bold = true),
                LinearLayout.LayoutParams(dp(52), dp(38))
            )
            zoomRow.addView(miniButton("+") { adjustSelectedContentZoom(0.1f) }, margins(end = 5))
            zoomRow.addView(miniButton("100%") { setSelectedContentZoom(1f) })
            actionsPanel.addView(zoomRow)
            actionsPanel.addView(
                label("Altera o zoom da página dentro da mesma caixa. Use dois dedos sobre a camada para ampliar ou reduzir.", 10, textSecondary),
                margins(top = 3)
            )
        }

        if (scene.layers.size > 1) {
            val orderRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            orderRow.addView(
                miniButton("TRAZER À FRENTE") { moveLayerToFront(selected) }.apply { textSize = 9f },
                LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(6) }
            )
            orderRow.addView(
                miniButton("ENVIAR AO FUNDO") { moveLayerToBack(selected) }.apply { textSize = 9f },
                LinearLayout.LayoutParams(0, dp(40), 1f)
            )
            actionsPanel.addView(orderRow, margins(top = 8))
        }
        layersContainer.addView(actionsPanel, margins(top = 4))
    }

    private fun centerSelectedLayer() {
        val layer = document.selectedScene()?.layers?.firstOrNull { it.id == selectedLayerId } ?: return
        layer.centerX = 0.5f
        layer.centerY = 0.5f
        saveDocument()
        refreshEditor()
        toast(if (layer.kind == LayerKind.CAPTURE) "Captura centralizada." else "Camada centralizada.")
    }

    private fun adjustSelectedLayerSize(factor: Float) {
        val layer = document.selectedScene()?.layers?.firstOrNull { it.id == selectedLayerId } ?: return
        val minScale = maxOf(0.08f / layer.width, 0.05f / layer.height)
        val maxScale = minOf(1f / layer.width, 1f / layer.height)
        val scale = factor.coerceIn(minScale, maxScale)
        layer.width = (layer.width * scale).coerceIn(0.08f, 1f)
        layer.height = (layer.height * scale).coerceIn(0.05f, 1f)
        layer.centerX = layer.centerX.coerceIn(layer.width / 2f, 1f - layer.width / 2f)
        layer.centerY = layer.centerY.coerceIn(layer.height / 2f, 1f - layer.height / 2f)
        saveDocument()
        refreshEditor()
    }

    private fun setSelectedImageAsBackground() {
        val layers = document.selectedScene()?.layers ?: return
        val layer = layers.firstOrNull { it.id == selectedLayerId && it.kind == LayerKind.IMAGE } ?: return
        layer.fillsCanvas = true
        layer.width = 1f
        layer.height = 1f
        layer.centerX = 0.5f
        layer.centerY = 0.5f
        val currentIndex = layers.indexOfFirst { it.id == layer.id }
        if (currentIndex > 0) layers.add(0, layers.removeAt(currentIndex))
        saveDocument()
        refreshEditor()
        toast("Imagem ajustada para cobrir a cena e enviada para o fundo.")
    }

    private fun adjustSelectedContentZoom(delta: Float) {
        val layer = document.selectedScene()?.layers?.firstOrNull { it.id == selectedLayerId } ?: return
        setSelectedContentZoom((layer.contentZoom + delta).coerceIn(0.5f, 3.0f))
    }

    private fun setSelectedContentZoom(zoom: Float) {
        val layer = document.selectedScene()?.layers?.firstOrNull { it.id == selectedLayerId } ?: return
        preview.setLayerContentZoom(layer.id, zoom)
        saveDocument()
        refreshLayers()
    }

    private fun moveLayer(layer: SceneLayer, direction: Int) {
        val layers = document.selectedScene()?.layers ?: return
        val current = layers.indexOfFirst { it.id == layer.id }
        val target = (current + direction).coerceIn(0, layers.lastIndex)
        if (current < 0 || current == target) return
        val moved = layers.removeAt(current)
        layers.add(target, moved)
        saveDocument()
        refreshEditor()
    }

    private fun moveLayerToFront(layer: SceneLayer) {
        val layers = document.selectedScene()?.layers ?: return
        val current = layers.indexOfFirst { it.id == layer.id }
        if (current < 0 || current == layers.lastIndex) return
        layers.add(layers.removeAt(current))
        saveDocument()
        refreshEditor()
    }

    private fun moveLayerToBack(layer: SceneLayer) {
        val layers = document.selectedScene()?.layers ?: return
        val current = layers.indexOfFirst { it.id == layer.id }
        if (current <= 0) return
        layers.add(0, layers.removeAt(current))
        saveDocument()
        refreshEditor()
    }

    private fun refreshScenes() {
        scenesContainer.removeAllViews()
        document.scenes.forEach { scene ->
            val selected = scene.id == document.selectedSceneId
            scenesContainer.addView(
                chip(scene.name, { selectScene(scene) }, highlighted = selected),
                margins(end = 8)
            )
        }
        scenesContainer.addView(chip("＋ CENA", { createScene() }))
    }


    private fun buildStreamPanel(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = rounded(panel, 14)
        }
        box.addView(label("TRANSMISSÃO", 10, accent, bold = true))
        box.addView(label("RTMP / RTMPS", 17, textPrimary, bold = true), margins(top = 5))
        streamStatusText = label("Configure servidor e chave para começar.", 12, textSecondary)
        box.addView(streamStatusText, margins(top = 6))
        val diagnosticsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(9), dp(10), dp(9))
            background = rounded(panelRaised, 10)
        }
        diagnosticsPanel.addView(label("DIAGNÓSTICO DO ENVIO", 9, accent, bold = true))
        streamDiagnosticsText = label("As métricas aparecem durante a transmissão.", 10, textSecondary)
        diagnosticsPanel.addView(streamDiagnosticsText, margins(top = 4))
        diagnosticsPanel.addView(
            label("Mostra a fila RTMP e o ritmo local do compositor. Não mede o buffer interno do TikTok ou do player receptor.", 9, textSecondary),
            margins(top = 4)
        )
        box.addView(diagnosticsPanel, margins(top = 9))

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        buttons.addView(
            miniButton("CONFIGURAR") { showStreamConfigDialog() },
            LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(8) }
        )
        streamActionButton = miniButton("INICIAR LIVE") { onStreamAction() }.apply {
            setTextColor(Color.rgb(11, 33, 29))
            background = rounded(accent, 10)
        }
        buttons.addView(streamActionButton, LinearLayout.LayoutParams(0, dp(44), 1f))
        box.addView(buttons, margins(top = 12))

        val audioSettings = StreamAudioSettingsStore(this)
        val microphoneRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        microphoneRow.addView(
            label("MICROFONE DA LIVE", 10, textSecondary, bold = true),
            LinearLayout.LayoutParams(0, dp(44), 1f)
        )
        microphoneSwitch = Switch(this).apply {
            text = "Incluir minha voz"
            textSize = 12f
            setTextColor(textPrimary)
            isChecked = audioSettings.isMicrophoneEnabled()
            setOnCheckedChangeListener { _, enabled ->
                audioSettings.setMicrophoneEnabled(enabled)
                toast(
                    if (enabled) "Microfone ativado para a próxima live."
                    else "Sua voz ficará silenciada; o áudio interno compatível do jogo será mantido."
                )
            }
        }
        microphoneRow.addView(microphoneSwitch)
        box.addView(microphoneRow, margins(top = 8))
        box.addView(
            label(
                "Desativado: a Live Studio não inicia a captura física do microfone. No Android 10+, o áudio interno compatível do jogo continua sendo transmitido.",
                10,
                textSecondary
            ),
            margins(top = 2, bottom = 4)
        )
        privacyScreenButton = miniButton("ATIVAR TELA SEGURA") { onPrivacyScreenAction() }.apply {
            setTextColor(Color.WHITE)
            background = rounded(Color.rgb(73, 48, 59), 10)
        }
        box.addView(
            privacyScreenButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply {
                topMargin = dp(8)
            }
        )
        val privacyImagePanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), dp(10), dp(11), dp(10))
            background = rounded(panelRaised, 10)
        }
        privacyImagePanel.addView(label("IMAGEM PERSONALIZADA DA TELA SEGURA", 10, accent, bold = true))
        privacyImageStatusText = label("", 10, textSecondary)
        privacyImagePanel.addView(privacyImageStatusText, margins(top = 5, bottom = 7))
        privacyImagePreview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = false
            setBackgroundColor(Color.rgb(8, 13, 21))
            contentDescription = "Prévia da imagem escolhida para a Tela Segura"
            visibility = View.GONE
        }
        privacyImagePanel.addView(
            privacyImagePreview,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(92)).apply {
                bottomMargin = dp(8)
            }
        )
        val privacyImageActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        privacyImageActions.addView(
            miniButton("ESCOLHER IMAGEM") { pickPrivacyScreenImage() },
            LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(6) }
        )
        privacyImageActions.addView(
            miniButton("PADRÃO") { clearPrivacyScreenImage() },
            LinearLayout.LayoutParams(0, dp(40), 0.62f)
        )
        privacyImagePanel.addView(privacyImageActions)
        box.addView(privacyImagePanel, margins(top = 9))
        refreshPrivacyImageControls()
        box.addView(
            label(
                "Durante a live, a Tela Segura oculta toda a composição e bloqueia o microfone físico. No Android 10+, o áudio interno compatível continua na transmissão. O mesmo controle fica disponível na notificação.",
                10,
                textSecondary
            ),
            margins(top = 7)
        )
        box.addView(
            label(
                "A captura do jogo fica limitada à camada 16:9. Em Android 10+, o áudio interno depende da política do jogo; o microfone é combinado quando autorizado.",
                10,
                textSecondary
            ),
            margins(top = 10)
        )
        return box
    }

    private fun showStreamConfigDialog() {
        val saved = StreamCredentialStore(this).load()
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val serverInput = EditText(this).apply {
            hint = "rtmp://servidor/app ou rtmps://servidor/app"
            setSingleLine(true)
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(saved?.serverUrl.orEmpty())
        }
        val keyInput = EditText(this).apply {
            hint = "Chave de transmissão"
            setSingleLine(true)
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        fields.addView(label("ENDEREÇO DO SERVIDOR", 10, textSecondary, bold = true))
        fields.addView(serverInput, margins(top = 4, bottom = 10))
        fields.addView(label("CHAVE DE TRANSMISSÃO", 10, textSecondary, bold = true))
        fields.addView(keyInput, margins(top = 4))
        fields.addView(
            label("Servidor e chave são criptografados com Android Keystore e não aparecem no status da live.", 10, textSecondary),
            margins(top = 8)
        )

        AlertDialog.Builder(this)
            .setTitle("Conexão RTMP / RTMPS")
            .setView(fields)
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Apagar dados") { _, _ ->
                StreamCredentialStore(this).clear()
                toast("Dados de transmissão removidos.")
                updateStreamPanel()
            }
            .setPositiveButton("Salvar") { _, _ ->
                val server = serverInput.text.toString().trim()
                val key = keyInput.text.toString().trim()
                if (server.isBlank() || key.isBlank()) {
                    toast("Informe servidor e chave.")
                    return@setPositiveButton
                }
                runCatching {
                    StreamConfig(server, key).buildEndpoint()
                    StreamCredentialStore(this).save(server, key)
                }.onSuccess {
                    toast("Conexão salva com segurança.")
                    updateStreamPanel()
                }.onFailure {
                    toast(it.message ?: "Endereço RTMP inválido.")
                }
            }
            .show()
    }

    private fun onStreamAction() {
        val preferences = getSharedPreferences(LiveStreamService.STATUS_PREFERENCES, MODE_PRIVATE)
        val state = preferences.getString(LiveStreamService.KEY_STATUS, LiveStreamService.STATUS_IDLE)
        val active = state == LiveStreamService.STATUS_CONNECTING ||
            state == LiveStreamService.STATUS_STREAMING ||
            state == "PREPARING"
        if (active) {
            startService(Intent(this, LiveStreamService::class.java).setAction(LiveStreamService.ACTION_STOP))
            updateStreamPanel()
            return
        }

        if (StreamCredentialStore(this).load() == null) {
            showStreamConfigDialog()
            return
        }
        val missingPermissions = mutableListOf<String>()
        val needsRecordAudioPermission = StreamAudioSettingsStore(this).isMicrophoneEnabled() ||
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        if (
            needsRecordAudioPermission &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            missingPermissions.add(Manifest.permission.RECORD_AUDIO)
        }
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            missingPermissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (missingPermissions.isNotEmpty()) {
            requestPermissions(missingPermissions.toTypedArray(), REQUEST_AUDIO_PERMISSION)
        } else {
            requestScreenCaptureConsent()
        }
    }

    private fun requestScreenCaptureConsent() {
        val scene = document.selectedScene() ?: run {
            toast("Crie ou selecione uma cena antes de iniciar a live.")
            return
        }
        saveDocument()
        pendingStreamSceneJson = SceneSnapshotCodec.encode(scene)
        pendingStreamCanvasWidthPx = preview.width.takeIf { it > 0 }
            ?: resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val sceneRatio = if (scene.portrait) 16f / 9f else 9f / 16f
        pendingStreamCanvasHeightPx = preview.height.takeIf { it > 0 }
            ?: (pendingStreamCanvasWidthPx * sceneRatio).toInt().coerceAtLeast(1)
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_SCREEN_CAPTURE)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_AUDIO_PERMISSION) {
            val needsRecordAudioPermission = StreamAudioSettingsStore(this).isMicrophoneEnabled() ||
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            val audioGranted = !needsRecordAudioPermission ||
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val notificationsGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!audioGranted) {
                toast("A permissão de áudio do Android é necessária para capturar o áudio interno do jogo ou usar o microfone. Sua voz continua desativada quando a opção está desligada.")
            } else {
                if (!notificationsGranted) {
                    toast("Notificações recusadas. A tela segura continuará disponível pelo painel do Live Studio.")
                }
                requestScreenCaptureConsent()
            }
        }
    }

    private fun onPrivacyScreenAction() {
        val preferences = getSharedPreferences(LiveStreamService.STATUS_PREFERENCES, MODE_PRIVATE)
        val state = preferences.getString(LiveStreamService.KEY_STATUS, LiveStreamService.STATUS_IDLE)
        if (state != LiveStreamService.STATUS_STREAMING) {
            toast("A tela segura fica disponível depois que a live estiver conectada.")
            return
        }
        startService(Intent(this, LiveStreamService::class.java).setAction(LiveStreamService.ACTION_TOGGLE_PRIVACY))
    }

    private fun updateStreamPanel() {
        if (!::streamStatusText.isInitialized || !::streamActionButton.isInitialized) return
        val preferences = getSharedPreferences(LiveStreamService.STATUS_PREFERENCES, MODE_PRIVATE)
        val state = preferences.getString(LiveStreamService.KEY_STATUS, LiveStreamService.STATUS_IDLE)
        val message = preferences.getString(LiveStreamService.KEY_MESSAGE, null)
        streamStatusText.text = message ?: "Configure o servidor RTMP e a chave."
        if (::streamDiagnosticsText.isInitialized) {
            val diagnostics = getSharedPreferences(LiveStreamService.DIAGNOSTICS_PREFERENCES, MODE_PRIVATE)
            val hasMetrics = diagnostics.contains(LiveStreamService.KEY_DIAG_SEND_BITRATE_BPS)
            streamDiagnosticsText.text = if (!hasMetrics) {
                "As métricas aparecem durante a transmissão."
            } else {
                val bitrate = diagnostics.getLong(LiveStreamService.KEY_DIAG_SEND_BITRATE_BPS, 0L)
                val queueMs = diagnostics.getLong(LiveStreamService.KEY_DIAG_QUEUE_DELAY_MS, -1L)
                val queueItems = diagnostics.getInt(LiveStreamService.KEY_DIAG_QUEUE_ITEMS, 0)
                val queueCapacity = diagnostics.getInt(LiveStreamService.KEY_DIAG_QUEUE_CAPACITY, 400)
                val queuePercent = diagnostics.getFloat(LiveStreamService.KEY_DIAG_QUEUE_PERCENT, 0f)
                val targetFps = diagnostics.getInt(LiveStreamService.KEY_DIAG_TARGET_FPS, 0)
                val senderFps = diagnostics.getInt(LiveStreamService.KEY_DIAG_SENDER_FPS, 0)
                val targetVideoBitrate = diagnostics.getInt(LiveStreamService.KEY_DIAG_TARGET_VIDEO_BPS, 0)
                val thermal = diagnostics.getString(LiveStreamService.KEY_DIAG_THERMAL_STATUS, "UNKNOWN") ?: "UNKNOWN"
                val throughput = diagnostics.getString(LiveStreamService.KEY_DIAG_THROUGHPUT, "UNKNOWN")
                val droppedVideo = diagnostics.getLong(LiveStreamService.KEY_DIAG_DROPPED_VIDEO_FRAMES, 0L)
                val droppedAudio = diagnostics.getLong(LiveStreamService.KEY_DIAG_DROPPED_AUDIO_FRAMES, 0L)
                val renderFps = diagnostics.getInt(LiveStreamService.KEY_DIAG_RENDER_FPS, 0)
                val renderMs = diagnostics.getLong(LiveStreamService.KEY_DIAG_RENDER_FRAME_MS, 0L)
                val missed = diagnostics.getLong(LiveStreamService.KEY_DIAG_RENDER_MISSED, 0L)
                val queueText = if (queueMs >= 0L) "$queueMs ms" else "medindo"
                val statusText = when (throughput) {
                    "INSUFFICIENT" -> "upload congestionado"
                    "SUFFICIENT" -> "upload suficiente"
                    else -> "avaliando upload"
                }
                "Envio %.2f Mbps • alvo %.2f Mbps • %s\nFila %s • %d/%d pacotes (%.0f%%) • %s\nFPS: compositor %d / RTMP %d • alvo %d • quadro %d ms • prazos perdidos %d\nDescartes RTMP: %d vídeo / %d áudio • térmica %s".format(
                    bitrate / 1_000_000f,
                    targetVideoBitrate / 1_000_000f,
                    statusText,
                    queueText,
                    queueItems,
                    queueCapacity,
                    queuePercent,
                    statusText,
                    renderFps,
                    senderFps,
                    targetFps,
                    renderMs,
                    missed,
                    droppedVideo,
                    droppedAudio,
                    thermal
                )
            }
        }
        val active = state == LiveStreamService.STATUS_CONNECTING ||
            state == LiveStreamService.STATUS_STREAMING ||
            state == "PREPARING"
        streamActionButton.text = if (active) "PARAR LIVE" else "INICIAR LIVE"
        streamActionButton.setTextColor(if (active) Color.WHITE else Color.rgb(11, 33, 29))
        streamActionButton.background = rounded(if (active) Color.rgb(184, 75, 82) else accent, 10)
        if (::microphoneSwitch.isInitialized) {
            val microphoneEnabled = StreamAudioSettingsStore(this).isMicrophoneEnabled()
            if (microphoneSwitch.isChecked != microphoneEnabled) {
                microphoneSwitch.isChecked = microphoneEnabled
            }
            microphoneSwitch.isEnabled = !active
            microphoneSwitch.alpha = if (active) 0.55f else 1f
        }
        if (::privacyScreenButton.isInitialized) {
            val privacyEnabled = preferences.getBoolean(LiveStreamService.KEY_PRIVACY_SCREEN, false)
            val canTogglePrivacy = state == LiveStreamService.STATUS_STREAMING
            privacyScreenButton.text = if (privacyEnabled) "DESATIVAR TELA SEGURA" else "ATIVAR TELA SEGURA"
            privacyScreenButton.isEnabled = canTogglePrivacy
            privacyScreenButton.alpha = if (canTogglePrivacy) 1f else 0.45f
            privacyScreenButton.background = rounded(
                if (privacyEnabled) Color.rgb(132, 55, 68) else Color.rgb(73, 48, 59),
                10
            )
        }
    }

    private fun saveDocument() = repository.save(document)

    private fun chip(text: String, action: (() -> Unit)? = null, highlighted: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 10f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(if (highlighted) Color.rgb(11, 33, 29) else textPrimary)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = rounded(if (highlighted) accent else panelRaised, 9)
            isClickable = action != null
            isFocusable = action != null
            action?.let { setOnClickListener { it() } }
        }

    private fun miniButton(text: String, danger: Boolean = false, action: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(if (danger) Color.rgb(255, 150, 150) else textPrimary)
            setPadding(dp(7), dp(7), dp(7), dp(7))
            background = rounded(if (danger) Color.rgb(64, 35, 43) else panelRaised, 8)
            setOnClickListener { action() }
        }

    private fun label(text: String, size: Int, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }

    private fun rounded(color: Int, radius: Int, strokeColor: Int = Color.TRANSPARENT): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (strokeColor != Color.TRANSPARENT) setStroke(dp(1), strokeColor)
        }

    private fun margins(top: Int = 0, bottom: Int = 0, start: Int = 0, end: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(top)
            bottomMargin = dp(bottom)
            marginStart = dp(start)
            marginEnd = dp(end)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    companion object {
        private const val REQUEST_IMAGE = 4102
        private const val REQUEST_BACKGROUND_IMAGE = 4105
        private const val REQUEST_SCREEN_CAPTURE = 4103
        private const val REQUEST_AUDIO_PERMISSION = 4104
        private const val REQUEST_PRIVACY_SCREEN_IMAGE = 4106
    }
}
