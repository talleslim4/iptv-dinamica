#!/usr/bin/env python3
"""Padroniza os logos dos canais em PNG branco, transparente e legivel.

Saida:
  docs/logos/<slug>-<hash8>.png    logo 512x256, branco (#fff), fundo transparente
  docs/logos/contato/contato-NN.png folhas de contato para revisao visual
  docs/logos.json                  manifesto: chave do canal -> url/arquivo/status
  docs/logos_override.json         (opcional) correcoes manuais por canal

Depois de gerar, atualiza os logos em catalogo.txt e docs/playlist.m3u. O
gerar_catalogo.py le docs/logos.json e mantem os logos normalizados nas
proximas geracoes.

Regras:
  - logo com transparencia: usa o canal alpha como mascara; tudo vira branco.
  - logo com fundo solido: detecta a cor de fundo nos cantos, remove e pinta o
    desenho de branco.
  - logo ausente, ilegivel, foto/fundo complexo ou que falhou no download:
    monograma branco com as iniciais do canal.
  - SVG e rasterizado com resvg-py (ou cairosvg); na falta deles, tenta a
    miniatura PNG do Wikimedia.

Uso: python normalizar_logos.py [--forcar]
"""
from __future__ import annotations

import hashlib
import io
import json
import re
import sys
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont, ImageOps

ROOT = Path(__file__).resolve().parent
CATALOGO = ROOT / "catalogo.txt"
PLAYLIST = ROOT / "docs" / "playlist.m3u"
LOGOS_TXT = ROOT / "docs" / "logos.txt"
SAIDA = ROOT / "docs" / "logos"
CONTATO = SAIDA / "contato"
MANIFESTO = ROOT / "docs" / "logos.json"
ORIGENS = ROOT / "docs" / "logos_origens.json"
OVERRIDES = ROOT / "docs" / "logos_override.json"

BASE_URL = "https://talleslim4.github.io/iptv-dinamica/logos/"
UA = {"User-Agent": "iptv-dinamica/1.0 (https://github.com/talleslim4/iptv-dinamica; normalizador de logos)"}
VERSAO_RENDER = 5
LARGURA, ALTURA = 512, 256
MARGEM = 24
MAX_BYTES = 8 * 1024 * 1024
TIMEOUT = 25
WORKERS = 12

STOP_MONOGRAMA = {
    "tv", "canal", "hd", "sd", "fhd", "uhd", "4k", "8k", "de", "da", "do",
    "das", "dos", "e", "o", "a", "os", "as", "ao", "na", "no", "em", "para",
    "por", "com", "aovivo", "live", "online", "oficial",
}


# ---------------------------------------------------------------- utilidades
def chave(nome: str) -> str:
    """Mesma chave do gerar_catalogo.py (sem caixa, acento, sufixo de qualidade)."""
    if not nome:
        return ""
    s = unicodedata.normalize("NFD", nome.strip().lower())
    s = "".join(c for c in s if not unicodedata.combining(c))
    s = re.sub(r"[\u00b9\u00b2\u00b3\u2070-\u2079]", " ", s)
    s = re.sub(r"[\[(][^\])]*[\])]", " ", s)
    s = re.sub(r"\b(fhd|uhd|4k|8k|hd|sd|h\.?265|h\.?264|hevc|avc|"
               r"1080[pi]?|720[pi]?|576[pi]?|480[pi]?|360[pi]?|240[pi]?)\b", " ", s)
    return re.sub(r"[^a-z0-9]+", " ", s).strip()


def slug(nome: str, k: str) -> str:
    base = unicodedata.normalize("NFKD", nome).encode("ascii", "ignore").decode("ascii")
    base = re.sub(r"[^a-zA-Z0-9]+", "-", base).strip("-").lower()
    if not base:
        base = k.replace(" ", "-") or "canal"
    base = base[:56].strip("-")
    if len(base) < 2:
        base = "canal-" + hashlib.sha1(k.encode("utf-8")).hexdigest()[:6]
    return base


def agora_iso() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


def candidatas_logos(nome: str) -> list[str]:
    """Chaves usadas em docs/logos.txt (aproxima o candidatas() do gerar_guia)."""
    s = unicodedata.normalize("NFD", nome.lower())
    s = "".join(c for c in s if unicodedata.category(c) != "Mn")
    s = re.sub(r"^[^/]{2,40}/[a-z]{2}\s+", "", s.strip())
    s = re.sub(r"[\(\[][^\)\]]*[\)\]]", " ", s)
    s = s.replace("+", " plus ").replace("&", " e ")
    descartar = {"hd", "fhd", "uhd", "sd", "4k", "h264", "h265", "hevc", "tv",
                 "ao", "vivo", "oficial"}
    p = [x for x in re.findall(r"[a-z0-9]+", s)
         if x not in descartar and not re.fullmatch(r"\d{3,4}p", x)]
    pracas = {"sp", "rj", "mg", "df", "rs", "pr", "ba", "pe", "ce", "go", "am",
              "pa", "sc", "es", "mt", "ms", "rn", "pb", "al", "se", "pi", "ma",
              "to", "ro", "ac", "ap", "rr", "brasilia", "nacional", "interior",
              "capital", "rio", "paulo", "sao"}
    while len(p) > 1 and p[-1] in pracas:
        p = p[:-1]
    c = ["".join(p)]
    if len(p) > 1 and p[0] in ("rede", "canal"):
        c.append("".join(p[1:]))
    if c[0].endswith("tv") and len(c[0]) > 4:
        c.append(c[0][:-2])
    return [x for x in c if x]


