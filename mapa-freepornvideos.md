# Mapa do site freepornvideos.xxx (base para a extensão)

Versão 3 — 20/12/2026. Junta duas fontes:
1. **Navegação ao vivo** no site (rotas, ordenações, player, 404, favoritos, testes de URL).
2. **Código real** de 8 páginas salvas por você no celular (.mhtml): inicial, vídeo, atriz "Eva Notty", categoria "Madrasta", lista de atrizes, lista de categorias, lista de sites e "mais vistos".

Legenda: ✅ confirmado · ⚠️ não confirmado (testar)

> Lembrete: é o mesmo site da fonte **FreePornVideos** do seu fork FPV+.

---

## 1. Base

| Item | Valor |
|---|---|
| Domínio | `https://www.freepornvideos.xxx` |
| Motor | **KVS (Kernel Video Sharing)** ✅ (classes `list_videos_*`, `/get_file/`, `/embed/`, `/videos_list.php`) |
| Idioma | prefixo `/pt/`, `/es/`, `/it/`, `/fr/`, `/ko/`, `/ja/`, `/zh/`, `/uk/`...; **sem prefixo = inglês**. A página traz `<link rel="alternate" hreflang="...">` para cada idioma ✅ |
| Navegação | HTML normal gerado no servidor (não é app JavaScript). Basta baixar o HTML da URL ✅ |
| Login | não precisa ✅ |
| Classes CSS | **estáveis e com nomes claros** (`item`, `thumb_title`, `models__item`...). Bem mais fácil que o allpornstream ✅ |

---

## 2. Rotas (URLs) ✅

Página N = acrescentar `N/` no fim.

| Página | URL | Ordem padrão |
|---|---|---|
| Início | `/pt/` | 2 blocos: "Vídeos Pornô em Alta" e "Novos Vídeos Pornôs" |
| Mais recentes | `/pt/latest-updates/` (última página hoje: 6211) | data |
| Mais votados | `/pt/top-rated/` | nota |
| Mais vistos | `/pt/most-popular/` | views |
| Mais vistos por período | `/pt/most-popular/today/` · `/week/` · `/month/` (padrão = "Tempo Todo") ✅. Em `/top-rated/` provavelmente igual ⚠️ | — |
| Vídeo | `/pt/videos/{ID}/{slug}/` | — |
| Player limpo | `/embed/{ID}/` | — |
| Busca | `/pt/search/{termo-com-hifens}/` (ex.: "Stepsister" = 149 páginas). Bloco `#custom_list_videos_videos_list_search_result`, cards em `#custom_list_videos_videos_list_search_result_items`, mesmo card da seção 4 ✅ | relevância |
| Atrizes | `/pt/models/` (891 páginas) | mais vistas |
| Atrizes: filtros | ordem `/pt/models/top-rated/` · `/title/` (A-Z) · `/total-videos/`; **gênero** `?gender_id=0` (feminino) / `?gender_id=1` (masculino); **país** `?country_id=N` (ex.: 2270 = EUA, 100 = Argentina). Gênero + país juntos aparece no site (`?country_id=20&gender_id=0`) ✅; ordem + gênero também (`/top-rated/?gender_id=0`) ✅; os três juntos ⚠️ | mais vistas |
| Uma atriz | `/pt/models/{slug}/` | **mais vistos** |
| Atriz + categoria | `/pt/models/{slug}/{categoria}/` | — |
| Categorias | `/pt/categories/` | alfabética, página única |
| Uma categoria | `/pt/categories/{slug}/` | mais vistos |
| Sites/canais | `/pt/sites/` (86 páginas, 13 sites por página) | data de atualização |
| Um site | `/pt/sites/{slug}/` | mais recente |
| Network | `/pt/networks/{slug}/` | ⚠️ |
| Favoritos | `/pt/favorites/` | — |
| RSS | `/pt/rss/` (ver seção 9) | data |

**Slug inexistente** → redireciona para `/404.php`, **que também mostra cards**. Detectar pela URL final ✅

---

## 3. Ordenações ✅

