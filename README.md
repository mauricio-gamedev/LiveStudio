# Live Studio (Android)

Aplicativo Android nativo para criação de cenas e transmissão ao vivo por RTMP/RTMPS. O projeto tem identidade e implementação próprias.

## Estado atual — 0.8.0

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
- A Tela Segura aceita uma imagem escolhida pelo usuário, armazena a referência local e a exibe preservando a proporção completa do arquivo, sem cortes. A imagem pode ser trocada ou removida durante a live.
- A prévia 0.8.0 usa uma chave de assinatura persistente configurada por GitHub Actions secrets, para permitir futuras atualizações por cima sem desinstalação.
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

O APK debug desta expansão usa o identificador `io.github.mauriciogamedev.livestudio.preview.fixed` e o nome "Live Studio Preview • Atualização". Ele pode ser instalado ao lado da versão 0.5.0 sem desinstalá-la; as futuras versões deste canal mantêm o mesmo identificador e a mesma assinatura. Como o Android isola os dados por aplicativo, a instalação nova começa com um espaço de cenas e configurações próprio. O pacote de produção continua reservado como `io.github.mauriciogamedev.livestudio`.

O workflow .github/workflows/bootstrap-source.yml assina os builds de push com uma chave PKCS#12 persistente. Configure uma vez os segredos `LIVE_STUDIO_KEYSTORE_BASE64`, `LIVE_STUDIO_KEYSTORE_PASSWORD` e `LIVE_STUDIO_KEY_ALIAS` conforme `docs/ANDROID_SIGNING.md`. Builds de pull request não recebem a chave privada e não devem ser usados como atualização instalável.

- minSdk: 26
- compileSdk: 36
- targetSdk: 36
- Java: 17
- Gradle: 9.5.0
- Android Gradle Plugin: 9.3.0

## Primeiro dispositivo de validação

Samsung Galaxy S21 FE 5G. 720p30 é um perfil inicial, não uma garantia de estabilidade térmica ou de rede. 1080p e 60 FPS serão avaliados depois de medições reais.


## Expansão 0.8.0

- Estabilidade RTMP aprimorada com bitrate adaptativo baseado no tamanho da fila real de envio, em vez de depender apenas da taxa média observada.
- Perfil inicial reduzido para 2,8 Mb/s em 720p30, com adaptação entre 1,0 e 2,8 Mb/s para reagir a congestionamento de upload.
- Controle persistente para incluir ou silenciar a voz antes de iniciar a live. No Android 10+, a opção desligada mantém o áudio interno compatível do jogo sem iniciar a captura física do microfone.
- Atualização para RootEncoder 2.8.2.
- O pacote e a chave de assinatura permanecem os mesmos da versão 0.6.0; as atualizações 0.7.x são instaladas por cima, sem desinstalar.


## Expansão 0.8.0 — Ritmo de saída e diagnóstico

- O compositor agora agenda os quadros por uma linha do tempo fixa de 30 FPS. O tempo de desenho não é mais somado a uma espera extra de 33 ms depois de cada quadro.
- O app mede FPS real do compositor, duração do último quadro e prazos de renderização perdidos.
- Atualização de snapshots Web/chat reduzida de 200 ms para 400 ms para diminuir o trabalho de desenho na thread principal.
- Novo painel de diagnóstico ao vivo: bitrate enviado, duração estimada da fila RTMP, congestão da fila, classificação de throughput, quadros descartados pelo RTMP, FPS do compositor e prazos perdidos.
- O painel mede o lado transmissor; não altera nem lê o buffer interno do player receptor. O atraso/cache de envio RTMP não é usado como substituto do buffer de reprodução.
- O pacote `.preview.fixed` e a chave de assinatura permanecem os mesmos; a versão 0.8.0 deve atualizar por cima da 0.7.0.
