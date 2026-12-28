# Testes

Classificação usada: **Aprovado** (executado e passou), **Reprovado**
(executado e falhou), **Não testado** (não executado), **Dependente de
hardware físico** (só é possível confirmar na TV Orsay).

Última execução completa nesta máquina (Windows, Node v24.14.1, Python 3.14.6,
Chrome 145.0.7632.76, ffmpeg):

| Suíte | Testes | Resultado | O que exercita |
| --- | ---: | --- | --- |
| `node orsay\testes\logica.test.js` | 14 | **14/14 Aprovado** | núcleo de dados (`logica.js`) |
| `node --test orsay\testes\player.test.js` | 17 | **17/17 Aprovado** | motor de reprodução com mocks dos plugins |
| `node --test orsay\testes\orsay.test.js` | 11 | **11/11 Aprovado** | adaptador de plataforma com mocks do ambiente TV |
| `node --test orsay\testes\estatico.test.js` | 8 | **8/8 Aprovado** | estática: ES5, proibições, metadados, CSS/HTML, ferramentas |
| `node --test orsay\testes\chrome.test.js` | 9 | **9/9 Aprovado** | ponta a ponta da prévia no Chrome headless (CDP) |
| `python -m unittest discover -s orsay/testes -p "test_*.py"` | 7 | **7/7 Aprovado** | empacotamento, `widgetlist.xml`, servidor HTTP |
| **Total** | **66** | **66/66 Aprovado** | |

Nenhum teste foi marcado como Reprovado. Os itens que exigem a TV estão listados
na seção "Dependente de hardware físico" e em
[limitacoes-e-checklist-fisico.md](limitacoes-e-checklist-fisico.md).

## Como rodar

Requisitos: Node 18+ (para `node --test` e `WebSocket` global usado no teste
Chrome, aqui Node 24), Python 3 com Pillow (o empacotador usa Pillow só para
conferir ícones; sem ele a checagem de dimensões é pulada), Chrome/Chromium
(ou `CHROME_PATH`) e `ffmpeg` no PATH para o teste Chrome.

```powershell
node orsay\testes\logica.test.js
node --test orsay\testes\player.test.js
node --test orsay\testes\orsay.test.js
node --test orsay\testes\estatico.test.js
node --test orsay\testes\chrome.test.js
python -m unittest discover -s orsay/testes -p "test_*.py" -v
```

Se Chrome ou ffmpeg não existirem, `chrome.test.js` marca os testes como
`skipped` com o motivo (não passa como aprovado).

## 1. `logica.test.js` — 14 testes (Aprovado)

Mesma suíte do app webOS/Tizen rodando sobre `orsay/app/js/core/logica.js`
(cópia idêntica do núcleo, com fim de linha LF):

1. junta fontes, ordena por qualidade e deixa por último as que pedem cabeçalho
2. busca sem acento
3. Xtream
4. dublado e legendado viram versões do mesmo título
5. guia XMLTV e guia.txt
6. filtro adulto não pega infantil
7. catálogo: `linhas.txt` vira fileiras e itens (filmes e séries)
8. catálogo: arquivo por letra (`cat-f-A`, `cat-s-A`)
9. catálogo: `indice.txt`, códigos de link e blocos de episódios
10. canais ao vivo: `catalogo.txt` vira entradas e o nome do canal não perde o estado (RJ)
11. canais ao vivo: lista fraca tem teto de 6 fontes por canal e extras anexam reservas e Descobertos
12. catálogo: ordenação A–Z, ano mais novos e mais antigos (sem ano no fim)
13. sinopses: hash do Java, arquivo e leitura com ano ou sem ano
14. fontes de filmes/séries: ordem pelos servidores que abrem rápido nesta TV

## 2. `player.test.js` — 17 testes (Aprovado; mocks dos plugins)

`player.js` é injetado com um `window`/`document` falsos e plugins INFOLINK,
SEF e `<video>` simulados. Prova o contrato do motor, **não** os plugins reais.

1. `prepararUrl`: HLS recebe `COMPONENT=HLS`; ao vivo recebe `HLSSLIDING`; MP4 fica igual
2. detecção: INFOLINK tem prioridade; SEF depois; HTML5 só fora da TV; na TV sem plugin = nenhum
3. INFOLINK: `InitPlayer` → `SetDisplayArea` → `StartPlayback`; callbacks nomeados por sessão; pronto, duração, tempo e fim com `Stop`
4. INFOLINK: primeiro `OnCurrentPlayTime > 0` também marca pronto; erro de rede vira `aoErro` e `Stop`
5. INFOLINK: códigos de erro restantes são classificados (auth, render, não-encontrado)
6. INFOLINK: `ResumePlay` para posição > 0; se recusado cai em `InitPlayer` + `StartPlayback(posição)`
7. INFOLINK: recusa de `InitPlayer`/`StartPlayback` cai para o SEF na mesma sessão
8. INFOLINK: sem SEF, `InitPlayer`/`StartPlayback` retornando 0 entregam `aoErro('init'/'inicio')` e chamam `Stop`
9. SEF: `Open`/`Execute`, `OnEvent` 1..14, Jump e `Close`
10. SEF: erros 1, 2, 3, 4, 6 viram motivos e param a sessão
11. áreas: alternar cheia/OSD chama `SetDisplayArea` no plano 960x540
12. pausar/continuar: só depois de pronto; estado e retorno do plugin são respeitados
13. buscar: `JumpForward`/`JumpBackward` em segundos; se o plugin recusar, reabre no alvo
14. watchdog: sem sinal de vida dispara `aoErro('tempo')` e para a sessão
15. callbacks de sessão antiga são ignorados depois de abrir outra sessão
16. fora da TV: HTML5 `<video>` como prévia; nunca na TV
17. diagnóstico lista backend, área, última URL (inclusive query) e eventos