| Onde | Opções |
|---|---|
| Atriz | `/models/{slug}/` (mais vistos) · `/latest-updates/` · `/top-rated/` (e `/most-popular/`, visto na navegação) |
| Categoria | `/categories/{slug}/` (mais vistos) · `/latest-updates/` · `/top-rated/` · `/most-relevant/` |
| Busca | `/search/{termo}/` (relevância) · `/latest-updates/` · `/most-popular/` · `/top-rated/` |
| Lista de sites | `/sites/` · `/title-az/` · `/title-za/` · `/top-rated/` · `/total-videos/` |

No HTML o menu é `ul#list_videos_common_videos_list_sort_list a` e a opção atual fica em `.sort strong`.

---

## 4. Card de vídeo — HTML real ✅

```html
<div class="item">
  <a href="https://www.freepornvideos.xxx/pt/videos/93758936/stop-looking-at-stepmoms-ass/" title="Stop Looking At Stepmoms Ass!" class="thumb_img">
    <div class="img thumb__img" data-preview="https://cast.freepornvideos.xxx/preview/93758936.mp4">
      <img class="thumb thumb_img" src="https://img.freepornvideos.xxx/93758000/93758936/medium@2x/1.jpg" alt="...">
      <span class="js-favourites thumb-favourites" data-action="add" data-type="video" data-object_id="93758936">...</span>
      <span class="duration">Vídeo Completo 50:31</span>
    </div>
  </a>
  <div class="item-info">
    <a class="thumb_title" href="..."><strong class="title">Stop Looking At Stepmoms Ass!</strong></a>
    <div class="models is-truncated">
      <a class="models__item thumb_cs"    href=".../pt/sites/bad-milfs/"><span>Bad Milfs</span></a>
      <a class="models__item thumb_model" href=".../pt/models/bailey-brooke/"><span>Bailey Brooke</span></a>
      <a class="models__item thumb_model" href=".../pt/models/jake-adams/"><span>Jake Adams</span></a>
    </div>
    <div class="wrap">
      <div class="rating positive">82%</div>
      <div class="views">2.1M</div>
    </div>
  </div>
</div>
```

| Dado | Seletor |
|---|---|
| Card | `div.item` que **não** tenha a classe `ourdreamai-native` |
| Link / ID | `a.thumb_img` → `href`; ID = número em `/videos/{ID}/` (ou `data-object_id`) |
| Título | `.thumb_title .title` (ou `title` do link) |
| Miniatura | `img.thumb` → **`data-src` se existir, senão `src`** (as primeiras ~6 vêm em `src`; o resto vem com `src` = gif vazio e a imagem real em `data-src`) |
| Prévia em vídeo | `.thumb__img[data-preview]` → `https://cast.freepornvideos.xxx/preview/{ID}.mp4` |
| Duração | `span.duration` (tirar o texto "Vídeo Completo") |
| É vídeo completo | texto "Vídeo Completo" dentro de `span.duration` |
| Canal | `a.models__item.thumb_cs` → `href` + `span` |
| Atrizes | `a.models__item.thumb_model` → `href` + `span` (sem duplicados) |
| Nota | `.rating` (classe `positive`; ⚠️ provavelmente `negative` quando baixa) |
| Views | `.views` |

**Padrão das imagens (dá para montar só com o ID):**
`https://img.freepornvideos.xxx/{ID arredondado p/ baixo em milhar}/{ID}/medium@2x/1.jpg`
Ex.: ID 93758936 → `93758000/93758936`. ✅ (No RSS aparece outro caminho: `/contents/videos_screenshots/93824000/93824172/medium@2x/1.jpg`.)

**Anúncio na grade:** `div.item.ourdreamai-native` (tem `iframe` e links `rel="sponsored"`). Ignorar ✅
**Selo 4K:** não está no HTML salvo (provavelmente é adicionado por script) ⚠️.

### Extrator pronto (mesmo estilo do mapa do allpornstream)

Testado nas 3 páginas salvas: categoria 24/24 cards, atriz 24/24, inicial 36/36, todas com miniatura, sem pegar o anúncio. ✅