def ler_override():
    try:
        dados = json.loads(OVERRIDES.read_text(encoding="utf-8"))
        return dados if isinstance(dados, dict) else {}
    except Exception:
        return {}


# ---------------------------------------------------------------- coleta
def ler_catalogo() -> list[dict]:
    canais, atual = [], None
    for linha in CATALOGO.read_text(encoding="utf-8", errors="replace").splitlines():
        chave_linha, sep, valor = linha.partition(":")
        chave_linha, valor = chave_linha.strip().lower(), valor.strip()
        if not sep:
            continue
        if chave_linha == "canal":
            atual = {"nome": valor, "logo": "", "chave": chave(valor)}
            canais.append(atual)
        elif chave_linha == "logo" and atual is not None:
            atual["logo"] = valor
    return [c for c in canais if c["nome"]]


def ler_logos_txt() -> dict[str, str]:
    idx = {}
    try:
        linhas = LOGOS_TXT.read_text(encoding="utf-8", errors="replace").splitlines()
    except OSError:
        return idx
    for linha in linhas:
        if not linha.strip() or linha.startswith("#"):
            continue
        p = linha.split("\t")
        if len(p) >= 2 and p[1].strip():
            idx[p[0].strip()] = p[1].strip()
    return idx


def _origem_externa(url: str) -> bool:
    url = (url or "").strip()
    return bool(re.match(r"^https?://", url, re.I)) and not url.startswith(BASE_URL)


def carregar_origens() -> dict[str, str]:
    try:
        dados = json.loads(ORIGENS.read_text(encoding="utf-8"))
        return dados if isinstance(dados, dict) else {}
    except Exception:
        return {}


def resolver_origem(canal: dict, logos_txt: dict[str, str], overrides: dict,
                    origens_prev: dict[str, str], info_anterior: dict | None):
    """Devolve (url, forcar_monograma, houve_override).

    Nunca usa uma URL ja normalizada (docs/logos/...) como origem: guarda a URL
    original em docs/logos_origens.json para poder reprocessar sem perder a fonte.
    """
    k, nome = canal["chave"], canal["nome"]
    ov = overrides.get(k)
    if ov is None:
        ov = overrides.get(nome)
    if ov is None:
        ov = overrides.get(nome.lower())
    if ov is not None:
        if isinstance(ov, str):
            if ov.strip().lower() in ("monograma", "monogram", "fallback", ""):
                return "", True, True
            return ov.strip(), False, True
        if isinstance(ov, dict):
            if ov.get("monograma") or ov.get("fallback"):
                return "", True, True
            if ov.get("url") or ov.get("origem"):
                return str(ov.get("url") or ov.get("origem")).strip(), False, True
    logo = (canal.get("logo") or "").strip()
    if _origem_externa(logo):
        return logo, False, False
    salva = (origens_prev.get(k) or "").strip()
    if _origem_externa(salva):
        return salva, False, False
    if info_anterior:
        antiga = str(info_anterior.get("origem") or "").strip()
        if _origem_externa(antiga):
            return antiga, False, False
    for c in candidatas_logos(nome):
        if logos_txt.get(c):
            return logos_txt[c].strip(), False, False
    return "", False, False


# ---------------------------------------------------------------- imagem
def baixar_imagem(url: str):
    req = urllib.request.Request(url, headers={
        **UA, "Accept": "image/*,*/*;q=0.8"})
    ultimo = None
    for tentativa in range(3):
        try:
            with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
                dados = r.read(MAX_BYTES + 1)
            if len(dados) > MAX_BYTES:
                raise ValueError("arquivo grande demais")
            if not dados:
                raise ValueError("resposta vazia")
            return dados
        except urllib.error.HTTPError as erro:
            ultimo = erro
            if erro.code not in (429, 500, 502, 503, 504):
                raise
            espera = erro.headers.get("Retry-After") if erro.headers else None
            try:
                pausa = max(1.0, min(15.0, float(espera)))
            except Exception:
                pausa = 2.0 + 2.5 * tentativa
            time.sleep(pausa)
        except Exception as erro:
            ultimo = erro
            time.sleep(1.0 + tentativa)
    raise ultimo


def parece_svg(dados: bytes, url: str) -> bool:
    inicio = dados[:2048].lstrip().lower()
    caminho = urllib.parse.urlsplit(url).path.lower()
    return (inicio.startswith(b"<svg") or b"<svg" in inicio[:512]
            or caminho.endswith(".svg") or caminho.endswith(".svgz")
            or (inicio.startswith(b"<?xml") and b"<svg" in dados[:4096].lower()))


