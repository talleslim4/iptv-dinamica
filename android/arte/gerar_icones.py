"""Gera o icone e o banner minimalistas do Canais TV (dourado sobre escuro).

Uso: python arte/gerar_icones.py   (a partir da pasta iptv_tv)
Grava app/src/main/res/mipmap-*/ic_launcher.png e drawable-nodpi/banner.png (640x360, sem escala).
"""
import os

from PIL import Image, ImageDraw, ImageFont

OURO = (232, 179, 58)
FUNDO_A = (26, 22, 14)
FUNDO_B = (8, 9, 12)
S = 8  # superamostragem para bordas suaves

raiz = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
res = os.path.join(raiz, "app", "src", "main", "res")


def degrade(w, h):
    im = Image.new("RGB", (w, h))
    px = im.load()
    for y in range(h):
        for x in range(w):
            t = (x / w + y / h) / 2
            px[x, y] = tuple(int(a + (b - a) * t) for a, b in zip(FUNDO_A, FUNDO_B))
    return im


def simbolo(d, cx, cy, tam):
    """Tela de contorno fino com um play no meio, centrada em (cx, cy), largura tam."""
    w, h = tam, tam * 0.66
    esp = max(2, int(tam * 0.055))
    caixa = [cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2]
    d.rounded_rectangle(caixa, radius=tam * 0.12, outline=OURO, width=esp)
    # pezinho da tela
    d.rounded_rectangle([cx - w * 0.18, cy + h / 2 + esp * 1.6, cx + w * 0.18, cy + h / 2 + esp * 2.6],
                        radius=esp, fill=OURO)
    p = h * 0.36
    d.polygon([(cx - p * 0.42, cy - p / 2), (cx - p * 0.42, cy + p / 2), (cx + p * 0.58, cy)], fill=OURO)


def icone(lado):
    L = lado * S
    base = degrade(64, 64).resize((L, L), Image.BILINEAR)
    mascara = Image.new("L", (L, L), 0)
    ImageDraw.Draw(mascara).rounded_rectangle([0, 0, L - 1, L - 1], radius=L * 0.22, fill=255)
    im = Image.new("RGBA", (L, L), (0, 0, 0, 0))
    im.paste(base, (0, 0), mascara)
    simbolo(ImageDraw.Draw(im), L / 2, L * 0.46, L * 0.58)
    return im.resize((lado, lado), Image.LANCZOS)


def banner(w, h):
    W, H = w * S, h * S
    im = degrade(64, 36).resize((W, H), Image.BILINEAR)
    d = ImageDraw.Draw(im)
    simbolo(d, W * 0.25, H * 0.47, H * 0.46)
    fonte = None
    for nome in ("seguisb.ttf", "segoeui.ttf", "arial.ttf"):
        try:
            fonte = ImageFont.truetype(os.path.join(os.environ.get("WINDIR", "C:/Windows"), "Fonts", nome),
                                       int(H * 0.2))
            break
        except OSError:
            continue
    d.text((W * 0.44, H * 0.5), "Canais TV", font=fonte, fill=(245, 245, 245), anchor="lm")
    return im.resize((w, h), Image.LANCZOS)


for pasta, lado in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
    destino = os.path.join(res, "mipmap-" + pasta, "ic_launcher.png")
    icone(lado).save(destino, optimize=True)
    print(destino)

antigo = os.path.join(res, "drawable-xhdpi", "banner.png")
if os.path.exists(antigo):
    os.remove(antigo)  # em drawable-xhdpi o Android reduzia e esticava (borrado na TV de 160 dpi)
os.makedirs(os.path.join(res, "drawable-nodpi"), exist_ok=True)
destino = os.path.join(res, "drawable-nodpi", "banner.png")
banner(640, 360).save(destino, optimize=True)
print(destino)
