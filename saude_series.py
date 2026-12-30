#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Oculta das listas as series que estao sem nenhuma fonte que abra e reexibe quando voltam.

Roda no fim do pipeline de filmes/series (depois do enriquecer_saimo_api.py), antes de publicar.
Testa o primeiro episodio de cada serie (todas as versoes dublado/legendado): primeiro os links
da API do Saimo, depois os servidores antigos. Guarda o resultado em ``saida/estado-series.txt``
e tira a serie (e os episodios dela) de TODOS os arquivos que os apps leem:

- series.txt (lista do app Android)
- cat-s-*.txt e linhas.txt e busca.txt (catalogo do Tizen/LG e busca)
- series-*.txt (blocos de episodios, para nao abrir serie sem episodio)
- filmes-series.m3u8 / partes (lista M3U8 avulsa)

Quando um link volta a abrir, a serie sai do estado de ocultas e volta sozinha na proxima
geracao; os apps nao precisam de atualizacao, so recarregar as listas.
"""
from __future__ import annotations

import concurrent.futures
import os
import re
import sys
import threading
import time
import unicodedata

try:
    import requests
    from requests.adapters import HTTPAdapter
except Exception:  # noqa: BLE001
    requests = None

import ocultos

HOJE = lambda: int(time.time() // 86400)
REMEDIR_OFFLINE_DIAS = 0
REMEDIR_ONLINE_DIAS = 7
MAX_OLD_LINKS = 1
THREADS = int(os.environ.get("SERIES_THREADS", "48"))
TIMEOUT_API = (5, 10)
TIMEOUT_OLD = (2, 4)
UA = ocultos.UA
API_HOST = "saimo-tv.com.br"
LIMITE_TESTE = int(os.environ.get("SERIES_LIMITE", "0") or "0")

_local = threading.local()
_vagas: dict[str, threading.Semaphore] = {}
_trava_vagas = threading.Lock()


def _chave(titulo: str) -> str:
    s = unicodedata.normalize("NFD", str(titulo or "").lower())
    s = "".join(c for c in s if unicodedata.category(c) != "Mn")
    return re.sub(r"[^a-z0-9]+", " ", s).strip()


def _sessao():
    if not hasattr(_local, "s"):
        s = requests.Session()
        ad = HTTPAdapter(pool_connections=4, pool_maxsize=8, max_retries=0)
        s.mount("https://", ad)
        s.mount("http://", ad)
        _local.s = s
    return _local.s


def _vaga(host: str) -> threading.Semaphore:
    limite = 24 if API_HOST in host else 6
    with _trava_vagas:
        return _vagas.setdefault(host, threading.Semaphore(limite))


def _uma_tentativa(url: str, host: str, tempo: tuple[int, int]) -> tuple[bool, str, bool]:
    """(abriu, motivo, ambiguo). Ambiguo = timeout/rede/429/5xx; pode ser so carga do servidor."""
    try:
        with _vaga(host):
            r = _sessao().get(url, headers={"User-Agent": UA, "Range": "bytes=0-1023"},
                              timeout=tempo, stream=True, allow_redirects=True)
            try:
                st = r.status_code
                if st not in (200, 206):
                    ambiguo = st == 429 or st >= 500
                    return False, f"http {st}", ambiguo
                pedaco = next(r.iter_content(512), b"")
                tipo = (r.headers.get("Content-Type") or "").lower()
                if not pedaco or pedaco.lstrip()[:1] == b"<" or "html" in tipo:
                    return False, "nao e video", False
                return True, "ok", False
            finally:
                r.close()
    except requests.exceptions.Timeout:
        return False, "timeout", True
    except Exception:  # noqa: BLE001
        return False, "erro de rede", True


def _abre(url: str, tentativas: int = 1) -> tuple[bool, str]:
    """Tenta abrir o link; para a API (lenta) repete falhas transitorias antes de condenar."""
    m = re.match(r"^https?://([^/]+)", url)
    host = m.group(1).lower() if m else ""
    api = API_HOST in host
    tempo = TIMEOUT_API if api else TIMEOUT_OLD
    motivo = "erro"
    for t in range(max(1, tentativas)):
        ok, motivo, ambiguo = _uma_tentativa(url, host, tempo)
        if ok:
            return True, "ok"
        if t + 1 < max(1, tentativas) and ambiguo:
            time.sleep(0.6 * (t + 1))
            continue
        return False, motivo
    return False, motivo


def _links_do_valor(valor: str, bases: dict[str, str]) -> list[str]:
    saida: list[str] = []
    for tok in str(valor or "").split(","):
        p = tok.strip()
        if not p:
            continue
        if p.startswith("http"):
            u = p
        else:
            base_id, sep, ident = p.partition(":")
            if not sep or base_id not in bases or not ident:
                continue
            if "." not in ident.rsplit("/", 1)[-1]:
                ident += ".mp4"
            u = bases[base_id] + ident
        if u not in saida:
            saida.append(u)
    return saida


def _candidatos(bloco: list[str], bases: dict[str, str]) -> tuple[list[str], list[str]]:
    """Links (api, antigos) do primeiro episodio do bloco, nas duas versoes."""
    primeiro = None
    valores: list[str] = []
    for linha in bloco[1:]:
        c = linha.rstrip("\r\n").split("\t")
        if len(c) < 4:
            continue
        try:
            t, e = int(c[0]), int(c[1])
        except ValueError:
            continue
        if c[2].strip().lower() not in ("dub", "leg"):
            continue
        if primeiro is None or (t, e) < primeiro:
            primeiro = (t, e)
            valores = [c[3]]
        elif (t, e) == primeiro:
            valores.append(c[3])
    todos: list[str] = []
    for v in valores:
        for u in _links_do_valor(v, bases):
            if u not in todos:
                todos.append(u)
    api = [u for u in todos if API_HOST in u]
    antigos = [u for u in todos if u not in api]
    return api, antigos


def _testar(bloco: list[str], bases: dict[str, str]) -> str:
    """'online', 'offline' ou 'unknown' (API nao respondeu por timeout/rede; nao esconde por duvida)."""
    api, antigos = _candidatos(bloco, bases)
    api_definitivo = False
    api_ambiguo = False
    for u in api[:2]:
        ok, motivo = _abre(u, tentativas=2)
        if ok:
            return "online"
        if motivo in ("timeout", "erro de rede") or motivo.startswith("http 5") or motivo == "http 429":
            api_ambiguo = True
        else:
            api_definitivo = True
    if api and (api_ambiguo or not api_definitivo):
        # Alguma resposta da API ficou em duvida (timeout/rede/5xx/429): nao esconde por duvida.
        return "unknown"
    for u in antigos[:MAX_OLD_LINKS]:
        ok, _motivo = _abre(u, tentativas=1)
        if ok:
            return "online"
    return "offline"


ESTADO_URL = "https://raw.githubusercontent.com/talleslim4/iptv-dinamica/filmes/estado-series.txt"


def _baixar_estado_remoto() -> str:
    """Estado da execucao anterior (o runner do GitHub comeca com a pasta saida vazia)."""
    try:
        import urllib.request
        req = urllib.request.Request(ESTADO_URL + "?v=" + str(int(time.time())),
                                     headers={"User-Agent": UA, "Cache-Control": "no-cache"})
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.read().decode("utf-8", "replace")
    except Exception:  # noqa: BLE001 - primeira execucao: comeca sem estado
        return ""


def _ler_estado(caminho: str) -> dict[str, tuple[str, int, int]]:
    estado: dict[str, tuple[str, int, int]] = {}
    if not os.path.exists(caminho):
        return estado
    with open(caminho, encoding="utf-8", errors="replace") as f:
        for linha in f:
            c = linha.rstrip("\r\n").split("\t")
            if len(c) < 3 or not c[0].strip():
                continue
            status = 1 if c[1].strip() == "1" else 0
            dia = int(c[2]) if c[2].strip().isdigit() else 0
            estado[_chave(c[0])] = (c[0].strip(), status, dia)
    return estado


def _gravar_estado(caminho: str, estado: dict[str, tuple[str, int, int]]) -> None:
    linhas = []
    for _k, (titulo, status, dia) in sorted(estado.items(), key=lambda kv: kv[1][0].casefold()):
        linhas.append(f"{titulo}\t{status}\t{dia}")
    with open(caminho, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(linhas) + ("\n" if linhas else ""))


def _blocos_arquivo(caminho: str) -> list[list[str]]:
    blocos: list[list[str]] = []
    atual: list[str] | None = None
    with open(caminho, encoding="utf-8", errors="replace") as f:
        for linha in f:
            if linha.startswith("@"):
                atual = [linha]
                blocos.append(atual)
            elif atual is not None:
                atual.append(linha)
    return blocos


def _titulo_bloco(bloco: list[str]) -> str:
    return bloco[0][1:].split("\t")[0].strip() if bloco and bloco[0].startswith("@") else ""


def _filtrar_blocos(pasta: str, offline: set[str]) -> int:
    """Tira dos arquivos de episodios os blocos das series ocultas. Devolve quantos arquivos mudaram."""
    mudou = 0
    for nome in sorted(os.listdir(pasta)):
        if not re.match(r"^series-.+-\d+\.txt$", nome):
            continue
        caminho = os.path.join(pasta, nome)
        blocos = _blocos_arquivo(caminho)
        if not blocos:
            continue
        saida: list[str] = []
        removeu = False
        for bloco in blocos:
            if _chave(_titulo_bloco(bloco)) in offline:
                removeu = True
                continue
            saida.extend(bloco)
        if removeu:
            with open(caminho, "w", encoding="utf-8", newline="\n") as f:
                f.write("".join(saida))
            mudou += 1
    return mudou


def _filtrar_linhas_simples(caminho: str, coluna_titulo: int, tipo_esperado: str | None,
                            offline: set[str]) -> bool:
    if not os.path.exists(caminho):
        return False
    saida: list[str] = []
    mudou = False
    with open(caminho, encoding="utf-8", errors="replace") as f:
        for linha in f:
            bruta = linha.rstrip("\r\n")
            c = bruta.split("\t")
            if tipo_esperado is not None and (len(c) <= coluna_titulo or c[0] != tipo_esperado):
                saida.append(bruta)
                continue
            if len(c) > coluna_titulo and _chave(c[coluna_titulo]) in offline:
                mudou = True
                continue
            saida.append(bruta)
    if mudou:
        with open(caminho, "w", encoding="utf-8", newline="\n") as f:
            f.write("\n".join(saida) + ("\n" if saida else ""))
    return mudou


def _filtrar_catalogos(pasta: str, offline: set[str]) -> list[str]:
    alterados: list[str] = []
    if not offline:
        return alterados
    # series.txt: titulo<TAB>capa<TAB>letra<TAB>parte<TAB>ano
    if _filtrar_linhas_simples(os.path.join(pasta, "series.txt"), 0, None, offline):
        alterados.append("series.txt")
    # busca.txt e cat-s-*.txt (tipo na coluna 0)
    if _filtrar_linhas_simples(os.path.join(pasta, "busca.txt"), 1, "s", offline):
        alterados.append("busca.txt")
    for nome in sorted(os.listdir(pasta)):
        if nome.startswith("cat-s-") and nome.endswith(".txt"):
            if _filtrar_linhas_simples(os.path.join(pasta, nome), 1, "s", offline):
                alterados.append(nome)
    # linhas.txt: primeira linha = epoch; depois fileira, tipo, titulo...
    caminho = os.path.join(pasta, "linhas.txt")
    if os.path.exists(caminho):
        with open(caminho, encoding="utf-8", errors="replace") as f:
            linhas = f.read().splitlines()
        saida = []
        mudou = False
        for i, linha in enumerate(linhas):
            if i == 0:
                saida.append(linha)
                continue
            c = linha.split("\t")
            if len(c) > 2 and c[1] == "s" and _chave(c[2]) in offline:
                mudou = True
                continue
            saida.append(linha)
        if mudou:
            with open(caminho, "w", encoding="utf-8", newline="\n") as f:
                f.write("\n".join(saida) + "\n")
            alterados.append("linhas.txt")
    # series-<letra>.txt (indice de series por letra)
    for nome in sorted(os.listdir(pasta)):
        if not re.match(r"^series-[^\-]+\.txt$", nome):
            continue
        caminho = os.path.join(pasta, nome)
        with open(caminho, encoding="utf-8", errors="replace") as f:
            linhas = f.read().splitlines()
        saida = []
        mudou = False
        for linha in linhas:
            c = linha.split("\t")
            if c and _chave(c[0]) in offline:
                mudou = True
                continue
            saida.append(linha)
        if mudou:
            with open(caminho, "w", encoding="utf-8", newline="\n") as f:
                f.write("\n".join(saida) + ("\n" if saida else ""))
            alterados.append(nome)
    return alterados


_RE_EP = re.compile(r"^(.*) T\d+E\d+ \((?:Dublado|Legendado)\)$")
_RE_LINHA_EP = re.compile(r",(.*) T\d+E\d+ \((?:Dublado|Legendado)\)\s*$")


def _filtrar_m3u(pasta: str, offline: set[str]) -> list[str]:
    alterados: list[str] = []
    if not offline:
        return alterados
    nomes = sorted(n for n in os.listdir(pasta)
                   if n == "filmes-series.m3u8" or n == "nosso-filmes-series.m3u8"
                   or re.match(r"^filmes-series-parte-\d+\.m3u8$", n))
    for nome in nomes:
        caminho = os.path.join(pasta, nome)
        with open(caminho, encoding="utf-8", errors="replace") as f:
            linhas = f.read().splitlines()
        saida: list[str] = []
        mudou = False
        i = 0
        while i < len(linhas):
            linha = linhas[i]
            if linha.startswith("#EXTINF") and i + 1 < len(linhas):
                url = linhas[i + 1]
                m = _RE_LINHA_EP.search(linha)
                if m and _chave(m.group(1)) in offline:
                    mudou = True
                    i += 2
                    continue
                saida.append(linha)
                saida.append(url)
                i += 2
                continue
            saida.append(linha)
            i += 1
        if mudou:
            with open(caminho, "w", encoding="utf-8", newline="\n") as f:
                f.write("\n".join(saida) + "\n")
            alterados.append(nome)
    return alterados


def main() -> int:
    if requests is None:
        print("saude_series: biblioteca requests ausente (pip install requests)", file=sys.stderr)
        return 1
    pasta = sys.argv[1] if len(sys.argv) > 1 else "saida"
    if not os.path.isdir(pasta):
        print(f"pasta nao encontrada: {pasta}", file=sys.stderr)
        return 1
    caminho_estado = os.path.join(pasta, "estado-series.txt")
    if not os.path.exists(caminho_estado):
        remoto = _baixar_estado_remoto()
        if remoto.strip():
            with open(caminho_estado, "w", encoding="utf-8", newline="\n") as f:
                f.write(remoto)
    estado = _ler_estado(caminho_estado)
    indice_path = os.path.join(pasta, "indice.txt")
    bases = {}
    if os.path.exists(indice_path):
        import gerar_filmes as g
        with open(indice_path, encoding="utf-8", errors="replace") as f:
            bases = g.ler_bases(f.read())

    # Pega o primeiro bloco de cada serie (titulo -> bloco) nos arquivos de episodios.
    series: dict[str, list[str]] = {}
    for nome in sorted(os.listdir(pasta)):
        if not re.match(r"^series-.+-\d+\.txt$", nome) or nome.startswith("series-#-"):
            continue
        for bloco in _blocos_arquivo(os.path.join(pasta, nome)):
            titulo = _titulo_bloco(bloco)
            k = _chave(titulo)
            if k and k not in series:
                series[k] = bloco
    print(f"saude_series: {len(series)} series nos arquivos; {len(estado)} no estado")

    hoje = HOJE()
    alvos: list[tuple[str, list[str], int | None]] = []
    for k, bloco in series.items():
        salvo = estado.get(k)
        if salvo is not None:
            status, dia = salvo[1], salvo[2]
            if status == 1 and hoje - dia < REMEDIR_ONLINE_DIAS:
                continue
            if status == 0 and hoje - dia < REMEDIR_OFFLINE_DIAS:
                continue
            prior = status
        else:
            prior = None
        alvos.append((k, bloco, prior))
    if LIMITE_TESTE > 0:
        alvos = alvos[:LIMITE_TESTE]
    print(f"saude_series: {len(alvos)} series para testar agora")

    inicio = time.time()
    resultados: list[tuple[str, str, int | None]] = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=THREADS) as pool:
        futuros = {pool.submit(_testar, bloco, bases): (k, prior) for k, bloco, prior in alvos}
        for i, fut in enumerate(concurrent.futures.as_completed(futuros), 1):
            k, prior = futuros[fut]
            try:
                situacao = fut.result()
            except Exception:  # noqa: BLE001
                situacao = "unknown"
            resultados.append((k, situacao, prior))
            if i % 1000 == 0:
                print(f"  {i}/{len(alvos)} testadas em {int(time.time() - inicio)} s", flush=True)
    print(f"saude_series: {len(resultados)} testadas em {int(time.time() - inicio)} s")

    # Trava de seguranca: se quase nada abrir (API/rede fora), nao esconde o catalogo inteiro.
    base_seguranca = [r for r in resultados if r[2] != 0]
    taxa = (sum(1 for r in base_seguranca if r[1] == "online") / len(base_seguranca)) if base_seguranca else 0.0
    limite = 0.20 if estado else 0.15
    protecao = len(base_seguranca) >= 100 and taxa < limite
    if protecao:
        print(f"saude_series: ATENCAO {taxa:.0%} das series online (limite {limite:.0%}); "
              "mantendo o estado anterior para nao esconder tudo", file=sys.stderr)
    else:
        for k, situacao, _prior in resultados:
            titulo = estado[k][0] if k in estado else _titulo_bloco(series[k])
            if situacao == "online":
                estado[k] = (titulo, 1, hoje)
            elif situacao == "offline":
                estado[k] = (titulo, 0, hoje)
            elif k in estado:
                # Duvida (timeout/rede): mantem o status anterior, mas testa de novo na proxima.
                estado[k] = (estado[k][0], estado[k][1], 0)
            else:
                # Serie nova sem resposta definitiva fica visivel e volta a ser testada.
                estado[k] = (titulo, 1, 0)
    # Guarda so o que ainda existe no catalogo atual (mais os que nao apareceram agora,
    # para nao perder estado se algum arquivo falhou o download numa execucao).
    _gravar_estado(caminho_estado, estado)

    offline = {k for k, v in estado.items() if v[1] == 0 and k in series}
    online = sum(1 for k in series if estado.get(k) and estado[k][1] == 1)
    ocultas = len(offline)
    print(f"saude_series: {online} series online, {ocultas} series ocultas de {len(series)}")

    if offline:
        mudou_blocos = _filtrar_blocos(pasta, offline)
        mudou_cat = _filtrar_catalogos(pasta, offline)
        mudou_m3u = _filtrar_m3u(pasta, offline)
        print(f"saude_series: filtrados {mudou_blocos} arquivos de episodios, "
              f"{len(mudou_cat)} catalogos e {len(mudou_m3u)} M3U8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
