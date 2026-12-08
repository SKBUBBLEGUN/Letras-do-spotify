# Letras do Spotify — Android nativo

O aplicativo distribuído é Android nativo: interface, autenticação e lógica ficam dentro do APK. Não depende do GitHub Pages nem usa WebView. A conexão com Spotify e LRCLIB usa internet.

## Gerar e instalar o APK

1. Abra **Actions → Build Letras do Spotify APK**.
2. Aguarde a execução terminar com status **Success**.
3. Em **Artifacts**, baixe **Letras-do-Spotify-APK-v1.4**.
4. Extraia o arquivo e instale **app-release.apk** no Android.

## Compatibilidade de atualização

- O identificador do aplicativo permanece `com.skbubblegun.letrasspotify`.
- Esta versão mantém `versionCode 5` e `versionName 1.4`.
- O APK de atualização precisa ser assinado com o mesmo certificado da instalação anterior. O workflow valida o SHA-1 esperado antes e depois do build e interrompe a execução se a chave for diferente.
- Não desinstale a versão que já está no telefone para tentar instalar uma versão assinada com outra chave: isso pode apagar os dados locais e não resolve a incompatibilidade de assinatura.

## Configurar o Spotify (uma vez)

1. Crie ou abra o aplicativo em [Spotify for Developers](https://developer.spotify.com/dashboard).
2. Nas configurações, mantenha exatamente este Redirect URI: `letrasspotify://callback`.
3. Copie o **Client ID** (não use Client Secret).
4. Abra o APK, informe o Client ID e toque em **Conectar ao Spotify**.
5. Autorize o acesso; o navegador retorna ao aplicativo.

O login usa Authorization Code com PKCE. O Client ID e os tokens ficam armazenados localmente no aparelho. O APK não contém Client Secret.

## Recursos da versão 1.4

- Interface Android nativa, sem WebView.
- Sincronização com a música em reprodução no Spotify.
- Letras sincronizadas ou simples via LRCLIB, com destaque e rolagem da linha atual.
- Controles de reproduzir/pausar, faixa anterior/próxima e posição da música.
- Janela flutuante com controles, arraste e visualização da letra.

## Observações

- É necessária conexão com a internet para Spotify e LRCLIB.
- Os controles de reprodução podem exigir Spotify Premium e um dispositivo Spotify ativo.
- Nem todas as músicas possuem letras no LRCLIB.
- O acesso à Web API do Spotify depende das permissões e limites aplicáveis à conta e ao aplicativo cadastrado.
