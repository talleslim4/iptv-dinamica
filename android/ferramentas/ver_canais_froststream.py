#!/usr/bin/env python3
"""Lista os canais ao vivo de um addon Stremio (ex.: FrostStream) e estima quais sao
brasileiros ou em portugues do Brasil.

Uso:
    python ver_canais_froststream.py "https://.../manifest.json"
    python ver_canais_froststream.py                 (le a variavel FROSTSTREAM_MANIFEST)

O link e o seu link pessoal do painel do FrostStream. O script nao guarda nem imprime
o link. Ele le o manifest, busca o catalogo "tv" (sem genero e em cada genero listado)
e classifica cada canal pelo nome/categoria:

    BR                      emissora brasileira conhecida (Globo, SBT, Record, Band...)
    PT-BR provavel          nome em portugues, sem marca conhecida
    Internacional           marca estrangeira (HBO, ESPN, Discovery, Warner...)
    Estrangeiro provavel    nome com pistas fortes de ingles
    Indefinido              sem pista suficiente

A classificacao olha so o catalogo do addon (nome, categoria, descricao). Nao abre o
stream de cada canal, entao nao garante o idioma do audio: canais internacionais
costumam estar dublados em pt-BR.
"""
from __future__ import annotations

import argparse
import csv
import json
import os
import re
import sys
import unicodedata
import urllib.parse
import urllib.request

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

# Emissoras/canais brasileiros (nome normalizado, sem acento e minusculo).
BR_PADROES = [
    r"\bglobo\b", r"\bglobos?at\b", r"\bglobonews\b", r"\bglobo news\b", r"\bgnt\b", r"\bmultishow\b",
    r"\bspor ?t?v\b", r"\bsport ?v\b", r"\bspor tv\b", r"\bcombate\b", r"\bpremiere\b", r"\btelecine\b",
    r"\bmegapix\b", r"\bbis\b", r"\boff\b", r"\bfutura\b", r"\bsesc ?tv\b", r"\bcurta\b",
    r"\btv brasil\b", r"\brede minas\b", r"\btv cultura\b", r"\bcultura\b", r"\brede vida\b",
    r"\bcancao nova\b", r"\baparecida\b", r"\bpai eterno\b", r"\bevangelizar\b",
    r"\bseculo 21\b", r"\brede gospel\b", r"\bboa vontade\b", r"\brit\b", r"\btv universal\b",
    r"\brecord\b", r"\brecord news\b", r"\bsbt\b", r"\bband\b", r"\bband ?news\b", r"\bbandsports\b",
    r"\bband sports\b", r"\brede ?tv\b", r"\brede gazeta\b", r"\bgazeta\b", r"\bjovem pan\b",
    r"\bcnn brasil\b", r"\btv carioca\b", r"\brit tv\b", r"\brede super\b",
    r"\bsbt (rj|sp|mg)\b", r"\brecord (rj|mg|sp)\b", r"\bband (rj|mg|sp)\b",
    r"\brpc\b", r"\bnsc\b", r"\binter ?tv\b", r"\beptv\b", r"\banhanguera\b",
    r"\bverdes mares\b", r"\btv diario\b", r"\btv senado\b", r"\btv camara\b",
    r"\btv justica\b", r"\btv escola\b", r"\bcanal saude\b", r"\bcanal rural\b", r"\bcanal do boi\b",
    r"\bterraviva\b", r"\bagromais\b", r"\bfish tv\b", r"\bshoptime\b", r"\bpolishop\b",
    r"\bcaze ?tv\b", r"\bdesimpedidos\b", r"\bgoat\b", r"\btnt sports\b", r"\bespn brasil\b",
    r"\btv aparecida\b", r"\btv evangelizar\b", r"\btv pai eterno\b", r"\brede seculo\b",
]

# Marcas/canais estrangeiros (mesmo quando o audio e dublado em pt-BR).
INTL_PADROES = [
    r"\bhbo\b", r"\bhbo (max|plus|family|2|mundo|xtreme|signature|pop|mundi)\b", r"\bespn\b", r"\bespn ?\d\b",
    r"\bdiscovery\b", r"\bwarner\b", r"\bwarner channel\b", r"\btnt\b", r"\bspace\b",
    r"\bstudio universal\b", r"\buniversal\b", r"\bfx\b", r"\bstar channel\b", r"\bsony\b", r"\baxn\b",
    r"\bamc\b", r"\ba&e\b", r"\blifetime\b", r"\bhistory\b", r"\bhistory channel\b",
    r"\bparamount\b", r"\bnational geographic\b", r"\bnat geo\b", r"\bcartoon network\b",
    r"\bnickelodeon\b", r"\bnick jr\b", r"\bdisney\b", r"\banimal planet\b", r"\btlc\b", r"\bhgtv\b",
    r"\bfood network\b", r"\btravel\b", r"\bscience\b", r"\binvestigation discovery\b",
    r"\bmtv\b", r"\bcomedy central\b", r"\bsyfy\b", r"\be!\b", r"\bsundance\b",
    r"\bfox\b", r"\bfox sports\b", r"\bfox life\b", r"\bdreamworks\b",
]

