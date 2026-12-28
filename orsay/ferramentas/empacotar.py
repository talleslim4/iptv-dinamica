#!/usr/bin/env python3
"""Empacota o widget Orsay "Minha TV" em um ZIP instalavel pelo Smart Hub.

Formato do pacote (confirmado em widgets Orsay reais e no instalador Jellyfin Orsay):
  - config.xml, widget.info e index.html na RAIZ do ZIP;
  - estilo.css, icons/*.png, js/** e fontes/** ao lado deles;
  - nenhuma pasta extra envolvendo os arquivos (nada de "app/" ou "widget/").

Uso tipico:
  python orsay/ferramentas/empacotar.py --host 192.168.0.10 --port 80
  python orsay/ferramentas/empacotar.py            (gera com 127.0.0.1 para teste local)

Saidas em orsay/dist/:
  - minha-tv-orsay-<versao>.zip   widget pronto para instalar
  - widgetlist.xml                indice que o Smart Hub busca em http://IP/widgetlist.xml
  - build-info.json               tamanho, SHA-256 e lista de arquivos do ZIP

O ZIP e deterministico: mesmos arquivos de entrada geram os mesmos bytes (ordem fixa,
data/hora fixa de 1980-01-01 e permissoes fixas).
"""
from __future__ import annotations

import argparse
import hashlib
import ipaddress
import json
import socket
import sys
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

RAIZ_ORSAY = Path(__file__).resolve().parent.parent
APP_DIR = RAIZ_ORSAY / "app"
DIST_DIR = RAIZ_ORSAY / "dist"
WIDGET_ID = "MinhaTV"
DATA_FIXA = (1980, 1, 1, 0, 0, 0)

# Arquivos obrigatorios na raiz do widget.
OBRIGATORIOS = ("config.xml", "widget.info", "index.html", "estilo.css")
# Pastas incluidas no ZIP. "js" e "fontes" ficam em app/; "icons" fica na raiz do projeto Orsay.
PASTAS = ("js", "fontes")
# Extensoes que nao devem entrar no pacote.
PROIBIDAS = {".pyc", ".pyo", ".bak", ".tmp", ".map", ".md"}


def descobrir_ip_local() -> str:
    """IP da interface usada para sair na rede local; nao envia pacote algum."""
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            s.connect(("192.0.2.1", 9))  # endereco de documentacao (RFC 5737), nao roteia de fato
            ip = s.getsockname()[0]
        finally:
            s.close()
        if ip and not ip.startswith("127."):
            return ip
    except OSError:
        pass
    try:
        ip = socket.gethostbyname(socket.gethostname())
        if ip and not ip.startswith("127."):
            return ip
    except OSError:
        pass
    return "127.0.0.1"


def _validar_host(host: str) -> str:
    host = (host or "").strip()
    if not host:
        return "127.0.0.1"
    try:
        ip = ipaddress.ip_address(host)
        return str(ip)
    except ValueError:
        pass
    # Aceita nome de host simples (ex.: "meu-pc" ou "meu-pc.local").
    if all(c.isalnum() or c in ".-" for c in host) and not host.startswith("-"):
        return host
    raise ValueError(f"host invalido: {host!r}")


def _ler_config(arquivo_config: Path) -> dict:
    try:
        raiz = ET.parse(arquivo_config).getroot()
    except ET.ParseError as e:
        raise SystemExit(f"config.xml invalido: {e}")
    ns = ""
    if raiz.tag.startswith("{"):
        ns = raiz.tag.split("}")[0] + "}"
    dados = {}
    for nome in ("ver", "widgetname", "width", "height", "type", "fullwidget"):
        el = raiz.find(ns + nome)
        dados[nome] = (el.text or "").strip() if el is not None else ""
    for nome in ("ThumbIcon", "BigThumbIcon", "ListIcon", "BigListIcon"):
        el = raiz.find(ns + nome)
        dados[nome] = (el.text or "").strip() if el is not None else ""
    if not dados.get("ver"):
        raise SystemExit("config.xml sem <ver>")
    if not dados.get("widgetname"):
        raise SystemExit("config.xml sem <widgetname>")
    for nome in ("ThumbIcon", "BigThumbIcon", "ListIcon", "BigListIcon"):
        if not dados.get(nome):
            raise SystemExit(f"config.xml sem <{nome}>")
    if not (raiz.find(ns + "author") is not None):
        raise SystemExit("config.xml sem <author>")
    return dados


