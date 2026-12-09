package io.github.mauriciogamedev.livestudio.data

import java.util.UUID

enum class LayerKind(val label: String) {
    TEXT("Texto"),
    WEB("Página web"),
    IMAGE("Imagem"),
    QR("Código QR"),
    CAPTURE("Captura de tela"),
    CHAT("Chat")
}

data class SceneLayer(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    val kind: LayerKind,
    var content: String = "",
    var centerX: Float = 0.5f,
    var centerY: Float = 0.5f,
    var width: Float = 0.48f,
    var height: Float = 0.22f,
    var visible: Boolean = true,
    var locked: Boolean = false,
    var contentZoom: Float = 1f,
    var fillsCanvas: Boolean = false
)

data class Scene(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var portrait: Boolean = true,
    val layers: MutableList<SceneLayer> = mutableListOf()
)

data class StudioDocument(
    val scenes: MutableList<Scene> = mutableListOf(Scene(name = "Cena 1")),
    var selectedSceneId: String = ""
) {
    init {
        if (selectedSceneId.isBlank() && scenes.isNotEmpty()) {
            selectedSceneId = scenes.first().id
        }
    }

    fun selectedScene(): Scene? = scenes.firstOrNull { it.id == selectedSceneId }
}
