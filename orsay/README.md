# Minha TV para Samsung Orsay (Legacy Platform)

Porte do app **IPTV Dinâmica / Minha TV 1.7.4** (webOS/Tizen) para a plataforma
**Samsung Orsay**, visando a TV **UN40J5200AGXZD** (linha 2015, firmware
`T-N14MJUABC` `1080.0`, 1280x720).

O port vive inteiro nesta pasta `orsay/`. O app webOS/Tizen (`webos/app/`,
`webos/samsung/`, pacote `.wgt`) não é tocado.

> **Aviso de escopo:** o código, o empacotamento e os testes locais estão
> concluídos, mas **nada foi executado em uma TV Orsay física**. Tudo que
> depende da TV (plugins Legacy INFOLINK, SEF, WebKit embarcado, instalação pelo
> Smart Hub) está classificado como **Dependente de hardware físico** na
> [matriz de compatibilidade](docs/matriz-compatibilidade.md) e no
> [relatório de testes](docs/testes.md).

## O que já foi entregue

| Peça | Onde |
| --- | --- |
| Núcleo de dados (M3U, catálogo, Xtream, guia, busca, Failover de fontes) | `app/js/core/logica.js` (cópia idêntica à do webOS, fim de linha LF) |
| Adaptador de plataforma Orsay (teclas, foco, widget, ciclo de vida, storage, diagnóstico) | `app/js/platform/orsay.js` |
| Player Legacy: INFOLINK (`pluginPlayer`) com fallback SEF e HTML5 só na prévia | `app/js/platform/player.js` |
| Interface completa (menu, Ao vivo, Filmes, Séries, Infantil, Minha lista, Buscar, Ajustes, Detalhe, Player, Diagnóstico) | `app/js/ui/app.js`, `app/estilo.css`, `app/index.html` |
| Configuração padrão (mesmas fontes do app Android) | `app/js/config.js` |
| Widget Orsay | `config.xml`, `widget.info`, `icons/*.png` |
| Empacotador determinístico + `widgetlist.xml` + `build-info.json` | `ferramentas/empacotar.py` |
| Servidor HTTP de instalação (porta 80) | `ferramentas/servidor.py` |
| Pacote pronto | `dist/minha-tv-orsay-1.7.4-orsay.1.zip` |
| Testes (59 em Node + 7 em Python) | `testes/` |
| Capturas da prévia no Chrome headless | `docs/capturas/` |

Pacote atual: **280.801 bytes**, 24 arquivos, SHA-256
`0cc2b4974f3fb98cc4380b21763b970f79ae2be3ab8b85974d31845cadb7f21c`
(ver `dist/build-info.json`).

## Estrutura

```
orsay/
├── README.md                  este arquivo
├── config.xml                 metadados do widget (formato Orsay)
├── widget.info                Use Alpha Blending? = Yes / Screen Resolution = 1280x720
├── icons/                     small, big, list, biglist (dimensões Orsay reais)
├── app/                       conteúdo do widget (vai para a raiz do ZIP)
│   ├── index.html             plugins Legacy + palco 1280x720
│   ├── estilo.css             tema 1920x1080 reduzido para 1280x720 com fallbacks WebKit
│   ├── js/
│   │   ├── config.js          fontes padrão + constantes do port (window.ORSay)
│   │   ├── core/logica.js     regras de dados (idêntico ao webOS/Tizen)
│   │   ├── platform/orsay.js  controle remoto, widget, ciclo de vida, storage
│   │   ├── platform/player.js player INFOLINK > SEF > HTML5 (só prévia)
│   │   └── ui/                icones.js + app.js (interface)
│   └── fontes/                fontes locais + licenças OFL
├── ferramentas/               empacotar.py, servidor.py
├── dist/                      ZIP, widgetlist.xml, build-info.json
├── testes/                    suítes Node e Python
└── docs/
    ├── relatorio-tecnico.md
    ├── plataforma-orsay-j5200.md
    ├── sdk-e-apis.md
    ├── matriz-compatibilidade.md
    ├── instalacao.md
    ├── depuracao.md
    ├── testes.md
    ├── limitacoes-e-checklist-fisico.md
    └── capturas/              PNGs gerados pelo teste Chrome
```

## Prévia no PC (Chrome/Chromium)

A prévia serve só para validar interface, teclado lógico e o player HTML5.
Ela **não** prova funcionamento na TV: os plugins `clsid:SAMSUNG-INFOLINK-*`
não existem no navegador e o `Player` cai para `<video>` HTML5.

```powershell
# 1) serve a pasta app/ (qualquer servidor estático serve)
python -m http.server 8080 --directory orsay/app
# 2) abra http://127.0.0.1:8080/ no Chrome em janela 1280x720
```