def _validar_widget_info(arquivo: Path) -> dict:
    if not arquivo.is_file():
        raise SystemExit("widget.info ausente")
    dados = {}
    for linha in arquivo.read_text(encoding="utf-8").splitlines():
        if "=" in linha:
            chave, valor = linha.split("=", 1)
            dados[chave.strip()] = valor.strip()
    if dados.get("Screen Resolution") != "1280x720":
        raise SystemExit("widget.info precisa de 'Screen Resolution = 1280x720'")
    return dados


def _listar_entradas(app_dir: Path) -> list[tuple[str, Path]]:
    """Pares (nome dentro do ZIP, caminho local), ordenados pelo nome no ZIP."""
    entradas: list[tuple[str, Path]] = []
    for nome in OBRIGATORIOS:
        origem = app_dir / nome
        if not origem.is_file():
            # config.xml e widget.info moram um nivel acima de app/
            alt = app_dir.parent / nome
            if alt.is_file():
                origem = alt
            else:
                raise SystemExit(f"arquivo obrigatorio ausente: {nome}")
        entradas.append((nome, origem))
    for pasta, base in [(p, app_dir / p) for p in PASTAS] + [("icons", app_dir.parent / "icons")]:
        if not base.is_dir():
            raise SystemExit(f"pasta obrigatoria ausente: {base}")
        for arquivo in sorted(base.rglob("*")):
            if not arquivo.is_file():
                continue
            rel = pasta + "/" + arquivo.relative_to(base).as_posix()
            if arquivo.suffix.lower() in PROIBIDAS or arquivo.name.startswith("."):
                continue
            entradas.append((rel, arquivo))
    entradas.sort(key=lambda par: par[0])
    nomes = [n for n, _ in entradas]
    if len(set(nomes)) != len(nomes):
        raise SystemExit("entrada duplicada no pacote")
    return entradas


def _validar_icones(entradas: list[tuple[str, Path]]) -> dict:
    """Confere as dimensoes reais dos icones Orsay usando Pillow, se disponivel."""
    try:
        from PIL import Image
    except Exception:
        return {}
    esperado = {
        "icons/small.png": (106, 87),
        "icons/big.png": (115, 95),
        "icons/list.png": (85, 70),
        "icons/biglist.png": (95, 78),
    }
    por_nome = dict(entradas)
    achados = {}
    for nome, tam in esperado.items():
        if nome not in por_nome:
            raise SystemExit(f"icone ausente no pacote: {nome}")
        with Image.open(por_nome[nome]) as im:
            if im.size != tam:
                raise SystemExit(f"{nome} tem {im.size}, esperado {tam}")
            achados[nome] = list(im.size)
    return achados


