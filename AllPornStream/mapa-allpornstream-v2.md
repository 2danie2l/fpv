# Mapa do site allpornstream.com (base para a extensão)

Consolidação dos 7 arquivos HTML enviados (~3,9 MB) em uma referência única. Tudo abaixo foi extraído do DOM real das páginas, de um HAR de uma página de vídeo (`/post/...`) e de prints do Console e do Sources (versão final de 15/12/2026). O site é um app **Next.js** (HTML renderizado no servidor + hidratação), com classes Tailwind. Por isso **as classes CSS não são estáveis**: os seletores abaixo usam atributos `data-*`, `aria-label`, `href` e JSON-LD, que são muito mais confiáveis.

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

Outros atributos do card, sem uso conhecido: `data-has-splash`, `data-index`, `data-priority`. Os cards com preview em vídeo (`data-video-preview="true"`, 20 de 57 em `/posts`) trazem `<video>` com mp4 em `img.apstream.org`.

**Cards de anúncio dentro da grade (conferido em 15/12/2026):** numa listagem de 56 vídeos, a grade tinha 3 elementos a mais **sem** `data-thumb-id`. Todos são `div.ad-thumbnail-container` com `data-ad-locker="true"` e a etiqueta "Ad". Quem ler só `div[data-thumb-id]` ignora os anúncios sozinho. A classe `ad-thumbnail-container` tem nome próprio, mas não é garantida entre deploys.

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

Campos presentes: `@id`/`url`, `name` (título SEO, truncado), `description`, `thumbnailUrl[]`, `uploadDate`, `duration` (ISO 8601, ex. `PT40M14S`), `embedUrl` (mostra **um único** mirror, que varia por vídeo; ex. `https://streamtape.com/e/...` ou `https://doodstream.com/e/...`), `actor[].name`, `productionCompany.name`, `interactionStatistic.userInteractionCount` (views), `isFamilyFriendly`, `inLanguage`. Também há um `BreadcrumbList`.

Outros elementos do DOM:

| Elemento | Seletor / observação |
|---|---|
| Título completo | `h1` |
| Botões de mirror | `button[data-ad-locker="true"][title]` → `title` = nome do mirror (`Doodstream`, `Mixdrop`, `Streamtape`...; a lista varia por vídeo). O atributo `data-ad-locker` só existe enquanto o botão está bloqueado e some depois do desbloqueio (ícone via favicon do Google) |
| Overlay do player | `div[data-ad-locker="true"]` (poster + botões de mirror). O texto "🔒 Watch Ad (1 left)" indica que o player fica atrás de um bloqueio por anúncio (mecânica na seção 11) |
| Atores (com stats) | `a[href^="/actors/"]` — texto contém nome + "videos / views / likes" |
| Estúdio | `a[href^="/producers/"]` |
| Categorias | `a[href^="/categories/"]` (ex.: `/categories/big-tits`) |
| Seções | `h2`: "Up Next", "Continue Watching", "Related Videos" |
| Relacionados | `div[data-thumb-id]`; os extras escondidos têm `[data-load-more-item]` / `[data-load-more-hidden]` (28 ocultos + botão "Load More Related Videos") |
| Botões utilitários | "Share", "Save", "Show more", "+N more", "Clear history" |
| Visualizações | `[data-testid="post-views-stat"]` (ex. "2,622"); o JSON-LD trazia 2621 no mesmo instante, então o número muda |
| Tempo e likes | `[data-testid="post-elapsed-time"]` ("2 months ago"); a mesma região mostra a porcentagem de likes ("75 %") e os botões Like e Dislike |
| Linha de ações | `[data-testid="post-meta-actions-row"]` (Share, Download, Save) |
| Up Next | `[data-testid="up-next-track"]` (duração + título dos vídeos) |
| Botão de relacionados | `[data-testid="load-more-related-button"]` ("Load More Related Videos (+28)") |
| Chips de entidade | `[data-testid="entity-chip-name"]`, `entity-chip-type` e `entity-chip-stats`. Conferido em 15/12/2026: `entity-chip-type` traz o texto `Studio` ou `Actor`; `entity-chip-name` traz o nome. O `entity-chip-stats` vem com os números repetidos no texto (ex.: `243243 videos264.9K264930 views775775 likes`, lido como 243 vídeos, 264.930 views, 775 likes; é uma interpretação, a estrutura interna não foi inspecionada). Na página testada havia 4 chips (12 textos). Para o plugin, prefira o JSON-LD (atores e estúdio) a esses números |
| Previews | `<video preload="none" src="...preview_video_....mp4">` nos cards |

