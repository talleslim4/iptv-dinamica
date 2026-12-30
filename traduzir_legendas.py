#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Traduz para portugues as legendas VTT que o Huangguo Drama ja oferece
em outros idiomas (en/es/zh/etc.) e que ainda nao tem versao em PT.

O resultado vai para docs/legendas/{id}/{ep:03d}.pt.vtt e o app carrega
esse arquivo antes de tentar a legenda original do Huangguo.
"""
import concurrent.futures
import json
import os
import re
import sys
import time
import urllib.parse
import urllib.request

BASE = "https://huangguodrama.ai"
SAIDA = os.path.join("docs", "legendas")
UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36")
HDRS = {"User-Agent": UA, "Accept": "text/html,application/json,*/*"}
PREFERENCIA = ["en", "es", "zh-Hant", "zh", "id", "th", "fr", "ja", "ru", "vi", "ar"]
SELO = "\n@@@\n"
IDIOMA_GOOGLE = {"en": "en", "es": "es", "zh": "zh-CN", "zh-Hant": "zh-TW",
                 "pt": "pt", "id": "id", "th": "th", "fr": "fr", "ja": "ja",
                 "ru": "ru", "vi": "vi", "ar": "ar"}


def baixar(url, timeout=25, tentativas=3):
    ultimo = None
    for i in range(tentativas):
        try:
            req = urllib.request.Request(url, headers=HDRS)
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return r.read().decode("utf-8", "replace")
        except Exception as e:
            ultimo = e
            time.sleep(0.5 + i * 0.7)
    raise ultimo


def legendas_da_pagina(html, idn):
    """lingua -> caminho /subtitles/... da pagina do episodio atual."""
    mapa = {}
    for m in re.finditer(r"/subtitles/" + re.escape(idn)
                         + r"/[A-Za-z0-9_-]+/([A-Za-z0-9-]+)\.vtt", html):
        lang = m.group(1)
        if lang not in mapa:
            mapa[lang] = m.group(0)
    return mapa


def pagina_ep(idn, ep):
    url = f"{BASE}/pt/video/{idn}/" + ("" if ep == 1 else f"ep-{ep}/")
    try:
        return legendas_da_pagina(baixar(url), idn)
    except Exception:
        return {}


def fonte_para(langs):
    for pref in PREFERENCIA:
        if pref in langs:
            return pref
    for lang in langs:
        if not lang.lower().startswith("pt"):
            return lang
    return None


def parse_vtt(texto):
    blocos = re.split(r"\n\s*\n", texto.replace("\r\n", "\n").strip())
    cabecalho = "WEBVTT"
    cues = []
    for bloco in blocos:
        linhas = [l for l in bloco.split("\n")]
        idx = None
        for i, l in enumerate(linhas):
            if "-->" in l:
                idx = i
                break
        if idx is None:
            if bloco.lstrip().startswith("WEBVTT"):
                cabecalho = "\n".join(l for l in linhas[:2] if l.strip()) or "WEBVTT"
            continue
        prefixo = "\n".join(linhas[:idx + 1])
        texto_cue = " ".join(l.strip() for l in linhas[idx + 1:] if l.strip()).strip()
        if not texto_cue:
            continue
        cues.append((prefixo, texto_cue))
    return cabecalho, cues


def traduzir_lote(textos, sl):
    q = SELO.join(textos)
    params = urllib.parse.urlencode({
        "client": "gtx", "sl": sl, "tl": "pt", "dt": "t", "q": q})
    url = "https://translate.googleapis.com/translate_a/single?" + params
    for tentativa in range(4):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=35) as r:
                j = json.loads(r.read().decode("utf-8", "replace"))
            pedacos = [seg[0] for seg in (j[0] or []) if seg and seg[0]]
            traducao = "".join(pedacos)
            partes = [p.strip() for p in re.split(r"\s*@@@\s*", traducao)]
            if len(partes) == len(textos):
                return partes
            if len(textos) == 1:
                return [traducao.strip()]
        except Exception:
            pass
        time.sleep(1.5 + tentativa * 2.0)
    # ultimo recurso: um a um
    saida = []
    for t in textos:
        params = urllib.parse.urlencode({
            "client": "gtx", "sl": sl, "tl": "pt", "dt": "t", "q": t})
        u = "https://translate.googleapis.com/translate_a/single?" + params
        try:
            req = urllib.request.Request(u, headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=35) as r:
                j = json.loads(r.read().decode("utf-8", "replace"))
            saida.append("".join(s[0] for s in (j[0] or []) if s and s[0]).strip())
        except Exception:
            saida.append(t)
        time.sleep(0.25)
    return saida


def traduzir_cues(cues, sl):
    partes = []
    i = 0
    while i < len(cues):
        lote = []
        tam = 0
        while i < len(cues) and len(lote) < 18 and tam < 1400:
            t = cues[i][1]
            if lote and tam + len(t) > 1400:
                break
            lote.append(t)
            tam += len(t) + 8
            i += 1
        trads = traduzir_lote(lote, sl)
        if len(trads) != len(lote):
            trads = (trads + lote)[:len(lote)]
        partes.extend(trads)
        time.sleep(0.12)
    return partes


def salvar_vtt(idn, ep, cabecalho, cues, traduzidas):
    pasta = os.path.join(SAIDA, idn)
    os.makedirs(pasta, exist_ok=True)
    destino = os.path.join(pasta, f"{ep:03d}.pt.vtt")
    linhas = [cabecalho if cabecalho.startswith("WEBVTT") else "WEBVTT", ""]
    for (prefixo, _), texto in zip(cues, traduzidas):
        texto = re.sub(r"\s+", " ", texto.replace("\n", " ")).strip()
        linhas.append(prefixo)
        linhas.append(texto)
        linhas.append("")
    temp = destino + ".tmp"
    with open(temp, "w", encoding="utf-8") as f:
        f.write("\n".join(linhas).rstrip() + "\n")
    os.replace(temp, destino)


def processar_episodio(idn, ep, langs_paths):
    if "pt" in langs_paths:
        return "pt_existente"
    lang = fonte_para(langs_paths)
    if not lang:
        return "sem_fonte"
    destino = os.path.join(SAIDA, idn, f"{ep:03d}.pt.vtt")
    if os.path.exists(destino) and os.path.getsize(destino) > 50:
        return "cache"
    url = BASE + langs_paths[lang]
    try:
        vtt = baixar(url)
        cabecalho, cues = parse_vtt(vtt)
        if not cues:
            return "vazio"
        trads = traduzir_cues(cues, IDIOMA_GOOGLE.get(lang, "auto"))
        salvar_vtt(idn, ep, cabecalho, cues, trads)
        return "traduzido"
    except Exception as e:
        return "erro:" + str(e)[:60]


def descobrir_trabalhos(items, ids_filtro=None):
    itens = [x for x in items if not ids_filtro or x["id"] in ids_filtro]
    trabalhos = []

    def por_titulo(it):
        idn = it["id"]
        total = int(it["episodios"])
        achados = []
        langs1 = pagina_ep(idn, 1)
        if langs1:
            achados.append((1, langs1))
        if total >= 2:
            langs2 = pagina_ep(idn, 2)
            if langs2:
                for ep in range(2, total + 1):
                    l = pagina_ep(idn, ep)
                    if l:
                        achados.append((ep, l))
        return idn, achados

    with concurrent.futures.ThreadPoolExecutor(max_workers=8) as ex:
        for idn, achados in ex.map(por_titulo, itens):
            for ep, langs in achados:
                trabalhos.append((idn, ep, langs))
    return trabalhos


def main():
    filtro = None
    for i, a in enumerate(sys.argv):
        if a == "--ids" and i + 1 < len(sys.argv):
            filtro = {x.strip() for x in sys.argv[i + 1].split(",") if x.strip()}
    doc = json.load(open(os.path.join("docs", "huangguo_completas.json"), encoding="utf-8"))
    print("Descobrindo legendas disponiveis...", flush=True)
    trabalhos = descobrir_trabalhos(doc["itens"], filtro)
    print("Episodios com alguma legenda:", len(trabalhos), flush=True)
    contagem = {}
    feitos = 0
    for idn, ep, langs in trabalhos:
        st = processar_episodio(idn, ep, langs)
        contagem[st.split(":")[0]] = contagem.get(st.split(":")[0], 0) + 1
        if st not in ("pt_existente", "sem_fonte", "cache"):
            print(f"  {idn} ep{ep}: {st}", flush=True)
        feitos += 1
        if feitos % 25 == 0:
            print(f"  {feitos}/{len(trabalhos)} {contagem}", flush=True)
    print("Resumo:", contagem)


if __name__ == "__main__":
    main()
