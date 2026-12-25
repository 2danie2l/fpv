# Mapa do site tube.perverzija.com (base para a extensão)

Versão 2: 24/12/2026. Tudo o que estava marcado como "falta testar" na versão 1 foi testado (seção 14). Junta duas fontes:
1. **Navegação ao vivo** no site (rotas, busca, API, ordenações, limites) e nos players, **com vídeos tocando de verdade**.
2. **Código real** de 9 páginas salvas por você: inicial, busca (páginas 1 e 2), um vídeo, tags, estúdios, atrizes, favoritos e o banco de dados (db.perverzija.com).

Legenda: ✅ confirmado · ⚠️ não confirmado (testar)

> O passo a passo da criptografia do **player** continua no guia que você já tem, o `mapa-perverzija.md` do repositório. Aqui entra o que é novo sobre ele (seção 9).

---

## 0. Resumo: qual endereço usar para cada coisa

O site tem endereços internos que respondem em JSON, bem mais leves que as páginas.

| Quero | Melhor endereço | Tamanho |
|---|---|---|
| Busca por texto | `/pg-search.php?q=...` (seção 3) | ~65 KB por 48 vídeos |
| Vídeos de uma atriz | `/pg-search.php?q=&f_star={slug}` | ~65 KB por 48 (a página HTML tem ~740 KB) |
| Vídeos de 1 a 5 estúdios, tags, redes | `/pg-search.php` com `f_studio`, `f_tag`, `f_cat` | igual |
| Vídeos de muitos estúdios juntos (grupo Família) | `/wp-json/wp/v2/posts?categories=ID,ID,...` (seção 4) | ~47 KB por 40, sem capa |
| Mais vistos, mais curtidos, mais longos | `/pg-search.php?...&sort=views` | igual |
| Trending (mundo ou Brasil) | `admin-ajax.php?action=pg_f_trend&c=br&p=w` (seção 5) | ~130 KB por 60 vídeos |
| Relacionados de um vídeo | `admin-ajax.php?action=pg_f_traka&v=rel` (seção 5) | ~28 KB por 12 |
| Dados de vídeos pelo ID (favoritos) | `admin-ajax.php?action=wpfp_meta&full=1&ids=...` (seção 5) | ~108 KB por 48 |
| Endereço do player | sai da **prévia** que já vem no JSON (seção 9) | nada a baixar |

**Velocidade:** o `/pg-search.php` aceita um pedido atrás do outro. O `/wp-json` bloqueia rápido (seção 12). Sempre que der, prefira o primeiro.

---

## 1. Base

| Item | Valor |
|---|---|
| Domínio | `https://tube.perverzija.com` |
| Motor | **WordPress**, tema TrueMag, com um tema extra por cima (`pg-tema-f`) ✅ |
| Proteção | **Cloudflare** ✅ (limites na seção 12) |
| Idioma | só inglês ✅ |
| Login | não precisa ✅ |
| Cookies | não precisa ✅. A busca, o `wpfp_meta` e o Trending também responderam **fora do navegador**, sem cookie e de outra rede ✅ |
| Total de vídeos | 114.723 em 24/12/2026 ✅ |
| Número (ID) do vídeo | é o ID do post do WordPress; o mesmo número vale no site, no `/wp-json`, na busca e no banco de dados ✅ |
| Títulos | `Estúdio – Atriz(es) – Título` ✅ (na busca em JSON vem com `-` comum; no HTML vem com `–`) |

---

## 2. Rotas (URLs) ✅

Página N = acrescentar `page/N/` no fim. As listas em HTML trazem **64 vídeos por página**, do mais novo para o mais antigo.

| Página | URL | Observação |
|---|---|---|
| Início | `/` e `/page/2/` | diz ter 1.793 páginas, mas **só abre até a 1.700** (depois volta para o início) |
| Trending | `/trending/` | montada por script; use a seção 5 |
| Featured | `/featured-scenes/` | categoria 10530, 11 páginas |
| Só cenas (sem filmes) | `/studio/` | categoria 9276 |
| Um estúdio | `/studio/{rede}/{estudio}/` | ex.: `/studio/teamskeet/pervmom/` |
| Uma rede | `/studio/{rede}/` | ex.: `/studio/teamskeet/` = 122 páginas |
| Estúdio sem saber a rede | `/studio/{estudio}/` ou `/?category_name={estudio}` | os dois levam ao endereço certo ✅ |
| Filmes completos | `/full-movie/` · `/full-movie/erotic-movies/` | categoria 18894, 43 páginas · categoria 43122, só 3 filmes |
| VR | `/vr/` | categoria 40509, 5 páginas |
| Uma tag | `/tag/{slug}/` | ex.: `/tag/milf/` = 330 páginas; 4K = `/tag/4k-quality/` (tag 40294); legendados = `/tag/subtitles/` (tag 42260, 92 páginas) |
| Uma atriz | `/stars/{slug}/` | também serve para atores |
| Listas completas | `/studios/` · `/stars/` · `/tags/` | seção 8 |
| Busca | `/?s={texto}` | **a página vem vazia**: os vídeos são colocados por script (seção 3) |
| Busca avançada | `/advanced-search/` | leva para `/?s=&filters=1` |
| Um vídeo | `/{slug}/` | sem número no endereço; `/?p={ID}` leva ao vídeo certo ✅ |
| Favoritos | `/your-favourite-videos/` | seção 10 |
| RSS | `/feed/`, e também `/tag/{slug}/feed/`, `/stars/{slug}/feed/` | 30 vídeos cada ✅ |

