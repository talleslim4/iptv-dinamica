"""Catálogo de filmes e séries pronto para o Roku (e o app Android), gerado no GitHub.

Lê o catálogo público de filmes-saimo.pages.dev e grava em ``saida/``:

* ``linhas.txt``: 1ª linha = horário (epoch); depois as fileiras da tela de Filmes,
  ``fileira<TAB>tipo<TAB>título<TAB>capa<TAB>a<TAB>b<TAB>c``
  (filme: a = links dublados, b = legendados, separados por espaço;
  série: a = letra do arquivo de episódios, b = parte, c = ano).
* ``busca.txt``: o catálogo inteiro, ``tipo<TAB>título<TAB>capa<TAB>a<TAB>b<TAB>c``.
* ``series.txt``: todas as séries (título, capa, letra, parte, ano), populares primeiro
* ``cat-f-A.txt``, ``cat-s-0.txt``...: o catálogo por letra, em ordem alfabética
  ("0" = títulos que começam com número ou símbolo).

Antes era a própria TV que montava isso: uns 3 minutos com a TV Roku quase parada.
Mesma lógica de ``roku/components/CarregaFilmes.brs``.
"""

from __future__ import annotations

import os
import re
import sys
import time
import urllib.request

import json as _json


def _site_filmes() -> str:
    """Primeiro endereço de filmes em docs/fontes.json (mantido pelo descobrir_fontes.py)."""
    try:
        caminho = os.path.join(os.path.dirname(os.path.abspath(__file__)), "docs", "fontes.json")
        with open(caminho, encoding="utf-8") as f:
            return _json.load(f)["filmes"][0].rstrip("/") + "/"
    except (OSError, ValueError, KeyError, IndexError):
        return "https://filmes-saimo.pages.dev/"


BASE = _site_filmes()
CAPA = "https://image.tmdb.org/t/p/w185"
LIMITE = 300
LETRAS = ["%23"] + [chr(c) for c in range(ord("A"), ord("Z") + 1)]
FILEIRAS = ["Em alta", "Filmes populares", "Séries populares"]
ANO = re.compile(r"\s*\((\d{4})\)\s*$")


def baixar(nome: str) -> str:
    pedido = urllib.request.Request(BASE + nome, headers={"User-Agent": "iptv-dinamica/1.0"})
    for tentativa in range(3):
        try:
            with urllib.request.urlopen(pedido, timeout=60) as resposta:
                return resposta.read().decode("utf-8", "replace")
        except Exception as erro:  # noqa: BLE001 - rede instável: tenta de novo
            print(f"  {nome}: {erro} (tentativa {tentativa + 1})", file=sys.stderr)
            time.sleep(3)
    return ""


def nome_letra(letra: str) -> str:
    return "0" if letra == "%23" else letra


def ler_bases(indice: str) -> dict[str, str]:
    bases = {}
    for linha in indice.splitlines():
        if linha.startswith("base:"):
            partes = linha[5:].split()
            if len(partes) >= 2 and "desativado.invalid" not in partes[1]:
                bases[partes[0]] = partes[1]
    return bases


def links(valor: str, bases: dict[str, str]) -> list[str]:
    """Códigos ``N:id`` primeiro (servidores sem limite), links diretos de reserva:
    os diretos caem numa conta de teste com velocidade limitada."""
    por_codigo: list[str] = []
    diretos: list[str] = []
    for parte in valor.split(","):
        p = parte.strip()
        if not p:
            continue
        if p.startswith("http"):
            if p not in diretos:
                diretos.append(p)
            continue
        base, _, ident = p.partition(":")
        if not ident or base not in bases:
            continue
        if "." not in ident.rsplit("/", 1)[-1]:
            ident += ".mp4"
        url = bases[base] + ident
        if url not in por_codigo:
            por_codigo.append(url)
    return por_codigo + diretos


def versoes(resto: str, bases: dict[str, str]) -> dict[str, list[str]]:
    v = {"dub": [], "leg": []}
    for campo in resto.split("\t"):
        chave, igual, valor = campo.partition("=")
        chave = chave.strip().lower()
        if igual and chave in v:
            v[chave] = links(valor, bases)
    return v


