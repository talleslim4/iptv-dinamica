#!/usr/bin/env python3
"""Corrige titulos em que o numero do proprio titulo virou ano (ex.: Blade Runner 2099).

O site a montante (aandradem/Central) separa "Titulo (AAAA)" usando qualquer numero
no fim do nome. Assim "Blade Runner 2049" vira "Blade Runner (2049)", "Blade Runner
2099" vira ano 2099, "Mulher-Maravilha 1984" vira "Mulher-Maravilha (1984)" etc.

Este modulo:
  - devolve o numero para o titulo e tira o ano errado;
  - junta as fontes das linhas duplicadas (ex.: "Blade Runner (2049)" + "Blade Runner
    2049 (2017)") numa linha so com o titulo e o ano corretos;
  - mantem uma lista curta de correcoes conhecidas (ano real de cada titulo);
  - corrige fichas.txt (capa/id TMDB) e os cabecalhos dos blocos de episodios.
"""
from __future__ import annotations

import datetime
import re

ANO_FIM = re.compile(r"^(.*?)\s*\((\d{4})\)\s*$")
HOJE = datetime.date.today().year

# Titulos de filmes que precisam de correcao manual: bruto -> titulo canonico completo.
FILMES_MAPA = {
    "(2007)": "2007",
    "De Roger Corman Corrida Mortal (2050)": "De Roger Corman Corrida Mortal 2050 (2017)",
    "OUTRA CHANCE VOLTEI PARA (2002)": "Outra Chance: Voltei para 2002",
    "OUTRA CHANCE VOLTEI PARA 2002 (2)": "Outra Chance: Voltei para 2002",
}
# Fichas (capa/id TMDB) ruins que nao devem ser reaproveitadas.
FILMES_FICHA_REMOVER = {
    "(2007)",
    "OUTRA CHANCE VOLTEI PARA (2002)",
    "OUTRA CHANCE VOLTEI PARA 2002 (2)",
    "A Rebeli\u00e3o de (1907)",
    "Blade Runner (2049)",
    "Fantasia (2000)",
    "Mar\u00e7o de (1968)",
    "Massacre (1976)",
    "M\u00e9xico (1986)",
    "Mulher-Maravilha (1984)",
    "Sequestro (1971)",
}

# Series: titulo bruto -> (titulo canonico, ano real) ou None para remover a linha fantasma.
SERIES_MAPA = {
    "Berlim": ("Berlim", "2023"),
    "Berlim: 1945": ("Berlim: 1945", "2020"),
    "Blade Runner": None,                       # duplicata fantasma de "Blade Runner 2099"
    "Blade Runner 2099": ("Blade Runner 2099", "2026"),
    "Brasil": ("Brasil 2050", "2025"),
    "DEMON LORD": ("Demon Lord 2099", "2024"),
    "Ghost in the Shell- SAC_": ("Ghost in the Shell: SAC_2045", "2020"),
    "Night Head 2041": ("Night Head 2041", "2021"),
}
SERIES_FICHA_RENOMEAR = {
    "Brasil": "Brasil 2050",
    "DEMON LORD": "Demon Lord 2099",
    "Ghost in the Shell- SAC_": "Ghost in the Shell: SAC_2045",
}
SERIES_FICHA_REMOVER = {"Blade Runner"}


def _fundir_campos(destino: dict, resto: str) -> None:
    """Junta campos dub=..., leg=... de duas linhas brutas sem repetir links."""
    for campo in resto.split("\t"):
        if not campo.strip():
            continue
        chave, igual, valor = campo.partition("=")
        if not igual:
            dest = destino.setdefault(("_", campo.strip()), [])
            if campo.strip() not in dest:
                dest.append(campo.strip())
            continue
        k = chave.strip().lower()
        toks = destino.setdefault(k, [])
        for tok in valor.split(","):
            tok = tok.strip()
            if tok and tok not in toks:
                toks.append(tok)


def _linha_de_campos(titulo: str, campos: dict) -> str:
    partes = [titulo]
    for k, toks in campos.items():
        if isinstance(k, tuple):
            for t in toks:
                partes.append(t)
        else:
            partes.append(k + "=" + ",".join(toks))
    return "\t".join(partes)


def _preparar_filmes(entradas: dict[str, str]):
    """Returns (textos_corrigidos, mapa bruto->canonico)."""
    brutos = []  # (arquivo, titulo, resto)
    titulos = set()
    for arquivo, texto in entradas.items():
        for linha in texto.splitlines():
            if not linha.strip():
                continue
            titulo, tab, resto = linha.partition("\t")
            titulo = titulo.strip()
            if not titulo:
                continue
            brutos.append((arquivo, titulo, resto if tab else ""))
            titulos.add(titulo)

    mapa = dict(FILMES_MAPA)

    # Indice dos titulos corretos: "Base NUMERO (ano)" -> (Base, NUMERO).
    stems: dict[tuple[str, str], list[str]] = {}
    for titulo in titulos:
        m = ANO_FIM.match(titulo)
        if not m:
            continue
        stem = m.group(1).strip()
        mm = re.match(r"^(.*?)[\s:_-]+(\d{4})$", stem)
        if mm:
            stems.setdefault((mm.group(1).strip(), mm.group(2)), []).append(titulo)

    # Phantom "Base (AAAA)" quando existe "Base AAAA (ano_real)" na mesma base.
    for titulo in sorted(titulos):
        if titulo in mapa:
            continue
        m = ANO_FIM.match(titulo)
        if not m:
            continue
        base, numero = m.group(1).strip(), m.group(2)
        if not base:
            continue
        futuristico = int(numero) > HOJE + 2
        candidatos = stems.get((base, numero), [])
        if futuristico or candidatos:
            if candidatos:
                mapa[titulo] = sorted(candidatos, key=lambda t: (len(t), t))[0]
            else:
                # Sem duplicata conhecida: devolve o numero ao titulo e deixa sem ano
                # (ou o mapa manual acima corrige o ano).
                mapa[titulo] = f"{base} {numero}"

    # Agrupa e funde as linhas por titulo canonico.
    registros: dict[str, dict] = {}
    ordem: list[str] = []
    arquivo_de: dict[str, str] = {}
    for arquivo, titulo, resto in brutos:
        canonico = mapa.get(titulo, titulo)
        if canonico not in registros:
            registros[canonico] = {}
            ordem.append(canonico)
            arquivo_de[canonico] = arquivo
        if titulo == canonico:
            # A linha correta tem prioridade na ordem dos links.
            antigos = registros[canonico]
            novos: dict = {}
            _fundir_campos(novos, resto)
            for k, toks in antigos.items():
                dest = novos.setdefault(k, [])
                for t in toks:
                    if t not in dest:
                        dest.append(t)
            registros[canonico] = novos
        else:
            _fundir_campos(registros[canonico], resto)

    saida = {arquivo: [] for arquivo in entradas}
    for titulo in ordem:
        arquivo = arquivo_de[titulo]
        saida.setdefault(arquivo, []).append(_linha_de_campos(titulo, registros[titulo]))
    return ({a: "\n".join(ls) + ("\n" if ls else "") for a, ls in saida.items()}, mapa)