**Endereço que não existe** (vídeo, atriz, ou página depois da última de um estúdio) → resposta **404** de verdade ✅. **Exceção:** no início, da página 1.701 em diante o site responde 200 e mostra a **página 1 de novo**. Confira o endereço final.

### Ordem nas páginas HTML
`?orderby=date` · `title` · `view` · `like` · `comment` (ex.: `/studio/?orderby=view` = mais vistos) ✅
**Só serve para a primeira página.** A página 2 com `orderby` foi bloqueada pelo Cloudflare nas duas vezes que tentei (um estúdio e uma tag), e em `/studio/` nem existe botão de próxima. Para ordenar, use o `sort` da seção 3.

---

## 3. A busca em JSON: `/pg-search.php` ✅ (o achado mais útil)

É o endereço que a própria página de busca usa. Funciona **sem texto**, só com filtros, então serve também para listar atriz, estúdio e tag.

```
/pg-search.php?q=stepmom&sort=rel&page=1&per_page=48
/pg-search.php?q=&f_star=cory-chase&sort=newest&page=1&per_page=48
/pg-search.php?q=&f_studio=pervmom,dadcrush&sort=views&page=1&per_page=48
```

| Parâmetro | Valores |
|---|---|
| `q` | texto (pode ser vazio) |
| `sort` | `rel` (relevância) · `newest` (adicionados há pouco) · `release` (data de lançamento) · `views` · `views30` (em alta nos últimos 30 dias) · `likes` · `longest` · `shortest`. **Com filtro e sem texto, as 7 ordens funcionam certinho** (conferi 48 vídeos em cada uma) ✅. **Com texto, não:** a relevância vem antes e a ordem sai misturada ✅ |
| `page` / `per_page` | `per_page` vai de **12 a 48**; fora disso o site ajusta sozinho ✅ |
| `f_studio` | slug do estúdio. Vários separados por vírgula = **qualquer um** deles ✅. Para uma **rede inteira**, use `f_cat`: `f_studio=teamskeet` devolve só 4 vídeos ✅ |
| `f_cat` | slug de categoria: rede (`teamskeet`), estúdio, `featured-scenes`, `vr`, `full-movie`. Vários = **qualquer um** ✅ |
| `f_star` | slug da atriz. Vários = vídeos com **todas** juntas ✅ |
| `f_tag` | slug da tag. Vários = vídeos com **todas** ✅ |
| `f_dur` | `0-15` · `15-30` · `30-60` · `60+` em minutos (no endereço, o `+` vira `%2B`) ✅ |
| `f_days` | só `7` ou `30` (últimos dias). Outro número é ignorado ✅ |
| `gender` | `f` · `m` · `t` · `all`: muda só a lista de atrizes sugeridas nos filtros, **não** muda os vídeos ✅ |

Filtros de tipos diferentes se somam (ex.: PervMom + Cory Chase + MILF = 4 vídeos) ✅.

### Limites importantes ✅
1. **No máximo 5 valores por filtro.** Mandei 8 estúdios e ele usou só os 5 primeiros, sem avisar. Dá para conferir em `applied_filters`. Por isso o grupo Família (87 estúdios no Perverzija) precisa continuar no `/wp-json`.
2. **No máximo 1.000 resultados.** Quando corta, vem `total_hits_capped: true` (com 48 por página, são 21 páginas).
3. **Página depois da última repete a última** em vez de vir vazia (pedi a 22 e veio a 21). Para saber que acabou, compare com `total_pages`, senão a lista nunca termina.
4. Slug que não existe → resposta 200 com `total_hits: 0`.

### Resposta
```json
{"ok":true,"page":1,"per_page":48,"total_hits":583,"total_hits_capped":false,"total_pages":13,
 "applied_filters":{...},"available_sorts":[...],"spotlight":null,"hits":[...],"extra_hits":[],
 "facets":{"networks":[36],"studio":[80],"stars":[80],"tags":[80],"duration":[4]}}
```

Cada item de `hits`:

| Campo | O que é |
|---|---|
| `id`, `slug`, `title` | número, slug e título |
| `url` | endereço **sem o domínio** (`/slug/`) → colocar `https://tube.perverzija.com` na frente |
| `thumb` | capa em tamanho original (a mais pesada) |
| `preview_mp4` | prévia curta em vídeo → dela sai o **player** (seção 9) |
| `duration_s` | duração em segundos (pode faltar) |
| `studio_slug`, `studio_name` | estúdio |
| `stars_slug[]`, `stars_name[]` | atrizes e atores, na mesma ordem |
| `publish_ts` | data em que entrou no site |
| `release_date` | data de lançamento no estúdio (falta em uns 17% dos que vi) |
| `views_total`, `views_30d`, `likes` | números |

