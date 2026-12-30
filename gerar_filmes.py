"""Catálogo de filmes e séries pronto para o Roku, o app Android, a TV Samsung e a LG, gerado no GitHub.

Lê o catálogo público de filmes-saimo.pages.dev e grava em ``saida/``:

* ``linhas.txt``: 1ª linha = horário (epoch); depois as fileiras da tela de Filmes,
  ``fileira<TAB>tipo<TAB>título<TAB>capa<TAB>a<TAB>b<TAB>c``
  (filme: a = links dublados, b = legendados, separados por espaço;
  série: a = letra do arquivo de episódios, b = parte, c = ano).
* ``busca.txt``: o catálogo inteiro, ``tipo<TAB>título<TAB>capa<TAB>a<TAB>b<TAB>c``.
* ``series.txt``: todas as séries (título, capa, letra, parte, ano), populares primeiro
* ``cat-f-A.txt``, ``cat-s-0.txt``...: o catálogo por letra, em ordem alfabética
  ("0" = títulos que começam com número ou símbolo).
* ``cat-f-2026.txt``, ``cat-s-2026.txt``...: o catálogo por ano de lançamento, em ordem
  alfabética (o app abre o ano atual numa requisição só, sem esperar letra por letra).

Antes era a própria TV que montava isso: uns 3 minutos com a TV Roku quase parada.
Mesma lógica de ``roku/components/CarregaFilmes.brs``.
"""

from __future__ import annotations

import concurrent.futures
import datetime
import os
import re
import sys
import time
import urllib.request

import json as _json

import ocultos
import corrige_titulos as corrige


def _visivel_texto(texto: str, estado: dict) -> bool:
    """Linha de busca/cat (tipo primeiro) ou de fileira (nome da fileira primeiro): some se o filme estiver oculto."""
    c = texto.split("\t")
    if c and c[0] not in ("f", "s"):
        c = c[1:]
    if len(c) < 5 or c[0] != "f":
        return True
    primeiros = [s.split()[0] for s in (c[3], c[4]) if s.strip()]
    return not primeiros or any(not ocultos.oculto(estado, u) for u in primeiros)


def _site_filmes() -> str:
    """Primeiro endereço EXTERNO de filmes em docs/fontes.json (nunca o espelho do próprio repositório).

    Os apps leem o espelho (ramo filmes) porque não cai quando o site de fora sai do ar; já o
    gerador precisa baixar sempre do site de fora para atualizar o espelho com dados novos.
    """
    try:
        caminho = os.path.join(os.path.dirname(os.path.abspath(__file__)), "docs", "fontes.json")
        with open(caminho, encoding="utf-8") as f:
            lista = _json.load(f)["filmes"]
        externos = [u for u in lista
                    if "raw.githubusercontent.com/talleslim4/iptv-dinamica/" not in u
                    and "talleslim4.github.io/iptv-dinamica" not in u]
        candidatos = externos or lista
        for base in candidatos:
            url = base.rstrip("/") + "/indice.txt"
            try:
                pedido = urllib.request.Request(url, headers={"User-Agent": "iptv-dinamica/1.0"})
                with urllib.request.urlopen(pedido, timeout=15) as resposta:
                    if "base:" in resposta.read(200_000).decode("utf-8", "replace"):
                        return base.rstrip("/") + "/"
            except Exception:
                continue
        return candidatos[0].rstrip("/") + "/"
    except (OSError, ValueError, KeyError, IndexError):
        return "https://filmes-saimo.pages.dev/"


BASE = _site_filmes()
CAPA = "https://image.tmdb.org/t/p/w185"
API_SAIMO = "https://saimo-tv.com.br/api/stream"
LIMITE = 60                # itens por fileira nas fileiras montadas por popularidade/ano
LIMITE_DESTAQUE = 60       # itens por fileira nas fileiras curadas do destaques.txt
LETRAS = ["%23"] + [chr(c) for c in range(ord("A"), ord("Z") + 1)]
FILEIRAS = ["Em alta", "Séries em alta", "Lançamentos do ano", "Séries novas do ano",
            "Filmes do ano", "Séries do ano", "Filmes populares", "Séries populares", "Animes", "Doramas"]
