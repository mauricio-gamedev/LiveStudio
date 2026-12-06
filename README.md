# Live Studio (Android)

Projeto Android nativo para um estúdio móvel de transmissão ao vivo, com editor visual de cenas e composição por camadas. O PRISM Live Studio é uma referência funcional; este projeto terá identidade, código e implementação próprios.

## Estado atual — 0.1.0

Esta primeira base entrega o editor inicial e a persistência local do documento de cenas:

- cenas independentes em 16:9 e 9:16;
- camadas de texto, página web, imagem, QR Code, captura de tela (marcador de integração) e chat por URL;
- pré-visualização de texto, WebView, imagens e QR Codes;
- arrastar camadas para reposicionar;
- redimensionar camadas com gesto de pinça;
- mostrar/ocultar, bloquear/desbloquear, excluir e reordenar camadas;
- criar e alternar entre cenas;
- salvar cenas e camadas localmente;
- GitHub Actions para compilar o APK de depuração.

## Ainda não implementado

A interface do editor não deve ser confundida com uma transmissão funcional. Esta versão ainda não inclui captura real de tela/áudio, câmera ao vivo, compositor de saída, codificação H.264/AAC, gravação ou transporte RTMP/RTMPS. A camada de captura está identificada como ponto de integração, não como fonte operacional.

## Stack inicial

- Kotlin e Android SDK nativo;
- Android Views para o canvas e as fontes que precisam ser renderizadas na pré-visualização;
- WebView para fontes web/chat;
- ZXing Core para geração de QR Codes;
- MediaProjection e MediaCodec serão integrados em módulos separados;
- motor RTMP/RTMPS será isolado do editor e do modelo de cenas.

## Build

O workflow `.github/workflows/android-debug.yml` compila `:app:assembleDebug` e publica `LiveStudio-debug` como artefato do GitHub Actions.

- minSdk: 26
- compileSdk: 36
- targetSdk: 36
- Java: 17
- Gradle: 9.5.0
- Android Gradle Plugin: 9.3.0

## Primeiro dispositivo de validação

Samsung Galaxy S21 FE 5G. O perfil inicial de transmissão planejado é 720p30; a estabilidade de 1080p e 60 FPS só será definida após medições reais.
