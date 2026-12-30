#!/usr/bin/env python3
"""Mantém docs/fontes.json com endereços que respondem agora.

1. Lê as páginas de fontes (ex.: https://iptvopen.pages.dev/) e pega os sites
   *.pages.dev de canais e de filmes que elas citam (quando o Saimo muda de
   domínio, a página passa a citar o novo).
2. Testa cada candidato: site de canais precisa servir catalogo.txt com
   "canal:"; site de filmes precisa servir indice.txt com "base:".
3. Reordena: os que responderam primeiro (o atual na frente, para não ficar
   trocando à toa), os que falharam no fim. Nada é apagado: um site fora hoje
   pode voltar amanhã.

Os apps e o gerar_*.py usam o primeiro endereço de cada lista.
"""
import json
import re
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.parse import urlsplit
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parent
ARQUIVO = ROOT / "docs" / "fontes.json"
UA = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 Chrome/120 Safari/537.36"
PAGES = re.compile(r"https://[a-z0-9-]+\.pages\.dev/?", re.I)


def baixar(url, limite=400_000):
    req = Request(url, headers={"User-Agent": UA, "Accept": "*/*"})
    with urlopen(req, timeout=20) as r:
        return r.read(limite).decode("utf-8", "replace")


def responde(base, tipo):
    arquivo, marca = ("catalogo.txt", "canal:") if tipo == "canais" else ("indice.txt", "base:")
    try:
        return marca in baixar(base.rstrip("/") + "/" + arquivo, 200_000)
    except Exception:
        return False


def tipo_do_site(url):
    host = url.lower()
    if "canais" in host or "canal" in host:
        return "canais"
    if "filmes" in host or "series" in host or "vod" in host:
        return "filmes"
    return None


def _link_vivo(url):
    """Testa um stream de verdade (sem baixar o vídeo) para saber se a lista vale a pena."""
    try:
        req = Request(url, headers={"User-Agent": UA, "Accept": "*/*", "Range": "bytes=0-2047"})
        with urlopen(req, timeout=4) as r:
            if r.status not in (200, 206):
                return False
            tipo = (r.headers.get("Content-Type") or "").lower()
            if "text/html" in tipo or "application/json" in tipo:
                return False
            return bool(r.read(2048))
    except Exception:
        return False


def lista_extra_viva(url):
    """Lista extra (M3U ou catálogo) só fica se alguns links dela ainda respondem.

    Pega uma amostra espalhada (até 8 URLs) para não gastar tempo testando listas enormes.
    Lista com todos os links mortos (ex.: conta Xtream expirada) sai de docs/fontes.json
    sozinha e os workflows de catálogo param de baixá-la.
    """
    try:
        texto = baixar(url, 2_000_000)
    except Exception as erro:
        print(f"lista extra {url}: não baixou ({erro})")
        return False
    links = []
    for bruta in texto.splitlines():
        linha = bruta.strip()
        if not linha or linha.startswith("#"):
            continue
        if linha.lower().startswith("fonte:"):
            linha = linha[6:].strip()
        if linha.startswith(("http://", "https://")) and linha not in links:
            links.append(linha)
    if not links:
        print(f"lista extra {url}: sem links")
        return False
    passo = max(1, len(links) // 8)
    amostra = links[::passo][:8]
    with ThreadPoolExecutor(max_workers=len(amostra)) as pool:
        respostas = list(pool.map(_link_vivo, amostra))
    vivos = sum(1 for x in respostas if x)
    print(f"lista extra {url}: {vivos}/{len(amostra)} links vivos")
    return vivos > 0


def main():
    fontes = json.loads(ARQUIVO.read_text(encoding="utf-8"))
    for pagina in fontes.get("paginas_de_fontes", []):
        try:
            html = baixar(pagina)
        except Exception as erro:
            print(f"página {pagina}: falhou ({erro})")
            continue
        for url in sorted(set(PAGES.findall(html))):
            url = url.rstrip("/") + "/"
            tipo = tipo_do_site(url)
            if tipo and url not in fontes[tipo]:
                print(f"novo candidato de {tipo}: {url}")
                fontes[tipo].append(url)
    for tipo in ("canais", "filmes"):
        vivos = [u for u in fontes[tipo] if responde(u, tipo)]
        mortos = [u for u in fontes[tipo] if u not in vivos]
        print(f"{tipo}: no ar {vivos}, fora {mortos}")
        if vivos:
            fontes[tipo] = vivos + mortos
    extras = fontes.get("listas_extras", [])
    if extras:
        with ThreadPoolExecutor(max_workers=4) as pool:
            vivas = list(pool.map(lista_extra_viva, extras))
        mantidas = [u for u, v in zip(extras, vivas) if v]
        retiradas = [u for u, v in zip(extras, vivas) if not v]
        if retiradas:
            print(f"listas extras retiradas (sem link vivo): {retiradas}")
        fontes["listas_extras"] = mantidas
    ARQUIVO.write_text(json.dumps(fontes, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