ORDEM_DESTAQUES = ["Em alta", "Séries em alta", "Lançamentos de 2026", "Séries novas de 2026", "Animes", "Doramas"]
ANO = re.compile(r"\s*\((\d{4})\)\s*$")


def baixar(nome: str) -> str:
    pedido = urllib.request.Request(BASE + nome, headers={"User-Agent": "iptv-dinamica/1.0"})
    for tentativa in range(3):
        try:
            with urllib.request.urlopen(pedido, timeout=60) as resposta:
                return resposta.read().decode("utf-8", "replace")
        except Exception as erro:  # noqa: BLE001 - rede instável: tenta de novo
            print(f"  {nome}: {erro} (tentativa {tentativa + 1})", file=sys.stderr)
            time.sleep(3)
    return ""


def baixar_varios(nomes: list[str]) -> dict[str, str]:
    """Baixa varios arquivos ao mesmo tempo (o catalogo tem ~60 arquivos pequenos)."""
    if not nomes:
        return {}
    with concurrent.futures.ThreadPoolExecutor(max_workers=12) as pool:
        return dict(zip(nomes, pool.map(baixar, nomes)))


def gravar_bruto(saida: str, nome: str, texto: str) -> None:
    """Guarda em saida/ o arquivo bruto do site (o espelho que os apps leem no ramo filmes)."""
    if not texto or len(texto.strip()) < 20:
        return
    with open(os.path.join(saida, nome), "w", encoding="utf-8", newline="\n") as f:
        f.write(texto)


def nome_letra(letra: str) -> str:
    return "0" if letra == "%23" else letra


def sem_ano(titulo: str) -> str:
    """Tira o ano do fim do título, inclusive quando vem repetido: "A 200 Metros (2020) (2020)"."""
    s = ANO.sub("", titulo).strip()
    while ANO.search(s):
        s = ANO.sub("", s).strip()
    return s


def ano_do_titulo(titulo: str) -> str:
    m = ANO.search(titulo)
    return m.group(1) if m else ""


def ler_bases(indice: str) -> dict[str, str]:
    bases = {}
    for linha in indice.splitlines():
        if linha.startswith("base:"):
            partes = linha[5:].split()
            if len(partes) >= 2 and "desativado.invalid" not in partes[1]:
                bases[partes[0]] = partes[1]
    return bases


def links(valor: str, bases: dict[str, str]) -> list[str]:
    """Códigos ``N:id`` primeiro (servidores sem limite), links diretos de reserva:
    os diretos caem numa conta de teste com velocidade limitada."""
    por_codigo: list[str] = []
    diretos: list[str] = []
    for parte in valor.split(","):
        p = parte.strip()
        if not p:
            continue
        if p.startswith("http"):
            if p not in diretos:
                diretos.append(p)
            continue
        base, _, ident = p.partition(":")
        if not ident or base not in bases:
            continue
        if "." not in ident.rsplit("/", 1)[-1]:
            ident += ".mp4"
        url = bases[base] + ident
        if url not in por_codigo:
            por_codigo.append(url)
    return por_codigo + diretos


def versoes(resto: str, bases: dict[str, str]) -> dict[str, list[str]]:
    v = {"dub": [], "leg": []}
    for campo in resto.split("\t"):
        chave, igual, valor = campo.partition("=")
        chave = chave.strip().lower()
        if igual and chave in v:
            v[chave] = links(valor, bases)
    return v


