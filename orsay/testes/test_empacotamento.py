#!/usr/bin/env python3
"""Testes do empacotador Orsay, do widgetlist.xml e do servidor HTTP local.

Execute:  python -m unittest discover -s orsay/testes -p "test_*.py" -v
"""
from __future__ import annotations

import hashlib
import json
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import unittest
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(RAIZ / "ferramentas"))
import empacotar  # noqa: E402
import servidor  # noqa: E402


def porta_livre() -> int:
    s = socket.socket()
    s.bind(("127.0.0.1", 0))
    porta = s.getsockname()[1]
    s.close()
    return porta


class EmpacotamentoTests(unittest.TestCase):
    def test_zip_deterministico_e_layout_de_raiz(self):
        with tempfile.TemporaryDirectory() as td:
            d1, d2 = Path(td) / "a", Path(td) / "b"
            i1 = empacotar.empacotar(empacotar.APP_DIR, d1)
            i2 = empacotar.empacotar(empacotar.APP_DIR, d2)
            self.assertEqual(i1["sha256"], i2["sha256"], "mesmas entradas devem gerar o mesmo ZIP")
            z1 = (d1 / i1["arquivo"]).read_bytes()
            z2 = (d2 / i2["arquivo"]).read_bytes()
            self.assertEqual(z1, z2)
            self.assertEqual(hashlib.sha256(z1).hexdigest(), i1["sha256"])
            self.assertEqual(len(z1), i1["tamanho_bytes"])

            nome = f"minha-tv-orsay-{i1['versao']}.zip"
            self.assertEqual(i1["arquivo"], nome)
            self.assertTrue((d1 / "build-info.json").is_file())
            info = json.loads((d1 / "build-info.json").read_text(encoding="utf-8"))
            self.assertEqual(info["sha256"], i1["sha256"])
            self.assertEqual(info["config"]["ver"], i1["versao"])

            with zipfile.ZipFile(d1 / i1["arquivo"]) as z:
                self.assertIsNone(z.testzip())
                nomes = z.namelist()
                self.assertEqual(nomes, sorted(nomes), "ordem fixa no ZIP")
                for obrig in ("config.xml", "widget.info", "index.html", "estilo.css"):
                    self.assertIn(obrig, nomes)
                for nome_icon in ("icons/small.png", "icons/big.png", "icons/list.png", "icons/biglist.png"):
                    self.assertIn(nome_icon, nomes)
                self.assertIn("js/platform/player.js", nomes)
                self.assertIn("js/platform/orsay.js", nomes)
                self.assertIn("js/core/logica.js", nomes)
                self.assertIn("js/ui/app.js", nomes)
                self.assertIn("fontes/wix-700.ttf", nomes)
                self.assertIn("fontes/OFL-wix.txt", nomes)
                # Nada de testes, ferramentas, docs, cache ou .wgt dentro do widget.
                self.assertFalse(any(n.startswith(("app/", "testes/", "ferramentas/", "docs/")) for n in nomes))
                self.assertFalse(any(n.endswith((".py", ".md", ".pyc", ".wgt")) or "__pycache__" in n for n in nomes))
                # Todo arquivo do ZIP e um dos esperados (sem lixo).
                self.assertEqual(len(nomes), 24, nomes)
                # config.xml e widget.info byte a byte iguais aos do projeto.
                self.assertEqual(z.read("config.xml"), (RAIZ / "config.xml").read_bytes())
                self.assertEqual(z.read("widget.info"), (RAIZ / "widget.info").read_bytes())
                self.assertEqual(z.read("index.html"), (RAIZ / "app/index.html").read_bytes())
                self.assertEqual(z.read("icons/small.png"), (RAIZ / "icons/small.png").read_bytes())

    def test_icones_tem_dimensoes_orsay(self):
        from PIL import Image

        esperado = {"small.png": (106, 87), "big.png": (115, 95), "list.png": (85, 70), "biglist.png": (95, 78)}
        for nome, tam in esperado.items():
            with Image.open(RAIZ / "icons" / nome) as im:
                self.assertEqual(im.size, tam, nome)
                self.assertEqual(im.format, "PNG")

    def test_widgetlist_xml_formato_e_url(self):
        with tempfile.TemporaryDirectory() as td:
            d = Path(td)
            info = empacotar.empacotar(empacotar.APP_DIR, d)
            zp = d / info["arquivo"]
            url = empacotar.gerar_widgetlist(zp, "192.168.0.10", 80, d / "widgetlist.xml")
            self.assertEqual(url, f"http://192.168.0.10/{info['arquivo']}")
            raiz = ET.parse(d / "widgetlist.xml").getroot()
            self.assertEqual(raiz.tag, "rsp")
            self.assertEqual(raiz.attrib.get("stat"), "ok")
            w = raiz.find("list/widget")
            self.assertEqual(w.attrib.get("id"), "MinhaTV")
            self.assertEqual(w.findtext("title"), "Minha TV")
            comp = w.find("compression")
            self.assertEqual(comp.attrib.get("type"), "zip")
            self.assertEqual(int(comp.attrib.get("size")), zp.stat().st_size)
            self.assertEqual(comp.attrib.get("size"), str(info["tamanho_bytes"]))
            self.assertEqual(w.findtext("download"), url)
            self.assertTrue(w.findtext("description"))
            self.assertIsNone(w.find("installURI"), "formato Orsay usa <download>, nao installURI")
            # Porta diferente de 80 entra na URL.
            url2 = empacotar.gerar_widgetlist(zp, "meu-pc.local", 8080, d / "w2.xml")
            self.assertEqual(url2, f"http://meu-pc.local:8080/{info['arquivo']}")
            self.assertEqual(ET.parse(d / "w2.xml").getroot().findtext("list/widget/download"), url2)
            # Host invalido e recusado.
            with self.assertRaises(ValueError):
                empacotar.gerar_widgetlist(zp, "http://192.168.0.10", 80, d / "w3.xml")
            with self.assertRaises(ValueError):
                empacotar.gerar_widgetlist(zp, "ip com espaco", 80, d / "w4.xml")
            self.assertTrue((d / "widgetlist.xml").read_bytes().startswith(b'<?xml version="1.0" encoding="UTF-8"?>'))

    def test_validacoes_recusam_pacote_quebrado(self):
        with tempfile.TemporaryDirectory() as td:
            base = Path(td) / "orsay"
            shutil.copytree(RAIZ / "app", base / "app")
            shutil.copytree(RAIZ / "icons", base / "icons")
            shutil.copy(RAIZ / "config.xml", base / "config.xml")
            shutil.copy(RAIZ / "widget.info", base / "widget.info")
            dist = Path(td) / "dist"
            info = empacotar.empacotar(base / "app", dist)
            self.assertTrue((dist / info["arquivo"]).is_file())

            # icone ausente
            (base / "icons" / "list.png").unlink()
            with self.assertRaises(SystemExit) as ctx:
                empacotar.empacotar(base / "app", dist)
            self.assertRegex(str(ctx.exception), "list\\.png")

            # icone com dimensao errada
            shutil.copy(RAIZ / "icons" / "small.png", base / "icons" / "list.png")
            with self.assertRaises(SystemExit) as ctx:
                empacotar.empacotar(base / "app", dist)
            self.assertRegex(str(ctx.exception), "esperado")

            # widget.info errado
            shutil.copy(RAIZ / "icons" / "list.png", base / "icons" / "list.png")
            (base / "widget.info").write_text("Use Alpha Blending? = Yes\nScreen Resolution = 1920x1080\n", encoding="utf-8")
            with self.assertRaises(SystemExit) as ctx:
                empacotar.empacotar(base / "app", dist)
            self.assertRegex(str(ctx.exception), "1280x720")

            # config.xml invalido
            shutil.copy(RAIZ / "widget.info", base / "widget.info")
            (base / "config.xml").write_text("<widget><ver>1</ver>", encoding="utf-8")
            with self.assertRaises(SystemExit) as ctx:
                empacotar.empacotar(base / "app", dist)
            self.assertRegex(str(ctx.exception), "config\\.xml")

            # arquivo obrigatorio ausente
            shutil.copy(RAIZ / "config.xml", base / "config.xml")
            (base / "app" / "index.html").unlink()
            with self.assertRaises(SystemExit) as ctx:
                empacotar.empacotar(base / "app", dist)
            self.assertRegex(str(ctx.exception), "index\\.html")

    def test_deteccao_de_host(self):
        ip = empacotar.descobrir_ip_local()
        self.assertTrue(ip)
        self.assertNotIn(" ", ip)
        self.assertEqual(empacotar._validar_host("192.168.0.10"), "192.168.0.10")
        self.assertEqual(empacotar._validar_host(""), "127.0.0.1")
        with self.assertRaises(ValueError):
            empacotar._validar_host("a/b")