### 3.1 Lista de mirrors (corrigido)

A URL de cada mirror **não** fica escondida atrás do clique: a lista completa já vem no próprio HTML da página do vídeo e na resposta RSC (`GET /post/{id}/{slug}?_rsc=...`), dentro do payload do Next.js. Cada mirror é um objeto assim:

| Campo | Exemplo |
|---|---|
| `embed_url` | `https://streamtape.com/e/ag993alvPAixD7L` |
| `hosting_provider` | `streamtape`, `byse`, `embedorigin`, `my3cloud` (e, em outros vídeos, `mixdrop` e `doodstream`) |
| `file_code` | código do arquivo no host (pode ser `null`) |
| `status_code` / `status_text` | estado do link (`200`; `URL is accessible but Provider not found` para hosts não reconhecidos) |
| `current_url` / `origin_url` | URL de visualização e URL de origem |
| `video_size`, `video_single_image` | bytes e thumb, quando existem |

- Mirrors vistos: `streamtape.com`, `bysezejataos.com` (Byse), `embedorigin.cc`, `my3cloud.com`, `mxdrop.to` (Mixdrop) e `dooodster.com` (Doodstream). **Os domínios variam**, então identifique o mirror por `hosting_provider`, não por um domínio fixo. Os mirrors também variam de um vídeo para outro.
- Extração testada no Console de uma página de vídeo:

```js
const html = await (await fetch(location.href)).text();
const urls = [...html.matchAll(/embed_url\\?":\s*\\?"(https?:[^"\\]+)/g)].map(m => m[1]);
console.log([...new Set(urls)]);
```

- Buscar só as palavras "mixdrop" ou "doodstream" no HTML encontra apenas os rótulos dos botões, nunca as URLs.
- Para exibir o vídeo, o caminho mais simples é abrir o `embed_url` num `<iframe>`, como o próprio site faz. O que acontece dentro do player está em 10.6.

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
| Foto de perfil | `[data-testid="profile-picture-container"] img` (selo da galeria: `[data-testid="avatar-gallery-badge"]`) |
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
- Paginação: `input[aria-label="Current page"]` com `min`, `max` e `value`. Máximo: 149 em `/actors`, 36 em `/producers` e 39 em `/categories`, todas com 30 cards por página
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
- Sidebar: botão `aria-label="Toggle Sidebar"`; lista de atrizes populares como botões; `data-testid`: `sidebar-desktop-header`, `sidebar-auto-previews-toggle`, `sidebar-contact-button`
- Botões do topo: "Auto Previews", "Contact Us", "Information"
- Favoritos/bookmarks: botões `aria-label="Add ... to bookmarks"` + página `/library`
- Histórico: "Continue Watching" / "Clear history" (provavelmente `localStorage`)
- Rodapé: `nav[aria-label="Footer"]`; breadcrumb: `nav[aria-label="Breadcrumb"]` + JSON-LD `BreadcrumbList`
- Scripts de terceiros (anúncios): `static.donkeyhug.com`, `detoxifylagoonsnugness.com`, `creative.whitetrafsa.com`, `go.whitetrafsa.com`; atributos `data-asg-ins`, `data-spots`, `data-cl-spot`. O `data-slot` que aparece nas páginas é só de ícones (`data-slot="icon"`), não de anúncio. Mapa completo na seção 11.

---

## 8. Dicas para a extensão (Manifest V3)

1. **Matches**: `"matches": ["https://allpornstream.com/*"]`, `run_at: "document_idle"`.
2. **Navegação sem reload**: o Next.js troca de página por JS. Reaja com `MutationObserver` e/ou monitore `location.href` (por exemplo por polling leve ou `navigation` API) em vez de depender só do `load`.
3. **Prefira JSON-LD e `data-*`** a classes Tailwind; as classes mudam a cada deploy.
4. **Dados por rota**: use um roteador simples por `location.pathname` (`/posts`, `/post/`, `/actors`, `/actors/`, `/producers`, `/producers/`, `/categories`, `/categories/`).
5. **Armazenamento**: `chrome.storage.local` para favoritos, vistos, filtros, notas.
6. **Permissões mínimas**: `storage` e host permission do domínio; só adicione outras se a funcionalidade exigir.
7. **Mirrors**: leia os `embed_url` do payload da própria página (3.1) e identifique o mirror por `hosting_provider`. Não esconda `[data-ad-locker]` em bloco: o atributo marca anúncios e também o botão de mirror enquanto bloqueado (seção 11).