def rasterizar_svg(dados: bytes, url: str) -> Image.Image:
    texto = dados.decode("utf-8", "replace")
    try:
        import resvg_py  # type: ignore
        saida = resvg_py.svg_to_bytes(svg_string=texto, width=1024)
        if saida:
            return Image.open(io.BytesIO(bytes(saida)))
    except Exception:
        pass
    try:
        import cairosvg  # type: ignore
        saida = cairosvg.svg2png(bytestring=dados, output_width=1024)
        if saida:
            return Image.open(io.BytesIO(saida))
    except Exception:
        pass
    # Fallback: miniatura PNG do Wikimedia Commons.
    if "upload.wikimedia.org" in url and "/thumb/" not in url:
        partes = urllib.parse.urlsplit(url)
        caminho = partes.path
        m = re.match(r"^(/wikipedia/[a-z-]+)/(.+)/([^/]+)$", caminho)
        if m and m.group(3).lower().endswith(".svg"):
            base, hashdir, nome = m.groups()
            thumb = (f"{partes.scheme}://{partes.netloc}{base}/thumb/{hashdir}/"
                     f"{nome}/960px-{nome}.png")
            try:
                return Image.open(io.BytesIO(baixar_imagem(thumb)))
            except Exception:
                pass
    raise ValueError("SVG sem rasterizador")


def abrir_imagem(dados: bytes, url: str) -> Image.Image:
    if parece_svg(dados, url):
        im = rasterizar_svg(dados, url)
    else:
        im = Image.open(io.BytesIO(dados))
    try:
        im.seek(0)
    except Exception:
        pass
    im = ImageOps.exif_transpose(im)
    if im.mode == "P" and "transparency" in im.info:
        im = im.convert("RGBA")
    else:
        im = im.convert("RGBA")
    if im.width < 8 or im.height < 8:
        raise ValueError("imagem pequena demais")
    # Trabalha num tamanho administravel; logotipos ficam nitidos ate 1024 px.
    if max(im.size) > 1024:
        im.thumbnail((1024, 1024), Image.Resampling.LANCZOS)
    return im


