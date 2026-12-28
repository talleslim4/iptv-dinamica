# SDK e APIs Orsay usados pelo port

Referências: Samsung Device API Guide (Orsay / Legacy Platform) e
`AppCommon`, documentação comunitária de widgets Orsay (`config.xml`,
`widget.info`, `widgetlist.xml`) e players Orsay de código aberto
(`GuiPlayer.js` do MediaBrowser/Jellyfin, BBC `bigscreen-player`).

O SDK/emulador Orsay oficial **não foi obtido nem confirmado** para o Windows
atual; nada aqui foi validado em emulador. O empacotamento não depende do SDK:
o ZIP e o `widgetlist.xml` seguem o formato real de widgets Orsay publicados.

## 1. Plugins Legacy declarados em `index.html`

| id | classid | Papel no port |
| --- | --- | --- |
| `pluginPlayer` | `clsid:SAMSUNG-INFOLINK-PLAYER` | player de vídeo principal (INFOLINK Player) |
| `pluginSEF` | `clsid:SAMSUNG-INFOLINK-SEF` | player/streaming alternativo (fallback do INFOLINK e para HLS) |
| `PluginAppCommon` | `clsid:SAMSUNG-INFOLINK-APPCOMMON` | registro opcional de teclas de mídia (`RegisterPlaybackKey`) |
| `pluginNNavi` | `clsid:SAMSUNG-INFOLINK-NNAVI` | leitura do código do modelo (diagnóstico) |

Os objetos ficam fora da tela com 1 px. Em navegador, os
`<script src="$MANAGER_WIDGET/...">` retornam 404 (ou um stub no teste); o app
detecta a ausência e usa o modo de prévia.

A detecção é passiva: `OrsayTV` testa a existência dos métodos
(`InitPlayer`/`StartPlayback`/`Stop` no `pluginPlayer`; `Open`/`Execute`/`Close`
no `pluginSEF`; `RegisterPlaybackKey` no `PluginAppCommon`), e `Player` repete a
verificação no momento de abrir.

### 1.1 `Common.API.Widget`

`Common.API.Widget` é instanciado com `new Common.API.Widget()` (com queda para
chamada direta se o construtor lançar). Usos, sempre em `try/catch`:

- `Widget.sendReadyEvent()` — avisa o sistema que o widget terminou de
  carregar (`OrsayTV.iniciar`; o diagnóstico mostra `Ready enviado: sim/nao`).
- `Widget.sendReturnEvent()` / `Widget.sendExitEvent()` — ao sair
  (`OrsayTV.sair(false)` / `OrsayTV.sair(true)`).
- `Widget.blockNavigation(ev)` — bloqueia a navegação/atalhos padrão da TV
  para uma tecla tratada pelo app (`OrsayTV.bloquear`, chamado em todo
  `keydown` consumido). Falha vira uma ocorrência no diagnóstico.

### 1.2 `Common.API.TVKeyValue`

`TVKeyValue` é instanciado com `new Common.API.TVKeyValue()` (falha = `null`).
Suas constantes (`KEY_LEFT`, `KEY_RIGHT`, `KEY_UP`, `KEY_DOWN`, `KEY_ENTER`,
`KEY_RETURN`, `KEY_PLAY`, `KEY_PAUSE`, `KEY_STOP`, `KEY_REWIND`, `KEY_FF`,
`KEY_CHUP`, `KEY_CHDOWN`, `KEY_EXIT`, `KEY_PLAY_PAUSE`) são aceitas **além**
da tabela própria: o código cru do evento é comparado primeiro com os códigos
conhecidos e também com a constante correspondente, quando ela existe.

### 1.3 `PluginAppCommon`

- `registrarTeclasMidia()` (chamado em `OrsayTV.iniciar`): se o objeto
  `PluginAppCommon` expõe `RegisterPlaybackKey`, chama `RegisterPlaybackKey()`
  e registra o retorno (`ok`/`falhou`) no diagnóstico; sem o método, registra
  `PluginAppCommon ausente` e segue. As teclas de mídia continuam chegando pelo
  teclado normal quando o sistema as entrega.
- Desligável em `window.ORSay.REGISTRAR_TECLAS_MIDIA = false`; nesse caso o
  diagnóstico mostra `Registro de teclas de midia: desativado (...) e
  RegisterPlaybackKey não é chamado.

### 1.4 Ciclo de vida

`OrsayTV.iniciar({aoCiclo})` instala, em `window`:

| Evento | Chamada a `aoCiclo` | Ação no app |
| --- | --- | --- |
| `onShow` | `'mostrar'` | `P.retomarPelaTV()` |
| `onResume` | `'retomar'` | `P.retomarPelaTV()` |
| `onPause` | `'pausar'` | `P.pausarPelaTV()` (pausa a reprodução e guarda a posição) |
| `onHide` | `'pausar'` | `P.pausarPelaTV()` |

Segunda chamada de `iniciar` só refoca `#key-anchor`. O DOM não usa
`visibilitychange`.

