package io.github.mauriciogamedev.livestudio.stream

import android.media.AudioAttributes
import android.media.AudioPlaybackCaptureConfiguration
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.RequiresApi
import com.pedro.encoder.Frame
import com.pedro.encoder.input.audio.GetMicrophoneData
import com.pedro.encoder.input.audio.MicrophoneManager
import com.pedro.encoder.input.sources.audio.AudioSource

/**
 * Captures eligible internal playback without creating an AudioRecord for the physical microphone.
 *
 * RECORD_AUDIO permission is still required by Android for AudioPlaybackCapture itself.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class InternalPlaybackAudioSource(
    private val mediaProjection: MediaProjection
) : AudioSource(), GetMicrophoneData {

    private val microphone = MicrophoneManager(this)
    private var callbackThread: HandlerThread? = null
    private val projectionCallback = object : MediaProjection.Callback() {}

    override fun create(
        sampleRate: Int,
        isStereo: Boolean,
        echoCanceler: Boolean,
        noiseSuppressor: Boolean
    ): Boolean = true

    override fun start(getMicrophoneData: GetMicrophoneData) {
        this.getMicrophoneData = getMicrophoneData
        if (microphone.isRunning) return

        val thread = HandlerThread("LiveStudioInternalPlayback").apply { start() }
        callbackThread = thread
        try {
            mediaProjection.registerCallback(projectionCallback, Handler(thread.looper))
            val configuration = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()

            val created = microphone.createInternalMicrophone(
                configuration,
                sampleRate,
                isStereo,
                echoCanceler,
                noiseSuppressor
            )
            check(created) { "Não foi possível preparar a captura do áudio interno do jogo." }
            microphone.start()
        } catch (error: Exception) {
            runCatching { mediaProjection.unregisterCallback(projectionCallback) }
            thread.quitSafely()
            callbackThread = null
            this.getMicrophoneData = null
            throw error
        }
    }

    override fun stop() {
        getMicrophoneData = null
        runCatching { microphone.stop() }
        runCatching { mediaProjection.unregisterCallback(projectionCallback) }
        callbackThread?.quitSafely()
        callbackThread = null
    }

    override fun isRunning(): Boolean = microphone.isRunning

    override fun release() {
        stop()
    }

    override fun inputPCMData(frame: Frame) {
        getMicrophoneData?.inputPCMData(frame)
    }
}
