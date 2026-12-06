# Working Agreements

## Product direction

Build an original Android live-streaming studio. PRISM Live Studio is a functional reference only. Do not copy its branding, proprietary assets, source code, or distinctive UI composition.

## Architecture rules

- Keep the scene document/model independent from Android views.
- Treat each source as a layer with position, size, visibility, lock state, and z-order.
- The editor preview and the final stream compositor must consume the same scene model.
- Do not use Android system-overlay windows as the final stream compositor.
- Keep capture, audio mixing, scene composition, encoding, and RTMP transport as separate modules.
- Never represent a placeholder as a completed capture, recording, or streaming feature.
- Web sources must use explicit, user-provided URLs. Do not silently load arbitrary remote content from a hidden source.
- Persist scenes through a versioned document format and add migrations when the schema changes.

## Implementation workflow

- Work on a feature branch, not directly on `main`.
- Before a substantial change, inspect the existing structure and update `docs/SESSION_CHECKPOINT.md`.
- Prefer small, testable increments.
- Build with the Android GitHub Actions workflow after meaningful changes.
- Review the APK artifact and device behavior before marking a feature complete.
- Document known limitations and test evidence in the checkpoint.

## Performance and privacy

- Do not aggressively terminate other apps or reduce game resolution to improve stream performance.
- Ask Android for screen/audio capture permissions through the platform APIs.
- Respect Android's source-app audio capture policies and user consent.
- Never store RTMP stream keys in source control or plain-text logs. Use local secure storage for credentials when RTMP is implemented.
