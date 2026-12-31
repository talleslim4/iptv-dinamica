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

## Downloads offline e boas-vindas (1.15.0)

- **Sem tela de login no primeiro uso:** o app entra direto na lista gratuita. A conta Xtream virou opção em **Ajustes → Conta Xtream (opcional)** (a tecla MENU também abre).
- **Boas-vindas/tutorial:** na primeira abertura, depois que o catálogo carrega, a pessoa escolhe **até 3 canais favoritos** e **até 3 filmes/séries favoritos** pelas sugestões mais comuns ou pela busca. Isso vira a "Minha lista" inicial. Dá para pular (entram os favoritos padrão) e refazer em **Ajustes → Assistente de favoritos**.
- **Downloads para assistir offline** (`Downloads.java`, `DownloadService.java`, `DownloadsActivity.java`): botão **Baixar** no filme, **Baixar temporada** (ou episódio, segurando OK) na série e **⬇** na novelinha (este episódio ou todos; segurar OK na grade também). Fila persistente com pausar/retomar/excluir, notificação de progresso e tela **Downloads** no menu com espaço usado/livre.
  - Arquivo direto (MP4/MKV) baixa com retomada por Range; HLS de VOD sem criptografia baixa os segmentos da melhor variante até 1080p e junta num arquivo só. Ao vivo, DASH e HLS protegido não baixam.
  - Fontes são tentadas na ordem do player; página da RedeFlix é resolvida na hora (link assinado expira). Novelinha resolve a URL quando chega a vez na fila, e a legenda VTT das novelinhas de IA baixa junto.
  - Arquivos ficam em `getExternalFilesDir()/downloads` (sem permissão; somem ao desinstalar). Filme/episódio baixado toca do aparelho mantendo posição, Continuar assistindo e próximo episódio.


## Player mobile (1.16.0)

- Novelinhas: barra de progresso grande e arrastável com tempo restante, botões
  −10s/+10s, toque duplo nas laterais pula 10s, toque simples mostra/esconde os
  controles (somem sozinhos), velocidade 0,75–2x, proporção ajustar/preencher/
  esticar e indicador de carregamento.
- Filmes/séries: toque mostra/esconde a barra, botões e barra respondem ao dedo
  (arrastar busca), toque duplo nas laterais pula 10s, faixa de buffer na barra,
  indicador de buffering, "sem sinal" com tentar de novo tocável e automático,
  proporção da imagem, velocidade e tamanho da legenda no painel, legenda sobe
  com os controles, voltar ao vivo após pausar, posição salva a cada 10s e PiP
  no celular.
- Série: botão ⬇ visível em cada episódio para baixar só ele (antes era só
  segurar OK, sem dica).

## Player de novelinhas refeito (1.17.0)

Cartão de controles igual ao player de séries (barra arrastável com buffer, tempos, -10s/pausa/+10s, episódios), imagem preenchendo a tela por padrão e transição de episódio deslizando igual Reels: o vídeo acompanha o dedo, o vizinho entra deslizando e encaixa ao soltar.

## Novelinhas com código (1.18.0)

Novelinhas ficam ocultas do menu e da busca; só aparecem depois de digitar o código de acesso em Ajustes > Código de acesso. No mesmo lugar dá para ocultar de novo.

## Abertura rápida no stick (1.19.0)

Sem cópia salva da lista, o app abre na hora com a lista embutida e atualiza os catálogos em segundo plano; as listas remotas têm prazo total de 15s (antes cada fonte podia esperar 45s).
