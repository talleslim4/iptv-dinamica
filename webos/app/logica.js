/* Regras sem tela: leitura da lista, agrupamento e Xtream. Escrito em ES5 (webOS 3 = Chrome 38). */
(function (raiz) {
  'use strict';
  var QUALIDADE = /\b(2160p|1080p|720p|576p|480p|360p|4k|uhd|fhd|hd|sd)\b/i;
  var QUALIDADE_NO_NOME = /\b(fhd|uhd|4k|8k|hd|sd|h\.?265|h\.?264|hevc|avc|1080[pi]?|720[pi]?|576[pi]?|480[pi]?|360[pi]?|240[pi]?)\b/ig;
  var EPISODIO = /^(.*?)[\s._-]*\bS(\d{1,2})\s*[\s._-]?E(\d{1,4})\b/i;
  var LIMITE_FONTES = 24;
  var TRADUCOES = {
    news: 'Notícias', sports: 'Esportes', movies: 'Filmes', series: 'Séries', entertainment: 'Entretenimento',
    kids: 'Infantil', animation: 'Animação', documentary: 'Documentário', documentaries: 'Documentário',
    music: 'Música', religious: 'Religioso', general: 'Geral', education: 'Educação', culture: 'Cultura',
    business: 'Negócios', legislative: 'Legislativo', lifestyle: 'Estilo de vida', comedy: 'Comédia',
    classic: 'Clássicos', family: 'Família', cooking: 'Culinária', travel: 'Viagem', undefined: 'Outros'
  };

  function normalizar(s) {
    s = String(s || '').toLowerCase();
    if (s.normalize) s = s.normalize('NFD').replace(/[\u0300-\u036f]/g, '');
    return s.replace(/[^a-z0-9+&]+/g, ' ').trim();
  }
  function nomeLimpo(nome) {
    var s = String(nome || '').replace(/[\[(]\s*(not 24\/7|geo-blocked)\s*[\])]/ig, '')
      .replace(QUALIDADE_NO_NOME, '').replace(/[\[(]\s*[\])]/g, '').replace(/[¹²³]/g, '')
      .replace(/\s{2,}/g, ' ').trim();
    return s || String(nome || '');
  }
  function semAno(nome) { return String(nome).replace(/\s*\(\d{4}\)\s*$/, ''); }
  function anoDe(nome) { var m = /\((\d{4})\)\s*$/.exec(nome || ''); return m ? +m[1] : 0; }

  /* Playout Amagi: troca a variante fixa pela playlist mestre, como no app Android. */
  function mestre(url) {
    var m = /^(https?:\/\/[^\/?#]+\.amagi\.tv\/(?:[^?#]*\/)?)[0-9]{3,4}p(?:-cc)?\/index\.m3u8(\?.*)?$/i.exec(url);
    return m ? m[1] + 'playlist.m3u8' + (m[2] || '') : url;
  }
  function utilizavel(url) {
    var s = String(url || '').trim().toLowerCase();
    return /^https?:\/\//.test(s) && !/\.(mpd|txt|html?|zip|rar)$/.test(s.split('?')[0]);
  }
  function altura(q) {
    q = String(q || '').toLowerCase();
    if (q === '4k' || q === 'uhd') return 2160;
    if (q === 'fhd') return 1080;
    if (q === 'hd') return 720;
    if (q === 'sd') return 480;
    return parseInt(q, 10) || 600;
  }

  /* "Filme (Dublado)", "Filme [L]"... -> versão e nome sem a marca. */
  function versaoDe(nome) {
    var v = /[\[(\s-](dublado|dub)[\])]?\s*$/i.test(nome) ? 'dub' : /[\[(\s-](legendado|leg)[\])]?\s*$/i.test(nome) || /[\[(]L[\])]\s*$/.test(nome) ? 'leg' : '';
    return { versao: v, nome: v ? nome.replace(/[\s-]*[\[(\s-](dublado|dub|legendado|leg|L)[\])]?\s*$/i, '') || nome : nome };
  }
  /* Endereço do guia que a própria lista informa no cabeçalho. */
  function guiaDaLista(texto) {
    var m = /^\uFEFF?#EXTM3U[^\n]*?(?:x-tvg-url|url-tvg)="([^"]+)"/i.exec(texto);
    return m ? m[1].split(',')[0].trim() : '';
  }
  function lerM3u(texto) {
    var saida = [], linhas = String(texto).split(/\r?\n/), at = null;
    for (var i = 0; i < linhas.length; i++) {
      var l = linhas[i].trim();
      if (!l) continue;
      if (l.indexOf('#EXTINF') === 0) {
        var attrs = {}, re = /([a-zA-Z-]+)="([^"]*)"/g, m;
        while ((m = re.exec(l))) attrs[m[1].toLowerCase()] = m[2];
        // O nome começa depois da primeira vírgula fora das aspas.
        var fora = l.replace(/"[^"]*"/g, function (t) { return t.replace(/,/g, '\u0001'); });
        var v = fora.indexOf(',');
        var nome = v < 0 ? '' : fora.slice(v + 1).replace(/\u0001/g, ',').trim();
        var q = QUALIDADE.exec(nome);
        at = { nome: nome || attrs['tvg-name'] || 'Canal', logo: attrs['tvg-logo'] || '', grupo: attrs['group-title'] || '',
          qualidade: q ? q[1] : '', cabecalho: false };
      } else if (/^#EXTVLCOPT:http-(referrer|user-agent)=/i.test(l)) {
        if (at) at.cabecalho = true;
      } else if (l.charAt(0) === '#') {
        if (at && l.indexOf('#EXTGRP:') === 0 && !at.grupo) at.grupo = l.slice(8).trim();
      } else {
        if (at && utilizavel(l)) { at.url = mestre(l); saida.push(at); }
        at = null;
      }
    }
    return saida;
  }

  function traduzir(grupo) {
    var g = String(grupo || '').split(';')[0];
    var barra = g.lastIndexOf('|');
    if (barra >= 0) g = g.slice(barra + 1);
    g = g.trim();
    if (!g) return 'Outros';
    var t = TRADUCOES.hasOwnProperty(g.toLowerCase()) ? TRADUCOES[g.toLowerCase()] : null;
    if (t) return t;
    if (g.length > 3 && g === g.toUpperCase()) g = g.charAt(0) + g.slice(1).toLowerCase();
    return g;
  }
  function tipoDe(e) {
    var caminho = e.url.toLowerCase().split('?')[0];
    if (/\/series\//.test(caminho) || EPISODIO.test(e.nome)) return 'serie';
    if (/\/movie\//.test(caminho) || /\.(mp4|mkv|avi|mov|m4v)$/.test(caminho)) return 'filme';
    return 'canal';
  }

  /* Entradas da lista -> itens; o mesmo nome vira um item só, com várias fontes. */
  function montar(entradas) {
    var itens = [], porId = {};
    entradas.forEach(function (e) {
      var tipo = tipoDe(e), nome = e.nome, ep = null, ver = '';
      if (tipo !== 'canal') { var vn = versaoDe(nome); ver = vn.versao; nome = vn.nome; }
      if (tipo === 'serie') {
        var m = EPISODIO.exec(nome);
        if (m && m[1].trim()) { nome = m[1].replace(/[\s\-–|:]+$/, ''); ep = { t: +m[2], n: +m[3] }; }
        else ep = { t: 1, n: 0 };
      }
      var limpo = tipo === 'canal' ? nomeLimpo(nome) : nome.trim();
      var id = tipo + ':' + (normalizar(limpo) || limpo);
      var it = porId['$' + id];
      if (!it) {
        it = porId['$' + id] = { id: id, tipo: tipo, nome: limpo, logo: e.logo, grupo: traduzir(e.grupo), ano: anoDe(limpo), fontes: [] };
        if (tipo === 'serie') it.eps = [];
        itens.push(it);
      }
      if (!it.logo) it.logo = e.logo;
      var fonte = { url: e.url, qualidade: e.qualidade, cabecalho: e.cabecalho, versao: ver }, alvo = it;
      if (ep) {
        alvo = null;
        if (!ep.n) ep.n = it.eps.length + 1;
        for (var k = it.eps.length - 1; k >= 0; k--) if (it.eps[k].t === ep.t && it.eps[k].n === ep.n) { alvo = it.eps[k]; break; }
        if (!alvo) { alvo = { t: ep.t, n: ep.n, nome: 'Episódio ' + ep.n, fontes: [] }; it.eps.push(alvo); }
      }
      if (alvo.fontes.length < LIMITE_FONTES && !alvo.fontes.some(function (f) { return f.url === fonte.url; })) alvo.fontes.push(fonte);
    });
    itens.forEach(function (it) {
      ordenar(it.fontes);
      if (it.eps) { it.eps.sort(function (a, b) { return a.t - b.t || a.n - b.n; }); it.eps.forEach(function (e) { ordenar(e.fontes); }); }
    });
    return itens;
  }
  /* Melhor qualidade antes; as que exigem Referer/User-Agent por último (a TV não deixa enviá-los). */
  function ordenar(fontes) {
    fontes.forEach(function (f, i) { f.i = i; });
    fontes.sort(function (a, b) { return (a.cabecalho - b.cabecalho) || altura(b.qualidade) - altura(a.qualidade) || a.i - b.i; });
  }

  /* Fontes na versão preferida; sem ela, todas. */
  function naVersao(fontes, v) {
    var f = fontes.filter(function (x) { return x.versao === v; });
    return f.length ? f : fontes;
  }
  function temDuas(fontes) {
    return fontes.some(function (f) { return f.versao === 'dub'; }) && fontes.some(function (f) { return f.versao === 'leg'; });
  }
  function adulto(it) { return /\b(adultos?|xxx|porno?|erotic[oa]?)\b|\+ ?18|18 ?\+/.test(normalizar(it.grupo + ' ' + it.nome)); }
  function letraDe(it) { var c = normalizar(it.nome).charAt(0).toUpperCase(); return /[A-Z]/.test(c) ? c : '#'; }
  function alfabetica(itens) {
    return itens.map(function (it) { return { it: it, c: normalizar(it.nome) }; })
      .sort(function (a, b) { return a.c < b.c ? -1 : a.c > b.c ? 1 : 0; }).map(function (x) { return x.it; });
  }

  /* ---------------------------------------------------------------- guia (mesma regra do Guia.java) */
  var DESCARTAR = ' hd fhd uhd sd 4k h264 h265 hevc tv ao vivo oficial ';
  var PRACAS = ' sp rj mg df rs pr ba pe ce go am pa sc es mt ms rn pb al se pi ma to ro ac ap rr brasilia nacional interior capital rio paulo sao ';
  function candidatas(nome) {
    var s = String(nome || '').toLowerCase();
    if (s.normalize) s = s.normalize('NFD').replace(/[\u0300-\u036f]/g, '');
    s = s.trim().replace(/^[^\/]{2,40}\/[a-z]{2}\s+/, '').replace(/[(\[][^)\]]*[)\]]/g, ' ')
      .replace(/\+/g, ' plus ').replace(/&/g, ' e ').replace(/ and /g, ' e ');
    var p = (s.match(/[a-z0-9]+/g) || []).filter(function (x) { return DESCARTAR.indexOf(' ' + x + ' ') < 0 && !/^\d{3,4}p$/.test(x); });
    while (p.length > 1 && PRACAS.indexOf(' ' + p[p.length - 1] + ' ') >= 0) p.pop();
    var base = [p.join('')], r = [];
    if (p.length > 1 && /^(rede|canal|the)$/.test(p[0])) base.push(p.slice(1).join(''));
    base.forEach(function (t) {
      [t, /tv$/.test(t) && t.length > 4 ? t.slice(0, -2) : '', /channel$/.test(t) && t.length > 9 ? t.slice(0, -7) : '']
        .forEach(function (k) { if (k && r.indexOf(k) < 0) r.push(k); });
    });
    return r;
  }
  function hora(s) {
    var m = /^(\d{4})(\d\d)(\d\d)(\d\d)(\d\d)(\d\d)?\s*([+-])?(\d\d)?(\d\d)?/.exec(s || '');
    if (!m) return 0;
    var t = Date.UTC(+m[1], m[2] - 1, +m[3], +m[4], +m[5], +(m[6] || 0)) / 1000;
    return m[7] ? t - (m[7] === '-' ? -1 : 1) * (m[8] * 3600 + m[9] * 60) : t;
  }
  function semXml(t) {
    return t.replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, '$1').replace(/<[^>]+>/g, '').replace(/&lt;/g, '<').replace(/&gt;/g, '>')
      .replace(/&quot;/g, '"').replace(/&#39;|&apos;/g, "'").replace(/&amp;/g, '&').trim();
  }
  /* Lê o guia em fatias, para a TV não travar. Aceita XMLTV e o guia.txt do app Android. pronto({chave: [{i,f,t}]}) */
  function lerGuia(texto, agora, pronto) {
    var guia = {}, de = agora - 6 * 3600, ate = agora + 12 * 3600, m;
    if (texto.indexOf('<tv') < 0) {
      var atual = null;
      texto.split('\n').forEach(function (l) {
        if (l.charAt(0) === '@') { atual = guia['$' + l.slice(1).trim()] = []; return; }
        var c = l.split('\t');
        if (atual && c.length >= 3 && +c[1] > de) atual.push({ i: +c[0], f: +c[1], t: c.slice(2).join(' ').trim() });
      });
      return pronto(guia);
    }
    var porCanal = {}, canais = /<channel\s[^>]*?id="([^"]*)"[^>]*>([\s\S]*?)<\/channel>/g;
    while ((m = canais.exec(texto))) {
      var lista = [], nomes = m[2].match(/<display-name[^>]*>[\s\S]*?<\/display-name>/g) || [];
      porCanal['$' + m[1]] = lista;
      nomes.forEach(function (n) { candidatas(semXml(n)).forEach(function (k) { if (!guia['$' + k]) guia['$' + k] = lista; }); });
    }
    var progs = /<programme\s([^>]*)>([\s\S]*?)<\/programme>/g;
    (function fatia() {
      for (var n = 0; n < 1500; n++) {
        if (!(m = progs.exec(texto))) {
          Object.keys(porCanal).forEach(function (k) { porCanal[k].sort(function (a, b) { return a.i - b.i; }); });
          return pronto(guia);
        }
        var c = /channel="([^"]*)"/.exec(m[1]), a = /start="([^"]*)"/.exec(m[1]), z = /stop="([^"]*)"/.exec(m[1]), t = /<title[^>]*>([\s\S]*?)<\/title>/.exec(m[2]);
        if (!c || !a || !z || !t || !porCanal['$' + c[1]]) continue;
        var i = hora(a[1]), f = hora(z[1]);
        if (f > de && i < ate) porCanal['$' + c[1]].push({ i: i, f: f, t: semXml(t[1]) });
      }
      setTimeout(fatia, 0);
    })();
  }
  function agoraEDepois(guia, nome, agora) {
    var ks = candidatas(nome), l = null, i;
    for (i = 0; i < ks.length && !l; i++) l = guia['$' + ks[i]];
    for (i = 0; l && i < l.length; i++) {
      if (l[i].i <= agora && agora < l[i].f) return [l[i], l[i + 1] || null];
      if (l[i].i > agora) return [null, l[i]];
    }
    return [null, null];
  }

  function grupos(itens) {
    var mapa = {}, nomes = [];
    itens.forEach(function (it) {
      if (!mapa['$' + it.grupo]) { mapa['$' + it.grupo] = []; nomes.push(it.grupo); }
      mapa['$' + it.grupo].push(it);
    });
    nomes.sort(function (a, b) { return normalizar(a) < normalizar(b) ? -1 : 1; });
    return nomes.map(function (n) { return { titulo: n, itens: mapa['$' + n] }; });
  }
  function infantil(it) { return /infantil|kids|crianca|desenho|animac/.test(normalizar(it.grupo)); }
  function recentes(itens, limite) {
    return itens.map(function (it, i) { return { it: it, i: i }; })
      .sort(function (a, b) { return (b.it.ano || 0) - (a.it.ano || 0) || a.i - b.i; })
      .slice(0, limite).map(function (x) { return x.it; });
  }
  function buscar(itens, consulta, tipo) {
    var termos = normalizar(consulta).split(' ').filter(Boolean);
    if (!termos.length) return [];
    var achados = [];
    itens.forEach(function (it, i) {
      if (tipo && it.tipo !== tipo) return;
      if (!it.chave) it.chave = normalizar(it.nome);
      for (var k = 0; k < termos.length; k++) if (it.chave.indexOf(termos[k]) < 0) return;
      achados.push({ it: it, p: it.chave.indexOf(termos.join(' ')) === 0 ? 0 : 1, i: i });
    });
    achados.sort(function (a, b) { return a.p - b.p || a.i - b.i; });
    return achados.map(function (a) { return a.it; });
  }

  /* ---------------------------------------------------------------- Xtream */
  function base(servidor) {
    var s = String(servidor || '').trim();
    if (!s) return '';
    if (!/^https?:\/\//i.test(s)) s = 'http://' + s;
    return s.replace(/\/+$/, '');
  }
  function api(c, extra) {
    return base(c.servidor) + '/player_api.php?username=' + encodeURIComponent(c.usuario) + '&password=' + encodeURIComponent(c.senha) + (extra || '');
  }
  function midia(c, pasta, id, ext) {
    return base(c.servidor) + '/' + pasta + '/' + encodeURIComponent(c.usuario) + '/' + encodeURIComponent(c.senha) + '/' + id + '.' + ext;
  }
  function doXtream(c, tipo, categorias, lista) {
    var nomes = {};
    (Array.isArray(categorias) ? categorias : []).forEach(function (k) { nomes[k.category_id] = traduzir(k.category_name); });
    return (Array.isArray(lista) ? lista : []).filter(function (x) { return x && x.name && (x.stream_id || x.series_id); }).map(function (x) {
      var xid = x.stream_id || x.series_id, nome = String(x.name).trim();
      var ano = parseInt(x.year || String(x.releaseDate || x.release_date || '').slice(0, 4), 10) || anoDe(nome);
      var it = { id: tipo + ':x' + xid, xid: xid, tipo: tipo, nome: tipo === 'canal' ? nomeLimpo(nome) : nome,
        logo: x.stream_icon || x.cover || '', grupo: nomes[x.category_id] || 'Outros', ano: ano, sinopse: x.plot || '', fontes: [] };
      if (tipo === 'canal') it.fontes = [{ url: midia(c, 'live', xid, 'm3u8') }, { url: midia(c, 'live', xid, 'ts') }];
      if (tipo === 'filme') it.fontes = [{ url: midia(c, 'movie', xid, x.container_extension || 'mp4') }];
      return it;
    });
  }
  function episodiosXtream(c, info) {
    var eps = [], temporadas = (info && info.episodes) || {};
    Object.keys(temporadas).forEach(function (t) {
      (temporadas[t] || []).forEach(function (e, i) {
        eps.push({ t: +(e.season || t) || 1, n: +e.episode_num || i + 1, nome: e.title || 'Episódio ' + (i + 1),
          fontes: [{ url: midia(c, 'series', e.id, e.container_extension || 'mp4') }] });
      });
    });
    return eps.sort(function (a, b) { return a.t - b.t || a.n - b.n; });
  }
  function tempo(s) {
    s = Math.max(0, Math.floor(s || 0));
    function d(n) { return (n < 10 ? '0' : '') + n; }
    var h = Math.floor(s / 3600);
    return (h ? h + ':' : '') + d(Math.floor(s / 60) % 60) + ':' + d(s % 60);
  }

  var L = { normalizar: normalizar, nomeLimpo: nomeLimpo, semAno: semAno, mestre: mestre, utilizavel: utilizavel, lerM3u: lerM3u,
    montar: montar, grupos: grupos, infantil: infantil, recentes: recentes, buscar: buscar, base: base, api: api,
    doXtream: doXtream, episodiosXtream: episodiosXtream, tempo: tempo,
    guiaDaLista: guiaDaLista, naVersao: naVersao, temDuas: temDuas, adulto: adulto, letraDe: letraDe, alfabetica: alfabetica,
    lerGuia: lerGuia, agoraEDepois: agoraEDepois };
  if (typeof module !== 'undefined' && module.exports) module.exports = L; else raiz.L = L;
})(this);
