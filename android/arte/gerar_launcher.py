"""Gera as imagens do launcher: cartao do YouTube e icones dos botoes rapidos.

Uso: python arte/gerar_launcher.py   (a partir da pasta iptv_tv)
Grava em launcher/src/main/res/drawable-nodpi/.
"""
import math
import os

from PIL import Image, ImageDraw, ImageFont

S = 8
BRANCO = (255, 255, 255, 255)
raiz = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
pasta = os.path.join(raiz, "launcher", "src", "main", "res", "drawable-nodpi")
os.makedirs(pasta, exist_ok=True)


def fonte(px):
    for nome in ("seguisb.ttf", "segoeui.ttf", "arial.ttf"):
        try:
            return ImageFont.truetype(os.path.join(os.environ.get("WINDIR", "C:/Windows"), "Fonts", nome), px)
        except OSError:
            pass
    return ImageFont.load_default()


def salvar(im, nome, tam):
    im.resize(tam, Image.LANCZOS).save(os.path.join(pasta, nome), optimize=True)
    print(nome)


# ---------- Cartao do YouTube (16:9) ----------
w, h = 640, 360
W, H = w * S, h * S
im = Image.new("RGB", (W, H))
px = im.load()
for y in range(0, H, S):
    for x in range(0, W, S):
        t = (x / W + y / H) / 2
        c = (int(230 - 90 * t), int(33 - 20 * t), int(23 - 15 * t))
        for dy in range(S):
            for dx in range(S):
                px[x + dx, y + dy] = c
d = ImageDraw.Draw(im)
cx, cy, r = W / 2, H * 0.40, H * 0.20
d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(255, 255, 255))
p = r * 0.9
d.polygon([(cx - p * 0.38, cy - p / 2), (cx - p * 0.38, cy + p / 2), (cx + p * 0.55, cy)], fill=(220, 30, 22))
d.text((cx, H * 0.78), "YouTube", font=fonte(int(H * 0.17)), fill=(255, 255, 255), anchor="mm")
salvar(im, "card_youtube.png", (w, h))


# ---------- Icones dos botoes (brancos, fundo transparente) ----------
L = 96 * S
esp = int(L * 0.085)


def novo():
    i = Image.new("RGBA", (L, L), (0, 0, 0, 0))
    return i, ImageDraw.Draw(i)


def wifi(cortado):
    i, d = novo()
    cx, cy = L / 2, L * 0.80
    for k, raio in enumerate((L * 0.62, L * 0.43, L * 0.24)):
        d.arc([cx - raio, cy - raio, cx + raio, cy + raio], 225, 315, fill=BRANCO, width=esp)
    d.ellipse([cx - esp, cy - esp * 1.6, cx + esp, cy + esp * 0.4], fill=BRANCO)
    if cortado:
        d.line([L * 0.15, L * 0.15, L * 0.85, L * 0.85], fill=BRANCO, width=esp)
    return i


def engrenagem():
    i, d = novo()
    cx = cy = L / 2
    ro, ri = L * 0.40, L * 0.30
    pts = []
    dentes = 8
    for k in range(dentes * 4):
        a = 2 * math.pi * k / (dentes * 4)
        raio = ro if (k % 4) in (1, 2) else ri
        pts.append((cx + raio * math.cos(a), cy + raio * math.sin(a)))
    d.polygon(pts, fill=BRANCO)
    furo = L * 0.13
    d.ellipse([cx - furo, cy - furo, cx + furo, cy + furo], fill=(0, 0, 0, 0))
    return i


def raio():
    i, d = novo()
    d.polygon([(L * 0.58, L * 0.08), (L * 0.22, L * 0.56), (L * 0.47, L * 0.56),
               (L * 0.40, L * 0.92), (L * 0.78, L * 0.42), (L * 0.53, L * 0.42)], fill=BRANCO)
    return i


# ---------- Fundo: luzes desfocadas (bokeh), escuro para o texto ler bem ----------
import random

from PIL import ImageFilter

random.seed(7)
FW, FH = 1280, 720
import numpy as np

# Tudo em ponto flutuante e só arredondado no fim: desfocar e misturar em 8 bits
# deixava só ~36 tons nas áreas escuras, e a TV realçava os degraus como ruído.
yy, xx = np.mgrid[0:FH, 0:FW].astype(np.float64)

def disco(x, y, r):
    return ((xx - x) ** 2 + (yy - y) ** 2 <= r * r).astype(np.float64)

def desfocar(img, sigma):
    # Gaussiano via FFT com borda espelhada (sem escurecer os cantos).
    pad = int(sigma * 3)
    a = np.pad(img, ((pad, pad), (pad, pad)), mode="reflect")
    h, w = a.shape
    fy = np.fft.fftfreq(h)[:, None]
    fx = np.fft.rfftfreq(w)[None, :]
    g = np.exp(-2 * (np.pi * sigma) ** 2 * (fx ** 2 + fy ** 2))
    return np.fft.irfft2(np.fft.rfft2(a) * g, s=a.shape)[pad:-pad, pad:-pad]

luz = np.zeros((FH, FW, 3))
manchas = [
    ((1050, 140), 420, (120, 82, 22)),   # dourado, canto superior direito
    ((180, 640), 380, (14, 58, 66)),     # petroleo, canto inferior esquerdo
    ((760, 560), 260, (70, 44, 14)),
    ((380, 120), 220, (22, 34, 60)),
]
for _ in range(26):  # bolinhas de luz pequenas, como lentes fora de foco
    x, y, r = random.randint(0, FW), random.randint(0, FH), random.randint(14, 46)
    manchas.append(((x, y), r, random.choice([(150, 110, 40), (40, 90, 100), (90, 80, 70)])))
for (x, y), r, cor in manchas:  # desenhadas por cima, como no ImageDraw
    m = disco(x, y, r)[..., None]
    luz = luz * (1 - m) + m * np.array(cor, dtype=np.float64)
for c in range(3):
    luz[..., c] = desfocar(luz[..., c], 90 / 2)  # raio 90 do PIL ~ sigma 45

base = np.array((6, 7, 10), dtype=np.float64)
fundo = base * 0.55 + luz * 0.45
# vinheta: escurece as bordas e a faixa do texto a esquerda
vin = desfocar(((((xx - FW / 2) / (FW / 2 + 300)) ** 2 + ((yy - FH / 2) / (FH / 2 + 250)) ** 2) <= 1)
               .astype(np.float64), 160 / 2)[..., None]
fundo = fundo * vin + np.array((4, 4, 6), dtype=np.float64) * (1 - vin)

# Dither triangular de 1 tom: some com os degraus sem granulado visível.
rng = np.random.default_rng(7)
fundo = fundo + (rng.random(fundo.shape) - rng.random(fundo.shape))
fundo = Image.fromarray(np.clip(np.rint(fundo), 0, 255).astype(np.uint8), "RGB")
antigo = os.path.join(pasta, "fundo.jpg")
if os.path.exists(antigo):
    os.remove(antigo)
fundo.save(os.path.join(pasta, "fundo.png"), optimize=True)
print("fundo.png")

salvar(wifi(False), "ic_wifi.png", (96, 96))
salvar(wifi(True), "ic_wifi_off.png", (96, 96))
salvar(engrenagem(), "ic_ajustes.png", (96, 96))
salvar(raio(), "ic_memoria.png", (96, 96))
