# Session Checkpoint

## Current milestone

0.2.0 — Scene editor interaction repair, independent WebView zoom, layer stacking + first RTMP screen publisher

## Implemented

- New scenes default to portrait 9:16, matching the TikTok live target.
- Capture layers are horizontal 16:9 in both portrait and landscape scene modes.
- Existing v0.1 default capture placeholders migrate to the new geometry.
- Editor interaction uses one-finger drag to move and a visible bottom-right handle to resize while preserving aspect.
- Web and chat sources have independent content zoom from 50% to 300%, using plus/minus/reset controls or a two-finger pinch. The zoom value is persisted per layer and does not change the layer bounds.
- The layer list is presented from front to back, supports one-step up/down movement, and provides direct "bring to front" / "send to back" actions. New layers are inserted at the front; persisted Scene.layers order remains back-to-front.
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

- This expansion uses `io.github.mauriciogamedev.livestudio.preview.zoomlayers`, separate from previous CI preview package IDs. It avoids signature-conflict uninstall prompts and preserves data in previous preview installations; the new package starts with its own local scene document.

## Validation

GitHub Actions is the build gate. The latest workflow must resolve RootEncoder 2.8.1 from JitPack and successfully create the debug APK. Install and test on the Galaxy S21 FE before treating RTMP, touch and capture behavior as device-validated.

## Next steps

1. Confirm CI build and inspect the generated APK.
2. Test RTMP with Restream credentials, then verify TikTok receives the vertical stream.
3. Test WebView zoom controls and pinch on device; confirm the editor frame dimensions and position remain unchanged.
4. Test bringing background, capture and overlay sources forward/backward and verify actual overlap in the preview.
5. Implement the off-screen compositor from the same Scene and SceneLayer model and route its output into the encoder instead of the Android display.
6. Add camera, audio control/metering, privacy screensaver and local recording.