### 1.5 `pluginNNavi`

`GetModelCode()` (quando existe) é chamado no diagnóstico e vira a linha
`Modelo (NNavi): ...`; ausência → `NNavi ausente`; exceção → `GetModelCode falhou`.

## 2. Teclas: códigos crus → códigos internos

`orsay.js` (`tecla(codigoCru)`) converte os códigos do WebKit Orsay (Legacy) e
os códigos padrão web para o conjunto interno `T`:

| Ação | Código interno | Códigos crus aceitos |
| --- | --- | --- |
| OK / Enter | 13 | 13, 29443, 65376, `KEY_ENTER` |
| Esquerda | 37 | 4, 37, `KEY_LEFT` |
| Direita | 39 | 5, 39, `KEY_RIGHT` |
| Cima | 38 | 29460, 38, `KEY_UP` |
| Baixo | 40 | 29461, 40, `KEY_DOWN` |
| Voltar | 461 | 8, 27, 88, 461, 10009, 65385, `KEY_RETURN` |
| Sair | 45 | 45, `KEY_EXIT` |
| Parar | 413 | 70, 413, `KEY_STOP` |
| Play | 415 | 71, 415, `KEY_PLAY` |
| Avançar | 417 | 72, 417, `KEY_FF` |
| Recuar | 412 | 69, 412, `KEY_REWIND` |
| Pause | 19 | 74, 19, `KEY_PAUSE` |
| Play/Pause (toggle) | 10252 | 179, 10252, `KEY_PLAY_PAUSE` |
| Canal + | 33 | 427, 33, `KEY_CHUP` |
| Canal − | 34 | 428, 34, `KEY_CHDOWN` |

- Backspace (8) com `<input>` focado **não** é mapeado pelo app: em `app.js`
  o `keydown` com `cru === 8` em input retorna sem bloquear; Voltar (461) no
  input só tira o foco do campo.
- Em prévia sem adaptador (`OrsayTV` ausente), o app usa os códigos crus.
- Teclas não mapeadas retornam `0` e são ignoradas.
- `anotarTecla` guarda as **16** últimas teclas cruas no histórico do
  diagnóstico; a linha mostra `Ultima tecla: cru -> interno | Historico: ...`.
- `PLAY_PAUSA` fora do player não faz nada; dentro do player equivale ao OK
  (pausa/continua).

## 3. Player INFOLINK (`pluginPlayer`)

### 3.1 Abertura (`iniciarInfolink`)

1. Registra os callbacks nomeados em `window.MinhaTVPlayer` (chaves
   `s<id>_<Evento>`, apontadas para `MinhaTVPlayer.s<id>_<Evento>`); callbacks
   de sessões antigas viram `function () {}` ao trocar/parar.
2. `SetTotalBufferSize(40 * 1024 * 1024)` uma vez, se existir.
3. Se `posicao > 0` e `ResumePlay` existe: `SetDisplayArea` e
   `ResumePlay(urlPlayer, posicao)`; retorno `false`/`0` → cai para
   `InitPlayer` + `StartPlayback`.
4. `InitPlayer(urlPlayer)`; retorno `false`/`0` → tenta SEF na mesma sessão
   (`trocarParaSef`); se SEF não existe, `aoErro('init')`.
5. `SetDisplayArea(x, y, w, h)` (área atual, seção 5).
6. `StartPlayback(posicao)` (posição em segundos; `0` se não houver); retorno
   `false`/`0` → tenta SEF; se SEF não existe, `aoErro('inicio')`.
7. Arma o watchdog de abertura (`ORSay.LIMITE_ABERTURA` = 20000 ms).

`urlPlayer` (`prepararUrl`): HLS VOD = `url + '|COMPONENT=HLS'`; HLS ao vivo =
`url + '|HLSSLIDING|COMPONENT=HLS'`; URL que já contém `|` ou não é HLS fica
como está. `ehHls` = `.m3u8` ou (ao vivo sem extensão de arquivo conhecida).

### 3.2 Callbacks e eventos

