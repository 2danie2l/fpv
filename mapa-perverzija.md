# PerverZija+ (tube.perverzija.com): como fazer os vídeos funcionarem

Guia para refazer ou consertar a extensão CloudStream do **tube.perverzija.com** usada no app **Kototoro**.
Tudo aqui foi conferido no site real em dez/2026. A versão que funciona (os vídeos abrem) é a **PerverZija+ v3**.

---

## 1. Onde está o código

- Repositório: `https://github.com/2danie2l/fpv` (branch `main`)
- Pasta: `PerverZijaPlus/`

| Arquivo | Para que serve |
|---|---|
| `src/main/kotlin/com/fpvplus/perverzijaplus/PerverZija.kt` | Listas, chips, busca, tela do vídeo e `loadLinks` |
| `src/main/kotlin/com/fpvplus/perverzijaplus/PerverZijaExtractor.kt` | Monta o vídeo (os dois tipos de player) |
| `src/main/kotlin/com/fpvplus/perverzijaplus/LocalResourceServer.kt` | Servidorzinho em `127.0.0.1` que entrega listas e chave ao player |
| `src/main/kotlin/com/fpvplus/perverzijaplus/Estudios.kt` | Lista dos estúdios, **gerada**: não edite na mão |
| `src/main/kotlin/com/fpvplus/perverzijaplus/PerverZijaPlugin.kt` | Registra a extensão e o extrator |
| `build.gradle.kts` | Versão. Aumente a cada mudança, senão o app não atualiza |

- Base: extensão **PerverZija** de **@Kraptor123** (repo `Kraptor123/Cs-GizliKeyif`, pasta `PerverZija`). O mecanismo do player criptografado é dele.
- Lista de estúdios: `estudios.md`, na raiz do repositório (coluna Perverzija, formato `slug#ID (vídeos)`). Depois de editar, rode `python tools/gerar_estudios.py`.
- O GitHub Actions compila a cada envio para a `main` e publica na branch `builds`. O build apaga os pacotes antigos e refaz o `plugins.json`.

---

## 2. Como o site funciona

- WordPress (tema TrueMag), atrás de **Cloudflare**.
- **Listas pela API aberta:** `/wp-json/wp/v2/posts?...`. Cada estúdio é uma categoria com ID numérico.
  - Vários estúdios num pedido só: `categories=11389,9344,8974` (já vem tudo misturado, do mais novo para o mais antigo).
  - Miniatura: `&_embed=wp:featuredmedia&_fields=id,date,link,title,_links,_embedded` (tamanho `thumb_520x293`).
  - Total de páginas no cabeçalho `X-WP-TotalPages`. Página depois da última responde **400**.
- **A API não traz o player.** O player vem da página HTML do vídeo, num `<iframe>`:
  ```
  https://<host>.xtremestream.xyz/player/index.php?data=<32 hex>
  ```
  - **O host muda de vídeo para vídeo** (`pervl2`, `pervl5`, `pervl7`, `pervl11`, `j2`...). Sempre leia do `src` do iframe; nunca fixe o endereço.
- **Atrizes** não estão na API: use a página `/stars/<nome-com-hifens>/` (itens em `div.col-md-3`).

### Bloqueio do Cloudflare (429)
O site bloqueia quem faz muitos pedidos seguidos (uns 4 ou 5 em poucos segundos) e libera depois de 20 a 30 s.
- Todos os pedidos ao **tube.perverzija.com** passam por uma fila: um de cada vez, com 1,2 s de intervalo. Se vier 429 ou 503, espera 15 s e tenta mais uma vez (função `pede()`).
- Os pedidos ao **xtremestream** e aos **xspcdn** são de outros servidores e não entram nesse limite.

### Detalhe do Kototoro
Sem chip escolhido, o Kototoro pede **todas** as seções ao mesmo tempo (mais de 150). A extensão percebe isso pela hora dos pedidos (função `carregandoTudo()`). Quando acontece, só a seção Família carrega; as outras respondem vazio, com `hasNext = true`. Sem isso, o site bloquearia na hora.

---

## 3. Os dois tipos de player

Baixe o HTML do player (`index.php?data=...`) com **Referer** do site e **User-Agent** de navegador. Depois veja qual tipo é:

| No HTML do player tem | Tipo | Quanto aparece |
|---|---|---|
| `m3u8_loader_url` | **Antigo** (vídeo sem criptografia) | minoria (1 em 8 numa amostra) |
| `XSFTK.boot(` e não tem `m3u8_loader_url` | **FTK** (criptografado) | maioria |

**Os dois só tocam no app se a lista do vídeo for servida pelo `LocalResourceServer` (127.0.0.1).**
Passar ao player o endereço da lista no servidor do site **não funciona no Kototoro**: dá "An error occurred". Isso foi testado também na extensão do Kraptor123.

---

## 4. Player antigo (`m3u8_loader_url`)

No HTML do player:
```
var video_id = `8b519f198dd26772e3e82874826b04aa`;
var m3u8_loader_url = `https://pervl11.xtremestream.xyz/player/xs1.php?t=83243.69465b5da9265c3b70e6af&data=`;
```
- Lista principal = `m3u8_loader_url + video_id` (`xs1.php`).
  - **Exige Referer.** `https://<host>.xtremestream.xyz/` ou o endereço completo do player servem. Sem Referer, responde **403**.
  - Traz as qualidades (`#EXT-X-STREAM-INF ... RESOLUTION=1920x1080`), cada uma com sua própria lista `xs1.php?...&q=1080&t=...`.
- Lista de cada qualidade: pedaços sem criptografia, assim:
  ```
  https://pervl11.xspcdnNN.click/cdn/down/<video_id>/480/4800.html
  ```
  - São vídeo comum (MPEG-TS, H.264 + AAC), apesar do nome `.html` e do tipo `text/html`. **Não exigem Referer.**
  - Os pedaços ficam espalhados em uns 54 servidores (`xspcdn01` a `54`).
- Tem uma linha estranha `## ##` nas listas. Ela é só comentário e pode ficar.

**O que a extensão faz** (função `classico()` no extrator):
1. Baixa a lista principal com `User-Agent` e `Referer: https://<host>.xtremestream.xyz/`.
2. Para cada qualidade, baixa a lista dela (mesmos cabeçalhos).
3. Copia a lista deixando todos os endereços completos. Se houver `#EXT-X-KEY`, baixa a chave e troca o `URI` por um endereço local.
4. Registra a cópia no `LocalResourceServer` e entrega um link `M3U8` por qualidade (`quality = altura`), com cabeçalhos `User-Agent`, `Referer`, `Origin` e `Accept`.

---

## 5. Player FTK (criptografado)

1. No HTML do player:
   ```
   XSFTK.boot("<videoId>", "<token>", ...)
   regex: XSFTK\.boot\(\s*["']([^"']+)["']\s*,\s*["']([^"']+)["']
   ```
   O token **expira** (`<hex>.<unixtime>`). Leia sempre do HTML recém-baixado, na hora de abrir o vídeo.
2. Peça a chave e o manifesto ao servidor do player (o mesmo host do iframe):
   ```
   GET https://<host>.xtremestream.xyz/player/proto_api.php?data=<videoId>&op=key&vt=<token codificado>
   GET https://<host>.xtremestream.xyz/player/proto_api.php?data=<videoId>&op=manifest&vt=<token codificado>
   Cabeçalhos: User-Agent de navegador, Referer = endereço do player (index.php...), X-XS-P: 1
   ```
   - `op=key` devolve **16 bytes**: a chave AES-128.
   - `op=manifest` devolve bytes embaralhados.
3. Desembaralhe o manifesto:
   ```
   mascara = SHA-256("M|" + videoId + "|" + token)        // 32 bytes
   json[i] = manifesto[i] XOR mascara[i % 32]
   ```
   O resultado é assim: `{"cdn": {"0":"host1","1":"host2",...}, "480": {"td":10,"durs":[...]}, "720": {...}}`. O campo `cdn` também pode vir como lista.
4. Para cada qualidade `q`, monte uma lista HLS:
   ```
   #EXTM3U
   #EXT-X-VERSION:3
   #EXT-X-TARGETDURATION:<td>
   #EXT-X-MEDIA-SEQUENCE:0
   #EXT-X-PLAYLIST-TYPE:VOD
   #EXT-X-KEY:METHOD=AES-128,URI="http://127.0.0.1:<porta>/<n>.key"
   #EXTINF:<durs[i]>,
   https://<cdn[i % n]>/cdn/down/<videoId>/<q>_enc/<q><i>.html
   ...
   #EXT-X-ENDLIST
   ```
   Não informe o IV: o player usa o número do pedaço, que é o que o site espera.