```js
function parseCards(root = document) {
  return [...root.querySelectorAll('div.item:not(.ourdreamai-native)')]
    .filter(c => c.querySelector('a[href*="/videos/"]'))
    .map(c => {
      // no bloco "Em Alta" da inicial o link não tem a classe thumb_img
      const a = c.querySelector('a.thumb_img') || c.querySelector('a[href*="/videos/"]');
      const img = c.querySelector('img.thumb');
      const dur = c.querySelector('span.duration')?.textContent.trim() || '';
      const cs = c.querySelector('a.thumb_cs');
      const actors = [...new Map([...c.querySelectorAll('a.thumb_model')]
        .map(x => [x.getAttribute('href'), { name: x.textContent.trim(), url: x.getAttribute('href') }])).values()];
      return {
        id: (a.href.match(/\/videos\/(\d+)\//) || [])[1],
        url: a.href,
        title: c.querySelector('.thumb_title .title')?.textContent.trim() || a.title,
        thumb: img?.dataset.src || img?.getAttribute('src'),
        preview: c.querySelector('[data-preview]')?.dataset.preview || null,
        duration: dur.replace(/^(Vídeo Completo|Full Video)\s*/i, ''),
        full: /Vídeo Completo|Full Video/i.test(dur),
        site: cs ? { name: cs.textContent.trim(), url: cs.getAttribute('href') } : null,
        actors,
        rating: c.querySelector('.rating')?.textContent.trim(),
        views: c.querySelector('.views')?.textContent.trim(),
      };
    });
}
```

Título no formato que você pediu: `[site, ...atrizes].join(' - ') + ' - ' + title`.

---

## 5. Paginação — HTML real ✅ (correção da versão 1)

Na versão 1 eu disse que não tinha "última página". **Tem**, só fica escondida na tela do celular:

```html
<div class="pagination" id="list_videos_common_videos_list_pagination">
  <li class="prev no_link">...</li>
  <li class="page-current"><span>1</span></li>
  <li class="page"><a href=".../stepmom/2/">2</a></li> ... (até 5)
  <li class="jump"><a href=".../stepmom/6/">...</a></li>
  <li class="last"><a href=".../stepmom/132/">Última</a></li>
  <li class="next"><a class="link" aria-label="Para frente" href=".../stepmom/2/"></a></li>
</div>
```

- Total de páginas: `li.last a` (ex.: Madrasta = **132** páginas).
- Listas curtas (ex.: Eva Notty, 2 páginas) **não têm** `li.last`; aí o total é o maior número em `li.page`.
- Acabou quando **não existe** `li.next a`.
- Lista vazia: texto "Dita lista esta vazia." e nenhum `div.item`.

---

## 6. Carregar só a lista (requisição interna do KVS) ✅ testado

Em vez de baixar a página inteira (~200 KB com menus, categorias, rodapé), dá para pedir **só o bloco de vídeos**:

```
/pt/categories/stepmom/?mode=async&function=get_block&block_id=list_videos_common_videos_list&sort_by=video_viewed&from=2
```

Testei e voltou só: título "… pag. 2", menu de ordenação e os cards (mesmo HTML da seção 4), **sem o anúncio** no meio. É o jeito mais rápido para a extensão.

| Parâmetro | Valor |
|---|---|
| `block_id` | `list_videos_common_videos_list` (categoria, atriz, site, listas). Na inicial: `list_videos_videos_watched_right_now` e `list_videos_most_recent_videos` ✅ |
| `from` | número da página ✅ |
| `sort_by` | `video_viewed` (mais vistos) ✅; padrão KVS também aceita `post_date`, `rating` ⚠️ |
| busca | `block_id=custom_list_videos_videos_list_search_result` ✅ testado. Ex.: `/pt/search/Stepsister/?mode=async&function=get_block&block_id=custom_list_videos_videos_list_search_result&from=2` → "Stepsister, pag. 2", 24 cards, sem anúncio. (`from_videos=2` **não** funciona: volta a página 1.) |

Dica: se o `async` falhar algum dia, a URL normal (`/pt/categories/stepmom/2/`) continua funcionando com o mesmo extrator.

---

