#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Gera legendas em portugues via Whisper (faster-whisper) para episodios
do Huangguo Drama que nao tem VTT nenhum.

Le o audio direto da URL do MP4 com PyAV (nao salva video/audio em disco),
transcreve com faster-whisper, traduz para PT (Google Translate em lote) e
grava docs/legendas/{id}/{ep:03d}.pt.vtt (o app carrega esse arquivo antes
da legenda original do Huangguo).

Uso:
  python legendar_whisper.py --modelo small --lista "3483:4-10,165012:1,13,19,40,47,48,169015:8,21,30,35,53,73,76,79"
  python legendar_whisper.py --modelo small --ids 3483        # todos os buracos do titulo
"""
import argparse
import json
import os
import re
import sys
import time
import urllib.parse
import urllib.request

import av
import numpy as np

BASE = "https://huangguodrama.ai"
SAIDA = os.path.join("docs", "legendas")
UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36")
HDRS = {"User-Agent": UA, "Accept": "text/html,application/json,*/*"}
SELO = "\n@@@\n"
IDIOMA_GOOGLE = {"en": "en", "es": "es", "zh": "zh-CN", "zh-Hant": "zh-TW",
                 "pt": "pt", "id": "id", "th": "th", "fr": "fr", "ja": "ja",
                 "ru": "ru", "vi": "vi", "ar": "ar"}


def baixar(url, timeout=30, tentativas=3):
    ultimo = None
    for i in range(tentativas):
        try:
            req = urllib.request.Request(url, headers=HDRS)
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return r.read().decode("utf-8", "replace")
        except Exception as e:
            ultimo = e
            time.sleep(0.6 + i * 0.8)
    raise ultimo


def videos_disponiveis(idn):
    """mapa n -> URL do MP4 real (ignora placeholder e trailers)."""
    html = baixar(f"{BASE}/pt/video/{idn}/")
    for m in re.finditer(r'self\.__next_f\.push\(\[1,"(.*?)"\]\)', html, re.S):
        s = m.group(1)
        if "episodeList" not in s:
            continue
        try:
            raw = json.loads('"' + s + '"')
        except Exception:
            raw = s.replace('\\"', '"')
        i = raw.find('"episodeList":[')
        if i < 0:
            continue
        seg = raw[i:]
        depth = 0
        end = None
        dentro = False
        esc = False
        for pos, ch in enumerate(seg):
            if dentro:
                if esc:
                    esc = False
                elif ch == "\\":
                    esc = True
                elif ch == '"':
                    dentro = False
                continue
            if ch == '"':
                dentro = True
            elif ch == "[":
                depth += 1
            elif ch == "]":
                depth -= 1
                if depth == 0:
                    end = pos + 1
                    break
        if not end:
            continue
        try:
            arr = json.loads(seg[len('"episodeList":'):end])
        except Exception:
            continue
        mapa = {}
        for e in arr:
            v = (e.get("video") or "").strip()
            if not v.startswith("http"):
                continue
            if e.get("placeholder"):
                continue
            if (e.get("mediaKind") or "").lower() in ("trailer", "preview"):
                continue
            n = e.get("n")
            if isinstance(n, int):
                mapa[n] = v
        return mapa
    return {}


def video_url(idn, ep):
    mapa = videos_disponiveis(idn)
    if ep in mapa:
        return mapa[ep]
    # fallback: tag <video> da propria pagina do episodio
    url = f"{BASE}/pt/video/{idn}/" + ("" if ep == 1 else f"ep-{ep}/")
    html = baixar(url)
    m = re.search(r'data-media-backup-src="(https://[^"]+\.mp4)"', html)
    if not m:
        raise RuntimeError("video placeholder ou indisponivel")
    return m.group(1)


def ler_audio(url):
    """Baixa/decodifica somente o audio (16 kHz mono float32) direto da URL."""
    candidatos = [url]
    if "media.huangguodrama.ai" in url:
        candidatos.append(url.replace("media.huangguodrama.ai", "huangguo.chat"))
    if "huangguo.chat" in url:
        candidatos.append(url.replace("huangguo.chat", "media.huangguodrama.ai"))
    vistos = []
    for u in candidatos:
        if u in vistos:
            continue
        vistos.append(u)
        for tentativa in range(2):
            cont = None
            try:
                cont = av.open(u)
                if not cont.streams.audio:
                    raise RuntimeError("sem faixa de audio")
                stream = cont.streams.audio[0]
                resampler = av.AudioResampler(format="s16", layout="mono", rate=16000)
                pedacos = []
                for frame in cont.decode(stream):
                    for f in resampler.resample(frame):
                        pedacos.append(f.to_ndarray().reshape(-1))
                try:
                    for f in resampler.resample(None):
                        pedacos.append(f.to_ndarray().reshape(-1))
                except Exception:
                    pass
                if not pedacos:
                    raise RuntimeError("audio vazio")
                return np.concatenate(pedacos).astype(np.float32) / 32768.0
            except Exception as e:
                ultimo = e
                time.sleep(1.0 + tentativa)
            finally:
                if cont is not None:
                    try:
                        cont.close()
                    except Exception:
                        pass
    raise ultimo


def fmt_tempo(seg):
    if seg < 0:
        seg = 0
    ms = int(round(seg * 1000))
    h = ms // 3600000
    m = (ms % 3600000) // 60000
    s = (ms % 60000) // 1000
    r = ms % 1000
    return f"{h:02d}:{m:02d}:{s:02d}.{r:03d}"


def traduzir_lote(textos, sl):
    q = SELO.join(textos)
    params = urllib.parse.urlencode({"client": "gtx", "sl": sl, "tl": "pt", "dt": "t", "q": q})
    url = "https://translate.googleapis.com/translate_a/single?" + params
    for tentativa in range(5):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=40) as r:
                j = json.loads(r.read().decode("utf-8", "replace"))
            traducao = "".join(s[0] for s in (j[0] or []) if s and s[0])
            partes = [p.strip() for p in re.split(r"\s*@@@\s*", traducao)]
            if len(partes) == len(textos):
                return partes
            if len(textos) == 1:
                return [traducao.strip()]
        except Exception:
            pass
        time.sleep(2.0 + tentativa * 2.5)
    saida = []
    for t in textos:
        params = urllib.parse.urlencode({"client": "gtx", "sl": sl, "tl": "pt", "dt": "t", "q": t})
        u = "https://translate.googleapis.com/translate_a/single?" + params
        try:
            req = urllib.request.Request(u, headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=40) as r:
                j = json.loads(r.read().decode("utf-8", "replace"))
            saida.append("".join(s[0] for s in (j[0] or []) if s and s[0]).strip())
        except Exception:
            saida.append(t)
        time.sleep(0.25)
    return saida


def traduzir_segmentos(segs, sl):
    trads = []
    i = 0
    while i < len(segs):
        lote = []
        tam = 0
        while i < len(segs) and len(lote) < 15 and tam < 1300:
            t = segs[i][2]
            if lote and tam + len(t) > 1300:
                break
            lote.append(t)
            tam += len(t) + 8
            i += 1
        partes = traduzir_lote(lote, sl)
        if len(partes) != len(lote):
            partes = (partes + lote)[:len(lote)]
        trads.extend(partes)
        time.sleep(0.12)
    return trads


def salvar_vtt(idn, ep, segs, trads):
    pasta = os.path.join(SAIDA, idn)
    os.makedirs(pasta, exist_ok=True)
    destino = os.path.join(pasta, f"{ep:03d}.pt.vtt")
    linhas = ["WEBVTT", ""]
    n = 0
    for (ini, fim, _), texto in zip(segs, trads):
        texto = re.sub(r"\s+", " ", (texto or "").replace("\n", " ")).strip()
        if not texto:
            continue
        n += 1
        linhas.append(str(n))
        linhas.append(f"{fmt_tempo(ini)} --> {fmt_tempo(fim)}")
        linhas.append(texto)
        linhas.append("")
    if n == 0:
        raise RuntimeError("nenhuma fala transcrita")
    temp = destino + ".tmp"
    with open(temp, "w", encoding="utf-8") as f:
        f.write("\n".join(linhas).rstrip() + "\n")
    os.replace(temp, destino)
    return n


def parse_lista(txt):
    alvo = {}
    for parte in re.split(r"[;\s]+", txt.strip()):
        parte = parte.strip()
        if not parte:
            continue
        idn, eps = parte.split(":", 1)
        saida = alvo.setdefault(idn.strip(), [])
        for faixa in re.split(r"[+,]", eps):
            faixa = faixa.strip()
            if not faixa:
                continue
            if "-" in faixa:
                a, b = faixa.split("-", 1)
                saida.extend(range(int(a), int(b) + 1))
            else:
                saida.append(int(faixa))
    return alvo


def episodios_faltantes(doc, ids_filtro=None):
    alvo = {}
    for it in doc["itens"]:
        idn = it["id"]
        if ids_filtro and idn not in ids_filtro:
            continue
        if it.get("dublada"):
            continue
        for ep in range(1, int(it["episodios"]) + 1):
            destino = os.path.join(SAIDA, idn, f"{ep:03d}.pt.vtt")
            if os.path.exists(destino) and os.path.getsize(destino) > 50:
                continue
            alvo.setdefault(idn, []).append(ep)
    return alvo


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--modelo", default="small")
    ap.add_argument("--beam", type=int, default=1)
    ap.add_argument("--lista", default="")
    ap.add_argument("--ids", default="")
    ap.add_argument("--limite", type=int, default=0)
    args = ap.parse_args()
    doc = json.load(open(os.path.join("docs", "huangguo_completas.json"), encoding="utf-8"))
    if args.lista:
        alvo = parse_lista(args.lista)
    else:
        ids = {x.strip() for x in args.ids.split(",") if x.strip()} if args.ids else None
        alvo = episodios_faltantes(doc, ids)
    por_id = {x["id"]: x for x in doc["itens"]}
    tarefas = []
    saltos = []
    for idn, eps in alvo.items():
        try:
            ep_mapa = videos_disponiveis(idn)
        except Exception as e:
            ep_mapa = {}
            print("aviso", idn, "nao leu episodeList:", str(e)[:80], flush=True)
        for ep in sorted(set(eps)):
            if ep in ep_mapa:
                tarefas.append((idn, ep))
            else:
                saltos.append((idn, ep))
    if args.limite > 0:
        tarefas = tarefas[:args.limite]
    print("Tarefas reais:", len(tarefas), "ignorados (placeholder/trailer):", len(saltos), "modelo:", args.modelo, flush=True)
    if saltos:
        print("  ignorados:", ", ".join(f"{i}:{e}" for i, e in saltos[:40]), flush=True)
    if not tarefas:
        return

    from faster_whisper import WhisperModel
    t0 = time.time()
    model = WhisperModel(args.modelo, device="cpu", compute_type="int8", cpu_threads=4)
    print("Modelo carregado em", round(time.time() - t0, 1), "s", flush=True)

    for idx, (idn, ep) in enumerate(tarefas, 1):
        it = por_id[idn]
        destino = os.path.join(SAIDA, idn, f"{ep:03d}.pt.vtt")
        if os.path.exists(destino) and os.path.getsize(destino) > 50:
            print(f"[{idx}/{len(tarefas)}] {idn} ep{ep}: ja existe", flush=True)
            continue
        inicio = time.time()
        try:
            url = video_url(idn, ep)
            audio = ler_audio(url)
            dur = len(audio) / 16000.0
            lang = (it.get("audio") or "").lower()
            if lang not in ("en", "zh", "es", "pt"):
                lang = None
            segs_raw, info = model.transcribe(
                audio, language=lang, vad_filter=True, beam_size=args.beam,
                condition_on_previous_text=False)
            segs = []
            for s in segs_raw:
                texto = (s.text or "").strip()
                if texto:
                    segs.append((float(s.start), float(s.end), texto))
            if not segs:
                raise RuntimeError("sem fala")
            sl = IDIOMA_GOOGLE.get(lang or "auto", "auto")
            trads = traduzir_segmentos(segs, sl)
            n = salvar_vtt(idn, ep, segs, trads)
            print(f"[{idx}/{len(tarefas)}] {idn} ep{ep}: {n} falas, audio {dur:.0f}s, total {time.time()-inicio:.1f}s", flush=True)
        except Exception as e:
            print(f"[{idx}/{len(tarefas)}] {idn} ep{ep}: ERRO {type(e).__name__}: {str(e)[:160]}", flush=True)


if __name__ == "__main__":
    main()
