#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Gera docs/huangguo_completas.json com as novelinhas de IA do Huangguo Drama
que estao COMPLETAS (todos os episodios disponiveis na pagina publica).

Fonte: https://huangguodrama.ai (feed publico em /api/home-feed/?locale=pt e
paginas /pt/video/{id}/ que trazem o episodeList/MP4 no HTML).
"""
import concurrent.futures
import json
import os
import re
import sys
import time
import urllib.request

BASE = "https://huangguodrama.ai"
UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36")
HEADERS = {"User-Agent": UA, "Accept": "application/json,text/html,*/*",
           "Accept-Language": "pt-BR,pt;q=0.9,en;q=0.8"}
SAIDA = os.path.join("docs", "huangguo_completas.json")

FLIGHT = re.compile(r'self\.__next_f\.push\(\[1,"(.*?)"\]\)', re.S)


def baixar(url, tentativas=3):
    ultimo = None
    for i in range(tentativas):
        try:
            req = urllib.request.Request(url, headers=HEADERS)
            with urllib.request.urlopen(req, timeout=30) as r:
                return r.read().decode("utf-8", "replace")
        except Exception as e:
            ultimo = e
            time.sleep(0.6 + i * 0.6)
    raise ultimo


def feed():
    itens = []
    vistos = set()
    offset = 0
    while True:
        url = f"{BASE}/api/home-feed/?locale=pt&offset={offset}"
        try:
            j = json.loads(baixar(url))
        except Exception as e:
            print("feed erro offset", offset, e, file=sys.stderr)
            break
        pagina = j.get("items") or []
        if not pagina:
            break
        for it in pagina:
            ident = it.get("id")
            if not ident or ident in vistos:
                continue
            vistos.add(ident)
            itens.append(it)
        offset += len(pagina)
        if len(pagina) < 24:
            break
    return itens


def dados_pagina(idn):
    html = baixar(f"{BASE}/pt/video/{idn}/")
    for m in FLIGHT.finditer(html):
        s = m.group(1)
        if "episodeList" not in s:
            continue
        try:
            raw = json.loads('"' + s + '"')
        except Exception:
            raw = s.replace('\\"', '"').replace("\\n", "\n")
        i = raw.find('"episodeList":[')
        if i < 0:
            continue
        seg = raw[i:]
        depth = 0
        end = None
        dentro = False
        escape = False
        for pos, ch in enumerate(seg):
            if dentro:
                if escape:
                    escape = False
                elif ch == "\\":
                    escape = True
                elif ch == '"':
                    dentro = False
                continue
            if ch == '"':
                dentro = True
                continue
            if ch == "[":
                depth += 1
            elif ch == "]":
                depth -= 1
                if depth == 0:
                    end = pos + 1
                    break
        if not end:
            continue
        try:
            eps = json.loads(seg[len('"episodeList":'):end])
        except Exception:
            continue
        trecho = raw
        me = re.search(r'"episodes"\s*:\s*(\d+)', trecho)
        ma = re.search(r'"audioLanguage"\s*:\s*"([^"]*)"', trecho)
        ms = re.search(r'"status"\s*:\s*"([^"]*)"', trecho)
        md = re.search(r'"desc"\s*:\s*("(?:[^"\\]|\\.)*")', trecho)
        desc = ""
        if md:
            try:
                desc = json.loads(md.group(1))
            except Exception:
                desc = ""
        total = int(me.group(1)) if me else None
        audio = ma.group(1) if ma else ""
        status = ms.group(1) if ms else ""
        return {"episodios": len(eps), "total": total, "audio": audio,
                "status": status, "desc": desc}
    return None


def processar(item, ordem):
    idn = str(item.get("id", "")).split(":")[-1]
    try:
        d = dados_pagina(idn)
    except Exception as e:
        return {"erro": str(e)[:120], "id": idn}
    if not d or not d.get("total"):
        return {"erro": "sem episodeList", "id": idn}
    if d["episodios"] < d["total"] or d["episodios"] <= 0:
        return None
    audio = (d.get("audio") or "").lower()
    if audio in ("", "none"):
        return None
    tags = item.get("tags") or []
    if isinstance(tags, list):
        generos = ", ".join(str(t).strip() for t in tags if str(t).strip())
    else:
        generos = str(tags)
    return {
        "id": idn,
        "titulo": (item.get("title") or "").strip(),
        "capa": (item.get("cover") or "").strip(),
        "episodios": d["total"],
        "audio": audio,
        "dublada": audio == "pt",
        "generos": generos,
        "sinopse": (d.get("desc") or item.get("description") or "").strip(),
        "ordem": ordem,
    }


def main():
    print("Buscando feed do Huangguo...", flush=True)
    itens = feed()
    dramas = [it for it in itens if it.get("kind") == "drama"]
    print("Itens no feed:", len(itens), "dramas:", len(dramas), flush=True)

    completos = []
    erros = 0
    with concurrent.futures.ThreadPoolExecutor(max_workers=10) as ex:
        futuros = {ex.submit(processar, it, i): it for i, it in enumerate(dramas)}
        feitos = 0
        for fut in concurrent.futures.as_completed(futuros):
            feitos += 1
            try:
                r = fut.result()
            except Exception:
                r = None
            if r is None:
                pass
            elif r.get("erro"):
                erros += 1
            else:
                completos.append(r)
            if feitos % 50 == 0:
                print(f"  {feitos}/{len(dramas)} checados, {len(completos)} completos, {erros} erros", flush=True)

    completos.sort(key=lambda x: (0 if x.get("dublada") else 1, x.get("ordem", 999999)))
    for i, c in enumerate(completos):
        c.pop("ordem", None)
    doc = {
        "fonte": "huangguodrama.ai",
        "atualizado": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "total_dramas": len(dramas),
        "total_completos": len(completos),
        "itens": completos,
    }
    os.makedirs("docs", exist_ok=True)
    with open(SAIDA, "w", encoding="utf-8") as f:
        json.dump(doc, f, ensure_ascii=False, separators=(",", ":"))
    dublados = sum(1 for c in completos if c.get("dublada"))
    print(f"OK: {len(completos)} completos ({dublados} dublados PT) de {len(dramas)} dramas; erros: {erros}")
    print("Salvo em", SAIDA, os.path.getsize(SAIDA), "bytes")


if __name__ == "__main__":
    main()
