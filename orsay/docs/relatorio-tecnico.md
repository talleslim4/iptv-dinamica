# Relatório técnico — Minha TV para Samsung Orsay

Porte do IPTV Dinâmica / Minha TV 1.7.4 (app webOS/Tizen) para Samsung Orsay
(Legacy Platform), alvo **UN40J5200AGXZD** (`T-N14MJUABC 1080.0`, 1280x720).

- Branch: `feature/samsung-orsay`, criada de `samsung-v1.7.4`
  (`65b657a78eff4b23b3642333ce105715cdcf207c`). `main` e o código webOS/Tizen
  não foram alterados.
- Toda a entrega vive em `orsay/`; o port é código real, não esboço.

Resumo do estado: **código, empacotamento e testes locais concluídos**;
**execução em TV física não realizada** — tudo dependente da TV está
classificado como *Dependente de hardware físico* em
[matriz-compatibilidade.md](matriz-compatibilidade.md) e [testes.md](testes.md).

## 1. O que foi preservado do app original

O porte não reescreveu regras de negócio: `orsay/app/js/core/logica.js` é
**cópia idêntica** de `webos/app/logica.js` — mesmo conteúdo, apenas com fim de
linha LF garantido por `orsay/.gitattributes` (o teste estático compara o texto
normalizando CRLF/LF). Ficam no núcleo, sem mudança de comportamento:

- leitura de listas M3U (`#EXTINF`, `group-title`, `tvg-*`, URL por linha),
  normalização de nomes, detecção de qualidade (FHD/HD/SD/4K...), versão
  dublada/legendada, limpeza de nomes;
- agrupamento de entradas com o mesmo título em um item com **múltiplas fontes**
  (`fontes[]`), com fontes frágeis limitadas a 6 por canal;
- catálogo em pedaços (`linhas.txt`, `cat-f-LETRA.txt`, `cat-s-LETRA.txt`,
  `indice.txt`, `series-LETRA-PARTE.txt`), Xtream (`api`), guia XMLTV/linhas.txt,
  sinopses, busca, categorias/letras, "recentes", infantil;
- classificação de tipo (canal, filme, série), episódios, ordenação.

A interface foi portada de `webos/app/app.js` mantendo estrutura de telas,
textos, ícones e fluxo. O que mudou foi a **camada de plataforma** e os
detalhes de compatibilidade WebKit (seção 3).

## 2. Arquitetura em camadas (`orsay/app/`)

```
index.html
  ├─ plugins Legacy (<object classid="clsid:SAMSUNG-INFOLINK-...">)
  ├─ #key-anchor (foco do controle)
  └─ #palco (1280x720) ── #app (1920x1080 escalado 2/3)
        ├─ #rail > #menu
        ├─ #conteudo
        ├─ #detalhe / #player / #diagnostico / #aviso
  scripts: config → icones → core/logica → platform/orsay → platform/player → ui/app
```

| Camada | Arquivo | Responsabilidade |
| --- | --- | --- |
| Configuração | `js/config.js` | fontes padrão (`CATALOGO_PADRAO`, `FONTES_AO_VIVO`, `EXTRAS_PADRAO`, `GUIA_PADRAO`, `SINOPSES_URL`, `LISTA_TESTE`) e `window.ORSay` (versão, `AREA_OSD`, tempos) |
| Core | `js/core/logica.js` | dados puros, sem DOM nem plataforma |
| Plataforma | `js/platform/orsay.js` | detecção passiva de APIs, teclas, foco/widget, ciclo de vida, storage, diagnóstico |
| Player | `js/platform/player.js` | sessões de vídeo, escolha INFOLINK > SEF > HTML5(prévia), área, tempo, busca, fallback, watchdog |
| Interface | `js/ui/app.js`, `js/ui/icones.js`, `estilo.css` | telas, grade virtual, foco, teclado, player `P`, diagnóstico |
| HTML | `index.html` | plugins, palco, ordem dos scripts |

### 2.1 Adaptador de plataforma (`orsay.js`, `window.OrsayTV`)

- **Detecção passiva** de `Common.API.Widget`, `Common.API.TVKeyValue`,
  `pluginPlayer`/`pluginSEF`/`PluginAppCommon`/`pluginNNavi` e dos métodos de
  cada plugin, sem chamar nada que possa travar.