- `spotlight` vem preenchido quando o texto é o nome de uma atriz ou estúdio (testei "Cory Chase", "pervmom" e "perv mom") ✅: traz `type`, `slug`, `url`, `photo`, `scene_count`. **Ótimo para abrir a atriz direto**, e resolve o problema da ordem: achou o `slug`, refaça o pedido com `f_star` ou `f_studio` e sem texto.
- `facets` traz as atrizes, tags e estúdios mais comuns naquele resultado, com a contagem.

### Sugestões enquanto digita ✅
`/pg-search.php?mode=suggest&q=cory+ch`
→ `entities` (atrizes e estúdios: `type`, `name`, `slug`, `scene_count`, `photo`, `aliases`) e `scenes` (vídeos).

### Procurar o slug de um estúdio, atriz ou tag ✅
`/pg-search.php?mode=facet_search&facet=studio&fq=perv%20mom&q=` → acha `pervmom` mesmo com espaço no nome.
`facet` = `studio`, `stars` ou `tags`. Em `stars`, o padrão mostra só mulheres; com `&gender=all` aparecem os homens também, e cada nome vem com `g` (`f`, `m`) ✅.

---

## 4. API do WordPress: `/wp-json/wp/v2/` ✅

É a que a extensão já usa. Continua sendo a melhor para **muitos estúdios ao mesmo tempo**.

| Para quê | Endereço |
|---|---|
| Vídeos de vários estúdios | `/posts?categories=11389,8974&per_page=40&page=1` |
| Vídeos com uma tag | `/posts?tags=6030` |
| Descobrir o ID | `/categories?slug=pervmom&_fields=id,name,slug,count,parent` · `/tags?slug=milf` |

- Total no cabeçalho `X-WP-Total`, páginas em `X-WP-TotalPages`. Página depois da última → **400** ✅. Vai até o fim do site, sem corte (abri a página 2.800) ✅
- **Atrizes não existem aqui** (só categorias e tags) ✅. Mas dá para saber quais são: peça o campo `class_list`, que traz `stars-cory-chase`, `category-pervmom`, `tag-milf` ✅
- `date` vem no horário da Europa (hoje, 1 hora à frente do UTC). Use `date_gmt` ✅
- **Peso:** com capa (`_embed=wp:featuredmedia`), 40 vídeos = **408 KB**. Sem capa, com `_fields=id,date_gmt,link,title,class_list`, 40 vídeos = **47 KB** ✅
- **Limite de velocidade medido** ✅: com 1,2 s entre os pedidos (a fila atual da extensão), **5 de 8 foram bloqueados**. Com 2,5 s, 4 de 8. Com 4 s, 1 de 6. Com **5,5 s, nenhum**.
- Dica: pedir a lista leve e depois buscar capa, duração e prévia de todos de uma vez com o `wpfp_meta` (seção 5). Dá uns 140 KB em vez de 408 KB, em dois pedidos.

---

## 5. Outros endereços internos ✅

Todos começam com `/wp-admin/admin-ajax.php?action=` e respondem em JSON.

| Para quê | Endereço |
|---|---|
| **Dados de vídeos pelo ID** | `wpfp_meta&full=1&ids=244381,1263266` (**até 300 de uma vez**; pedi 400 e vieram 300) ✅. ID que não existe simplesmente não volta |
| **Trending** | `pg_f_trend&c=ww&p=w` → 60 vídeos. `p` = `d` (dia), `w` (semana), `m` (mês). `c` = `ww` (mundo) ou o país: `br`, `us`, `in`, `de`, `gb`, `fr`, `it`, `es`, `mx`, `jp`... (30 países) |
| Estúdios, atrizes e tags em alta | `pg_f_trend_termini&c=br&p=m` → `s` (estúdios), `z` (atrizes, com foto em `i`), `t` (tags) |
| **Relacionados** | `pg_f_traka&m=1&v=rel&p={ID}&t=&o=0&n=12` |
| Mais da atriz | `pg_f_traka&m=1&v=star&p={ID}&t={slug-atriz}&o=0&n=24` |
| Mais do estúdio | `pg_f_traka&m=1&v=studio&p={ID}&t={slug-estudio}&o=0&n=24` |
| Atrizes mais populares | `pg_f_zvijezde` → 2.273 itens `["cory-chase","Cory Chase",582]` |

No `pg_f_traka`: `o` = a partir de qual vídeo (0, 24, 48...), `n` = quantos (**máximo 24**). O cabeçalho `X-PG-Vise` diz se tem mais (`1`) ou acabou (`0`) ✅. 
**Cuidado:** ele vai só até o vídeo **2.000**. Com `o` maior que isso, repete para sempre os mesmos vídeos e continua dizendo `X-PG-Vise: 1` ✅. Pare em 2.000.

Formato de cada vídeo nesses endereços:

