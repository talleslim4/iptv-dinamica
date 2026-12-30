#!/usr/bin/env python3
"""Gera catalogo.txt só com as fontes que respondem de verdade.

O app de IPTV da TV puxa este arquivo pelo link dinâmico
https://raw.githubusercontent.com/talleslim4/iptv-dinamica/main/catalogo.txt

Como funciona:
  1. Baixa as mesmas listas que o app usa (Saimo, canais-m3u, Ramys,
     iptv-org, iptv-com e Free-TV), em paralelo.
  2. Junta tudo por nome de canal (sem caixa, acento nem qualidade).
  3. Testa cada URL: HTTP 200, sem HTML de erro, seguindo até 3 saltos de
     playlist (manifesto -> manifesto -> segmento), 3 s por tentativa.
  4. Escreve catalogo.txt só com as URLs vivas, por canal.

Uso: python gerar_catalogo.py [--sem-rede]
  --sem-rede: usa o cache local (fonte-*.cache) em vez de baixar de novo.
"""
import json
import re
import sys
import time
import unicodedata
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path
from urllib.parse import urljoin, urlsplit
from urllib.request import Request, urlopen
from urllib.error import HTTPError, URLError

ROOT = Path(__file__).resolve().parent
SAIDA = ROOT / "catalogo.txt"
LOGOS = ROOT / "docs" / "logos.txt"
LOGOS_NORMALIZADOS = ROOT / "docs" / "logos.json"
LOGO_BRANCO_MIN = 75.0  # score p/ trocar um logo colorido existente por um branco
UA = "Mozilla/5.0 (Linux; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
TIMEOUT = 3.0
TIMEOUT_2A = 8.0
TAMANHO = 4096
MAX_POR_CANAL = 12
LIMITE_FONTE = 8 * 1024 * 1024  # listas maiores que isto (ex.: Ramys 76 MB) são ignoradas
MIN_CANAIS_CATALOGO = 60       # abaixo disso não sobrescreve o catálogo bom que já está no ar
AUSENCIAS = ROOT / "ausencias.json"

def fontes_json():
    """docs/fontes.json: endereços atuais (o descobrir_fontes.py mantém em dia)."""
    try:
        return json.loads((ROOT / "docs" / "fontes.json").read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}


_FJ = fontes_json()
_CANAIS = _FJ.get("canais") or ["https://canais-saimo.pages.dev/"]
# Os apps usam o espelho do próprio repositório; o gerador precisa ler o site de fora, nunca ele mesmo.
_EXTERNOS = [u for u in _CANAIS
             if "raw.githubusercontent.com/talleslim4/iptv-dinamica/" not in u
             and "talleslim4.github.io/iptv-dinamica" not in u]
SITE_CANAIS = ((_EXTERNOS or [""])[0]).rstrip("/") + "/"

# (nome, url, formato_catalogo) — mesma ordem de prioridade do app
FONTES = []
if SITE_CANAIS:
    FONTES.append(("Saimo", SITE_CANAIS + "catalogo.txt", True))
FONTES += [
    ("iptv-org", "https://raw.githubusercontent.com/iptv-org/iptv/master/streams/br.m3u", False),
    ("iptv-com", "https://raw.githubusercontent.com/iptv-com/iptv/main/lists/brazil.m3u", False),
    ("Free-TV", "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlists/playlist_brazil.m3u8", False),
    ("canais-m3u", "https://raw.githubusercontent.com/stream-net-lab/canais-m3u/main/catalogo.txt", True),
]
# Listas a mais, editáveis em docs/fontes.json sem mexer no código.
for _i, _url in enumerate(_FJ.get("listas_extras", [])):
    FONTES.append((f"extra{_i + 1}", _url, _url.endswith("catalogo.txt")))

EXTENSOES_MORTAS = (".mpd", ".txt", ".htm", ".html", ".zip", ".rar")
VARIANTE_AMAGI = re.compile(
    r"^(https?://[^/?#]+\.amagi\.tv/(?:[^?#]*/)?)\d{3,4}p(?:-cc)?/index\.m3u8(\?.*)?$", re.I)


XTREAM_TS = re.compile(r"^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/(\d+)\.ts$", re.I)


def variante_hls(url):
    """Canal Xtream em .ts contínuo (http://host/usuario/senha/123.ts): o mesmo
    servidor costuma ter a versão HLS (/live/usuario/senha/123.m3u8), que chega em
    pedaços e não esvazia o buffer. O .ts direto às vezes vem mais lento que o
    próprio vídeo (A&E: 260 kbps para um vídeo de 710 kbps) e a Roku fecha."""
    m = XTREAM_TS.match(url.strip())
    if not m:
        return None
    return f"{m.group(1)}/live/{m.group(2)}/{m.group(3)}/{m.group(4)}.m3u8"