def main() -> int:
    saida = sys.argv[1] if len(sys.argv) > 1 else "saida"
    os.makedirs(saida, exist_ok=True)
    bases = ler_bases(baixar("indice.txt"))
    if not bases:
        print("indice.txt sem bases: nada gerado", file=sys.stderr)
        return 1

    capas: dict[str, str] = {}
    for linha in baixar("fichas.txt").splitlines():
        c = linha.split("\t")
        if len(c) >= 4 and c[0] in ("f", "s") and c[3].startswith("/"):
            capas[c[0] + "|" + c[1]] = c[3].strip()
    pop: dict[str, int] = {}
    for linha in baixar("detalhes.txt").splitlines():
        c = linha.split("\t")
        if len(c) >= 6 and c[0] in ("f", "s") and c[5].strip().lstrip("-").isdigit():
            pop[c[0] + "|" + c[1]] = int(c[5])
    alta = []
    for linha in baixar("destaques.txt").splitlines():
        c = linha.split("\t")
        if len(c) >= 2 and c[0] in ("f", "s"):
            alta.append((c[0], c[1]))

    filmes: dict[str, list[str]] = {}
    series: dict[str, list[str]] = {}
    por_letra: dict[str, list[str]] = {}
    todos: list[str] = []

    def guardar(tipo: str, letra: str, linha: list[str]) -> None:
        texto = "\t".join(linha)
        todos.append(texto)
        por_letra.setdefault(f"{tipo}-{nome_letra(letra)}", []).append(texto)

    for letra in LETRAS:
        for bruta in baixar(f"filmes-{letra}.txt").splitlines():
            titulo, tab, resto = bruta.partition("\t")
            titulo = titulo.strip()
            if not tab or not titulo:
                continue
            sem_ano = completo = titulo
            ano = ANO.search(titulo)
            if ano:
                # "A 200 Metros (2020) (2020)": o ano às vezes vem repetido.
                sem_ano = ANO.sub("", titulo).strip()
                while ANO.search(sem_ano):
                    sem_ano = ANO.sub("", sem_ano).strip()
                completo = f"{sem_ano} ({ano.group(1)})"
            v = versoes(resto, bases)
            if not v["dub"] and not v["leg"] or completo in filmes:
                continue
            caminho = capas.get("f|" + completo) or capas.get("f|" + sem_ano)
            capa = CAPA + caminho if caminho else ""
            linha = ["f", completo, capa, " ".join(v["dub"]), " ".join(v["leg"]), ""]
            filmes[completo] = linha
            guardar("f", letra, linha)

    for letra in LETRAS:
        for bruta in baixar(f"series-{letra}.txt").splitlines():
            c = bruta.split("\t")
            if len(c) < 3 or not c[0].strip():
                continue
            titulo = c[0].strip()
            caminho = capas.get("s|" + titulo)
            if not caminho and c[1].strip():
                caminho = capas.get(f"s|{titulo} ({c[1].strip()})")
            capa = CAPA + caminho if caminho else ""
            linha = ["s", titulo, capa, letra, c[2].strip(), c[1].strip()]
            series[titulo] = linha
            guardar("s", letra, linha)

    if len(filmes) < 1000:
        print(f"só {len(filmes)} filmes: o site deve estar fora; nada gravado", file=sys.stderr)
        return 1

    fileiras: list[str] = []
    usadas: set[str] = set()

    def por(fileira: str, linha: list[str], marca: str) -> bool:
        if not linha[2] or marca + linha[2] in usadas:
            return False
        usadas.add(marca + linha[2])
        fileiras.append(fileira + "\t" + "\t".join(linha))
        return True

    n = 0
    for tipo, titulo in alta:
        linha = (filmes if tipo == "f" else series).get(titulo)
        if linha and n < LIMITE and por("Em alta", linha, "a"):
            n += 1
    for nome_fileira, catalogo, tipo in (("Filmes populares", filmes, "f"), ("Séries populares", series, "s")):
        n = 0
        ordem = sorted(catalogo.values(), key=lambda l: pop.get(tipo + "|" + l[1], 0), reverse=True)
        for linha in ordem:
            if n >= LIMITE:
                break
            if por(nome_fileira, linha, tipo):
                n += 1

    def gravar(nome: str, linhas: list[str]) -> None:
        with open(os.path.join(saida, nome), "w", encoding="utf-8", newline="\n") as arquivo:
            arquivo.write("\n".join(linhas))

    gravar("linhas.txt", [str(int(time.time()))] + fileiras)
    gravar("busca.txt", todos)
    for chave, linhas in por_letra.items():
        gravar(f"cat-{chave}.txt", sorted(linhas, key=lambda l: l.split("\t")[1].casefold()))
    # series.txt: todas as séries numa lista só (app Android), as mais populares
    # primeiro e as sem capa no fim. Colunas: título, capa, letra, parte, ano.
    lista_series = sorted(series.values(),
                          key=lambda l: (bool(l[2]), pop.get("s|" + l[1], 0)), reverse=True)
    gravar("series.txt", ["\t".join([l[1], l[2], l[3], l[4], l[5]]) for l in lista_series])
    print(f"filmes: {len(filmes)}, séries: {len(series)}, fileiras: {len(fileiras)} itens")
    return 0


if __name__ == "__main__":
    sys.exit(main())