def ler_detalhes(texto: str):
    """detalhes.txt: tipo, título, ano, nota, classificação, popularidade, país.
    Devolve (popularidade exata, popularidade por título sem ano, anos exatos, anos por título
    sem ano quando não há conflito entre versões)."""
    pop_exata: dict[str, int] = {}
    pop_base: dict[str, int] = {}
    anos_exatos: dict[str, str] = {}
    anos_base: dict[str, str] = {}
    conflitos: set[str] = set()
    for linha in texto.splitlines():
        c = linha.split("\t")
        if len(c) < 6 or c[0] not in ("f", "s"):
            continue
        tipo = c[0]
        titulo = c[1].strip()
        if not titulo:
            continue
        chave = tipo + "|" + titulo
        base = sem_ano(titulo)
        chave_base = tipo + "|" + base
        popularidade = c[5].strip()
        if popularidade.lstrip("-").isdigit():
            valor = int(popularidade)
            pop_exata.setdefault(chave, valor)
            pop_base.setdefault(chave_base, valor)
        ano = c[2].strip()
        if ano.isdigit():
            anos_exatos.setdefault(chave, ano)
            atual = anos_base.setdefault(chave_base, ano)
            if atual != ano:
                conflitos.add(chave_base)
    for chave in conflitos:
        anos_base.pop(chave, None)
    return pop_exata, pop_base, anos_exatos, anos_base


def ler_destaques(texto: str):
    """destaques.txt: blocos "fila<TAB>Nome" e itens "tipo<TAB>título<TAB>letra<TAB>ano<TAB>capa".
    tipo: f = filme; s = série; a = anime; d = dorama (os dois últimos também são séries do catálogo)."""
    filas: dict[str, list[tuple[str, str, str, str]]] = {}
    fila = ""
    for linha in texto.splitlines():
        if not linha or linha.startswith("#"):
            continue
        c = linha.split("\t")
        if c[0] == "fila" and len(c) >= 2:
            fila = c[1].strip()
            filas.setdefault(fila, [])
            continue
        if fila and c[0] in ("f", "s", "a", "d") and len(c) >= 2 and c[1].strip():
            ano = c[3].strip() if len(c) >= 4 else ""
            capa = c[4].strip() if len(c) >= 5 else ""
            filas[fila].append((c[0], c[1].strip(), ano, capa))
    return filas


