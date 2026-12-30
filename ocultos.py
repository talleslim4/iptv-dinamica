"""Oculta do app os filmes cujo link parou de abrir, e devolve quando voltar a abrir.

Nada é apagado do catálogo. O estado fica em ``estado-links.txt`` (ramo ``filmes``), uma linha
por link testado: ``url<TAB>falhas<TAB>dia``. Com FALHAS_PARA_OCULTAR testes seguidos sem abrir,
o link fica oculto; um teste que abre de novo zera as falhas e o título volta sozinho.

Chave = a URL do link (igual em gerar_filmes.py e gerar_m3u_filmes.py), então todos os apps
(TV, Android, Roku) seguem a mesma decisão.
"""

from __future__ import annotations

import concurrent.futures
import sys
import threading
import time
import urllib.parse
import urllib.request

FALHAS_PARA_OCULTAR = 2
ORCAMENTO = 1200          # links testados por execução (os testados há mais tempo primeiro)
PARALELO = 12
POR_SERVIDOR = 3          # o provedor recusa muitas conexões da mesma conta
TIMEOUT = 12
GUARDAR_DIAS = 60         # links sem teste há mais que isso saem do arquivo
ESTADO_URL = "https://raw.githubusercontent.com/talleslim4/iptv-dinamica/filmes/estado-links.txt"
UA = "Mozilla/5.0 (Linux; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126 Safari/537.36"


def hoje() -> int:
    return int(time.time() // 86400)


def ler_estado(texto: str) -> dict[str, tuple[int, int]]:
    estado: dict[str, tuple[int, int]] = {}
    for linha in texto.splitlines():
        c = linha.split("\t")
        if len(c) >= 3 and c[1].isdigit() and c[2].isdigit():
            estado[c[0]] = (int(c[1]), int(c[2]))
    return estado


def carregar_estado() -> dict[str, tuple[int, int]]:
    try:
        with urllib.request.urlopen(ESTADO_URL, timeout=30) as resposta:
            return ler_estado(resposta.read().decode("utf-8", "replace"))
    except Exception as erro:  # noqa: BLE001 - primeira execução ou rede: começa do zero
        print(f"ocultos: sem estado anterior ({erro})", file=sys.stderr)
        return {}


def oculto(estado: dict[str, tuple[int, int]], url: str) -> bool:
    v = estado.get(url)
    return bool(v and v[0] >= FALHAS_PARA_OCULTAR)


def escrever_estado(estado: dict[str, tuple[int, int]]) -> str:
    limite = hoje() - GUARDAR_DIAS
    linhas = [f"{u}\t{f}\t{d}" for u, (f, d) in sorted(estado.items()) if d >= limite]
    return "\n".join(linhas) + "\n"


_vagas: dict[str, threading.Semaphore] = {}
_trava = threading.Lock()


def abre(url: str) -> bool:
    """True se o link entrega bytes de vídeo (não página de erro, não recusa)."""
    servidor = urllib.parse.urlsplit(url).netloc
    limite = 8 if "saimo-tv.com.br" in servidor or "saimo-tv.pages.dev" in servidor else POR_SERVIDOR
    with _trava:
        vaga = _vagas.setdefault(servidor, threading.Semaphore(limite))
    with vaga:
        try:
            pedido = urllib.request.Request(url, headers={"User-Agent": UA, "Range": "bytes=0-4095"})
            with urllib.request.urlopen(pedido, timeout=TIMEOUT) as resposta:
                if resposta.status not in (200, 206):
                    return False
                corpo = resposta.read(4096)
        except Exception:  # noqa: BLE001 - HTTP, timeout, DNS: tudo conta como "não abriu"
            return False
        return bool(corpo) and corpo.lstrip()[:1] != b"<"


def atualizar(estado: dict[str, tuple[int, int]], urls: list[str]) -> tuple[dict[str, tuple[int, int]], int, int]:
    """Testa até ORCAMENTO links (os sem teste ou testados há mais tempo primeiro).

    Se quase nenhum abre, o problema é a rede do GitHub, não os links: o estado fica como estava.
    Devolve (estado, abriram, testados)."""
    fila = sorted(set(urls), key=lambda u: estado.get(u, (0, 0))[1])[:ORCAMENTO]
    if not fila:
        return estado, 0, 0
    resultado: dict[str, bool] = {}
    with concurrent.futures.ThreadPoolExecutor(PARALELO) as pool:
        futuros = {pool.submit(abre, u): u for u in fila}
        for futuro in concurrent.futures.as_completed(futuros):
            resultado[futuros[futuro]] = futuro.result()
    abriram = sum(1 for ok in resultado.values() if ok)
    if abriram < len(fila) * 0.05:
        print(f"ocultos: só {abriram} de {len(fila)} abriram; rede suspeita, estado mantido", file=sys.stderr)
        return estado, abriram, len(fila)
    for url, ok in resultado.items():
        falhas = 0 if ok else estado.get(url, (0, 0))[0] + 1
        estado[url] = (falhas, hoje())
    return estado, abriram, len(fila)
