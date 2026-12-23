#!/usr/bin/env python3
"""Lê estudios.md (raiz do repositório) e gera Estudios.kt nas três extensões.

Uso (na raiz do repositório):   python tools/gerar_estudios.py

estudios.md tem uma seção por grupo ("## Família (92)", "## Lésbico (11)", "## Outros bons (55)")
e uma tabela: | Estúdio | Slug freepornvideos | Slug allpornstream | Perverzija |
Cada célula de slug é "slug (vídeos)", vários separados por vírgula, "não achado" ou "slug (0, vazio)".
Na coluna Perverzija a célula é "slug#ID (vídeos)"; a extensão usa só o ID (número da categoria no site).
Estúdios "não achado" ou vazios num site ficam de fora da extensão daquele site.
"""
import re
import sys
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent
ENTRADA = RAIZ / "estudios.md"
SAIDAS = {
    1: (RAIZ / "FreePornVideos/src/main/kotlin/com/kerimmkirac/Estudios.kt", "com.kerimmkirac", "freepornvideos.xxx"),
    2: (RAIZ / "AllPornStream/src/main/kotlin/com/fpvplus/allpornstream/Estudios.kt", "com.fpvplus.allpornstream", "allpornstream.com"),
    3: (RAIZ / "PerverZijaPlus/src/main/kotlin/com/fpvplus/perverzijaplus/Estudios.kt", "com.fpvplus.perverzijaplus", "tube.perverzija.com"),
}
GRUPOS = {"família": "Família", "familia": "Família", "lésbico": "Lésbico", "lesbico": "Lésbico", "outros": "Outros"}
RX_SLUG = re.compile(r"([^\s,()]+)\s*\((\d+)\)")


def ler():
    grupo = None
    linhas = []
    for linha in ENTRADA.read_text(encoding="utf-8").splitlines():
        m = re.match(r"^##\s+(\S+)", linha)
        if m:
            grupo = GRUPOS.get(m.group(1).lower())
            continue
        if grupo is None or not linha.startswith("|"):
            continue
        cel = [c.strip() for c in linha.strip().strip("|").split("|")]
        if len(cel) < 3 or cel[0] in ("Estúdio", "") or set(cel[0]) <= set("-"):
            continue
        linhas.append((grupo, cel[0], cel[1:]))
    return linhas


def esc(s):
    return s.replace("\\", "\\\\").replace('"', '\\"').replace("$", "\\$")


def main():
    linhas = ler()
    if not linhas:
        sys.exit("Nenhum estúdio lido de estudios.md")
    for coluna, (arquivo, pacote, site) in SAIDAS.items():
        itens = []
        for grupo, nome, cels in linhas:
            if coluna - 1 >= len(cels):
                continue
            slugs = [(s, int(n)) for s, n in RX_SLUG.findall(cels[coluna - 1]) if int(n) > 0]
            if coluna == 3:   # perverzija: "slug#ID" -> ID
                slugs = [(s.split("#")[-1], n) for s, n in slugs if "#" in s and s.split("#")[-1].isdigit()]
            if not slugs:
                continue
            itens.append((grupo, nome, ",".join(s for s, _ in slugs), sum(n for _, n in slugs)))
        corpo = "\n".join(f'        "{esc(g)}|{esc(n)}|{esc(s)}|{v}",' for g, n, s, v in itens)
        arquivo.write_text(
            "// ARQUIVO GERADO por tools/gerar_estudios.py a partir de estudios.md - não edite na mão.\n"
            f"// Estúdios de {site}. Cada linha: \"Grupo|Nome|{'id1,id2' if coluna == 3 else 'slug1,slug2'}|vídeos\".\n"
            "// Viram os chips do Kototoro (\"Grupo · Nome\"); os do grupo Família também formam a página inicial.\n\n"
            f"package {pacote}\n\n"
            "object Estudios {\n"
            "    val lista = listOf(\n"
            f"{corpo}\n"
            "    )\n"
            "}\n",
            encoding="utf-8",
        )
        por_grupo = {}
        for g, *_ in itens:
            por_grupo[g] = por_grupo.get(g, 0) + 1
        print(f"{arquivo.relative_to(RAIZ)}: {len(itens)} estúdios {por_grupo}")


if __name__ == "__main__":
    main()
