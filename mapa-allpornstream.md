# Mapa do site allpornstream.com (base para a extensão)

Consolidação dos 7 arquivos HTML enviados (~3,9 MB) em uma referência única. Tudo abaixo foi extraído do DOM real das páginas. O site é um app **Next.js** (HTML renderizado no servidor + hidratação), com classes Tailwind. Por isso **as classes CSS não são estáveis**: os seletores abaixo usam atributos `data-*`, `aria-label`, `href` e JSON-LD, que são muito mais confiáveis.

---

## 1. Rotas (URLs)

| Página | URL | Observações |
|---|---|---|
| Principal | `/` | Seções "Continue Watching", "Most Popular of the week", "Trending Performers of the month", chips de busca rápida (`/posts?search=anal` etc.) |
| Todos os vídeos | `/posts?page=N` | Aceita busca, ordenação e filtros (ver seção 10.1). **Limite: página 100** (pedir `page=101` devolve a 100) |
| Vídeo | `/post/{id}/{slug}` | Nos vídeos novos o `id` é o `data-thumb-id` (UUID). **Nos antigos é outro ID** (formato MongoDB, ex. `66d2886503bb7ae06dabe26a`), diferente do `data-thumb-id`. Use sempre `data-href` para montar o link |
| Todas as atrizes | `/actors` | 4.453 atores, ~30 cards/página, 149 páginas (input numérico "Current page") |
| Uma atriz | `/actors/{slug}` | Ex.: `/actors/azul-hermosa` |
| Estúdios | `/producers` | 1.072 estúdios |
| Um estúdio | `/producers/{slug}` | |
| Categorias/tags | `/categories` | 1.162 categorias |
| Uma categoria | `/categories/{slug}` | |
| Outras | `/library`, `/contact`, `/dmca`, `/privacy-policy`, `/terms-of-services`, `/18-usc-2257`, `/remove-content` | |

Padrão de slug de vídeo: `{estudio}-{atores}-{titulo}-{data}` (data em `MM-DD-YYYY` ou `YYYY-MM-DD`, varia).
Imagens passam por proxy: `/api/images?src={URL_ENCODED}&width=1080&quality=75` (o original está no parâmetro `src`).

---

## 2. Card de vídeo (listagens, home, atriz, relacionados)

Seletor do card: **`div[data-thumb-id]`** (57 na listagem, 50 na home, 23 na página da atriz).

| Dado | Como obter |
|---|---|
| ID | `card.dataset.thumbId` |
| URL do vídeo | `card.dataset.href` (igual a `data-slug`) |
| Título | `card.dataset.title` (formato `[Estúdio] Atriz1, Atriz2 (Título / data)`) |
| Thumbnails extras | `JSON.parse(card.dataset.images)` (só quando `data-has-multiple="true"`) |
| Qtd. de imagens | `card.dataset.totalImages` |
| Tem preview em vídeo | `card.dataset.videoPreview === "true"` |
| Duração | `card.querySelector('[data-zone="image"] span')` (texto tipo `32:43`) |
| Thumb principal | `card.querySelector('[data-poster] img').src` |
| Estúdio | `card.querySelector('a[data-ga-category="thumbnail_studio"]')` → `data-ga-label` = slug, `aria-label` = `producer: NOME` |
| Atores | `card.querySelectorAll('a[data-ga-category="thumbnail_actor"]')` → `data-ga-label` = slug (há 2 links por ator: foto e nome; deduplicar) |
| Data de publicação | `card.querySelector('time').dateTime` (ISO) |
| Botão favoritar | `button[aria-label="Add to bookmarks"]` |

Zonas internas: `[data-zone="image"]` e `[data-zone="infos"]`.

### Extrator pronto (content script)

