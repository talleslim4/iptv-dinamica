"""Gera um M3U8 próprio de filmes e séries a partir do nosso catálogo (docs/fontes.json).

Usa as mesmas bases e a mesma leitura de arquivos de gerar_filmes.py:
- filmes-{letra}.txt: versões dubladas e legendadas (1 link por versão);
- series-{letra}-{parte}.txt: um link por episódio (temporada e episódio no título).

Saída: saida/nosso-filmes-series.m3u8. Nada é apagado; o M3U baixado do
repo original continua sendo publicado à parte como filmes-series.m3u8.
"""

from __future__ import annotations

import concurrent.futures
import os
import sys

import gerar_filmes as g


def _baixar_muitos(nomes: list[str]) -> dict[str, str]:
    with concurrent.futures.ThreadPoolExecutor(12) as pool:
        return dict(zip(nomes, pool.map(g.baixar, nomes)))


def main() -> int:
    saida = sys.argv[1] if len(sys.argv) > 1 else "saida"
    os.makedirs(saida, exist_ok=True)
    bases = g.ler_bases(g.baixar("indice.txt"))
    if not bases:
        print("indice.txt sem bases: nada gerado", file=sys.stderr)
        return 1

    capas: dict[str, str] = {}
    for linha in g.baixar("fichas.txt").splitlines():
        c = linha.split("\t")
        if len(c) >= 4 and c[0] in ("f", "s") and c[3].startswith("/"):
            capas[c[0] + "|" + c[1]] = c[3].strip()

    nomes = ["filmes-" + l + ".txt" for l in g.LETRAS] + ["series-" + l + ".txt" for l in g.LETRAS]
    arquivos = _baixar_muitos(nomes)

    entradas: list[str] = ["#EXTM3U"]
    vistos: set[str] = set()

    def emitir(titulo: str, grupo: str, capa: str, urls: list[str]) -> None:
        if not urls:
            return
        url = urls[0]
        if url in vistos:
            return
        vistos.add(url)
        logo = f' tvg-logo="{g.CAPA + capa}"' if capa else ""
        nome = titulo.replace('"', "'").replace("\n", " ").strip()
        entradas.append(f'#EXTINF:-1{logo} group-title="{grupo}",{nome}')
        entradas.append(url)

    # Mesmo estado do gerar_filmes.py nesta execução: versões com link oculto ficam de fora.
    caminho_estado = os.path.join(saida, "estado-links.txt")
    estado = {}
    if os.path.exists(caminho_estado):
        with open(caminho_estado, encoding="utf-8") as f:
            estado = g.ocultos.ler_estado(f.read())

    filmes = 0
    for letra in g.LETRAS:
        for bruta in arquivos.get("filmes-" + letra + ".txt", "").splitlines():
            titulo, tab, resto = bruta.partition("\t")
            titulo = titulo.strip()
            if not tab or not titulo:
                continue
            v = g.versoes(resto, bases)
            sem_ano = g.ANO.sub("", titulo).strip()
            capa = capas.get("f|" + titulo) or capas.get("f|" + sem_ano) or ""
            for chave, rotulo in (("dub", "Dublado"), ("leg", "Legendado")):
                if v[chave] and not g.ocultos.oculto(estado, v[chave][0]):
                    emitir(f"{titulo} ({rotulo})", "Filmes | " + rotulo, capa, v[chave])
                    filmes += 1

    # Descobre quais arquivos de episódios existem (letra + parte).
    partes: dict[str, set[str]] = {}
    for letra in g.LETRAS:
        for linha in arquivos.get("series-" + letra + ".txt", "").splitlines():
            c = linha.split("\t")
            if len(c) >= 3 and c[0].strip():
                partes.setdefault("series-" + letra + "-" + c[2].strip() + ".txt", set()).add(c[0].strip())
    episodios = _baixar_muitos(sorted(partes))
    eps = 0
    for nome, titulos in partes.items():
        titulo_atual = None
        for linha in episodios.get(nome, "").splitlines():
            if linha.startswith("@"):
                titulo_atual = linha[1:].split("\t")[0].strip()
                continue
            if titulo_atual not in titulos:
                continue
            c = linha.split("\t")
            if len(c) < 4:
                continue
            urls = g.links(c[3], bases)
            if urls:
                rotulo = "Dublado" if c[2].strip().lower() == "dub" else "Legendado"
                capa = capas.get("s|" + titulo_atual) or ""
                emitir(f"{titulo_atual} T{c[0].strip()}E{c[1].strip()} ({rotulo})",
                       "Séries | " + rotulo, capa, urls)
                eps += 1

    destino = os.path.join(saida, "nosso-filmes-series.m3u8")
    with open(destino, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(entradas) + "\n")
    print(f"filmes: {filmes} versões, episódios: {eps}, links: {len(vistos)}, "
          f"bytes: {os.path.getsize(destino)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
