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
- Lista do culto, busca, tela preta, ocultar letra, texto rápido, fundo por música, fonte/tamanho/cor, transição.

## Baixar o APK

Link direto da versão mais nova (abra no tablet):
https://github.com/AnotirBr/heaven-lirics/releases/latest/download/HeavenLirics.apk

Cada alteração enviada para este repositório gera uma versão nova em **Releases** em uns 2 minutos. Todas as versões têm a mesma assinatura, então a nova instala por cima da antiga sem perder as músicas.

## Estrutura

- `app/src/main/assets/www/index.html` — painel de controle
- `app/src/main/assets/www/output.html` — o que aparece no telão
- `app/src/main/java/com/heavenlirics/app/MainActivity.java` — WebView, segunda tela (Presentation), arquivos recebidos