## 3. `orsay.test.js` — 11 testes (Aprovado; mocks do ambiente)

1. teclas: códigos crus Legacy e de navegador viram os códigos internos do app
2. teclas: constantes `Common.API.TVKeyValue` também são reconhecidas
3. `anotarTecla` guarda a última e um histórico curto para diagnóstico
4. `bloquear` chama `preventDefault` e `blockNavigation`; falha do widget não derruba e aparece no diagnóstico
5. `iniciar`: foca âncora, envia ready, instala ciclo de vida e registra teclas de mídia; segunda chamada só refoca
6. `emTV`: detecta Widget, `pluginPlayer`, SEF ou AppCommon; sem nada é navegador
7. `sair`: usa `sendExitEvent`/`sendReturnEvent` quando há widget; sem widget tenta `window.close`
8. armazenamento: usa `localStorage` quando disponível e persiste entre instâncias
9. armazenamento: sem `localStorage` cai para memória e avisa no diagnóstico
10. diagnóstico: modo, APIs, NNavi, armazenamento, viewport, UA e teclas
11. `ORSay.REGISTRAR_TECLAS_MIDIA = false` desliga o `RegisterPlaybackKey` e aparece no diagnóstico

## 4. `estatico.test.js` — 8 testes (Aprovado)

1. todos os scripts do app são ES5 válidos (`node --check`)
2. nenhum recurso de Tizen, webOS, hls.js ou APIs modernas no código executável
   (`classList`, `textContent`, `innerHTML`, `.timeout`, `fetch`, `Promise`,
   arrow, `let/const/class`, `Object.assign`, `Array.from`, `includes`, `find`,
   `closest`, `Symbol`, `visibilitychange`...)
3. `logica.js` é cópia idêntica à do app webOS/Tizen (comparação ignora só CRLF/LF; o widget usa LF)
4. `config.js`: versão do port igual à do `config.xml`; fontes e constantes Orsay presentes
5. `index.html`: plugins Legacy, âncora de foco, ordem dos scripts; nada externo
6. `estilo.css`: palco 1920x1080 reduzido para 1280x720, fontes locais e fallbacks do WebKit antigo
7. `config.xml` e `widget.info` atendem ao formato Orsay confirmado
8. ferramentas Python compilam e `orsay/` não contém `.wgt` nem código Tizen

## 5. `chrome.test.js` — 9 testes (Aprovado; prévia Chrome 145 headless)

O teste sobe um servidor HTTP Node local (app + `/teste.m3u` + MP4 de 45 s
gerado na hora com `ffmpeg` + stub 200 para `$MANAGER_WIDGET/...` + 404 para
`/nao-existe.mp4`), abre o Chrome em `--headless=new` com CDP via WebSocket,
semeia `localStorage.config` apontando para a M3U local, **bloqueia toda rede
externa** via `Fetch` e envia teclas sintéticas (`document.createEvent`).
Salva capturas em `docs/capturas/`.

