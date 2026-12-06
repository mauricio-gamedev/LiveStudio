# Architecture

## Current scene editor

- data/SceneModel.kt: scenes and normalized source layers.
- data/SceneRepository.kt: local JSON persistence and migration of v0.1 capture-layer geometry.
- editor/ScenePreviewView.kt: scene preview, source wrappers and a dedicated touch surface for editing.
- MainActivity.kt: source picker, scenes, layer panel, RTMP settings and capture consent.

Scene dimensions are normalized to the canvas. A portrait TikTok canvas is 9:16; the screen/game layer is 16:9 inside it. The selected layer can be centered on both axes with one action. Images can be imported as ordinary overlays or as a full-bleed background; backgrounds use CENTER_CROP without distorting the source and are inserted at the back of the stack. Image overlays keep FIT_CENTER and expose direct size controls plus the resize handle. The editor uses one-finger drag for move and a visible corner handle for ratio-preserving resize. Web/chat page zoom is stored separately from layer geometry and controlled with editor buttons or a two-finger pinch. The layer list is displayed front-to-back; its actions move a source one step, bring it to the front, or send it to the back. Scene.layers is ordered back-to-front, and the preview renders later entries above earlier entries.

## Current capture and transport path

MainActivity requests microphone permission and MediaProjection consent, then starts LiveStreamService with the one-time result token.

LiveStreamService obtains MediaProjection once for the session, feeds ScreenSource into RootEncoder, mixes internal playback plus microphone on Android 10+ where available, encodes H.264/AAC and publishes via RTMP/RTMPS.

## Explicit remaining gap

The first RTMP milestone streams the Android display directly. It does not yet composite the editor's WebView, text, image, QR, chat and capture-layer model into the transmitted frames. The next rendering milestone must build an off-screen compositor from the same Scene and SceneLayer model and feed that output to the encoder.

## Android capture rules

- Screen capture is user-consented for each session.
- The MediaProjection token is used once; its callback releases resources when Android or the user ends the session.
- The foreground service declares mediaProjection and microphone types.
- Internal playback audio is subject to AudioPlaybackCapture eligibility and source-app policy.
- The capture session remains distinct from the editor preview.

## Next modules

1. Off-screen scene compositor with matching 16:9 / 9:16 canvas geometry.
2. Route the composed surface to H.264/AAC instead of full-device display capture.
3. Add camera and independent audio controls / meters.
4. Add chat providers, privacy scene and local recording.
