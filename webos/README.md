# Minha TV para LG (webOS) e Samsung (Tizen)

Para Samsung, veja `samsung/README.md`.

Port do app Android para webOS TV 3 ou mais novo e Tizen 3.0 ou mais novo, em HTML/JS (ES5, sem etapa de build).

## O que já vem pronto (versão 1.7.4)

Ao abrir pela primeira vez, o app já está no modo **Canais, filmes e séries** e carrega sozinho as mesmas fontes do app Android:

- **Canais ao vivo** (`app/config.js` → `FONTES_AO_VIVO`): playlist-dinamica, talleslim4, Saimo, iptv-org, iptv-com, Free-TV e canais-m3u. Vêm todos os canais e espelhos; a lista fraca entra com no máximo 6 fontes por canal. A TV tenta a melhor qualidade primeiro e troca de fonte/canal sozinha.
- **Extras** (`EXTRAS_PADRAO`): reservas novas para os canais que já existem e canais “Descobertos” (confiança 80 ou mais).
- **Guia de programação** (`GUIA_PADRAO`): o guia.txt do repositório. O campo em Ajustes continua vazio; só é usado se você digitar outro.
- **Filmes e séries** (`CATALOGO_PADRAO`): as fileiras de `linhas.txt` (“Em alta”, “Séries em alta”, “Lançamentos de 2026”, “Séries novas de 2026”, “Animes”, “Doramas”, “Filmes de 2026”, “Séries de 2026”, “Filmes populares”, “Séries populares”) e, nas abas Filmes e Séries, primeiro o ano vigente (`cat-f-2026.txt` / `cat-s-2026.txt`, centenas de títulos numa requisição só) e depois as letras `cat-f-*.txt` / `cat-s-*.txt`, carregadas só quando você escolhe a letra. O arquivo do ano é baixado em segundo plano assim que o catálogo abre, para a lista aparecer na hora; se o catálogo não tiver esse arquivo, o app cai na letra #. Os episódios vêm de `indice.txt` + `series-*.txt`. A busca não baixa o `busca.txt` inteiro (10 MB): procura no que já está na tela e carrega a letra inicial do título digitado.

A lista Ramys (76 MB, quase toda filmes repetidos) fica de fora de propósito: no navegador da TV não dá para baixar só um pedaço dela.

Novidades da 1.7.x:

- **Troca rápida de fonte em filmes e séries (1.7.4)**: ao apertar Assistir, o app testa todas as fontes do título ao mesmo tempo (só até chegarem os cabeçalhos) e conecta na primeira que responder vídeo, sem esperar a fonte lenta esgotar 10 s. A fonte atual continua carregando desde o primeiro instante; se ainda não der imagem quando outra responde, o app troca na hora e mostra "Tentativa 2 de 5…" ou "Conectando pela fonte 3 de 6…". Quando o teste é barrado (CORS/rede), a fonte ganha 1,6 s para o player mostrar imagem antes de o app seguir para outra; se não houver outra fonte, espera o prazo normal. Tempo esgotado no teste agora conta como servidor sem resposta, e o histórico favorece os servidores que já abriram nesta TV mesmo com alguma falha recente (falhas com mais de 7 dias pesam menos).
- **Ano vigente primeiro (1.7.3)**: ao abrir Filmes ou Séries, o primeiro botão é o ano atual (2026) com todos os títulos do ano numa requisição só, já deixado pronto na memória ao abrir o app; as letras continuam ao lado. O catálogo do repositório ganhou fileiras de 2026 e o ano dos títulos foi completado pelo `detalhes.txt` (bem mais filmes e séries de 2026, e a ordenação por ano fica certa).
- **Ordenação em Filmes e Séries**: abaixo das letras há “A–Z”, “Ano: mais novos” e “Ano: mais antigos”. A ordem escolhida fica guardada e vale para a letra aberta na hora; títulos sem ano ficam no fim.
- **Sinopse nos filmes e séries**: ao abrir um título, o app busca a sinopse em português (mesmo texto do Android) e mostra antes dos botões. Se não houver sinopse para aquele título, o espaço fica escondido.
- **Playback de filmes e séries na Samsung**: o vídeo já começa a carregar pelo endereço original no mesmo instante em que você aperta Assistir, enquanto o app sonda todas as fontes em paralelo (só até chegarem os cabeçalhos). Se o redirecionamento 302 não abrir sozinho na TV, a sondagem entrega o endereço final direto ao player; fonte que não responde em 4 s, dá erro ou devolve página em vez de vídeo é pulada, e a fonte que já respondeu vídeo assume assim que a atual demora a dar imagem. O MP4/MKV vai direto no `<video>` em vez de um `<source>` criado na hora. Cada fonte tem 10 s para começar; se a TV recusar o play automático, o app tenta de novo quando o vídeo fica pronto. O app guarda nesta TV quais servidores abriram rápido e quais falharam e, na próxima vez, tenta os melhores primeiro. Se nenhuma fonte abrir, a mensagem de erro diz o motivo (demora do servidor, falha de rede, vídeo não decodificado ou endereço não aceito pela TV). Canais ao vivo continuam como antes.

Em **Ajustes** (aba “Canais, filmes e séries”) dá para trocar só o endereço do catálogo, se quiser. Quem preferir a sua própria lista M3U ou conta Xtream continua usando as abas **Lista M3U** e **Conta Xtream**, como antes. “Vídeos de teste” abre só os vídeos públicos de teste.

O campo de endereço de filmes e séries não é mais pré-preenchido com lista de terceiros: não existe `LISTA_VOD_PADRAO`.

## Arquivos

- `app/config.js`: fontes que já vêm instaladas (canais ao vivo, extras, guia, catálogo, bases de séries, sinopses) e a lista de vídeos de teste.
- `app/logica.js`: leitura de M3U, catalogo.txt de canais, extras, catálogo de filmes/séries, agrupamento, guia e Xtream. Testes: `node testes/logica.test.js`.
- `app/app.js`: telas, foco do controle e player (hls.js com buffer de 60 s, começa pela qualidade mais baixa e sobe sozinho, 3 segmentos de folga ao vivo, troca automática de fonte e pré-carrega o próximo canal).
- `app/hls.min.js`: hls.js 1.7.5 (Apache-2.0).

## Gerar e instalar (LG)

    npm install -g @webos-tools/cli
    ares-package --no-minify app
    ares-install --device minhatv app.tvtiles.minhatv_1.7.4_all.ipk
    ares-launch --device minhatv app.tvtiles.minhatv

## Diferenças para o app Android

- Não há agenda esportiva, timer de sono, volume igual nem atualização pelo app.
- Páginas web não podem definir Referer e User-Agent: fontes que exigem isso ficam por último e podem não abrir.
- O catálogo é carregado em pedaços (fileiras e letras) para caber na memória de TVs mais fracas. As sinopses de filmes e séries vêm dos mesmos arquivos pequenos do Android (`sinopses/{hash}.txt`), baixados só quando você abre um título.
