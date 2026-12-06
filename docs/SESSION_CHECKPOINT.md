# Session Checkpoint

## Current milestone

0.3.0 — Center alignment, full-bleed image backgrounds, image resizing + editor audit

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
- Foreground MediaProjection service captures the device display and sends it through RootEncoder.
- Initial publisher profile is 720 × 1280 at 30 FPS; internal game audio is attempted with microphone on Android 10+ and remains subject to each game's capture policy.

## Explicit limitations

- RTMP currently publishes the Android display directly. Scene layers (web, text, image, QR, chat and per-layer capture placement) are not yet composited into outgoing video.
- The editor capture layer remains a 16:9 source placeholder, not a live capture preview.
- Camera, local recording, screensaver/privacy source, chat provider authentication and audio meters are not implemented.
- No physical S21 FE end-to-end Restream/TikTok test has been performed by this development run.

## Preview install identity

- This expansion uses `io.github.mauriciogamedev.livestudio.preview.centerbg`, separate from previous CI preview package IDs. It avoids signature-conflict uninstall prompts and preserves data in previous preview installations; the new package starts with its own local scene document.

## Validation

GitHub Actions is the build gate. The latest workflow must resolve RootEncoder 2.8.1 from JitPack and successfully create the debug APK. Install and test on the Galaxy S21 FE before treating RTMP, touch and capture behavior as device-validated.

## Next steps

1. Confirm CI build and inspect the generated APK.
2. Test RTMP with Restream credentials, then verify TikTok receives the vertical stream.
3. Test capture centering and confirm the source remains horizontal 16:9 inside the 9:16 canvas.
4. Test full-bleed background image cropping and normal image-overlay resizing on device.
5. Test WebView zoom controls and layer ordering with mixed source types.
6. Implement the off-screen compositor from the same Scene and SceneLayer model and route its output into the encoder instead of the Android display.
7. Add camera, audio control/metering, privacy screensaver and local recording.