```js
function parseCards(root = document) {
  return [...root.querySelectorAll('div[data-thumb-id]')].map(c => {
    const d = c.dataset;
    const actors = [...new Map(
      [...c.querySelectorAll('a[data-ga-category="thumbnail_actor"]')]
        .map(a => [a.dataset.gaLabel, { slug: a.dataset.gaLabel, href: a.getAttribute('href') }])
    ).values()];
    const studio = c.querySelector('a[data-ga-category="thumbnail_studio"]');
    return {
      id: d.thumbId,
      url: d.href,
      title: d.title,
      duration: c.querySelector('[data-zone="image"] span')?.textContent.trim() || null,
      poster: c.querySelector('[data-poster] img')?.src || null,
      images: d.images ? JSON.parse(d.images) : [],
      studio: studio ? { slug: studio.dataset.gaLabel, name: studio.getAttribute('aria-label').replace(/^producer:\s*/, '') } : null,
      actors,
      publishedAt: c.querySelector('time')?.dateTime || null,
    };
  });
}
```

Como o site hidrata no cliente, use `MutationObserver` no container da grade (`div.grid` que contém os `div[data-thumb-id]`) para pegar cards novos (botão "Load More Related Videos", troca de página sem reload, `aria-busy`).

---

## 3. Página de um vídeo (`/post/{uuid}/{slug}`)

**Fonte mais limpa: JSON-LD `VideoObject`**

```js
const ld = [...document.querySelectorAll('script[type="application/ld+json"]')]
  .map(s => JSON.parse(s.textContent)).find(j => j['@type'] === 'VideoObject');
```

Campos presentes: `@id`/`url`, `name` (título SEO, truncado), `description`, `thumbnailUrl[]`, `uploadDate`, `duration` (ISO 8601, ex. `PT40M14S`), `embedUrl` (ex. `https://doodstream.com/e/...`), `actor[].name`, `productionCompany.name`, `interactionStatistic.userInteractionCount` (views), `isFamilyFriendly`, `inLanguage`. Também há um `BreadcrumbList`.

Outros elementos do DOM:

| Elemento | Seletor / observação |
|---|---|
| Título completo | `h1` |
| Botões de mirror | `button[data-ad-locker="true"][title]` → `title` = `Doodstream`, `Mixdrop`, `Streamtape` (ícone via favicon do Google) |
| Overlay do player | `div[data-ad-locker="true"]` (poster + botões de mirror). O texto "🔒 Watch Ad (1 left)" indica que o player fica atrás de um bloqueio por anúncio |
| Atores (com stats) | `a[href^="/actors/"]` — texto contém nome + "videos / views / likes" |
| Estúdio | `a[href^="/producers/"]` |
| Categorias | `a[href^="/categories/"]` (ex.: `/categories/big-tits`) |
| Seções | `h2`: "Up Next", "Continue Watching", "Related Videos" |
| Relacionados | `div[data-thumb-id]`; os extras escondidos têm `[data-load-more-item]` / `[data-load-more-hidden]` (28 ocultos + botão "Load More Related Videos") |
| Botões utilitários | "Share", "Save", "Show more", "+N more", "Clear history" |
| Previews | `<video preload="none" src="...preview_video_....mp4">` nos cards |

Observação técnica: no HTML salvo só o `embedUrl` do JSON-LD (Doodstream) aparece como URL de player; os outros mirrors são botões e a URL real é resolvida pelo app depois do clique (não está no HTML estático). Para ver como isso funciona, o caminho é inspecionar a aba Network/os chunks JS do app com a página aberta.

---

## 4. Página de uma atriz (`/actors/{slug}`)

JSON-LD (`@graph`):
- `CollectionPage`: `name`, `description`, `numberOfItems`, `image`, `mainEntity`
- `Person`: `name`, `image`, `jobTitle`, `birthDate`, `birthPlace`, `interactionStatistic[]` (views, etc.)
- `BreadcrumbList`

E um segundo bloco `ItemList` com `VideoObject` para cada vídeo da atriz (`url`, `name`, etc.).

