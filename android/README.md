# Canais TV (app Android)

App de IPTV para TV e TV box Android, feito para controle remoto e também para mouse/air-mouse. Ele usa a [playlist dinâmica](https://talleslim4.github.io/iptv-dinamica/playlist.m3u) deste repositório como fonte principal.

| Módulo | O que é |
|---|---|
| `app/` | **Canais TV** (`app.tvtiles.iptv`): seções, busca, favoritos e player com failover entre fontes |
| `launcher/` | **Início TV** (`app.tvtiles.launcher`): tela inicial simples para TV box |
| `arte/` | Scripts Python (Pillow + numpy) que geram ícones, banners e o fundo do launcher |

Como o app junta as listas e de onde vem cada uma: [README-LISTA.md](README-LISTA.md).

## Filmes

A seção "🎬 Filmes" mostra o catálogo de filmes (filmes-A..Z.txt de filmes-saimo.pages.dev) em grade de capas. As capas vêm do `fichas.txt` do mesmo site (pôsteres do TMDB): 185 px em telas de 720p, 342 px nas maiores. Os "Em alta" (`destaques.txt`) vêm primeiro, depois os mais populares (`detalhes.txt`); filmes sem capa ficam por último e mostram o título no quadro. A lista de filmes é baixada a cada abertura; capas e popularidade ficam 6 h em cache. Código: `FilmeAdapter.java` e `CatalogoRemoto.carregarFilmes`.


### Dublado ou legendado

Quando um filme tem as duas versões, o app pergunta qual tocar, com **Dublado em português**
primeiro (já focado). A escolha fica salva e passa a vir primeiro. A legenda das versões
legendadas vem gravada no vídeo: para ficar sem legenda, escolha a dublada.

Os links por código (`N:id`, servidores do `indice.txt`) são tentados antes dos links diretos,
que caem numa conta de teste com velocidade limitada (o filme começava e parava).

## Fontes extras: addon Stremio (opcional)

Em **Ajustes → Fontes extras: addon Stremio** dá para configurar dois addons no protocolo Stremio, **sem criar seções novas e sem substituir nada** do que o app já mostra:

- **Catálogo** (padrão `https://v3-cinemeta.strem.io/manifest.json`, o Cinemeta público): usado só para descobrir o ID IMDb (`tt…`) de um filme/série pelo título e ano;
- **Fontes** (streams): o addon que devolve os links (ex.: o seu link pessoal do FrostStream — o `manifest.json` público sozinho só responde "não autenticado").

Como o módulo (`Stremio.java`) agrega, sempre sob demanda e por trás da interface de sempre:

- **Filmes**: ao abrir a página de um filme do catálogo, o app casa título/ano no catálogo de metadados, pede `/stream/movie/{tt}.json` ao addon e mostra as fontes como mais uma opção em "Idioma de reprodução" (o chip leva o nome do addon, ex.: "FrostStream"), com o aviso "Fontes extras de FrostStream: N". As opções Dublado/Legendado nativas continuam iguais.
- **Séries**: ao escolher um episódio, pede `/stream/series/{tt}:{temporada}:{episódio}.json`, acrescenta as fontes extras depois das nativas (as nativas continuam na frente) e mostra "+N de FrostStream" no episódio e no rodapé da tela.
- **Canais**: ao carregar a lista, lê uma vez o catálogo `tv` do addon. Canais com o mesmo nome ganham a fonte extra; canais que não existem entram no Ao vivo como canal novo. A URL de cada canal (`/stream/tv/{id}.json`) só é pedida quando o canal é aberto ou zapeado, nunca em massa.
- O cache local da lista (`ListaPronta`) não guarda os canais que só existem no addon; eles são recarregados do addon a cada abertura do app.

Só entram fontes com URL direta http(s) que o player abre; torrent (`infoHash`), YouTube (`ytId`) e `externalUrl` são ignorados. Cabeçalhos de `behaviorHints.proxyHeaders.request` (Referer/User-Agent) são repassados ao player. O link fica só nas SharedPreferences privadas do app e não é registrado no log; o app consulta sob demanda, sem copiar nem redistribuir nada — use apenas addons que você tem direito de usar.

Para conferir os canais ao vivo que o addon oferece e ter uma estimativa de quais são brasileiros/pt-BR (emissoras conhecidas, marcas estrangeiras, pistas de idioma no nome), rode no PC, com o seu link pessoal como argumento (o script não guarda nem imprime o link):

```
python android/ferramentas/ver_canais_froststream.py "https://.../manifest.json"
```

Limitações desta versão: o casamento título/ano → IMDb depende do Cinemeta e só aceita nome normalizado igual (títulos com nomes muito diferentes do IMDb ficam sem extras); se o site de filmes/séries do app estiver fora, os filmes vêm do `linhas.txt` do ramo `filmes` do GitHub e as séries só mostram episódios pelo addon (Cinemeta) quando o addon de fontes entrega stream para o primeiro episódio — há o botão “Usar o addon em séries: sim/não” em Ajustes caso o addon só sirva filmes; o episódio seguinte automático (contagem regressiva) toca só com as fontes nativas, as extras valem quando o episódio é escolhido na lista; addons atrás de proteção antibot (Cloudflare/WAF) podem responder HTTP 403 ao cliente HTTP do app (foi o que aconteceu com o FrostStream público no teste); o FrostStream exige login Google e o link pessoal do painel.

## Aparelhos

O mesmo APK roda do Android 4.4 a TVs 4K atuais. A qualidade de cada canal é decidida no aparelho:

- **Android 6 ou mais novo (TVs 4K, boxes atuais):** o app pergunta ao próprio aparelho quais codecs ele decodifica por hardware (H.264, H.265, VP9, AV1), em que resolução e a quantos fps. Usa a resolução física do painel (2160p numa TV 4K) e escolhe a melhor variante que a rede medida aguenta. Código: `Capacidade.java`.
- **Android 5.1 e anteriores:** regras fixas, testadas numa TV box Amlogic S805 e num stick 4.4: só H.264, até 30 fps (60 na camada de vídeo Amlogic) e até a altura da tela.
- A interface usa medidas em dp e fica do mesmo tamanho numa TV box 720p e numa TV 4K.
- Em Android 4.4/5.x, que não têm os certificados atuais, o app traz as raízes de certificado embutidas (`res/raw/raizes.pem`) para abrir as listas em HTTPS.

## Compilar

Requer JDK 17 ou mais novo e Android SDK 36.

```
./gradlew :app:assembleRelease :launcher:assembleRelease
```

Os APKs saem em `app/build/outputs/apk/release/` e `launcher/build/outputs/apk/release/`. O workflow **Compilar app Android** gera os dois a cada mudança em `android/` e deixa os APKs como artefato da execução.

Os APKs "release" são assinados com a chave de debug da máquina que compilou. Um APK do GitHub Actions não atualiza um app instalado a partir de outro PC: nesse caso, desinstale antes. Os APKs anexados às releases deste repositório vêm sempre da mesma máquina.
