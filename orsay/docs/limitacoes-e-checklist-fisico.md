# Limitações e checklist de validação física

O port foi concluído até onde é possível sem a TV. Este documento lista o que
**não** pôde ser provado, o que é limitação conhecida e um roteiro ordenado
para validar na **Samsung UN40J5200AGXZD** (Orsay, firmware `T-N14MJUABC`
`1080.0`).

## 1. Limitações

### 1.1 Ambientes de teste

1. **Nada rodou na TV Orsay.** Todos os resultados "Aprovado" valem para
   prévia Chrome 145 headless, mocks JS ou empacotamento — não para o WebKit
   embarcado nem para os plugins Legacy do firmware alvo.
2. **SDK/emulador Orsay oficial não obtido/confirmado** para Windows atual. Não
   foi usado `ares-cli` (Tizen) nem outro Tizen como substituto.
3. **Prévia Chrome ≠ Orsay.** O `<video>` HTML5 do Chrome, `classList` e o
   motor V8 escondem diferenças do WebKit antigo; o teste estático e as regras
   ES5/DOM mitigam, mas não substituem a TV.
4. **HLS na prévia** não é representativo: o Chrome headless testou MP4; o
   caminho HLS do app só é exercitado com mocks (`player.test.js`).
5. **Rede externa bloqueada no teste Chrome**: catálogo padrão, fontes ao vivo
   padrão, guia, sinopses e Xtream reais não foram baixados no teste de ponta a
   ponta (só a lógica é coberta por `logica.test.js`).

### 1.2 Limitações do próprio port (comportamento conhecido)

1. **HLS/DRM dependem do player nativo do Orsay.** Não há `hls.js` no pacote.
   Streams com DRM, codecs não suportados (ex.: H.265/HEVC, áudio incomum) ou
   HTTPS com certificados antigos podem falhar; o app oferece as outras fontes
   do item (failover), mas não decodifica o que a TV não decodifica.
2. **Faixas de áudio/legenda** só são listadas no backend HTML5 (prévia). O
   player Legacy não expõe lista de faixas; o app não mostra seletor na TV.
3. **Instalação por HTTP na porta 80**: é o formato do Orsay; não há HTTPS.
4. **`widgetlist.xml` no `dist/` está com `127.0.0.1`** porque foi gerado para
   teste local. Na TV, regenere com `--host IP_DO_PC` ou use `servidor.py`, que
   regenera ao subir.
5. **Persistência**: se `localStorage` não persistir no widget (alguns
   firmwares restringem), config/favoritos/"Continuar" ficam só na sessão; o
   diagnóstico mostra `Armazenamento: memoria (nao persiste ao fechar)`.
6. **Diagnóstico mostra a última URL completa** (pode conter token na query) —
   cuidado ao compartilhar capturas de tela.
7. **`ORSay.REGISTRAR_TECLAS_MIDIA = false`** evita chamar
   `RegisterPlaybackKey()`; as teclas de mídia (play/pause/stop/rewind/ff)
   continuam dependendo do que o sistema entregar como tecla normal.
8. **Ajustes do OSD**: `AREA_OSD = [140, 0, 680, 383]` e `LIMITE_ABERTURA =
   20000` são valores escolhidos por documentação/política 960x540; podem
   precisar de ajuste fino no firmware real (ver seção 3).
9. **Catálogo padrão remoto** (`CATALOGO_PADRAO` em `config.js`) aponta para
   os mesmos endereços do app Android/Tizen; se um deles mudar/ficar fora, o
   app cai nas fontes alternativas e no que estiver em Ajustes.
10. **Teclas não mapeadas** retornam 0 e são ignoradas; se o controle da J5200
    enviar algum código diferente, ver o checklist (item 3) e acrescentar em
    `orsay.js`.
11. **`docs/capturas/`** são da prévia (Chrome), não da TV.

## 2. Roteiro de validação física

Ordem sugerida: instalação → diagnóstico → teclado → interface → player.
Anote o resultado de cada passo (Aprovado/Reprovado) e o bloco de diagnóstico
correspondente.

### 2.1 Instalação