## 7. Página de atriz — HTML real ✅

```html
<div class="block-model" data-id="1194">
  <img class="thumb" src="https://www.freepornvideos.xxx/contents/models/917/s1_eva_notty.jpg" alt="Eva Notty">
  <h2 class="block-model__title">Eva Notty</h2>
  <div class="views">2581525.8</div>
  <a href=".../pt/models/?country_id=2270" title="United States" class="country">...</a>
</div>
<h1>Vídeos de Eva Notty</h1>
<div class="tags-related">
  <a class="tags__item all_network" href=".../models/eva-notty/">All Videos</a>
  <a class="tags__item" href=".../models/eva-notty/pussy-licking/" title="Lambidela Da Rata">...</a>
</div>
```

| Dado | Seletor |
|---|---|
| ID interno | `.block-model[data-id]` (1194) |
| Foto | `.block-model img.thumb` → `src` |
| Nome | `.block-model__title` |
| País | `a.country` → `title` + `country_id` na URL |
| Categorias da atriz | `.tags-related a.tags__item` (exceto `.all_network`) |
| Vídeos | cards da seção 4; 24 por página |

**Busca por atriz:** nome → slug (minúsculas, espaço → hífen) → `/pt/models/{slug}/`. Se for parar em `/404.php`, usar `/pt/search/{termo}/`. Slugs com acento/parênteses existem (`jordi-el-niño-polla`, `maria-j-(ersties)`) → codificar URL.

---

## 8. Página de categoria — HTML real ✅

- Cards e paginação iguais (seções 4 e 5).
- **Barra lateral** `#sidebar.category_ids` com **todas as ~155 categorias e a contagem de vídeos**:
  ```html
  <ul class="list" data-url="/videos_list.php?category_ids=">
    <li><a href=".../pt/categories/anal/">Anal <span class="rating">(25596)</span></a></li>
  ```
  Ótimo para montar a lista de categorias (tags) na extensão com o número de vídeos de cada uma.
- O `data-url="/videos_list.php?category_ids="` indica um filtro de **várias categorias ao mesmo tempo** ⚠️ (não testado; os IDs das categorias não aparecem no HTML).

---

## 9. Outras fontes úteis

**RSS** `/pt/rss/` ✅ — XML simples com os vídeos mais novos: `title`, `link`, miniatura (dentro de `description`) e `pubDate`. Não traz atrizes, canal nem duração. Serve para "novidades" bem leves.

**Favoritos** ✅ — sem login. Botão em cada card: `span.js-favourites[data-action="add"][data-type="video"][data-object_id="{ID}"]`; contador no topo `span.js-count-favourites`. Onde é guardado (cookie/sessão) ⚠️.

**Lista de atrizes** `/pt/models/` — HTML real ✅
```html
<div id="custom_list_models_models_list_items">
  <a class="item" href=".../pt/models/abella-danger/" title="Abella Danger">
    <div class="img">
      <img class="thumb lazy-load" src="https://www.freepornvideos.xxx/contents/models/832/s1_abella_danger.jpg">
      <div class="videos">432</div>
      <span title="United States" class="country">...</span>
    </div>
    <strong class="title">Abella Danger</strong>
  </a>
```
Seletores: `#custom_list_models_models_list_items a.item` → `href`, `.title`, `img.thumb` (`src`), `.videos` (nº de vídeos), `.country[title]`. Paginação `#custom_list_models_models_list_pagination` (891 páginas). Filtros na seção 2.
👉 **Gênero**: `?gender_id=0` lista só atrizes (mulheres). Útil para separar atrizes de atores.

**Lista de categorias** `/pt/categories/` — HTML real ✅
`#custom_list_categories_categories_list_items .list-categories__row` → letra em `.list-categories__row--letter`, links em `a.item` (`href` + `title`). Página única. Sem contagem aqui — a contagem está na barra lateral das páginas de categoria (seção 8).

