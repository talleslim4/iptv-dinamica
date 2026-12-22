"""Guia de programação resumido para a grade "Agora / A seguir" do app.

Os guias públicos (XMLTV) de TV brasileira têm 1 a 8 MB: pesado demais para a TV box.
Aqui juntamos dois guias, guardamos só as próximas horas e gravamos ``saida/guia.txt``:

    @chave
    início<TAB>fim<TAB>título        (horários em segundos desde 1970, UTC)

A chave é o nome do canal normalizado por ``chave()``: o app Android calcula a mesma chave
para os seus canais (Guia.java), por isso as duas funções precisam ficar iguais.
"""

from __future__ import annotations

import calendar
import gzip
import os
import re
import sys
import time
import unicodedata
import urllib.request
import xml.etree.ElementTree as ET

# epgshare01 primeiro: tem offset correto (-0300) e grade que bate com os canais.
# epg.pw fica como reserva (rotula tudo como +0000, por isso sai 3h deslocado;
# só entra para canais que a epgshare01 não traz).
GUIAS = [
    "https://epgshare01.online/epgshare01/epg_ripper_BR1.xml.gz",
    "https://epg.pw/xmltv/epg_BR.xml",
]
ANTES = 30 * 60          # mantém o programa que começou até meia hora atrás
DEPOIS = 10 * 3600       # e as próximas 10 horas
DESCARTAR = {"hd", "fhd", "uhd", "sd", "4k", "h264", "h265", "hevc", "tv", "ao", "vivo", "oficial"}
REGIAO = re.compile(r"^[^/]{2,40}/[a-z]{2}\s+")


def partes(nome: str) -> list[str]:
    """'São Paulo/SP  Globo HD' -> ['globo']; 'Rede TV! (720p)' -> ['rede']. Igual ao Guia.java."""
    s = unicodedata.normalize("NFD", nome.lower())
    s = "".join(c for c in s if unicodedata.category(c) != "Mn")
    s = REGIAO.sub("", s.strip())
    s = re.sub(r"[\(\[][^\)\]]*[\)\]]", " ", s)
    s = s.replace("+", " plus ").replace("&", " e ")
    return [p for p in re.findall(r"[a-z0-9]+", s)
            if p not in DESCARTAR and not re.fullmatch(r"\d{3,4}p", p)]


def chave(nome: str) -> str:
    return "".join(partes(nome))


# Sufixos de praça/edição que o guia não tem: "Globo RJ", "SBT Nacional", "Band SP".
PRACAS = {"sp", "rj", "mg", "df", "rs", "pr", "ba", "pe", "ce", "go", "am", "pa", "sc", "es",
          "mt", "ms", "rn", "pb", "al", "se", "pi", "ma", "to", "ro", "ac", "ap", "rr",
          "brasilia", "nacional", "interior", "capital", "rio", "paulo", "sao"}


def candidatas(nome: str) -> list[str]:
    """Chaves a tentar no guia, da mais exata para a mais solta. Igual ao Guia.java."""
    p = partes(nome)
    while len(p) > 1 and p[-1] in PRACAS:
        p = p[:-1]
    c = ["".join(p)]
    if len(p) > 1 and p[0] in ("rede", "canal"):
        c.append("".join(p[1:]))
    if c[0].endswith("tv") and len(c[0]) > 4:
        c.append(c[0][:-2])
    return [k for k in c if k]


def baixar(url: str) -> bytes:
    pedido = urllib.request.Request(url, headers={"User-Agent": "iptv-dinamica/1.0"})
    for tentativa in range(3):
        try:
            with urllib.request.urlopen(pedido, timeout=120) as r:
                dados = r.read()
            return gzip.decompress(dados) if url.endswith(".gz") else dados
        except Exception as erro:  # noqa: BLE001 - rede instável: tenta de novo
            print(f"  {url}: {erro} (tentativa {tentativa + 1})", file=sys.stderr)
            time.sleep(5)
    return b""


def horario(texto: str, offset_forcado: int | None = None) -> int:
    """'20261221140000 -0300' -> segundos UTC. offset_forcado (segundos a leste
    de UTC, ex.: -10800 p/ Brasília) ignora o fuso do XML — usado no epg.pw, que
    rotula tudo como +0000 mesmo sendo horário de Brasília."""
    seg = calendar.timegm(time.strptime(texto[:14], "%Y%m%d%H%M%S"))
    if offset_forcado is not None:
        return seg - offset_forcado
    if len(texto) >= 20:
        sinal = -1 if texto[15] == "-" else 1
        seg -= sinal * (int(texto[16:18]) * 3600 + int(texto[18:20]) * 60)
    return seg


def main() -> int:
    saida = sys.argv[1] if len(sys.argv) > 1 else "saida"
    os.makedirs(saida, exist_ok=True)
    agora = int(time.time())
    guia: dict[str, list[tuple[int, int, str]]] = {}
    for url in GUIAS:
        dados = baixar(url)
        if not dados:
            continue
        raiz = ET.fromstring(dados)
        offset = -10800 if "epg.pw" in url else None  # epg.pw: forçar Brasília
        # id do canal no XML -> chaves dos nomes dele (o 1º guia tem preferência)
        novas: dict[str, set[str]] = {}
        for canal in raiz.iter("channel"):
            chaves = {chave(n.text or "") for n in canal.iter("display-name")} - {""}
            chaves = {k for k in chaves if k not in guia}
            if chaves:
                novas[canal.get("id")] = chaves
        progs: dict[str, list[tuple[int, int, str]]] = {}
        for p in raiz.iter("programme"):
            ident = p.get("channel")
            if ident not in novas:
                continue
            try:
                ini, fim = horario(p.get("start", ""), offset), horario(p.get("stop", ""), offset)
            except ValueError:
                continue
            if fim < agora - ANTES or ini > agora + DEPOIS:
                continue
            titulo = (p.findtext("title") or "").strip().replace("\t", " ").replace("\n", " ")
            if titulo:
                progs.setdefault(ident, []).append((ini, fim, titulo))
        n = 0
        for ident, lista in progs.items():
            lista.sort()
            for k in novas[ident]:
                if k not in guia:
                    guia[k] = lista
                    n += 1
        print(f"{url}: {n} chaves com programação")
    if len(guia) < 30:
        print("guia quase vazio: nada gravado", file=sys.stderr)
        return 1
    linhas = [str(agora)]
    for k in sorted(guia):
        linhas.append("@" + k)
        linhas.extend(f"{i}\t{f}\t{t}" for i, f, t in guia[k])
    with open(os.path.join(saida, "guia.txt"), "w", encoding="utf-8", newline="\n") as arq:
        arq.write("\n".join(linhas) + "\n")
    print(f"guia: {len(guia)} canais, {len(linhas)} linhas")
    return 0


if __name__ == "__main__":
    sys.exit(main())
