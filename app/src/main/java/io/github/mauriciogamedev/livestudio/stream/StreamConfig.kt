package io.github.mauriciogamedev.livestudio.stream

import android.net.Uri

data class StreamConfig(
    val serverUrl: String,
    val streamKey: String,
    val width: Int = 720,
    val height: Int = 1280,
    val framesPerSecond: Int = 30,
    val keyFrameIntervalSeconds: Int = 2,
    val videoBitrateBps: Int = 2_800_000,
    val minimumVideoBitrateBps: Int = 1_000_000,
    val audioBitrateBps: Int = 128_000,
    val bitrateProbeIntervalSeconds: Int = 1_800
) {
    fun buildEndpoint(): String {
        val server = serverUrl.trim().trimEnd('/')
        val key = streamKey.trim().trim('/')
        require(server.startsWith("rtmp://", ignoreCase = true) ||
            server.startsWith("rtmps://", ignoreCase = true)) {
            "Use um endereço rtmp:// ou rtmps://."
        }
        require(Uri.parse(server).host?.isNotBlank() == true) {
            "O endereço do servidor não é válido."
        }
        require(key.isNotBlank()) { "A chave de transmissão está vazia." }
        require(!server.contains('?') && !server.contains('#')) {
            "Informe o endereço do servidor sem parâmetros extras."
        }
        return server + "/" + key
    }
}

enum class StreamState {
    IDLE, PREPARING, CONNECTING, STREAMING, STOPPING, ERROR
}
