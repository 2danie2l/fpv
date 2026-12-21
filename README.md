# FPV+

Only for users aged 18 or older.

CloudStream / Kototoro provider for freepornvideos.xxx.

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

## Mudar os estúdios (chips e página inicial)

A lista fica em `estudios.md`, na raiz do repositório: uma seção por grupo (`## Família`, `## Lésbico`, `## Outros bons`) e uma tabela com o slug de cada estúdio em cada site. Depois de editar, na raiz do repositório:

```
python tools/gerar_estudios.py
```

Isso reescreve os dois `Estudios.kt`. Depois é só subir a versão no `build.gradle.kts` de cada extensão, commit + push.

Por que só a seção Família carrega ao abrir: sem chip escolhido, o Kototoro pede todas as seções ao mesmo tempo. A extensão percebe isso e faz os chips responderem vazio nesse momento; quando você escolhe um chip, só aquele estúdio carrega.

## Atualizar as listas usadas na busca com filtros (tags, estúdios, atrizes)

Na raiz do repositório, com Python 3 instalado:

```
python tools/gerar_listas.py --atrizes 400 --estudios 300
```

Isso reescreve `Listas.kt`. Depois é só commit + push.
