/* Fontes que o app já traz instaladas, iguais às do app Android (mesmo conteúdo do port webOS/Tizen).
 *
 * CATALOGO_PADRAO: catálogo de filmes e séries em pedaços (ramo "filmes" do GitHub). É o padrão:
 *   abre linhas.txt (fileiras da tela inicial) e só baixa cat-f-LETRA.txt / cat-s-LETRA.txt quando a letra é escolhida.
 *   Os episódios das séries ficam em indice.txt e series-LETRA-PARTE.txt nestes sites (o primeiro que responder vale).
 * FONTES_AO_VIVO: canais ao vivo, na mesma ordem de prioridade do app Android. "catalogo: true" = formato canal:/fonte:
 *   do Saimo/talleslim4; "catalogo: false" = lista M3U. "confiavel: false" = lista com muitos espelhos mortos, que só
 *   completa os canais (no máximo 6 fontes por canal).
 * EXTRAS_PADRAO: reservas e canais "Descobertos" (o mesmo extras.txt que o Android lê).
 * GUIA_PADRAO: programação dos canais (guia.txt). O campo em Ajustes continua vazio; ele só é usado se você preencher outro.
 * SINOPSES_URL: sinopses em pt-BR (TMDB), 256 arquivos pequenos; o app baixa só o do título aberto (mesmo esquema do Android).
 * LISTA_PADRAO: endereço M3U (opcional; fica valendo quando não há catálogo).
 * Vazio = usa a LISTA_TESTE abaixo, só com vídeos públicos de teste. */
window.CATALOGO_PADRAO = 'https://raw.githubusercontent.com/talleslim4/iptv-dinamica/filmes/';
window.SERIES_BASES = ['https://filmes-saimo.pages.dev/', 'https://mix-filmes.pages.dev/'];
window.FONTES_AO_VIVO = [
  { nome: 'playlist-dinamica', url: 'https://talleslim4.github.io/iptv-dinamica/playlist.m3u', catalogo: false, confiavel: true },
  { nome: 'talleslim4', url: 'https://raw.githubusercontent.com/talleslim4/iptv-dinamica/main/catalogo.txt', catalogo: true, confiavel: true },
  { nome: 'Saimo', url: 'https://canais-saimo.pages.dev/catalogo.txt', catalogo: true, confiavel: true },
  { nome: 'iptv-org', url: 'https://raw.githubusercontent.com/iptv-org/iptv/master/streams/br.m3u', catalogo: false, confiavel: true },
  { nome: 'iptv-com', url: 'https://raw.githubusercontent.com/iptv-com/iptv/main/lists/brazil.m3u', catalogo: false, confiavel: true },
  { nome: 'Free-TV', url: 'https://raw.githubusercontent.com/Free-TV/IPTV/master/playlists/playlist_brazil.m3u8', catalogo: false, confiavel: true },
  { nome: 'canais-m3u', url: 'https://raw.githubusercontent.com/stream-net-lab/canais-m3u/main/catalogo.txt', catalogo: true, confiavel: false }
];
window.EXTRAS_PADRAO = 'https://raw.githubusercontent.com/talleslim4/iptv-dinamica/listas/extras.txt';
window.GUIA_PADRAO = 'https://raw.githubusercontent.com/talleslim4/iptv-dinamica/guia/guia.txt';
window.SINOPSES_URL = 'https://talleslim4.github.io/iptv-dinamica/sinopses/';
window.LISTA_PADRAO = '';
window.LISTA_TESTE = [
  '#EXTM3U',
  '#EXTINF:-1 group-title="Teste",Teste 1 - HLS Apple',
  'https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_ts/master.m3u8',
  '#EXTINF:-1 group-title="Teste",Teste 2 - HLS com dois áudios',
  'https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel-multi-lang.ism/.m3u8',
  '#EXTINF:-1 group-title="Teste",Teste 3 - HLS Big Buck Bunny',
  'https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8',
  '#EXTINF:-1 group-title="Teste",Teste 4 - Ao vivo de verdade',
  'https://demo.unified-streaming.com/k8s/live/stable/live.isml/.m3u8',
  '#EXTINF:-1 group-title="Teste",Teste 5 - Troca de fonte (a primeira falha) FHD',
  'https://test-streams.mux.dev/nao-existe.m3u8',
  '#EXTINF:-1 group-title="Teste",Teste 5 - Troca de fonte (a primeira falha) SD',
  'https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8',
  '#EXTINF:-1 group-title="Filmes",Sintel - trailer (2010)',
  'https://media.w3.org/2010/05/sintel/trailer_hd.mp4',
  '#EXTINF:-1 group-title="Filmes",Big Buck Bunny - trecho 1080p (2008)',
  'https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/1080/Big_Buck_Bunny_1080_10s_5MB.mp4'
].join('\n');

/* Ajustes específicos do port Orsay. Podem ser trocados aqui antes do empacotamento. */
window.ORSay = {
  VERSAO: '1.7.4-orsay.1',
  NOME: 'Minha TV',
  /* Área do plano de vídeo (escala 960x540 da política Orsay) quando o OSD está visível:
   * 16:9 menor no topo, deixando a faixa de baixo livre para avisos e barra de controles. */
  AREA_OSD: [140, 0, 680, 383],
  /* Tempo máximo (ms) para o player Legacy dar sinal de vida (OnBufferingComplete / primeiro OnCurrentPlayTime). */
  LIMITE_ABERTURA: 20000,
  /* Registrar teclas de mídia (play, pause, stop, rewind, ff) via clsid:SAMSUNG-INFOLINK-APPCOMMON. */
  REGISTRAR_TECLAS_MIDIA: true,
  /* Tempo (ms) para considerar OK como "segurar" (favoritar / remover). */
  SEGURAR_MS: 700,
  /* Se alguns controles remotos não enviarem keyup, o clique é confirmado por este tempo (ms) após o keydown. */
  OK_SEM_KEYUP_MS: 1600
};
