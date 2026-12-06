package io.github.mauriciogamedev.livestudio.stream

data class StreamConfig(
    val serverUrl: String,
    val streamKey: String,
    val width: Int = 1280,
    val height: Int = 720,
    val framesPerSecond: Int = 30,
    val videoBitrateBps: Int = 4_000_000,
    val audioBitrateBps: Int = 128_000
)

enum class StreamState {
    IDLE, PREPARING, STREAMING, STOPPING, ERROR
}
