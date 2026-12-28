"""Junta webos/app + o player AVPlay na pasta MinhaTV, pronta para assinar no PC com o certificado ligado à TV.
Uso: python3 samsung/montar.py [pasta de saída]"""
import pathlib, shutil, sys
aqui = pathlib.Path(__file__).resolve().parent
destino = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else '.') / 'MinhaTV'
if destino.exists():
    sys.exit(f'{destino} já existe: apague ou escolha outra pasta de saída.')
ignorar = shutil.ignore_patterns('appinfo.json', 'hls.min.js', 'hls.LICENSE.txt', 'index.html')
shutil.copytree(aqui.parent / 'app', destino, ignore=ignorar)
for nome in ('config.xml', 'index.html', 'avplay-video.js'):
    shutil.copy(aqui / nome, destino)
print(destino)