- [ ] PC e TV na mesma rede; IP do PC anotado (`______`).
- [ ] `python orsay\ferramentas\empacotar.py --host IP --port 80` gerou o ZIP e o `widgetlist.xml` com a URL do PC.
- [ ] `python orsay\ferramentas\servidor.py --host IP --port 80` rodando; `http://IP/widgetlist.xml` abre no PC.
- [ ] Firewall liberado na porta 80 (rede privada).
- [ ] Smart Hub → Develop → IP Setting aceitou o IP (a TV buscou `widgetlist.xml` no log do servidor).
- [ ] User App Sync instalou "Minha TV" (o log mostrou `GET /minha-tv-orsay-1.7.4-orsay.1.zip`).
- [ ] O ícone aparece no Smart Hub e o app abre (não tela preta).

### 2.2 Diagnóstico (Ajustes → Diagnóstico da TV)

- [ ] `Modo: Orsay (TV)`.
- [ ] `Versao do port: 1.7.4-orsay.1`.
- [ ] `Common.API.Widget: sim | Ready enviado: sim` (se `nao`, anotar o texto).
- [ ] `TVKeyValue: sim` (se `nao`, o mapeamento próprio deve funcionar).
- [ ] `pluginPlayer (INFOLINK Player): InitPlayer sim, StartPlayback sim, Stop sim` (anotar exceções).
- [ ] `pluginSEF: Open sim, Execute sim`.
- [ ] `PluginAppCommon` e `Registro de teclas de midia` anotados.
- [ ] `Modelo (NNavi)` traz o código do modelo (ou `NNavi ausente`).
- [ ] `Armazenamento: localStorage` (se memória, anotar; testar se favoritos sobrevivem a fechar/abrir).
- [ ] `Viewport: 1280 x 720 | Tela: 1920 x 1080`.
- [ ] `User-Agent` anotado (identifica o WebKit do firmware).
- [ ] Abrir/fechar o diagnóstico com Voltar e OK funciona.

### 2.3 Controle remoto

- [ ] Setas navegam menu ↔ conteúdo (◄ ► ▲ ▼).
- [ ] OK abre item / confirma; não pula itens.
- [ ] Segurar OK (~0,7 s) em um canal marca favorito (★) sem abrir o player.
- [ ] Voltar: no conteúdo volta ao menu/seção; em Ajustes volta ao Início; em player fecha.
- [ ] CH+ / CH− e ▲ ▼ em ao vivo trocam de canal.
- [ ] Teclas de mídia (Play/Pause/Stop/Rewind/FF) fazem o esperado no player.
- [ ] Se alguma tecla não responder: abrir Diagnóstico e anotar `Ultima tecla: cru -> interno` e o histórico.

### 2.4 Interface (WebKit)

- [ ] Layout 1280x720 sem cortes, sem barras de rolagem, sem sobreposição.
- [ ] Fontes carregam (logo "MINHA TV", títulos, botões) e ícones aparecem.
- [ ] Acentuação correta (Início, Séries, Diagnóstico…).
- [ ] Cartões da grade focam e rolam com setas; capas carregam quando aparecem.
- [ ] Filmes/Séries/Infantil/Minha lista/Buscar abrem e listam.
- [ ] Busca: OK foca o campo, texto aparece/edita, resultados filtram; Voltar sai do campo.
- [ ] Ajustes: chips alternam M3U/Xtream/Catálogo; campos aceitam texto; "Salvar e abrir" mostra "Pronto: N itens.".
- [ ] Ajustes → Conteúdo adulto alterna oculto/visível.

### 2.5 Player e fontes