- `emTV()` é verdadeiro quando qualquer API Legacy está presente.
- **Teclas** (`tecla(codigoCru)`): mapeia códigos Legacy e códigos web para os
  códigos internos `T.*` (setas, OK, Voltar, CH+/CH-, play, pause, parar,
  recuar, avançar, sair) e `PLAY_PAUSA`. Sem `TVKeyValue` funcional, usa a
  tabela própria; com ele, prefere as constantes dele quando disponíveis.
- `anotarTecla(cru)` mantém histórico das últimas teclas para o diagnóstico.
- `bloquear(ev)` chama `preventDefault` e `Widget.blockNavigation` quando há
  widget; falha do widget não derruba o app (vira linha no diagnóstico).
- `focarAncora()` devolve o foco do DOM para `#key-anchor`.
- `registrarTeclasMidia()` tenta `RegisterPlaybackKey()` no `PluginAppCommon`
  (quando `window.ORSay.REGISTRAR_TECLAS_MIDIA` é true), em `try/catch`.
- **Ciclo de vida** (`iniciar({aoCiclo})`): define `window.onShow`,
  `window.onResume`, `window.onPause`, `window.onHide`; envia
  `Widget.sendReadyEvent()`; instala o ciclo uma vez; chama `aoCiclo('mostrar'|
  'retomar'|'pausar'|'ocultar')`. Segunda chamada só refoca a âncora.
- `sair(exit)`: `sendExitEvent`/`sendReturnEvent` (ou `close()` fora da TV).
- **Armazenamento** `ler/gravar/apagar`: `localStorage` com `JSON`, queda
  automática para memória em caso de exceção (cota, indisponível, modo
  restrito); `armazenamentoOk()` e o diagnóstico informam qual está ativo.
- `diagnostico()`: modo (TV/navegador), versão do port, presença de cada API,
  modelo NNavi, armazenamento, viewport/tela, última tecla e histórico, UA.

### 2.2 Player (`player.js`, `window.Player`)

Backends, escolhidos na abertura da sessão:

1. **INFOLINK Player** (`pluginPlayer`): principal na TV. Exige
   `InitPlayer`, `StartPlayback` e `Stop` presentes no objeto.
2. **SEF** (`pluginSEF`): fallback automático quando o INFOLINK não existe ou
   quando `InitPlayer`/`StartPlayback` recusa (retorna `0`/`false`/`-1` ou
   lança exceção).
3. **HTML5 `<video>`**: **apenas fora da TV** (prévia em navegador). Em modo
   TV nunca é usado.
4. **`nenhum`**: se nada estiver disponível; `abrir()` devolve `false` e o app
   mostra aviso.

Semântica implementada (de acordo com o Device API Guide e o `GuiPlayer.js` do
MediaBrowser/Jellyfin Orsay):

- callbacks globais com **nome único por sessão** em `window.MinhaTVPlayer`
  (uma sessão antiga que ainda dispare eventos é ignorada);
- `OnBufferingComplete` ou primeiro `OnCurrentPlayTime > 0` = **pronto**;
- `GetDuration()` e `OnCurrentPlayTime` em **ms**;
- `OnRenderingComplete` = fim (o player chama `Stop()` e informa `aoFim`);
- HLS recebe `|COMPONENT=HLS` em VOD e `|HLSSLIDING|COMPONENT=HLS` ao vivo;
- `ResumePlay(url, seg)` para retomar; senão `InitPlayer(url)` +
  `StartPlayback()`; `JumpForward`/`JumpBackward` em **segundos**;
- `SetDisplayArea(x, y, w, h)` no plano **960x540**; `SetTotalBufferSize(40MB)`
  quando disponível;
- watchdog de abertura (`ORSay.LIMITE_ABERTURA`, 20 s): sem sinal de vida,
  chama `aoErro('tempo')` e encerra a sessão;
- troca de fonte: `parar()` + nova sessão; `abrir()` devolve `false` se o
  backend for `nenhum`.

**Áreas de vídeo** (`AREAS`): tela cheia `[0,0,960,540]` quando tocando sem OSD;
área OSD `[140,0,680,383]` (`ORSay.AREA_OSD`, 16:9 no topo) quando há faixa,
barra de controles ou aviso de carregamento. O app alterna entre as duas:
`tocar()` → OSD; `aoPronto` → cheia se faixa/OSD sumirem; `mostrarBarra()` →
OSD; esconder barra ou pausar sem OSD → cheia.

