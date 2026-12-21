"""Agregador de fontes extras para os canais ao vivo.

Junta listas públicas e abertas (listas.json) e dá a cada canal nosso **fontes
adicionais**, para quando a fonte principal cai o app trocar sozinho. A nossa
``docs/playlist.m3u`` NÃO é tocada: a saída é um arquivo à parte, ``saida/extras.txt``,
que o app lê por cima da playlist.

Regras (ver docs/AGREGADOR-HANDOFF.md):
- Casa canal pela MESMA chave do guia (candidatas() de gerar_guia.py).
- Descarta qualquer link com login (get.php, username/password, caminho Xtream): é
  conta de terceiro vazada. Pastebin e afins nem entram em listas.json.
- Canal externo que não casa com nenhum nosso entra como "descoberto".

Formato de saida/extras.txt::

    # gerado-em <iso>  nossos <N>  descobertos <M>
    =<chave1> <chave2> ...          (todas as chaves do nosso canal)
    +<url><TAB><fonte_id><TAB><confianca>
    +<url><TAB><fonte_id><TAB><confianca>
    *<nome><TAB><logo><TAB><categoria>   (canal descoberto, fora da nossa lista)
    +<url><TAB><fonte_id><TAB><confianca>

O app indexa cada ``=``-chave -> lista de URLs; para um canal seu, tenta as suas
candidatas() na ordem e usa o primeiro grupo que achar (igual ao Guia.java).
"""

from __future__ import annotations

import json
import os
import re
import sys
import time
import urllib.request

from gerar_guia import candidatas

PLAYLIST = "docs/playlist.m3u"
CADASTRO = "listas.json"

# Link que carrega login de servidor (quase sempre pago e de terceiro): fora.
PROIBIDO = re.compile(
    r"get\.php|player_api\.php|panel_api\.php|username=|password=|/live/[^/]+/[^/]+/\d+\.|"
    r"^https?://[^/]+/[^/]+/[^/]+/\d+\.(?:ts|m3u8)(?:\?|$)",
    re.IGNORECASE,
)
ATTR = re.compile(r'([A-Za-z-]+)="([^"]*)"')
NOME_FINAL = re.compile(r",([^,]*)$")

# Canais FAST (oficiais, CDN própria, mais estáveis): host do stream ou marca no logo.
# jmp2.uk é o redirecionador oficial do Pluto/Samsung/Plex usado pelo iptv-org.
FAST = re.compile(r"jmp2\.uk|pluto\.tv|plutotv|samsungtvplus|samsung-|plex\.tv|/plex/", re.IGNORECASE)


def eh_fast(url: str, logo: str) -> bool:
    return bool(FAST.search(url) or FAST.search(logo or ""))


def baixar(url: str) -> str:
    pedido = urllib.request.Request(url, headers={"User-Agent": "iptv-dinamica/1.0"})
    for tentativa in range(3):
        try:
            with urllib.request.urlopen(pedido, timeout=120) as r:
                return r.read().decode("utf-8", "replace")
        except Exception as erro:  # noqa: BLE001 - rede instável: tenta de novo
            print(f"  {url}: {erro} (tentativa {tentativa + 1})", file=sys.stderr)
            time.sleep(5)
    return ""


def link_ok(url: str) -> bool:
    url = url.strip()
    if not url.lower().startswith(("http://", "https://")):
        return False
    return not PROIBIDO.search(url)


def ler_m3u(texto: str):
    """Gera (nome, logo, url) de cada entrada de uma playlist M3U."""
    nome = logo = ""
    for bruta in texto.splitlines():
        l = bruta.strip()
        if l.startswith("#EXTINF:"):
            nome, logo = "", ""
            attrs = dict(ATTR.findall(l))
            logo = attrs.get("tvg-logo", "")
            m = NOME_FINAL.search(l)
            if m and m.group(1).strip():
                nome = m.group(1).strip()
            elif attrs.get("tvg-name"):
                nome = attrs["tvg-name"]
        elif l and not l.startswith("#") and nome:
            yield nome, logo, l
            nome = logo = ""


