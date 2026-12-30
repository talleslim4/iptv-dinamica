#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Confere o ramo filmes depois de publicar: arquivos obrigatorios, links da API nova e um teste real.

Roda no fim do workflow filmes.yml; se o espelho publicado estiver incompleto ou sem os links
da API do Saimo, o workflow falha e o GitHub avisa o dono.
"""
from __future__ import annotations

import re
import sys
import time
import unicodedata
import urllib.request

BASE = "https://raw.githubusercontent.com/talleslim4/iptv-dinamica/filmes/"
UA = "Mozilla/5.0 (Linux; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126 Safari/537.36"
API = "saimo-tv.com.br/api/stream"
ESSENCIAIS = [
    ("indice.txt", lambda t: "base:" in t),
    ("linhas.txt", lambda t: len(t) > 1000),
    ("fichas.txt", lambda t: len(t) > 1000),
    ("series.txt", lambda t: len(t) > 1000),
    ("filmes-A.txt", lambda t: len(t) > 1000),
    ("series-A-0.txt", lambda t: len(t) > 100),
    ("cat-f-A.txt", lambda t: len(t) > 100),
]


def baixar(nome: str, limite: int = 400_000) -> str:
    url = BASE + nome + "?v=" + str(int(time.time() * 1000))
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Cache-Control": "no-cache"})
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.read(limite).decode("utf-8", "replace")
    except Exception as e:  # noqa: BLE001
        print(f"  {nome}: falhou ({e})", file=sys.stderr)
        return ""


def chave(titulo: str) -> str:
    s = unicodedata.normalize("NFD", str(titulo or "").lower())
    s = "".join(c for c in s if unicodedata.category(c) != "Mn")
    return re.sub(r"[^a-z0-9]+", " ", s).strip()

def testar_api(links: list[str]) -> str:
    """Tenta ate 12 links da API (nem todo titulo existe no Saimo); devolve erro ou ''."""
    if not links:
        return "nenhum link da API para testar"
    ultimo = "sem resposta"
    for link in links[:12]:
        try:
            req = urllib.request.Request(link, headers={"User-Agent": UA, "Range": "bytes=0-2047"})
            with urllib.request.urlopen(req, timeout=20) as r:
                corpo = r.read(2048)
                tipo = (r.headers.get("Content-Type") or "").lower()
                if r.status in (200, 206) and corpo and "html" not in tipo:
                    print(f"  link de teste da API abriu: {r.status} {tipo or 'video'} ({len(corpo)} bytes)")
                    return ""
                ultimo = f"{r.status} {tipo}"
        except Exception as e:  # noqa: BLE001
            ultimo = str(e)
    return f"nenhum dos links testados da API abriu ({ultimo})"


def main() -> int:
    erros: list[str] = []
    textos: dict[str, str] = {}
    for tentativa in range(3):
        erros = []
        textos = {}
        for nome, teste in ESSENCIAIS:
            t = baixar(nome)
            if not teste(t):
                erros.append(nome)
            textos[nome] = t
        if not erros:
            break
        if tentativa < 2:
            print(f"  espelho ainda incompleto ({', '.join(erros)}); tentando de novo em 8 s")
            time.sleep(8)
    if (API not in textos.get("cat-f-A.txt", "")
            and API not in textos.get("filmes-A.txt", "")
            and API not in textos.get("linhas.txt", "")):
        erros.append("linhas/cat-f-A/filmes-A sem links da API do Saimo")
    if textos.get("series-A-0.txt") and len(textos["series-A-0.txt"]) > 100 and API not in textos["series-A-0.txt"]:
        erros.append("series-A-0.txt sem links da API do Saimo")

    # M3U8: arquivo único ou partes, com a API como primeira fonte.
    m3u = baixar("filmes-series.m3u8", 300_000)
    if not m3u:
        m3u = baixar("filmes-series-parte-1.m3u8", 300_000)
    if not m3u or not m3u.lstrip().startswith("#EXTM3U"):
        erros.append("filmes-series.m3u8 (ou parte 1) ausente/invalido")
    elif API not in m3u:
        erros.append("M3U8 sem links da API do Saimo")

    # Testa um link real da API (segue o 302 ate o R2/MP4).
    candidatos: list[str] = []
    for fonte in (textos.get("filmes-A.txt", ""), textos.get("linhas.txt", "")):
        for m in re.finditer(r"https://saimo-tv\.com\.br/api/stream\?[^\s,\t\"']+", fonte):
            link = m.group(0)
            if link not in candidatos:
                candidatos.append(link)
            if len(candidatos) >= 20:
                break
        if len(candidatos) >= 20:
            break
    if candidatos:
        falha_api = testar_api(candidatos)
        if falha_api:
            erros.append(falha_api)

    # Series ocultas: estado existe e nao sobrou nenhuma delas em series.txt.
    estado_series = baixar("estado-series.txt", 3_000_000)
    if not estado_series.strip():
        # Pode ser uma execucao sem series ou o arquivo ainda nao chegou ao CDN; se ha series
        # publicadas, o estado deveria existir.
        if textos.get("series.txt", "").strip():
            erros.append("estado-series.txt ausente/vazio")
    else:
        ocultas = set()
        for linha in estado_series.splitlines():
            c = linha.split("\t")
            if len(c) >= 3 and c[1].strip() == "0":
                ocultas.add(chave(c[0]))
        if ocultas:
            series_txt = baixar("series.txt", 3_000_000)
            presentes = {chave(linha.split("\t")[0]) for linha in series_txt.splitlines() if "\t" in linha}
            if ocultas & presentes:
                erros.append(f"series.txt ainda mostra {len(ocultas & presentes)} series ocultas")

    if erros:
        print("ESPELHO FILMES COM PROBLEMA: " + "; ".join(erros), file=sys.stderr)
        return 1
    print("espelho filmes ok: arquivos essenciais, links da API, M3U8, series ocultas e teste real passaram")
    return 0


if __name__ == "__main__":
    sys.exit(main())
