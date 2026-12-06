package io.github.mauriciogamedev.livestudio

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.mauriciogamedev.livestudio.data.LayerKind
import io.github.mauriciogamedev.livestudio.data.Scene
import io.github.mauriciogamedev.livestudio.data.SceneLayer
import io.github.mauriciogamedev.livestudio.data.SceneRepository
import io.github.mauriciogamedev.livestudio.data.StudioDocument
import io.github.mauriciogamedev.livestudio.editor.ScenePreviewView

class MainActivity : Activity() {
    private lateinit var repository: SceneRepository
    private lateinit var document: StudioDocument
    private lateinit var preview: ScenePreviewView
    private lateinit var layersContainer: LinearLayout
    private lateinit var scenesContainer: LinearLayout
    private var selectedLayerId: String? = null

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

    override fun onPause() {
        super.onPause()
        saveDocument()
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

        content.addView(label("Toque em uma camada para selecionar. Arraste para mover e use dois dedos para redimensionar.", 11, textSecondary), margins(top = 8, bottom = 16))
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
        row.addView(chip("PRÉ-VERSÃO 0.1", null, highlighted = true))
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
        box.addView(label("PRÓXIMO MÓDULO", 10, accent, bold = true))
        box.addView(label("Compositor de saída + captura MediaProjection + motor RTMP/RTMPS", 13, textPrimary, bold = true), margins(top = 6))
        box.addView(label("Esta primeira base já edita e salva camadas de cena. A transmissão ainda não está conectada.", 11, textSecondary), margins(top = 5))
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

    private fun pickImage() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_IMAGE)
    }

    @Deprecated("The simple picker callback is retained for broad Android compatibility in this starter.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_IMAGE && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            addLayer(SceneLayer(name = "Imagem", kind = LayerKind.IMAGE, content = uri.toString(), width = 0.45f, height = 0.34f))
        }
    }

    private fun addCaptureLayer() {
        addLayer(
            SceneLayer(
                name = "Captura de tela",
                kind = LayerKind.CAPTURE,
                content = "capture-source-pending",
                width = 0.62f,
                height = 0.34f
            )
        )
        toast("Camada criada. A captura real será conectada ao serviço MediaProjection na próxima etapa.")
    }

    private fun addLayer(layer: SceneLayer) {
        val scene = document.selectedScene() ?: return
        scene.layers.add(layer)
        selectedLayerId = layer.id
        saveDocument()
        refreshEditor()
    }

    private fun setSceneAspect(portrait: Boolean) {
        document.selectedScene()?.portrait = portrait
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
        if (scene.layers.isEmpty()) {
            layersContainer.addView(label("Nenhuma camada adicionada. Escolha uma fonte acima para começar.", 12, textSecondary), margins(top = 8, bottom = 8))
            return
        }

        scene.layers.asReversed().forEach { layer ->
            val isSelected = layer.id == selectedLayerId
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
            info.addView(label(layer.kind.label + if (layer.locked) " • bloqueada" else "", 9, textSecondary), margins(top = 2))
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
    }
}