| Callback INFOLINK | Efeito |
| --- | --- |
| `OnBufferingComplete` | sessão **pronta** (`aoPronto`) |
| `OnCurrentPlayTime(ms)` | tempo em ms; primeiro valor > 0 sem `OnBufferingComplete` também marca pronto; depois chama `aoTempo(ms)` |
| `OnStreamInfoReady` | `GetDuration()` → `aoDuracao(ms)` |
| `OnRenderingComplete` | `aoFim`; o player chama `Stop()` |
| `OnConnectionFailed` | `aoErro('conexao')` |
| `OnNetworkDisconnected` | `aoErro('conexao')` |
| `OnAuthenticationFailed` | `aoErro('auth')` |
| `OnRenderError(code)` | `aoErro('render')` |
| `OnStreamNotFound` | `aoErro('nao-encontrado')` |
| `OnBufferingStart` / `OnBufferingProgress(pct)` | `aoBuffer(-1 / pct)` (diagnóstico) |
| `OnResolutionChanged(w, h)` | registrado no log de eventos |

Erro em qualquer callback chama `aoErro(...)` e encerra a sessão. Watchdog de
20 s sem sinal de vida → `aoErro('tempo', 'sem imagem em 20000 ms')`.

### 3.3 Controles

- `pausar()`/`continuar()`: `Pause()` / `Resume()`; retorno `false`/`0`/`-1`
  é tratado como recusa. Só pausa depois de `pronto`.
- `parar()`: desativa a sessão, zera callbacks e chama `Stop()`.
- `buscar(alvoSeg)` (VOD): diferença em segundos inteiros → `JumpForward(dif)`
  ou `JumpBackward(-dif)`; se o plugin recusar, `reposicionar` (para, tenta
  `ResumePlay(url, alvo)` ou `InitPlayer` + `StartPlayback(alvo)`).
- `GetDuration()` em ms; `tempo()` em ms.

## 4. Player SEF (`pluginSEF`)

Usado quando o plugin INFOLINK não existe, ou como fallback se `InitPlayer`/
`StartPlayback` do INFOLINK recusarem (uma vez por sessão, `tentouSef`).

- `Open`: HLS → `Open('StreamingPlayer', '1.0', 'StreamingPlayer')`; demais →
  `Open('Player', '1.010', 'Player')`.
- `OnEvent(tipo, param)` com os códigos (`EVENTOS_SEF`): `1` CONNECTION_FAILED,
  `2` AUTHENTICATION_FAILED, `3` STREAM_NOT_FOUND, `4` NETWORK_DISCONNECTED,
  `6` RENDER_ERROR, `7` RENDERING_START, `8` RENDERING_COMPLETE, `9`
  STREAM_INFO_READY, `10` DECODING_COMPLETE, `11` BUFFERING_START, `12`
  BUFFERING_COMPLETE, `13` BUFFERING_PROGRESS, `14` CURRENT_PLAYBACK_TIME.
- `Execute('SetDisplayArea', x, y, w, h)`; `Execute('InitPlayer', url)`;
  `Execute('StartPlayback', pos)`; `Execute('Pause')`; `Execute('Resume')`;
  `Execute('Stop')`; `Execute('GetDuration')`;
  `Execute('JumpForward'|'JumpBackward', segundos)`.
- Retornos `0`/`false`/`-1` em `InitPlayer`/`StartPlayback` = erro.
- Ao encerrar: `Execute('Stop')`, `OnEvent = ignorar`, `Close()`.

## 5. Área do vídeo (960x540)

O plano de vídeo Legacy é separado do DOM. `SetDisplayArea(x, y, w, h)`:

| Estado | Área | Constante |
| --- | --- | --- |
| Tela cheia (sem OSD) | `[0, 0, 960, 540]` | `AREAS.cheia` |
| OSD visível (faixa, barra ou aviso) | `[140, 0, 680, 383]` | `ORSay.AREA_OSD` / `AREAS.osd` |

A área OSD é um 16:9 (680x383) no topo do plano; o restante fica livre para a
faixa/barra HTML. O app alterna automaticamente (ver relatório técnico, 2.2).

## 6. Prévia HTML5 (fora da TV)

`detectar()` só devolve `html5` quando `emTV()` é falso e há `document`. Cria
(reaproveita) um `<video class="orsay-video">` anexado à tela do player, com
`playsinline`/`webkit-playsinline`, `preload='auto'`; `src = url` (sem sufixo
de componente); `onplaying` → pronto; `ontimeupdate` → `aoTempo(ms)`;
`onloadedmetadata`/`ondurationchange` → duração (e aplica `posicao` inicial);
`onwaiting` → `aoBuffer(-1)`; `onended` → `aoFim`; `onerror` → `aoErro('render')`.
Faixas de áudio/legenda (`faixas/escolherAudio/escolherLegenda`) só existem
nesse backend; o player Legacy não expõe listas de faixas.

## 7. Metadados e empacotamento

### 7.1 `widget.info` (raiz do widget)

```
Use Alpha Blending? = Yes
Screen Resolution = 1280x720
```

### 7.2 `config.xml` (raiz do widget)