**SEF**: `Open("Player","1.010","Player")` ou
`Open("StreamingPlayer","1.0","StreamingPlayer")`; `Execute("InitPlayer" |
"StartPlayback" | "Stop" | "Pause" | "Resume" | "JumpForward" | "JumpBackward" |
"GetDuration" | "SetDisplayArea" ...)`; eventos em `OnEvent(tipo, param)` com
códigos 1–20; `Close()` e limpeza de `OnEvent` ao encerrar.

**Prévia HTML5**: cria `<video class="orsay-video">` dentro de `#player`, URL
direta (sem sufixo de componente), `aoPronto` no `onplaying`, tempo em ms,
`buscar(seg)` muda `currentTime`, `pausar/continuar` usa `video.pause()/play()`.

`diagnostico()`: backend, estado da sessão, área atual, última URL enviada
(completa, inclusive query string — pode conter tokens) e os 6 últimos eventos
(40 no total em `eventos()`).

### 2.3 Interface (`app.js`)

Porte de `webos/app/app.js` com as mesmas seções: **Início, Ao vivo, Filmes,
Séries, Infantil, Minha lista, Buscar, Ajustes** (`SECOES`).

- **Grade virtual** (`Grade`): só as linhas próximas ao viewport viram DOM;
  `mover` por setas, rolagem, foco.
- **Foco**: `focar/revelar/mover/entrar`; `revelar` converte o retângulo
  (viewport escalado) para pixels de layout com `fatorEscala()` (`1920/largura
  do palco`), rolando o contêiner `.rola` apropriado; `desenharPreguicosos()`
  carrega capas quando ficam perto da tela.
- **Dados**: mesmo fluxo do original — `config` de `localStorage` ou padrão
  (catálogo se `CATALOGO_PADRAO`, senão M3U padrão, senão `tipo:'teste'` com
  `LISTA_TESTE`); `carregar` para M3U/lista, Xtream e catálogo em pedaços;
  `receber`, `ajustarMenu`, `receber` filtra conteúdo adulto conforme
  `semAdulto`.
- **Vistas**: Início (fileiras "Continuar assistindo", "Ao vivo agora"/"Canais",
  "Filmes recentes", "Séries recentes", "Infantil"; ou catálogo), Ao vivo (grade
  de canais por grupo com "AO VIVO", relógio e guia), Filmes/Séries (grade de
  pôsteres, abas por grupo, A-Z, catálogo por ano/letra/ordem), Infantil, Minha
  lista, Buscar (campo com debounce 200 ms, chips de tipo, pede letra do
  catálogo se preciso), Ajustes (chips Lista M3U / Conta Xtream / Canais, filmes
  e séries; campos; Salvar e abrir; Vídeos de teste; Apagar lista; filtro
  Conteúdo adulto; **Diagnóstico da TV**), Detalhe (capa, sinopse, episódios,
  fontes/qualidade, Assistir / Continuar de / Do início / Minha lista).
- **Player `P`** (dentro de `app.js`): monta `#painel`/`#player`, chama
  `motor.abrir()` e trata `aoPronto/aoTempo/aoDuracao/aoFim/aoErro`.
  - **Sondagem**: em filmes/séries todas as fontes são sondadas em paralelo com
    XHR `GET` que para nos cabeçalhos (`readyState 2`, sem baixar o vídeo),
    limite de 4 s; resultado `ok` (guarda URL final após redirecionamentos),
    `ruim` (erro HTTP, HTML/JSON no lugar de vídeo, sem resposta) ou `talvez`
    (CORS/rede — não condena a fonte). O resultado fica 5 min em memória; a
    fonte atual continua tocando e só é trocada se ainda não deu imagem.
  - **Escolha automática e failover**: canal tenta as fontes na ordem, pulando
    as já reprovadas; VOD avança para a fonte com sonda `ok` mais rápida, senão
    segue a ordem; cada fonte tentada é marcada (`usada`), e `temposVod`
    (histórico por URL) orienta a prioridade; `fonteBoa` guarda a última fonte
    que tocou por item.
  - **Reconexão**: ao vivo reabre a mesma fonte até 3 vezes com espera de
    2 s, depois rotaciona para a próxima; VOD reabre 1 vez antes de trocar.
  - **Vigia** (`vigiar`, a cada 3 s): posição parada por 15 s com o player em
    "tocando" conta como falha.
  - Faixa de zapping (canal anterior/atual/próximo), barra de controles
    (título, subtítulo com "Fonte k de n", pausar/continuar, progresso em VOD),
    "Continuar assistindo" a partir de 30 s (ao pausar, voltar ou fechar),
    teclas do player (OK pausa/continua; ESQ/DIR trocam fonte ou canal;
    CIMA/BAIXO e CH± zapeiam em ao vivo; PLAY/PAUSA; PARAR; RECUAR/AVANÇAR em
    VOD com passo e busca; VOLTAR fecha e devolve o foco ao detalhe/cartão;
    SAIR).