| Campo | O que é | Campo | O que é |
|---|---|---|---|
| `id`, `title`, `url` | básico (link completo) | `ts` | data em que entrou no site |
| `thumb` | capa pequena (300 px) | `rd` | data de lançamento |
| `ss` | capa em todos os tamanhos | `v` / `l` | views / curtidas |
| `pv` | prévia em vídeo → player | `st` | atrizes `[nome, link]` |
| `d` | duração (`48:24`) | `so` | estúdio `[nome, link]` |
| | | `tv` | views no período (só no Trending) |

### Listas prontas (arquivos prontos do site) ✅
`/wp-content/uploads/pg-tema-sf/_sft_stars.json` (13.014 atrizes e atores, 434 KB)
`/wp-content/uploads/pg-tema-sf/_sft_category.json` (2.046 estúdios, 82 KB)
`/wp-content/uploads/pg-tema-sf/_sft_post_tag.json` (953 tags, 28 KB)

Formato: `{"v":"...","d":[["cory-chase","Cory Chase",575], ...]}`. São um pouco mais antigas que as páginas (faltam uns nomes novos), mas ótimas para a busca por nome parcial. Nos estúdios, o nome vem com espaços na frente quando está dentro de uma rede: tirar os espaços.

---

## 6. Card de vídeo nas páginas HTML ✅

```html
<div id="post-1823690" class="video-item post-1823690 ... category-mypervyfamily tag-milf tag-stepmom stars-cory-chase stars-ethan-seeks">
  <div class="qv_tooltip" title="... data-embed='<iframe src=&quot;https://pervl5.xtremestream.xyz/player/index.php?data=690bb330...&quot;>' ...">
    <div class="item-thumbnail">
      <a href="https://tube.perverzija.com/mypervyfamily-cory-chase-elf-on-a-milf/"><img src="...-520x293.jpg" title="..."></a>
      <span class="rating-bar bgcolor2 time_dur">28:41</span>
    </div>
  </div>
  <div class="item-head"><h2><a href="..." rel="1823690" title="...">MyPervyFamily – Cory Chase – Elf On A MILF</a></h2>
    <div class="item-info"> links dos estúdios · <span class="item-date">... · comentários </div>
  </div>
</div>
```

| Dado | Seletor |
|---|---|
| Card | `.video-listing-content .video-item` |
| ID | `id="post-{ID}"` |
| Título / link | `.item-head a[rel]` |
| Capa | `.item-thumbnail img` → `src` (já vem pronta, 520 px) |
| Duração | `.time_dur` |
| Estúdios, atrizes, tags | nas **classes** do card: `category-`, `stars-`, `tag-` |
| Prévia | `<script id="f-pv-data">` = `{"ID":"link da prévia"}` |
| Player | dentro do `title` de `.qv_tooltip` |

⚠️ **Página salva é diferente da página que a extensão recebe.** No arquivo salvo aparecem os cards `.wpfp-card`, mas eles são montados por script no navegador. No HTML que vem do servidor **não existe nenhum** `.wpfp-card` (conferi em 9 páginas). Use sempre `.video-item`.

### Paginação
`.wp-pagenavi .pages` → `Page 1 of 1,793` · próxima = `a.nextpostslink` · última = `a.last` (listas curtas não têm).

---

## 7. Página do vídeo ✅

O HTML tem 530 a 560 KB. Com as seções 3 e 9, a extensão quase nunca precisa dela só para tocar.

| Dado | Onde está |
|---|---|
| ID | `body` com classe `postid-244381` |
| Título | `h1.entry-title` |
| Player | `#player-embed iframe[src]` (às vezes começa com `//`: colocar `https:`) |
| Capa | `meta[property="og:image"]` |
| Data | `meta[property="article:published_time"]` |
| Resumo pronto | `meta[property="og:description"]` = `Estúdios \| Atrizes \| Tags` |
| Duração | bloco JSON-LD: `"duration":"PT48M24S"` (faltou nos dois vídeos com player de outro site) |
| Estúdios | `.f-info .f-tr-studio a` (a ordem varia: o link mais comprido é o estúdio, o mais curto é a rede) |
| Atrizes / Tags | `.f-info .f-tr-stars a` / `.f-info .f-tr-tags a` |
| Descrição | `.f-info .f-opis` |
| Views | `.toolbar-views-number` |
| Relacionados | `.xs-related-item` (18): `data-pid`, link, título em `.xs-related-title` |
| 12 relacionados, 12 da atriz e 12 do estúdio, completos | `<script id="f-traka-data">` em JSON (chaves `rel`, `star:{slug}`, `studio:{slug}`), mesmo formato da seção 5 |

Cuidado: nos `.xs-related-item` a **imagem traz o título do vídeo atual** (erro do site). Pegue o título de `.xs-related-title`.

---

## 8. Listas de estúdios, atrizes e tags ✅