def corrigir_filmes_arquivos(entradas: dict[str, str]):
    """Corrige todos os filmes-LETRA.txt de uma vez. Devolve (entradas_corrigidas, mapa)."""
    return _preparar_filmes(entradas)


def _corrigir_linha_serie(titulo: str, ano: str, titulos: set[str]) -> tuple[str, str] | None:
    if titulo in SERIES_MAPA:
        valor = SERIES_MAPA[titulo]
        return valor  # None = remover
    ano_novo = ano
    if ano.isdigit():
        # Numero do fim do titulo usado como ano (ex.: "Berlim: 1945", "Night Head 2041").
        if re.search(r"(?:^|[^0-9])" + re.escape(ano) + r"\s*$", titulo):
            ano_novo = ""
        # Duplicata fantasma: "Blade Runner" 2099 quando existe "Blade Runner 2099".
        if int(ano) > HOJE + 2:
            base = re.escape(titulo)
            if any(t != titulo and re.match(r"^" + base + r"[\s:_-]+" + re.escape(ano) + r"\b", t)
                   for t in titulos):
                return None
            if ano_novo == ano:
                ano_novo = ""
    return titulo, ano_novo


def corrigir_series_arquivos(entradas: dict[str, str]) -> dict[str, str]:
    """Corrige series-LETRA.txt (titulo, ano) em todos os arquivos."""
    titulos = set()
    for texto in entradas.values():
        for linha in texto.splitlines():
            c = linha.split("\t")
            if c and c[0].strip():
                titulos.add(c[0].strip())
    saida = {}
    for arquivo, texto in entradas.items():
        linhas = []
        for linha in texto.splitlines():
            if not linha.strip():
                continue
            c = linha.split("\t")
            titulo = c[0].strip()
            ano = c[1].strip() if len(c) > 1 else ""
            corrigido = _corrigir_linha_serie(titulo, ano, titulos)
            if corrigido is None:
                continue
            novo_titulo, novo_ano = corrigido
            if len(c) < 2:
                c = [novo_titulo, novo_ano] + c[1:]
            else:
                c[0], c[1] = novo_titulo, novo_ano
            linhas.append("\t".join(c))
        saida[arquivo] = "\n".join(linhas) + ("\n" if linhas else "")
    return saida


def corrigir_fichas_texto(texto: str, mapa_filmes: dict[str, str] | None = None) -> str:
    """Corrige fichas.txt: tira fichas erradas de fantasmas e renomeia titulos corrigidos."""
    mapa = mapa_filmes or {}
    linhas = []
    for linha in texto.splitlines():
        if not linha.strip():
            continue
        c = linha.split("\t")
        if len(c) < 2 or c[0] not in ("f", "s"):
            linhas.append(linha)
            continue
        tipo, titulo = c[0], c[1].strip()
        if tipo == "f":
            if titulo in FILMES_FICHA_REMOVER:
                continue
            if titulo in mapa:
                canonico = mapa[titulo]
                if canonico in FILMES_FICHA_REMOVER:
                    continue
                c[1] = canonico
        else:
            if titulo in SERIES_FICHA_REMOVER:
                continue
            if titulo in SERIES_FICHA_RENOMEAR:
                c[1] = SERIES_FICHA_RENOMEAR[titulo]
        linhas.append("\t".join(c))
    return "\n".join(linhas) + ("\n" if linhas else "")


def corrigir_episodios_texto(texto: str) -> str:
    """Corrige cabecalhos @Titulo[TAB ano] dos blocos de episodios e remove fantasmas."""
    saida = []
    removendo = False
    for linha in texto.splitlines():
        if linha.startswith("@"):
            c = linha[1:].split("\t")
            titulo = c[0].strip()
            removendo = False
            if titulo in SERIES_MAPA:
                valor = SERIES_MAPA[titulo]
                if valor is None:
                    removendo = True
                    continue
                novo_titulo, novo_ano = valor
                c[0] = novo_titulo
                if len(c) >= 2:
                    c[1] = novo_ano
                else:
                    c.append(novo_ano)
                saida.append("@" + "\t".join(c))
                continue
            saida.append(linha)
            continue
        if removendo:
            continue
        saida.append(linha)
    return "\n".join(saida) + ("\n" if saida else "")