class ServidorTests(unittest.TestCase):
    def test_servidor_entrega_widgetlist_e_zip(self):
        with tempfile.TemporaryDirectory() as td:
            dist = Path(td) / "dist"
            info = empacotar.empacotar(empacotar.APP_DIR, dist)
            zip_bytes = (dist / info["arquivo"]).read_bytes()
            porta = porta_livre()
            proc = subprocess.Popen(
                [sys.executable, "-u", str(RAIZ / "ferramentas" / "servidor.py"), "--dist", str(dist),
                 "--host", "127.0.0.1", "--bind", "127.0.0.1", "--port", str(porta), "--sem-empacotar"],
                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace",
            )
            try:
                base = f"http://127.0.0.1:{porta}"
                body = None
                for _ in range(80):
                    if proc.poll() is not None:
                        break
                    try:
                        with urllib.request.urlopen(base + "/widgetlist.xml?timestamp=123", timeout=1) as r:
                            self.assertEqual(r.status, 200)
                            self.assertTrue(r.headers.get("Content-Type", "").startswith("text/xml"))
                            self.assertIn("no-store", r.headers.get("Cache-Control", ""))
                            body = r.read().decode("utf-8")
                        break
                    except (urllib.error.URLError, ConnectionError, TimeoutError):
                        time.sleep(0.05)
                self.assertIsNotNone(body, "servidor nao respondeu; saida: " + (proc.stdout.read() if proc.poll() is not None else ""))
                self.assertEqual(body, (dist / "widgetlist.xml").read_text(encoding="utf-8"))
                self.assertEqual(ET.fromstring(body).attrib.get("stat"), "ok")
                self.assertIn(f"http://127.0.0.1:{porta}/{info['arquivo']}", body)
                self.assertIn(f'size="{len(zip_bytes)}"', body)

                # GET do ZIP: bytes identicos ao pacote
                with urllib.request.urlopen(base + "/" + info["arquivo"], timeout=5) as r:
                    self.assertEqual(r.status, 200)
                    self.assertEqual(r.headers.get("Content-Type"), "application/zip")
                    self.assertEqual(int(r.headers.get("Content-Length")), len(zip_bytes))
                    self.assertEqual(r.read(), zip_bytes)

                # HEAD do ZIP (alguns clientes Orsay consultam tamanho antes)
                req = urllib.request.Request(base + "/" + info["arquivo"], method="HEAD")
                with urllib.request.urlopen(req, timeout=5) as r:
                    self.assertEqual(r.status, 200)
                    self.assertEqual(int(r.headers.get("Content-Length")), len(zip_bytes))
                    self.assertEqual(r.read(), b"")

                # 404 para arquivo inexistente
                with self.assertRaises(urllib.error.HTTPError) as ctx:
                    urllib.request.urlopen(base + "/nao-existe.zip", timeout=5)
                self.assertEqual(ctx.exception.code, 404)
                ctx.exception.close()
            finally:
                proc.terminate()
                try:
                    proc.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    proc.kill()
                if proc.stdout:
                    proc.stdout.close()

    def test_servidor_empacota_sozinho_quando_dist_esta_vazio(self):
        with tempfile.TemporaryDirectory() as td:
            dist = Path(td) / "vazio"
            zip_path, url = servidor.preparar_dist(dist, "192.168.1.77", 80)
            self.assertTrue(zip_path.is_file())
            self.assertTrue((dist / "widgetlist.xml").is_file())
            self.assertEqual(url, "http://192.168.1.77/" + zip_path.name)
            self.assertEqual(servidor._zip_do_dist(dist), zip_path)


if __name__ == "__main__":
    unittest.main(verbosity=2)