| Página | O que tem | Seletor |
|---|---|---|
| `/tags/` | 955 tags com contagem | `#az-slider .letter-section li a` → `Adorable (2040)` |
| `/stars/` | 13.125 nomes com contagem (mulheres e homens juntos) | igual |
| `/studios/`, aba "A to Z" | 2.066 itens com contagem | igual |
| `/studios/`, aba "By network" | **149 redes** com seus estúdios (1.626) + 286 estúdios sem rede | botão `.pgm-k`, estúdios em `.pgm-p ul.pgm-l a`, contagem em `.pgm-n`, logo em `.pgm-logo img`; sem rede = `.pgm-ostali li a` |

Tudo vem numa página só, sem paginação.

**Página de uma atriz** traz também a ficha em `#pgp-profil`: medidas, altura, cabelo, nacionalidade, ano de início (`dl.pgp-attr dt/dd`), tags mais comuns (`.pgp-tag`), com quem mais gravou (`.pgp-kol`).
**Foto:** `/wp-content/uploads/pg-profil/{slug}-160.webp` ou `-320.webp`. Nem toda atriz tem.

**Maiores redes** (vídeos): `brazzers` (8.062) · `adulttime` (7.893) · `teamskeet` (7.783) · `bangbros` (4.176) · `nubiles` (4.066) · `realitykings` (3.943) · `vxn` (3.930) · `naughtyamerica` (3.723) · `mylf` (3.242) · `pornworld` (2.727) · `evilangel` (2.642) · `pornpros` (2.198) · `kbproductions` (2.094) · `fakehub` (1.779) · `milehighmedia` (1.613) · `private` (1.570) · `missax` (1.329) · `kink` (1.327) · `letsdoeit` (1.273) · `dogfart` (1.257) · `blowpass` (1.136) · `metartnetwork` (1.107) · `spizoo` (1.079) · `mofos` (1.070) · `newsensations` (1.016) · `fullpornnetwork` (1.006) · `cherrypimps` (993) · `bang` (948) · `julesjordan` (936) · `sexyhub` (911)

**Maiores tags** (vídeos): `blowjob` (76.943) · `brunette` (58.454) · `big-tits` (52.660) · `doggystyle` (51.050) · `cowgirl` (45.620) · `big-dick` (43.776) · `deep-throat` (42.121) · `blonde` (39.807) · `facial` (36.835) · `natural-tits` (36.340) · `tattoo` (34.527) · `cumshot` (34.011) · `pussy-licking` (33.265) · `missionary` (32.542) · `small-tits` (31.980) · `shaved` (29.994) · `reverse-cowgirl` (29.859) · `piercing` (27.710) · `big-ass` (25.070) · `tits` (23.888) · `anal` (23.739) · `fingering` (23.727) · `pov` (22.155) · `milf` (21.085) · `indoors` (20.556) · `handjob` (20.552) · `hardcore` (20.485) · `threesome` (19.754) · `family-taboo` (18.634) · `interracial` (18.136)

O slug quase sempre é o nome com hífens. Exceções entre as tags: `rough` (Rough Sex), `titty-fucking` (Titty Fuck), `double-anal-dap`, `double-vaginal-dpp`, `jerk-off-instruction`.

---

## 9. Player: dá para montar o endereço sem abrir a página do vídeo ✅

A prévia e o player ficam no **mesmo servidor** e usam o **mesmo código**:

```
prévia:  https://pervl5.xtremestream.xyz/player/video_preview/690bb330e5e7e3e07867fafc4d32ec82_preview.mp4
player:  https://pervl5.xtremestream.xyz/player/index.php?data=690bb330e5e7e3e07867fafc4d32ec82
```

Assim a extensão vai direto da lista para o player e **economiza mais de 500 KB por vídeo**.

### Testado com vídeo de verdade ✅

| Teste | Resultado |
|---|---|
| Endereço montado = endereço da página (8 páginas) | 512 de 512 |
| O player abre o vídeo **certo** (duração do player = duração no site) | 57 de 57, em 16 servidores |
| Tocar num player HLS comum, com a lista montada como a extensão monta | 5 de 5: criptografado em 480p, 1080p e 2160p; antigo em 720p e 1080p. O tempo andou e pular para o meio funcionou (o 2160p demorou um pouco para engrenar) |

Servidores vistos: `j2`, `perv`, `pervl1` a `pervl11`, `pervm1`, `moviekh`, `xporn`. O player **antigo** só apareceu no `pervl10` e em parte do `pervl11`. O exemplo de player antigo do seu guia (`8b519f19...`) já virou criptografado: o site está convertendo aos poucos.

### ❗ O mesmo código existe em servidores diferentes, com vídeos diferentes ✅
O código é só o número interno do vídeo **naquele servidor**. Exemplo: `690bb330...` tem 33 min no `pervl5` (o certo) e 28 min no `j2` (**outro vídeo**).
- **Nunca trocar o servidor** do endereço, nem como plano B quando um falha.
- Se for guardar algo pelo código, guarde **servidor + código** juntos.