```xml
<?xml version="1.0" encoding="UTF-8"?>
<widget xmlns="http://www.samsung.com/">
  <ThumbIcon itemtype="string">icons/small.png</ThumbIcon>
  <BigThumbIcon itemtype="string">icons/big.png</BigThumbIcon>
  <ListIcon itemtype="string">icons/list.png</ListIcon>
  <BigListIcon itemtype="string">icons/biglist.png</BigListIcon>
  <category itemtype="Video">Videos</category>
  <autoUpdate itemtype="boolean">n</autoUpdate>
  <ver itemtype="string">1.7.4-orsay.1</ver>
  <fullwidget itemtype="boolean">y</fullwidget>
  <type itemtype="string">user</type>
  <srcctl itemtype="boolean">y</srcctl>
  <ticker itemtype="boolean">n</ticker>
  <childlock itemtype="boolean">n</childlock>
  <videomute itemtype="boolean">n</videomute>
  <dcont itemtype="boolean">y</dcont>
  <widgetname itemtype="string">Minha TV</widgetname>
  <description itemtype="string">...</description>
  <width itemtype="string">1280</width>
  <height itemtype="string">720</height>
  <author itemtype="group"><name itemtype="string">Minha TV</name></author>
</widget>
```

Ícones (tamanhos reais conferidos pelo empacotador): `small.png` 106x87,
`big.png` 115x95, `list.png` 85x70, `biglist.png` 95x78.

### 7.3 ZIP do widget

- `config.xml`, `widget.info`, `index.html`, `estilo.css` na **raiz**;
- `icons/*.png`, `js/**`, `fontes/**` ao lado;
- data fixa 1980-01-01, permissões 100644, deflate 9 → bytes determinísticos;
- **não** é `.wgt` (isso é Tizen).

### 7.4 `widgetlist.xml` (servido em `http://IP/widgetlist.xml`)

```xml
<?xml version="1.0" encoding="UTF-8"?>
<rsp stat="ok">
<list>
<widget id="MinhaTV">
<title>Minha TV</title>
<compression type="zip" size="280801"/>
<description>Canais ao vivo, filmes e series para Samsung Orsay</description>
<download>http://192.168.0.10/minha-tv-orsay-1.7.4-orsay.1.zip</download>
</widget>
</list>
</rsp>
```

- `size` = tamanho real do ZIP em bytes;
- URL sem `:80` quando a porta é 80;
- o servidor incluso regenera o arquivo com o host/porta reais ao subir.

## 8. Armazenamento

`localStorage` é acessado só em `js/platform/orsay.js` (`OrsayTV.ler/gravar/
apagar`), com teste de escrita/remoção (`__minhatv_teste__`) na primeira
utilização. Em exceção (cota, bloqueio, indisponível), cai para um mapa em
memória da sessão e o diagnóstico mostra `Armazenamento: memoria (nao persiste
ao fechar)`.

Chaves usadas (JSON): `config`, `favoritos`, `continuar`, `lembretes`,
`fonteBoa`, `temposVod`, `versao`, `semAdulto`, `ordensCat`, `basesSeries`.

## 9. Rede

- `XMLHttpRequest` somente (sem `fetch`), com `onreadystatechange`, timer
  manual (`45000 ms` padrão) e `abort()`.
- Listas, catálogo, guia, sinopses e Xtream usam XHR direto (o WebKit Orsay é
  permissivo para widgets; na prévia Chrome o teste serve tudo em
  `127.0.0.1` e bloqueia rede externa via CDP `Fetch`).
- A sondagem de fontes VOD lê os cabeçalhos em `readyState >= 2`, aborta o
  pedido e guarda a URL final (`responseURL`) para entregar ao player.
- O servidor de instalação (`ferramentas/servidor.py`) é HTTP, porta 80.

## 10. Erros e diagnóstico

- `OrsayTV.diagnostico()`: modo, versão do port, `Common.API.Widget`/`TVKeyValue`,
  `pluginPlayer`, `pluginSEF`, `PluginAppCommon`, `NNavi`, armazenamento,
  viewport/tela, última tecla + histórico, User-Agent e últimas ocorrências.
- `Player.diagnostico()`: backend, sessão ativa (backend/estado/pronto), área,
  última URL enviada (completa, inclusive query string) e os 6 últimos eventos
  (lista completa até 40 em `Player.eventos()`).
- `window.MinhaTVDiag()` imprime e devolve as mesmas linhas (Web Inspector).
- Tela **Ajustes → Diagnóstico da TV** mostra as linhas sobre o palco.
- Eventos do player no diagnóstico seguem o formato `abrir <backend> AO VIVO|
  VOD pos=N url=...`, `pronto (<backend>)`, `fim do stream (...)`,
  `erro <motivo>: <detalhe>`.
