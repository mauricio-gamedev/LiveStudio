# Session Checkpoint

## Current milestone

0.4.0 — Independent scene compositor and isolated RTMP output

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
- Initial publisher profile is 720 × 1280 at 30 FPS; internal game audio is attempted with microphone on Android 10+ and remains subject to each game's capture policy.

## Explicit limitations

- The compositor has not yet been validated on the physical Galaxy S21 FE or with an end-to-end Restream/TikTok live.
- Web/chat content is snapshotted periodically; DRM, secure video surfaces and some hardware-rendered content may not be available through View.draw.
- Camera, local recording, screensaver/privacy source, chat provider authentication and audio meters are not implemented.
- No physical S21 FE end-to-end Restream/TikTok test has been performed by this development run.

## Preview install identity

- This expansion uses `io.github.mauriciogamedev.livestudio.preview.composite`, separate from previous CI preview package IDs. It avoids signature-conflict uninstall prompts and preserves data in previous preview installations; the new package starts with its own local scene document.

## Validation

GitHub Actions is the build gate. The latest workflow must resolve RootEncoder 2.8.1 from JitPack and successfully create the debug APK. Install and test on the Galaxy S21 FE before treating RTMP, touch and capture behavior as device-validated.

## Next steps

1. Confirm CI build and inspect the generated APK.
2. Test RTMP with Restream credentials, then verify TikTok receives only the scene layers and not the editor or Android system UI.
3. Test capture centering and confirm the source remains horizontal 16:9 inside the 9:16 canvas.
4. Test full-bleed background image cropping and normal image-overlay resizing on device.
5. Test WebView zoom controls and layer ordering with mixed source types.
6. Confirm that removing the CAPTURE layer removes the projected screen content from the outgoing scene.
7. Add camera, audio control/metering, privacy screensaver and local recording.