def chaves_do(nome: str):
    return [k for k in candidatas(nome) if k]


def carregar_nossos():
    """chave -> lista de todas as chaves do nosso canal (para emitir os apelidos)."""
    por_chave = {}
    texto = open(PLAYLIST, encoding="utf-8", errors="replace").read()
    for nome, _logo, _url in ler_m3u(texto):
        ks = chaves_do(nome)
        if not ks:
            continue
        for k in ks:
            por_chave.setdefault(k, ks)  # primeiro canal com essa chave vence
    return por_chave


def main() -> int:
    saida_dir = sys.argv[1] if len(sys.argv) > 1 else "saida"
    os.makedirs(saida_dir, exist_ok=True)

    cfg = json.load(open(CADASTRO, encoding="utf-8"))
    teto = int(cfg.get("max_extras_por_canal", 8))
    bonus_fast = int(cfg.get("bonus_fast", 25))
    nossos = carregar_nossos()
    print(f"nossos canais: {len(nossos)} chaves")

    # chave-do-nosso-canal -> {url: (fonte_id, confianca)}
    extras: dict[str, dict] = {}
    aliases: dict[str, list] = {}
    # nome-descoberto -> {"logo","cat","urls":{url:(fonte,conf)}}
    descobertos: dict[str, dict] = {}
    vistos_global = set()

    for fonte in cfg.get("fontes", []):
        if fonte.get("tipo") != "canais" or fonte.get("estado") == "suspensa":
            continue
        so_quarentena = fonte.get("estado") == "quarentena"
        texto = baixar(fonte["url"])
        if not texto:
            continue
        conf_base = int(fonte.get("confianca", 50))
        fid = fonte["id"]
        achados = casados = descobriu = pulados = fast = 0
        for nome, logo, url in ler_m3u(texto):
            if not link_ok(url):
                pulados += 1
                continue
            if url in vistos_global:
                continue
            vistos_global.add(url)
            achados += 1
            # FAST (Pluto/Samsung/Plex) lidera: ganha bônus de confiança.
            conf = conf_base
            if eh_fast(url, logo):
                conf = min(100, conf_base + bonus_fast)
                fast += 1
            ks = chaves_do(nome)
            alvo = next((k for k in ks if k in nossos), None)
            if alvo is not None:
                chave = nossos[alvo][0]
                extras.setdefault(chave, {})[url] = (fid, conf)
                aliases[chave] = nossos[alvo]
                casados += 1
            elif not so_quarentena:
                # Canal que não temos: só sai do "descoberto" quando a fonte é ativa.
                chave = ks[0] if ks else nome.lower()
                d = descobertos.setdefault(chave, {"nome": nome, "logo": logo, "urls": {}})
                d["urls"][url] = (fid, conf)
                descobriu += 1
        print(f"  {fid}: {achados} links, {casados} casados, {descobriu} descobertos, "
              f"{fast} FAST, {pulados} com login descartados")

    linhas = [f"# gerado-em {time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime())}  "
              f"nossos {len(extras)}  descobertos {len(descobertos)}"]
    for chave in sorted(extras):
        linhas.append("=" + " ".join(aliases[chave]))
        for url, (fid, conf) in sorted(extras[chave].items(), key=lambda x: -x[1][1])[:teto]:
            linhas.append(f"+{url}\t{fid}\t{conf}")
    for chave in sorted(descobertos):
        d = descobertos[chave]
        linhas.append(f"*{d['nome']}\t{d['logo']}\t")
        for url, (fid, conf) in sorted(d["urls"].items(), key=lambda x: -x[1][1])[:teto]:
            linhas.append(f"+{url}\t{fid}\t{conf}")

    destino = os.path.join(saida_dir, "extras.txt")
    with open(destino, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(linhas) + "\n")
    total = sum(len(v) for v in extras.values())
    print(f"extras.txt: {len(extras)} canais nossos com reserva ({total} fontes extras), "
          f"{len(descobertos)} descobertos")
    if len(extras) < 5:
        print("poucos canais casaram: confira as fontes", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
