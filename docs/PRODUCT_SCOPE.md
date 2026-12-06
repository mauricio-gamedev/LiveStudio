# Product Scope

## Product goal

Create an Android mobile streaming studio that lets a creator compose a live scene from independent sources, preview the final layout, and send the composed audio/video to a user-configured RTMP or RTMPS endpoint such as Restream.

## Core workflow

1. Create or choose a scene.
2. Add sources as independent layers.
3. Position, resize, reorder, show/hide, and lock layers.
4. Preview the composed scene.
5. Select screen, game-audio, microphone, and optional camera sources.
6. Configure output resolution, FPS, bitrate, and RTMP endpoint.
7. Start and monitor the stream.

## Source types

- screen/game capture;
- web page and browser widgets;
- text;
- images;
- generated QR codes;
- chat widgets;
- camera;
- media playback;
- future 2D/3D avatars and additional widgets.

## Product requirements

- no app-added watermark;
- scene editor is a primary feature, not an accessory to the stream button;
- multiple scenes and independent layers;
- 16:9 and 9:16 formats;
- transparent/alpha-capable sources where applicable;
- persistent scene documents;
- floating in-game controls only as a separate optional control surface, never as the source compositor;
- screensaver/privacy scene to hide sensitive content during a live session;
- RTMP and RTMPS server URL/key configuration;
- clear state and diagnostics for capture, encoding, and network transport.

## Planned radio mode (not implemented yet)

Radio streaming will be a separate operating mode, not a game-streaming toggle. The planned foundation is a dedicated audio pipeline with a user-selected local playlist, play/pause/next controls, independent music and microphone gain, and now-playing metadata/artwork. The video compositor can display selected artwork or a radio visual while the audio pipeline sends the program mix. Use Android's document picker for user-selected media and do not bundle or scrape copyrighted music. Start with local files the creator has rights to use; network radio sources and automation can be evaluated after local playback and mixing are stable.

## Initial validation device

Samsung Galaxy S21 FE 5G, 6 GB RAM. Optimize by measuring frame pacing, thermal behavior, memory pressure, and network stability instead of assuming a fixed performance budget.