**Lista de sites** `/pt/sites/` — HTML real ✅
```html
<div id="list_content_sources_sponsors_list_items">
  <div class="headline">
    <h2>Blacks on Blondes</h2>
    <a class="more" href=".../pt/sites/blacks-on-blondes/"><span>Ver todos os 674 vídeos</span></a>
  </div>
  <div class="box"> ... 4 div.item (sem canal/atrizes) ... </div>
```
Nome = `.headline h2`, link = `.headline a.more`, total de vídeos = número dentro do `span`. 13 sites por página, 86 páginas. Ordem: `/title-az/`, `/title-za/`, `/top-rated/`, `/total-videos/`.
Na página de um site há a fileira dos outros sites da mesma network + "All Network Videos".

**Networks** (barra do topo, `.sites__list a.sites__item`, ignorando `.sites__item--native` que é anúncio): `brazzers-com`, `mylf-com`, `blacked`, `teamskeet-com`, `bangbros`, `nubiles-porn-com`, `adult-time`, `tushy-com`, `private`, `woodman-casting`, `naughtyamerica-com`, `mom-lover`, `rk-com`, `mofos-com`.

---

## 9b. Endereços internos (achados no script `/js/main.min.js`) ✅

| Para quê | Endereço | Resposta |
|---|---|---|
| **Sugestões da busca** (o melhor jeito de achar atriz) | `/search_suggestion.php?query=eva%20notty` ✅ testado | JSON: `{"suggestions":[{"value":"Eva Notty","data":{"content":"pornstars","dir":"eva-notty","quantity":42}}]}` |
| **Mais relacionados** | `/get_related_videos.php?id={ID}&count=12&offset=12` (depois 24, 36; o site para em 48) ✅ testado | HTML com 12 cards (mesmo formato da seção 4, **em inglês**: links sem `/pt/` e "Full Video") + 1 anúncio |
| Busca dentro das categorias | `/categories_videos.php?mode=async&function=get_block&block_id=custom_list_categories_categories_list&q={texto}` ⚠️ | HTML |
| Várias categorias juntas | `/videos_list.php?category_ids=all,{id1},{id2}` (montado pelo site com os checkboxes `data-value` da barra lateral) ⚠️ os IDs não aparecem nas páginas salvas | HTML |

Tipos possíveis em `data.content` da sugestão: `pornstars` (atriz), `categories`, `tags`, `channels` (site), `search` (busca livre). O `dir` é o slug pronto para montar a URL:
`pornstars` → `/pt/models/{dir}/` · `categories` → `/pt/categories/{dir}/` · `channels` → `/pt/sites/{dir}/` · `search` → `/pt/search/{dir}/`.

👉 Para a busca da extensão: chamar `search_suggestion.php` primeiro. Se vier um `pornstars`, abrir a página da atriz (resolve o problema antigo de "buscar atriz não funciona"). Senão, cair na busca normal.

**Cookies do site** (todos inofensivos): `kt_rt_theme` (tema claro/escuro), `kt_rt_lang2`, `swipe-preview`, `cookiesBanner`. Nenhum é necessário para listar vídeos.

---

## 10. Página do vídeo — HTML real ✅

### Player: os links de TODAS as qualidades estão no HTML, sem embaralhar ✅

```html
<video class="vjs-tech" preload="none" poster="https://img.freepornvideos.xxx/93806000/93806674/medium@2x/1.jpg" data-setup="{}" src=".../93806674_720m.mp4/">
  <source src="https://www.freepornvideos.xxx/pt/get_file/8512/3944e534...c4a4f4/93806000/93806674/93806674_2160m.mp4/" type="video/mp4" label="2160p">
  <source src="https://www.freepornvideos.xxx/pt/get_file/8512/1cc3b29a...19761c/93806000/93806674/93806674_720m.mp4/"  type="video/mp4" label="720p" selected="true">
  <source src="https://www.freepornvideos.xxx/pt/get_file/8512/caaa28d9...a8bb14f2/93806000/93806674/93806674_480m.mp4/" type="video/mp4" label="480p">
</video>
```