DOM:
| Dado | Seletor |
|---|---|
| Nome | `h1` |
| Foto de perfil | `[data-testid="profile-picture-container"] img` |
| Descrição | `p` logo abaixo do `h1` |
| Estatísticas | 3 pares `<span>valor</span><span>videos / views / likes</span>` perto do `h1` |
| Favoritar | `button[aria-label^="Add "][aria-label$="to bookmarks"]` |
| Redes sociais | `[data-testid="profile-social-links"] a[href]` (OnlyFans, X/Twitter, Indexxx...) |
| Vídeos | `div[data-thumb-id]` (seção `h2` "NOME HD Videos & Full Streaming Scenes") |
| Estúdios relacionados | `a[href^="/producers/"]`, atores relacionados `a[href^="/actors/"]` |

---

## 5. Listagens de atrizes / estúdios / categorias

Estrutura idêntica nas três (`/actors`, `/producers`, `/categories`):

- `h1` = `All Actors(4453 actors)` / `All Studios(1072 studios)` / `All Categories(1162 categories)` → total extraível por regex `\((\d[\d,]*)`
- Busca: `input[placeholder="Search actors..."]` (`Search studios...`, `Search categories...`)
- Paginação: `input[aria-label="Current page"]` com `min`, `max` (ex.: `149`) e `value`
- Card: contêiner que tem `a[href^="/actors/"]` (ou `/producers/`, `/categories/`); cada card tem **2 links iguais** (imagem e nome), então deduplique por `href`.

| Dado | Seletor dentro do card |
|---|---|
| Slug | `a[href]` → último segmento |
| Nome | `h2` |
| Imagem | `img` (via `/api/images?src=...`) |
| Favoritar | `button[aria-label^="Add "]` (`aria-pressed` = estado) |
| Último vídeo | `a[title^="Access the latest video"]` → `href` |
| Stats (atriz) | 3 blocos: videos, views, likes (ex.: `540`, `668.6K`, `1K`) |
| Stats (estúdio/categoria) | 3 números na mesma ordem (videos, views, likes), sem rótulo de texto |

Valores abreviados (`668.6K`, `42.4M`) → converter com:

```js
const n = s => { const m = /^([\d.,]+)\s*([KM]?)$/i.exec(s.trim()); if(!m) return null;
  return parseFloat(m[1].replace(/,/g,'')) * ({K:1e3,M:1e6}[m[2].toUpperCase()] || 1); };
```

---

## 6. Página principal (`/`)

- Estatísticas globais (hero): "85 videos today", "75,904 videos", "4,453 actors", "1,072 studios"
- Seções por `h2`: **Continue Watching**, **Most Popular of the week**, **Trending Performers of the month** (links de atrizes `/actors/...`)
- Chips de busca: `a[href^="/posts?search="]` (anal, bbc, creampie, cuckold, family, hijab, lesbian, milf...)
- Cards no mesmo formato da seção 2 (50 na home)

---

## 7. Elementos globais (todas as páginas)

- Busca: `input[name="search"]` (aria-label "Search"), botão "Display Search"
- Tema: botão `aria-label="Toggle theme"`; o tema fica no `localStorage` com chave `domain-theme-allpornstream.com`
- Sidebar: botão `aria-label="Toggle Sidebar"`; lista de atrizes populares como botões
- Botões do topo: "Auto Previews", "Contact Us", "Information"
- Favoritos/bookmarks: botões `aria-label="Add ... to bookmarks"` + página `/library`
- Histórico: "Continue Watching" / "Clear history" (provavelmente `localStorage`)
- Rodapé: `nav[aria-label="Footer"]`; breadcrumb: `nav[aria-label="Breadcrumb"]` + JSON-LD `BreadcrumbList`
- Scripts de terceiros (anúncios): `static.donkeyhug.com`, `detoxifylagoonsnugness.com`, `creative.whitetrafsa.com`, `go.whitetrafsa.com`; atributos `data-asg-ins`, `data-spots`, `data-cl-spot`, `data-slot`

---

## 8. Dicas para a extensão (Manifest V3)

