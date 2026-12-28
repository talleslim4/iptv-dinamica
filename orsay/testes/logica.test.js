'use strict';
const test = require('node:test'), a = require('node:assert'), L = require('../app/js/core/logica.js');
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
test('catálogo: linhas.txt vira fileiras e itens (filmes e séries)', () => {
  const txt = [
    '1798130433',
    ['Em alta', 'f', 'Duna: Parte Três (2026)', 'https://image.tmdb.org/t/p/w185/a.jpg', 'http://srv/f1.mp4 https://srv/f2.mp4', 'https://srv/leg.mp4', '', 'FHD'].join('\t'),
    ['Em alta', 'f', 'Sem Link', 'https://image.tmdb.org/t/p/w185/b.jpg', '', '', '', 'HD'].join('\t'),
    ['Em alta', 's', 'Frisco King', 'https://image.tmdb.org/t/p/w185/c.jpg', 'F', '2', '2026', 'FHD'].join('\t'),
    ['Filmes populares', 'f', 'Duna: Parte Três (2026)', 'https://image.tmdb.org/t/p/w185/a.jpg', 'http://srv/f1.mp4', '', '', 'FHD'].join('\t'),
    ['Filmes populares', 'f', 'Outro (2001)', 'https://image.tmdb.org/t/p/w185/d.jpg', 'http://srv/o.mpd http://srv/o.mp4', '', '', ''].join('\t'),
    '', 'quebrada'].join('\n');
  const r = L.lerLinhas(txt);
  a.deepEqual(r.fileiras.map(f => f.titulo), ['Em alta', 'Filmes populares']);
  a.deepEqual(r.fileiras[0].itens.map(i => i.nome), ['Duna: Parte Três (2026)', 'Frisco King']);
  a.deepEqual(r.fileiras[1].itens.map(i => i.nome), ['Duna: Parte Três (2026)', 'Outro (2001)']);
  a.equal(r.itens.length, 3);
  const duna = r.fileiras[0].itens[0];
  a.equal(duna.tipo, 'filme');
  a.equal(duna.id, 'filme:duna parte tres 2026');
  a.equal(duna.ano, 2026);
  a.equal(duna.logo, 'https://image.tmdb.org/t/p/w342/a.jpg');
  a.deepEqual(duna.fontes.map(f => [f.url, f.versao]), [['http://srv/f1.mp4', 'dub'], ['https://srv/f2.mp4', 'dub'], ['https://srv/leg.mp4', 'leg']]);
  a.ok(L.temDuas(duna.fontes));
  a.equal(L.naVersao(duna.fontes, 'leg')[0].url, 'https://srv/leg.mp4');
  const frisco = r.fileiras[0].itens[1];
  a.equal(frisco.tipo, 'serie');
  a.equal(frisco.catalogoLetra, 'F'); a.equal(frisco.catalogoParte, '2'); a.equal(frisco.ano, 2026);
  a.deepEqual(frisco.fontes, []);
  a.equal(r.fileiras[0].itens[0], r.fileiras[1].itens[0]);      // mesmo título nas duas fileiras = mesmo item
  a.deepEqual(r.itens[2].fontes.map(f => f.url), ['http://srv/o.mp4']);   // link .mpd não entra
});
test('catálogo: arquivo por letra (cat-f-A, cat-s-A)', () => {
  const txt = [
    ['f', 'A 100 Passos de Um Sonho (2014)', 'https://image.tmdb.org/t/p/w185/x.jpg', 'http://a/1.mp4 http://a/2.mp4', '', ''].join('\t'),
    ['s', 'A Academia', 'https://image.tmdb.org/t/p/w185/y.jpg', 'A', '0', '2024'].join('\t'),
    ['f', 'A 100 Passos de Um Sonho (2014)', 'https://image.tmdb.org/t/p/w185/x.jpg', 'http://a/1.mp4', '', ''].join('\t'),
    ['x', 'ignorado', '', '', '', ''].join('\t'), 'quebrada'].join('\n');
  const i = L.lerCatalogo(txt);
  a.deepEqual(i.map(x => [x.tipo, x.nome]), [['filme', 'A 100 Passos de Um Sonho (2014)'], ['serie', 'A Academia']]);
  a.equal(i[0].fontes.length, 2);
  a.equal(i[0].logo, 'https://image.tmdb.org/t/p/w342/x.jpg');
  a.equal(i[1].catalogoLetra, 'A'); a.equal(i[1].catalogoParte, '0');
  a.equal(L.letraDe(i[0]), 'A');
  a.equal(L.buscar(i, 'passos', 'filme')[0].nome, 'A 100 Passos de Um Sonho (2014)');
});
test('catálogo: indice.txt, códigos de link e blocos de episódios', () => {
  const bases = L.lerBases(['base: 19 https://nixplay.lat/series/saimo-vods/221097/', 'base: 0 http://desativado.invalid/up/',
    'base: 3 http://srv:80/series/u/p/', 'lixo'].join('\n'));
  a.deepEqual(bases, { '19': 'https://nixplay.lat/series/saimo-vods/221097/', '3': 'http://srv:80/series/u/p/' });
  a.deepEqual(L.resolverLinks('19:250713/1/1, 3:999, http://direto/x.mp4, 0:1, 19:250713/1/1, http://direto/x.mp4', bases),
    ['https://nixplay.lat/series/saimo-vods/221097/250713/1/1.mp4', 'http://srv:80/series/u/p/999.mp4', 'http://direto/x.mp4']);
  const txt = ['@Outra Série\t2020', '1\t1\tdub\t19:1', '@A Academia\t2024', '2\t2\tleg\t19:250713/2/2,http://direto/e.mp4',
    '1\t1\tdub\t19:250713/1/1', '1\t1\tleg\t19:250713/1/1-leg', 'lixo', 'x\t3\tdub\t19:9', '@Outra Série\t2020', '1\t1\tdub\t19:1',
    '@A Academia\t2024', '9\t9\tdub\t19:9', '@A Antartida\t2024', '1\t1\tdub\t19:ant', '@Fullmetal Alchemist Brotherhood', '1\t1\tleg\t19:fma'].join('\n');
  const eps = L.lerEpisodios(txt, 'A Academia', bases);
  a.deepEqual(eps.map(e => e.t + 'x' + e.n), ['1x1', '2x2']);
  a.equal(eps[0].nome, 'Episódio 1');
  a.deepEqual(eps[0].fontes.map(f => [f.url, f.versao]), [
    ['https://nixplay.lat/series/saimo-vods/221097/250713/1/1.mp4', 'dub'],
    ['https://nixplay.lat/series/saimo-vods/221097/250713/1/1-leg.mp4', 'leg']]);
  a.ok(L.temDuas(eps[0].fontes));
  a.deepEqual(eps[1].fontes.map(f => [f.url, f.versao]), [
    ['https://nixplay.lat/series/saimo-vods/221097/250713/2/2.mp4', 'leg'], ['http://direto/e.mp4', 'leg']]);
  a.deepEqual(L.lerEpisodios(txt, 'Não Existe', bases), []);
  a.deepEqual(L.lerEpisodios('', 'A Academia', bases), []);
  // o título do catálogo pode vir com acento/pontuação diferente do bloco
  a.equal(L.lerEpisodios(txt, 'A Antártida', bases)[0].fontes[0].url, 'https://nixplay.lat/series/saimo-vods/221097/ant.mp4');
  a.equal(L.lerEpisodios(txt, 'Fullmetal Alchemist- Brotherhood', bases)[0].fontes[0].versao, 'leg');
});
test('canais ao vivo: catalogo.txt vira entradas e o nome do canal não perde o estado (RJ)', () => {
  a.deepEqual([L.nomeLimpo('Band (720p)'), L.nomeLimpo('Record (Brasil) FHD'), L.nomeLimpo('Globo RJ (RJ)'), L.nomeLimpo('A&E FHD H.265')],
    ['Band', 'Record', 'Globo RJ (RJ)', 'A&E']);
  const cat = ['# comentario', 'canal: Globo RJ', 'categoria: TV Aberta', 'logo: http://x/g.png',
    'fonte: http://srv/globo1.m3u8', 'qualidade: FHD – 1920x1080', 'referer: http://site/', 'agente: Mozilla/5.0',
    'fonte: http://srv/globo2.m3u8', 'qualidade: HD – 1280x720',
    'fonte: http://srv/a.mpd', 'fonte: http://srv/globo4.m3u8',
    'canal: Band', 'categoria: TV Aberta', 'fonte: http://srv/band.m3u8',
    'canal: Globo SP', 'categoria: TV Aberta', 'fonte: http://srv/globosp.m3u8',
    'canal: Sem Fonte', 'categoria: Outros'].join('\n');
  const ce = L.lerCatalogoCanais(cat);
  a.deepEqual(ce.map(x => x.nome), ['Globo RJ', 'Globo RJ', 'Globo RJ', 'Band', 'Globo SP']);
  a.deepEqual([ce[0].url, ce[0].cabecalho, ce[0].qualidade, ce[0].grupo, ce[0].logo],
    ['http://srv/globo1.m3u8', true, 'FHD – 1920x1080', 'TV Aberta', 'http://x/g.png']);
  a.deepEqual([ce[1].url, ce[1].cabecalho, ce[1].qualidade, ce[2].url, ce[3].cabecalho, ce[4].cabecalho],
    ['http://srv/globo2.m3u8', false, 'HD – 1280x720', 'http://srv/globo4.m3u8', false, false]);
  const ce2 = L.lerCatalogoCanais(['canal: Com Cabecalho', 'referer: http://canal/', 'fonte: http://srv/c1.m3u8',
    'fonte: http://srv/c2.m3u8', 'agente: Mozilla', 'fonte: http://srv/c3.m3u8'].join('\n'));
  a.deepEqual(ce2.map(x => x.cabecalho), [true, true, true]);
  const ci = L.montar([
    { nome: 'Globo RJ (Brasil)', logo: '', grupo: 'TV Aberta', qualidade: 'HD', cabecalho: false, url: 'http://a/g1.m3u8' },
    { nome: 'Globo RJ FHD', logo: 'http://x/g.png', grupo: 'TV Aberta', qualidade: 'FHD – 1920x1080', cabecalho: false, url: 'http://b/g2.m3u8' },
    { nome: 'Globo RJ (720p)', logo: '', grupo: 'TV Aberta', qualidade: 'HD', cabecalho: false, url: 'http://b/g2.m3u8' },
    { nome: 'Globo RJ (RJ)', logo: '', grupo: 'TV Aberta', qualidade: 'HD', cabecalho: false, url: 'http://a/grj.m3u8' },
    { nome: 'Filme Qualquer', logo: '', grupo: 'Filmes', qualidade: 'HD', cabecalho: false, url: 'http://c/movie/x.mp4' }
  ], 'canal');
  a.deepEqual(ci.map(x => [x.tipo, x.nome]), [['canal', 'Globo RJ'], ['canal', 'Globo RJ (RJ)'], ['canal', 'Filme Qualquer']]);
  a.deepEqual(ci[0].fontes.map(f => f.url), ['http://b/g2.m3u8', 'http://a/g1.m3u8']);
  a.equal(ci[0].logo, 'http://x/g.png');
  a.equal(ci[1].id, 'canal:globo rj rj');
});
test('canais ao vivo: lista fraca tem teto de 6 fontes por canal e extras anexam reservas e Descobertos', () => {
  let fraca = '#EXTM3U\n';
  for (let fi = 1; fi <= 8; fi++) fraca += '#EXTINF:-1,Sinal X (720p)\nhttp://srv/x' + fi + '.m3u8\n';
  a.equal(L.lerEntradasCanais(fraca, false, false).length, 6);
  a.equal(L.lerEntradasCanais(fraca, false, true).length, 8);
  const lista = L.montar([
    { nome: 'A Crítica', logo: '', grupo: 'TV Aberta', qualidade: 'HD', cabecalho: false, url: 'http://a/acritica.m3u8' },
    { nome: 'Globo RJ', logo: '', grupo: 'TV Aberta', qualidade: 'HD', cabecalho: false, url: 'http://a/globo.m3u8' }
  ], 'canal');
  const txt = ['# comentario', '=acritica', '+http://x/acritica1.m3u8\tiptv-org-br\t70', '+http://a/acritica.m3u8\tiptv-org-br\t70',
    '+http://x/acritica2.m3u8\tiptv-org-br\t70', '=naoexiste', '+http://x/n.m3u8\tiptv\t90',
    '*Canal Novo (720p)\thttp://x/logo.png\t', '+http://x/novo1.m3u8\tiptv-org-br\t85', '+http://x/novo2.m3u8\tiptv-org-br\t80',
    '*Canal Fraco', '+http://x/fraco.m3u8\tiptv\t40', '*Globo RJ', '+http://x/globorepetido.m3u8\tiptv\t99',
    '*Outro Novo', '+http://x/outro.m3u8\tiptv\t90', '+http://x/outro2.m3u8\tiptv\t90'].join('\n');
  const le = L.aplicarExtras(lista, txt);
  a.deepEqual(le.map(x => x.nome), ['A Crítica', 'Globo RJ', 'Canal Novo', 'Outro Novo']);
  a.deepEqual(le[0].fontes.map(f => f.url), ['http://a/acritica.m3u8', 'http://x/acritica1.m3u8', 'http://x/acritica2.m3u8']);
  a.equal(le[1].fontes.length, 1);
  a.deepEqual(le[2].fontes.map(f => f.url), ['http://x/novo1.m3u8', 'http://x/novo2.m3u8']);
  a.deepEqual([le[2].grupo, le[2].logo, le[2].tipo, le[2].id], ['Descobertos', 'http://x/logo.png', 'canal', 'canal:canal novo']);
});
test('catálogo: ordenação A–Z, ano mais novos e mais antigos (sem ano no fim)', () => {
  const itens = [
    { nome: 'Árvore (2005)', ano: 2005 },
    { nome: 'Bola (2020)', ano: 2020 },
    { nome: 'Casa', ano: 0 },
    { nome: 'Anjo (1999)', ano: 1999 },
    { nome: 'Dama (2020)', ano: 2020 }
  ];
  const nomes = l => l.map(x => x.nome);
  const az = ['Anjo (1999)', 'Árvore (2005)', 'Bola (2020)', 'Casa', 'Dama (2020)'];
  a.deepEqual(nomes(L.ordenarCatalogo(itens, 'az')), az);
  a.deepEqual(nomes(L.ordenarCatalogo(itens, 'novos')), ['Bola (2020)', 'Dama (2020)', 'Árvore (2005)', 'Anjo (1999)', 'Casa']);
  a.deepEqual(nomes(L.ordenarCatalogo(itens, 'antigos')), ['Anjo (1999)', 'Árvore (2005)', 'Bola (2020)', 'Dama (2020)', 'Casa']);
  a.deepEqual(nomes(L.ordenarCatalogo(itens, 'outra')), az);
  a.deepEqual(itens.map(x => x.nome), ['Árvore (2005)', 'Bola (2020)', 'Casa', 'Anjo (1999)', 'Dama (2020)']);
});
test('sinopses: hash do Java, arquivo e leitura com ano ou sem ano', () => {
  a.equal(L.hashJava(''), 0);
  a.equal(L.hashJava('abc'), 96354);
  a.equal(L.hashJava('hello'), 99162322);
  a.equal(L.hashJava('polygenelubricants'), -2147483648);
  a.equal(L.arquivoSinopse('polygenelubricants'), '00');
  a.equal(L.arquivoSinopse('3 Ninjas Contra-Atacam (1994)'), '23');
  const txt = ['# Sinopses em pt-BR (dados do TMDB): tipo, título, sinopse',
    'f\tDuna: Parte Três (2026)\tSinopse com ano.',
    'f\tDuna: Parte Três\tSinopse sem ano.',
    's\tA Academia\tSinopse da série.',
    'f\tOutro Filme\tSinopse de outro.'].join('\n');
  a.equal(L.lerSinopses(txt, 'filme', 'Duna: Parte Três (2026)'), 'Sinopse com ano.');
  a.equal(L.lerSinopses(txt, 'filme', 'Duna: Parte Três (2024)'), 'Sinopse sem ano.');
  a.equal(L.lerSinopses(txt, 'serie', 'A Academia'), 'Sinopse da série.');
  a.equal(L.lerSinopses(txt, 'filme', 'Não Existe (2020)'), '');
});
test('fontes de filmes/séries: ordem pelos servidores que abrem rápido nesta TV', () => {
  const fontes = [
    { url: 'http://lento.example/movie/1.mp4' },
    { url: 'https://nixplay.lat/movie/saimo-vods/1/2.mp4' },
    { url: 'http://z.newlive.cfd:80/movie/x/y/3.mp4' }
  ];
  const agora = 1800000000000;
  let hist = { 'lento.example': { ok: 0, falhas: 2, ms: 0, em: agora - 1000 } };
  hist = L.anotarFonte(hist, 'https://nixplay.lat/movie/saimo-vods/1/2.mp4', true, 4000);
  hist = L.anotarFonte(hist, 'http://z.newlive.cfd/movie/a/b/9.mp4', true, 1500);
  hist = L.anotarFonte(hist, 'http://z.newlive.cfd/movie/a/b/8.mp4', true, 2500);
  const hosts = l => l.map(f => L.hostDe(f.url));
  a.deepEqual(hosts(L.ordenarFontes(fontes, hist, agora)), ['z.newlive.cfd', 'nixplay.lat', 'lento.example']);
  a.deepEqual(hosts(fontes), ['lento.example', 'nixplay.lat', 'z.newlive.cfd']);
  a.deepEqual(hosts(L.ordenarFontes(fontes, hist, agora + 31 * 86400000)), ['lento.example', 'nixplay.lat', 'z.newlive.cfd']);
  a.equal(L.hostDe('http://dbonline.tech-cdn.top:80/movie/x.mp4'), 'dbonline.tech-cdn.top');
  a.deepEqual(hist['z.newlive.cfd'], { ok: 2, falhas: 0, ms: 2000, em: hist['z.newlive.cfd'].em });
  const h2 = L.anotarFonte(JSON.parse(JSON.stringify(hist)), 'http://z.newlive.cfd/x.mp4', false, 0);
  a.deepEqual(hosts(L.ordenarFontes(fontes, h2, agora)).slice(0, 1), ['nixplay.lat']);
  a.deepEqual([h2['nixplay.lat'].ms, h2['nixplay.lat'].ok, h2['lento.example'].falhas], [4000, 1, 2]);
  a.deepEqual(hosts(L.ordenarFontes([], hist, agora)), []);
  const comFalha = {
    'bom.example': { ok: 3, falhas: 1, ms: 1200, em: agora - 1000 },
    'ruim.example': { ok: 0, falhas: 2, ms: 0, em: agora - 1000 }
  };
  const fs2 = [
    { url: 'http://novo1.example/a.mp4' },
    { url: 'http://bom.example/a.mp4' },
    { url: 'http://ruim.example/a.mp4' },
    { url: 'http://novo2.example/a.mp4' }
  ];
  a.deepEqual(hosts(L.ordenarFontes(fs2, comFalha, agora)), ['bom.example', 'novo1.example', 'novo2.example', 'ruim.example']);
  const fs3 = [{ url: 'http://bom.example/a.mp4' }, { url: 'http://outro.example/a.mp4' }];
  const recente = { 'bom.example': { ok: 3, falhas: 3, ms: 1200, em: agora - 1000 }, 'outro.example': { ok: 3, falhas: 0, ms: 8000, em: agora - 1000 } };
  const antigo = { 'bom.example': { ok: 3, falhas: 3, ms: 1200, em: agora - 8 * 86400000 }, 'outro.example': { ok: 3, falhas: 0, ms: 8000, em: agora - 1000 } };
  a.deepEqual(hosts(L.ordenarFontes(fs3, recente, agora)), ['outro.example', 'bom.example']);
  a.deepEqual(hosts(L.ordenarFontes(fs3, antigo, agora)), ['bom.example', 'outro.example']);
});