- Seletor: `video source[src]` → `src` = link MP4, `label` = qualidade (`2160p`, `720p`, `480p`); a padrão tem `selected="true"`.
- Os links das `<source>` já vêm **prontos para tocar**: não precisa desembaralhar `video_url`/`license_code`, que eu temia na versão 1. (Os scripts da página não aparecem no .mhtml, mas a extensão nem precisa deles.)
- Arquivos: `{ID}_2160m.mp4`, `{ID}_720m.mp4`, `{ID}_480m.mp4`. Nem todo vídeo terá 2160p ⚠️ → sempre ler a lista.
- **Teste real do link (20/12, 07:48 → 08:10)** ✅
  - O `hash` do `get_file` é **preso ao IP** de quem abriu a página: o mesmo vídeo deu hash diferente no seu celular e no meu navegador. Seu link aberto do meu IP → **"Access denied (errno 3)"** (HTTP 410).
  - No mesmo IP o hash **não mudou** e o link `get_file` **continuou funcionando por mais de 5 horas e meia**: pego por volta de 07:48 e testado de novo em 20/12/2026 às 13:26 (horário de Brasília), ainda levando ao vídeo. Cada vez que é aberto, ele gera um link novo do servidor de vídeo, válido por mais 1 hora. O limite total, se existir, é maior que isso.
  - No seu celular o link funcionou numa **guia anônima** → **não precisa de cookie**, só do mesmo IP.
  - Ao abrir, o `get_file` **redireciona** para o servidor de vídeo: `https://d494211.fpvcdn.com/key=…,end={hora limite},ip={seu IP},…/disk7/…_720.mp4`. Esse link final vale **1 hora** (`end` = agora + 3600 s) e também é preso ao IP.
  - Na prática: a extensão deve **abrir a página do vídeo pelo próprio app** (mesmo IP do player) e tocar o `get_file` na hora. Não guardar links e não buscar o link por outro servidor/VPN diferente do que vai tocar.
- Como o `<video>` usa `data-setup="{}"` (Video.js lendo as `<source>` que já existem), as `<source>` muito provavelmente vêm prontas do servidor ✅/⚠️ (o .mhtml mostra a página já montada; se algum dia a lista vier vazia, o plano B é o `/embed/{ID}/`).

### Metadados no `<head>` (o jeito mais limpo) ✅

| Dado | Meta tag | Exemplo |
|---|---|---|
| Título limpo | `og:title` | Sexy Milf Eva Notty wants her big melons… |
| Miniatura | `og:image` | `https://img.freepornvideos.xxx/93806000/93806674/medium@2x/1.jpg` |
| Data | `video:release_date` | `2025-07-01T00:00:00Z` |
| **Duração em segundos** | `video:duration` | `1774` |
| **Tags (todas)** | `video:tag` (repetida) | 38 tags: categorias + extras ("4K", "Americano", "Clássicos Remasterizados"…) + nomes das atrizes |
| Link oficial | `og:url` | — |

### Bloco de informações ✅

| Dado | Seletor |
|---|---|
| ID | `[data-video-id]` (botões de like) |
| h1 | `Canal - Atriz1 - … - Título / DD.MM.AAAA` |
| Canal | `.block-details a.btn_sponsor` |
| Network | `.block-details a.btn_sponsor_group` |
| Categorias | `.block-details a.btn_tag` → **todas estão no HTML** (21 neste vídeo); as escondidas só têm a classe `hidden` |
| Atrizes | `.block-details a.btn_model` |
| Likes / dislikes | `.rate-like + .count` / `.rate-dislike + .count` |
| Views | `.info-buttons .views` (`38K Visualizações`) |
| Favoritar | `span.js-favourites.video-favourites[data-object_id]` |
| Download (720p) | `a.info-buttons__download` |
| Relacionados | `#list_videos_related_videos_items div.item` (12 cards, mesmo formato da seção 4) |
| "Mostre mais" | `#load-related[data-video-id][data-count="12"][data-offset="12"]` → chama `/get_related_videos.php` (seção 9b) ✅ |

### Extrator pronto (testado na página salva) ✅

Resultado no vídeo 93806674: canal, network, 21 categorias, 38 tags, 12 atrizes, likes 34/14, 3 qualidades.

