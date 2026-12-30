"""Gera um M3U8 próprio de filmes e séries a partir do nosso catálogo (docs/fontes.json).

Usa as mesmas bases e a mesma leitura de arquivos de gerar_filmes.py:
- filmes-{letra}.txt: versões dubladas e legendadas (1 link por versão);
- series-{letra}-{parte}.txt: um link por episódio (temporada e episódio no título).

Saída: saida/nosso-filmes-series.m3u8 e saida/filmes-series.m3u8 (endereço antigo),
com a API do Saimo novo como primeira fonte de cada filme/episódio. Se o arquivo passar
do limite do GitHub (100 MB), ele é dividido em partes filmes-series-parte-N.m3u8.
"""

from __future__ import annotations

import concurrent.futures
import os
import sys

import gerar_filmes as g
import corrige_titulos as corrige

LIMITE_GITHUB = 90 * 1024 * 1024      # margem de segurança sob o limite de 100 MB do GitHub
TAMANHO_PARTE = 45 * 1024 * 1024


def _baixar_muitos(nomes: list[str]) -> dict[str, str]:
    if not nomes:
        return {}
    with concurrent.futures.ThreadPoolExecutor(16) as pool:
        return dict(zip(nomes, pool.map(g.baixar, nomes)))


def _gravar_espelho(saida: str, nome: str, texto: str) -> None:
    """Guarda no ramo "filmes" o próprio arquivo bruto do site, para os apps funcionarem sem ele.

    Os apps pedem indice.txt, filmes-LETRA.txt, fichas.txt e series-LETRA-PARTE.txt direto no
    espelho do GitHub. Quando o arquivo tem %23 no nome (letra #), grava também com # porque o
    raw.githubusercontent.com decodifica %23 no caminho.
    """
    if not texto or len(texto.strip()) < 20:
        return
    nomes = [nome]
    if "%23" in nome:
        nomes.append(nome.replace("%23", "#"))
    for n in nomes:
        with open(os.path.join(saida, n), "w", encoding="utf-8", newline="\n") as f:
            f.write(texto)


def _ler_local(saida: str, nome: str) -> str:
    """Usa o arquivo já baixado pelo gerar_filmes.py (evita baixar tudo de novo) ou busca no site."""
    caminho = os.path.join(saida, nome)
    if os.path.exists(caminho):
        with open(caminho, encoding="utf-8", errors="replace") as f:
            texto = f.read()
        if len(texto.strip()) >= 20:
            return texto
    return g.baixar(nome)


def _ler_varios(saida: str, nomes: list[str]) -> dict[str, str]:
    textos: dict[str, str] = {}
    faltam: list[str] = []
    for nome in nomes:
        caminho = os.path.join(saida, nome)
        if os.path.exists(caminho):
            with open(caminho, encoding="utf-8", errors="replace") as f:
                texto = f.read()
            if len(texto.strip()) >= 20:
                textos[nome] = texto
                continue
        faltam.append(nome)
    textos.update(_baixar_muitos(faltam))
    return textos


def _partes_m3u(entradas: list[str]) -> list[str]:
    """Divide as entradas (pares #EXTINF/url) em playlists M3U válidas de até TAMANHO_PARTE."""
    partes: list[list[str]] = [["#EXTM3U"]]
    tamanhos = [8]
    i = 1
    while i < len(entradas):
        cabecalho = entradas[i]
        url = entradas[i + 1] if i + 1 < len(entradas) else ""
        bloco = cabecalho + "\n" + url + "\n"
        custo = len(bloco.encode("utf-8"))
        if tamanhos[-1] + custo > TAMANHO_PARTE and len(partes[-1]) > 1:
            partes.append(["#EXTM3U"])
            tamanhos.append(8)
        partes[-1].append(cabecalho)
        if url:
            partes[-1].append(url)
        tamanhos[-1] += custo
        i += 2
    return ["\n".join(p) + "\n" for p in partes]


