# Live Studio (Android)

Aplicativo Android nativo para criação de cenas e transmissão ao vivo por RTMP/RTMPS. O projeto tem identidade e implementação próprias.

## Estado atual — 0.5.0

- Editor de cenas 16:9 e 9:16 com fontes organizadas por camadas.
- Novas cenas começam em 9:16, para o TikTok.
- A camada de captura é criada em proporção horizontal 16:9 dentro da cena vertical 9:16 e recalculada ao alternar o formato.
- Movimentação com um dedo e redimensionamento por alça visível no canto inferior direito, preservando a proporção e mantendo a camada dentro do canvas.
- Zoom independente do conteúdo de páginas Web/chat: botões de aproximação/redução e gesto de pinça, sem alterar largura, altura ou posição da camada.
- Pilha de composição explícita: lista do topo (frente) para o fundo, reordenação por posição e ações para trazer uma camada à frente ou enviar ao fundo.
- Centralização horizontal e vertical da camada selecionada, com comando dedicado para captura 16:9.
- Importação de plano de fundo em preenchimento total (CENTER_CROP, sem deformar a imagem), enviado automaticamente para trás das outras camadas.
- Imagens sobrepostas mantêm modo de ajuste proporcional e podem ser redimensionadas pela alça ou por controles de tamanho.
- Texto, WebView, imagem, QR Code e marcador de captura/chat.
- Persistência local e migração dos marcadores antigos para a nova geometria.
- Configuração RTMP/RTMPS com URL do servidor e chave separadas.
- Credenciais criptografadas com AES-GCM e chave não exportável do Android Keystore.
- Serviço de primeiro plano com MediaProjection e áudio interno/microfone conforme permissões e políticas Android.
- Compositor independente em 720 × 1280: a captura do jogo aparece somente dentro da camada CAPTURE 16:9; fundo, imagens, texto, QR e snapshots Web/chat seguem a ordem das camadas. A interface do Live Studio não é usada como fonte do encoder.
- Web/chat usam a mesma dimensão de viewport em pixels da prévia do editor antes de serem reduzidos para o canvas final, mantendo o zoom e o layout CSS mais próximos entre editor e transmissão.
- Modo Tela Segura acionável pelo editor ou pela notificação persistente: substitui todas as camadas por uma tela neutra e troca a fonte de áudio por NoAudioSource enquanto estiver ativo. A transmissão RTMP continua conectada.
- Perfil inicial: 720 × 1280, 30 FPS, H.264/AAC.

## Limites importantes desta versão

O compositor de saída está implementado, mas ainda precisa de validação física no Galaxy S21 FE e teste de ponta a ponta com Restream/TikTok. Web/chat são renderizados em snapshots periódicos; conteúdos protegidos por DRM ou superfícies de vídeo que não podem ser desenhadas por View.draw podem não aparecer. A camada CAPTURE recebe a tela projetada pelo Android, não uma captura direta de um aplicativo escolhido individualmente.

Em Android 10+, o áudio interno é tentado junto com o microfone via AudioPlaybackCapture. Cada jogo precisa permitir a captura segundo a política de áudio do próprio aplicativo. Quando um jogo bloqueia a captura interna, o áudio do jogo pode não chegar. Cada sessão MediaProjection pede novamente a autorização do usuário.

## Stack

- Kotlin e Android SDK nativo.
- RootEncoder 2.8.1 (Apache-2.0) para codificação e transporte RTMP/RTMPS.
- ZXing Core para QR Codes.
- Android MediaProjection para captura de tela.
- Android Keystore + AES/GCM para segredos de transmissão.

## Build

O APK debug desta expansão usa o identificador `io.github.mauriciogamedev.livestudio.preview.privacy` e o nome "Live Studio Preview • Privacidade". Ele pode ser instalado ao lado das prévias anteriores sem desinstalá-las. Esta instalação começa com um espaço de cenas próprio; os dados locais das prévias anteriores permanecem preservados nelas. O pacote de produção continua reservado como `io.github.mauriciogamedev.livestudio`.

O workflow .github/workflows/bootstrap-source.yml compila :app:assembleDebug e publica o APK como artefato do GitHub Actions.

- minSdk: 26
- compileSdk: 36
- targetSdk: 36
- Java: 17
- Gradle: 9.5.0
- Android Gradle Plugin: 9.3.0

## Primeiro dispositivo de validação

Samsung Galaxy S21 FE 5G. 720p30 é um perfil inicial, não uma garantia de estabilidade térmica ou de rede. 1080p e 60 FPS serão avaliados depois de medições reais.
