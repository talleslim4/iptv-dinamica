"""Mede a resolução real das fontes de filmes e séries (roda depois do gerar_filmes.py).

O catálogo não diz a qualidade: o mesmo filme vem em 1080p num servidor e 720p noutro.
Aqui o ffprobe abre cada link e lê a altura da imagem. Grava em ``saida/``:

* ``qualidade.txt`` (cache de um dia para o outro, lido também pelo app Android):
  ``f<TAB>link<TAB>altura<TAB>dia`` para filmes e
  ``s<TAB>título<TAB>servidor<TAB>altura<TAB>dia`` para séries (medido no 1º episódio).
  Altura 0 = não abriu; é medido de novo depois de alguns dias.
* ``linhas.txt`` reescrito: nos filmes, os links por código ficam do melhor para o pior
  (os diretos, de velocidade limitada, continuam por último) e cada item ganha uma 8ª
  coluna com o selo: ``FHD`` (1080p ou mais), ``HD`` (720p) ou vazio.

Mede primeiro o que aparece nas fileiras; os já medidos vêm do cache, então a cobertura
cresce a cada dia sem passar do tempo do GitHub.
"""

from __future__ import annotations

import concurrent.futures
import os
import threading
import subprocess
import sys
import time
import urllib.parse
import urllib.request

from gerar_filmes import baixar, ler_bases, links

CACHE = "https://raw.githubusercontent.com/talleslim4/iptv-dinamica/filmes/qualidade.txt"
TEMPO_TOTAL = int(os.environ.get("TEMPO_QUALIDADE", 5 * 60))     # segundos de medição por execução
PARALELO = 20
POR_SERVIDOR = 4          # o servidor recusa conexões demais da mesma conta
REMEDIR_FALHA = 5         # dias até tentar de novo um link que não abriu
REMEDIR_OK = 60           # dias até medir de novo um link que abriu


