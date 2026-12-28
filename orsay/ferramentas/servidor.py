#!/usr/bin/env python3
"""Servidor HTTP local para instalar o widget Orsay na TV Samsung pelo Smart Hub.

O que ele serve (pasta orsay/dist/):
  /widgetlist.xml                       indice consultado pela TV em http://IP/widgetlist.xml
  /minha-tv-orsay-<versao>.zip          pacote do widget

Uso:
  python orsay/ferramentas/servidor.py                  # porta 80, IP local detectado
  python orsay/ferramentas/servidor.py --host 192.168.0.10 --port 80
  python orsay/ferramentas/servidor.py --port 8080       # se a porta 80 estiver ocupada

Na TV (Orsay / J5200): Smart Hub -> login "develop" -> IP Setting com o IP mostrado aqui ->
Start User App Sync (ou User Application Synchronization). O widget aparece em Apps.

Se o ZIP ainda nao existir, ele e gerado antes de subir o servidor. O widgetlist.xml e
regenerado com o --host e a --porta informados, para a TV baixar do endereco certo.
"""
from __future__ import annotations

import argparse
import functools
import http.server
import os
import socket
import sys
import threading
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import empacotar  # noqa: E402


class Handler(http.server.SimpleHTTPRequestHandler):
    server_version = "MinhaTVOrsay/1.0"

    def end_headers(self) -> None:
        self.send_header("Cache-Control", "no-store, no-cache, must-revalidate")
        self.send_header("Pragma", "no-cache")
        self.send_header("Access-Control-Allow-Origin", "*")
        super().end_headers()

    def guess_type(self, path):  # type: ignore[override]
        p = str(path).lower()
        if p.endswith(".xml"):
            return "text/xml; charset=utf-8"
        if p.endswith(".zip"):
            return "application/zip"
        return super().guess_type(path)

    def log_message(self, fmt: str, *args) -> None:  # log mais legivel no console
        sys.stdout.write("[%s] %s\n" % (self.log_date_time_string(), fmt % args))
        sys.stdout.flush()


class Servidor(http.server.ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True


def _zip_do_dist(dist: Path) -> Path:
    info = dist / "build-info.json"
    if info.is_file():
        try:
            import json

            nome = json.loads(info.read_text(encoding="utf-8")).get("arquivo")
            if nome and (dist / nome).is_file():
                return dist / nome
        except Exception:
            pass
    zips = sorted(dist.glob("minha-tv-orsay-*.zip"))
    if not zips:
        raise SystemExit("nenhum pacote em dist/; rode empacotar.py primeiro")
    return zips[-1]


def preparar_dist(dist: Path, host: str, port: int) -> tuple[Path, str]:
    dist = Path(dist)
    dist.mkdir(parents=True, exist_ok=True)
    if not any(dist.glob("minha-tv-orsay-*.zip")):
        print("Pacote ainda nao existe; empacotando...")
        info = empacotar.empacotar(empacotar.APP_DIR, dist)
        zip_path = dist / info["arquivo"]
    else:
        zip_path = _zip_do_dist(dist)
    url = empacotar.gerar_widgetlist(zip_path, host, port, dist / "widgetlist.xml")
    return zip_path, url


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="Servidor HTTP de instalacao do widget Orsay Minha TV")
    ap.add_argument("--dist", default=str(empacotar.DIST_DIR), help="pasta servida (padrao: orsay/dist)")
    ap.add_argument("--host", default=None, help="IP ou nome do PC que a TV vai acessar (padrao: IP local detectado)")
    ap.add_argument("--bind", default="0.0.0.0", help="interface local de escuta (padrao: 0.0.0.0)")
    ap.add_argument("--port", type=int, default=80, help="porta (padrao: 80; a TV busca sem porta)")
    ap.add_argument("--sem-empacotar", action="store_true", help="nao gera o pacote se ele nao existir")
    args = ap.parse_args(argv)

    if not (0 < args.port < 65536):
        raise SystemExit("porta invalida")
    host = args.host or empacotar.descobrir_ip_local()
    dist = Path(args.dist).resolve()
    dist.mkdir(parents=True, exist_ok=True)

    if args.sem_empacotar:
        zip_path = _zip_do_dist(dist)
        url = empacotar.gerar_widgetlist(zip_path, host, args.port, dist / "widgetlist.xml")
    else:
        zip_path, url = preparar_dist(dist, host, args.port)

    handler = functools.partial(Handler, directory=str(dist))
    try:
        srv = Servidor((args.bind, args.port), handler)
    except OSError as e:
        print(f"Nao foi possivel abrir a porta {args.port} em {args.bind}: {e}")
        print("Feche o programa que usa a porta ou tente --port 8080 (e use o widgetlist gerado com essa porta).")
        return 1

    ip_teste = "127.0.0.1" if host in ("0.0.0.0", "::") else host
    print("=" * 72)
    print("Minha TV - servidor de instalacao Orsay")
    print(f"Pasta servida : {dist}")
    print(f"Pacote        : {zip_path.name} ({zip_path.stat().st_size} bytes)")
    print(f"widgetlist.xml: http://{ip_teste}{'' if args.port == 80 else ':' + str(args.port)}/widgetlist.xml")
    print(f"Download      : {url}")
    print("-" * 72)
    print("Na TV: Smart Hub > login develop > IP Setting = %s > Start User App Sync" % host)
    print("Deixe esta janela aberta durante a instalacao. Ctrl+C encerra o servidor.")
    print("=" * 72)
    t = threading.Thread(target=srv.serve_forever, name="orsay-http", daemon=True)
    t.start()
    try:
        while t.is_alive():
            t.join(0.5)
    except KeyboardInterrupt:
        print("\nEncerrando servidor...")
        srv.shutdown()
        srv.server_close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