- **Teclado global**: `keydown`/`keyup` em `document`. Com `<input>` focado:
  Backspace (8) é deixado passar (não é mapeado para Voltar); OK confirma e
  chama `aoEnviar`; CIMA/BAIXO saem do input e movem; VOLTAR só retira o foco.
  Fora de input: OK no `keydown` arma `okTempo` (700 ms → `aoSegurar`) e
  `okFallback` (1600 ms → confirma clique se não vier `keyup`); no `keyup` (ou
  fallback) `soltarOk()` clica só se `!okLongo` e o foco ainda é o mesmo;
  setas movem; VOLTAR chama `voltar()` (fecha diagnóstico/detalhe, volta ao
  menu/seção, sai do app); SAIR fecha player/overlay ou sai.
- **Diagnóstico**: overlay `#diagnostico` dentro do palco (escopo de foco
  próprio), linhas de `OrsayTV.diagnostico()` + `Player.diagnostico()` +
  chaves de armazenamento; `Fechar` ou VOLTAR/OK; `window.MinhaTVDiag()`
  imprime e devolve as linhas (a mesma tela) para o Web Inspector.
- **Ciclo de vida**: `OrsayTV.iniciar({aoCiclo})` → `cicloTV(tipo)` chama
  `P.pausarPelaTV()` / `P.retomarPelaTV()`.

### 2.4 Layout e CSS

- `#palco`: 1280x720 (viewport do widget), overflow oculto.
- `#app` e telas: 1920x1080 com `-webkit-transform: scale(0.6666667)`, origem
  `0 0`.
- Fontes locais em `fontes/` (`@font-face`), com fallbacks de sistema; sem
  dependência externa.
- Estilo de menu lateral (`#rail`), cards, chips, botões, grade, player
  (`#painel`, faixa, barra), detalhe, diagnóstico e aviso. Fallbacks para o
  WebKit antigo: `display: -webkit-box`, gradientes com cor sólida antes,
  `-webkit-transform`, `-webkit-transition` etc.
- Capturas geradas pelo teste headless em `docs/capturas/` (prévia em Chrome).

## 3. Compatibilidade com o WebKit antigo do Orsay — decisões concretas

Regras aplicadas em todo o código executável (e verificadas por
`testes/estatico.test.js`):

| Tema | Regra no port |
| --- | --- |
| Linguagem | ES5 estrito: `var`, `function`, sem `let/const/class/=>`, sem template strings, sem `Promise/fetch/Symbol`, sem `Object.assign/Array.from/includes/find/closest` |
| DOM | sem `classList`, `textContent`, `innerHTML`, `dataset`; helpers `temClasse/addC/remC`, `texto`, `definirTexto`, `icone()` via `createElementNS` |
| XHR | sem `timeout` e sem `onload` obrigatório; timer manual + `abort()` + `onreadystatechange` (`readyState 4`) |
| Storage | somente via `OrsayTV.ler/gravar/apagar` (o único arquivo que toca `localStorage` é `orsay.js`) |
| Ciclo de vida | `window.onShow/onResume/onPause/onHide`, não `visibilitychange` |
| Player TV | só plugins Legacy; `hls.js`/`Hls` não existem no pacote |
| Tizen/webOS | `tizen`, `webapis`, `$MANAGER_WIDGET` só como `<script>` externo carregado pelo widget; nenhuma API Tizen/webOS no código |
| Relógio | `Date`/`setTimeout`/`setInterval` apenas |

O teste estático varre `app/js` removendo comentários e literais e falha se
qualquer um desses proibidos aparecer no código executável.

## 4. Funcionalidades e onde estão

