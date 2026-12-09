# Live Studio (Android)

Aplicativo Android nativo para criação de cenas e transmissão ao vivo por RTMP/RTMPS. O projeto tem identidade e implementação próprias.

## Estado atual — 1.0.0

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
- Modo Tela Segura acionável pelo editor ou pela notificação persistente: substitui todas as camadas por uma tela neutra e bloqueia o microfone físico. No Android 10+, mantém a captura do áudio interno compatível de jogos e mídia; antes do Android 10, envia silêncio. A transmissão RTMP continua conectada.
- A Tela Segura aceita uma imagem escolhida pelo usuário, armazena a referência local e a exibe preservando a proporção completa do arquivo, sem cortes. A imagem pode ser trocada ou removida durante a live.
- A prévia 1.0.0 usa uma chave de assinatura persistente configurada por GitHub Actions secrets, para permitir futuras atualizações por cima sem desinstalação.
- Perfil preferencial: 720 × 1280, 60 FPS, H.264/AAC; se o encoder do aparelho não aceitar esse perfil, o app tenta 720p30 automaticamente.

## Limites importantes desta versão

O compositor de saída está implementado, mas ainda precisa de validação física no Galaxy S21 FE e teste de ponta a ponta com Restream/TikTok. Web/chat são renderizados em snapshots periódicos; conteúdos protegidos por DRM ou superfícies de vídeo que não podem ser desenhadas por View.draw podem não aparecer. A camada CAPTURE recebe a tela projetada pelo Android, não uma captura direta de um aplicativo escolhido individualmente.

Em Android 10+, o áudio interno é tentado junto com o microfone via AudioPlaybackCapture. Cada jogo precisa permitir a captura segundo a política de áudio do próprio aplicativo. Quando um jogo bloqueia a captura interna, o áudio do jogo pode não chegar. Cada sessão MediaProjection pede novamente a autorização do usuário.

## Stack

- Kotlin e Android SDK nativo.
- RootEncoder 2.8.2 (Apache-2.0) para codificação e transporte RTMP/RTMPS.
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

Samsung Galaxy S21 FE 5G. A versão 1.0.0 prioriza 720p60, mas estabilidade térmica e upload sustentado precisam ser validados em uma live de vários minutos. O app expõe FPS do compositor/RTMP e status térmico para localizar quedas.


## Expansão 0.8.0

- Estabilidade RTMP aprimorada com bitrate adaptativo baseado no tamanho da fila real de envio, em vez de depender apenas da taxa média observada.
- Perfil inicial reduzido para 2,8 Mb/s em 720p30, com adaptação entre 1,0 e 2,8 Mb/s para reagir a congestionamento de upload.
- Controle persistente para incluir ou silenciar a voz antes de iniciar a live. No Android 10+, a opção desligada mantém o áudio interno compatível do jogo sem iniciar a captura física do microfone.
- Atualização para RootEncoder 2.8.2.
- O pacote e a chave de assinatura permanecem os mesmos da versão 0.6.0; as atualizações 0.7.x são instaladas por cima, sem desinstalar.


## Expansão 0.8.0 — Ritmo de saída e diagnóstico

- O compositor agenda os quadros por uma linha do tempo fixa de 30 FPS e mede FPS real, duração do último quadro e prazos de renderização perdidos.
- O painel de diagnóstico mostra bitrate enviado, duração estimada da fila RTMP, congestão, classificação de throughput e descartes do transmissor.
- O pacote `.preview.fixed` e a chave de assinatura permanecem os mesmos; as atualizações deste canal são instaladas por cima.

## Expansão 0.9.0 — Menos trabalho por quadro e Tela Segura com áudio interno

- A captura da tela é drenada continuamente, mas os pixels são copiados para o compositor no máximo uma vez por intervalo de saída de 30 FPS. Isso evita copiar 60 quadros por segundo para uma transmissão de 30 FPS.
- O ImageReader usa dois buffers em vez de três, e o buffer de pixels é reutilizado. Frames incompletos são descartados em vez de reutilizados parcialmente.
- Camadas visíveis, retângulos, geometrias de imagem e layouts de texto são preparados uma vez por sessão, removendo filtros, layouts e objetos de desenho desnecessários do loop de 30 FPS.
- O diagnóstico inclui também a quantidade de pacotes na fila de envio RTMP.
- Ao ativar a Tela Segura, a imagem da cena é ocultada e o microfone físico é bloqueado. No Android 10+, áudio interno compatível continua sendo capturado; versões anteriores enviam silêncio durante a Tela Segura.
- Resolução, 30 FPS, codificador, intervalo de keyframe, limites do bitrate e identidade de instalação/assinatura são preservados nesta expansão.


## Expansão 1.0.0 — estabilidade sustentada e 60 FPS

- Perfil de saída preferencial 720 × 1280 a 60 FPS, com cadência fracionária de 16/17 ms para evitar deriva. Se MediaCodec rejeitar 60 FPS, o app tenta automaticamente 720p30 e informa o fallback.
- Bitrate de vídeo inicial de 3,8 Mb/s, com teto adaptativo de 4,5 Mb/s e piso de 1,6 Mb/s para o perfil 60 FPS; o áudio AAC continua em 128 kb/s.
- O antigo adaptador com teto de recuperação de 30 minutos foi substituído por um controle com histerese: uma oscilação isolada não reduz o bitrate, congestionamento sustentado ou pacotes descartados provocam redução em etapas, e períodos estáveis recuperam o bitrate gradualmente.
- A fila padrão do RootEncoder permanece em 400 pacotes. Ela já pode representar vários segundos de mídia; aumentá-la sem medir só permite acumular mais atraso. O app não usa cache de atraso de envio como buffer de reprodução.
- O RTMP recebe até três tentativas automáticas de reconexão em falhas transitórias.
- O painel mostra bitrate real/alvo, fila em milissegundos e pacotes/capacidade, FPS do compositor e dos quadros enviados ao RTMP, prazos perdidos, descartes e estado térmico Android.
- CI executa os testes unitários desse controlador antes de gerar o APK.

A transmissão continua em 720p; 60 FPS melhora a fluidez, mas não aumenta a resolução. A resolução escolhida pelo player da plataforma ainda pode variar conforme a rede e a transcodificação do serviço.