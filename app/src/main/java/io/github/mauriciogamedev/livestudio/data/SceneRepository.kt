package io.github.mauriciogamedev.livestudio.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class SceneRepository(context: Context) {
    private val prefs = context.getSharedPreferences("live_studio_document", Context.MODE_PRIVATE)

    fun load(): StudioDocument {
        val raw = prefs.getString(KEY_DOCUMENT, null) ?: return StudioDocument()
        return runCatching {
            val root = JSONObject(raw)
            val sceneArray = root.optJSONArray("scenes") ?: JSONArray()
            val scenes = mutableListOf<Scene>()
            for (i in 0 until sceneArray.length()) {
                val sceneJson = sceneArray.getJSONObject(i)
                val scene = Scene(
                    id = sceneJson.optString("id"),
                    name = sceneJson.optString("name", "Cena ${i + 1}"),
                    portrait = sceneJson.optBoolean("portrait", false)
                )
                val layerArray = sceneJson.optJSONArray("layers") ?: JSONArray()
                for (j in 0 until layerArray.length()) {
                    val layerJson = layerArray.getJSONObject(j)
                    val kind = runCatching {
                        LayerKind.valueOf(layerJson.optString("kind"))
                    }.getOrDefault(LayerKind.TEXT)
                    val layer = SceneLayer(
                            id = layerJson.optString("id"),
                            name = layerJson.optString("name", kind.label),
                            kind = kind,
                            content = layerJson.optString("content"),
                            centerX = layerJson.optDouble("centerX", 0.5).toFloat(),
                            centerY = layerJson.optDouble("centerY", 0.5).toFloat(),
                            width = layerJson.optDouble("width", 0.48).toFloat(),
                            height = layerJson.optDouble("height", 0.22).toFloat(),
                            visible = layerJson.optBoolean("visible", true),
                            locked = layerJson.optBoolean("locked", false),
                            contentZoom = layerJson.optDouble("contentZoom", 1.0).toFloat().coerceIn(0.5f, 3.0f),
                            fillsCanvas = layerJson.optBoolean("fillsCanvas", false)
                        )
                    if (
                        layer.kind == LayerKind.CAPTURE &&
                        kotlin.math.abs(layer.width - 0.62f) < 0.01f &&
                        kotlin.math.abs(layer.height - 0.34f) < 0.01f
                    ) {
                        layer.width = 0.90f
                        layer.height = if (scene.portrait) 0.285f else 0.90f
                    }
                    scene.layers.add(layer)
                }
                scenes.add(scene)
            }
            if (scenes.isEmpty()) scenes.add(Scene(name = "Cena 1"))
            StudioDocument(scenes, root.optString("selectedSceneId", scenes.first().id))
                .also { if (it.selectedScene() == null) it.selectedSceneId = scenes.first().id }
        }.getOrElse { StudioDocument() }
    }

    fun save(document: StudioDocument) {
        val root = JSONObject()
        root.put("documentVersion", 4)
        root.put("selectedSceneId", document.selectedSceneId)
        val sceneArray = JSONArray()
        document.scenes.forEach { scene ->
            val sceneJson = JSONObject()
                .put("id", scene.id)
                .put("name", scene.name)
                .put("portrait", scene.portrait)
            val layerArray = JSONArray()
            scene.layers.forEach { layer ->
                layerArray.put(
                    JSONObject()
                        .put("id", layer.id)
                        .put("name", layer.name)
                        .put("kind", layer.kind.name)
                        .put("content", layer.content)
                        .put("centerX", layer.centerX)
                        .put("centerY", layer.centerY)
                        .put("width", layer.width)
                        .put("height", layer.height)
                        .put("visible", layer.visible)
                        .put("locked", layer.locked)
                        .put("contentZoom", layer.contentZoom.coerceIn(0.5f, 3.0f))
                        .put("fillsCanvas", layer.fillsCanvas)
                )
            }
            sceneJson.put("layers", layerArray)
            sceneArray.put(sceneJson)
        }
        root.put("scenes", sceneArray)
        prefs.edit().putString(KEY_DOCUMENT, root.toString()).apply()
    }

    private companion object {
        const val KEY_DOCUMENT = "document_v1"
    }
}