def main() -> int:
    saida = sys.argv[1] if len(sys.argv) > 1 else "saida"
    os.makedirs(saida, exist_ok=True)
    indice_txt = _ler_local(saida, "indice.txt")
    bases = g.ler_bases(indice_txt)
    if not bases:
        print("indice.txt sem bases: nada gerado", file=sys.stderr)
        return 1

    # Espelho bruto: é o que os apps leem no ramo "filmes" (ver docs/fontes.json).
    _gravar_espelho(saida, "indice.txt", indice_txt)
    fichas_txt = _ler_local(saida, "fichas.txt")
    _gravar_espelho(saida, "fichas.txt", fichas_txt)
    for nome_meta in ("detalhes.txt", "destaques.txt"):
        _gravar_espelho(saida, nome_meta, _ler_local(saida, nome_meta))

    capas: dict[str, str] = {}
    ids_tmdb: dict[str, str] = {}
    for linha in fichas_txt.splitlines():
        c = linha.split("\t")
        if len(c) >= 4 and c[0] in ("f", "s"):
            if c[3].startswith("/"):
                capas[c[0] + "|" + c[1]] = c[3].strip()
            ident = c[2].strip() if len(c) >= 3 else ""
            if ident.isdigit() and int(ident) > 0:
                ids_tmdb.setdefault(c[0] + "|" + c[1], ident)

    nomes = ["filmes-" + l + ".txt" for l in g.LETRAS] + ["series-" + l + ".txt" for l in g.LETRAS]
    arquivos = _ler_varios(saida, nomes)
    for nome, texto in arquivos.items():
        _gravar_espelho(saida, nome, texto)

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

    # Mesmo estado do gerar_filmes.py nesta execução: links ocultos ficam de fora.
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
            sem_ano = g.sem_ano(titulo)
            capa = capas.get("f|" + titulo) or capas.get("f|" + sem_ano) or ""
            ident = ids_tmdb.get("f|" + titulo) or ids_tmdb.get("f|" + sem_ano)
            for chave, rotulo in (("dub", "Dublado"), ("leg", "Legendado")):
                if not v[chave]:
                    continue
                vis = [u for u in v[chave] if not g.ocultos.oculto(estado, u)]
                urls: list[str] = []
                if ident:
                    api = f"{g.API_SAIMO}?tipo=movie&id={ident}&versao={chave}"
                    if not g.ocultos.oculto(estado, api):
                        urls.append(api)
                urls.extend(u for u in vis if u not in urls)
                if urls:
                    emitir(f"{titulo} ({rotulo})", "Filmes | " + rotulo, capa, urls)
                    filmes += 1

    # Descobre quais arquivos de episódios existem (letra + parte).
    partes: dict[str, set[str]] = {}
    for letra in g.LETRAS:
        for linha in arquivos.get("series-" + letra + ".txt", "").splitlines():
            c = linha.split("\t")
            if len(c) >= 3 and c[0].strip():
                partes.setdefault("series-" + letra + "-" + c[2].strip() + ".txt", set()).add(c[0].strip())
    episodios = _ler_varios(saida, sorted(partes))
    for nome, texto in episodios.items():
        texto = corrige.corrigir_episodios_texto(texto)
        episodios[nome] = texto
        _gravar_espelho(saida, nome, texto)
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
            t, e, ver = c[0].strip(), c[1].strip(), c[2].strip().lower()
            base_serie = g.sem_ano(titulo_atual)
            ident_s = ids_tmdb.get("s|" + titulo_atual) or ids_tmdb.get("s|" + base_serie)
            urls = [u for u in g.links(c[3], bases) if not g.ocultos.oculto(estado, u)]
            if ident_s and t.isdigit() and e.isdigit() and ver in ("dub", "leg"):
                api = (f"{g.API_SAIMO}?tipo=series&id={ident_s}&temporada={int(t)}"
                       f"&episodio={int(e)}&versao={ver}")
                if not g.ocultos.oculto(estado, api):
                    urls = [api] + [u for u in urls if u != api]
            if urls:
                rotulo = "Dublado" if ver == "dub" else "Legendado"
                # Sem logo repetido em cada episódio: o mesmo pôster da série repetido centenas
                # de vezes deixava o M3U8 com mais de 100 MB (limite de arquivo do GitHub).
                emitir(f"{titulo_atual} T{t}E{e} ({rotulo})", "Séries | " + rotulo, "", urls)
                eps += 1

    conteudo = "\n".join(entradas) + "\n"
    tamanho = len(conteudo.encode("utf-8"))
    for antigo in ("nosso-filmes-series.m3u8", "filmes-series.m3u8"):
        caminho_antigo = os.path.join(saida, antigo)
        if os.path.exists(caminho_antigo):
            os.remove(caminho_antigo)
    if tamanho <= LIMITE_GITHUB:
        for nome in ("nosso-filmes-series.m3u8", "filmes-series.m3u8"):
            with open(os.path.join(saida, nome), "w", encoding="utf-8", newline="\n") as f:
                f.write(conteudo)
        partes_gravadas = 1
    else:
        blocos = _partes_m3u(entradas)
        for n, bloco in enumerate(blocos, 1):
            with open(os.path.join(saida, f"filmes-series-parte-{n}.m3u8"), "w",
                      encoding="utf-8", newline="\n") as f:
                f.write(bloco)
        partes_gravadas = len(blocos)
    print(f"filmes: {filmes} versões, episódios: {eps}, links: {len(vistos)}, "
          f"bytes: {tamanho}, partes: {partes_gravadas}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
