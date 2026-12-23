/* Lista que o app abre quando nenhuma foi informada em Ajustes.
 * LISTA_PADRAO: endereço M3U. Vazio = usa a LISTA_TESTE abaixo, só com vídeos públicos de teste. */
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
