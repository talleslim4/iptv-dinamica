# Plataforma Orsay e a TV UN40J5200AGXZD

Este documento resume o que foi apurado sobre a plataforma Orsay e a TV alvo, e
por que o port foi construído do jeito que está. Onde a informação vem de
pesquisa/documentação e não de execução na TV, isso é dito explicitamente.

## 1. O que é Orsay (Legacy Platform)

- Orsay é a plataforma de Smart TV da Samsung anterior ao **Tizen** (que passou
  a ser usada a partir de 2015 em parte da linha). TVs Orsay foram vendidas de
  ~2011 até ~2015; a linha J5200 (2015) é um dos últimos modelos Orsay de
  entrada.
- Um app Orsay é um **widget**: um ZIP com `config.xml`, `widget.info`,
  `index.html` e recursos estáticos na raiz. Não existe `config.xml` de Tizen,
  nem empacotamento `.wgt`, nem `tizen.*`/`webapis.*`.
- A interface roda em um **navegador WebKit embarcado antigo**, sem as APIs
  modernas de ES6 e com suporte parcial a DOM/CSS. O código deste port evita
  tudo que não seja ES5 e os recursos que o WebKit do Orsay costuma recusar
  (veja a seção 4).
- Recursos de TV (vídeo, teclado do controle, widgets do sistema) ficam expostos
  como **plugins NPAPI/ActiveX-like** declarados com `<object classid="clsid:SAMSUNG-INFOLINK-...">`
  e/ou scripts `Common.API.*` carregados de `$MANAGER_WIDGET/Common/API/...`.
- O Tizen **não** é compatível: `ares-cli`, `.wgt`, `tizen.application`,
  `webapis.avplay` e afins não existem em Orsay e não são usados aqui.

### Linha do tempo do port (por que "Orsay" e não "Tizen")

| Geracao | Exemplos | Empacotamento | Player de video |
| --- | --- | --- | --- |
| Orsay (Legacy) | linha J5200 (2015), D/E/F/H | ZIP + `widgetlist.xml` + `config.xml` | `pluginPlayer` (INFOLINK) / SEF / `<video>` limitado |
| Tizen | J/K/M/N/Q... (2015+) | `.wgt` + `config.xml` Tizen + `tizen.*` | `webapis.avplay` / `<video>` |

O app original do repositório tem alvos webOS e Tizen; nenhum dos dois serve
para a J5200. Por isso `orsay/` tem player, adaptador e empacotamento próprios.

## 2. A TV alvo: UN40J5200AGXZD

- Modelo: **UN40J5200AGXZD** — linha J5200, 40 polegadas, Full HD (1080p),
  Smart TV, linha 2015.
- Firmware citado no pedido: `T-N14MJUABC` `1080.0`.
- Plataforma: **Orsay (Legacy)**.
- Política de tela para widgets: **1280x720** (`widget.info` →
  `Screen Resolution = 1280x720`; `config.xml` → `width 1280`, `height 720`).
- O plano de vídeo dos plugins Legacy é independente do DOM e trabalha em um
  **plano de 960x540** (metade de 1920x1080). `SetDisplayArea(x, y, w, h)` usa
  essas coordenadas, não as do palco HTML.
- A TV tem 1920x1080 de painel, mas o widget é renderizado em 1280x720 e
  escalado pelo sistema; por isso o layout interno do port é desenhado em um
  quadro de **1920x1080** e reduzido por `-webkit-transform: scale(0.6666667)`
  dentro do palco de 1280x720 (o mesmo truque do app webOS/Tizen), garantindo
  que o layout de 1080p caiba sem rolagem na janela.

### O que isso implica para o código

1. **Resolução**: `index.html` fixa `viewport width=1280, height=720`; o
   `#palco` ocupa a tela inteira; o quadro `#app` de 1920x1080 é escalado por
   `-webkit-transform` com origem `0 0`. Toques/ponteiro e foco usam
   `getBoundingClientRect()` (já em pixels de viewport) convertidos para pixels
   de layout pelo fator `1920 / larguraDoPalco` (~1,5).
