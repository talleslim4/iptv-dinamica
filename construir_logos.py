#!/usr/bin/env python3
"""Monta docs/logos.txt: chave -> melhor logo, preferindo branco/transparente.

Roda LOCAL (baixa e analisa as imagens com Pillow). O resultado commitado é lido
pelo gerar_catalogo.py para preencher os logos vazios do playlist.m3u e, nos
canais que já têm logo colorido, trocar só quando houver um claramente branco.

Fontes de logo: o canais.m3u do app Android + listas públicas (iptv-org).
Formato de saída:  <chave>\t<url>\t<score 0-100>
Uso:  python construir_logos.py
"""
import io
import json
import re
import urllib.request
from pathlib import Path

from PIL import Image

from gerar_guia import candidatas

ROOT = Path(__file__).resolve().parent
SAIDA = ROOT / "docs" / "logos.txt"
CACHE = ROOT / ".logos_cache.json"
APP_M3U = ROOT.parent / "iptv_tv" / "app" / "src" / "main" / "assets" / "canais.m3u"
FONTES_M3U = [
    "https://iptv-org.github.io/iptv/countries/br.m3u",
    "https://iptv-org.github.io/iptv/languages/por.m3u",
]
UA = {"User-Agent": "iptv-dinamica/1.0"}
MAX_CANDIDATOS = 5

cache = json.loads(CACHE.read_text()) if CACHE.exists() else {}


def baixar_txt(url):
    try:
        return urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=60).read().decode("utf-8", "replace")
    except Exception:
        return ""


def logos_de_m3u(texto):
    """nome do canal -> candidatas() -> lista de urls de logo."""
    out = {}
    nome = logo = None
    for linha in texto.splitlines():
        linha = linha.strip()
        if linha.startswith("#EXTINF"):
            m = re.search(r",([^,]*)$", linha)
            nome = m.group(1).strip() if m else ""
            g = re.search(r'tvg-logo="([^"]*)"', linha)
            logo = g.group(1).strip() if g else ""
        elif linha and not linha.startswith("#") and nome is not None:
            if logo:
                for k in candidatas(nome):
                    out.setdefault(k, []).append(logo)
            nome = logo = None
    return out


def chaves_do_playlist():
    chaves = set()
    nome = None
    for linha in (ROOT / "docs" / "playlist.m3u").read_text(encoding="utf-8").splitlines():
        linha = linha.strip()
        if linha.startswith("#EXTINF"):
            m = re.search(r",([^,]*)$", linha)
            nome = m.group(1).strip() if m else ""
        elif linha and not linha.startswith("#") and nome:
            chaves.update(candidatas(nome))
            nome = None
    return chaves


def branco(url):
    """0-100: transparência + claridade dos pixels opacos. Mais alto = mais branco."""
    if url in cache:
        return cache[url]
    val = -1.0
    try:
        dados = urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=40).read()
        im = Image.open(io.BytesIO(dados)).convert("RGBA")
        if im.width < 16 or im.height < 16:
            raise ValueError("pequena demais")
        im.thumbnail((96, 96))
        px = list(im.getdata())
        opacos = [(r, g, b) for r, g, b, a in px if a > 128]
        if not opacos:
            val = 0.0
        else:
            transp = 1.0 - len(opacos) / len(px)
            lum = sum(0.299 * r + 0.587 * g + 0.114 * b for r, g, b in opacos) / len(opacos)
            val = round(transp * 40 + (lum / 255) * 60, 1)
    except Exception:
        val = -1.0
    cache[url] = val
    return val


def main():
    idx = {}
    fontes = [logos_de_m3u(APP_M3U.read_text(encoding="utf-8", errors="replace"))]
    for url in FONTES_M3U:
        fontes.append(logos_de_m3u(baixar_txt(url)))
    for d in fontes:
        for k, urls in d.items():
            for u in urls:
                idx.setdefault(k, [])
                if u not in idx[k]:
                    idx[k].append(u)

    alvo = chaves_do_playlist()
    linhas = []
    feitas = 0
    for k in sorted(alvo):
        candidatos = idx.get(k, [])[:MAX_CANDIDATOS]
        if not candidatos:
            continue
        melhor, best = None, -1.0
        for u in candidatos:
            s = branco(u)
            if s > best:
                melhor, best = u, s
        if melhor and best >= 0:
            linhas.append(f"{k}\t{melhor}\t{best}")
        feitas += 1
        if feitas % 40 == 0:
            CACHE.write_text(json.dumps(cache))
            print(f"  ...{feitas} chaves", flush=True)

    CACHE.write_text(json.dumps(cache))
    SAIDA.write_text(
        "# chave\turl\tscore (branco-preferido) — gerado por construir_logos.py\n"
        + "\n".join(linhas) + "\n",
        encoding="utf-8",
    )
    print(f"docs/logos.txt: {len(linhas)} chaves com logo (de {len(alvo)} do playlist)")


if __name__ == "__main__":
    main()