1. **Matches**: `"matches": ["https://allpornstream.com/*"]`, `run_at: "document_idle"`.
2. **Navegação sem reload**: o Next.js troca de página por JS. Reaja com `MutationObserver` e/ou monitore `location.href` (por exemplo por polling leve ou `navigation` API) em vez de depender só do `load`.
3. **Prefira JSON-LD e `data-*`** a classes Tailwind; as classes mudam a cada deploy.
4. **Dados por rota**: use um roteador simples por `location.pathname` (`/posts`, `/post/`, `/actors`, `/actors/`, `/producers`, `/producers/`, `/categories`, `/categories/`).
5. **Armazenamento**: `chrome.storage.local` para favoritos, vistos, filtros, notas.
6. **Permissões mínimas**: `storage` e host permission do domínio; só adicione outras se a funcionalidade exigir.

## 9. Rede / API (extraído do HAR)

O HAR capturou a navegação `/posts` → página 2, com 47 requisições. Só 4 são do site; o resto é anúncio e rastreio (`whitetrafsa`, `magsrv`, `clarity.ms`, `google-analytics`, `donkeyhug`, `tapioni`, `topcams`). Nenhuma requisição levava cookie nem `Authorization`.

| Requisição | O que é |
|---|---|
| `GET /posts?page=2&_rsc=xxxxx` | **Paginação.** Headers: `rsc: 1`, `next-url`, `next-router-state-tree`. Resposta `text/x-component` (~600 KB), o formato "Flight" do React/Next.js. **Não é JSON limpo**: é a árvore React já renderizada, com os mesmos cards (`data-thumb-id`, `data-title`, `data-images`...) em texto escapado. |
| `GET /api/search/suggestions` | **JSON limpo, sem autenticação.** Cache de 60 s. Traz `actors[]`, `producers[]`, `categories[]` (8 de cada) e `trendingSearches[]`. Cada item: `name`, `count` (nº de vídeos), `thumb_url`, `image`, `likes`, `slug`, `views`. |
| `GET /api/ads?type=leaderboard` | Anúncios internos (veio vazio). |
| `GET /?_rsc=xxxxx` (header `next-router-prefetch: 1`) | Prefetch do roteador do Next. Ignorar. |

Na resposta RSC de `/posts?page=2`:
- Linha `c:` = JSON-LD `ItemList` com só 12 itens (versão SEO).
- Linha `7:` = `filters`, com 3 grupos (`actor`, `studio`, `category`). Cada opção tem `value`, `displayLabel`, `kebabValue` (slug) e `right` (contagem). **É um ótimo catálogo de atores, estúdios e categorias com contagem.**
- Os 50+ cards ficam dentro da árvore React, nas linhas `2:` e `13:`.

**Conclusão prática para a extensão:** não existe uma API JSON de listagem. Para ler outra página, o jeito mais simples é:

```js
const html = await (await fetch('/posts?page=3')).text();
const doc = new DOMParser().parseFromString(html, 'text/html');
const videos = parseCards(doc);          // o mesmo extrator da seção 2
```

O mesmo vale para `/actors?page=N`, `/producers?page=N` e `/categories?page=N`. Para busca, `/posts?search=termo`.
Para autocompletar, use `/api/search/suggestions` direto.

## 10. Coletas finais (feitas ao vivo no site em 15/12/2026)

### 10.1 Busca, ordenação e filtros (`/posts`)

A página de busca é a mesma `/posts`, com o mesmo card (`div[data-thumb-id]`, 57 por página). Muda só o `h1`: `Search results for "termo"`.

Todos os filtros viram **parâmetros na URL** e funcionam se você abrir a URL direto (testado com `fetch`, sem clicar em nada). Podem ser combinados.

| Parâmetro | Valores | Botão na página (`aria-label`) |
|---|---|---|
| `search` | texto livre (espaço vira `+`) | campo `input[name="search"]` |
| `sort` | (vazio = relevância), `date`, `rating`, `views` | "Sort by Relevance / Most Recent / Most Rated / Most Viewed" |
| `date` | `day`, `week`, `month`, `year` | "Filter by Today / Last 7 days / Last 30 days / Last Year" |
| `duration` | `under_5m`, `5_20m`, `20_45m`, `over_45m` | "Filter by Under 5 mins / 5 - 20 mins / 20 - 45 mins / Over 45 mins" |
| `actor` | slug (`cory-chase`) ou nome (`Cory+Chase`); os dois dão o mesmo resultado | chips com `aria-label` = nome |
| `studio` | slug (`evil-angel`) ou nome junto (`EvilAngel`); mesmo resultado | chips com `data-value` = slug |
| `category` | slug (`brunette`) | chips com `data-value` = slug |
| `page` | 1 a 100 | links `a[href*="page="]` |

