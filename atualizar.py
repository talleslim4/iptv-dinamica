#!/usr/bin/env python3
import json, re, time, unicodedata, urllib.request, urllib.error
from pathlib import Path
from urllib.parse import urljoin, urlsplit, parse_qsl
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime, timezone

ROOT = Path(__file__).resolve().parent
INPUT = ROOT / "input/canais.m3u"
SOURCES = ROOT / "sources.json"
STATE = ROOT / "state.json"
DOCS = ROOT / "docs"
TIMEOUT = 12
UA = "IPTV-Dinamica/3.2"
UPSTREAM = "https://iptv-org.github.io/iptv/countries/br.m3u"
CATALOGO = ROOT / "catalogo.txt"
VARIANTE_AMAGI = re.compile(
    r"^(https?://[^/?#]+\.amagi\.tv/(?:[^?#]*/)?)\d{3,4}p(?:-cc)?/index\.m3u8(\?.*)?$", re.I)
SECRET_KEYS = {"token", "access_token", "auth", "authorization", "signature", "sig", "jwt", "api_key", "apikey"}

def read_json(path, default):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return default

def attr(line, key):
    match = re.search(r'\b' + re.escape(key) + r'="([^"]*)"', line, re.I)
    return match.group(1).strip() if match else ""

def safe_url(url):
    try:
        parts = urlsplit(url)
        return parts.scheme in ("http", "https") and bool(parts.netloc) and not any(
            key.casefold() in SECRET_KEYS and value
            for key, value in parse_qsl(parts.query, keep_blank_values=True)
        )
    except Exception:
        return False

def mestre(url):
    """URL de uma qualidade fixa num playout Amagi (ex.: .../240p-cc/index.m3u8)
    vira a playlist mestre (/playlist.m3u8), que lista todas as qualidades e
    deixa o player escolher. A CazéTV chegava em 240p por isso."""
    m = VARIANTE_AMAGI.match(url.strip())
    return m.group(1) + "playlist.m3u8" + (m.group(2) or "") if m else url

def load_catalogo():
    """Fontes já testadas pelo gerar_catalogo.py (catalogo.txt), por nome de canal."""
    index, canal = {}, None
    try:
        linhas = CATALOGO.read_text(encoding="utf-8").splitlines()
    except Exception:
        return index
    for linha in linhas:
        chave, _, valor = linha.partition(":")
        chave, valor = chave.strip().lower(), valor.strip()
        if chave == "canal":
            canal = normalize_channel(valor)
        elif chave == "fonte" and canal:
            index.setdefault(canal, []).append(valor)
    return index

def request_bytes(url, limit=65536):
    if not safe_url(url):
        raise ValueError("URL inválida ou com parâmetro de credencial")
    req = urllib.request.Request(url, headers={
        "User-Agent": UA, "Accept": "*/*", "Range": f"bytes=0-{limit-1}"
    })
    with urllib.request.urlopen(req, timeout=TIMEOUT) as response:
        return response.status, response.read(limit)


def normalize_channel(value):
    value = unicodedata.normalize("NFKD", value).encode("ascii", "ignore").decode("ascii").casefold()
    value = re.sub(r"\([^)]*(?:\d{3,4}p|hd|sd|not 24/7)[^)]*\)", " ", value)
    value = re.sub(r"\[[^]]*\]", " ", value)
    value = re.sub(r"\b(?:hd|sd|fhd|uhd|4k)\b", " ", value)
    return re.sub(r"[^a-z0-9]+", "", value)

def load_upstream():
    try:
        req = urllib.request.Request(UPSTREAM, headers={"User-Agent": UA})
        with urllib.request.urlopen(req, timeout=20) as response:
            raw = response.read(12 * 1024 * 1024).decode("utf-8-sig", "replace")
        index = {}
        for entry in parse_m3u(raw):
            if not entry["url"]:
                continue
            title = entry["meta"][0].rsplit(",", 1)[-1].strip()
            channel_id = attr(entry["meta"][0], "tvg-id").split("@", 1)[0]
            for key in (normalize_channel(title), normalize_channel(channel_id)):
                if key:
                    index.setdefault(key, []).append(entry["url"])
        return index, None
    except Exception as error:
        return {}, str(error)[:180]

def parse_m3u(text):
    entries, meta, url = [], [], None
    for raw in text.lstrip("\ufeff").splitlines():
        line = raw.strip()
        if not line:
            continue
        if line.startswith("#EXTINF"):
            if meta:
                entries.append({"meta": meta, "url": url})
            meta, url = [line], None
        elif line.startswith("#"):
            if meta:
                meta.append(line)
        elif meta:
            url = line
            entries.append({"meta": meta, "url": url})
            meta, url = [], None
    if meta:
        entries.append({"meta": meta, "url": None})
    return entries

def playlist_quality(playlist):
    """(adaptativa, maior altura) de uma playlist mestre HLS; (0, 0) se não declara.
    Adaptativa = mais de uma qualidade: o player cai para uma menor se a rede apertar."""
    heights = [int(h) for h in re.findall(r"#EXT-X-STREAM-INF:[^\n]*RESOLUTION=\d+x(\d+)", playlist)]
    if not heights:
        return (0, 0)
    return (1 if len(set(heights)) > 1 else 0, max(heights))