## 9. Rede / API (extraído do HAR)

O HAR capturou a navegação `/posts` → página 2, com 47 requisições. Só 4 são do site; o resto é anúncio e rastreio (`whitetrafsa`, `magsrv`, `clarity.ms`, `google-analytics`, `donkeyhug`, `tapioni`, `topcams`). Nenhuma requisição levava cookie nem `Authorization`.

| Requisição | O que é |
|---|---|
| `GET /posts?page=2&_rsc=xxxxx` | **Paginação.** Headers: `rsc: 1`, `next-url`, `next-router-state-tree`. Resposta `text/x-component` (~600 KB), o formato "Flight" do React/Next.js. **Não é JSON limpo**: é a árvore React já renderizada, com os mesmos cards (`data-thumb-id`, `data-title`, `data-images`...) em texto escapado. |
| `GET /api/search/suggestions` | **JSON limpo, sem autenticação.** Cache de 60 s. Traz `actors[]`, `producers[]`, `categories[]` (8 de cada) e `trendingSearches[]`. Cada item: `name`, `count` (nº de vídeos), `thumb_url`, `image`, `likes`, `slug`, `views`. |
| `GET /api/ads?type=leaderboard` | Anúncios internos (veio vazio). A configuração real de anúncios vem no payload da página (seção 11). |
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

**Confirmado em 15/12/2026 no DOM de uma busca:** `/posts?search=stepsis` deu `h1` = `Search results for "stepsis"`, 57 cards, `numberOfItems` = 511 e última página `/posts?search=stepsis&page=9` (511 ÷ 57 = 8,96, ou seja, 9 páginas). Os botões de filtro com `aria-pressed="true"` eram 3 nessa página, mas o conteúdo não foi lido (provavelmente os padrões de ordenação, data e duração; não confirmado).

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

Outras chaves do `localStorage` são de anúncios/rastreio e podem ser ignoradas pela extensão (a chave `kad*` é candidata a guardar o período de espera dos anúncios `cpm`, sem confirmação, seção 11): `kad*`, `BetterJsPop_*` (pop-under), `asg_storage`, `clabdfr`, `JjfpFepHUdf12fadf`, `UGVyc2lzdFN0b3JhZ2U`, `__storage_test__`. Tema: `domain-theme-allpornstream.com` e `domain-theme-allpornstream.com-h`.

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
- `POST /cdn-cgi/challenge-platform/...` e `POST /cdn-cgi/rum`: telemetria do Cloudflare, ignorar.
- `POST /api/post/view` com corpo `{"id":"<uuid>"}` → `{"success":true,"id":"...","buffered":true}` (HAR de uma página de vídeo).
- Na página de vídeo, a navegação por RSC (`GET /post/{id}/{slug}?_rsc=...`) devolve ~600 KB com a lista de mirrors e a configuração de anúncios.
- Não interessam à extensão.

### 10.6 Links dos players

Os links dos mirrors **estão no HTML e no payload RSC** da página do vídeo (seção 3.1), não atrás do bloqueio. O bloqueio por anúncio só controla a interface (seção 11). A extensão pode ler os `embed_url` direto e abrir o mirror num iframe.

O que acontece **dentro** do player (observado no HAR de um mirror Byse, só descrição):

1. `GET bysezejataos.com/api/videos/{code}/embed/details`: metadados e `embed_frame_url` (`bxpway.org/u5xde/{code}`).
2. `GET bxpway.org/api/videos/{code}/embed/settings`: `captcha_required: true`, `ads_mode: "1"`, controles de país e VPN.
3. `POST /api/videos/access/challenge` e `/access/attest`: o navegador assina um desafio com chave P-256 e recebe um token de curta duração.
4. `POST .../embed/captcha` e `.../captcha/verify`: proof-of-work (`sha256-leading-zero-bits`, dificuldade 16).
5. `POST .../embed/playback`: payload criptografado (`AES-256-GCM`).
6. O player pede `master.m3u8` e os `.ts` num CDN, com `t`, `s` e `e` assinados na URL.