1. **carrega a tela Início sem erros de script, em modo Navegador (prévia)** — menu com as 8 seções, foco inicial, 4 cartões, palco 1280x720 sem rolagem, diagnóstico com `Modo: Navegador`, versão, plugins ausentes, `Armazenamento: localStorage`, `Player: backend html5 (parado)`; captura `01-inicio`.
2. **controle remoto** — setas no menu e nos cartões, OK abre canal ao vivo no player HTML5, faixa "AO VIVO · Canal Local Um" com próximo canal, vídeo avança, `fonteBoa` gravado, OK pausa/continua (barra visível), Voltar fecha e devolve o foco (capturas `02-ao-vivo`, `03-ao-vivo-pausado`).
3. **ao vivo: CIMA/BAIXO e CH± trocam de canal (zapping)** — nova sessão no player, faixa atualizada, PARAR fecha.
4. **filmes: detalhe → Assistir faz failover (404 → boa)** — o detalhe abre (captura `04-detalhe`); eventos mostram `abrir ... nao-existe.mp4` e `abrir ... video.mp4`; pausa mostra `Fonte 2 de 2` (captura `05-filme-pausado`); 3× AVANÇAR (3 saltos de +10 s) levam o `currentTime` a ~30 s; pausar grava `continuar` (pos ≥ 29, dur ~45); Voltar reabre o detalhe com `Continuar de mm:ss` e `Do início`; Início mostra a fileira "Continuar assistindo".
5. **favoritos: segurar OK (700 ms)** marca o canal sem abrir o player; Minha lista mostra o favorito; segurar de novo remove.
6. **OK sem keyup + busca** — `keydown` OK sem `keyup` confirma pelo fallback (1600 ms) no botão "Conteúdo adulto" (alterna oculto→visível e grava `semAdulto=false`); o caminho com `keyup` clica na hora; em Buscar, OK dá foco real ao `<input>`, digitar "dois" filtra para "Canal Local Dois" (`1 resultados · ▼ vai aos resultados`), Backspace (8) **não** é bloqueado e o campo segue focado, Voltar (461) tira o foco do input sem fechar a seção.
7. **diagnóstico** — em Ajustes, navegação chega ao botão "Diagnóstico da TV"; overlay abre com ≥ 12 linhas conferidas (Modo, Versão, Widget/TVKeyValue, `pluginPlayer`, `pluginSEF`, `PluginAppCommon`, NNavi, armazenamento, viewport 1280x720/tela 1280x720, última tecla `13 -> 13` + histórico, player html5, área, chave de armazenamento), foco em "Fechar" (captura `06-diagnostico`), Voltar fecha, foco volta ao botão, conteúdo é limpo e `MinhaTVDiag()` segue respondendo.
8. **sem lista salva** — o teste serve `config.js` com `CATALOGO_PADRAO` vazio: o app abre com os 7 itens de `LISTA_TESTE` sem gravar `config`; em Ajustes o formulário M3U tem 3 campos e chip "Lista M3U" ativo; salvar a M3U local mostra `Pronto: 4 itens.`, grava `config` e Início passa a mostrar os cartões da nova lista (captura `07-inicio-apos-configurar`).
9. **nenhum erro de script/console** durante todo o percurso; nos registros de rede locais, só o 404 provocado de `/nao-existe.mp4` falhou (pedidos externos foram bloqueados pelo próprio teste).

**Limite deste teste:** ele usa o `<video>` HTML5 do Chrome e o motor JS do
Chrome; **não** exercita `pluginPlayer`, `pluginSEF`, `Common.API.Widget`,
`TVKeyValue`, `PluginAppCommon`, `NNavi`, o WebKit do Orsay, nem HLS nativo.
As capturas são prévia de interface, não da TV.

## 6. `test_empacotamento.py` — 7 testes (Aprovado)

1. `test_zip_deterministico_e_layout_de_raiz` — ZIP com 24 entradas, `config.xml`/`widget.info`/`index.html`/`estilo.css` na raiz, bytes de `config.xml`/`widget.info` idênticos aos arquivos, mesmos bytes em duas execuções (SHA-256 igual), data fixa 1980-01-01
2. `test_icones_tem_dimensoes_orsay` — 106x87, 115x95, 85x70, 95x78 via Pillow
3. `test_widgetlist_xml_formato_e_url` — formato `<rsp stat="ok">...`, `size` real, URL sem `:80`, `:8080` com porta, rejeita hosts inválidos
4. `test_validacoes_recusam_pacote_quebrado` — `config.xml`/`widget.info`/ícones ausentes ou inválidos fazem o empacotador recusar
5. `test_deteccao_de_host` — validação/normalização de host
6. `test_servidor_entrega_widgetlist_e_zip` e `test_servidor_empacota_sozinho_quando_dist_esta_vazio` (classe `ServidorTests`) — servidor HTTP real em soquete local: `?timestamp`, GET/HEAD, Content-Type/Length, 404, empacotamento automático

## 7. Dependente de hardware físico (não testado)

Estes itens **não** foram testados; dependem da TV `UN40J5200AGXZD`:

- instalação e execução do widget pelo Smart Hub / Develop / User App Sync;
- presença e comportamento real de `Common.API.Widget`, `Common.API.TVKeyValue`,
  `pluginPlayer` (INFOLINK), `pluginSEF`, `PluginAppCommon`, `pluginNNavi` no
  firmware `T-N14MJUABC 1080.0`;
- reprodução real de HLS/MP4 pelos plugins (codecs, DRM, HTTPS, certificados);
- `SetDisplayArea` nas coordenadas 960x540 e alternância cheia/OSD;
- mapeamento real das teclas do controle remoto e envio (ou não) de `keyup`;
- ciclo de vida (`onShow/onResume/onPause/onHide`) ao sair/voltar ao app;
- persistência real de `localStorage` entre sessões;
- renderização no WebKit embarcado (fontes, CSS, escala do palco, foco);
- desempenho com listas grandes e comportamento da rede externa na TV;
- SDK/emulador Orsay oficial (não obtido/confirmado para Windows atual).

Roteiro de validação em [limitacoes-e-checklist-fisico.md](limitacoes-e-checklist-fisico.md).
