"""Sinopses em português (pt-BR) de filmes e séries, para a página do título no app.

Lê a ``fichas.txt`` do site a montante (que já traz o id do TMDB por título) e,
para cada id, busca a sinopse em pt-BR no TMDB. Grava ``docs/sinopses/00.txt``
a ``ff.txt`` (256 pedaços pequenos; a TV só baixa o do título aberto):

    tipo<TAB>título<TAB>sinopse        (tipo = f/s; sinopse em uma linha)

O app baixa do GitHub Pages e mostra a sinopse no banner e em Filme/Série.

Precisa da chave do TMDB em ``TMDB_API_KEY`` (gratuita: themoviedb.org → conta →
Configurações → API). Mantém um cache local (``sinopses_cache.json``) para só
buscar títulos novos nas próximas execuções.

    python gerar_sinopses.py [saida]

Sem a variável, o script pede a chave na hora (não aparece na tela nem é salva).
Serve a "Chave da API" ou o "Token de leitura".

``saida`` é a pasta que recebe ``sinopses/`` (padrão ``docs``).
"""

from __future__ import annotations

import getpass
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor

API = "https://api.themoviedb.org/3"
IDIOMA = "pt-BR"
PARALELOS = 8  # buscas ao mesmo tempo; o TMDB aceita ~40 req/s
LOTE = 200


class ChaveRecusada(Exception):
    pass


def _site_filmes() -> str:
    """Primeiro endereço EXTERNO de filmes em docs/fontes.json (igual ao gerar_filmes.py)."""
    try:
        caminho = os.path.join(os.path.dirname(os.path.abspath(__file__)), "docs", "fontes.json")
        with open(caminho, encoding="utf-8") as f:
            lista = json.load(f)["filmes"]
        externos = [u for u in lista
                    if "raw.githubusercontent.com/talleslim4/iptv-dinamica/" not in u
                    and "talleslim4.github.io/iptv-dinamica" not in u]
        candidatos = externos or lista
        for base in candidatos:
            url = base.rstrip("/") + "/indice.txt"
            try:
                pedido = urllib.request.Request(url, headers={"User-Agent": "iptv-dinamica/1.0"})
                with urllib.request.urlopen(pedido, timeout=15) as resposta:
                    if "base:" in resposta.read(200_000).decode("utf-8", "replace"):
                        return base.rstrip("/") + "/"
            except Exception:
                continue
        return candidatos[0].rstrip("/") + "/"
    except (OSError, ValueError, KeyError, IndexError):
        return "https://filmes-saimo.pages.dev/"


BASE = _site_filmes()


def baixar(url: str) -> str:
    pedido = urllib.request.Request(url, headers={"User-Agent": "iptv-dinamica/1.0"})
    for tentativa in range(3):
        try:
            with urllib.request.urlopen(pedido, timeout=30) as resposta:
                return resposta.read().decode("utf-8", "replace")
        except Exception as erro:  # noqa: BLE001 - rede instável: tenta de novo
            print(f"  {url}: {erro} (tentativa {tentativa + 1})", file=sys.stderr)
            time.sleep(2)
    return ""


def ler_fichas() -> list[tuple[str, str, str, str]]:
    """(tipo, título, id do TMDB ou "", pôster) de cada título da fichas.txt a montante."""
    saida = []
    for linha in baixar(BASE + "fichas.txt").splitlines():
        c = linha.split("\t")
        if len(c) >= 4 and c[0] in ("f", "s") and c[1].strip():
            tmdb_id = c[2].strip()
            saida.append((c[0], c[1].strip(), tmdb_id if tmdb_id.isdigit() else "", c[3].strip()))
    return saida


def chave_cache(tipo: str, titulo: str, tmdb_id: str) -> str:
    return f"{tipo}:{tmdb_id}" if tmdb_id else f"{tipo}?{titulo}"


def tmdb(rota: str, parametros: dict[str, str], chave: str) -> dict | None:
    """Resposta do TMDB; {} se não existe, None se a busca falhou (tenta na próxima vez)."""
    parametros = {"language": IDIOMA, **parametros}
    cabecalhos = {"Accept": "application/json"}
    if len(chave) > 40:  # token de leitura (v4); a chave v3 tem 32 caracteres
        cabecalhos["Authorization"] = "Bearer " + chave
    else:
        parametros["api_key"] = chave
    pedido = urllib.request.Request(
        f"{API}/{rota}?{urllib.parse.urlencode(parametros)}", headers=cabecalhos)
    for tentativa in range(3):
        try:
            with urllib.request.urlopen(pedido, timeout=20) as r:
                return json.load(r)
        except urllib.error.HTTPError as erro:
            if erro.code == 401:
                raise ChaveRecusada from None
            if erro.code == 404:
                return {}
            time.sleep(2 * (tentativa + 1))
        except (OSError, ValueError):
            time.sleep(1 + tentativa)
    print(f"  TMDB {rota}: sem resposta, fica para a próxima", file=sys.stderr)
    return None


