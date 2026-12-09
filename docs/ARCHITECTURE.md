# Architecture

## Current scene editor

- data/SceneModel.kt: scenes and normalized source layers.
- data/SceneRepository.kt: local JSON persistence and migration of v0.1 capture-layer geometry.
- editor/ScenePreviewView.kt: scene preview, source wrappers and a dedicated touch surface for editing.
- MainActivity.kt: source picker, scenes, layer panel, RTMP settings and capture consent.

Scene dimensions are normalized to the canvas. A portrait TikTok canvas is 9:16; the screen/game layer is 16:9 inside it. The selected layer can be centered on both axes with one action. Images can be imported as ordinary overlays or as a full-bleed background; backgrounds use CENTER_CROP without distorting the source and are inserted at the back of the stack. Image overlays keep FIT_CENTER and expose direct size controls plus the resize handle. The editor uses one-finger drag for move and a visible corner handle for ratio-preserving resize. Web/chat page zoom is stored separately from layer geometry and controlled with editor buttons or a two-finger pinch. The layer list is displayed front-to-back; its actions move a source one step, bring it to the front, or send it to the back. Scene.layers is ordered back-to-front, and the preview renders later entries above earlier entries.

## Current capture and transport path

MainActivity stores the pre-live microphone choice, requests the audio permission required by the selected audio path and MediaProjection consent, then starts LiveStreamService with the one-time result token, microphone choice and measured editor-canvas dimensions.

LiveStreamService obtains MediaProjection once per session and shares it with AudioPlaybackCapture plus one landscape capture VirtualDisplay. On Android 10+, microphone-on uses MixAudioSource; microphone-off uses a dedicated internal-playback-only AudioSource that does not open the physical microphone. On earlier Android versions, microphone-off uses NoAudioSource. SceneCompositor receives those frames through ImageReader and draws them only inside the selected CAPTURE layer. The completed scene is rendered into RootEncoder's NoVideoSource SurfaceTexture; the editor Activity is not used as an encoder source.

Web/chat snapshots are rendered at the same pixel viewport dimensions as the corresponding editor preview layer before being scaled into the 720 × 1280 output. This keeps responsive CSS layout and stored content zoom consistent across both renderers.

The privacy control is available in the app's stream panel and as an action in the foreground notification. It replaces the complete outgoing frame with either a user-selected image (FIT_CENTER, no crop, aspect ratio preserved) or the built-in safe slate. On Android 10+, the active audio source changes from microphone-plus-playback to internal-playback-only, so the physical microphone is blocked while compatible game/media audio continues. Before Android 10, the privacy slate sends no audio because internal playback capture is unavailable. The image URI is stored locally with a persistable document-provider grant and can be updated during an active session. Restoring the scene creates a fresh audio source matching the saved microphone preference; the RTMP session is not restarted.

## Stream stability and sustained 60 FPS output (1.0.0)

The publisher prefers 720 × 1280 at 60 FPS. The initial video target is 3.8 Mb/s, the adaptive ceiling is 4.5 Mb/s, the floor is 1.6 Mb/s, and AAC remains 128 kb/s. If MediaCodec rejects 720p60 during preparation, the service retries preparation at 720p30 with a 2.8 Mb/s initial target and 1.0–3.5 Mb/s adaptive range.

The SceneCompositor schedules against a rational frame timeline derived from the configured FPS; at 60 FPS it distributes deadlines across 16/17 ms rather than rounding every frame to a fixed interval. ImageReader capture copies at the active output cadence. The actual compositor FPS, per-second RTMP-sent video FPS, missed render deadlines and Android thermal status are recorded to distinguish renderer/encoder limits from network pressure or thermal throttling.

StableBitrateController replaces RootEncoder's fixed-ceiling QueueAwareBitrateAdapter. A single short congestion sample does not immediately lower quality. Sustained congestion for two samples, high queue occupancy, long queued duration or newly dropped packets lower video bitrate in bounded steps. Eight healthy samples recover it gradually, with a cooldown between adjustments. This avoids keeping a transiently reduced bitrate ceiling for 30 minutes.

RootEncoder's default outbound queue capacity remains 400 media packets. The queue size, packet count, estimated queued duration and congestion percentage are monitored. Increasing this queue blindly can hold more stale frames and increase latency; the sender-side delay cache is not enabled because it cannot change the viewer playback buffer. Up to three automatic RTMP reconnection attempts are configured for transient connection failures. A connected sender still cannot control the playback buffer or rendition selection inside TikTok, Restream or the viewer.

The microphone preference is saved locally and applied at session creation. Disabling it on Android 10+ selects an internal-playback-only audio source, preserving compatible game audio without starting the physical microphone capture. Restoring the privacy slate uses the same selected audio path, so voice remains excluded while the microphone preference is off.

## Output diagnostics (0.8.0–1.0.0)

While streaming, the app reports measured outgoing bitrate and current video target, sender queue size expressed as an estimated queued duration, queued packet count and capacity, queue congestion percentage, RootEncoder's insufficient/sufficient throughput classification, dropped RTMP packets, compositor FPS, RTMP-sent FPS, last render duration, missed render deadlines and Android thermal severity. These are sender-side diagnostics. They do not expose or change the receiver's playback buffer or platform-selected playback rendition. The sender-side delay cache is intentionally not enabled because it adds latency before sending rather than enlarging the viewer playback buffer.

## Compositor allocation and capture pacing (0.9.0)

The virtual display may produce frames faster than the RTMP output cadence. The compositor continues calling acquireLatestImage to drain stale ImageReader buffers, but only copies pixel data at the active 30/60 FPS output cadence. ImageReader retains two buffers, and the reusable RGBA ByteBuffer avoids allocating a wrapper for every capture frame. A frame is only published when every row was copied successfully.

The visible layer list and its destination rectangles are computed once per session. Static image source/destination rectangles and text StaticLayouts are cached before the first output frame. Paint objects used by the safe slate and capture placeholder are reused. This moves repeated geometry/layout work out of the real-time render loop and reduces allocation/GC pressure without changing the 720 × 1280 output size.

## Explicit remaining gap

The scene compositor draws backgrounds, images, text, QR codes, Web/chat snapshots and the 16:9 capture rectangle into a separate encoder surface. The editor UI is isolated from outgoing video. Web/chat are snapshotted periodically and need device validation; protected or hardware-overlay web content may not be available through snapshots.

## Android capture rules

- Screen capture is user-consented for each session.
- The MediaProjection token is used once; its callback releases resources when Android or the user ends the session.
- The foreground service declares mediaProjection and microphone types.
- Internal playback audio is subject to AudioPlaybackCapture eligibility and source-app policy.
- The capture session remains distinct from the editor preview.

## Planned radio-mode foundation

Keep the radio player and mixer independent from MediaProjection and the game-capture source. The initial implementation should use user-selected local files through Android's document provider, a queue/playback controller, independent music and microphone gain, and now-playing metadata/artwork. For RTMP targets that require video, render the chosen artwork or radio scene through the same compositor while the audio pipeline carries the program mix. This is a roadmap item only; no radio player is included in 0.7.0.

## Next modules

1. Validate the compositor on the Galaxy S21 FE and confirm the TikTok/Restream output contains only scene content.
2. Improve WebView snapshot fidelity and add dynamic scene updates while streaming.
3. Add camera and independent audio controls / meters.
4. Improve WebView snapshot fidelity for protected or hardware-rendered web content.
5. Add chat providers and local recording.
