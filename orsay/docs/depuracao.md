# Depuração

Como investigar o app sem acesso físico garantido à TV: primeiro no PC
(prévia/testes), depois na TV (diagnóstico embutido e Web Inspector/console).

## 1. No PC (prévia e testes)

### 1.1 Prévia manual

```powershell
python -m http.server 8080 --directory orsay\app
# Chrome em janela 1280x720: http://127.0.0.1:8080/index.html
```

- Sem config, o app usa `LISTA_TESTE` (vídeos públicos) — útil para ver as
  telas sem cadastrar lista. A rede externa é necessária para tocar esses
  vídeos; em Ajustes dá para salvar uma M3U local.
- Abra o DevTools (F12). Em **Application → Local Storage** ficam `config`,
  `favoritos`, `continuar`, `fonteBoa`, `temposVod`, `semAdulto` etc.
- No console, `MinhaTVDiag()` imprime o mesmo bloco da tela de diagnóstico;
  `MinhaTV.irPara('ajustes')` troca de seção; `Player.estado()`,
  `Player.backend()`, `Player.eventos()` mostram o player.
- Erros de rede de `$MANAGER_WIDGET/...` no console são esperados na prévia
  (os plugins só existem na TV).

### 1.2 Testes automatizados

```powershell
node orsay\testes\logica.test.js
node --test orsay\testes\player.test.js
node --test orsay\testes\orsay.test.js
node --test orsay\testes\estatico.test.js
node --test orsay\testes\chrome.test.js
python -m unittest discover -s orsay/testes -p "test_*.py" -v
```

O `chrome.test.js` sobe um servidor Node local, gera um MP4 de teste com
`ffmpeg`, abre o Chrome headless com CDP e salva capturas em
`docs/capturas/`. Requisitos: Chrome/Chromium (ou `CHROME_PATH`) e `ffmpeg`
no PATH. Ele bloqueia toda rede externa via CDP `Fetch` — se falhar por
"Tempo esgotado esperando", a mensagem indica a etapa e a expressão esperada.

### 1.3 Problemas comuns na prévia

| Sintoma | Causa provável | O que olhar |
| --- | --- | --- |
| Tela "Não foi possível abrir a lista: nenhum canal encontrado nesse endereço" | `config` aponta para M3U inválida/vazia | `localStorage.config`, URL no DevTools → Network |
| Lista não carrega | CORS/servidor fora do ar/mixed content (HTTPS no site, HTTP na lista) | Network; o `baixar` mostra "sem resposta do endereço" / "o servidor respondeu N" / "demorou demais" |
| Vídeo não toca na prévia | Chrome sem MP4/HLS suportado (HLS não é representativo do Orsay) ou autoplay bloqueado | `Player.eventos()`; use MP4; no teste headless há `--autoplay-policy=no-user-gesture-required` |
| Navegação com setas não sai do lugar | foco em `<input>` | é o comportamento esperado: OK entra no campo, CIMA/BAIXO ou Voltar saem |
| OK não clica | `keydown`/`keyup` sintéticos sem `keyCode` | o app usa `ev.keyCode || ev.which`; teclas reais do controle têm código |

## 2. Na TV Orsay

### 2.1 Tela de Diagnóstico (sem PC)

**Menu → Ajustes → Diagnóstico da TV** (botão logo abaixo do filtro Conteúdo
adulto). Abre um overlay sobre o palco com as linhas de `OrsayTV.diagnostico()`
+ `Player.diagnostico()` + armazenamento por chave. Fecha com **Fechar** (OK),
**Voltar** ou toque/clique.

O que cada linha diz:

| Linha | Leitura |
| --- | --- |
| `Modo: Orsay (TV)` ou `Navegador (previa...)` | `Orsay (TV)` = alguma API Legacy foi detectada; `Navegador` na TV indica que os `<object>`/`Common.API` não carregaram |
| `Versao do port` | deve ser `1.7.4-orsay.1` |
| `Common.API.Widget: sim|nao \| Ready enviado: sim|nao \| TVKeyValue: sim|nao` | `Widget: nao` = `$MANAGER_WIDGET/Common/API/Widget.js` não carregou; `Ready enviado: nao` = `sendReadyEvent` falhou/ausente |
| `pluginPlayer (INFOLINK Player): InitPlayer ..., StartPlayback ..., Stop ...` | métodos encontrados no `<object id="pluginPlayer">`; se `nao`, o player usa SEF |
| `pluginSEF: Open ..., Execute ...` | idem para o fallback |
| `PluginAppCommon: presente|ausente \| Registro de teclas de midia: ...` | se presente, mostra o retorno de `RegisterPlaybackKey()` (`ok`/`falhou`/`desativado`) |
| `Modelo (NNavi): ...` | `GetModelCode()` ou `NNavi ausente` |
| `Armazenamento: localStorage` | persistência real; se `memoria (nao persiste ao fechar)`, config/favoritos somem ao fechar |
| `Viewport: 1280 x 720 \| Tela: 1920 x 1080` | viewport do widget e resolução do painel |
| `Ultima tecla: cru -> interno \| Historico: ...` | confirma o mapeamento do controle remoto (pressione uma tecla e reabra o diagnóstico) |
| `User-Agent` | identifica o WebKit/firmware |
| `Player: backend ... (sessao ativa: ...)` / `(parado)` | backend escolhido e estado |
| `Area do video: cheia|osd [x, y, w, h]` | área atual enviada ao `SetDisplayArea` |
| `Ultima URL enviada` | URL completa enviada ao player (com sufixo de componente quando HLS; pode conter query string com tokens — evite compartilhar a captura sem conferir) |
| `Eventos: ...` | últimos 6 eventos do player (`abrir infolink VOD pos=0 url=...`, `pronto (...)`, `erro ...`, `INFOLINK recusou (...); tentando SEF`) |

### 2.2 `window.MinhaTVDiag()`

No console do Web Inspector (se disponível no firmware), `MinhaTVDiag()`
imprime e devolve as mesmas linhas; `MinhaTV.irPara('ajustes')` navega por
script; `Player.eventos()` devolve a lista completa (até 40) de eventos do
player.

### 2.3 Logs do servidor de instalação

`python orsay\ferramentas\servidor.py --host SEU_IP --port 80` mostra cada
requisição (`GET /widgetlist.xml`, `GET /minha-tv-orsay-....zip`) — é o
primeiro lugar para ver se a TV chegou ao PC e qual arquivo baixou.

### 2.4 Quando o widget abre mas algo não funciona

| Sintoma na TV | Hipótese | Como confirmar |
| --- | --- | --- |
| Tela preta/“carregando” eterno | API/WebKit travou num recurso não suportado | diagnóstico; se nem a tela abrir, tente o Web Inspector/console; reduza para isolar (a tela de diagnóstico é o primeiro passo quando a interface aparece) |
| `Modo: Navegador` na TV | `Common.API.Widget` e `<object>` não carregaram | confira `$MANAGER_WIDGET` no `index.html` e se o widget foi instalado como `type user` válido |
| Player cai sempre em SEF | INFOLINK ausente/recusou | linha `pluginPlayer` e eventos (`INFOLINK recusou (...)`) |
| Erro `endereço ou formato não aceito pela TV` | URL/codec/DRM não suportado | teste outra fonte do mesmo item; veja `Eventos` e a URL enviada |
| Vídeo por cima da faixa/barra | plano de vídeo em área cheia com OSD | diagnóstico `Area do video`; o app deve mostrar `osd` quando há faixa/barra/aviso |
| Faixa/barra aparecem, mas o vídeo não aparece | área OSD/coordenadas do plano diferentes no firmware | teste alterando `window.ORSay.AREA_OSD` em `js/config.js` e reempacotando |
| Controle não responde | mapeamento de tecla diferente | diagnóstico `Ultima tecla`; acrescente o código cru à tabela em `orsay.js` |
| OK “pula” itens ou não confirma | TV não envia `keyup` | o fallback é 1600 ms (`ORSay.OK_SEM_KEYUP_MS`); ajuste em `config.js` |
| Perde config/favoritos ao reiniciar | `localStorage` não persiste | diagnóstico `Armazenamento` |
| Instalação não lista o app | porta 80 fechada, IP errado, TV em outra rede/VLAN | log do servidor; firewall do Windows; `http://IP/widgetlist.xml` no navegador do PC |

### 2.5 Ajustes rápidos em `js/config.js`

Antes de reempacotar (`python orsay\ferramentas\empacotar.py`):

- `ORSay.AREA_OSD` — área do vídeo quando o OSD está visível (padrão
  `[140, 0, 680, 383]`).
- `ORSay.LIMITE_ABERTURA` — watchdog de abertura em ms (padrão 20000).
- `ORSay.REGISTRAR_TECLAS_MIDIA` — `false` desliga o `RegisterPlaybackKey`.
- `ORSay.SEGURAR_MS` / `ORSay.OK_SEM_KEYUP_MS` — OK longo e fallback do OK.

## 3. O que este diagnóstico não substitui

As linhas mostram o que o WebKit/plugins da TV respondem; elas **não** provam
que o vídeo decodifica, que o HLS toca ou que o layout está correto no painel.
Esses pontos são o checklist físico em
[limitacoes-e-checklist-fisico.md](limitacoes-e-checklist-fisico.md).
