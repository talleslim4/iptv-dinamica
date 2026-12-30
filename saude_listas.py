#!/usr/bin/env python3
"""Vigia as listas que os apps leem sem reinstalar nada.

Roda de hora em hora no GitHub Actions. Se o catálogo/playlist ficar velho ou com
muitos links mortos, se o espelho de filmes perder algum arquivo ou se o
docs/fontes.json ficar apontando só para endereços fora do ar, dispara o workflow
certo (catalogo, filmes ou fontes) para se corrigir sozinho.
"""
from __future__ import annotations

import concurrent.futures
import json
import os
import re
import sys
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from urllib.error import HTTPError, URLError

ROOT = Path(__file__).resolve().parent
REPO = os.environ.get("GITHUB_REPOSITORY", "talleslim4/iptv-dinamica")
TOKEN = os.environ.get("GITHUB_TOKEN", "")
UA = "Mozilla/5.0 (Linux; Android TV) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36"
MIN_CANAIS = 80
MAX_IDADE_CATALOGO_H = 6
MAX_IDADE_ESPELHO_H = 36
MAX_FALHAS_AMOSTRA = 0.35

DISPAROS = {
    "catalogo": ".github/workflows/catalogo.yml",
    "filmes": ".github/workflows/filmes.yml",
    "fontes": ".github/workflows/fontes.yml",
}


def log(msg: str) -> None:
    print(msg, flush=True)


def baixar(url: str, limite: int = 200_000, timeout: int = 10, faixa: bool = False):
    """Devolve (status, texto) ou (None, '') sem deixar exceção derrubar o vigia."""
    headers = {"User-Agent": UA, "Accept": "*/*"}
    if faixa:
        headers["Range"] = "bytes=0-2047"
    req = urllib.request.Request(url, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            dados = r.read(limite)
            return r.status, dados.decode("utf-8", "replace")
    except HTTPError as e:
        return e.code, ""
    except (URLError, TimeoutError, OSError, ValueError):
        return None, ""


def api(caminho: str, metodo: str = "GET", corpo=None):
    if not TOKEN:
        return None
    url = f"https://api.github.com/repos/{REPO}/{caminho}"
    dados = json.dumps(corpo).encode("utf-8") if corpo is not None else None
    req = urllib.request.Request(url, data=dados, method=metodo)
    req.add_header("Authorization", f"Bearer {TOKEN}")
    req.add_header("Accept", "application/vnd.github+json")
    req.add_header("X-GitHub-Api-Version", "2022-11-28")
    req.add_header("User-Agent", "iptv-dinamica-saude")
    if dados is not None:
        req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req, timeout=20) as r:
            texto = r.read().decode("utf-8", "replace")
            return json.loads(texto) if texto else {}
    except (HTTPError, URLError, TimeoutError, OSError, ValueError) as e:
        log(f"  API {caminho}: {e}")
        return None


def workflow_rodando(arquivo: str) -> bool:
    dados = api(f"actions/workflows/{Path(arquivo).name}/runs?per_page=1")
    if not isinstance(dados, dict) or not dados.get("workflow_runs"):
        return False
    return dados["workflow_runs"][0].get("status") in (
        "queued", "in_progress", "waiting", "pending", "requested")


def alertar(titulo: str, corpo: str) -> None:
    """Quando não há mais fonte automática para tentar, abre um issue no GitHub (avisa o dono)."""
    prefixo = f"[Listas] {titulo}"
    log(f"  !! ALERTA: {prefixo}")
    if not TOKEN:
        log("     (sem GITHUB_TOKEN: só simulação)")
        return
    abertos = api("issues?state=open&per_page=100")
    if isinstance(abertos, list):
        for issue in abertos:
            if str(issue.get("title", "")).startswith(prefixo):
                log("     issue já existe; não repete")
                return
    resp = api("issues", metodo="POST", corpo={"title": prefixo, "body": corpo})
    if resp is None:
        log("     falhou ao abrir issue")
    else:
        log("     issue aberto para avisar o dono")
    # Opcional: se houver um webhook configurado no secret ALERTA_WEBHOOK, manda um aviso imediato
    # (Slack/Discord/ntfy/Google Chat aceitam JSON com "text"/"content").
    webhook = os.environ.get("ALERTA_WEBHOOK", "").strip()
    if webhook:
        import urllib.request
        try:
            msg = prefixo + "\n" + corpo
            dados = json.dumps({"text": msg, "content": msg}).encode("utf-8")
            req = urllib.request.Request(webhook, data=dados, headers={"Content-Type": "application/json"})
            with urllib.request.urlopen(req, timeout=15):
                pass
            log("     webhook avisado")
        except Exception as erro:  # noqa: BLE001
            log(f"     webhook falhou: {erro}")