def mestre(url):
    """URL de uma qualidade fixa num playout Amagi (ex.: .../240p-cc/index.m3u8)
    vira a playlist mestre (/playlist.m3u8), que lista todas as qualidades e
    deixa o player escolher. A CazéTV chegava em 240p por isso."""
    m = VARIANTE_AMAGI.match(url.strip())
    return m.group(1) + "playlist.m3u8" + (m.group(2) or "") if m else url


def utilizavel(url):
    """Formato que o player nunca abre: não vale a pena nem testar."""
    if not url:
        return False
    limpo = url.strip().lower()
    if not limpo.startswith(("http://", "https://")):
        return False
    return not limpo.split("?", 1)[0].endswith(EXTENSOES_MORTAS)


def baixar(url, segundos=15):
    req = Request(url, headers={"User-Agent": UA, "Accept": "*/*"})
    with urlopen(req, timeout=segundos) as resp:
        tamanho = resp.headers.get("Content-Length")
        if tamanho and tamanho.isdigit() and int(tamanho) > LIMITE_FONTE:
            raise ValueError(f"lista grande demais ({int(tamanho) // 1048576} MB)")
        dados = resp.read(LIMITE_FONTE + 1)
    if len(dados) > LIMITE_FONTE:
        raise ValueError("lista grande demais")
    if url.endswith(".gz") or dados[:2] == b"\x1f\x8b":
        import gzip
        dados = gzip.decompress(dados)
    return dados.decode("utf-8-sig", "replace")


def baixar_tudo(sem_rede):
    """Devolve lista de (canal, url, categoria, logo, referer)."""
    itens = []
    for nome, url, eh_catalogo in FONTES:
        texto = None
        if not sem_rede:
            try:
                texto = baixar(url)
            except Exception as erro:
                print(f"  {nome}: falhou ({str(erro)[:60]}), tentando cache")
        if texto is None:
            cache = ROOT / f"cache-{nome}.txt"
            if cache.exists():
                texto = cache.read_text(encoding="utf-8", errors="replace")
        if texto is None:
            print(f"  {nome}: sem texto, pulando")
            continue
        if not sem_rede:
            try:
                (ROOT / f"cache-{nome}.txt").write_text(texto, encoding="utf-8")
            except Exception:
                pass
        lidos = parse_catalogo(texto) if eh_catalogo else parse_m3u(texto)
        print(f"  {nome}: {len(lidos)} canais")
        itens.extend(lidos)
    return itens


def parse_catalogo(texto):
    saida = []
    canal = categoria = logo = referer = None
    for bruta in texto.splitlines():
        linha = bruta.strip()
        if not linha or linha.startswith("#") or ":" not in linha:
            continue
        chave, _, valor = linha.partition(":")
        chave = chave.strip().lower()
        valor = valor.strip()
        if chave == "canal":
            canal = valor
            categoria = logo = referer = None
        elif chave == "categoria" and canal:
            categoria = valor
        elif chave == "logo" and canal:
            logo = valor
        elif chave == "referer" and canal:
            referer = valor
        elif chave == "fonte" and canal and utilizavel(valor):
            saida.append((canal, valor, categoria, logo, referer))
    return saida


def parse_m3u(texto):
    saida = []
    nome = categoria = logo = None
    for bruta in texto.splitlines():
        linha = bruta.strip()
        if not linha:
            continue
        if linha.startswith("#EXTINF"):
            nome = linha.rsplit(",", 1)[-1].strip()
            grupo = re.search(r'group-title="([^"]*)"', linha)
            marca = re.search(r'tvg-logo="([^"]*)"', linha)
            categoria = grupo.group(1).strip() if grupo else None
            logo = marca.group(1).strip() if marca else None
        elif linha.startswith("#"):
            continue
        elif nome and utilizavel(linha):
            saida.append((nome, linha, categoria, logo, None))
            nome = None
    return saida


def chave(nome):
    """Nome comparável: sem caixa, acento, sufixo de qualidade nem duplicata."""
    if not nome:
        return ""
    s = unicodedata.normalize("NFD", nome.strip().lower())
    s = "".join(c for c in s if not unicodedata.combining(c))
    s = re.sub(r"[\u00b9\u00b2\u00b3\u2070-\u2079]", " ", s)
    s = re.sub(r"[\[(][^\])]*[\])]", " ", s)
    s = re.sub(r"\b(fhd|uhd|4k|8k|hd|sd|h\.?265|h\.?264|hevc|avc|"
               r"1080[pi]?|720[pi]?|576[pi]?|480[pi]?|360[pi]?|240[pi]?)\b", " ", s)
    return re.sub(r"[^a-z0-9]+", " ", s).strip()