### ❗ Vídeo fora do ar ✅
De uns 200 vídeos sorteados em todos os servidores, **2 estavam fora do ar** (os dois no `pervl2`). O site mostra "Video temporarily unavailable" e, por baixo, entrega um **aviso de 7 segundos no lugar do vídeo**. A extensão atual tocaria esse aviso como se fosse o vídeo.
- **Como detectar:** o HTML do player contém `temporarily unavailable`. Os players bons não têm esse texto (extrator 7 da seção 13, certo em 10 de 10).
- O certo é mostrar "Vídeo fora do ar no site".

### Vídeos sem prévia: outro player ✅
São poucos (9 de 423 na busca, 7 dos seus 561 favoritos). Abri os 16:

| Player | Quantos | Resultado |
|---|---|---|
| **PeePlayer** (`https://peeplayer.com/e/...`) | 9 | **os 9 tocam** |
| **MixDrop** (`//mixdrop.to/e/...`) | 7 | **os 7 foram apagados** ("We can't find the video"). Não tem conserto: mostrar "vídeo apagado na origem" |

**PeePlayer tem dois formatos de lista** no mesmo endereço (`/m/{número}/native.m3u8`):
1. **Simples** (5 dos 9): a lista já traz os pedaços do vídeo.
2. **Com áudio separado** (4 dos 9): traz uma linha `#EXT-X-MEDIA:TYPE=AUDIO,...,URI="..."` e outra lista só de vídeo (`native_video.m3u8`). O código atual da extensão foi escrito só para o formato 1: precisa tratar esse também, senão pode falhar ou ficar sem som.

O botão **Download** do site tem limite diário e checa bloqueador de anúncio. Não serve para a extensão.

---

## 10. Favoritos e histórico ✅

Ficam **só no navegador** (localStorage), não numa conta: no navegador do Claude a lista está vazia, e na sua página salva tem 561.

| Chave | O que guarda |
|---|---|
| `wpfp_favs` | lista de IDs, do mais antigo para o mais novo |
| `wpfp_added` | quando cada um foi adicionado |
| `wpfp_meta_cache` | título, capa, prévia, atrizes de cada um |
| `f_gledano` | vídeos já assistidos |

👉 **Dá para levar seus 561 favoritos para o app:** no Chrome onde eles estão, abra o site, aperte F12, aba Console, e digite `copy(localStorage.wpfp_favs)`. Isso copia os números. Com o `wpfp_meta` (seção 5) a extensão transforma esses números em cards completos.

---

## 11. Banco de dados: `db.perverzija.com` ✅

É outro site, com **API oficial, documentada e sem chave**: `https://api.perverzija.com/v1` (manual em `https://db.perverzija.com/api/`).

| Item | Valor |
|---|---|
| Limite | 120 pedidos por minuto por IP (cabeçalho `X-RateLimit-Remaining`) |
| Atualização | a cada 3 horas |
| Tamanho | 425.427 cenas, 54.820 atrizes e atores, 2.466 estúdios, 8.405 tags |
| Condição de uso | gratuita, com link visível para o site deles |

| Endereço | Para quê |
|---|---|
| `/scenes/{ID}` | ficha de um vídeo: **o ID é o mesmo do tube** ✅ |
| `/scenes?ids=1,2,3` | até 100 de uma vez. ID que não existe não volta ✅ |
| `/scenes?performer={slug}&tag={slug}&studio={slug}&q=texto` | busca. Também aceita `kind` (`scene`, `movie`, `vr`), `released_after`, `released_before`, `min_duration`, `max_duration`; `per_page` até 100 |
| `sort` | `-added` · `-release_date` · `-duration` · `relevance` (sem o `-` = ordem contrária) |
| `/performers/{slug}` | ficha da atriz: foto, nascimento, medidas, biografia |
| `/studios?network={slug}` · `/networks` · `/tags` | listas |

**Vantagens:** separa homem de mulher (`/performers?gender=female` = 13.966, `male` = 2.793 ✅), tem data de lançamento e tem limite próprio, bem mais folgado que o do tube.

**Problemas para a extensão:**
1. **Nem toda cena tem vídeo no tube.** Só dá para assistir quando `urls.watch` vem preenchido. Quantas tinham, das mais novas: PervMom 80 de 100, busca "stepmom" 51 de 100, Abella Danger 25 de 50.
2. **Não traz a prévia nem o player.** Precisa completar com o `wpfp_meta`.
3. `studio` aceita **um** só (com dois separados por vírgula, volta zero).
4. Não tem views nem curtidas.

👉 Serve para enriquecer (ficha da atriz, gênero, data), não para montar as listas.

---

## 12. Armadilhas ✅

