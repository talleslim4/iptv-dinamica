# Agregador de listas públicas (fontes extras + confiança)

Especificação para quem for construir. Objetivo: coletar **listas públicas e abertas**,
medir cada link, dar uma **nota de confiança** e usar isso para dar **fontes extras** aos
nossos canais/filmes — **sem apagar nada da nossa lista**. Vale para canais ao vivo e para o
catálogo de filmes/séries.

## Regra de ouro

A nossa playlist (`docs/playlist.m3u`) continua sendo a base. Nenhum link nosso é removido.
Tudo que vem de fora entra como **fonte adicional** do mesmo item. O app já troca de fonte
sozinho quando uma cai, então cada fonte extra é proteção contra item fora do ar.

## Limite de fontes (NÃO fazer)

Só listas **públicas, abertas e gratuitas**: iptv-org, canais FAST (Pluto, Samsung TV Plus,
Plex), transmissões oficiais de emissoras. **Não** coletar de Pastebin, Telegram, fóruns e
afins: são quase sempre logins de servidores pagos vazados (`.../usuario/senha/...`), ou seja,
conta de terceiro usada sem permissão — a mesma razão de não incluirmos os links Xtream do
iptvopen. Isso vale inclusive "só como backup": o link continua usando o acesso de outra
pessoa. Um link com `get.php?username=...&password=...` ou `/usuario/senha/123.ts` é
descartado na coleta, venha de onde vier.

## A chave de junção (o ponto crítico)

Para saber que "Globo RJ HD", "GLOBO RIO" e "Rede Globo" são o mesmo canal, use **a mesma
regra de nome do guia**. Ela já existe em três lugares e tem de continuar idêntica:

- Python: `gerar_guia.py` → `partes()` / `chave()` / `candidatas()`
- Android: `android/app/src/main/java/app/tvtiles/iptv/Guia.java` (mesmas funções)
- Roku: `roku/components/CarregaLista.brs` → `partesGuia()` / `candidatas()`

O agregador deve **importar** essas funções de `gerar_guia.py`, não reescrevê-las. Se a chave
divergir, o mesmo canal entra duplicado e nada casa. Filmes/séries juntam por **título + ano**
(reaproveitar a normalização de título que o catálogo já usa).

## Onde mexer

### Repositório (automação)

| Arquivo | Estado | O que fazer |
|---|---|---|
| `listas.json` | **novo**, na raiz | Cadastro das fontes. Ver formato abaixo. |
| `agregar_listas.py` | **novo**, na raiz | Baixa cada lista, filtra links proibidos, junta por `chave()`, grava a saída. |
| `medir_qualidade.py` | existe | Já mede filmes/séries e guarda cache por link. Estender para medir também as fontes de canais e guardar **histórico diário** (ver "Confiança"). |
| `.github/workflows/filmes.yml` | existe | Adicionar passo que roda `agregar_listas.py`, no mesmo padrão dos passos atuais (timeout, `continue-on-error`). Rodar **antes** da medição. |
| Ramo `filmes` (`linhas.txt`, `cat-*.txt`, etc.) e `docs/playlist.m3u` | existe | Saída: fontes extras anexadas ao item existente; canais novos numa seção `Descobertos`. |

### App Android (`android/app/src/main/java/app/tvtiles/iptv/`)

| Arquivo | O que fazer |
|---|---|
| `CatalogoRemoto.java` / `CarregaLista` | Ler as fontes extras e o campo de confiança da playlist. |
| `Qualidade.java` | Já ordena fontes por qualidade; somar a confiança na ordenação. |
| `Sections.java` | Aba "Descobertos" (canais que vieram de fora, fora da quarentena). |
| `GradeAoVivo.java` / `ChannelAdapter.java` / `FilmeActivity.java` | Selo "FHD · 98%". |

### App Roku (`roku/components/`)

| Arquivo | O que fazer |
|---|---|
| `CarregaLista.brs` | Lê a playlist e monta as abas; anexar as fontes extras aqui. |
| `Catalogo.brs` / `ItemFilme.brs` | Selo de qualidade + confiança nos filmes. |

## `listas.json` (formato sugerido)

```json
{
  "fontes": [
    {
      "id": "iptv-org-br",
      "tipo": "canais",
      "url": "https://iptv-org.github.io/iptv/countries/br.m3u",
      "confianca": 70,
      "estado": "ativa"
    },
    {
      "id": "exemplo-nova",
      "tipo": "canais",
      "url": "https://.../lista.m3u",
      "confianca": 50,
      "estado": "quarentena"
    }
  ]
}
```

- `tipo`: `canais` ou `filmes`.
- `estado`: `quarentena` (medida, mas **não** sai no app) → `ativa` depois de passar em 3
  medições em dias diferentes → `suspensa` quando a nota cai demais.

## Medição (estender `medir_qualidade.py`)

Por link, já por dia:
1. **Responde?** abre e em quanto tempo começa.
2. **Qualidade real:** resolução via ffprobe (FHD ≥1000, HD ≥700, usando
   `max(altura, largura*9/16)` como hoje) e codec. **HEVC/H.265 ganha marca** — a TV box
   não toca; esse link vai para o fim da fila nos aparelhos fracos.
3. **Histórico:** guardar o resultado de cada dia (ex.: últimos 7). Daí sai o "6 de 7 dias".

Manter os limites de hoje: poucas sondagens por servidor, fila intercalada por host, falha
conta como desconhecido (não como pior), teto de tempo por env.

## Confiança

- **Por link:** dias no ar (histórico) × qualidade × se o aparelho toca o codec.
- **Por lista:** % de links que funcionam, frequência de quebra, e concordância com o que já
  temos. Lista que vive caindo perde nota; os links dela vão para o fim.
- **Ordem final das fontes de um item:** a **nossa** funcionando primeiro, depois as externas
  por nota decrescente. Link morto fica **escondido, não apagado** — se voltar, reaparece.

## Fases

1. **Canais** com listas públicas: `listas.json`, coleta+junção, medição com histórico, saída
   como fontes extras. Rende rápido (cada extra já vira proteção contra canal fora do ar).
2. **Filmes/séries:** mesmo esquema sobre o catálogo atual, com nota por servidor.
3. **App:** selo de confiança e aba "Descobertos" nas três plataformas.

## Checklist de segurança (repetir a cada publicação)

- `grep` na saída e no código por `get.php`, `username=`, `password=`, `/usuario/senha/` — e
  descartar esses links na coleta.
- Nunca publicar e-mail/credenciais; nunca o APK do Não Inviabilize.
- Publicação no repositório/release pede OK do dono a cada vez.