def teste(url, tempo=None):
    """True se a URL entrega stream de verdade; segue até 3 saltos de manifesto."""
    tempo = tempo or TIMEOUT
    atual = url
    for _ in range(3):
        try:
            req = Request(atual, headers={
                "User-Agent": UA, "Accept": "*/*", "Range": f"bytes=0-{TAMANHO - 1}"})
            with urlopen(req, timeout=tempo) as resp:
                if resp.status not in (200, 206):
                    return False
                corpo = resp.read(TAMANHO).decode("utf-8", "replace")
        except HTTPError:
            return False
        except (URLError, TimeoutError, OSError, ValueError):
            return False
        if not corpo:
            return False
        if corpo.lstrip().startswith(("<", "<!doctype")):
            return False
        parece_manifesto = ".m3u8" in atual.lower() or "#EXTM3U" in corpo
        if not parece_manifesto:
            return True
        if "#EXTM3U" not in corpo:
            return False
        proximo = None
        for linha in corpo.splitlines():
            p = linha.strip()
            if p and not p.startswith("#"):
                proximo = p
                break
        if not proximo:
            return True
        try:
            atual = urljoin(atual, proximo)
        except Exception:
            return False
    return False


def ler_catalogo_anterior():
    """Canais do catalogo.txt da rodada anterior: chave -> nome, categoria, logo, fontes."""
    canais = {}
    atual = None
    try:
        texto = SAIDA.read_text(encoding="utf-8")
    except OSError:
        return canais
    for linha in texto.splitlines():
        if linha.startswith("canal: "):
            nome = linha[7:].strip()
            atual = {"nome": nome, "categoria": None, "logo": None, "fontes": []}
            canais[chave(nome)] = atual
        elif atual and linha.startswith("categoria: "):
            atual["categoria"] = linha[11:].strip()
        elif atual and linha.startswith("logo: "):
            atual["logo"] = linha[6:].strip()
        elif atual and linha.startswith("fonte: "):
            atual["fontes"].append(linha[7:].strip())
    return canais


def carregar_logos():
    """docs/logos.txt (chave -> url, score) gerado por construir_logos.py.
    Prefere branco: preenche logos vazios e, nos coloridos, só troca se houver
    um claramente branco (score alto). Nunca deixa canal sem logo."""
    idx = {}
    if not LOGOS.exists():
        return idx
    for linha in LOGOS.read_text(encoding="utf-8").splitlines():
        if linha.startswith("#") or not linha.strip():
            continue
        p = linha.split("\t")
        if len(p) >= 3:
            try:
                idx[p[0]] = (p[1], float(p[2]))
            except ValueError:
                pass
    return idx


def carregar_logos_normalizados():
    """docs/logos.json (chave -> url) gerado por normalizar_logos.py.
    Se o canal tem logo normalizado (branco, PNG 512x256), ele vem sempre primeiro."""
    idx = {}
    try:
        dados = json.loads(LOGOS_NORMALIZADOS.read_text(encoding="utf-8"))
        canais = dados.get("canais", {}) if isinstance(dados, dict) else {}
    except Exception:
        return idx
    for k, info in canais.items():
        if isinstance(info, dict) and info.get("url"):
            idx[k] = info["url"]
    return idx


def melhor_logo(nome, atual, idx):
    """Escolhe o logo do canal: atual se já for bom, ou o do índice (branco)."""
    from gerar_guia import candidatas
    achado = None
    for k in candidatas(nome):
        if k in idx:
            achado = idx[k]
            break
    if not achado:
        return atual or ""
    url, score = achado
    if not atual:
        return url                      # vazio: preenche com o melhor disponível
    return url if score >= LOGO_BRANCO_MIN else atual  # colorido: só troca por branco nítido


