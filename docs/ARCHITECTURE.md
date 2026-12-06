# Architecture

## Current scene editor

- data/SceneModel.kt: scenes and normalized source layers.
- data/SceneRepository.kt: local JSON persistence and migration of v0.1 capture-layer geometry.
- editor/ScenePreviewView.kt: scene preview, source wrappers and a dedicated touch surface for editing.
- MainActivity.kt: source picker, scenes, layer panel, RTMP settings and capture consent.

Scene dimensions are normalized to the canvas. A portrait TikTok canvas is 9:16; the screen/game layer is 16:9 inside it. The selected layer can be centered on both axes with one action. Images can be imported as ordinary overlays or as a full-bleed background; backgrounds use CENTER_CROP without distorting the source and are inserted at the back of the stack. Image overlays keep FIT_CENTER and expose direct size controls plus the resize handle. The editor uses one-finger drag for move and a visible corner handle for ratio-preserving resize. Web/chat page zoom is stored separately from layer geometry and controlled with editor buttons or a two-finger pinch. The layer list is displayed front-to-back; its actions move a source one step, bring it to the front, or send it to the back. Scene.layers is ordered back-to-front, and the preview renders later entries above earlier entries.

## Current capture and transport path

MainActivity requests microphone permission and MediaProjection consent, then starts LiveStreamService with the one-time result token and the measured pixel dimensions of the editor canvas.

LiveStreamService obtains MediaProjection once per session and shares it with AudioPlaybackCapture plus one landscape capture VirtualDisplay. SceneCompositor receives those frames through ImageReader and draws them only inside the selected CAPTURE layer. The completed scene is rendered into RootEncoder's NoVideoSource SurfaceTexture; the editor Activity is not used as an encoder source.

Web/chat snapshots are rendered at the same pixel viewport dimensions as the corresponding editor preview layer before being scaled into the 720 × 1280 output. This keeps responsive CSS layout and stored content zoom consistent across both renderers.

The privacy control is available in the app's stream panel and as an action in the foreground notification. It replaces the complete outgoing frame with either a user-selected image (FIT_CENTER, no crop, aspect ratio preserved) or the built-in safe slate, and swaps the active audio source for NoAudioSource. The image URI is stored locally with a persistable document-provider grant and can be updated during an active session. Restoring the scene creates a fresh microphone/mixed source; the RTMP session is not restarted.

## Explicit remaining gap

The scene compositor draws backgrounds, images, text, QR codes, Web/chat snapshots and the 16:9 capture rectangle into a separate encoder surface. The editor UI is isolated from outgoing video. Web/chat are snapshotted periodically and need device validation; protected or hardware-overlay web content may not be available through snapshots.

## Android capture rules

- Screen capture is user-consented for each session.
- The MediaProjection token is used once; its callback releases resources when Android or the user ends the session.
- The foreground service declares mediaProjection and microphone types.
- Internal playback audio is subject to AudioPlaybackCapture eligibility and source-app policy.
- The capture session remains distinct from the editor preview.

## Planned radio-mode foundation

Keep the radio player and mixer independent from MediaProjection and the game-capture source. The initial implementation should use user-selected local files through Android's document provider, a queue/playback controller, independent music and microphone gain, and now-playing metadata/artwork. For RTMP targets that require video, render the chosen artwork or radio scene through the same compositor while the audio pipeline carries the program mix. This is a roadmap item only; no radio player is included in 0.6.0.

## Next modules

1. Validate the compositor on the Galaxy S21 FE and confirm the TikTok/Restream output contains only scene content.
2. Improve WebView snapshot fidelity and add dynamic scene updates while streaming.
3. Add camera and independent audio controls / meters.
4. Improve WebView snapshot fidelity for protected or hardware-rendered web content.
5. Add chat providers and local recording.