def disparar(nome: str, motivo: str) -> bool:
    arquivo = DISPAROS[nome]
    log(f"  -> disparar {nome} ({motivo})")
    if not TOKEN:
        log("     (sem GITHUB_TOKEN: só simulação)")
        return True
    if workflow_rodando(arquivo):
        log("     já existe execução em andamento; não duplica")
        return True
    resp = api(f"actions/workflows/{Path(arquivo).name}/dispatches",
               metodo="POST", corpo={"ref": "main"})
    if resp is None:
        log("     falhou ao disparar")
        alertar(f"não consegui iniciar o workflow {nome}",
                f"O vigia tentou rodar `{arquivo}` e a API recusou.\n\nMotivo detectado: {motivo}")
        return False
    log("     disparado")
    return True


def idade_horas_iso(texto: str) -> float | None:
    try:
        quando = datetime.fromisoformat(texto.strip().replace("Z", "+00:00"))
        if quando.tzinfo is None:
            quando = quando.replace(tzinfo=timezone.utc)
        return (datetime.now(timezone.utc) - quando).total_seconds() / 3600
    except ValueError:
        return None


def checar_catalogo() -> None:
    log("Catálogo de canais:")
    catalogo = (ROOT / "catalogo.txt").read_text(encoding="utf-8", errors="replace")
    canais = len(re.findall(r"(?m)^canal: ", catalogo))
    playlist = (ROOT / "docs" / "playlist.m3u").read_text(encoding="utf-8", errors="replace")
    entradas = re.findall(r"(?m)^#EXTINF[^\n]*\n(https?://\S+)", playlist)
    log(f"  catalogo: {canais} canais; playlist: {len(entradas)} canais")
    disparos = []
    if canais < MIN_CANAIS or len(entradas) < MIN_CANAIS:
        disparos.append("poucos canais no catálogo/playlist")

    if TOKEN:
        commits = api("commits?path=catalogo.txt&per_page=1")
        idade = None
        if isinstance(commits, list) and commits:
            idade = idade_horas_iso(commits[0]["commit"]["committer"]["date"])
        if idade is not None:
            log(f"  última atualização há {idade:.1f} h")
            if idade > MAX_IDADE_CATALOGO_H:
                disparos.append(f"catálogo com {idade:.1f} h sem atualizar")
        else:
            log("  não consegui ler a data do último commit do catálogo")

    # Amostra dos primeiros e de alguns espalhados pela playlist.
    if entradas:
        passo = max(1, len(entradas) // 20)
        amostra = list(dict.fromkeys(entradas[:10] + entradas[::passo][:20]))[:30]

        def vivo(url: str) -> bool:
            status, texto = baixar(url, limite=2048, timeout=6, faixa=True)
            if status not in (200, 206):
                return False
            return "<html" not in texto[:200].lower()

        with concurrent.futures.ThreadPoolExecutor(max_workers=10) as pool:
            ok = sum(1 for x in pool.map(vivo, amostra) if x)
        falhas = 1 - ok / len(amostra)
        log(f"  amostra de links: {ok}/{len(amostra)} vivos")
        if falhas > MAX_FALHAS_AMOSTRA:
            disparos.append(f"{ok}/{len(amostra)} da amostra responderam")

    if disparos:
        disparar("catalogo", "; ".join(disparos))
    else:
        log("  ok")


def checar_fontes() -> None:
    log("docs/fontes.json:")
    fontes = json.loads((ROOT / "docs" / "fontes.json").read_text(encoding="utf-8"))
    problema = []
    for tipo in ("canais", "filmes"):
        arquivo, marca = ("catalogo.txt", "canal:") if tipo == "canais" else ("indice.txt", "base:")
        respostas = []
        for base in fontes.get(tipo, []):
            status, texto = baixar(base.rstrip("/") + "/" + arquivo, limite=300_000)
            respostas.append((base, status == 200 and marca in texto))
        log(f"  {tipo}: {[(b, ok) for b, ok in respostas]}")
        if not any(ok for _, ok in respostas):
            problema.append(f"nenhum endereço de {tipo} respondeu")
        elif not respostas[0][1]:
            problema.append(f"primeiro endereço de {tipo} caiu")
    if problema:
        ok = disparar("fontes", "; ".join(problema))
        if any("nenhum endereço" in p for p in problema):
            alertar("fontes.json sem nenhum endereço vivo",
                    "Nenhum endereço de canais/filmes em docs/fontes.json respondeu agora.\n\n"
                    + "\n".join(problema))
    else:
        log("  ok")


def fonte_filmes_externa_viva() -> bool:
    """Algum endereço externo de filmes em docs/fontes.json está servindo indice.txt?"""
    try:
        fontes = json.loads((ROOT / "docs" / "fontes.json").read_text(encoding="utf-8"))
    except Exception:
        return False
    for base in fontes.get("filmes", []):
        if ("raw.githubusercontent.com/talleslim4/iptv-dinamica/" in base
                or "talleslim4.github.io/iptv-dinamica" in base):
            continue
        status, texto = baixar(base.rstrip("/") + "/indice.txt", limite=50_000, timeout=12)
        if status == 200 and "base:" in texto:
            return True
    return False


def checar_espelho_filmes() -> None:
    log("Espelho de filmes (ramo filmes):")
    base = "https://raw.githubusercontent.com/talleslim4/iptv-dinamica/filmes/"
    essenciais = [
        ("indice.txt", lambda t: "base:" in t),
        ("linhas.txt", lambda t: len(t) > 1000),
        ("fichas.txt", lambda t: len(t) > 1000),
        ("filmes-A.txt", lambda t: len(t) > 1000),
        ("series.txt", lambda t: len(t) > 1000),
        ("series-A-0.txt", lambda t: len(t) > 100),
    ]
    ruins = []
    for nome, teste in essenciais:
        status, texto = baixar(base + nome, limite=300_000, timeout=15)
        if status != 200 or not teste(texto):
            ruins.append(nome)
    log(f"  arquivos ok: {len(essenciais) - len(ruins)}/{len(essenciais)}"
        + (f"; faltando/ruins: {ruins}" if ruins else ""))
    if ruins:
        # Só dá para reconstruir se algum site/fonte externa de filmes estiver no ar agora.
        if fonte_filmes_externa_viva():
            disparar("filmes", f"espelho incompleto ({', '.join(ruins)})")
        else:
            log("  fonte externa de filmes também está fora; mantendo a última cópia boa")
            if "indice.txt" in ruins or "fichas.txt" in ruins or "series.txt" in ruins:
                alertar("espelho de filmes incompleto e sem fonte externa viva",
                        f"Arquivos ruins no ramo filmes: {', '.join(ruins)}.\n"
                        "Nenhum candidato externo de filmes em docs/fontes.json respondeu indice.txt, "
                        "então não há como reconstruir agora.")
    if not TOKEN:
        return
    dados = api("commits?sha=filmes&per_page=1")
    if isinstance(dados, list) and dados:
        data = dados[0]["commit"]["committer"]["date"]
        idade = idade_horas_iso(data)
        if idade is not None and idade > MAX_IDADE_ESPELHO_H:
            if fonte_filmes_externa_viva():
                disparar("filmes", f"espelho com {idade:.0f} h sem atualizar e fonte externa no ar")
            else:
                log(f"  espelho com {idade:.0f} h (fonte externa de filmes continua fora)")


def main() -> int:
    for funcao in (checar_catalogo, checar_fontes, checar_espelho_filmes):
        try:
            funcao()
        except Exception as erro:  # noqa: BLE001 - uma checagem não derruba as outras
            log(f"  ERRO na checagem {funcao.__name__}: {erro}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
