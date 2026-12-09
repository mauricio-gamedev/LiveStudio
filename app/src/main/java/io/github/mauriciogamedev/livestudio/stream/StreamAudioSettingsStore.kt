package io.github.mauriciogamedev.livestudio.stream

import android.content.Context

/**
 * Persists pre-live audio choices without storing or exposing streaming credentials.
 */
class StreamAudioSettingsStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    fun isMicrophoneEnabled(): Boolean = preferences.getBoolean(KEY_MICROPHONE_ENABLED, true)

    fun setMicrophoneEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_MICROPHONE_ENABLED, enabled).apply()
    }

    companion object {
        private const val PREFERENCES_NAME = "live_studio_audio_settings"
        private const val KEY_MICROPHONE_ENABLED = "microphone_enabled"
    }
}
