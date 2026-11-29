# Heaven Lírics

App Android para projetar letras e imagens no telão, no estilo do Holyrics.

## O que ele faz

- **Telão separado pelo HDMI:** com o tablet ligado ao projetor (cabo USB‑C → HDMI), o app mostra só a projeção no telão e o painel de controle fica no tablet. Funciona sem DeX, inclusive no Xiaomi Pad 7.
- **Sem cabo:** espelhe a tela (Chromecast/Smart TV) e use o botão **Modo telão**.
- **Importa os arquivos do Holyrics:**
  - `.mufl` — exportação em lote (Música → Exportar → Exportação em lote)
  - `.muf` — uma música
  - **Holyrics File JSON** (`.json`)
  - `.txt` (um slide por bloco, separados por linha em branco) e OpenLyrics (`.xml`)
  - **Pacotes `.zip`**: cada pasta com imagens vira uma música feita de imagens, na ordem dos nomes (01, 02, 03…). Uma pasta com uma letra e uma única imagem usa a imagem como fundo da letra. Arquivos `.mufl`/`.json`/`.txt` dentro do zip também são lidos.
  - Imagens soltas (JPG, PNG, WebP).
- **Buscar letra:** digite o nome da música (e o cantor, se quiser) e o app traz a letra e o nome do cantor do LRCLIB, um banco de letras aberto. Precisa de internet no tablet.
- Recebe arquivos por **Compartilhar** e **Abrir com** (WhatsApp, Arquivos, Drive).
- **Bíblia sem internet:** Bíblia Livre (CC BY 3.0 BR) e Nova Versão de Acesso Livre (CC BY-SA 4.0), com textos de github.com/scrollmapper/bible_databases. Digite a referência (Jo 3:16, Sl 23, 1 Co 13:4-7), escolha livro e capítulo ou busque por palavra. Outras versões que você tiver em arquivo (.json ou .txt) entram por **Importar outra versão**.
- **Mídia:** imagens e vídeos MP4 para mostrar no telão (o vídeo toca com som; dá para pausar e recomeçar).
- **Fundos:** imagens e vídeos MP4 atrás das letras e versículos (o vídeo fica em repetição, sem som). Um fundo padrão e, se quiser, um por música.
- **Saída do projetor ajustável** (Ajustes): proporção 16:9, 16:10, 4:3, 21:9 ou 1:1, tamanho, posição horizontal/vertical e margem do texto.
- **Conexão Wi‑Fi** (botão Wi‑Fi): controle remoto pelo celular (com código e QR Code) e telão pela rede num notebook ou Smart TV, no navegador. Tudo na rede local, sem internet.
- **Modo telão no projetor** (HY300 e outros com Android): instale o mesmo APK no projetor. Ele pergunta se é o telão, acha o tablet sozinho no Wi‑Fi (o tablet precisa estar com **Wi‑Fi → Ligar conexão**) e mostra só a projeção. Botão Voltar do controle = menu; "Usar este aparelho como painel" desfaz.
- Lista do culto, busca, tela preta, ocultar letra, texto rápido, fundo por música, fonte/tamanho/cor, transição.

## Baixar o APK

São dois aplicativos:
- **HeavenLirics.apk** — completo, para o tablet: https://github.com/AnotirBr/heaven-lirics/releases/latest/download/HeavenLirics.apk
- **HeavenLiricsTelao.apk** — leve, só para o projetor (ex.: HY300 com 1 GB): https://github.com/AnotirBr/heaven-lirics/releases/latest/download/HeavenLiricsTelao.apk

### Anterior

Link direto da versão mais nova (abra no tablet):
https://github.com/AnotirBr/heaven-lirics/releases/latest/download/HeavenLirics.apk

Cada alteração enviada para este repositório gera uma versão nova em **Releases** em uns 2 minutos. Todas as versões têm a mesma assinatura, então a nova instala por cima da antiga sem perder as músicas.

## Créditos

- QR Code: qrcode-generator de Kazuhiko Arase (licença MIT), em `qrcode.js`.
- Bíblias: Bíblia Livre (CC BY 3.0 BR) e NVA (CC BY-SA 4.0), de github.com/scrollmapper/bible_databases.

## Estrutura

- `app/src/completo/assets/www/index.html` — painel de controle (só no app completo, com Bíblias e controle remoto)
- `app/src/main/assets/www/output.html` — o que aparece no telão
- `app/src/completo/assets/www/remote.html` — controle remoto pelo celular
- `app/src/telao/AndroidManifest.xml` — versão só telão: abre direto no modo telão, `largeHeap`
- `app/src/main/java/com/heavenlirics/app/MainActivity.java` — WebView, segunda tela (Presentation), arquivos recebidos
- `app/src/main/java/com/heavenlirics/app/LocalServer.java` — servidor na rede Wi‑Fi local e aviso UDP
- `app/src/main/java/com/heavenlirics/app/ReceiverActivity.java` + `assets/www/receiver.html` — modo telão no projetor
- `app/src/main/java/com/heavenlirics/app/BootReceiver.java` — abrir sozinho ao ligar o projetor