def main() -> int:
    saida = sys.argv[1] if len(sys.argv) > 1 else "saida"
    os.makedirs(saida, exist_ok=True)
    bruto_indice = baixar("indice.txt")
    if bruto_indice:
        gravar_bruto(saida, "indice.txt", bruto_indice)
    bases = ler_bases(bruto_indice)
    if not bases:
        print("indice.txt sem bases: nada gerado", file=sys.stderr)
        return 1

    brutos = baixar_varios(["fichas.txt", "detalhes.txt", "destaques.txt"])
    entradas_f = baixar_varios([f"filmes-{letra}.txt" for letra in LETRAS])
    entradas_f, mapa_filmes = corrige.corrigir_filmes_arquivos(entradas_f)
    entradas_s = baixar_varios([f"series-{letra}.txt" for letra in LETRAS])
    entradas_s = corrige.corrigir_series_arquivos(entradas_s)
    brutos["fichas.txt"] = corrige.corrigir_fichas_texto(brutos["fichas.txt"], mapa_filmes)
    for _nome, _texto in brutos.items():
        gravar_bruto(saida, _nome, _texto)
    capas: dict[str, str] = {}
    ids_tmdb: dict[str, str] = {}
    estado = ocultos.carregar_estado()
    for linha in brutos["fichas.txt"].splitlines():
        c = linha.split("\t")
        if len(c) >= 4 and c[0] in ("f", "s"):
            if c[3].startswith("/"):
                capas[c[0] + "|" + c[1]] = c[3].strip()
            ident = c[2].strip() if len(c) >= 3 else ""
            if ident.isdigit() and int(ident) > 0:
                ids_tmdb.setdefault(c[0] + "|" + c[1], ident)
    pop_exata, pop_base, anos_exatos, anos_base = ler_detalhes(brutos["detalhes.txt"])
    filas = ler_destaques(brutos["destaques.txt"])
    # O ano que o próprio destaques.txt mostra para o título serve de reserva quando
    # o detalhes.txt não tem o título (lançamentos ainda sem ficha no TMDB).
    ano_extra: dict[str, dict[str, str]] = {"f": {}, "s": {}}
    for itens in filas.values():
        for tipo_d, titulo_d, ano_d, _capa_d in itens:
            if not ano_d.isdigit():
                continue
            alvo = "f" if tipo_d == "f" else "s"
            for chave in (titulo_d, sem_ano(titulo_d)):
                atual = ano_extra[alvo].get(chave)
                if atual is None:
                    ano_extra[alvo][chave] = ano_d
                elif atual != ano_d:
                    ano_extra[alvo][chave] = ""

    def popularidade(tipo: str, titulo: str) -> int:
        valor = pop_exata.get(tipo + "|" + titulo)
        if valor is None:
            valor = pop_base.get(tipo + "|" + sem_ano(titulo), 0)
        return valor

    def ano_do_detalhes(tipo: str, titulo: str) -> str:
        return (anos_exatos.get(tipo + "|" + titulo) or anos_base.get(tipo + "|" + sem_ano(titulo))
                or ano_extra[tipo].get(titulo) or ano_extra[tipo].get(sem_ano(titulo)) or "")

    filmes: dict[str, list[str]] = {}
    series: dict[str, list[str]] = {}
    por_letra: dict[str, list[str]] = {}
    por_ano: dict[str, list[str]] = {}
    todos: list[str] = []

    def guardar(tipo: str, letra: str, linha: list[str]) -> None:
        texto = "\t".join(linha)
        todos.append(texto)
        por_letra.setdefault(f"{tipo}-{nome_letra(letra)}", []).append(texto)
        ano = ano_do_titulo(linha[1]) if tipo == "f" else (linha[5].strip() if len(linha) > 5 else "")
        if ano.isdigit():
            por_ano.setdefault(f"{tipo}-{ano}", []).append(texto)

    letras_f: dict[str, str] = {}
    for letra in LETRAS:
        nome_arquivo = f"filmes-{letra}.txt"
        texto_filmes = entradas_f.get(nome_arquivo, "")
        gravar_bruto(saida, nome_arquivo, texto_filmes)
        for bruta in texto_filmes.splitlines():
            titulo, tab, resto = bruta.partition("\t")
            titulo = titulo.strip()
            if not tab or not titulo:
                continue
            base = sem_ano(titulo)
            ano = ano_do_titulo(titulo)
            if not ano:
                ano = ano_do_detalhes("f", titulo)
                if not ano.isdigit():
                    ano = ""
            completo = f"{base} ({ano})" if ano else base
            v = versoes(resto, bases)
            # API do Saimo novo (R2) pelo ID do TMDB como primeira fonte; se nao houver la, os links antigos seguem.
            ident = ids_tmdb.get("f|" + completo) or ids_tmdb.get("f|" + titulo) or ids_tmdb.get("f|" + base)
            if ident:
                for chave in ("dub", "leg"):
                    if v[chave]:
                        api = f"{API_SAIMO}?tipo=movie&id={ident}&versao={chave}"
                        if api not in v[chave]:
                            v[chave].insert(0, api)
            # Links que ja falharam antes ficam de fora; a versao cai para a proxima fonte.
            for chave in ("dub", "leg"):
                v[chave] = [u for u in v[chave] if not ocultos.oculto(estado, u)]
            if not v["dub"] and not v["leg"] or completo in filmes:
                continue
            caminho = capas.get("f|" + completo) or capas.get("f|" + titulo) or capas.get("f|" + base)
            capa = CAPA + caminho if caminho else ""
            linha = ["f", completo, capa, " ".join(v["dub"]), " ".join(v["leg"]), ""]
            filmes[completo] = linha
            letras_f[completo] = letra
            guardar("f", letra, linha)

    letras_s: dict[str, str] = {}
    for letra in LETRAS:
        nome_arquivo = f"series-{letra}.txt"
        texto_series = entradas_s.get(nome_arquivo, "")
        gravar_bruto(saida, nome_arquivo, texto_series)
        for bruta in texto_series.splitlines():
            c = bruta.split("\t")
            if len(c) < 3 or not c[0].strip():
                continue
            titulo = c[0].strip()
            if titulo in series:
                continue
            base = sem_ano(titulo)
            ano = c[1].strip()
            if not ano:
                ano = ano_do_detalhes("s", titulo)
            caminho = (capas.get("s|" + titulo) or (capas.get(f"s|{titulo} ({ano})") if ano else "")
                       or capas.get("s|" + base))
            capa = CAPA + caminho if caminho else ""
            linha = ["s", titulo, capa, letra, c[2].strip(), ano]
            series[titulo] = linha
            letras_s[titulo] = letra
            guardar("s", letra, linha)

    if len(filmes) < 1000:
        print(f"só {len(filmes)} filmes: o site deve estar fora; nada gravado", file=sys.stderr)
        return 1

    # Ocultar (nao apagar): testa o primeiro link de cada versao. Depois tira da lista os links
    # que falharam FALHAS_PARA_OCULTAR vezes seguidas; o titulo so some quando todas as fontes
    # das duas versoes estao ocultas, e volta sozinho quando um link abre de novo.
    urls_teste = []
    for linha in filmes.values():
        for campo in (linha[3], linha[4]):
            if campo.strip():
                urls_teste.append(campo.split()[0])
    estado, abriram, testados = ocultos.atualizar(estado, urls_teste)
    print(f"ocultos: {abriram} de {testados} links testados abriram")
    for chave, linha in list(filmes.items()):
        dub = [u for u in linha[3].split() if not ocultos.oculto(estado, u)]
        leg = [u for u in linha[4].split() if not ocultos.oculto(estado, u)]
        if not dub and not leg:
            del filmes[chave]
            continue
        linha[3] = " ".join(dub)
        linha[4] = " ".join(leg)
    todos = []
    por_letra = {}
    por_ano = {}
    for titulo, linha in filmes.items():
        guardar("f", letras_f[titulo], linha)
    for titulo, linha in series.items():
        guardar("s", letras_s[titulo], linha)

    # Procurar o item do catálogo correspondente a um título do destaques.txt. O título pode
    # vir sem ano (foi completado pelo detalhes.txt) ou com um ano que não bate com o do catálogo.
    por_base_filme: dict[str, list[str]] = {}
    for chave in filmes:
        por_base_filme.setdefault(sem_ano(chave), []).append(chave)
    por_base_serie: dict[str, list[str]] = {}
    for chave in series:
        por_base_serie.setdefault(sem_ano(chave), []).append(chave)

    def achar_filme(titulo: str, ano_d: str) -> list[str] | None:
        if titulo in filmes:
            return filmes[titulo]
        base = sem_ano(titulo)
        if ano_d and f"{base} ({ano_d})" in filmes:
            return filmes[f"{base} ({ano_d})"]
        candidatos = por_base_filme.get(base) or []
        if len(candidatos) == 1:
            return filmes[candidatos[0]]
        if ano_d:
            for chave in candidatos:
                if ano_do_titulo(chave) == ano_d:
                    return filmes[chave]
        return None

    def achar_serie(titulo: str, ano_d: str) -> list[str] | None:
        if titulo in series:
            return series[titulo]
        base = sem_ano(titulo)
        if ano_d and f"{base} ({ano_d})" in series:
            return series[f"{base} ({ano_d})"]
        candidatos = por_base_serie.get(base) or []
        if len(candidatos) == 1:
            return series[candidatos[0]]
        return None

    fileiras: list[str] = []
    ja_usadas: set[str] = set()   # títulos que já ganharam fileira (as próximas não repetem)

    def por(fileira: str, linha: list[str], marca: str, na_fila: set[str] | None = None) -> bool:
        chave = marca + "|" + linha[1]
        if not linha[2]:
            return False
        if na_fila is not None:          # fileira curada: só não repete dentro dela mesma
            if chave in na_fila:
                return False
            na_fila.add(chave)
            ja_usadas.add(chave)
        else:                            # fileira montada: só títulos que ainda não apareceram
            if chave in ja_usadas:
                return False
            ja_usadas.add(chave)
        fileiras.append(fileira + "\t" + "\t".join(linha))
        return True

    # 1) Fileiras curadas do destaques.txt (Em alta, Séries em alta, Lançamentos de 2026...).
    # O mesmo título pode aparecer em "Em alta" e em "Lançamentos de 2026", mas não duas vezes na mesma fileira.
    ordem_filas = ORDEM_DESTAQUES + [nome for nome in filas if nome not in ORDEM_DESTAQUES]
    for nome_fileira in ordem_filas:
        n = 0
        na_fila: set[str] = set()
        for tipo_d, titulo_d, ano_d, capa_d in filas.get(nome_fileira, []):
            if n >= LIMITE_DESTAQUE:
                break
            if tipo_d == "f":
                linha = achar_filme(titulo_d, ano_d)
                marca = "f"
            else:
                linha = achar_serie(titulo_d, ano_d)
                marca = "s"
            if linha and not linha[2] and capa_d.startswith("/"):
                linha = list(linha)
                linha[2] = CAPA + capa_d
            if linha and por(nome_fileira, linha, marca, na_fila):
                n += 1

    # 2) Fileiras do ano vigente: todos os títulos do ano, os mais populares primeiro.
    ano_atual = str(datetime.date.today().year)
    for rotulo, catalogo, tipo in (("Filmes", filmes, "f"), ("Séries", series, "s")):
        nome_fileira = f"{rotulo} de {ano_atual}"
        ordem = sorted(catalogo.values(), key=lambda l: (-popularidade(tipo, l[1]), sem_ano(l[1]).casefold()))
        n = 0
        for linha in ordem:
            if n >= LIMITE:
                break
            ano_linha = ano_do_titulo(linha[1]) if tipo == "f" else linha[5].strip()
            if ano_linha != ano_atual:
                continue
            if por(nome_fileira, linha, tipo):
                n += 1

    # 3) Populares (detalhes.txt), filmes e séries.
    for nome_fileira, catalogo, tipo in (("Filmes populares", filmes, "f"), ("Séries populares", series, "s")):
        n = 0
        ordem = sorted(catalogo.values(), key=lambda l: (-popularidade(tipo, l[1]), sem_ano(l[1]).casefold()))
        for linha in ordem:
            if n >= LIMITE:
                break
            if por(nome_fileira, linha, tipo):
                n += 1

    def gravar(nome: str, linhas: list[str]) -> None:
        linhas = [l for l in linhas if _visivel_texto(l, estado)]
        with open(os.path.join(saida, nome), "w", encoding="utf-8", newline="\n") as arquivo:
            arquivo.write("\n".join(linhas))

    gravar("estado-links.txt", ocultos.escrever_estado(estado).splitlines())
    gravar("linhas.txt", [str(int(time.time()))] + fileiras)
    gravar("busca.txt", todos)
    for chave, linhas in por_letra.items():
        gravar(f"cat-{chave}.txt", sorted(linhas, key=lambda l: l.split("\t")[1].casefold()))
    for chave, linhas in por_ano.items():
        gravar(f"cat-{chave}.txt", sorted(linhas, key=lambda l: l.split("\t")[1].casefold()))
    # series.txt: todas as séries numa lista só (app Android), as mais populares
    # primeiro e as sem capa no fim. Colunas: título, capa, letra, parte, ano.
    lista_series = sorted(series.values(),
                          key=lambda l: (bool(l[2]), popularidade("s", l[1])), reverse=True)
    gravar("series.txt", ["\t".join([l[1], l[2], l[3], l[4], l[5]]) for l in lista_series])
    print(f"filmes: {len(filmes)}, séries: {len(series)}, fileiras: {len(fileiras)} itens, "
          f"arquivos por ano: {len(por_ano)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