Esse fluxo é controle de acesso do host de vídeo, não do site. Ele não é replicado nem automatizado neste mapa, e a extensão não precisa dele.

---

## 11. Anúncios

### 11.1 Configuração (vem no payload)

O payload da página de vídeo traz três arrays: `postButtonAds`, `videoPlayerAds` e `skyscraperAds` (este veio sem itens no vídeo capturado). Cada item tem `id`, `ad_network_name`, `placement_type`, `placement_index`, `open_count`, `zone_id`, `zone_type`, `zone_size`, `zone_script`, `placement_path`, `placement_activated`, `zone_activated`, `is_global` e `site_id`.

Itens vistos (10 `video-player`, 3 `thumbnail`, 1 `post-button`):

| Posição | Rede | `zone_type` | Observação |
|---|---|---|---|
| `post-button` | StripChat | `direct-link` | `go.whitetrafsa.com/easy?...creativeId=post-button` |
| `video-player` idx 0 | AdSpyglass | `in-stream-video` e `banner` 300x250 | `static.donkeyhug.com/api/spots/{zone}`; o banner usa iframe de `creative.whitetrafsa.com` (`pause-overlay`) |
| `video-player` idx 0 | ExoClick | `banner` 300x250 | zona 5519236 |
| `video-player` idx 1 a 7 | AdsTerra, HilltopAds, TrafficStars, ClickAdu, CandyAI, StripChat, ClothOff | `direct-link` | `open_count` varia entre 1 e 2 |
| `thumbnail` | AdSpyglass (516134), ClickAdu (2129022), StripChat | `banner` 300x250 | entram na grade nos índices 3, 5 e 10 |

### 11.2 Seletores e hosts

| O quê | Como identificar |
|---|---|
| Banner de thumbnail | `div[data-asg-ins][data-spots]` (`data-spots` = `zone_id`), script `static.donkeyhug.com/5k8Q3sj3.js` |
| Atributos de slot | `data-asg-ins`, `data-spots`, `data-cl-spot`. O `data-slot` das páginas é só de ícones (`data-slot="icon"`), não de anúncio |
| Banner no DOM (AdSpyglass) | `div.ad-inner[data-ad-locker="true"][role="complementary"][aria-label="Advertisement"]`, 300x250, com `style="transform: scale(0)"` no estado salvo; dentro dele o `<script src="//static.donkeyhug.com/5k8Q3sj3.js">` e `div[data-asg-ins][data-spots="516134"]` |
| Banner no DOM (ClickAdu) | `div[data-cl-spot="2129022"]` com `detoxifylagoonsnugness.com/bn.js` (`data-clbaid`) |
| Iframe StripChat | `iframe[title="stripchat"]` 300x250 com `display:none !important`; `src` em `creative.whitetrafsa.com/widgets/v4/Universal?...&tag=girls` (o `tag` muda por página: `girls`, `anal`) |
| Autopromoção | cada bloco `ad-inner` vem com o texto "Get your ad on allpornstream.com" e um botão |
| Link de cam | `[data-testid="post-meta-ads-row"]` na página de vídeo ("Live Cam"), que corresponde ao anúncio `post-button` |
| Presença por página | nos arquivos salvos há 3 blocos `ad-inner` (AdSpyglass, ClickAdu e o iframe StripChat) na página de vídeo, na de atriz e em `/posts`, e nenhum na home, em `/actors`, `/producers` e `/categories` (observação de um único dia) |
| Card de anúncio na grade | `div` com `data-ad-locker="true"` e `data-load-more-item`, etiqueta "Ad", link com `target="_blank"` e `rel="nofollow noopener"` |
| Hosts | `donkeyhug.com`, `detoxifylagoonsnugness.com`, `whitetrafsa.com` (inclui `go.` e `creative.`), e `magsrv`, `tapioni`, `topcams`, mais rastreio em `clarity.ms` e `google-analytics` |

Cuidado: `data-ad-locker="true"` marca anúncios **e** o botão de mirror enquanto bloqueado. Esconder tudo com esse atributo esconde o player. Inferência dos trechos de código, não testada: o card de anúncio é um `div[data-ad-locker]` com um link `rel="nofollow noopener"`, e o botão de mirror é um `button` sem esse link.

### 11.3 Como funciona o bloqueio (código do cliente)

Lido de trechos minificados dos chunks de `_next/static/chunks` (prints do Sources). Os nomes de variáveis pertencem ao build e mudam a cada deploy.

