package io.github.mauriciogamedev.livestudio.stream

import android.content.Context

/** Persists the URI of the image selected for the outgoing privacy screen. */
class PrivacyScreenImageStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun load(): String? = preferences.getString(KEY_IMAGE_URI, null)?.takeIf { it.isNotBlank() }

    fun save(uri: String) {
        preferences.edit().putString(KEY_IMAGE_URI, uri).apply()
    }

    fun clear() {
        preferences.edit().remove(KEY_IMAGE_URI).apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "live_studio_privacy_screen"
        const val KEY_IMAGE_URI = "custom_image_uri"
    }
}
