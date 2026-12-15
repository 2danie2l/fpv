# FPV+

Only for users aged 18 or older.

CloudStream / Kototoro provider for freepornvideos.xxx.

## Instalação

Adicione este repositório no app:

`https://raw.githubusercontent.com/2danie2l/fpv/refs/heads/main/repo.json`

## Recursos

- Chips de filtro: tags populares (`Tag: ...`) e principais redes (`Studio: ...`)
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

- Página inicial: Novos, Mais vistos hoje / da semana, Mais curtidos do mês, Cenas longas (+45 min) e algumas categorias. Para mudar, edite a lista `mainPage` no começo do `AllPornStream.kt`.
- Títulos no formato `Site - Atrizes - Título`.
- Busca:
  - texto livre (se for o nome exato de uma atriz, estúdio ou categoria, abre os vídeos dela)
  - `atriz: cory chase`, `estudio: evil angel`, `tag: big tits`
  - ordem no fim: `#vistos`, `#curtidos`, `#novos`, `#longos` (ex.: `milf #longos`)
- Mais rápido: baixa a versão compacta das páginas (RSC do Next.js) e, no vídeo, só o começo da página. Os players são testados todos ao mesmo tempo.

## Atualizar as listas usadas na busca com filtros (tags, estúdios, atrizes)

Na raiz do repositório, com Python 3 instalado:

```
python tools/gerar_listas.py --atrizes 400 --estudios 300
```

Isso reescreve `Listas.kt`. Depois é só commit + push.