# Palavras em portugues que indicam canal em pt-BR.
PT_PALAVRAS = [
    "canal", "canais", "rede", "noticias", "noticia", "esportes", "esporte", "filmes", "filme",
    "series", "serie", "documentarios", "documentario", "entretenimento", "infantil", "abertos",
    "aberto", "brasil", "brasileira", "brasileiro", "novela", "novelinhas", "radio", "jornal",
    "mundo", "cultura", "agora", "hoje", "bom dia", "programa", "musica", "saude", "educacao",
    "politica", "economia", "agro", "sertanejo", "gospel", "crista", "evangelica", "ao vivo",
    "sorteio", "shows", "cozinha", "receitas", "viagem", "viagens", "natureza", "criancas",
]
EN_PALAVRAS = [
    "news", "sports", "movies", "movie", "channel", "network", "live", "world", "music", "kids",
    "home", "garden", "travel", "food", "science", "history", "family", "comedy", "action",
    "cinema", "classics", "reality", "series", "hits", "gold", "plus", "max", "premium",
]

ORDEM_CLASSES = ("BR", "PT-BR provavel", "Internacional", "Estrangeiro provavel", "Indefinido")


def normalizar(texto: str) -> str:
    t = unicodedata.normalize("NFD", (texto or "").lower())
    t = "".join(c for c in t if unicodedata.category(c) != "Mn")
    return re.sub(r"\s+", " ", t).strip()


def tem_acento(texto: str) -> bool:
    return any(unicodedata.category(c) == "Mn" for c in unicodedata.normalize("NFD", texto or ""))


def classificar(nome: str, categoria: str, descricao: str = "") -> tuple[str, str]:
    """Devolve (classificacao, motivo). Marcas sao procuradas so no nome/descricao do
    canal (a categoria nao define a marca: um canal 'Discovery' pode estar na categoria
    'HBO' do addon). A categoria entra apenas como pista de portugues ('Canais Abertos')."""
    texto = " ".join(x for x in (nome, descricao) if x)
    n = normalizar(texto)

    for p in BR_PADROES:
        m = re.search(p, n)
        if m:
            return "BR", "emissora brasileira: " + m.group(0).strip()
    for p in INTL_PADROES:
        m = re.search(p, n)
        if m:
            return "Internacional", "marca estrangeira: " + m.group(0).strip()

    # Palavras em portugues valem pelo nome/descricao do canal. A categoria do addon
    # ("Noticias", "Esportes", "Entretenimento"...) e sempre em portugues, mesmo para
    # canal estrangeiro; por isso so "Canais Abertos" entra como pista abaixo.
    pontos = 0
    motivos = []
    for w in PT_PALAVRAS:
        if re.search(r"(?<![a-z])" + re.escape(w) + r"(?![a-z])", n):
            pontos += 1
            motivos.append("pt: " + w)
            break
    if tem_acento(texto):
        pontos += 1
        motivos.append("acento pt-BR")
    for w in EN_PALAVRAS:
        if re.search(r"(?<![a-z])" + re.escape(w) + r"(?![a-z])", n):
            pontos -= 1
            motivos.append("en: " + w)
            break

    cat = normalizar(categoria)
    if "abertos" in cat or "aberto" in cat:
        pontos += 1
        motivos.append("categoria Canais Abertos")

    if pontos >= 1:
        return "PT-BR provavel", "; ".join(motivos)
    if pontos <= -1:
        return "Estrangeiro provavel", "; ".join(motivos)
    return "Indefinido", "; ".join(motivos) or "sem pista no nome/categoria"


def http_json(url: str):
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "application/json, */*"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read().decode("utf-8", "replace"))


def base_do_manifest(link: str) -> str:
    link = link.strip()
    if not re.match(r"^https?://", link, re.I):
        link = "https://" + link
    sem_query = link.split("?", 1)[0]
    if sem_query.lower().endswith("manifest.json"):
        base = sem_query[: -len("manifest.json")]
    else:
        base = sem_query if sem_query.endswith("/") else sem_query + "/"
    return base


def _fundir(canais: dict, metas, genero: str) -> None:
    for x in metas or []:
        if not isinstance(x, dict):
            continue
        cid = str(x.get("id") or "").strip()
        if not cid:
            continue
        item = canais.setdefault(cid, {"id": cid, "nome": "", "categoria": genero, "descricao": ""})
        if x.get("name") and not item["nome"]:
            item["nome"] = str(x.get("name")).strip()
        if x.get("description") and not item["descricao"]:
            item["descricao"] = str(x.get("description")).strip()
        if genero and not item.get("categoria"):
            item["categoria"] = genero
        if genero and item.get("_sem_genero"):
            item["categoria"] = genero
            item["_sem_genero"] = False


