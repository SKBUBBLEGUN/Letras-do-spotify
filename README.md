# Letras do Spotify — Android nativo

O APK é um aplicativo Android nativo: a interface, a autenticação e a lógica ficam dentro do próprio aplicativo. **Não abre o GitHub Pages nem carrega a interface de um site.** A conexão com Spotify e LRCLIB usa internet.

## Gerar o APK

1. Abra **Actions → Build Letras do Spotify APK**.
2. Aguarde a execução terminar com status **Success**.
3. Em **Artifacts**, baixe **Letras-do-Spotify-APK**.
4. Extraia o ZIP e instale `app-debug.apk` no Android.

## Configurar o Spotify (uma vez)

1. Crie um aplicativo em [Spotify for Developers](https://developer.spotify.com/dashboard).
2. Nas configurações do app, adicione exatamente este Redirect URI: `letrasspotify://callback`.
3. Copie o **Client ID** (não use Client Secret).
4. Abra o APK, cole o Client ID e toque em **Conectar ao Spotify**.
5. Autorize o acesso no Spotify. O navegador retorna ao aplicativo.

O login usa Authorization Code com PKCE. O Client ID e os tokens são armazenados localmente no aparelho. O APK não contém Client Secret.

## Recursos desta versão

- Interface Android nativa, sem WebView e sem dependência do GitHub Pages.
- Consulta a música em reprodução no Spotify.
- Busca letras sincronizadas ou simples no LRCLIB.
- Destaque e rolagem automática da linha atual.
- Controles de reproduzir/pausar, faixa anterior/próxima e posição da música.

## Observações

- É necessária conexão com a internet para Spotify e LRCLIB.
- Os controles de reprodução podem exigir Spotify Premium e um dispositivo Spotify ativo.
- Nem todas as músicas possuem letras no LRCLIB.
- O acesso à Web API do Spotify depende das permissões e limites aplicáveis à sua conta e ao aplicativo cadastrado.

## Novidades da versão 1.7.1

- A tela de identificação foi redesenhada com fundo opaco, contraste reforçado, botões legíveis e campos de pesquisa próprios do tema escuro.
- Abrir a identificação pela janela flutuante não dispara mais a pesquisa de música do Google nem inicia o microfone automaticamente.
- Adiciona leitura opcional de título, artista e aplicativo da sessão de mídia ativa do Android, mediante autorização explícita em Acesso às notificações.
- Permite preencher a pesquisa do Spotify com a faixa detectada e escolher uma versão para tocar.
- A identificação por sessão de mídia não grava áudio. Só funciona com players que publicam os metadados da reprodução; apps que não os fornecem não podem ser identificados por esse caminho.

## Novidades da versão 1.7.0

- Identificação de música pelo aplicativo Google: o botão ♫ abre a pesquisa musical do Google, sem AudD, sem token ou assinatura paga de reconhecimento.
- O resultado da identificação aparece no Google. Ao escolher a opção do Spotify, o Letras acompanha a faixa que estiver tocando.
- A tela de identificação não exibe porcentagem nem botão Suspender, pois a reprodução/identificação é conduzida pelo Google.
- A pesquisa manual por nome no Spotify continua disponível.
- Mantém a janela flutuante redimensionável por pinça (dois dedos), com tamanho salvo, e os recursos de letras sincronizadas e controles do player.

## Novidades da versão 1.6.3

- Janela flutuante redimensionável com dois dedos (pinça), a partir da versão 1.6.2: o zoom fica ancorado no ponto entre os dedos, de 45% até o limite da tela, e o tamanho fica salvo.
- A pinça agora começa em qualquer ponto da janela (antes só começava se o primeiro dedo caísse num botão).
- Ao reduzir, o conteúdo não é mais cortado; ao ampliar, a janela não escapa da tela ao arrastar.
- Minimizar em bolha e expandir de volta respeitam o tamanho escolhido; perto de 100% o tamanho "gruda" no original.

## Novidades da versão 1.6

- Atualização baseada no projeto 1.5, mantendo o identificador Android e a configuração de assinatura permanente.
- Validação explícita da keystore e das credenciais antes de gerar o APK de lançamento.

## Novidades da versão 1.5

- Nova interface de toca-discos: vinil gigante com a capa no selo, braço da agulha que desce ao tocar, avança conforme a música passa e volta ao repouso ao pausar.
- A letra aparece entre o artista e os botões; a linha atual ganha destaque, a rolagem é suave e tocar numa linha pula para ela.
- Botões em pílula (PLAY/PAUSE, anterior e próxima) que afundam ao toque, com vibração leve.
- Gaveta de temas (creme, laranja, cinza, cor do álbum e preto) e de vinis (clássico, mármore, respingos, colorido e aleatório).
- Gaveta de ajustes: janela flutuante, permissão de sobreposição e desconectar.
- Janela flutuante no estilo da notificação de mídia: capa no fundo, título • artista, letra (anterior, atual e próxima), progresso com marcador e controles em círculos translúcidos; o vinil gira no canto e vira bolha ao minimizar.

## Novidades da versão 1.4

- Controles instantâneos (resposta otimista), estado único do player (PlayerEngine), janela arrastável com encaixe nas bordas e modo bolha.