Os botões de filtro têm `aria-pressed="true"` quando estão ligados. Os chips de atriz/estúdio/categoria ficam em carrosséis com botões `previous-filter` / `next-filter`.

Exemplos de URL que funcionam sozinhas:
- `/posts?actor=cory-chase` (540 vídeos, 10 páginas)
- `/posts?studio=evil-angel` (1.096 vídeos, 20 páginas)
- `/posts?category=brunette` (34.150 vídeos, mas só 100 páginas acessíveis)
- `/posts?search=milf&duration=over_45m` (2.646 vídeos, 47 páginas)

**Total de resultados:** o JSON-LD `ItemList` da página traz `numberOfItems` (ex.: `13849` para "milf"). É o jeito mais fácil de saber o total.

**Última página:** o último `a[href*="page="]` da paginação (ex.: `/posts?actor=cory-chase&page=10`).

**Busca sem resultado** (ex.: `?search=zzqxwvkjh`): o `h1` aparece normalmente, mas **não há nenhum card, nenhuma mensagem de "nada encontrado" e nenhum `ItemList`** no JSON-LD. Para detectar: `cards.length === 0`.

**Limite de 100 páginas:** vale para tudo. Com 57 por página, dá no máximo ~5.700 vídeos por combinação de filtros. Para ver mais, filtre mais (por atriz, estúdio, data etc.).

**Atenção:** o site às vezes devolve **erro 522** (Cloudflare, "Connection timed out"), principalmente com vários pedidos ao mesmo tempo. Na extensão, faça um pedido por vez e tente de novo se o `h1` vier com "Connection timed out".

### 10.2 API JSON de vídeos por ID (nova descoberta)

A página `/library` usa uma API que **devolve JSON limpo**, sem autenticação:

```
GET /api/posts?ids=ID1,ID2,ID3
```

- `ids` = os `data-thumb-id` (UUID) separados por vírgula. Testado com 57 de uma vez: voltaram os 57, na mesma ordem.
- Só funciona com `ids`. Sem `ids` (ou com `page`, `search`, `actor`) volta `{"posts":[]}`. **Não serve para listar**, só para completar dados de vídeos que você já conhece.
- O ID antigo (MongoDB) não funciona aqui; use o UUID.
- Cache de 60 s.

Formato da resposta (`{"posts":[...]}`), cada item:

| Campo | Exemplo / significado |
|---|---|
| `id` | UUID (o mesmo do `data-thumb-id`) |
| `mongodb_id` | ID antigo ou `null` |
| `slug` | caminho completo do vídeo (`/post/.../...`), pronto para usar como link |
| `video_title` | título completo |
| `video_duration` | duração em **segundos** (ex.: `1963`) |
| `item_publish_date` | data de publicação (ISO) |
| `created_at` / `scraping_datetime` | quando entrou no site |
| `actors[]` | `item_name`, `item_slug`, `item_thumb_url`, `item_type: "actor"` |
| `producers[]` | o mesmo formato, `item_type: "producer"` |
| `categories[]` | lista de slugs (ex.: `["blonde"]`) |
| `image_details[]` | thumb principal |
| `video_single_images[]` | thumbs extras |
| `video_splash_images[]`, `video_preview_url` | imagens/preview extras (podem vir vazios/`null`) |
| `views`, `like`, `dislike` | estatísticas |
| `site_name` | site de origem (ex.: `XMoviesForYou`) |

Essa resposta **não traz link de player**.

Exemplo de uso na extensão:

```js
async function detalhesPorId(ids) {
  const r = await fetch('/api/posts?ids=' + encodeURIComponent(ids.join(',')));
  return (await r.json()).posts;
}
```

### 10.3 Como o site guarda favoritos e histórico

Tudo fica no **`localStorage`** do navegador (nada vai para o servidor, não existe login). Nenhum `IndexedDB` é usado.

**`bookmarked_posts`** — vídeos favoritados (lista, o mais antigo primeiro):
```json
[{"id":"03c2c7af-62b9-429c-8212-02d526b1d24a","addedAt":1797360256728,"title":"[Estúdio] Atriz (Título / data)"}]
```
Só guarda `id`, `addedAt` (milissegundos) e `title`. A `/library` completa o resto chamando `/api/posts?ids=...` (seção 10.2).

**`bookmarked_entities`** — atrizes, estúdios e categorias favoritados, tudo na mesma lista:
```json
[
 {"type":"actor","slug":"cory-chase","name":"Cory Chase","thumbUrl":"https://img.apstream.org/thumbs/actor/head/...webp","addedAt":1797360269241},
 {"type":"producer","slug":"only-fans","name":"Only Fans","thumbUrl":"https://img.apstream.org/thumbs/producer/...jpg","addedAt":1797360279272},
 {"type":"category","slug":"brunette","name":"Brunette","thumbUrl":"https://img.apstream.org/thumbs/category/...webp","addedAt":1797360287866}
]
```
`type` pode ser `actor`, `producer` ou `category`.

**`apstream_recent_posts_allpornstream.com`** — histórico ("Continue Watching"). Um item é gravado **só por abrir a página do vídeo** (não precisa dar play):
```json
[{"id":"03c2c7af-...","href":"/post/03c2c7af-.../...","title":"...","poster":"https://...webp","producer":"BangBros","viewedAt":1797360292886}]
```

**`used_source_domains_data`** — último mirror usado: `{"domains":["streamtape.com"],"timestamp":...}`.

Outras chaves do `localStorage` são de anúncios/rastreio e podem ser ignoradas: `kad*`, `BetterJsPop_*` (pop-under), `asg_storage`, `clabdfr`, `JjfpFepHUdf12fadf`, `UGVyc2lzdFN0b3JhZ2U`, `__storage_test__`. Tema: `domain-theme-allpornstream.com` e `domain-theme-allpornstream.com-h`.

No `sessionStorage`: `apstream_search_grace_v1` (`{"isSearchEntry":false,"pvCount":7,"lastPath":"..."}`, contador de páginas vistas) e chaves de anúncios/Cloudflare (`asg_session_id`, `_cfPre_tabId`, `_cltk`).

**Na extensão:** um content script no domínio pode ler essas chaves direto (`JSON.parse(localStorage.getItem('bookmarked_posts') || '[]')`) para importar os favoritos do site. O formato pode mudar sem aviso, então trate erro.

### 10.4 Página `/library`

- `h1` "My Library"; vazia mostra `h2` "No posts saved yet" e botão "Explore All Posts".
- Abas (`role="tab"`, `aria-selected`): **Videos**, **Actors**, **Studios**, **Categories**, cada uma com o número de itens no texto (ex.: "Videos2").
- Ordenação: `role="combobox"` com texto "Newest Post Saved First".
- Botão "Clear Videos" (apaga os favoritos de vídeo).
- Os vídeos aparecem com o mesmo card `div[data-thumb-id]`; o botão vira `aria-label="Remove from bookmarks"`.
- Rede ao abrir: `GET /api/posts?ids=...` com os IDs de `bookmarked_posts`.

### 10.5 Outras chamadas vistas na rede

- `POST /api/post/view` — conta a visualização ao abrir um vídeo.
- `POST /api/analytics/view?path=...&ref=` — estatística de página (resposta 204).
- Não interessam à extensão.

### 10.6 O que não foi coletado

- **Links reais dos players (Doodstream/Mixdrop/Streamtape):** ficam atrás do bloqueio por anúncio, e descobrir como pular esse bloqueio não foi feito.