2. **Player**: na TV, `<video>` HTML5 não é usado (não é confiável para HLS e
   disputa o plano de vídeo). O player é o `pluginPlayer` (INFOLINK), com SEF
   como fallback. Na prévia em navegador, um `<video>` HTML5 é criado apenas
   para permitir testar a interface.
3. **Tamanho e recursos**: o ZIP tem ~281 KB (24 arquivos), com fontes locais
   TTF/OTF e ícones PNG; o widget não carrega nada de CDN (HTML, CSS, JS e
   fontes são todos locais).

## 3. Navegador embarcado do Orsay — o que foi assumido

Estas são as restrições tratadas como obrigatórias no código em `orsay/app/js`
(verificadas pelo teste estático `testes/estatico.test.js`):

- **ES5 apenas**: sem `let`/`const`, `class`, arrow functions, template
  strings, `Promise`, `fetch`, `Object.assign`, `Array.from`, `includes`,
  `find`, `closest`, `Symbol`/iteradores, etc.
- **DOM**: sem `classList`, sem `textContent`, sem `innerHTML` em HTML
  dinâmico, sem `dataset`. Classes são manipuladas por `className` via helpers
  `addC/remC/temClasse`; textos por nós de texto criados com `createTextNode`
  nos helpers `texto(e, s)` e `definirTexto(e, s)`.
- **XHR**: sem `x.timeout` e sem depender de `onload`; tempo limite controlado
  por `setTimeout` + `x.abort()` e leitura em `onreadystatechange` com
  `readyState === 4`. A sondagem de fontes de VOD lê os cabeçalhos em
  `readyState === 2` e aborta o pedido (não baixa o vídeo).
- **CSS**: sem flexbox/grid modernos; layout com `position:absolute`,
  `display:inline-block`, `display:-webkit-box` e gradientes com fallback de
  cor; prefixos `-webkit-` onde necessário (transform, transições, etc.).
- **Armazenamento**: `localStorage` pode não persistir ou lançar exceção em
  contexto de widget; o adaptador `OrsayTV.ler/gravar/apagar` usa
  `localStorage` quando funciona e cai para **memória** (por sessão) quando
  não, registrando isso no diagnóstico.
- **Sem `visibilitychange`**: o ciclo de vida vem do widget
  (`window.onShow/onResume/onPause/onHide`), não do DOM.

> **Importante:** essas restrições são uma política conservadora baseada na
> documentação e em widgets Orsay reais conhecidos (Device API Guide, apps
> como o BBC bigscreen-player, MediaBrowser/Jellyfin Orsay). O firmware
> `T-N14MJUABC 1080.0` não foi testado fisicamente; o grau exato de suporte do
> WebKit dessa TV está marcado como **Dependente de hardware físico** na matriz.

## 4. Controle remoto no Orsay

- Os códigos de tecla entregues pelo WebKit variam conforme o modelo/versão:
  alguns usam códigos "Legacy" (ex.: `461` = Voltar), outros usam códigos
  próximos dos padrões web (`37/38/39/40` para setas, `13` = OK). A tabela em
  `js/platform/orsay.js` mapeia os dois conjuntos para códigos internos `T.*`.
- `Common.API.TVKeyValue` pode existir e fornecer constantes; o adaptador
  prefere-o quando presente para registrar teclas (ex.: `Tools.getKeyValue`),
  mas o mapeamento cru funciona mesmo sem ele.
- Foco: o widget mantém o foco do teclado em um elemento âncora oculto
  (`#key-anchor`) e bloqueia a navegação padrão com `Widget.blockNavigation`.
  `Common.API.Widget.sendReadyEvent()` é chamado ao iniciar e
  `sendReturnEvent`/`sendExitEvent` ao sair.
- Alguns controles não enviam `keyup` do OK (ou enviam com atraso). O app
  confirma o clique no `keyup` quando ele chega e, se não chegar, por um
  temporizador de segurança (`ORSay.OK_SEM_KEYUP_MS = 1600` ms).
