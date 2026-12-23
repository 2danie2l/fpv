# FPV+

Only for users aged 18 or older.

Extensões CloudStream para o app Kototoro:

| Extensão | Site | Pasta |
|---|---|---|
| FPV+ | freepornvideos.xxx | `FreePornVideos/` |
| All Porn Stream+ | allpornstream.com | `AllPornStream/` |
| PerverZija+ | tube.perverzija.com | `PerverZijaPlus/` |

## Instalação

Adicione este repositório no app:

`https://raw.githubusercontent.com/2danie2l/fpv/refs/heads/main/repo.json`

## Recursos

- Página inicial só com estúdios de família: a cada página que você rola ela mostra os vídeos mais novos de um grupo de estúdios de família, até passar por todos (os maiores primeiro)
- Chips de filtro: todos os estúdios da lista `estudios.md`, organizados por grupo (`Família · ...`, `Lésbico · ...`, `Outros · ...`), mais alguns do site todo (`Site · ...`)
- Busca com filtros (digite na busca):
  - `tag: milf`
  - `studio: brazzers`
  - `atriz: abella danger`
  - Aceita nome parcial (procura nas listas do `Listas.kt`)
- Busca normal por título, atriz, categoria, canal ou rede
- Abrir atriz/site/rede lista os vídeos (primeiras 5 páginas)
- Todas as qualidades disponíveis (2160p/720p/480p...)

Baseado na extensão FreePornVideos de @kerimmkirac.

## All Porn Stream+ (allpornstream.com)

- Página inicial só com estúdios de família (igual ao FPV+), e os mesmos chips por grupo (`Família · ...`, `Lésbico · ...`, `Outros · ...`, `Site · ...`).
- Títulos no formato `Site - Atrizes - Título`.
- Busca:
  - texto livre (se for o nome exato de uma atriz, estúdio ou categoria, abre os vídeos dela)
  - `atriz: cory chase`, `estudio: evil angel`, `tag: big tits`
  - ordem no fim: `#vistos`, `#curtidos`, `#novos`, `#longos` (ex.: `milf #longos`)
- Mais rápido: baixa a versão compacta das páginas (RSC do Next.js) e, no vídeo, só o começo da página. Os players são testados todos ao mesmo tempo.

## PerverZija+ (tube.perverzija.com)

Baseada na extensão PerverZija de @Kraptor123 (repo Kraptor123/Cs-GizliKeyif): seções do site, busca por texto, tela do vídeo e o player (vídeos criptografados montados por um servidor local no próprio app) vêm dela.

Acrescentado:
- Página inicial com os vídeos mais novos de **todos** os estúdios de família juntos (um pedido só por página, pela API do site).
- Chips: `Família · (todos)`, `Site · Todos os vídeos`, `Lésbico · (todos)`, `Outros · (todos)`, `Lésbico + Outros`, `Site · Featured`, `Site · 4K`, `Site · Full Movie` e um chip para cada estúdio seu. Todas as listas vêm da API do site (respostas pequenas, com miniatura).
- Busca: texto livre; `estudio: perv mom, dad crush` (vários juntos); `atriz: penny barber`; `tag: stepmom`; `familia`, `lesbico`, `outros`.
- Tela do vídeo: atrizes, estúdio, tags, data, duração e vídeos relacionados. A página do vídeo é baixada uma vez só (o endereço do player fica guardado para o play).
- Vídeos: o site usa dois players do xtremestream, e os dois tocam:
  - **criptografado (FTK)**, a maioria: a extensão pega a chave e monta o vídeo;
  - **antigo** (`m3u8_loader_url`): a extensão baixa as listas do vídeo.
  - Nos dois casos as listas são entregues ao player por um servidor local no próprio celular (`127.0.0.1`), e a maior qualidade vem primeiro.
- Se um vídeo não abrir, aparece "PerverZija+ não conseguiu o vídeo: ..." com o passo em que parou.
- O site bloqueia quem faz muitos pedidos seguidos: a extensão faz um pedido de cada vez e, se for bloqueada, espera 15 s e tenta de novo.

## Mudar os estúdios (chips e página inicial)

A lista fica em `estudios.md`, na raiz do repositório: uma seção por grupo (`## Família`, `## Lésbico`, `## Outros bons`) e uma tabela com o slug de cada estúdio em cada site (no Perverzija, `slug#ID`). Depois de editar, na raiz do repositório:

```
python tools/gerar_estudios.py
```

Isso reescreve os três `Estudios.kt`. Depois é só subir a versão no `build.gradle.kts` de cada extensão, commit + push.

Por que só a seção Família carrega ao abrir: sem chip escolhido, o Kototoro pede todas as seções ao mesmo tempo. A extensão percebe isso e faz os chips responderem vazio nesse momento; quando você escolhe um chip, só aquele estúdio carrega.

## Atualizar as listas usadas na busca com filtros (tags, estúdios, atrizes)

Na raiz do repositório, com Python 3 instalado:

```
python tools/gerar_listas.py --atrizes 400 --estudios 300
```

Isso reescreve `Listas.kt`. Depois é só commit + push.