- **Botão de mirror:** `aria-label` "Watch Ad (N left)" e `data-ad-locker="true"` só enquanto está bloqueado. Desbloqueado, o rótulo vira "Play video" e o atributo some. O clique chama o handler que escolhe o próximo anúncio de `videoPlayerAds`.
- **Lista de anúncios:** cada `zone_script` é dividido por espaços e quebras de linha. As URLs e os `src` de `<script>` viram itens com `networkName`, `zoneId`, `placementIndex` e `openCount`, onde `openCount` é o `open_count` arredondado para baixo, com mínimo 1.
- **Tipo de monetização:** o nome da rede, em minúsculas, decide entre `affiliate` e `cpm`. Para `cpm` o código grava a hora do clique (`Date.now()`) junto com o `openCount`, e existe um ramo com o evento `cpm_cooldown_free_unlock`. Isso indica um período de espera por rede, depois do qual o vídeo desbloqueia sem novo anúncio (leitura do código, não testada).
- **Aberturas:** o botão do post (`ad_post_button`), o botão de filtro (`ad_filter_button`) e os cards de thumbnail (`ad_thumbnail`) abrem `window.open(url, "_blank", "noopener")`. Cada abertura envia um evento `ad_click` com `label` igual ao `zone_id` e `value` igual ao `placement_index`.
- **Scripts de anúncio:** um listener global de clique procura `closest("[data-ad-locker]")` e, na primeira vez, injeta os scripts da rota criando `<script>` no `head` (com `requestIdleCallback`), uma vez por script.

### 11.4 Armazenamento ligado a anúncios

Chaves do `localStorage`: `kad*`, `BetterJsPop_*` (pop-under), `asg_storage`, `clabdfr`, `JjfpFepHUdf12fadf`, `UGVyc2lzdFN0b3JhZ2U`, `__storage_test__`. Do `sessionStorage`: `asg_session_id`, `_cfPre_tabId`, `_cltk`, `apstream_search_grace_v1` (`pvCount`). Nenhuma foi confirmada como a chave do período de espera.

### 11.5 Requisições de anúncio vistas no HAR de `/posts` (47 requisições, 4 do site)

| Host | O que faz |
|---|---|
| `static.donkeyhug.com/api/v2/items/{zone}` | devolve JSON com o código do banner (no capturado, um iframe de `blushafter.com`) e `settings.label` "Ads by Adspyglass" (desligado) |
| `static.donkeyhug.com/api/click/{id}` | registro de clique |
| `cdn2.tapioni.com/adgpt.js` | script de anúncio |
| `go.whitetrafsa.com/config`, `/app/domain-checker/*`, `/api/models?landing=WidgetV4Universal&tag=...` | configuração e lista de modelos do widget StripChat, que muda com o `tag` |
| `topcams.tv/checkUrl` e `br.topcams.tv/checkUrl` | verificação de URL do widget |
| `s.magsrv.com/v1/api.php`, `s.magsrv.com/cimp.php`, `a.magsrv.com` | ExoClick: dados do anúncio e contagem de impressão |
| `z6v2p9a8.bkcdn.net/library/.../*.mp4` | vídeos de preview dos anúncios (iniciados por `a.magsrv.com`), não são conteúdo do site |
| `l.clarity.ms`, `analytics.google.com` | rastreio |

`GET /api/ads?type=leaderboard` veio vazio de novo (resposta de 23 bytes).

---

## 12. Resultados dos testes de 15/12/2026 (destino: plugin do CloudStream)

O mapa passou a servir a um **plugin do CloudStream**, que baixa o HTML pela rede e lê os dados **sem rodar o JavaScript do site**. Por isso o bloqueio por anúncio (seção 11) nunca é acionado, e `localStorage`, `MutationObserver` e favoritos do site (seção 10.3) não se aplicam.

Testes feitos no PC do usuário (Windows, `curl.exe` e PowerShell, User-Agent `Mozilla/5.0`, sem cookies):