- Segurar OK por `ORSay.SEGURAR_MS = 700` ms dispara `aoSegurar` (favoritar,
  remover de Continuar assistindo) sem disparar o clique.
- Teclas de mídia (play/pause/stop/rewind/ff) podem ser registradas via
  `clsid:SAMSUNG-INFOLINK-APPCOMMON` (`RegisterPlaybackKey`) quando o plugin
  existe; falha é silenciosa e aparece no diagnóstico.

## 5. Vídeo no Orsay

- O player principal é o **INFOLINK Player** (`<object id="pluginPlayer"
  classid="clsid:SAMSUNG-INFOLINK-PLAYER">`), que no Orsay recebe URLs HTTP(S)
  e HLS (`.m3u8`) com sufixo de componente. O áudio/vídeo é renderizado pelo
  sistema em um plano separado do DOM.
- O widget posiciona esse plano com `SetDisplayArea(x, y, w, h)` em
  coordenadas 960x540. Com a interface (OSD) visível, o vídeo fica na área
  `[140, 0, 680, 383]` (16:9 no topo), deixando faixa e barra livres; em
  reprodução “limpa”, vai para tela cheia `[0, 0, 960, 540]`.
- Quando `InitPlayer`/`StartPlayback` não existem ou recusam, o player tenta o
  **SEF** (`<object id="pluginSEF" classid="clsid:SAMSUNG-INFOLINK-SEF">`,
  `Open("Player","1.010","Player")` ou `Open("StreamingPlayer","1.0","StreamingPlayer")`
  e `Execute(...)`).
- Só fora da TV (prévia no navegador) o player usa `<video>` HTML5.

Detalhes de cada chamada e callback estão em [sdk-e-apis.md](sdk-e-apis.md).

## 6. Instalação em Orsay

- Widgets do tipo `user` são instalados pelo **Smart Hub → Develop (Ferramentas
  de Desenvolvimento) → IP Setting** apontando para o PC que serve
  `widgetlist.xml` na porta 80, seguido de **User App Sync**.
- O `widgetlist.xml` é o índice que a TV baixa de `http://IP/widgetlist.xml`;
  ele aponta para o ZIP (`<download>`) e informa o tamanho usado na barra de
  progresso.
- O pacote é servido por HTTP simples na porta 80 (a TV Orsay procura sem
  porta). Não há HTTPS no servidor de instalação.
- Passo a passo em [instalacao.md](instalacao.md).

## 7. Referências consultadas

- Documentação Samsung Developers / Orsay (Device API Guide v2.20 e
  AppCommon/INFOLINK), incluindo `Common.API.Widget`, `Common.API.TVKeyValue`,
  `pluginPlayer` (INFOLINK Player), `pluginSEF` e `PluginAppCommon`.
- Widgets Orsay reais usados como referência de formato: pacotes de exemplo
  citados na comunidade (RenatoBaxx), layout de `config.xml` (ícones
  `ThumbIcon`/`BigThumbIcon`/`ListIcon`/`BigListIcon`, `category`, `ver`,
  `fullwidget`, `type user`, `srcctl`, `ticker`, `childlock`, `videomute`,
  `dcont`), `widget.info` (`Use Alpha Blending? = Yes`,
  `Screen Resolution = 1280x720`) e instaladores Orsay de Emby e Jellyfin
  (formato de `widgetlist.xml` e fluxo Develop + User App Sync).
- Player de código aberto para Orsay: `GuiPlayer.js` (MediaBrowser/Jellyfin) e
  BBC `bigscreen-player`, usados para confirmar a semântica de callbacks do
  `pluginPlayer`/SEF e o posicionamento em 960x540.
- Nenhum desses documentos foi executado nesta máquina; são referências de
  pesquisa. O SDK/emulador Orsay oficial **não foi obtido nem confirmado** para
  Windows atual, e por isso não foi usado como substituto de teste na TV.