def coletar_canais(link: str):
    """Le o manifest e os catalogos tv; devolve (manifest, canais, erros)."""
    manifest = http_json(link)
    base = base_do_manifest(link)
    canais: dict[str, dict] = {}
    erros: list[str] = []
    listas = [c for c in (manifest.get("catalogs") or []) if isinstance(c, dict) and c.get("type") == "tv"]
    if not listas:
        raise SystemExit("O addon nao declara nenhum catalogo do tipo tv (canais ao vivo).")

    for cat in listas:
        cid = str(cat.get("id") or "")
        nome_cat = cat.get("name") or cid
        try:
            d = http_json(f"{base}catalog/tv/{urllib.parse.quote(cid, safe='')}.json")
            _fundir(canais, d.get("metas"), "")
            for item in canais.values():
                if not item.get("categoria"):
                    item["_sem_genero"] = True
        except Exception as e:  # noqa: BLE001
            erros.append(f"{nome_cat}: {e}")

        generos = []
        for extra in cat.get("extra") or []:
            if isinstance(extra, dict) and extra.get("name") == "genre":
                generos += [str(g) for g in (extra.get("options") or []) if g]
        generos += [str(g) for g in (cat.get("genres") or []) if g]
        vistos = set()
        for g in generos:
            if g in vistos:
                continue
            vistos.add(g)
            try:
                d = http_json(f"{base}catalog/tv/{urllib.parse.quote(cid, safe='')}/genre={urllib.parse.quote(g, safe='')}.json")
                _fundir(canais, d.get("metas"), g)
            except Exception as e:  # noqa: BLE001
                erros.append(f"{nome_cat} / {g}: {e}")
    return manifest, canais, erros


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description="Lista os canais de um addon Stremio e estima quais sao BR/pt-BR.")
    ap.add_argument("link", nargs="?", default=os.environ.get("FROSTSTREAM_MANIFEST", ""),
                    help="seu link pessoal do manifest.json (ou variavel FROSTSTREAM_MANIFEST)")
    ap.add_argument("--csv", metavar="ARQUIVO", help="grava a tabela num CSV (UTF-8)")
    ap.add_argument("--so-br", action="store_true", help="mostra so BR, PT-BR provavel e Internacional")
    args = ap.parse_args(argv)
    link = (args.link or "").strip()
    if not link:
        ap.error("informe o link do manifest.json (argumento ou FROSTSTREAM_MANIFEST)")

    try:
        manifest, canais, erros = coletar_canais(link)
    except SystemExit:
        raise
    except Exception as e:  # noqa: BLE001
        print(f"Nao consegui ler o addon: {e}", file=sys.stderr)
        print("Confira se o link e o manifest.json pessoal completo (ex.: https://.../usr_.../manifest.json).", file=sys.stderr)
        return 1
    print(f"Addon: {manifest.get('name', '?')} {manifest.get('version', '')}".rstrip())
    print(f"Canais ao vivo encontrados no catalogo: {len(canais)}")
    if erros:
        print(f"Avisos ({len(erros)}): " + " | ".join(erros[:5]))

    linhas = []
    contagem: dict[str, int] = {}
    for item in canais.values():
        nome = item["nome"] or item["id"]
        base_nome = re.sub(r"\s*[\(\[].*?[\)\]]\s*", " ", nome).strip() or nome
        cls, motivo = classificar(base_nome, item.get("categoria") or "", item.get("descricao") or "")
        contagem[cls] = contagem.get(cls, 0) + 1
        linhas.append((cls, nome, item.get("categoria") or "", item["id"], motivo))

    idx = {c: i for i, c in enumerate(ORDEM_CLASSES)}
    linhas.sort(key=lambda l: (idx.get(l[0], 9), normalizar(l[1])))

    total = len(linhas) or 1
    print("\nResumo:")
    for cls in ORDEM_CLASSES:
        if contagem.get(cls):
            print(f"  {cls:<20} {contagem[cls]:>4}  ({100.0 * contagem[cls] / total:.0f}%)")
    br_pt = contagem.get("BR", 0) + contagem.get("PT-BR provavel", 0)
    print(f"  {'BR + PT-BR provavel':<20} {br_pt:>4}  ({100.0 * br_pt / total:.0f}%)")

    print("\nCanais:")
    print(f"  {'CLASSIFICACAO':<20} {'NOME':<34} {'CATEGORIA':<18} MOTIVO")
    for cls, nome, cat, cid, motivo in linhas:
        if args.so_br and cls in ("Estrangeiro provavel", "Indefinido"):
            continue
        print(f"  {cls:<20} {nome[:34]:<34} {(cat or '-')[:18]:<18} {motivo}")

    if args.csv:
        with open(args.csv, "w", encoding="utf-8", newline="") as f:
            w = csv.writer(f)
            w.writerow(["classificacao", "nome", "categoria", "id", "motivo"])
            for cls, nome, cat, cid, motivo in linhas:
                w.writerow([cls, nome, cat, cid, motivo])
        print(f"\nCSV gravado em: {args.csv}")
    print("\nObs.: a classificacao usa so nome/categoria/descricao do catalogo do addon;")
    print("nao abre os streams, entao canais internacionais podem estar com audio dublado em pt-BR.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