```js
function parseVideo(doc){
  const meta = p => doc.querySelector(`meta[property="${p}"]`)?.getAttribute('content') || null;
  const links = sel => [...doc.querySelectorAll(sel)].map(a => ({ name: a.textContent.trim(), url: a.getAttribute('href') }));
  const sources = [...doc.querySelectorAll('video source[src]')].map(s => ({ url: s.getAttribute('src'), label: s.getAttribute('label') }));
  const h1 = doc.querySelector('h1')?.textContent.trim() || '';
  return {
    id: doc.querySelector('[data-video-id]')?.getAttribute('data-video-id'),
    h1,
    title: meta('og:title'),
    date: meta('video:release_date'),
    duration: Number(meta('video:duration')),
    thumb: meta('og:image'),
    site: links('.block-details a.btn_sponsor')[0] || null,
    network: links('.block-details a.btn_sponsor_group')[0] || null,
    categories: links('.block-details a.btn_tag'),
    tags: [...doc.querySelectorAll('meta[property="video:tag"]')].map(m => m.getAttribute('content')),
    actors: links('.block-details a.btn_model'),
    likes: doc.querySelector('.rate-like + .count')?.textContent.trim(),
    dislikes: doc.querySelector('.rate-dislike + .count')?.textContent.trim(),
    sources,
    download: doc.querySelector('a.info-buttons__download')?.getAttribute('href'),
  };
}
```

---

## 11. Armadilhas ✅

1. Links de canal às vezes **sem idioma ou em outro idioma** (`/sites/...`, `/ro/sites/...`, `/fr/sites/...`) → usar só o slug.
2. Primeiro clique no player abre **pop-under** (URL ganha `?asgtbndr=1`) → ler HTML, não clicar.
3. **404 com cards** → checar URL final.
4. **Anúncio** `div.item.ourdreamai-native` na grade (não vem no `async`).
5. Miniaturas com **`data-src`** (lazy load).
6. Acesso fora do navegador foi bloqueado daqui; no app, se der 403, mandar `User-Agent` de navegador e `Referer` do site.

---

- **Página de vídeo sem o nome no endereço não abre:** `/pt/videos/{ID}/` (só com o número) cai em `/404.php`. O endereço precisa do nome também: `/pt/videos/{ID}/{slug}/`. Testado em 20/12. A extensão deve guardar o link completo do card, não montar o endereço só com o número.

## 12. Testes finais (todos feitos)

1. ✅ Link sem cookie: funciona (testado por você). Preso ao IP (testado por mim). Duração: o `get_file` continuou funcionando por mais de 5 horas e meia no mesmo IP (teste de 13:26).
2. ✅ **Onde ficam os favoritos** (testado por você em 20/12): o vídeo favoritado aparece em `/pt/favorites/` na guia normal, mas **não aparece na guia anônima**. Ou seja, os favoritos ficam guardados **só no navegador do aparelho** (cookie ou armazenamento local), não numa conta. **Para a extensão:** guardar os favoritos por conta própria, dentro do app; não dá para ler os favoritos do site.
3. ✅ Valores de `sort_by` no modo `async` (testado em 20/12 no estúdio Daddy Pounds, 5 vídeos):
   - `post_date` = mais recentes ✅
   - `video_viewed` = mais vistos ✅ (13K, 9.0K, 8.8K, 7.5K, 6.2K)
   - `rating` = mais votados ✅
   - `duration` = mais longos ✅ (53:35, 51:58, 44:57, 41:10, 34:13); o título do bloco muda para "Videos duradouros de …"
   - Testados em página de estúdio. `video_viewed` também já funcionou em categoria e atriz; os outros devem funcionar igual (mesmo bloco), mas não testei lá.
4. ❌ Filtro de várias categorias (`/videos_list.php?category_ids=all,…`): **não aceita o nome da categoria** (slug). Com nomes ele ignora o filtro e devolve o site inteiro (6.211 páginas). Ele precisa do **número** da categoria, e esse número não aparece no HTML (a barra lateral só tem links por nome). **Conclusão: não usar.** Para a extensão, usar uma categoria por vez (`/pt/categories/{slug}/`).

Todo o resto está mapeado e com código testado.
