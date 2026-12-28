# Matriz de compatibilidade

Estados usados (conforme a solicitação):

- **Aprovado** — verificado por teste/código nesta máquina, com o escopo
  indicado na coluna "Como foi verificado".
- **Reprovado** — testado e falhou (nenhum item nesta condição na entrega).
- **Não testado** — não houve verificação de espécie alguma.
- **Dependente de hardware físico** — o código existe e foi exercitado com
  mocks/estática, mas a confirmação real exige a TV Orsay (`UN40J5200AGXZD`)
  e não foi feita.

> Nenhum item abaixo foi testado em TV Orsay física. Onde aparece
> **Aprovado**, vale para o escopo da coluna de verificação (código, mocks,
> prévia Chrome headless, empacotamento) — não para a TV.

## 1. Plataforma e empacotamento

| Item | Estado | Como foi verificado |
| --- | --- | --- |
| Estrutura do widget (`config.xml`, `widget.info`, `index.html` na raiz) | Aprovado | `test_empacotamento.py`, `estatico.test.js` |
| `widget.info` (`Use Alpha Blending? = Yes`, `Screen Resolution = 1280x720`) | Aprovado | `test_empacotamento.py` (byte a byte) |
| `config.xml` (ícones, category, ver, fullwidget, type user, srcctl, ticker, childlock, videomute, dcont, 1280x720, author) | Aprovado | `test_empacotamento.py`, `estatico.test.js` |
| Ícones Orsay 106x87 / 115x95 / 85x70 / 95x78 | Aprovado | PIL em `empacotar.py` + teste |
| ZIP determinístico (mesmo SHA-256 em reempacotamento) | Aprovado | `test_empacotamento.py` |
| ZIP instalável de verdade na TV via `develop`/`User App Sync` | Dependente de hardware físico | não executado na TV; formato segue widgets Orsay reais |
| `widgetlist.xml` (formato, `size`, URL com/sem :80) | Aprovado | `test_empacotamento.py` |
| Servidor HTTP de instalação (porta 80, `?timestamp`, GET/HEAD, 404) | Aprovado | `test_empacotamento.py` (soquete real) + `servidor.py --help` |
| Empacotamento automático do servidor quando `dist/` vazio | Aprovado | `test_empacotamento.py` |
| SDK/emulador Orsay oficial | Não testado | não obtido/confirmado para Windows atual; não usado |
| HTTPS no servidor de instalação | Não testado (não previsto) | Orsay instala por HTTP simples na porta 80 |

## 2. Código e compatibilidade WebKit

| Item | Estado | Como foi verificado |
| --- | --- | --- |
| ES5 (sem `let/const/class/=>/Promise/fetch/...`) | Aprovado | `estatico.test.js` (varredura) + `node --check` |
| Sem `classList`/`textContent`/`innerHTML`/`dataset` no código executável | Aprovado | `estatico.test.js` |
| `localStorage` só em `orsay.js` | Aprovado | `estatico.test.js` + `orsay.test.js` |
| XHR sem `.timeout`/`onload` obrigatório (timer + abort) | Aprovado | `estatico.test.js` + `chrome.test.js` |
| `logica.js` idêntico ao webOS/Tizen | Aprovado | `estatico.test.js` (comparação byte a byte) |
| Scripts sintaticamente válidos | Aprovado | `estatico.test.js` (`node --check`) |
| Renderização/layout no WebKit real do firmware `T-N14MJUABC 1080.0` | Dependente de hardware físico | prévia em Chrome 145 headless não equivale ao WebKit Orsay |
| Fontes locais (TTF/OTF + OFL) carregam no WebKit Orsay | Dependente de hardware físico | prévia Chrome ok |
| CSS (palco 1280x720, quadro 1920x1080 escalado 2/3, `-webkit-box`, fallbacks) | Aprovado na prévia / Dependente de hardware físico no WebKit | `chrome.test.js`, `estatico.test.js` |
| `Common.API.Widget` (`sendReadyEvent`, `sendReturnEvent`, `sendExitEvent`, `blockNavigation`) | Aprovado com mock / Dependente de hardware físico | `orsay.test.js` |
| `Common.API.TVKeyValue` | Aprovado com mock / Dependente de hardware físico | `orsay.test.js` |
| `PluginAppCommon.RegisterPlaybackKey` (opcional) | Aprovado com mock / Dependente de hardware físico | `orsay.test.js` |
| `NNavi.GetModelCode` (diagnóstico) | Aprovado com mock / Dependente de hardware físico | `orsay.test.js` |
| Ciclo de vida `onShow/onResume/onPause/onHide` | Aprovado com mock / Dependente de hardware físico | `orsay.test.js`, `chrome.test.js` (sem APIs) |
| Armazenamento com `localStorage` | Aprovado | `orsay.test.js`, `chrome.test.js` |
| Armazenamento com queda para memória | Aprovado com mock / Dependente de hardware físico (persistência real no Orsay) | `orsay.test.js` |
| `localStorage` persiste entre sessões do widget na TV | Dependente de hardware físico | não verificado |

## 3. Player