| Recurso | Implementação |
| --- | --- |
| Canais ao vivo | `Ao vivo` + Início (grade de canais, grupos, favoritos, guia/relógio) |
| Filmes e séries | grades com abas/grupos, catálogo por ano/letra/ordem, detalhe com sinopse e episódios |
| Categorias | abas por `grupo` + chips de tipo |
| Busca | campo (debounce), chips Tudo/Canais/Filmes/Séries, pede letra do catálogo |
| Sinopses | `carregarSinopse` (arquivos por letra no `SINOPSES_URL`) |
| Múltiplas fontes | `logica.montar` (mesmo nome = item com `fontes[]`) |
| Seleção automática de fonte | `P` usa `fonteBoa`, `temposVod` e a sondagem em paralelo (VOD: fonte `ok` mais rápida; canal: ordem pulando reprovadas) |
| Failover | `P` avança para a próxima fonte quando a atual falha (`abrir` → erro/timeout/vigia) e grava `fonteBoa`/`temposVod` |
| Histórico de fontes | `fonteBoa` (`item -> URL`) e `temposVod` (por URL: vitórias/tempo) em armazenamento |
| Favoritos | segurar OK → `favoritos`, "Minha lista", estrela no cartão |
| Continuar assistindo | `continuar` (posição/duração), fileira no Início, botão "Continuar de mm:ss" no detalhe |
| Controle remoto | `orsay.js` (mapeamento) + teclado de `app.js` + `P.tecla` |
| HLS | sufixos `|COMPONENT=HLS` / `|HLSSLIDING|COMPONENT=HLS` no player Legacy |
| Identidade visual | mesmo tema/cores/ícones/fontes do app original |
| Configuração | Ajustes: M3U (url, reserva, guia), Xtream, catálogo; persistência via `OrsayTV` |
| Diagnóstico | botão em Ajustes + overlay + `MinhaTVDiag()` + `Player.diagnostico()` |

## 5. Fluxo do player e failover (resumo)

1. `abrir(it)` → canal: `P.tocarCanal(it, lista)`; VOD: `P.tocarVod(it, ep, pos)`.
2. `P` monta `fontes = it.fontes`, escolhe a inicial (`fonteBoa` ou índice
   pedido) e abre `motor.abrir({url, vivo, posicao, callbacks})`, já exibindo o
   aviso de abertura na área OSD.
3. `aoPronto` → esconde o aviso, grava `fonteBoa` (ao vivo), ajusta a área
   (cheia se não há faixa/barra), pinta faixa/barra e começa a gravar progresso
   em VOD.
4. `aoErro(motivo)` → `tempo→-1`, `conexao→2`, `render→3`, `outro→4`; se a
   sondagem da fonte ainda está em curso, espera o veredito; senão `falhou()`.
5. `falhou()` → reabre a mesma fonte (ao vivo até 3 vezes, 2 s de intervalo;
   VOD 1 vez); depois em ao vivo rotaciona para a próxima; em VOD marca a fonte
   como usada e `avancar()` vai à fonte `ok` mais rápida ou à próxima não
   reprovada.
6. `aoFim` → em ao vivo trata como falha (`falhou()`); em VOD conclui se perto
   do fim (`t >= d - 30000`), senão falha/reabre.
7. Sem fontes restantes → `encerrarFontes()` mostra "Sem sinal neste canal · OK
   tenta de novo" (ao vivo) ou "Não foi possível abrir (motivo) · OK tenta de
   novo" (VOD).
8. `fonteBoa` e `temposVod` persistem entre sessões; no diagnóstico aparecem os
   últimos eventos do motor (`abrir ... | pronto | ...`).

> Os passos 2–6 descrevem o que está em `app.js` (`P`) e `player.js`; o
> comportamento exato com os plugins da TV só pode ser confirmado no hardware
> (ver [limitacoes-e-checklist-fisico.md](limitacoes-e-checklist-fisico.md)).

## 6. Empacotamento

`ferramentas/empacotar.py`:

- valida `config.xml` (`ver`, `widgetname`, ícones, `<author>`, `width/height`)
  e `widget.info` (`Screen Resolution = 1280x720`);
- monta o ZIP com `config.xml`, `widget.info`, `index.html`, `estilo.css` e
  `icons/*.png` na raiz + pastas `js/**` e `fontes/**` (de `app/`), sem pasta
  envolvente (nada de `app/` ou `widget/` no ZIP);
- ícones conferidos com Pillow (`small` 106x87, `big` 115x95, `list` 85x70,
  `biglist` 95x78);
- ZIP **determinístico** (ordem fixa, data 1980-01-01, permissões 100644,
  deflate 9) — os mesmos arquivos geram os mesmos bytes e o mesmo SHA-256;
