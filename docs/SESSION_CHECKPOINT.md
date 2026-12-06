# Session Checkpoint

## Current milestone

`0.1.0 — Scene editor foundation`

## Implemented in this starter

- Android app skeleton and GitHub Actions debug build workflow.
- Scene/layer data model and local JSON persistence.
- 16:9 and 9:16 scene selection.
- Text, web, image, QR, chat URL and capture-placeholder layer creation.
- WebView/image/QR preview renderers.
- Drag positioning and pinch resizing in the preview.
- Visibility, lock, delete, z-order and scene switching controls.

## Not yet implemented

- Real MediaProjection screen capture.
- Internal game audio and microphone capture/mixing.
- Camera source.
- Off-screen scene compositor.
- H.264/AAC encoding.
- RTMP/RTMPS transport and Restream connection.
- Screensaver/privacy scene.
- Chat provider adapters and stream chat authentication.
- Automated unit/instrumentation tests.

## Validation status

Source scaffold generated locally. No Android SDK/Gradle installation is available in the generation environment, so the APK has not yet been compiled or tested on the Galaxy S21 FE. The first GitHub Actions run is the required build gate.

## Next steps

1. Put this starter in its own repository and run the Android Debug APK workflow.
2. Fix any build issues from the first CI run.
3. Add unit tests for scene serialization and geometry.
4. Add a proper source-properties panel and per-scene rename/duplicate/delete.
5. Implement the MediaProjection permission/session flow.
6. Prototype the off-screen compositor before connecting encoding or RTMP.