1. **429 do Cloudflare.** No `/wp-json`, a fila de 1,2 s da extensão **não basta**: 5 de 8 pedidos bloqueados. Sem bloqueio, só com ~5,5 s entre eles. No `/pg-search.php`, 12 de 12 passaram com meio segundo de intervalo. Vale usar a busca em JSON para tudo que couber em 5 estúdios.
2. **A página "Just a moment..."** (verificação do Cloudflare) vem como HTML, com código 403 ou 429. Antes de ler o JSON, confira se a resposta não começa com `<`.
3. **`/?s=texto` não traz vídeo nenhum no HTML.** Na extensão atual, a reserva da busca ("se a API falhar, usa a página do site") lê essa página e **vai voltar vazia**. Trocar por `/pg-search.php`.
4. **Listas que nunca acabam:** o `/pg-search.php` repete a última página, o `pg_f_traka` trava no vídeo 2.000 e o início em HTML volta para a página 1 depois da 1.700. Sempre conferir se os IDs já apareceram.
5. **Só 5 valores por filtro**, sem aviso (seção 3).
6. **Anúncios** (`.cr-mix-nat`, `.f-ad-card`, `#cr-srch-top`) só aparecem na página montada pelo navegador. Não vêm no HTML do servidor nem no JSON.
7. **Capa pequena:** a busca só dá a capa original. Trocar o final por `-520x293.jpg` funcionou em 50 de 64, então não é confiável. Para capa leve certa, use o `ss` do `wpfp_meta`.
8. **Atores e atrizes vêm juntos** em `stars`. Para separar, use o `gender` do banco de dados.
9. **Nunca trocar nem fixar o servidor do player:** o mesmo código abre outro vídeo em outro servidor (seção 9).
10. **`sort` com texto não ordena** (seção 3).
11. **Vídeo fora do ar** toca um aviso de 7 segundos (seção 9).
12. O player **fecha a aba** quando é aberto sozinho no navegador. Para testar, use a página `/player/no_video.html` do mesmo servidor.

---

## 13. Extratores prontos

| Extrator | Testado em | Resultado |
|---|---|---|
| `parseBusca` | site ao vivo | 21 respostas da busca lidas; todo vídeo que tinha prévia virou endereço de player |
| `parseCards` | ao vivo e página salva | 13 listas ao vivo + a inicial salva: todos os cards com player |
| `parsePaginas` | ao vivo e página salva | total certo em todas as listas acima |
| `parseVideo` | ao vivo e página salva | 17 vídeos (XtremeStream, PeePlayer e MixDrop): título, player, capa, data, estúdio e atriz em todos |
| `parseListaAZ` | ao vivo e páginas salvas | 955 tags, 13.125 atrizes/atores, 2.066 estúdios |
| `parseRedes` | ao vivo e página salva | 149 redes, 1.626 estúdios, 286 sem rede |
| `tipoDoPlayer` | ao vivo | 10 de 10: 2 fora do ar, 5 `ftk`, 1 `antigo`, 2 códigos inventados |

Na página **salva** do vídeo, capa, data e duração vêm vazias, porque o arquivo não inclui o cabeçalho da página. No HTML do servidor vêm certas.

```js
// 1) Busca em JSON (/pg-search.php). Recebe o JSON já lido.
function parseBusca(j) {
  const O = 'https://tube.perverzija.com';
  return {
    pagina: j.page, paginas: j.total_pages, total: j.total_hits, cortadoEm1000: j.total_hits_capped,
    itens: (j.hits || []).map(h => ({
      id: h.id,
      url: new URL(h.url, O).href,
      titulo: h.title,
      capa: h.thumb,
      previa: h.preview_mp4 || null,
      player: playerDaPrevia(h.preview_mp4),
      segundos: h.duration_s || 0,
      estudio: h.studio_slug ? { slug: h.studio_slug, nome: h.studio_name } : null,
      atrizes: (h.stars_slug || []).map((s, i) => ({ slug: s, nome: (h.stars_name || [])[i] || s })),
      lancamento: h.release_date || null,
      publicado: h.publish_ts,
      views: h.views_total || 0,
      likes: h.likes || 0,
    })),
  };
}

// A prévia e o player usam o mesmo servidor e o mesmo código de 32 letras.
function playerDaPrevia(pv) {
  const m = (pv || '').match(/^https:\/\/([a-z0-9]+\.xtremestream\.xyz)\/player\/video_preview\/([0-9a-f]{32})_preview\.mp4/);
  return m ? `https://${m[1]}/player/index.php?data=${m[2]}` : null;
}

// 2) Cards das páginas HTML (início, estúdio, tag, atriz, featured, vr...)
function parseCards(doc) {
  let previas = {};
  try { previas = JSON.parse(doc.getElementById('f-pv-data').textContent); } catch (e) {}
  return [...doc.querySelectorAll('.video-listing-content .video-item')].map(c => {
    const id = Number((c.id || '').replace('post-', ''));
    const a = c.querySelector('.item-head a[rel]') || c.querySelector('.item-thumbnail a');
    const cls = p => [...c.classList].filter(x => x.startsWith(p)).map(x => x.slice(p.length));
    const dica = c.querySelector('.qv_tooltip')?.getAttribute('title') || '';
    return {
      id,
      url: a.getAttribute('href'),
      titulo: (a.getAttribute('title') || a.textContent).trim(),
      capa: c.querySelector('.item-thumbnail img')?.getAttribute('src') || null,
      duracao: c.querySelector('.time_dur')?.textContent.trim() || null,
      previa: previas[id] || null,
      player: (dica.match(/<iframe[^>]+src="([^"]+)"/) || [])[1] || playerDaPrevia(previas[id]),
      estudios: cls('category-'), atrizes: cls('stars-'), tags: cls('tag-'),
    };
  });
}