def check(url):
    if not safe_url(url):
        return False, None, "URL inválida ou contém parâmetro de credencial", (0, 0)
    started = time.monotonic()
    try:
        status, data = request_bytes(url)
        if status not in (200, 206) or not data:
            return False, None, f"HTTP {status}", (0, 0)
        if data.lstrip().lower().startswith((b"<html", b"<!doctype")):
            return False, None, "Resposta HTML", (0, 0)
        quality = (0, 0)
        if b"#EXTM3U" in data[:1024]:
            playlist = data.decode("utf-8", "replace")
            quality = playlist_quality(playlist)
            child = next((line.strip() for line in playlist.splitlines()
                          if line.strip() and not line.lstrip().startswith("#")), None)
            if child:
                child_status, child_data = request_bytes(urljoin(url, child), 8192)
                if child_status not in (200, 206) or not child_data:
                    return False, None, f"Recurso HLS filho HTTP {child_status}", (0, 0)
        return True, round((time.monotonic() - started) * 1000), "OK", quality
    except urllib.error.HTTPError as error:
        return False, None, f"HTTP {error.code}", (0, 0)
    except Exception as error:
        return False, None, str(error)[:160], (0, 0)

def main():
    if not INPUT.exists():
        raise SystemExit("Arquivo input/canais.m3u não encontrado.")
    selected = parse_m3u(INPUT.read_text(encoding="utf-8-sig", errors="replace"))
    selected = [item for item in selected if item["meta"] and item["meta"][0].startswith("#EXTINF")]
    if not selected:
        raise SystemExit("input/canais.m3u está vazio. Adicione os canais desejados.")

    overrides = read_json(SOURCES, {})
    previous = read_json(STATE, {})
    upstream, upstream_error = load_upstream()
    catalogo = load_catalogo()
    output = ["#EXTM3U"]
    new_state, report = {}, []

    for index, item in enumerate(selected):
        name = item["meta"][0].rsplit(",", 1)[-1].strip()
        key = f"{index}:{name}"
        candidates = []
        if item["url"]:
            candidates.append(item["url"])
        channel_id = attr(item["meta"][0], "tvg-id").split("@", 1)[0]
        candidates.extend(upstream.get(normalize_channel(name), []))
        candidates.extend(upstream.get(normalize_channel(channel_id), []))
        candidates.extend(catalogo.get(normalize_channel(name), []))
        candidates.extend(catalogo.get(normalize_channel(channel_id), []))
        extra = overrides.get(name, [])
        if isinstance(extra, list):
            candidates.extend(value.strip() for value in extra if isinstance(value, str) and value.strip())
        old_url = previous.get(key, {}).get("last_good")
        if old_url:
            candidates.append(old_url)
        candidates = list(dict.fromkeys(mestre(url) for url in candidates if safe_url(url)))

        checks = {}
        with ThreadPoolExecutor(max_workers=min(12, max(1, len(candidates)))) as pool:
            futures = {pool.submit(check, url): url for url in candidates}
            for future in as_completed(futures):
                checks[futures[future]] = future.result()

        # Prefere fonte adaptativa, depois a de maior resolução, depois a mais rápida.
        working = [((-quality[0], -quality[1], latency), url)
                   for url, (ok, latency, _, quality) in checks.items() if ok]
        working.sort(key=lambda pair: pair[0])
        if working:
            _, chosen = working[0]
            status = "online"
            new_state[key] = {"last_good": chosen}
            output.extend(item["meta"] + [chosen])
        else:
            chosen = None
            status = "sem_fonte_configurada" if not candidates else "offline"
            new_state[key] = {}
            output.extend(item["meta"])

        report.append({
            "name": name,
            "tvg_id": attr(item["meta"][0], "tvg-id"),
            "status": status,
            "selected_url": chosen,
            "candidates": [
                {"url": url, "ok": result[0], "latency_ms": result[1], "detail": result[2],
                 "adaptive": bool(result[3][0]), "max_height": result[3][1] or None}
                for url, result in checks.items()
            ]
        })

    DOCS.mkdir(exist_ok=True)
    updated = datetime.now(timezone.utc).isoformat(timespec="seconds")
    (DOCS / "selecionada.m3u").write_text("\n".join(output) + "\n", encoding="utf-8")
    (DOCS / "status.json").write_text(json.dumps({
        "updated_at": updated,
        "interval_minutes": 30,
        "source": "IPTV-org Brasil + catalogo.txt + fontes alternativas cadastradas pelo usuário",
        "upstream_error": upstream_error,
        "channels": report
    }, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    STATE.write_text(json.dumps(new_state, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    (DOCS / "index.html").write_text(
        '<!doctype html><html lang="pt-BR"><meta charset="utf-8"><title>IPTV dinâmica</title>'
        '<body><h1>IPTV dinâmica</h1><p><a href="playlist.m3u">Playlist da TV (fontes vivas)</a></p>'
        '<p><a href="selecionada.m3u">Playlist selecionada (80 canais)</a></p>'
        '<p><a href="status.json">Relatório de canais</a></p></body></html>', encoding="utf-8"
    )
    print(f"Verificados {len(report)} canais selecionados; {sum(1 for row in report if row['status'] == 'online')} online.")

if __name__ == "__main__":
    main()
