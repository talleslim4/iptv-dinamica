'use strict';
const test = require('node:test'), a = require('node:assert'), L = require('../app/logica.js');
const M = `#EXTM3U
#EXTINF:-1 tvg-logo="http://x/l.png" group-title="News",Canal Um (720p)
http://x/um-720.m3u8
#EXTINF:-1 group-title="News",Canal Um FHD
http://x/um-1080.m3u8
#EXTINF:-1 group-title="News",Canal Um (1080p)
#EXTVLCOPT:http-referrer=http://site/
http://x/um-ref.m3u8
#EXTINF:-1 group-title="Rádio, TV",Dois, o canal
http://x/dois.m3u8
#EXTINF:-1,Descartado
http://x/a.mpd
#EXTINF:-1 group-title="Filmes | AÇÃO",Um Filme (2024)
http://x/filme.mp4
#EXTINF:-1 group-title="Series",Serie X S01E02
http://x/s1e2.mp4
#EXTINF:-1 group-title="Series",Serie X S01E01
http://x/s1e1.mp4`;
test('junta fontes, ordena por qualidade e deixa por último as que pedem cabeçalho', () => {
  const i = L.montar(L.lerM3u(M));
  a.deepEqual(i.map(x => [x.tipo, x.nome, x.grupo]), [['canal', 'Canal Um', 'Notícias'], ['canal', 'Dois, o canal', 'Rádio, TV'], ['filme', 'Um Filme (2024)', 'Ação'], ['serie', 'Serie X', 'Séries']]);
  a.deepEqual(i[0].fontes.map(f => f.url), ['http://x/um-1080.m3u8', 'http://x/um-720.m3u8', 'http://x/um-ref.m3u8']);
  a.equal(i[2].ano, 2024);
  a.deepEqual(i[3].eps.map(e => e.n), [1, 2]);
});
test('busca sem acento', () => {
  const i = L.montar(L.lerM3u(M));
  a.equal(L.buscar(i, 'SÉRIE x')[0].nome, 'Serie X');
  a.equal(L.buscar(i, 'um', 'filme').length, 1);
});
test('Xtream', () => {
  const c = { servidor: 'x.com:80/', usuario: 'u@', senha: 'p/1' };
  const r = L.doXtream(c, 'canal', [{ category_id: '1', category_name: 'CANAIS | GERAIS' }], [{ name: 'A HD', stream_id: 7, category_id: '1' }]);
  a.equal(r[0].grupo, 'Gerais');
  a.equal(r[0].fontes[0].url, 'http://x.com:80/live/u%40/p%2F1/7.m3u8');
  a.equal(L.episodiosXtream(c, { episodes: { 1: [{ id: 9, episode_num: 1, title: 'E', container_extension: 'mkv' }] } })[0].fontes[0].url, 'http://x.com:80/series/u%40/p%2F1/9.mkv');
});
test('dublado e legendado viram versões do mesmo título', () => {
  const i = L.montar(L.lerM3u('#EXTM3U\n#EXTINF:-1,Filme Y (2020) (Dublado)\nhttp://x/d.mp4\n#EXTINF:-1,Filme Y (2020) [L]\nhttp://x/l.mp4\n#EXTINF:-1,Serie Z S01E01 Legendado\nhttp://x/z.mp4'));
  a.deepEqual(i.map(x => x.nome), ['Filme Y (2020)', 'Serie Z']);
  a.ok(L.temDuas(i[0].fontes));
  a.equal(L.naVersao(i[0].fontes, 'leg')[0].url, 'http://x/l.mp4');
  a.equal(i[1].eps[0].fontes[0].versao, 'leg');
});
test('guia XMLTV e guia.txt', async () => {
  const t = Date.UTC(2026, 0, 1, 12) / 1000;
  const x = '<tv><channel id="a"><display-name>TV Canal Um HD</display-name></channel><programme start="20260101083000 -0300" stop="20260101093000 -0300" channel="a"><title>Jornal &amp; Cia</title></programme><programme start="20260101093000 -0300" stop="20260101103000 -0300" channel="a"><title><![CDATA[Filme]]></title></programme></tv>';
  const g = await new Promise(ok => L.lerGuia(x, t, ok));
  a.deepEqual(L.agoraEDepois(g, 'Canal Um SP FHD', t).map(p => p.t), ['Jornal & Cia', 'Filme']);
  const g2 = await new Promise(ok => L.lerGuia(`@um\n${t - 60}\t${t + 60}\tAgora\n`, t, ok));
  a.equal(L.agoraEDepois(g2, 'Canal Um', t)[0].t, 'Agora');
  a.equal(L.guiaDaLista('#EXTM3U url-tvg="http://g/x.xml"\n'), 'http://g/x.xml');
});
test('filtro adulto não pega infantil', () => {
  a.ok(L.adulto({ grupo: 'Adultos', nome: 'x' })); a.ok(L.adulto({ grupo: 'Canais', nome: 'Canal +18' }));
  a.ok(!L.adulto({ grupo: 'Infantil', nome: 'Hot Wheels' }));
});