Sem lista configurada o app abre com os **Vídeos de teste** embutidos; em
**Ajustes** dá para salvar uma M3U, uma conta Xtream ou o catálogo padrão.
Setas = navegar, OK = abrir/confirmar, Voltar = voltar, segurar OK = favoritar.

O teste automatizado de ponta a ponta (Chrome headless via CDP, sem npm)
sobe o próprio servidor local e roda todo o percurso:

```powershell
node --test orsay\testes\chrome.test.js
```

Requer Chrome/Chromium (ou `CHROME_PATH`) e `ffmpeg` no PATH para gerar o MP4
de teste.

## Empacotar e instalar na TV

```powershell
# gera dist/minha-tv-orsay-<versão>.zip, dist/widgetlist.xml e dist/build-info.json
python orsay\ferramentas\empacotar.py --host 192.168.0.10 --port 80

# sobe o servidor HTTP na porta 80 (a TV procura http://IP:80/widgetlist.xml)
python orsay\ferramentas\servidor.py --host 192.168.0.10 --port 80
```

Na TV: **Smart Hub → Develop (ou Ferramentas de Desenvolvimento) → IP Setting**
com o IP do PC → **User App Sync**. O passo a passo, pré-requisitos e o que
fazer se a TV não listar o app estão em [docs/instalacao.md](docs/instalacao.md).

> A TV precisa estar na mesma rede do PC. O servidor embutido não usa HTTPS;
> o widget em si acessa as fontes por HTTP/HTTPS conforme a lista escolhida.
> O SDK/emulador Orsay oficial não foi obtido/confirmado para Windows atual;
> o pacote segue o layout de widgets Orsay reais e não depende do SDK para ser
> gerado (veja [docs/plataforma-orsay-j5200.md](docs/plataforma-orsay-j5200.md)).

## Testes

```powershell
node orsay\testes\logica.test.js
node --test orsay\testes\player.test.js
node --test orsay\testes\orsay.test.js
node --test orsay\testes\estatico.test.js
node --test orsay\testes\chrome.test.js
python -m unittest discover -s orsay/testes -p "test_*.py" -v
```

Resultado da última execução (detalhes e classificação em
[docs/testes.md](docs/testes.md)):

| Suíte | Resultado |
| --- | --- |
| `logica.test.js` | 14/14 Aprovado |
| `player.test.js` | 17/17 Aprovado (mocks dos plugins) |
| `orsay.test.js` | 11/11 Aprovado (mocks do ambiente TV) |
| `estatico.test.js` | 8/8 Aprovado |
| `chrome.test.js` | 9/9 Aprovado (prévia Chrome 145 headless) |
| `test_empacotamento.py` | 7/7 Aprovado |

Tudo que envolve a TV física está **Dependente de hardware físico** — veja o
[checklist físico](docs/limitacoes-e-checklist-fisico.md).

## Documentação

- [Relatório técnico](docs/relatorio-tecnico.md) — arquitetura, decisões, fluxo do player, failover, teclado, layout, storage e o que mudou em relação ao webOS.
- [Plataforma Orsay e J5200](docs/plataforma-orsay-j5200.md) — o que a TV é, o que o navegador embarcado suporta, por que o port foi feito assim.
- [SDK e APIs](docs/sdk-e-apis.md) — plugins INFOLINK/SEF/AppCommon/NNavi, `Common.API.Widget`/`TVKeyValue`, ciclo de vida, `widget.info`, `config.xml`, `widgetlist.xml`.
- [Matriz de compatibilidade](docs/matriz-compatibilidade.md) — cada recurso x estado (prévia, testes, TV física).
- [Instalação](docs/instalacao.md) — empacotar, servir, Develop/IP Setting/User App Sync, atualizar, remover.
- [Depuração](docs/depuracao.md) — tela de Diagnóstico, `window.MinhaTVDiag()`, Web Inspector, logs do servidor, o que olhar quando algo falha.
- [Testes](docs/testes.md) — como rodar, o que cada suíte cobre, classificação Aprovado/Reprovado/Não testado/Dependente de hardware físico.
- [Limitações e checklist físico](docs/limitacoes-e-checklist-fisico.md) — o que ainda não se sabe e o roteiro para validar na TV.

## Licenças

- Código derivado do repositório IPTV Dinâmica (mesmo projeto do app webOS/Tizen).
- Fontes em `app/fontes/` sob SIL Open Font License; os textos das licenças
  (`OFL-*.txt`) vão junto no pacote.
- Este projeto não inclui conteúdo de terceiros nem contorna DRM/geobloqueio.