- grava `dist/build-info.json` (tamanho, SHA-256, entradas, ícones, config);
- gera `dist/widgetlist.xml` no formato confirmado:
  `<rsp stat="ok"><list><widget id="MinhaTV"><title>Minha TV</title>
  <compression type="zip" size="N"/><description>...</description>
  <download>http://HOST/arquivo.zip</download></widget></list></rsp>`;
  sem `:80` quando a porta é 80; `size` é o tamanho real do ZIP.

`ferramentas/servidor.py`: servidor HTTP (`ThreadingHTTPServer`) para a pasta
`dist/`, porta padrão 80, `Cache-Control: no-store`, MIME para `.xml`/`.zip`,
regenera `widgetlist.xml` com o host/porta informados e empacota sozinho se o
`dist/` estiver vazio. A liberação da porta 80 no firewall do Windows não é
automática (documentada em [instalacao.md](instalacao.md)).

Pacote atual: `dist/minha-tv-orsay-1.7.4-orsay.1.zip` → 280.801 bytes, 24
arquivos, SHA-256 `0cc2b4974f3fb98cc4380b21763b970f79ae2be3ab8b85974d31845cadb7f21c`.
O `orsay/.gitattributes` fixa LF para textos e trata fontes/ícones/ZIP como
binários, então o ZIP (e o SHA-256) é o mesmo em qualquer checkout.
`widgetlist.xml` está com `http://127.0.0.1/...` (geração local de teste); para
a TV, regere com o IP do PC (`--host`) ou deixe o servidor regenerar ao subir.

## 7. Metadados do widget

- `config.xml` no formato Orsay real de referência: `ThumbIcon`,
  `BigThumbIcon`, `ListIcon`, `BigListIcon`, `category`, `autoUpdate n`,
  `ver 1.7.4-orsay.1`, `fullwidget y`, `type user`, `srcctl y`, `ticker n`,
  `childlock n`, `videomute n`, `dcont y`, `widgetname`, `description`,
  `width 1280`, `height 720`, `author/name`.
- `widget.info`:

  ```
  Use Alpha Blending? = Yes
  Screen Resolution = 1280x720
  ```

## 8. Diferenças assumidas em relação ao app webOS/Tizen

- Player: `webapis.avplay`/`hls.js` → `pluginPlayer`/SEF; `<video>` só na prévia.
- Armazenamento: `OrsayTV` em vez de acesso direto.
- Ciclo de vida: `onShow/onResume/onPause/onHide` em vez de
  `visibilitychange`/webOS.
- Renderização: palco 1280x720 com quadro 1920x1080 escalado; área de vídeo
  960x540 (fora do DOM).
- Diagnóstico embutido (não existia no original; útil sem Web Inspector).
- Sem `hls.js`: HLS depende do player nativo do Orsay; a prévia HTML5 só toca
  MP4 (HLS no Chrome de teste não é representativo do Orsay).

## 9. Riscos conhecidos e o que falta provar

Lista resumida (detalhes em [limitacoes-e-checklist-fisico.md](limitacoes-e-checklist-fisico.md)):

1. **APIs reais do firmware `T-N14MJUABC 1080.0`**: nomes exatos dos métodos do
   `pluginPlayer`/SEF, disponibilidade de `Common.API.Widget`/`TVKeyValue`,
   comportamento de `SetDisplayArea` (coordenadas 960x540) e callbacks — só na
   TV.
2. **Codec/DRM/HLS**: o Orsay reproduz HLS simples; streams com DRM, codecs não
   suportados ou HTTPS com certificados antigos podem falhar. Não há fallback
   `hls.js` no pacote.
3. **HTTPS do `widgetlist.xml`**: instalação é HTTP na porta 80 (exigência da
   TV); fontes do app podem ser HTTP/HTTPS conforme a lista.
4. **WebKit exato**: embora o código evite APIs modernas, só a TV confirma
   fontes, transições, `createElementNS`, `XHR` e o evento de teclado.
5. **Armazenamento**: se `localStorage` não persistir no Orsay, o app funciona
   em memória, mas perde config/favoritos/continuar ao fechar; o diagnóstico
   mostra "memoria (sem persistencia)".
6. **Instalação**: o fluxo Develop/IP Setting/User App Sync varia por firmware
   e região; o `widgetlist.xml`/ZIP seguem o formato conhecido, mas a
   descoberta pela TV precisa ser validada.
7. **SDK Orsay**: não obtido/confirmado para Windows atual; nada foi validado
   em emulador oficial.
