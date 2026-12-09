package io.github.mauriciogamedev.livestudio.capture

/**
 * MediaProjection permission is requested by an Activity at runtime.
 * A MediaProjection instance and its foreground service will be added with
 * the capture pipeline milestone; this type intentionally does not pretend
 * that screen capture is already implemented.
 */
object CapturePermissionContract {
    const val REQUEST_CODE = 4101
}
