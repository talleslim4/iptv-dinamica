#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Baixa as capas das novelinhas (CineVS + IA/Huangguo) para docs/capas/
para o app carregar direto do GitHub Pages, sem depender de proxy externo.

Uso: python baixar_capas_novelinhas.py [--forcar]
"""
import concurrent.futures
import json
import os
import sys
import time
import urllib.parse
import urllib.request

UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36")
HDRS = {"User-Agent": UA, "Accept": "image/*,*/*;q=0.8"}
SAIDA_CINEVS = os.path.join("docs", "capas", "cinevs")
SAIDA_IA = os.path.join("docs", "capas", "ia")
FORCAR = "--forcar" in sys.argv


def baixar(url, timeout=25, tentativas=2):
    ultimo = None
    for i in range(tentativas):
        try:
            req = urllib.request.Request(url, headers=HDRS)
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return r.read()
        except Exception as e:
            ultimo = e
            time.sleep(0.4)
    return None


def imagem_ok(b):
    if not b or len(b) < 1000:
        return False
    return (b[:2] == b"\xff\xd8" or b[:4] == b"RIFF" or b[:8] == b"\x89PNG\r\n\x1a\n")


def baixar_imagem(url):
    enc = urllib.parse.quote(url, safe="")
    candidatos = [
        f"https://images.weserv.nl/?url={enc}&w=360&q=75&output=jpeg",
        f"https://wsrv.nl/?url={enc}&w=360&q=75&output=jpeg",
        f"https://wsrv.nl/?url={enc}&w=360&q=75",
        url,
    ]
    for u in candidatos:
        b = baixar(u)
        if imagem_ok(b):
            return b
    return None


def salvar(pasta, ident, url):
    destino = os.path.join(pasta, f"{ident}.jpg")
    if not FORCAR and os.path.exists(destino) and os.path.getsize(destino) > 1000:
        return True, "cache"
    b = baixar_imagem(url)
    if not b:
        return False, "falhou"
    os.makedirs(pasta, exist_ok=True)
    temp = destino + ".tmp"
    with open(temp, "wb") as f:
        f.write(b)
    os.replace(temp, destino)
    return True, "baixou"


def itens_cinevs():
    itens = []
    for p in range(1, 10):
        url = f"https://webcinevs2.com/api/shorts?page={p}&per_page=100"
        try:
            req = urllib.request.Request(url, headers={
                "User-Agent": UA, "Accept": "application/json",
                "X-Client-Platform": "web", "X-Device-Id": "minhatv-android"})
            with urllib.request.urlopen(req, timeout=35) as r:
                j = json.loads(r.read())
        except Exception as e:
            print("CineVS pagina", p, "erro", e, file=sys.stderr)
            break
        for it in j.get("data", []):
            ident = str(it.get("id", "")).strip()
            poster = (it.get("poster") or "").strip()
            if ident and poster:
                itens.append((ident, poster))
        if p >= int(j.get("last_page") or p):
            break
    return itens


def itens_ia():
    caminho = os.path.join("docs", "huangguo_completas.json")
    if not os.path.exists(caminho):
        return []
    with open(caminho, encoding="utf-8") as f:
        doc = json.load(f)
    itens = []
    for it in doc.get("itens", []):
        ident = str(it.get("id", "")).strip()
        capa = (it.get("capa") or "").strip()
        if ident and capa:
            itens.append((ident, capa))
    return itens


def processar(pasta, itens, nome):
    ok = 0
    falhas = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=12) as ex:
        futuros = {ex.submit(salvar, pasta, i, u): (i, u) for i, u in itens}
        feitos = 0
        for fut in concurrent.futures.as_completed(futuros):
            feitos += 1
            ident, url = futuros[fut]
            try:
                bom, _ = fut.result()
            except Exception:
                bom = False
            if bom:
                ok += 1
            else:
                falhas.append((ident, url))
            if feitos % 100 == 0:
                print(f"  {nome}: {feitos}/{len(itens)} (ok {ok}, falhas {len(falhas)})", flush=True)
    print(f"{nome}: {ok}/{len(itens)} capas salvas; falhas: {len(falhas)}")
    for i, u in falhas[:10]:
        print("  falhou", i, u[:110])


def main():
    cine = itens_cinevs()
    ia = itens_ia()
    print("CineVS:", len(cine), "IA:", len(ia), flush=True)
    os.makedirs(SAIDA_CINEVS, exist_ok=True)
    os.makedirs(SAIDA_IA, exist_ok=True)
    processar(SAIDA_CINEVS, cine, "CineVS")
    processar(SAIDA_IA, ia, "IA")


if __name__ == "__main__":
    main()