| Teste | Resultado |
|---|---|
| `GET /posts?search=stepsis` (curl) | HTTP 200, arquivo de 1.599.442 bytes, 114 ocorrências do texto `data-thumb-id`. Conferido depois por contagem de texto (regex, não por um leitor de HTML de verdade): **57 tags `<div ... data-thumb-id="...">` no HTML** e **57 cópias escapadas (`data-thumb-id\"`) nos dados internos do Next.js**, o que explica o 114. O plugin lê só as 57 tags `div` |
| Conteúdo do HTML do servidor (mesmo arquivo) | 6 blocos `application/ld+json`; `numberOfItems` = 511; `h1` = `Search results for &quot;stepsis&quot;` (vem com entidades HTML, que um leitor de HTML como o Jsoup decodifica sozinho); 3 ocorrências de `ad-thumbnail-container` (os 3 cards de anúncio). O primeiro card tem os atributos `data-thumb-id`, `data-href`, `data-slug`, `data-title` e `data-images` (este com as aspas escritas como `&quot;`, também decodificadas pelo leitor de HTML), como no mapa |
| `GET /post/{id-antigo}/{slug}` (curl) | HTTP 200. Os `embed_url` estão no HTML puro: `https://mxdrop.to/e/dkjdewlruwkklm` e `https://dooodster.com/e/pilvdufxf7sf` (Mixdrop e Doodstream). Só as URLs foram lidas, não os campos `hosting_provider` |
| UUID de um vídeo antigo | O HTML da página trouxe 7 UUIDs. Ao consultar `/api/posts?ids=` com os 7, **voltou só 1 vídeo**: `id` = `c3046127-6806-4f16-84ff-d40a671faa8f` e `mongodb_id` = `673cb734b5ee002551e6f1a5`, o mesmo da URL. Logo, a página do vídeo antigo contém o UUID dele, mas junto de outros UUIDs que a API não reconheceu como vídeos. Como saber qual é o certo sem chamar a API: não confirmado |
| `GET /api/posts?ids=...` sem navegador | 1ª tentativa: **erro 522**; 2ª tentativa, 5 s depois: funcionou. O plugin deve tentar de novo (2 a 3 vezes, com pausa) quando receber 522 |

Vídeos antigos (ID de 24 caracteres na URL), encontrados na listagem testada: `/post/673cb734b5ee002551e6f1a5/pure-taboo-lexi-luna-help-my-boy-a-lexi-luna-story-11-19-2024`, `/post/67f54930c630cd49bc2e4d45/pure-taboo-alison-rey-foot-in-the-door-04-08-2025` e `/post/6774a2d99553d64e9d037e8f/pure-taboo-millie-morgan-digging-up-the-past-12-31-2024`. Para achar mais: pegar os cards cujo `data-href` não contém o `data-thumb-id`.

O que o plugin pode ignorar: toda a seção 11 (anúncios), o período de espera dos anúncios `cpm`, a escolha de qual anúncio abrir, `skyscraperAds` e as chaves de armazenamento. Os links dos mirrors já estão no HTML, então não há nada a desbloquear.

Hosts que exigem verificação própria do player (como o Byse, seção 10.6) não fazem parte do plugin; use só mirrors que abrem normalmente.

---

## 13. Pendências

- Conferir com um leitor de HTML de verdade (como o Jsoup do plugin) que `div[data-thumb-id]` rende 57 cards. A contagem de 57 tags foi feita por regex, que concorda, mas não é a mesma coisa. O JSON-LD está no HTML do servidor (6 blocos, `numberOfItems` = 511); falta ver quais tipos (`ItemList`, `CollectionPage`...) há nos 6 blocos.
- Testar de fora do PC do usuário (celular ou rede do CloudStream) e com o User-Agent que o CloudStream usa. Só foi testado de um PC com `Mozilla/5.0`.
- Frequência do erro 522 (a API deu 522 na 1ª de 2 tentativas; os pedidos de página, feitos poucas vezes, não deram). Amostra pequena.
- Qual UUID, dentre os que aparecem no HTML de um vídeo antigo, é o do próprio vídeo, sem chamar a API.
- Campo `hosting_provider` e compatibilidade dos hosts (Mixdrop, Doodstream, Streamtape...) com os extratores do CloudStream usado.
- Estrutura interna do `entity-chip-stats` e função de `data-has-splash`, `data-index` e `data-priority` (o teste 2 de 15/12 não mostrou a segunda lista).
- Conteúdo dos 3 filtros com `aria-pressed="true"` na busca.
- `/posts` com `data-ad-locker`: se os cards de anúncio sempre vêm sem `data-thumb-id` (visto em uma página).
- Mirrors e zonas de anúncio vêm de poucos vídeos e podem mudar entre vídeos e entre deploys.
