# Session Checkpoint

## Current milestone

0.2.0 — Editor interaction repair + first RTMP screen publisher

## Implemented in this milestone

- Capture layer is created as a landscape 16:9 source inside the portrait TikTok canvas.
- Existing default capture placeholders from v0.1 are migrated to the new geometry.
- Editor manipulation uses one-finger move plus a visible bottom-right resize handle.
- Resizing preserves the physical aspect ratio and clamps the item inside the canvas.
- RTMP/RTMPS configuration accepts a server URL and stream key separately.
- Credentials are encrypted with AES-GCM using a non-exportable Android Keystore key.
- A foreground MediaProjection service captures the device display and sends it through RootEncoder.
- Initial stream profile is 720 × 1280 at 30 FPS.
- Android 10+ attempts mixed internal playback plus microphone audio; game capture remains policy-dependent.

## Explicit remaining work

- Editor scene layers are not yet mixed into outgoing RTMP frames. Current RTMP sends the captured Android display directly.
- The editor capture layer is a 16:9 marker, not a live MediaProjection preview.
- Camera source, audio controls/meters, chat provider authentication, privacy screen and recording are not implemented.
- End-to-end Restream/TikTok delivery and thermal/performance behavior still require testing on the Galaxy S21 FE.
- Automated touch/instrumentation tests are still needed.

## Validation

GitHub Actions is the build gate. RootEncoder 2.8.1 must resolve from JitPack and the debug APK must compile. The generated APK must be installed and tested on the Galaxy S21 FE before this milestone is treated as device-validated.

## Next steps

1. Verify build and install the APK.
2. Configure Restream server URL and key; request screen and microphone permissions.
3. Test screen video, 30 FPS stability, microphone and internal game audio with an eligible game.
4. Connect the scene model to an off-screen compositor and replace direct display output.
