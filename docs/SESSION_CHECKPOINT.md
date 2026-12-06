# Session Checkpoint

## Current milestone

0.6.0 — Custom privacy artwork and persistent update signing

## Implemented

- New scenes default to portrait 9:16, matching the TikTok live target.
- Capture layers are horizontal 16:9 in both portrait and landscape scene modes.
- Existing v0.1 default capture placeholders migrate to the new geometry.
- Editor interaction uses one-finger drag to move and a visible bottom-right handle to resize while preserving aspect.
- Web and chat sources have independent content zoom from 50% to 300%, using plus/minus/reset controls or a two-finger pinch. The zoom value is persisted per layer and does not change the layer bounds.
- The layer list is presented from front to back, supports one-step up/down movement, and provides direct "bring to front" / "send to back" actions. New visual sources are inserted at the front unless they are explicitly backgrounds; persisted Scene.layers order remains back-to-front.
- Any selected layer can be centered horizontally and vertically; capture has a dedicated centralize action.
- Image sources can be imported as regular overlays or full-bleed backgrounds. Background mode uses CENTER_CROP and inserts the image at the bottom of the stack; the source aspect ratio is preserved and excess edges are cropped.
- Image overlays support size +/- controls as well as the resize handle. Resize bounds allow a source to cover the full canvas.
- RTMP/RTMPS server URL and stream key configuration is connected to MainActivity.
- Credentials are encrypted with AES-GCM using a non-exportable Android Keystore key.
- Foreground service captures the display into an ImageReader input and renders its frames only inside the selected CAPTURE layer.
- SceneCompositor draws the complete 720 × 1280 scene into RootEncoder's NoVideoSource SurfaceTexture. Back-to-front order is respected for backgrounds, capture, images, text, QR and Web/chat snapshots; the Live Studio Activity is not the encoder source.
- The editor canvas pixel width/height are passed into the service. Off-screen Web/chat views are measured at the exact editor viewport size before their snapshots are scaled into the output scene, aligning responsive layout and page zoom with the preview.
- Privacy screen can be toggled from the stream panel or the persistent foreground notification. It replaces the entire outgoing video with a neutral slate and changes the audio source to NoAudioSource; the RTMP session stays active. Disabling it restores a fresh mixed-audio or microphone source.
- The user can choose, preview, replace or clear a custom privacy image. Its URI is stored locally with persistable read access and sent to the active service; the compositor displays the complete image in FIT_CENTER without cropping or stretching.
- The 0.6.0 update channel uses package suffix `.preview.fixed` and a dedicated persistent PKCS#12 signing key. Push builds require three GitHub Actions secrets; PR builds do not receive the private key and their APKs are not valid update artifacts.
- The 0.5.0 package remains installed separately. The new 0.6.0 package starts with its own local scenes/config; future 0.6.x updates will install over the same package without uninstalling.
- Initial publisher profile is 720 × 1280 at 30 FPS; internal game audio is attempted with microphone on Android 10+ and remains subject to each game's capture policy.

## Explicit limitations

- The compositor has not yet been validated on the physical Galaxy S21 FE or with an end-to-end Restream/TikTok live.
- Web/chat content is snapshotted periodically; DRM, secure video surfaces and some hardware-rendered content may not be available through View.draw.
- The new privacy slate and audio mute path compile but still need physical S21 FE verification, including notification action behavior while a game is foregrounded.
- Camera, local recording, chat provider authentication and audio meters are not implemented.
- Radio mode is documented as a future separate audio pipeline; local playlist playback, mixing and now-playing artwork are not implemented in 0.6.0.
- No physical S21 FE end-to-end Restream/TikTok test has been performed by this development run.

## Preview install identity

- This expansion uses `io.github.mauriciogamedev.livestudio.preview.fixed`, separate from 0.5.0. This avoids an install-signature conflict and preserves the prior package and its data; the new package starts with its own local scene document. It is signed with the persistent key described in `docs/ANDROID_SIGNING.md`.

## Validation

GitHub Actions is the build gate. Push builds require the persistent signing secrets and resolve RootEncoder 2.8.1 from JitPack. PR builds use a temporary CI key and are not installable updates. Install and test on the Galaxy S21 FE before treating RTMP, privacy-artwork and capture behavior as device-validated.

## Next steps

1. Confirm CI build and inspect the generated APK.
2. Test RTMP with Restream credentials, then verify TikTok receives only the scene layers and not the editor or Android system UI.
3. Test capture centering and confirm the source remains horizontal 16:9 inside the 9:16 canvas.
4. Test full-bleed background image cropping and normal image-overlay resizing on device.
5. Test WebView and chat zoom at 50%, 100% and 300% in preview and on a private Restream test.
6. Verify the safe slate from the in-app button and from the foreground notification while the game is in front; confirm audio is muted and restored.
7. Confirm the RTMP session remains connected during privacy toggles and that no scene layer is exposed while the slate is active.
8. Confirm the custom privacy image persists after closing/reopening the app and survives a live session restart.
9. Configure the GitHub Actions repository secrets and verify two successive 0.6.x APKs update in place with the fixed signing certificate.
10. Implement radio mode as a separate local-playlist and audio-mixing pipeline with now-playing artwork.
11. Add camera, local recording, audio meters and chat provider authentication.