def _mediana(vals):
    vals = sorted(vals)
    return vals[len(vals) // 2] if vals else 0


def cor_cantos(im: Image.Image):
    """Mediana das cores dos quatro cantos (amostra pequena) e distancia entre elas."""
    w, h = im.size
    passo = max(1, min(w, h) // 160)
    tam = max(1, min(6, min(w, h) // 80))
    amostras = []
    for ox, oy in ((0, 0), (w - tam, 0), (0, h - tam), (w - tam, h - tam)):
        px = im.load()
        for y in range(oy, oy + tam, passo):
            for x in range(ox, ox + tam, passo):
                r, g, b, a = px[x, y]
                if a > 200:
                    amostras.append((r, g, b))
    if not amostras:
        return (0, 0, 0), 0
    med = tuple(_mediana([p[i] for p in amostras]) for i in range(3))
    # distancia maxima entre os cantos (pega os cantos separados, nao o ruido)
    cantos = []
    for ox, oy in ((0, 0), (w - tam, 0), (0, h - tam), (w - tam, h - tam)):
        px = im.load()
        pts = []
        for y in range(oy, oy + tam, max(1, passo * 2)):
            for x in range(ox, ox + tam, max(1, passo * 2)):
                r, g, b, a = px[x, y]
                if a > 200:
                    pts.append((r, g, b))
        if pts:
            cantos.append(tuple(_mediana([p[i] for p in pts]) for i in range(3)))
    dist = 0
    for i in range(len(cantos)):
        for j in range(i + 1, len(cantos)):
            dist = max(dist, max(abs(cantos[i][n] - cantos[j][n]) for n in range(3)))
    return med, dist


def _mascara_alpha(alpha: Image.Image) -> Image.Image:
    # Ignora alpha residual muito baixo (halos/sombras) e reforca o traco.
    lut = [0 if a < 16 else min(255, int((a - 16) * 255 / 210)) for a in range(256)]
    return alpha.point(lut)


def _branco_score(r: int, g: int, b: int) -> float:
    """0..1: o quanto o pixel e branco (quase puro, sem saturacao).

    Limiar alto de proposito: texto/detalhe branco puro vira buraco, mas
    realces coloridos claros (gradientes) continuam fazendo parte do desenho.
    """
    lo = min(r, g, b)
    hi = max(r, g, b)
    if lo <= 205 or hi - lo > 32:
        return 0.0
    s_lo = min(1.0, (lo - 205) / 25.0)
    s_sat = max(0.0, 1.0 - (hi - lo - 12) / 20.0)
    return min(1.0, s_lo * s_sat)


def _mascara_sem_branco(alpha: Image.Image, im: Image.Image) -> Image.Image:
    """Mantem o alpha, mas abre buracos nos pixels brancos (texto/detalhe interno)."""
    w, h = im.size
    px = im.load()
    ap = alpha.load()
    mask = Image.new("L", (w, h), 0)
    mp = mask.load()
    for y in range(h):
        for x in range(w):
            a = ap[x, y]
            if a <= 8:
                continue
            r, g, b, _ = px[x, y]
            wv = _branco_score(r, g, b)
            mp[x, y] = 0 if wv >= 0.99 else int(a * (1.0 - wv))
    return mask


def _mascara_fundo_branco(alpha: Image.Image, im: Image.Image) -> Image.Image:
    """Caixa branca opaca dentro de PNG transparente: tira o branco e mantem o desenho."""
    w, h = im.size
    px = im.load()
    ap = alpha.load()
    mask = Image.new("L", (w, h), 0)
    mp = mask.load()
    for y in range(h):
        for x in range(w):
            a = ap[x, y]
            if a <= 8:
                continue
            r, g, b, _ = px[x, y]
            wv = _branco_score(r, g, b)
            mp[x, y] = 0 if wv >= 0.99 else int(a * (1.0 - wv))
    return mask


def _mascara_claro_sem_fundo(im: Image.Image) -> Image.Image:
    """Fundo opaco complexo (gradiente/foto): tenta extrair o texto/desenho claro."""
    w, h = im.size
    px = im.load()
    mask = Image.new("L", (w, h), 0)
    mp = mask.load()
    for y in range(h):
        for x in range(w):
            r, g, b, a = px[x, y]
            if a <= 32:
                continue
            lo = min(r, g, b)
            hi = max(r, g, b)
            sat = hi - lo
            if lo < 145 or sat > 95:
                continue
            s_lo = min(1.0, (lo - 145) / 55.0)
            s_sat = max(0.0, 1.0 - max(0.0, sat - 45) / 50.0)
            v = int(255 * s_lo * s_sat)
            if v > 0:
                mp[x, y] = v
    return mask


def _cobertura(mask: Image.Image) -> float:
    hist = mask.histogram()
    return sum(hist[32:]) / max(1, mask.width * mask.height)


def _modular_luminancia(mask: Image.Image, im: Image.Image) -> Image.Image:
    """Usa o brilho original como nivel de alpha (branco de 62% a 100%).

    Serve para logos coloridos sem texto branco (ex.: circulo amarelo com letra
    azul, esfera metalica): o desenho continua branco, mas os tons internos
    viram cinza-claro em vez de virar um bloco branco unico.
    """
    w, h = im.size
    px = im.load()
    mp = mask.load()
    hist = [0] * 256
    for y in range(h):
        for x in range(w):
            if mp[x, y] > 128:
                r, g, b, _ = px[x, y]
                lum = int(0.299 * r + 0.587 * g + 0.114 * b)
                hist[lum] += 1
    total = sum(hist)
    if total < 50:
        return mask
    alvo_baixo, alvo_alto = total * 0.05, total * 0.95
    acc = p5 = p95 = 0
    for i, c in enumerate(hist):
        acc += c
        if p5 == 0 and acc >= alvo_baixo:
            p5 = i
        if acc >= alvo_alto:
            p95 = i
            break
    if p95 - p5 < 35:
        return mask
    faixa = max(1, p95 - p5)
    for y in range(h):
        for x in range(w):
            a = mp[x, y]
            if a <= 0:
                continue
            r, g, b, _ = px[x, y]
            lum = 0.299 * r + 0.587 * g + 0.114 * b
            t = max(0.0, min(1.0, (lum - p5) / faixa))
            mp[x, y] = max(1, int(a * (0.62 + 0.38 * t)))
    return mask


def extrair_mascara(im: Image.Image) -> Image.Image:
    """Devolve mascara L (0-255) do desenho, sem o fundo."""
    w, h = im.size
    n = w * h
    px = im.load()
    # Conta transparencia.
    passo = max(1, int((n / 40000) ** 0.5) or 1)
    total = transparentes = 0
    for y in range(0, h, passo):
        for x in range(0, w, passo):
            total += 1
            if px[x, y][3] < 240:
                transparentes += 1
    tem_alpha = transparentes / max(1, total) > 0.02

    if tem_alpha:
        alpha = _mascara_alpha(im.getchannel("A"))
        # Classifica os pixels opacos: coloridos x brancos.
        op = coloridos = brancos = 0
        for y in range(0, h, passo):
            for x in range(0, w, passo):
                r, g, b, a = px[x, y]
                if a <= 32:
                    continue
                op += 1
                lo, hi = min(r, g, b), max(r, g, b)
                if hi - lo > 45 and hi > 60:
                    coloridos += 1
                if lo > 205 and hi - lo < 40:
                    brancos += 1
        frac_color = coloridos / max(1, op)
        frac_branco = brancos / max(1, op)
        base = alpha
        cobertura = _cobertura(base)
        bb = base.point(lambda v: 255 if v > 24 else 0).getbbox()
        preenchimento_bb = 0.0
        if bb and bb[2] > bb[0] and bb[3] > bb[1]:
            preenchimento_bb = (cobertura * n) / ((bb[2] - bb[0]) * (bb[3] - bb[1]))

        # PNG transparente com uma caixa branca opaca por dentro (ex.: logo pequeno
        # sobre retangulo branco): remove o branco e fica so o desenho.
        if preenchimento_bb > 0.72 and frac_branco > 0.5 and frac_color > 0.004:
            mask = _mascara_fundo_branco(alpha, im)
            if _cobertura(mask) >= 0.0015:
                return mask
        # Logo colorido com texto/detalhe branco dentro: o branco vira buraco
        # (transparente), senao o desenho inteiro vira um bloco branco ilegivel.
        # So vale quando o branco e minoria (texto dentro de forma colorida);
        # logo de texto branco com detalhe colorido (ex.: J3NEWS, UOL) mantem o branco.
        if frac_color > 0.12 and 0.012 < frac_branco < 0.55:
            mask = _mascara_sem_branco(alpha, im)
            if _cobertura(mask) >= 0.0015 and _cobertura(mask) >= 0.12 * cobertura:
                return mask
        if cobertura < 0.0015:
            raise ValueError("mascara vazia")
        return _modular_luminancia(base, im)

    # Fundo opaco: estima a cor pelos cantos; se os cantos nao batem, e foto/fundo complexo.
    bg, dist_cantos = cor_cantos(im)
    if dist_cantos > 48:
        # Fundo complexo (gradiente/foto): tenta pegar o texto/logo claro (branco).
        mask = _mascara_claro_sem_fundo(im)
        cobertura = _cobertura(mask)
        if 0.0015 <= cobertura <= 0.62:
            return mask
        raise ValueError("fundo complexo (foto ou imagem sem fundo liso)")
    br, bgc, bb = bg
    mask = Image.new("L", (w, h), 0)
    mp = mask.load()
    baixo, alto = 16, 58
    faixa = alto - baixo
    for y in range(h):
        for x in range(w):
            r, g, b, a = px[x, y]
            d = max(abs(r - br), abs(g - bgc), abs(b - bb))
            if d <= baixo:
                v = 0
            elif d >= alto:
                v = 255
            else:
                v = int((d - baixo) * 255 / faixa)
            mp[x, y] = v
    cobertura = _cobertura(mask)
    if cobertura < 0.0015:
        raise ValueError("mascara vazia")
    if cobertura > 0.985:
        raise ValueError("fundo nao reconhecido")
    return _modular_luminancia(mask, im)


def recortar_e_padronizar(mask: Image.Image) -> Image.Image:
    bbox = mask.point(lambda v: 255 if v > 24 else 0).getbbox()
    if not bbox:
        raise ValueError("mascara vazia")
    recorte = mask.crop(bbox)
    cw, ch = recorte.size
    if cw < 2 or ch < 2:
        raise ValueError("desenho pequeno demais")
    disp_w, disp_h = LARGURA - 2 * MARGEM, ALTURA - 2 * MARGEM
    escala = min(disp_w / cw, disp_h / ch)
    nw = max(1, min(disp_w, round(cw * escala)))
    nh = max(1, min(disp_h, round(ch * escala)))
    red = recorte.resize((nw, nh), Image.Resampling.LANCZOS)
    # Realca levemente o alpha para nao sumir em telas com contraste baixo.
    red = red.point(lambda v: min(255, int(v * 1.12)))
    canvas = Image.new("RGBA", (LARGURA, ALTURA), (255, 255, 255, 0))
    branco = Image.new("RGB", (nw, nh), (255, 255, 255))
    tile = Image.merge("RGBA", (*branco.split(), red))
    canvas.paste(tile, ((LARGURA - nw) // 2, (ALTURA - nh) // 2))
    return canvas


def fonte(tam: int):
    for nome in ("DejaVuSans-Bold.ttf", "arialbd.ttf", "segoeuib.ttf"):
        try:
            return ImageFont.truetype(nome, tam)
        except Exception:
            continue
    try:
        return ImageFont.load_default(size=tam)
    except Exception:
        return ImageFont.load_default()


def iniciais(nome: str) -> str:
    s = unicodedata.normalize("NFD", nome)
    s = "".join(c for c in s if unicodedata.category(c) != "Mn")
    palavras = [p for p in re.findall(r"[A-Za-z0-9]+", s)
                if p.lower() not in STOP_MONOGRAMA and not re.fullmatch(r"\d{3,4}p", p.lower())]
    if not palavras:
        palavras = re.findall(r"[A-Za-z0-9]+", s) or [nome or "?"]
    letras = [p for p in palavras if re.search(r"[A-Za-z]", p)]
    numeros = [p for p in palavras if p.isdigit()]
    if len(letras) >= 2:
        return "".join(p[0] for p in letras[:3]).upper()[:3]
    base = letras[0].upper() if letras else re.sub(r"[^A-Za-z0-9]", "", palavras[0]).upper()
    if len(base) <= 3 and not numeros:
        return base or "?"
    if numeros:
        # "Sport TV 3" -> S3, "DAZN 2" -> D2
        return (base[:1] + numeros[-1][-1])[:3]
    return base[:2] if base else "?"


def monograma(nome: str) -> Image.Image:
    texto = iniciais(nome)
    tam_caixa, raio = 212, 38
    x0 = (LARGURA - tam_caixa) // 2
    y0 = (ALTURA - tam_caixa) // 2
    mask = Image.new("L", (LARGURA, ALTURA), 0)
    d = ImageDraw.Draw(mask)
    d.rounded_rectangle((x0, y0, x0 + tam_caixa, y0 + tam_caixa), radius=raio, fill=255)
    tam_fonte = 150
    while tam_fonte > 24:
        f = fonte(tam_fonte)
        bb = d.textbbox((0, 0), texto, font=f)
        tw, th = bb[2] - bb[0], bb[3] - bb[1]
        if tw <= tam_caixa - 52 and th <= tam_caixa - 48:
            break
        tam_fonte -= 6
    # Recorta as letras (alpha 0) dentro do selo branco.
    d.text((LARGURA / 2 - tw / 2 - bb[0], ALTURA / 2 - th / 2 - bb[1]), texto, font=f, fill=0)
    canvas = Image.new("RGBA", (LARGURA, ALTURA), (255, 255, 255, 0))
    branco = Image.new("RGB", (LARGURA, ALTURA), (255, 255, 255))
    canvas.paste(Image.merge("RGBA", (*branco.split(), mask)), (0, 0))
    return canvas


def png_bytes(im: Image.Image) -> bytes:
    buf = io.BytesIO()
    im.save(buf, "PNG", optimize=True)
    return buf.getvalue()


# ---------------------------------------------------------------- processamento
def processar(canal: dict, url: str, forcar_mono: bool, origem_anterior: dict | None,
              forcar: bool, processados: dict):
    """Devolve (info_manifesto, bytes_png_ou_None)."""
    k = canal["chave"]
    if not url or forcar_mono:
        chave_cache = "monograma:" + k
        if not forcar and origem_anterior and origem_anterior.get("origem") == chave_cache \
                and origem_anterior.get("status") == "monograma" and origem_anterior.get("versao") == VERSAO_RENDER:
            arq = SAIDA / origem_anterior.get("arquivo", "")
            if arq.exists():
                return origem_anterior, None
        dados = png_bytes(monograma(canal["nome"]))
        return {"status": "monograma", "origem": chave_cache, "motivo": "sem logo" if not forcar_mono else "override",
                "_dados": dados}, dados

    # Cache por URL: varios canais repetem o mesmo logo.
    if url in processados:
        base = processados[url]
        if base.get("erro"):
            # Reaproveita o fallback do mesmo logo.
            if origem_anterior and origem_anterior.get("arquivo") and (SAIDA / origem_anterior["arquivo"]).exists() \
                    and origem_anterior.get("versao") == VERSAO_RENDER:
                return origem_anterior, None
            dados = png_bytes(monograma(canal["nome"]))
            return {"status": "monograma", "origem": "monograma:" + k, "motivo": base["motivo"],
                    "_dados": dados}, dados
        return {"status": "ok", "origem": url, "_dados": base["dados"]}, base["dados"]

    if not forcar and origem_anterior and origem_anterior.get("origem") == url \
            and origem_anterior.get("status") == "ok" and origem_anterior.get("versao") == VERSAO_RENDER:
        arq = SAIDA / origem_anterior.get("arquivo", "")
        if arq.exists():
            dados_antigos = arq.read_bytes()
            processados[url] = {"dados": dados_antigos}
            info = dict(origem_anterior)
            info["_dados"] = dados_antigos
            return info, dados_antigos

    try:
        bruto = baixar_imagem(url)
        im = abrir_imagem(bruto, url)
        mask = extrair_mascara(im)
        saida = recortar_e_padronizar(mask)
        dados = png_bytes(saida)
        processados[url] = {"dados": dados}
        return {"status": "ok", "origem": url, "_dados": dados}, dados
    except Exception as erro:
        motivo = str(erro)[:120] or erro.__class__.__name__
        processados[url] = {"erro": True, "motivo": motivo}
        # Se ja existia um logo normalizado bom para este canal, mantem em vez de trocar por monograma.
        if not forcar and origem_anterior and origem_anterior.get("status") == "ok" \
                and origem_anterior.get("arquivo") and (SAIDA / origem_anterior["arquivo"]).exists() \
                and origem_anterior.get("versao") == VERSAO_RENDER:
            antigo = dict(origem_anterior)
            antigo["aviso"] = motivo
            return antigo, None
        dados = png_bytes(monograma(canal["nome"]))
        return {"status": "monograma", "origem": "monograma:" + k, "motivo": motivo,
                "_dados": dados}, dados


# ---------------------------------------------------------------- listas
def aplicar_catalogo(mapa: dict[str, dict]) -> bool:
    texto = CATALOGO.read_text(encoding="utf-8", errors="replace")
    linhas = texto.splitlines()
    saida, atual, alterado = [], None, False
    inseriu_logo = False

    def fechar():
        nonlocal inseriu_logo, atual
        if atual is None:
            return
        info = mapa.get(atual)
        if info and info.get("url") and not inseriu_logo:
            # Sem logo anterior: insere depois de canal/categoria.
            pos = 1 if len(saida) >= 1 and saida[-1].startswith("canal: ") else len(saida)
            for i in range(len(saida) - 1, -1, -1):
                if saida[i].startswith("canal: ") or saida[i].startswith("categoria: "):
                    pos = i + 1
                    break
                if not saida[i].strip():
                    pos = i
                    break
            saida.insert(pos, f"logo: {info['url']}")
            alterado = True
        inseriu_logo = False
        atual = None

    for linha in linhas:
        low = linha.strip().lower()
        if low.startswith("canal:"):
            fechar()
            atual = chave(linha.split(":", 1)[1])
            saida.append(linha)
            continue
        if atual and low.startswith("logo:"):
            info = mapa.get(atual)
            if info and info.get("url"):
                nova = f"logo: {info['url']}"
                if nova != linha:
                    alterado = True
                saida.append(nova)
                inseriu_logo = True
            else:
                saida.append(linha)
                inseriu_logo = True
            continue
        if not linha.strip():
            fechar()
        saida.append(linha)
    fechar()
    if alterado:
        CATALOGO.write_text("\n".join(saida).rstrip() + "\n", encoding="utf-8", newline="\n")
    return alterado


def aplicar_playlist(mapa: dict[str, dict]) -> bool:
    if not PLAYLIST.exists():
        return False
    texto = PLAYLIST.read_text(encoding="utf-8", errors="replace")
    alterado = False
    saida = []
    for linha in texto.splitlines():
        if linha.startswith("#EXTINF"):
            m_nome = re.search(r'tvg-name="([^"]*)"', linha)
            nome = m_nome.group(1) if m_nome else linha.rsplit(",", 1)[-1]
            info = mapa.get(chave(nome))
            if info and info.get("url"):
                url = info["url"]
                if 'tvg-logo="' in linha:
                    nova = re.sub(r'tvg-logo="[^"]*"', f'tvg-logo="{url}"', linha, count=1)
                else:
                    nova = linha.replace("#EXTINF:-1", f'#EXTINF:-1 tvg-logo="{url}"', 1)
                if nova != linha:
                    alterado = True
                linha = nova
        saida.append(linha)
    if alterado:
        PLAYLIST.write_text("\n".join(saida).rstrip() + "\n", encoding="utf-8", newline="\n")
    return alterado


# ---------------------------------------------------------------- contato
def gerar_contato(manifesto: dict) -> int:
    CONTATO.mkdir(parents=True, exist_ok=True)
    for antigo in CONTATO.glob("contato-*.png"):
        try:
            antigo.unlink()
        except OSError:
            pass
    itens = sorted(manifesto["canais"].items(), key=lambda kv: kv[1].get("canal", "").lower())
    cols, linhas, cw, ch = 6, 5, 220, 156
    por_pagina = cols * linhas
    paginas = 0
    for ini in range(0, len(itens), por_pagina):
        pagina = itens[ini:ini + por_pagina]
        pagina_n = ini // por_pagina + 1
        im = Image.new("RGB", (cols * cw, linhas * ch), (10, 18, 38))
        d = ImageDraw.Draw(im)
        f = fonte(13)
        for i, (_, info) in enumerate(pagina):
            col, row = i % cols, i // cols
            x, y = col * cw, row * ch
            arq = SAIDA / info.get("arquivo", "")
            if arq.exists():
                try:
                    logo = Image.open(arq).convert("RGBA")
                    logo.thumbnail((cw - 30, 110), Image.Resampling.LANCZOS)
                    im.paste(logo, (x + (cw - logo.width) // 2, y + 8), logo)
                except Exception:
                    pass
            nome = info.get("canal", "")
            if len(nome) > 26:
                nome = nome[:25] + "…"
            try:
                tw = d.textlength(nome, font=f)
            except Exception:
                tw = len(nome) * 7
            d.text((x + max(4, (cw - tw) // 2), y + 126), nome, font=f, fill=(185, 198, 230))
            if info.get("status") != "ok":
                d.text((x + 6, y + 6), "M" if info.get("status") == "monograma" else "!", font=f, fill=(255, 190, 90))
        destino = CONTATO / f"contato-{pagina_n:02d}.png"
        im.save(destino, "PNG", optimize=True)
        paginas += 1
    return paginas


# ---------------------------------------------------------------- principal
def main():
    forcar = "--forcar" in sys.argv
    SAIDA.mkdir(parents=True, exist_ok=True)
    CONTATO.mkdir(parents=True, exist_ok=True)

    anterior = {}
    gerado_anterior = ""
    try:
        _man_ant = json.loads(MANIFESTO.read_text(encoding="utf-8"))
        anterior = _man_ant.get("canais", {})
        gerado_anterior = _man_ant.get("gerado_em", "")
    except Exception:
        anterior = {}

    canais = ler_catalogo()
    if not canais:
        raise SystemExit("catalogo.txt vazio ou sem canais")
    logos_txt = ler_logos_txt()
    overrides = ler_override()
    origens_prev = carregar_origens()

    # Fonte de cada canal.
    jobs = []
    for c in canais:
        url, forcar_mono, _ = resolver_origem(c, logos_txt, overrides, origens_prev,
                                              anterior.get(c["chave"]))
        jobs.append((c, url, forcar_mono))

    print(f"Normalizando {len(jobs)} canais...", flush=True)
    resultados = {}
    processados: dict = {}
    erros = []
    with ThreadPoolExecutor(max_workers=WORKERS) as pool:
        futuros = {}
        for c, url, forcar_mono in jobs:
            fut = pool.submit(processar, c, url, forcar_mono, anterior.get(c["chave"]), forcar, processados)
            futuros[fut] = (c, url)
        for fut in futuros:
            c, url = futuros[fut]
            try:
                info, dados = fut.result()
                info = dict(info)
                dados_tmp = info.pop("_dados", None)
                info["canal"] = c["nome"]
                info["chave"] = c["chave"]
                info["slug"] = slug(c["nome"], c["chave"])
                info["versao"] = VERSAO_RENDER
                if dados is not None or dados_tmp is not None:
                    conteudo = dados if dados is not None else dados_tmp
                    h = hashlib.sha1(conteudo).hexdigest()[:8]
                    nome_arq = f"{info['slug']}-{h}.png"
                    (SAIDA / nome_arq).write_bytes(conteudo)
                    info["arquivo"] = nome_arq
                    info["hash"] = h
                info["url"] = BASE_URL + info["arquivo"]
                ant = anterior.get(c["chave"])
                if ant and ant.get("arquivo") == info["arquivo"] and ant.get("atualizado_em"):
                    info["atualizado_em"] = ant["atualizado_em"]
                else:
                    info.setdefault("atualizado_em", agora_iso())
                info.pop("aviso", None)
                resultados[c["chave"]] = info
            except Exception as erro:
                erros.append((c["nome"], str(erro)))
                print(f"  erro em {c['nome']}: {erro}", flush=True)

    # Canais que falharam inteiramente (nao deve acontecer): monograma.
    for c, _, _ in jobs:
        if c["chave"] in resultados:
            continue
        info = dict(anterior.get(c["chave"], {})) if anterior.get(c["chave"], {}).get("arquivo") \
            and (SAIDA / anterior[c["chave"]]["arquivo"]).exists() else None
        if not info:
            dados = png_bytes(monograma(c["nome"]))
            h = hashlib.sha1(dados).hexdigest()[:8]
            s = slug(c["nome"], c["chave"])
            nome_arq = f"{s}-{h}.png"
            (SAIDA / nome_arq).write_bytes(dados)
            info = {"status": "monograma", "origem": "monograma:" + c["chave"], "motivo": "erro interno",
                    "arquivo": nome_arq, "hash": h}
        info.update({"canal": c["nome"], "chave": c["chave"], "slug": slug(c["nome"], c["chave"]),
                     "versao": VERSAO_RENDER, "url": BASE_URL + info["arquivo"]})
        info.setdefault("atualizado_em", agora_iso())
        resultados[c["chave"]] = info

    # Trava de seguranca: se quase todos falharem de uma vez (rede/rate limit),
    # nao troca os logos bons ja publicados por uma lista de monogramas.
    ok_antes = sum(1 for i in (anterior or {}).values() if i.get("status") == "ok")
    ok_agora = sum(1 for i in resultados.values() if i.get("status") == "ok")
    if ok_antes >= 30 and ok_agora < ok_antes * 0.4:
        raise SystemExit(
            f"normalizar_logos: so {ok_agora} logos ok (antes {ok_antes}); "
            "mantendo manifest, catalogo e playlist anteriores")

    # Limpa arquivos antigos nao referenciados.
    usados = {info["arquivo"] for info in resultados.values() if info.get("arquivo")}
    for arq in SAIDA.glob("*.png"):
        if arq.name not in usados:
            try:
                arq.unlink()
            except OSError:
                pass

    def _assinatura(canais_dict):
        return [(k, v.get("arquivo"), v.get("status"), v.get("origem"), v.get("versao"))
                for k, v in sorted(canais_dict.items())]

    mudou_logos = _assinatura(anterior) != _assinatura(resultados)
    manifesto = {
        "gerado_em": agora_iso() if (mudou_logos or not gerado_anterior) else gerado_anterior,
        "versao_render": VERSAO_RENDER,
        "base_url": BASE_URL,
        "total": len(resultados),
        "ok": sum(1 for i in resultados.values() if i.get("status") == "ok"),
        "monogramas": sum(1 for i in resultados.values() if i.get("status") == "monograma"),
        "canais": dict(sorted(resultados.items())),
    }
    paginas = gerar_contato(manifesto)
    manifesto["contato_paginas"] = paginas
    MANIFESTO.write_text(json.dumps(manifesto, ensure_ascii=False, indent=1) + "\n", encoding="utf-8",
                         newline="\n")

    # Guarda a URL original de cada canal (inclusive as que falharam agora) para
    # as proximas execucoes nao perderem a fonte quando o catalogo ja usa a URL normalizada.
    origens = {}
    for c, url, _ in jobs:
        if _origem_externa(url):
            origens[c["chave"]] = url
    ORIGENS.write_text(json.dumps(origens, ensure_ascii=False, indent=1, sort_keys=True) + "\n",
                       encoding="utf-8", newline="\n")

    mudou_cat = aplicar_catalogo(resultados)
    mudou_pl = aplicar_playlist(resultados)
    mostrar = [(k, v) for k, v in resultados.items() if v.get("status") != "ok" or v.get("motivo")]
    if mostrar:
        print(f"Nao normalizados como logo (viraram monograma/aviso): {len(mostrar)}")
        for k, v in mostrar[:60]:
            print(f"  - {v.get('canal')}: {v.get('motivo') or v.get('status')}")
        if len(mostrar) > 60:
            print(f"  ... e mais {len(mostrar) - 60}")
    print(f"docs/logos: {manifesto['ok']} logos + {manifesto['monogramas']} monogramas "
          f"({len(resultados)} canais), {paginas} folhas de contato")
    print(f"catalogo.txt={'atualizado' if mudou_cat else 'igual'}, "
          f"docs/playlist.m3u={'atualizado' if mudou_pl else 'igual'}")
    if erros:
        print(f"Erros internos: {len(erros)}", file=sys.stderr)


if __name__ == "__main__":
    main()