| Item | Estado | Como foi verificado |
| --- | --- | --- |
| Backend INFOLINK: detecção, `InitPlayer`/`StartPlayback`/`Stop`, callbacks, `ResumePlay`, `JumpForward/JumpBackward`, `SetDisplayArea`, `GetDuration`, watchdog | Aprovado com mock / Dependente de hardware físico | `player.test.js` (17 testes) |
| Callbacks por sessão (eventos de sessão antiga ignorados) | Aprovado com mock | `player.test.js` |
| HLS: `|COMPONENT=HLS` (VOD) e `|HLSSLIDING|COMPONENT=HLS` (ao vivo) | Aprovado com mock / Dependente de hardware físico | `player.test.js` |
| Fallback INFOLINK → SEF quando `InitPlayer`/`StartPlayback` recusa | Aprovado com mock / Dependente de hardware físico | `player.test.js` |
| Backend SEF: `Open`, `Execute`, `OnEvent` (códigos 1–20), `Close`, limpeza de `OnEvent` | Aprovado com mock / Dependente de hardware físico | `player.test.js` |
| Sem plugins na TV → nunca cai para `<video>` HTML5, retorna erro | Aprovado com mock / Dependente de hardware físico | `player.test.js` |
| HTML5 `<video>` só fora da TV (prévia) | Aprovado | `player.test.js`, `chrome.test.js` |
| Áreas 960x540: cheia `[0,0,960,540]` e OSD `[140,0,680,383]` | Aprovado com mock / Dependente de hardware físico (coordenadas reais do plano) | `player.test.js` |
| Reprodução real de HLS/MP4 pelos plugins INFOLINK/SEF | Dependente de hardware físico | impossível fora da TV |
| Codecs/DRM/HTTPS do Orsay (ex.: streams com DRM, H.265, certificados antigos) | Não testado | depende da TV e do stream; não há `hls.js` no pacote |
| Faixas de áudio/legenda no Legacy | Não suportado pelo plugin (só prévia HTML5 expõe) | `player.js` `faixas()` |

## 4. Funcionalidades do app

Todas as linhas desta seção foram exercitadas na **prévia Chrome headless**
(9 testes de ponta a ponta) e/ou nos testes unitários; na TV física ficam
**Dependente de hardware físico** (o código é o mesmo, mas o WebKit/plugins não
foram executados).

| Recurso | Estado (prévia/testes) | Estado (TV) | Verificação |
| --- | --- | --- | --- |
| Canais ao vivo (grade, grupos, favoritos, guia/relógio) | Aprovado | Dependente de hardware físico | `chrome.test.js` (abertura, zapping), `logica.test.js` |
| Zapping CIMA/BAIXO e CH± (faixa, canal anterior/próximo) | Aprovado | Dependente de hardware físico | `chrome.test.js` |
| Filmes e séries (grade, detalhe, episódios, sinopses, catálogo em pedaços) | Aprovado (detalhe/grade; catálogo de rede não exercitado) | Dependente de hardware físico | `chrome.test.js`, `logica.test.js` |
| Categorias/grupos | Aprovado | Dependente de hardware físico | `logica.test.js` |
| Busca (campo, debounce, filtro, Backspace/Voltar em input) | Aprovado | Dependente de hardware físico | `chrome.test.js` |
| Múltiplas fontes + seleção automática + sondagem VOD + failover 404→boa | Aprovado | Dependente de hardware físico | `chrome.test.js`, `player.test.js` |
| Histórico de fontes (`fonteBoa`, `temposVod`) | Aprovado | Dependente de hardware físico | `chrome.test.js` (grava `fonteBoa`) |
| Reconexão / vigia de imagem parada | Aprovado com mock/lógica | Dependente de hardware físico | `app.js` (lógica coberta indiretamente; não há teste dedicado) |
| Favoritos (OK longo 700 ms, estrela, Minha lista) | Aprovado | Dependente de hardware físico | `chrome.test.js` |
| Continuar assistindo (posição/duração, botão Continuar de, fileira) | Aprovado | Dependente de hardware físico | `chrome.test.js` |
| Navegação por controle remoto (setas, OK, Voltar, fallback de OK sem keyup) | Aprovado | Dependente de hardware físico | `chrome.test.js`, `orsay.test.js` |
| Tela de diagnóstico (Ajustes → Diagnóstico da TV) e `MinhaTVDiag()` | Aprovado | Dependente de hardware físico | `chrome.test.js` |
| Configuração (Ajustes: M3U, Xtream, catálogo; sem lista → LISTA_TESTE; salvar M3U) | Aprovado (M3U e padrão; Xtream/catálogo via lógica) | Dependente de hardware físico | `chrome.test.js`, `logica.test.js` |
| Xtream (conta, categorias, streams) | Aprovado na lógica | Dependente de hardware físico | `logica.test.js` (não há servidor Xtream no teste Chrome) |
| Catálogo remoto (`CATALOGO_PADRAO`, `linhas.txt`, letras, episódios, sinopses) | Aprovado na lógica | Dependente de hardware físico | `logica.test.js` (não exercitado na prévia Chrome: rede externa bloqueada) |
| HLS no app (via player Legacy) | Aprovado com mock | Dependente de hardware físico | `player.test.js` |
| Preloader de capas / grade virtual | Aprovado na prévia | Dependente de hardware físico | `chrome.test.js` (grade com poucos itens) |
| Fontes externas padrão (GitHub/pages.dev) acessíveis a partir da TV | Não testado | Dependente de hardware físico | rede externa bloqueada no teste |
| Desempenho com listas grandes (milhares de itens) na TV | Não testado | Dependente de hardware físico | grade virtual existe; sem medição no Orsay |

## 5. Legenda

- **Aprovado**: passou em execução real nesta máquina no escopo indicado.
- **Reprovado**: nenhum item.
- **Não testado**: sem verificação (rede externa, desempenho, codecs/DRM, SDK).
- **Dependente de hardware físico**: exige a TV; roteiro em
  [limitacoes-e-checklist-fisico.md](limitacoes-e-checklist-fisico.md).
