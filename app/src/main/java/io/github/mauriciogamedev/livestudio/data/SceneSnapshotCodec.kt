package io.github.mauriciogamedev.livestudio.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Small immutable-in-time scene payload used to hand the selected editor scene
 * to the foreground streaming service. The service never reads the activity UI.
 */
object SceneSnapshotCodec {

    fun encode(scene: Scene): String {
        val root = JSONObject()
            .put("id", scene.id)
            .put("name", scene.name)
            .put("portrait", scene.portrait)
        val layers = JSONArray()
        scene.layers.forEach { layer ->
            layers.put(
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
                    .put("contentZoom", layer.contentZoom)
                    .put("fillsCanvas", layer.fillsCanvas)
            )
        }
        root.put("layers", layers)
        return root.toString()
    }

    fun decode(raw: String?): Scene? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(raw)
            val scene = Scene(
                id = root.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                name = root.optString("name", "Cena da transmissão"),
                portrait = root.optBoolean("portrait", true)
            )
            val layers = root.optJSONArray("layers") ?: JSONArray()
            for (index in 0 until layers.length()) {
                val item = layers.optJSONObject(index) ?: continue
                val kind = runCatching {
                    LayerKind.valueOf(item.optString("kind"))
                }.getOrNull() ?: continue
                scene.layers.add(
                    SceneLayer(
                        id = item.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                        name = item.optString("name", kind.label),
                        kind = kind,
                        content = item.optString("content"),
                        centerX = item.optDouble("centerX", 0.5).toFloat().coerceIn(0f, 1f),
                        centerY = item.optDouble("centerY", 0.5).toFloat().coerceIn(0f, 1f),
                        width = item.optDouble("width", 0.48).toFloat().coerceIn(0.05f, 1f),
                        height = item.optDouble("height", 0.22).toFloat().coerceIn(0.05f, 1f),
                        visible = item.optBoolean("visible", true),
                        locked = item.optBoolean("locked", false),
                        contentZoom = item.optDouble("contentZoom", 1.0).toFloat().coerceIn(0.5f, 3f),
                        fillsCanvas = item.optBoolean("fillsCanvas", false)
                    )
                )
            }
            scene
        }.getOrNull()
    }
}