// 3) Paginação do HTML
function parsePaginas(doc) {
  const m = (doc.querySelector('.wp-pagenavi .pages')?.textContent || '').match(/Page ([\d,]+) of ([\d,]+)/);
  const n = s => Number(s.replace(/,/g, ''));
  return { atual: m ? n(m[1]) : 1, total: m ? n(m[2]) : 1, proxima: doc.querySelector('.wp-pagenavi a.nextpostslink')?.getAttribute('href') || null };
}

// 4) Página do vídeo
function parseVideo(doc) {
  const meta = p => doc.querySelector(`meta[property="${p}"]`)?.getAttribute('content') || null;
  const links = s => [...doc.querySelectorAll(s)].map(a => ({ nome: a.textContent.trim(), url: a.getAttribute('href') }));
  const quadro = doc.querySelector('#player-embed iframe[src]')?.getAttribute('src') || null;
  const iso = [...doc.querySelectorAll('script[type="application/ld+json"]')].map(s => s.textContent).join('')
    .match(/"duration"\s*:\s*"PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?"/);
  return {
    id: Number((doc.body.className.match(/postid-(\d+)/) || [])[1]),
    titulo: doc.querySelector('h1.entry-title')?.textContent.trim(),
    player: quadro && quadro.startsWith('//') ? 'https:' + quadro : quadro,
    capa: meta('og:image'),
    publicado: meta('article:published_time'),
    segundos: iso ? (+iso[1] || 0) * 3600 + (+iso[2] || 0) * 60 + (+iso[3] || 0) : 0,
    estudios: links('.f-info .f-tr-studio a'),
    atrizes: links('.f-info .f-tr-stars a'),
    tags: links('.f-info .f-tr-tags a'),
    descricao: doc.querySelector('.f-info .f-opis')?.textContent.trim() || '',
    relacionados: [...doc.querySelectorAll('.xs-related-item')].map(r => ({
      id: Number(r.getAttribute('data-pid')),
      url: r.querySelector('a[href]').getAttribute('href'),
      titulo: r.querySelector('.xs-related-title')?.textContent.trim(),
      capa: r.querySelector('img')?.getAttribute('src'),
    })),
  };
}

// 5) Listas A-Z: /tags/, /stars/ e a aba "A to Z" de /studios/
function parseListaAZ(doc) {
  return [...doc.querySelectorAll('#az-slider .letter-section li a')].map(a => {
    const m = a.textContent.trim().match(/^(.*?)\s*\((\d+)\)$/s) || [, a.textContent.trim(), '0'];
    return { nome: m[1], videos: Number(m[2]), slug: a.getAttribute('href').split('/').filter(Boolean).pop(), url: a.getAttribute('href') };
  });
}

// 6) /studios/: redes com os estúdios de cada uma, mais os estúdios sem rede
function parseRedes(doc) {
  const est = li => ({ nome: li.firstChild.textContent.trim(), videos: Number((li.querySelector('.pgm-n')?.textContent || '0').replace(/,/g, '')), url: li.getAttribute('href') });
  return {
    redes: [...doc.querySelectorAll('#pgm .pgm-k')].map(k => {
      const p = doc.getElementById(k.getAttribute('aria-controls'));
      return { nome: k.querySelector('.pgm-ime').textContent.trim(), logo: k.querySelector('.pgm-logo img')?.getAttribute('src') || null,
        url: p.querySelector('a.pgm-sve')?.getAttribute('href') || null, estudios: [...p.querySelectorAll('ul.pgm-l li > a')].map(est) };
    }),
    semRede: [...doc.querySelectorAll('#pgm .pgm-ostali li > a')].map(est),
  };
}

// 7) Página do player do XtremeStream (index.php?data=...). Recebe o HTML e diz o que fazer.
function tipoDoPlayer(html) {
  if (/temporarily unavailable/i.test(html)) return 'fora-do-ar';   // o site trocou o vídeo por um aviso de 7 s
  if (/XSFTK\.boot\(/.test(html)) return 'ftk';                      // criptografado (a maioria)
  if (/m3u8_loader_url\s*=/.test(html)) return 'antigo';
  return 'desconhecido';
}
```

---

## 14. O que estava pendente e o resultado

| Dúvida da versão 1 | Resultado |
|---|---|
| A busca nova funciona fora do navegador? | ✅ Sim, sem cookie e de outra rede |
| O player montado pela prévia toca? | ✅ Sim, e é o vídeo certo (57 de 57) |
| Vídeos do MixDrop abrem? | ❌ Não. Os 7 foram apagados na origem |
| Página 2 com `?orderby=`? | ❌ Bloqueada pelo Cloudflare. Usar o `sort` da busca |

**Só não dá para testar daqui:** o app Kototoro em si. A extensão instalada ainda não usa esses endereços novos, então isso só se testa com uma versão nova dela.