def main():
    sem_rede = "--sem-rede" in sys.argv
    logos_idx = carregar_logos()
    logos_norm = carregar_logos_normalizados()
    print("Lendo listas...")
    itens = baixar_tudo(sem_rede)
    if not itens:
        raise SystemExit("Nenhuma lista lida.")

    por_canal = {}
    for nome, url, categoria, logo, referer in itens:
        url = mestre(url)
        k = chave(nome)
        if not k:
            continue
        registro = por_canal.setdefault(k, {
            "nome": nome, "categoria": None, "logo": None, "fontes": []})
        if categoria and not registro["categoria"]:
            registro["categoria"] = categoria
        if logo and not registro["logo"]:
            registro["logo"] = logo
        hls = variante_hls(url)
        if hls and hls not in registro["fontes"]:
            registro["fontes"].append(hls)
        if url not in registro["fontes"]:
            registro["fontes"].append(url)

    # Links do catálogo anterior também são testados agora: só continuam se responderem.
    anteriores = ler_catalogo_anterior()
    urls_antigas = sorted({u for ant in anteriores.values() for u in ant["fontes"]})
    unicas = sorted(set(u for r in por_canal.values() for u in r["fontes"]) | set(urls_antigas))
    print(f"Testando {len(unicas)} URLs unicas de {len(por_canal)} canais...")
    vivas = set()
    iniciado = time.time()
    with ThreadPoolExecutor(max_workers=40) as pool:
        futuros = {pool.submit(teste, u): u for u in unicas}
        prontos = 0
        for futuro in as_completed(futuros):
            if futuro.result():
                vivas.add(futuros[futuro])
            prontos += 1
            if prontos % 250 == 0:
                print(f"  {prontos}/{len(unicas)} "
                      f"({len(vivas)} vivas, {time.time() - iniciado:.0f}s)")

    # Segunda chance: uma falha passageira (fonte lenta, oscilação) não pode
    # tirar o canal da lista. Quem falhou é testado de novo, com mais tempo.
    falhas = [u for u in unicas if u not in vivas]
    print(f"Segunda tentativa em {len(falhas)} URLs (timeout {TIMEOUT_2A}s)...")
    with ThreadPoolExecutor(max_workers=40) as pool:
        futuros = {pool.submit(teste, u, TIMEOUT_2A): u for u in falhas}
        recuperadas = 0
        for futuro in as_completed(futuros):
            if futuro.result():
                vivas.add(futuros[futuro])
                recuperadas += 1
    print(f"  {recuperadas} recuperadas na segunda tentativa")

    # Canal que sumiu das fontes atuais pode continuar com o link antigo SOMENTE se
    # esse link foi testado agora e respondeu. Nada de manter URL morta por tolerância.
    novas_faltas = {}
    mantidos = []
    for k, ant in anteriores.items():
        reg = por_canal.get(k)
        vivas_antigas = [u for u in ant["fontes"] if u in vivas]
        if reg is None:
            if not vivas_antigas:
                novas_faltas[k] = 1
                continue
            reg = por_canal[k] = {"nome": ant["nome"], "categoria": ant["categoria"],
                                  "logo": ant["logo"], "fontes": []}
        for u in vivas_antigas:
            if u not in reg["fontes"]:
                reg["fontes"].append(u)
        if any(u in vivas for u in reg["fontes"]):
            if vivas_antigas:
                mantidos.append(ant["nome"])
        else:
            novas_faltas[k] = 1
    AUSENCIAS.write_text(json.dumps(novas_faltas, ensure_ascii=False, indent=1) + "\n",
                         encoding="utf-8")
    print(f"Mantidos com link antigo ainda vivo ({len(mantidos)}): {', '.join(mantidos[:30])}")

    linhas = ["# catalogo.txt gerado por gerar_catalogo.py",
              "# só entram URLs que responderam com stream de verdade",
              ""]
    m3u = ["#EXTM3U"]
    canais_ok = 0
    for k in sorted(por_canal, key=lambda x: por_canal[x]["nome"].lower()):
        reg = por_canal[k]
        vivas_do_canal = [u for u in reg["fontes"] if u in vivas][:MAX_POR_CANAL]
        if not vivas_do_canal:
            continue
        canais_ok += 1
        logo = logos_norm.get(k) or melhor_logo(reg["nome"], reg["logo"] or "", logos_idx)
        linhas.append(f"canal: {reg['nome']}")
        if reg["categoria"]:
            linhas.append(f"categoria: {reg['categoria']}")
        if logo:
            linhas.append(f"logo: {logo}")
        for u in vivas_do_canal:
            linhas.append(f"fonte: {u}")
        linhas.append("")
        # M3U publicado no GitHub Pages: mesma lista que o app usa,
        # com a fonte de melhor prioridade de cada canal.
        cat = reg["categoria"] or ""
        m3u.append(f'#EXTINF:-1 tvg-name="{reg["nome"]}" tvg-logo="{logo}" '
                   f'group-title="{cat}",{reg["nome"]}')
        m3u.append(vivas_do_canal[0])

    if canais_ok < MIN_CANAIS_CATALOGO:
        raise SystemExit(
            f"catalogo.txt: só {canais_ok} canais com fonte viva (mínimo {MIN_CANAIS_CATALOGO}); "
            "mantendo o catálogo e a playlist anteriores para não derrubar os apps")
    SAIDA.write_text("\n".join(linhas).rstrip() + "\n", encoding="utf-8")
    docs = ROOT / "docs"
    docs.mkdir(exist_ok=True)
    (docs / "playlist.m3u").write_text("\n".join(m3u) + "\n", encoding="utf-8")
    print(f"catalogo.txt: {canais_ok} canais com fonte viva, "
          f"{len(vivas)} de {len(unicas)} URLs vivas "
          f"({100 * len(vivas) // max(1, len(unicas))}%)")


if __name__ == "__main__":
    main()
