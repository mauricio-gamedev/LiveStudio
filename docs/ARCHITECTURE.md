# Architecture

## Current editor foundation

`data/SceneModel.kt` defines scenes and source layers. `SceneRepository` serializes the document locally. `ScenePreviewView` creates a preview view for each layer and maps normalized geometry to the preview canvas. `MainActivity` provides scene selection and layer editing controls.

The scene model is intentionally independent of any future video encoder. A later compositor can read the same model and render each source into a shared output surface.

## Target pipeline

```text
Scene document
  ├─ Screen/game capture
  ├─ WebView/widget sources
  ├─ Text and image sources
  ├─ QR and chat sources
  ├─ Camera and media sources
  └─ Future avatars/effects
          ↓
Scene compositor (EGL/OpenGL or another measured rendering path)
          ↓
Video encoder (MediaCodec / H.264)
Audio capture + mixer (AudioPlaybackCapture where allowed + microphone)
          ↓
Audio encoder (AAC)
          ↓
RTMP/RTMPS transport
          ↓
Restream → TikTok
```

## Module boundaries

- `data`: scene, layer, project persistence, schema migration.
- `editor`: preview canvas, layer selection and manipulation, source property panels.
- `capture`: MediaProjection session, permission result, virtual display, lifecycle.
- `audio`: playback capture, microphone, mixing, level meters, mute/monitor controls.
- `compositor`: source textures, transforms, alpha, z-order, frame clock, output surface.
- `encoder`: H.264/AAC configuration, timestamps, bitrate and keyframe control.
- `stream`: RTMP/RTMPS connection, reconnect strategy, statistics and stream state.
- `privacy`: screensaver/privacy scene and notification/permission UX.

## Rendering rules

- Keep scene geometry normalized (0.0–1.0) so scenes can adapt to multiple output sizes.
- Use one consistent z-order definition in the editor and stream compositor.
- Avoid capturing the Android editor UI as a substitute for composing sources.
- WebView sources require lifecycle management and should not be recreated on every drag operation.
- For the final output, render off-screen; system overlay windows are not the stream canvas.

## Capture and audio

MediaProjection is a separate user-consented capture session. Internal audio capture depends on Android's playback-capture eligibility and source-app policy; microphone capture is a separate input. Neither limitation changes the scene-editor architecture.

## Streaming

Keep server URL, stream key, encoder settings, and network state out of scene-layer data. Stream credentials must be handled as secrets and excluded from logs and repository commits.