def hoje() -> int:
    return int(time.time() // 86400)


_vagas: dict[str, threading.Semaphore] = {}
_trava = threading.Lock()


def altura(url: str) -> int:
    """Altura do vídeo (ex.: 1080) ou 0 se não abriu."""
    with _trava:
        vaga = _vagas.setdefault(servidor(url), threading.Semaphore(POR_SERVIDOR))
    with vaga:
        return _medir(url)


def _medir(url: str) -> int:
    try:
        r = subprocess.run(
            ["ffprobe", "-v", "error", "-rw_timeout", "12000000", "-probesize", "2000000",
             "-select_streams", "v:0", "-show_entries", "stream=width,height", "-of", "csv=p=0", url],
            capture_output=True, text=True, timeout=20)
        for linha in r.stdout.splitlines():
            partes = linha.strip().split(",")
            if len(partes) >= 2 and partes[1].isdigit():
                largura, alt = int(partes[0] or 0), int(partes[1])
                # Formato cinema (1920x800) é Full HD: vale a largura.
                return max(alt, largura * 9 // 16)
    except (subprocess.TimeoutExpired, OSError):
        pass
    return 0


def selo(alt: int) -> str:
    if alt >= 1000:
        return "FHD"
    if alt >= 700:
        return "HD"
    return ""


def servidor(url: str) -> str:
    return urllib.parse.urlsplit(url).netloc


def ler_cache() -> dict[tuple, list]:
    cache: dict[tuple, list] = {}
    try:
        with urllib.request.urlopen(CACHE, timeout=30) as r:
            texto = r.read().decode("utf-8", "replace")
    except Exception as erro:  # noqa: BLE001 - sem cache: mede do zero
        print(f"cache: {erro}", file=sys.stderr)
        return cache
    for linha in texto.splitlines():
        c = linha.split("\t")
        if c[0] == "f" and len(c) >= 4:
            cache[("f", c[1])] = [int(c[2]), int(c[3])]
        elif c[0] == "s" and len(c) >= 5:
            cache[("s", c[1], c[2])] = [int(c[3]), int(c[4])]
    return cache


def vencido(valor: list | None) -> bool:
    if valor is None:
        return True
    prazo = REMEDIR_OK if valor[0] > 0 else REMEDIR_FALHA
    return hoje() - valor[1] >= prazo


def primeiro_episodio(texto: str, bases: dict[str, str]) -> dict[str, list[str]]:
    """Título da série -> links do 1º episódio (de todas as versões)."""
    r: dict[str, list[str]] = {}
    titulo = None
    for linha in texto.splitlines():
        if linha.startswith("@"):
            titulo = linha[1:].split("\t")[0].strip()
            continue
        if titulo and titulo not in r:
            c = linha.split("\t")
            if len(c) >= 4:
                r[titulo] = links(c[3], bases)
    return r


def main() -> int:
    saida = sys.argv[1] if len(sys.argv) > 1 else "saida"
    caminho = os.path.join(saida, "linhas.txt")
    with open(caminho, encoding="utf-8") as f:
        linhas = f.read().split("\n")
    cache = ler_cache()
    caminho_indice = os.path.join(saida, "indice.txt")
    if os.path.exists(caminho_indice):
        with open(caminho_indice, encoding="utf-8", errors="replace") as f:
            indice_txt = f.read()
    else:
        indice_txt = baixar("indice.txt")
    bases = ler_bases(indice_txt)

    # O que medir, na ordem das fileiras (Em alta primeiro).
    pedidos: list[tuple] = []
    vistos: set[tuple] = set()
    series: dict[tuple, list[str]] = {}
    for linha in linhas[1:]:
        c = linha.split("\t")
        if len(c) < 7:
            continue
        if c[1] == "f":
            for url in (c[4].split() + c[5].split()):
                chave = ("f", url)
                if chave not in vistos:
                    vistos.add(chave)
                    if vencido(cache.get(chave)):
                        pedidos.append((chave, url))
        elif c[1] == "s":
            series.setdefault((c[4], c[5]), []).append(c[2])

    # Series: o 1o episodio de cada uma, por servidor (arquivos baixados em paralelo).
    textos_series = {}
    if bases and series:
        nomes_series = [f"series-{letra}-{parte}.txt" for (letra, parte) in series]
        with concurrent.futures.ThreadPoolExecutor(12) as pool_baixa:
            textos_series = dict(zip(nomes_series, pool_baixa.map(baixar, nomes_series)))
    for (letra, parte), titulos in series.items():
        if not bases:
            break
        eps = primeiro_episodio(textos_series.get(f"series-{letra}-{parte}.txt", ""), bases)
        for titulo in titulos:
            por_servidor: dict[str, str] = {}
            for url in eps.get(titulo, []):
                por_servidor.setdefault(servidor(url), url)
            for host, url in por_servidor.items():
                chave = ("s", titulo, host)
                if chave not in vistos:
                    vistos.add(chave)
                    if vencido(cache.get(chave)):
                        pedidos.append((chave, url))

    # Intercala os servidores na fila, para as vagas de cada um ficarem sempre ocupadas.
    por_host: dict[str, list] = {}
    for p in pedidos:
        por_host.setdefault(servidor(p[1]), []).append(p)
    pedidos = [p for grupo in __import__("itertools").zip_longest(*por_host.values()) for p in grupo if p]
    print(f"qualidade: {len(pedidos)} links a medir, {len(cache)} no cache")
    inicio = time.time()
    medidos = 0
    with concurrent.futures.ThreadPoolExecutor(PARALELO) as pool:
        futuros = {}
        fila = iter(pedidos)
        def mais():
            for chave, url in fila:
                if time.time() - inicio > TEMPO_TOTAL:
                    return
                futuros[pool.submit(altura, url)] = chave
                return
        for _ in range(PARALELO * 2):
            mais()
        while futuros:
            pronto, _ = concurrent.futures.wait(futuros, return_when=concurrent.futures.FIRST_COMPLETED)
            for fut in pronto:
                cache[futuros.pop(fut)] = [fut.result(), hoje()]
                medidos += 1
                mais()
    print(f"qualidade: {medidos} medidos em {int(time.time() - inicio)} s")

    def alt_filme(url: str) -> int:
        v = cache.get(("f", url))
        return v[0] if v else -1

    # Links por código (de uma base do indice.txt) vêm antes dos diretos, que são de
    # velocidade limitada (gerar_filmes.links): só os por código são reordenados, do
    # melhor para o pior; o não medido fica entre o 720p e o que não abriu.
    prefixos = tuple(bases.values())

    def peso(url: str) -> int:
        # Não abrir na medição costuma ser o servidor ocupado, não o link quebrado:
        # conta como não medido.
        a = alt_filme(url)
        return 500 if a <= 0 else a

    def ordenar(valor: str) -> str:
        urls = valor.split()
        api = [u for u in urls if "saimo-tv.com.br/api/stream" in u]
        cod = [u for u in urls if u not in api and u.startswith(prefixos)]
        diretos = [u for u in urls if u not in api and not u.startswith(prefixos)]
        # A API do Saimo novo e a fonte principal: fica sempre na frente.
        return " ".join(api + sorted(cod, key=peso, reverse=True) + diretos)

    saida_linhas = [linhas[0]]
    for linha in linhas[1:]:
        c = linha.split("\t")
        if len(c) < 7:
            saida_linhas.append(linha)
            continue
        c = c[:7]
        if c[1] == "f":
            c[4], c[5] = ordenar(c[4]), ordenar(c[5])
            melhor = max([alt_filme(u) for u in c[4].split() + c[5].split()] or [0])
        else:
            melhor = max([v[0] for k, v in cache.items() if k[0] == "s" and k[1] == c[2]] or [0])
        c.append(selo(melhor))
        saida_linhas.append("\t".join(c))
    with open(caminho, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(saida_linhas))

    with open(os.path.join(saida, "qualidade.txt"), "w", encoding="utf-8", newline="\n") as f:
        for chave, (alt, dia) in sorted(cache.items()):
            f.write("\t".join(list(chave) + [str(alt), str(dia)]) + "\n")
    fhd = sum(1 for l in saida_linhas[1:] if l.endswith("\tFHD"))
    hd = sum(1 for l in saida_linhas[1:] if l.endswith("\tHD"))
    print(f"qualidade: selos FHD {fhd}, HD {hd}, sem selo {len(saida_linhas) - 1 - fhd - hd}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