5. Registre a chave e a lista no `LocalResourceServer` e entregue um link `M3U8` por qualidade.

Conferido em dez/2026: depois de decifrado, o vídeo FTK tem o mesmo formato do antigo (H.264 + AAC, nos mesmos servidores `xspcdn`).

---

## 6. LocalResourceServer

- É um `object` com `ServerSocket(0, 50, 127.0.0.1)` rodando numa thread de fundo.
- `register(bytes, contentType, ext)` guarda o conteúdo e devolve `http://127.0.0.1:<porta>/<n>.<ext>`.
- Responde `200` com o `Content-Type` certo e `Access-Control-Allow-Origin: *`.
- Limpa tudo quando passa de 64 itens.
- Tipos usados: lista `application/vnd.apple.mpegurl` (`.m3u8`); chave `application/octet-stream` (`.key`).

---

## 7. Quando um vídeo não abrir

A v3 mostra o motivo na tela. O extrator anota cada passo em `diag`; se nenhum link sair, o `loadLinks` lança:
```
PerverZija+ não conseguiu o vídeo: player 1020781 letras, antigo=true, ftk=false | lista principal 200, ... | lista 1080p 200 | ...
```
- **Apareceu essa mensagem:** ela diz em qual passo parou. Por exemplo, `lista principal 403` quer dizer que faltou o Referer, e `player token not found` quer dizer que o site mudou o player.
- **Só aparece "An error occurred":** a extensão entregou o vídeo e quem falhou foi o player do app. Confira se a lista foi mesmo servida pelo `127.0.0.1`.
- **Para testar fora do app:** abra no navegador do Claude uma página do próprio player (por exemplo `https://<host>.xtremestream.xyz/player/no_video.html`). Ali os `fetch` são do mesmo servidor, então o navegador deixa ler as respostas e dá para passar o Referer com `referrer` + `referrerPolicy:'unsafe-url'`.

---

## 8. Como publicar uma mudança

1. Edite os arquivos e **aumente `version`** em `PerverZijaPlus/build.gradle.kts`.
2. A conexão do GitHub com o Claude só **lê** esse repositório; escrever dá 403. Por isso os envios são feitos pelo editor do próprio github.com, no navegador do app:
   - **Editar arquivo:** `https://github.com/2danie2l/fpv/edit/main/<caminho>`. O editor é CodeMirror 6: `document.querySelector('.cm-content').cmTile.view`.
   - **Arquivo novo:** `https://github.com/2danie2l/fpv/new/main?filename=<caminho>`.
   - **Apagar pasta:** na página da pasta, menu `...` → **Delete directory**.
   - Antes de cada commit, confira se o SHA-1 do texto no editor é igual ao do arquivo local.
   - Para commitar: botão **Commit changes...**, escreva a mensagem e confirme com "Commit directly to main".
3. Espere uns 4 minutos e confira em `https://github.com/2danie2l/fpv/actions` e no `plugins.json` da branch `builds`.
4. No Kototoro, atualize a extensão. Às vezes a versão nova demora uns minutos para aparecer.

Não dá para compilar aqui no Claude: o acesso a jitpack, maven e dl.google.com é bloqueado. Erros de tipo só aparecem no Actions. Antes de enviar, confira a sintaxe com `tree-sitter-kotlin` (pip).

---

## 9. Histórico (dez/2026)

- **Perverzija v1 a v6 (pasta antiga, apagada):** listas pela API. O player antigo era passado direto ao app, e os vídeos não abriam.
- **PerverZija+ v1:** recriada sobre a base do Kraptor123, com os chips de estúdio e a tela de família. Os vídeos FTK tocavam; os do player antigo não.
- **PerverZija+ v2:** player antigo também servido pelo `LocalResourceServer`. **Foi isso que fez esses vídeos abrirem.**
- **PerverZija+ v3:** mensagem de diagnóstico quando o vídeo não abre. Confirmado: o vídeo de teste (BrattyMilf - Chloe Amour, player antigo) abriu.