def buscar(ficha: tuple[str, str, str, str], chave: str) -> str | None:
    """Sinopse em pt-BR; "" se o TMDB não tem, None se a busca falhou."""
    tipo, titulo, tmdb_id, poster = ficha
    rota = "movie" if tipo == "f" else "tv"
    if tmdb_id:
        dados = tmdb(f"{rota}/{tmdb_id}", {}, chave)
        return None if dados is None else (dados.get("overview") or "").strip()

    # Sem id (comum nos lançamentos): procura pelo nome e só aceita se for o mesmo título.
    ano = re.search(r" \(([0-9]{4})\)$", titulo)
    nome = titulo[:ano.start()] if ano else titulo
    dados = tmdb(f"search/{rota}", {"query": nome}, chave)
    if dados is None:
        return None
    achados = dados.get("results") or []
    for a in achados:
        if poster and a.get("poster_path") == poster:
            return (a.get("overview") or "").strip()
    for a in achados:
        nomes = {(a.get(k) or "").casefold() for k in ("title", "name", "original_title", "original_name")}
        data = a.get("release_date") or a.get("first_air_date") or ""
        if ano and nome.casefold() in nomes and data[:4] == ano.group(1):
            return (a.get("overview") or "").strip()
    return ""


def ler_publicadas(pasta: str) -> dict[tuple[str, str], str]:
    """(tipo, título) → sinopse dos arquivos já gerados: no GitHub não existe o cache local."""
    prontas = {}
    for n in range(256):
        try:
            with open(os.path.join(pasta, f"{n:02x}.txt"), encoding="utf-8") as f:
                for linha in f:
                    c = linha.rstrip("\n").split("\t")
                    if len(c) == 3:
                        prontas[(c[0], c[1])] = c[2]
        except OSError:
            continue
    return prontas


def pedaco(titulo: str) -> str:
    """Arquivo do título: String.hashCode() do Java, sem o ano, como no CatalogoRemoto.java."""
    h = 0
    dados = re.sub(r" \([0-9]{4}\)$", "", titulo).encode("utf-16-be")
    for i in range(0, len(dados), 2):
        h = (31 * h + (dados[i] << 8 | dados[i + 1])) & 0xFFFFFFFF
    return f"{h & 0xFF:02x}"


def main() -> int:
    chave = os.environ.get("TMDB_API_KEY", "").strip()
    if not chave and sys.stdin.isatty():
        chave = getpass.getpass("Cole a chave do TMDB e aperte Enter (ela não aparece): ").strip()
    if not chave:
        print("falta a chave do TMDB (gratuita no themoviedb.org)", file=sys.stderr)
        return 1

    raiz = os.path.dirname(os.path.abspath(__file__))
    saida = sys.argv[1] if len(sys.argv) > 1 else os.path.join(raiz, "docs")
    cache_path = os.path.join(raiz, "sinopses_cache.json")

    cache: dict[str, str] = {}
    if os.path.exists(cache_path):
        try:
            with open(cache_path, encoding="utf-8") as f:
                cache = json.load(f)
        except (OSError, ValueError):
            cache = {}

    fichas = ler_fichas()
    if len(fichas) < 500:
        print(f"só {len(fichas)} fichas: upstream deve estar fora; nada gravado", file=sys.stderr)
        return 1

    def salvar_cache() -> None:
        with open(cache_path, "w", encoding="utf-8") as f:
            json.dump(cache, f, ensure_ascii=False)

    pasta = os.path.join(saida, "sinopses")
    publicadas = ler_publicadas(pasta)
    for tipo, titulo, tmdb_id, _ in fichas:
        pronta = publicadas.get((tipo, titulo))
        k = chave_cache(tipo, titulo, tmdb_id)
        if pronta and not cache.get(k):
            cache[k] = pronta

    # Vazias entram de novo: o TMDB costuma ganhar a sinopse em português depois da estreia.
    faltam = list({k: x for x in fichas if not cache.get(k := chave_cache(*x[:3]))}.values())
    print(f"{len(fichas)} títulos, {len(faltam)} para buscar")
    falhas = 0
    try:
        with ThreadPoolExecutor(PARALELOS) as fila:
            for inicio in range(0, len(faltam), LOTE):
                lote = faltam[inicio:inicio + LOTE]
                for ficha, texto in zip(lote, fila.map(lambda x: buscar(x, chave), lote)):
                    if texto is None:
                        falhas += 1
                    else:
                        cache[chave_cache(*ficha[:3])] = texto
                salvar_cache()
                print(f"  {inicio + len(lote)}/{len(faltam)}")
    except ChaveRecusada:
        print("o TMDB recusou a chave: confira se copiou inteira; nada gravado", file=sys.stderr)
        return 1

    pedacos: dict[str, list[str]] = {f"{n:02x}": [] for n in range(256)}
    total = 0
    for tipo, titulo, tmdb_id, _ in fichas:
        texto = " ".join(cache.get(chave_cache(tipo, titulo, tmdb_id), "").split())
        if texto:
            pedacos[pedaco(titulo)].append(f"{tipo}\t{titulo}\t{texto}")
            total += 1

    os.makedirs(pasta, exist_ok=True)
    for nome, linhas in pedacos.items():
        with open(os.path.join(pasta, nome + ".txt"), "w", encoding="utf-8", newline="\n") as f:
            f.write("\n".join(["# Sinopses em pt-BR (dados do TMDB): tipo, título, sinopse", *linhas]))

    print(f"sinopses: {total} com texto de {len(fichas)} títulos ({falhas} falharam)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