- [ ] Canal ao vivo (HLS) toca em INFOLINK; faixa "AO VIVO · nome" aparece e some.
- [ ] Vídeo em tela cheia sem OSD; com faixa/barra o vídeo não fica por cima (área OSD correta — se ficar, ajustar `AREA_OSD`).
- [ ] OK pausa/continua; barra mostra título, "Fonte k de n" e progresso (VOD).
- [ ] ◄ ► em VOD trocam de fonte; em ao vivo trocam de canal/faixa.
- [ ] ▲ ▼/CH± em ao vivo zapeiam; faixa mostra canal anterior/atual/próximo.
- [ ] RECUAR/AVANÇAR em VOD buscam (~±10 s por toque ou contínuo, conforme implementação).
- [ ] Filme com a primeira fonte inválida faz failover para a próxima e toca (testar com um item que tenha fonte quebrada).
- [ ] Item só com fontes inválidas: mostra aviso e não trava; OK tenta de novo.
- [ ] Voltar no player fecha e devolve o foco ao item/detalhe.
- [ ] Pausar e voltar: detalhe mostra "Continuar de mm:ss" e "Do início"; Início mostra "Continuar assistindo".
- [ ] Favoritar (segurar OK) aparece em "Minha lista" e sobrevive a fechar/abrir o app (se `localStorage` persistir).
- [ ] Ciclo de vida: sair do app/Smart Hub com vídeo tocando e voltar — o vídeo pausa ao sair e retoma ao voltar (ou reapresenta estado consistente).
- [ ] Se o INFOLINK falhar: eventos mostram `INFOLINK recusou (...); tentando SEF` e o vídeo toca via SEF (ou o diagnóstico indica `backend sef`).
- [ ] Reprodução de um MP4 direto (não HLS) e de um HLS com áudio funcionam.

### 2.6 Rede e listas reais

- [ ] M3U local (servida no PC) carrega e toca.
- [ ] M3U remota (HTTP e HTTPS) carrega.
- [ ] Catálogo padrão (`CATALOGO_PADRAO`) carrega no Início e Filmes/Séries listam o ano vigente.
- [ ] Conta Xtream (se houver) lista categorias/canais.
- [ ] Guia/relógio na tela Ao vivo aparece (ou fica vazio sem erro).
- [ ] Sinopse aparece ao abrir um filme/série com sinopse.

### 2.7 Estabilidade

- [ ] Navegar por 5–10 minutos entre seções sem travar/memory leak visível.
- [ ] Trocar de canal 10 vezes seguidas e abrir/fechar filmes 5 vezes sem erro.
- [ ] Lista grande (centenas/milhares de itens) rola sem travar.
- [ ] Reiniciar a TV: app abre normal, config/favoritos conforme o item de armazenamento.

## 3. Ajustes se algo falhar (reempacotar após mudar)

| Observação | Ajuste em `orsay/app/js/config.js` / `orsay.js` |
| --- | --- |
| Vídeo por cima da faixa/barra com OSD | `ORSay.AREA_OSD` (tente `[0, 0, 960, 540]` para OSD sobreposto ou outra proporção 16:9) |
| Demora para trocar de fonte/abrir | `ORSay.LIMITE_ABERTURA` (ms) |
| OK confirma cedo/tarde | `ORSay.OK_SEM_KEYUP_MS` (1600 ms) e `ORSay.SEGURAR_MS` (700 ms) |
| Segurar OK muito sensível/insensível | `ORSay.SEGURAR_MS` |
| `RegisterPlaybackKey` atrapalha | `ORSay.REGISTRAR_TECLAS_MIDIA = false` |
| Tecla nova do controle | acrescentar o código cru em `tecla()` de `orsay.js` |
| Versão nova para o Smart Hub atualizar | `<ver>` em `config.xml` + `ORSay.VERSAO` em `config.js` |

Depois de qualquer mudança em `orsay/app/` ou nos metadados:
`python orsay\ferramentas\empacotar.py --host IP --port 80` e novo User App
Sync.

## 4. Como relatar um problema

Junte, na medida do possível:

1. Passo do checklist em que falhou e o que aconteceu (texto do aviso, tela).
2. Bloco completo de **Ajustes → Diagnóstico da TV** (ou `MinhaTVDiag()` no
   console), conferindo antes se há token na última URL/eventos.
3. Se o app nem abriu: log do `servidor.py` e o `User-Agent` (pelo
   diagnóstico) ou vídeo/foto da tela.
4. Versão do firmware (`T-N14MJUABC 1080.0`?) e se o problema ocorre com a
   `LISTA_TESTE` (Vídeos de teste) ou só com uma lista específica.
