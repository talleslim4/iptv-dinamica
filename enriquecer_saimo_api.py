#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Acrescenta os links da API do Saimo novo aos arquivos brutos do espelho (ramo filmes).

O site novo do Saimo nao publica mais indice.txt/filmes-*.txt, mas mantem a API de stream
(https://saimo-tv.com.br/api/stream) que resolve pelo ID do TMDB:

  filme:   ?tipo=movie&id=<tmdb>&versao=dub|leg
  episodio: ?tipo=series&id=<tmdb>&temporada=<t>&episodio=<e>&versao=dub|leg

O fichas.txt (que vem do aandradem/Central e de qualquer fonte no formato Saimo) ja traz o
ID do TMDB por titulo. Aqui os links da API entram como PRIMEIRA fonte de cada filme/episodio;
se a API nao tiver aquele titulo, o app cai sozinho para os servidores antigos que vierem depois.

Uso: python enriquecer_saimo_api.py <pasta_saida>
"""
from __future__ import annotations

import os
import re
import sys
import unicodedata

import ocultos

API = "https://saimo-tv.com.br/api/stream"


def _norm(titulo: str) -> str:
    t = unicodedata.normalize("NFD", titulo or "").strip().lower()
    t = "".join(c for c in t if unicodedata.category(c) != "Mn")
    t = re.sub(r"\s+", " ", t)
    return t


def _norm_sem_ano(titulo: str) -> str:
    return _norm(re.sub(r"\s*\((?:19|20)\d{2}\)\s*$", "", titulo or ""))


def ler_fichas(pasta: str):
    """Devolve mapas titulo -> id TMDB (exato e normalizado) para filmes e series."""
    exato_f, exato_s = {}, {}
    base_f, base_s = {}, {}
    caminho = os.path.join(pasta, "fichas.txt")
    if not os.path.exists(caminho):
        return (exato_f, base_f), (exato_s, base_s)
    with open(caminho, encoding="utf-8", errors="replace") as f:
        for linha in f:
            linha = linha.rstrip("\n")
            if not linha or linha.startswith("#") or linha.startswith("capa:"):
                continue
            c = linha.split("\t")
            if len(c) < 4 or c[0] not in ("f", "s"):
                continue
            titulo, ident = c[1].strip(), c[2].strip()
            if not titulo or not ident.isdigit() or int(ident) <= 0:
                continue
            exato = exato_f if c[0] == "f" else exato_s
            base = base_f if c[0] == "f" else base_s
            exato.setdefault(titulo, ident)
            base.setdefault(_norm(titulo), ident)
            base.setdefault(_norm_sem_ano(titulo), ident)
    return (exato_f, base_f), (exato_s, base_s)


def achar_id(exato: dict, base: dict, titulo: str):
    if titulo in exato:
        return exato[titulo]
    n = _norm(titulo)
    if n in base:
        return base[n]
    return base.get(_norm_sem_ano(titulo), "")


def _estado_ocultos(pasta: str) -> dict:
    caminho = os.path.join(pasta, "estado-links.txt")
    if not os.path.exists(caminho):
        return {}
    try:
        with open(caminho, encoding="utf-8", errors="replace") as f:
            return ocultos.ler_estado(f.read())
    except OSError:
        return {}


def enriquecer_filmes(pasta: str, exato: dict, base: dict) -> tuple[int, int]:
    arquivos = [n for n in os.listdir(pasta) if re.match(r"^filmes-.+\.txt$", n)]
    estado = _estado_ocultos(pasta)
    total, com_api = 0, 0
    for nome in arquivos:
        caminho = os.path.join(pasta, nome)
        saida = []
        mudou = False
        with open(caminho, encoding="utf-8", errors="replace") as f:
            for linha in f:
                bruta = linha.rstrip("\r\n")
                if not bruta or "\t" not in bruta:
                    saida.append(bruta)
                    continue
                c = bruta.split("\t")
                titulo = c[0].strip()
                ident = achar_id(exato, base, titulo)
                if ident:
                    total += 1
                achou_versao = False
                mudou_linha = False
                tem_link = False
                for i in range(1, len(c)):
                    campo = c[i]
                    if "=" not in campo:
                        continue
                    chave, valor = campo.split("=", 1)
                    k = chave.strip().lower()
                    if k not in ("dub", "leg"):
                        continue
                    original = valor.strip()
                    partes = [u.strip() for u in original.split(",") if u.strip()]
                    # Links que ja falharam (estado-links.txt) saem do espelho bruto tambem.
                    visiveis = [u for u in partes if not ocultos.oculto(estado, u)]
                    if len(visiveis) != len(partes):
                        mudou_linha = True
                    # So acrescenta na versao que o filme ja tem; nao inventa dublado/legendado.
                    if ident and visiveis:
                        api = f"{API}?tipo=movie&id={ident}&versao={k}"
                        if api not in visiveis:
                            visiveis.insert(0, api)
                            mudou_linha = True
                            achou_versao = True
                    if visiveis:
                        tem_link = True
                    novo = ",".join(visiveis)
                    if novo != original:
                        c[i] = f"{chave}={novo}"
                        mudou_linha = True
                if not tem_link:
                    mudou = True
                    continue
                if achou_versao:
                    com_api += 1
                if mudou_linha:
                    mudou = True
                saida.append("\t".join(c))
        if mudou:
            with open(caminho, "w", encoding="utf-8", newline="\n") as f:
                f.write("\n".join(saida) + ("\n" if saida else ""))
    return total, com_api


def _prepor_espaco(valor: str, api: str) -> str:
    """Acrescenta o link da API como primeiro de uma lista separada por espacos."""
    if not valor.strip():
        return valor
    partes = valor.split()
    if api in partes:
        return valor
    return api + " " + valor.strip()


def enriquecer_cat_filmes(pasta: str, exato: dict, base: dict) -> tuple[int, int]:
    """cat-f-*.txt (usado pelo Tizen/Samsung/LG): f, titulo, capa, dub(espacos), leg(espacos), selo."""
    arquivos = [n for n in os.listdir(pasta) if re.match(r"^cat-f-.+\.txt$", n)]
    total, com_api = 0, 0
    for nome in arquivos:
        caminho = os.path.join(pasta, nome)
        saida = []
        mudou = False
        with open(caminho, encoding="utf-8", errors="replace") as f:
            for linha in f:
                bruta = linha.rstrip("\r\n")
                c = bruta.split("\t")
                if len(c) < 5 or c[0] != "f":
                    saida.append(bruta)
                    continue
                total += 1
                titulo = c[1].strip()
                ident = achar_id(exato, base, titulo)
                if not ident:
                    saida.append(bruta)
                    continue
                mudou_linha = False
                for idx, ver in ((3, "dub"), (4, "leg")):
                    if c[idx].strip():
                        api = f"{API}?tipo=movie&id={ident}&versao={ver}"
                        novo = _prepor_espaco(c[idx], api)
                        if novo != c[idx]:
                            c[idx] = novo
                            mudou_linha = True
                if mudou_linha:
                    com_api += 1
                    mudou = True
                saida.append("\t".join(c))
        if mudou:
            with open(caminho, "w", encoding="utf-8", newline="\n") as f:
                f.write("\n".join(saida) + ("\n" if saida else ""))
    return total, com_api


def enriquecer_linhas(pasta: str, exato: dict, base: dict) -> tuple[int, int]:
    """linhas.txt (fileiras da tela inicial): fileira, f, titulo, capa, dub(espacos), leg(espacos), selo."""
    caminho = os.path.join(pasta, "linhas.txt")
    if not os.path.exists(caminho):
        return 0, 0
    saida = []
    mudou = False
    total, com_api = 0, 0
    with open(caminho, encoding="utf-8", errors="replace") as f:
        for linha in f:
            bruta = linha.rstrip("\r\n")
            c = bruta.split("\t")
            if len(c) < 6 or c[1] != "f":
                saida.append(bruta)
                continue
            total += 1
            titulo = c[2].strip()
            ident = achar_id(exato, base, titulo)
            if not ident:
                saida.append(bruta)
                continue
            mudou_linha = False
            for idx, ver in ((4, "dub"), (5, "leg")):
                if len(c) > idx and c[idx].strip():
                    api = f"{API}?tipo=movie&id={ident}&versao={ver}"
                    novo = _prepor_espaco(c[idx], api)
                    if novo != c[idx]:
                        c[idx] = novo
                        mudou_linha = True
            if mudou_linha:
                com_api += 1
                mudou = True
            saida.append("\t".join(c))
    if mudou:
        with open(caminho, "w", encoding="utf-8", newline="\n") as f:
            f.write("\n".join(saida) + ("\n" if saida else ""))
    return total, com_api


def enriquecer_series(pasta: str, exato: dict, base: dict) -> tuple[int, int]:
    arquivos = [n for n in os.listdir(pasta)
                if re.match(r"^series-.+-\d+\.txt$", n)]
    total, com_api = 0, 0
    for nome in arquivos:
        caminho = os.path.join(pasta, nome)
        saida = []
        mudou = False
        ident_atual = ""
        titulo_atual = ""
        with open(caminho, encoding="utf-8", errors="replace") as f:
            for linha in f:
                bruta = linha.rstrip("\r\n")
                if bruta.startswith("@"):
                    titulo_atual = bruta[1:].split("\t")[0].strip()
                    ident_atual = achar_id(exato, base, titulo_atual)
                    saida.append(bruta)
                    continue
                if not ident_atual or "\t" not in bruta:
                    saida.append(bruta)
                    continue
                c = bruta.split("\t")
                if len(c) < 4:
                    saida.append(bruta)
                    continue
                t, e, ver = c[0].strip(), c[1].strip(), c[2].strip().lower()
                if not (t.isdigit() and e.isdigit() and ver in ("dub", "leg")):
                    saida.append(bruta)
                    continue
                total += 1
                api = (f"{API}?tipo=series&id={ident_atual}&temporada={int(t)}"
                       f"&episodio={int(e)}&versao={ver}")
                links = c[3].strip()
                if api in links.split(","):
                    saida.append(bruta)
                    continue
                c[3] = api + (("," + links) if links else "")
                mudou = True
                com_api += 1
                saida.append("\t".join(c))
        if mudou:
            with open(caminho, "w", encoding="utf-8", newline="\n") as f:
                f.write("\n".join(saida) + ("\n" if saida else ""))
    return total, com_api


def main() -> int:
    pasta = sys.argv[1] if len(sys.argv) > 1 else "saida"
    if not os.path.isdir(pasta):
        print(f"pasta nao encontrada: {pasta}", file=sys.stderr)
        return 1
    (fx, fb), (sx, sb) = ler_fichas(pasta)
    tf, cf = enriquecer_filmes(pasta, fx, fb)
    tcat, ccat = enriquecer_cat_filmes(pasta, fx, fb)
    tlin, clin = enriquecer_linhas(pasta, fx, fb)
    ts, cs = enriquecer_series(pasta, sx, sb)
    print(f"API Saimo: filmes {cf}/{tf} linhas com link; cat-f {ccat}/{tcat}; "
          f"linhas {clin}/{tlin}; series {cs}/{ts} episodios/versoes com link")
    return 0


if __name__ == "__main__":
    sys.exit(main())