def empacotar(app_dir: Path = APP_DIR, dist_dir: Path = DIST_DIR) -> dict:
    app_dir = Path(app_dir)
    dist_dir = Path(dist_dir)
    if not app_dir.is_dir():
        raise SystemExit(f"pasta do app nao encontrada: {app_dir}")
    config = _ler_config(app_dir.parent / "config.xml")
    _validar_widget_info(app_dir.parent / "widget.info")
    entradas = _listar_entradas(app_dir)
    icones = _validar_icones(entradas)

    # Icones referenciados no config.xml precisam existir dentro do ZIP.
    nomes = {n for n, _ in entradas}
    for campo in ("ThumbIcon", "BigThumbIcon", "ListIcon", "BigListIcon"):
        if config[campo] not in nomes:
            raise SystemExit(f"config.xml aponta para {config[campo]!r}, que nao esta no pacote")

    versao = config["ver"]
    rotulo = versao.replace("/", "-").replace("\\", "-").replace(" ", "-")
    dist_dir.mkdir(parents=True, exist_ok=True)
    zip_path = dist_dir / f"minha-tv-orsay-{rotulo}.zip"

    with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
        for nome, origem in entradas:
            dados = origem.read_bytes()
            zi = zipfile.ZipInfo(nome, date_time=DATA_FIXA)
            zi.compress_type = zipfile.ZIP_DEFLATED
            zi.external_attr = (0o100644 & 0xFFFF) << 16
            zi.create_system = 3
            zf.writestr(zi, dados, compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)

    # Sanidade: o ZIP recem-escrito precisa abrir e ter todos os arquivos.
    with zipfile.ZipFile(zip_path, "r") as zf:
        if zf.testzip() is not None:
            raise SystemExit("ZIP corrompido")
        if zf.namelist() != [n for n, _ in entradas]:
            raise SystemExit("ordem de entradas inesperada no ZIP")
        for obrig in OBRIGATORIOS:
            if obrig not in zf.namelist():
                raise SystemExit(f"{obrig} nao ficou na raiz do ZIP")

    conteudo = zip_path.read_bytes()
    info = {
        "widget_id": WIDGET_ID,
        "nome": config["widgetname"],
        "versao": versao,
        "arquivo": zip_path.name,
        "tamanho_bytes": len(conteudo),
        "sha256": hashlib.sha256(conteudo).hexdigest(),
        "entradas": [n for n, _ in entradas],
        "icones": icones,
        "config": config,
    }
    (dist_dir / "build-info.json").write_text(
        json.dumps(info, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n"
    )
    return info


def gerar_widgetlist(zip_path: Path, host: str, port: int, destino: Path) -> str:
    """Gera o widgetlist.xml no formato aceito pelo Smart Hub Orsay.

    Estrutura confirmada em instalacoes reais (Emby/Orsay e Jellyfin Orsay Installer):
      <rsp stat="ok"><list><widget id="..."><title>...</title>
      <compression type="zip" size="..."/><description>...</description>
      <download>http://IP/arquivo.zip</download></widget></list></rsp>
    """
    host = _validar_host(host)
    port = int(port)
    if not (0 < port < 65536):
        raise SystemExit("porta invalida")
    zip_path = Path(zip_path)
    tamanho = zip_path.stat().st_size
    if port == 80:
        url = f"http://{host}/{zip_path.name}"
    else:
        url = f"http://{host}:{port}/{zip_path.name}"
    xml = (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<rsp stat="ok">\n'
        '<list>\n'
        f'<widget id="{WIDGET_ID}">\n'
        f'<title>Minha TV</title>\n'
        f'<compression type="zip" size="{tamanho}"/>\n'
        '<description>Canais ao vivo, filmes e series para Samsung Orsay</description>\n'
        f'<download>{url}</download>\n'
        '</widget>\n'
        '</list>\n'
        '</rsp>\n'
    )
    destino = Path(destino)
    destino.parent.mkdir(parents=True, exist_ok=True)
    destino.write_text(xml, encoding="utf-8", newline="\n")
    return url


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="Empacota o widget Orsay Minha TV e gera o widgetlist.xml")
    ap.add_argument("--app-dir", default=str(APP_DIR), help="pasta app/ do projeto (padrao: orsay/app)")
    ap.add_argument("--dist", default=str(DIST_DIR), help="pasta de saida (padrao: orsay/dist)")
    ap.add_argument("--host", default=None, help="IP ou nome do PC na rede local (padrao: IP local detectado)")
    ap.add_argument("--port", type=int, default=80, help="porta do servidor HTTP (padrao: 80)")
    ap.add_argument("--sem-widgetlist", action="store_true", help="nao gerar widgetlist.xml")
    args = ap.parse_args(argv)

    app_dir = Path(args.app_dir).resolve()
    dist_dir = Path(args.dist).resolve()
    info = empacotar(app_dir, dist_dir)
    zip_path = dist_dir / info["arquivo"]
    host = args.host or descobrir_ip_local()
    url = ""
    if not args.sem_widgetlist:
        url = gerar_widgetlist(zip_path, host, args.port, dist_dir / "widgetlist.xml")
    print(f"Pacote:      {zip_path}")
    print(f"Tamanho:     {info['tamanho_bytes']} bytes")
    print(f"SHA-256:     {info['sha256']}")
    print(f"Versao:      {info['versao']}  ({info['nome']})")
    print(f"Arquivos:    {len(info['entradas'])}")
    if url:
        print(f"widgetlist:  {dist_dir / 'widgetlist.xml'}  ->  {url}")
        print(f"Servidor:    python orsay/ferramentas/servidor.py --host {host} --port {args.port}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
