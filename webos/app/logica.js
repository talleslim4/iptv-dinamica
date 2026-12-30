/* Regras sem tela: leitura da lista, agrupamento e Xtream. Escrito em ES5 (webOS 3 = Chrome 38). */
(function (raiz) {
  'use strict';
  var QUALIDADE = /\b(2160p|1080p|720p|576p|480p|360p|4k|uhd|fhd|hd|sd)\b/i;
  var QUALIDADE_NO_NOME = /\b(fhd|uhd|4k|8k|hd|sd|h\.?265|h\.?264|hevc|avc|1080[pi]?|720[pi]?|576[pi]?|480[pi]?|360[pi]?|240[pi]?)\b/ig;
  var EPISODIO = /^(.*?)[\s._-]*\bS(\d{1,2})\s*[\s._-]?E(\d{1,4})\b/i;
  var LIMITE_FONTES = 24;
  var TETO_FRACAS = 6;      // listas com muitos espelhos mortos contribuem com no máximo 6 fontes por canal
  var ESTADOS = /^(ac|al|ap|am|ba|ce|df|es|go|ma|mt|ms|mg|pa|pb|pr|pe|pi|rj|rn|rs|ro|rr|sc|sp|se|to)$/;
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
  /* Tira "(Brasil)", "(Opção 1)", "(720p)" do nome, mas preserva "(RJ)", "(SP)" etc., que diferenciam os regionais. */
  function removerGrupos(texto) {
    return String(texto).replace(/[\[(]([^)\]]*)[\])]/g, function (t, dentro) {
      var sem = String(dentro).replace(QUALIDADE_NO_NOME, ' ').replace(/\s+/g, ' ').trim().toLowerCase();
      return ESTADOS.test(sem) ? ' (' + sem.toUpperCase() + ') ' : ' ';
    });
  }
  function nomeLimpo(nome) {
    var s = String(nome || '').replace(/[\[(]\s*(not 24\/7|geo-blocked)\s*[\])]/ig, '');
    s = removerGrupos(s).replace(QUALIDADE_NO_NOME, '').replace(/[\[(]\s*[\])]/g, '')
      .replace(/[¹²³⁰-⁹]/g, ' ').replace(/\s{2,}/g, ' ').trim();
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
    if (/4k|uhd|2160/.test(q)) return 2160;
    if (/fhd|full ?hd|1080/.test(q)) return 1080;
    if (/hd|720/.test(q)) return 720;
    if (/sd|576|480|360/.test(q)) return 480;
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
          qualidade: q ? q[1] : '', cabecalho: false, referer: '', ua: '' };
      } else if (/^#EXTVLCOPT:http-(referrer|referer|user-agent)=/i.test(l)) {
        if (at) {
          var posIgual = l.indexOf('='), chaveOpt = l.slice(11, posIgual).toLowerCase(), valorOpt = l.slice(posIgual + 1).trim();
          if (chaveOpt === 'user-agent') at.ua = valorOpt; else at.referer = valorOpt;
          at.cabecalho = true;
        }
      } else if (l.charAt(0) === '#') {
        if (at && l.indexOf('#EXTGRP:') === 0 && !at.grupo) at.grupo = l.slice(8).trim();
      } else {
        if (at && utilizavel(l)) {
          var urlLimpa = l, barraPipe = l.indexOf('|');
          if (barraPipe >= 0) {
            urlLimpa = l.slice(0, barraPipe).trim();
            var extraPipe = l.slice(barraPipe + 1);
            extraPipe.split('&').forEach(function (par) {
              var p2 = par.indexOf('=');
              if (p2 > 0) {
                var k2 = par.slice(0, p2).trim().toLowerCase(), v2 = par.slice(p2 + 1).trim();
                if (k2 === 'referer' || k2 === 'referrer') { at.referer = v2; at.cabecalho = true; }
                else if (k2 === 'user-agent' || k2 === 'user_agent') { at.ua = v2; at.cabecalho = true; }
              }
            });
          }
          at.url = mestre(urlLimpa); saida.push(at);
        }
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

  /* Entradas da lista -> itens; o mesmo nome vira um item só, com várias fontes.
     tipoForcado = 'canal' nas listas ao vivo: tudo ali é canal, mesmo com nome ou link de filme. */
  function montar(entradas, tipoForcado) {
    var itens = [], porId = {};
    entradas.forEach(function (e) {
      var tipo = tipoForcado || tipoDe(e), nome = e.nome, ep = null, ver = '';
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
      var fonte = { url: e.url, qualidade: e.qualidade || '', cabecalho: !!e.cabecalho, versao: ver,
        referer: e.referer || '', ua: e.ua || e.userAgent || '' }, alvo = it;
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
  /* Memória de quais servidores abrem rápido os filmes/séries nesta TV (guardada no aparelho).
     Cada servidor guarda: ok = quantas vezes abriu, ms = média até começar, falhas = vezes que não abriu. */
  /* Link da API do Saimo novo: e a fonte principal e nao pode ser empurrada para o fim
     pelo historico de falhas de outros servidores (nem por um erro antigo do proprio host). */
  function ehApiSaimo(url) { return /^https?:\/\/saimo-tv\.com\.br\/api\/stream/i.test(String(url || '')); }
  function hostDe(url) {
    var m = /^[a-z]+:\/\/([^\/]+)/i.exec(url || '');
    return m ? m[1].toLowerCase().replace(/:(80|443)$/, '') : '';
  }
  function anotarFonte(hist, url, ok, ms) {
    hist = hist || {};
    var h = hostDe(url); if (!h) return hist;
    var t = hist[h] || { ok: 0, falhas: 0, ms: 0, em: 0 };
    if (ok) {
      var n = t.ok || 0;
      t.ms = Math.round(((t.ms || 0) * n + (ms || 0)) / (n + 1));
      t.ok = n + 1;
    } else t.falhas = (t.falhas || 0) + 1;
    t.em = Date.now();
    hist[h] = t;
    var hs = Object.keys(hist);
    if (hs.length > 100) {
      hs.sort(function (a, b) { return (hist[a].em || 0) - (hist[b].em || 0); });
      for (var i = 0; i < hs.length - 100; i++) delete hist[hs[i]];
    }
    return hist;
  }
  /* Ordem para tentar as fontes de um filme/série: primeiro os servidores que já abriram nesta TV
     (os mais rápidos primeiro; falhas recentes pesam no tempo, mas não derrubam um bom servidor para
     trás dos desconhecidos), depois os ainda desconhecidos (na ordem original) e, por último, os que só
     falharam. Registro com mais de 30 dias é ignorado; falhas com mais de 7 dias pesam pela metade. */
  function ordenarFontes(fontes, hist, agora) {
    hist = hist || {}; agora = agora || Date.now();
    function peso(f) {
      var t = hist[hostDe(f.url)];
      if (!t || agora - (t.em || 0) > 30 * 86400000) return [1, 0];
      var ok = t.ok || 0, falhas = t.falhas || 0;
      if (ok > 0) {
        var castigo = (agora - (t.em || 0) > 7 * 86400000 ? Math.ceil(falhas / 2) : falhas) * 3000;
        return [0, (t.ms || 0) + castigo];
      }
      return [2, -falhas];
    }
    return (fontes || []).map(function (f, i) { return { f: f, i: i, p: peso(f) }; })
      .sort(function (a, b) {
        var apiA = ehApiSaimo(a.f.url) ? 0 : 1, apiB = ehApiSaimo(b.f.url) ? 0 : 1;
        return (apiA - apiB) || a.p[0] - b.p[0] || a.p[1] - b.p[1] || a.i - b.i;
      })
      .map(function (x) { return x.f; });
  }
  function adulto(it) { return /\b(adultos?|xxx|porno?|erotic[oa]?)\b|\+ ?18|18 ?\+/.test(normalizar(it.grupo + ' ' + it.nome)); }
  function letraDe(it) { var c = normalizar(it.nome).charAt(0).toUpperCase(); return /[A-Z]/.test(c) ? c : '#'; }
  function alfabetica(itens) {
    return itens.map(function (it) { return { it: it, c: normalizar(it.nome) }; })
      .sort(function (a, b) { return a.c < b.c ? -1 : a.c > b.c ? 1 : 0; }).map(function (x) { return x.it; });
  }
  /* Ordem das seções Filmes e Séries: 'az' (padrão), 'novos' (ano maior primeiro) ou 'antigos' (ano menor primeiro).
     Quem não tem ano fica no fim nas ordens por ano; empate desempata por nome. */
  function ordenarCatalogo(itens, ordem) {
    if (ordem !== 'novos' && ordem !== 'antigos') return alfabetica(itens || []);
    var sinal = ordem === 'novos' ? -1 : 1;
    return (itens || []).map(function (it) { return { it: it, c: normalizar(it.nome), a: it.ano || anoDe(it.nome) || 0 }; })
      .sort(function (x, y) {
        if (x.a && y.a && x.a !== y.a) return (x.a - y.a) * sinal;
        if (!x.a !== !y.a) return x.a ? -1 : 1;
        return x.c < y.c ? -1 : x.c > y.c ? 1 : 0;
      }).map(function (x) { return x.it; });
  }

  /* ---------------------------------------------------------------- sinopses (mesma conta do app Android / gerar_sinopses.py) */
  /* String.hashCode() do Java: soma h = 31*h + código da letra, com inteiro de 32 bits. */
  function hashJava(texto) {
    var s = String(texto || ''), h = 0;
    for (var i = 0; i < s.length; i++) h = (31 * h + s.charCodeAt(i)) | 0;
    return h;
  }
  /* Arquivo de sinopses do título: dois dígitos hexadecimais do hash do título sem o ano. */
  function arquivoSinopse(nome) { return ('0' + (hashJava(semAno(nome)) & 0xff).toString(16)).slice(-2); }
  /* Lê o arquivo de sinopses (linhas "tipo<TAB>título<TAB>texto"): procura primeiro o título com ano; depois sem ano. */
  function lerSinopses(texto, tipo, nome) {
    var prefixo = (tipo === 'serie' ? 's' : 'f') + '\t', completo = String(nome || ''), titulo = semAno(completo);
    var chave = prefixo + completo, chaveSem = prefixo + titulo, exata = null, semAnoAchada = null;
    String(texto || '').replace(/^\uFEFF/, '').split(/\r?\n/).forEach(function (linha) {
      if (linha.indexOf(chave + '\t') === 0) exata = linha.slice(chave.length + 1).trim();
      else if (linha.indexOf(chaveSem + '\t') === 0) semAnoAchada = linha.slice(chaveSem.length + 1).trim();
    });
    return exata != null ? exata : semAnoAchada != null ? semAnoAchada : '';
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

  /* ---------------------------------------------------------------- catálogo em pedaços (filmes e séries) */
  /* Formato gerado por gerar_filmes.py no ramo "filmes" do GitHub. Colunas separadas por TAB.
     Filme: tipo "f", título, capa, links dublados (separados por espaço), links legendados, vazio[, selo FHD/HD].
     Série: tipo "s", título, capa, letra do arquivo de episódios, parte, ano.
     linhas.txt: fileira, tipo, título, capa, a, b, c[, selo]; a 1ª linha é o horário (epoch) e é ignorada. */
  function anoDaSerie(valor, titulo) { return parseInt(valor, 10) || anoDe(titulo); }
  function capaCatalogo(capa) { return String(capa || '').trim().replace('/w185/', '/w342/'); }   // capa maior para tela grande
  function itemDeFilme(titulo, capa, dub, leg) {
    titulo = String(titulo || '').trim();
    if (!titulo) return null;
    var fontes = [];
    function juntarUrls(texto, ver) {
      String(texto || '').split(/\s+/).forEach(function (u) {
        u = u.trim();
        if (!u || !utilizavel(u)) return;
        if (fontes.some(function (f) { return f.url === u && f.versao === ver; })) return;
        fontes.push({ url: u, qualidade: '', cabecalho: false, versao: ver });
      });
    }
    juntarUrls(dub, 'dub'); juntarUrls(leg, 'leg');
    if (!fontes.length) return null;               // filme sem link que a TV consiga abrir
    return { id: 'filme:' + (normalizar(titulo) || titulo), tipo: 'filme', nome: titulo, logo: capaCatalogo(capa),
      grupo: 'Filme', ano: anoDe(titulo), fontes: fontes };
  }
  function itemDeSerie(titulo, capa, letra, parte, ano) {
    titulo = String(titulo || '').trim();
    if (!titulo) return null;
    return { id: 'serie:' + (normalizar(titulo) || titulo), tipo: 'serie', nome: titulo, logo: capaCatalogo(capa),
      grupo: 'Série', ano: anoDaSerie(ano, titulo), fontes: [],
      catalogoLetra: String(letra || '').trim() || '0', catalogoParte: String(parte || '').trim() || '0' };
  }
  function lerLinhas(texto) {
    var fileiras = [], porFileira = {}, itens = [], unicos = {};
    String(texto || '').replace(/^\uFEFF/, '').split(/\r?\n/).forEach(function (linha) {
      if (!linha) return;
      var c = linha.split('\t');
      if (c.length < 6) return;                     // epoch e linhas quebradas ficam de fora
      var fileira = c[0].trim(), tipo = c[1].trim(), it = null;
      if (tipo === 'f') it = itemDeFilme(c[2], c[3], c[4], c[5]);
      else if (tipo === 's') it = itemDeSerie(c[2], c[3], c[4], c[5], c[6]);
      if (!it || !fileira) return;
      // O mesmo título pode estar em "Em alta" e em "Populares": o item é um só, mas aparece nas duas fileiras.
      if (unicos['$' + it.id]) it = unicos['$' + it.id];
      else { unicos['$' + it.id] = it; itens.push(it); }
      var f = porFileira['$' + fileira];
      if (!f) { f = porFileira['$' + fileira] = { titulo: fileira, itens: [] }; fileiras.push(f); }
      if (f.itens.indexOf(it) < 0) f.itens.push(it);
    });
    return { fileiras: fileiras, itens: itens };
  }
  function lerCatalogo(texto) {
    var itens = [], vistos = {};
    String(texto || '').replace(/^\uFEFF/, '').split(/\r?\n/).forEach(function (linha) {
      if (!linha) return;
      var c = linha.split('\t');
      if (c.length < 6) return;
      var tipo = c[0].trim(), it = null;
      if (tipo === 'f') it = itemDeFilme(c[1], c[2], c[3], c[4]);
      else if (tipo === 's') it = itemDeSerie(c[1], c[2], c[3], c[4], c[5]);
      if (!it || vistos['$' + it.id]) return;
      vistos['$' + it.id] = true; itens.push(it);
    });
    return itens;
  }
  /* indice.txt: "base: N endereço/" — os códigos "N:id" dos episódios apontam para esses servidores. */
  function lerBases(texto) {
    var bases = {};
    String(texto || '').split(/\r?\n/).forEach(function (linha) {
      if (linha.indexOf('base:') !== 0) return;
      var p = linha.slice(5).trim().split(/\s+/);
      if (p.length >= 2 && p[1].indexOf('desativado.invalid') < 0) bases[p[0]] = p[1];
    });
    return bases;
  }
  /* Links do episódio: códigos primeiro (servidores sem limite), depois os diretos. */
  function resolverLinks(valor, bases) {
    // Mantem a ordem do arquivo: a API do Saimo (link direto) vem primeiro; os codigos
    // continuam na ordem em que o espelho mandou, sem empurrar os diretos para o fim.
    var saida = [];
    function juntar(url) { if (url && saida.indexOf(url) < 0) saida.push(url); }
    String(valor || '').split(',').forEach(function (parte) {
      var p = parte.trim();
      if (!p) return;
      if (/^https?:\/\//i.test(p)) { juntar(p); return; }
      var dois = p.indexOf(':');
      if (dois <= 0) return;
      var base = bases ? bases[p.slice(0, dois)] : null, id = p.slice(dois + 1);
      if (!base || !id) return;
      if (id.slice(id.lastIndexOf('/') + 1).indexOf('.') < 0) id += '.mp4';
      juntar(base + id);
    });
    return saida;
  }
  /* series-LETRA-PARTE.txt: blocos "@Título[TAB ano]" e linhas "temporada TAB episódio TAB dub|leg TAB links". */
  function chaveTitulo(s) { return normalizar(s).replace(/[^a-z0-9]+/g, ' ').trim(); }
  function lerEpisodios(texto, titulo, bases) {
    var eps = [], porChave = {}, alvo = String(titulo || '').trim(), alvoN = chaveTitulo(alvo);
    var linhas = String(texto || '').replace(/^\uFEFF/, '').split(/\r?\n/), blocos = [], atual = null, i, j;
    for (i = 0; i < linhas.length; i++) {
      var linha = linhas[i];
      if (linha.charAt(0) === '@') {
        var nome = linha.slice(1), tab = nome.indexOf('\t');
        if (tab >= 0) nome = nome.slice(0, tab);
        atual = { nome: nome.trim(), linhas: [] }; blocos.push(atual);
      } else if (atual && linha) atual.linhas.push(linha);
    }
    // O título do catálogo e o do bloco às vezes diferem em acento, maiúscula ou pontuação.
    var bloco = null;
    for (i = 0; i < blocos.length && !bloco; i++) if (blocos[i].nome === alvo) bloco = blocos[i];
    for (i = 0; i < blocos.length && !bloco && alvoN; i++) if (chaveTitulo(blocos[i].nome) === alvoN) bloco = blocos[i];
    if (!bloco) return eps;
    for (j = 0; j < bloco.linhas.length; j++) {
      var c = bloco.linhas[j].split('\t');
      if (c.length < 4) continue;
      var t = parseInt(c[0], 10), n = parseInt(c[1], 10);
      if (!(t > 0) || !(n > 0)) continue;
      var ver = c[2].trim().toLowerCase();
      if (ver !== 'dub' && ver !== 'leg') continue;
      var chave = t + 'x' + n, ep = porChave['$' + chave];
      if (!ep) { ep = porChave['$' + chave] = { t: t, n: n, nome: 'Episódio ' + n, fontes: [] }; eps.push(ep); }
      resolverLinks(c[3], bases).forEach(function (url) {
        if (ep.fontes.some(function (f) { return f.url === url && f.versao === ver; })) return;
        ep.fontes.push({ url: url, qualidade: '', cabecalho: false, versao: ver });
      });
    }
    eps.sort(function (a, b) { return a.t - b.t || a.n - b.n; });
    return eps;
  }

  /* ---------------------------------------------------------------- canais ao vivo (mesmas fontes do app Android) */
  /* catalogo.txt do Saimo e do GitHub: um bloco por "canal:", com categoria, logo, fonte, qualidade, referer e agente.
     referer/agente valem para a fonte logo acima; se vierem antes de qualquer fonte, valem para o canal todo.
     Vira o mesmo formato de entrada do lerM3u, e o montar(..., 'canal') junta os espelhos pelo nome do canal. */
  function lerCatalogoCanais(texto) {
    var saida = [], nome = null, logo = '', grupo = '', refCanal = '', agCanal = '', fonte = null;
    function fecharFonte() {
      if (!fonte) return;
      var u = String(fonte.url || '').trim();
      if (nome && u && utilizavel(u)) {
        var ref = fonte.temRef ? fonte.ref : refCanal, ag = fonte.temAg ? fonte.ag : agCanal;
        saida.push({ nome: nome, logo: logo, grupo: grupo, qualidade: fonte.qualidade, cabecalho: !!(ref || ag),
          referer: ref || '', ua: ag || '', url: mestre(u) });
      }
      fonte = null;
    }
    String(texto || '').replace(/^\uFEFF/, '').split(/\r?\n/).forEach(function (bruta) {
      var linha = bruta.trim();
      if (!linha || linha.charAt(0) === '#') return;
      var p = linha.indexOf(':');
      if (p <= 0) return;
      var chave = linha.slice(0, p).trim().toLowerCase(), valor = linha.slice(p + 1).trim();
      if (chave === 'canal') {
        fecharFonte(); nome = valor; logo = ''; grupo = ''; refCanal = ''; agCanal = ''; fonte = null;
      } else if (chave === 'categoria') { grupo = valor; }
      else if (chave === 'logo') { logo = valor; }
      else if (chave === 'fonte') { fecharFonte(); fonte = { url: valor, qualidade: '', ref: '', ag: '', temRef: false, temAg: false }; }
      else if (chave === 'qualidade') { if (fonte) fonte.qualidade = valor; }
      else if (chave === 'referer' || chave === 'referrer') { if (fonte) { fonte.ref = valor; fonte.temRef = true; } else { refCanal = valor; } }
      else if (chave === 'agente' || chave === 'user-agent') { if (fonte) { fonte.ag = valor; fonte.temAg = true; } else { agCanal = valor; } }
    });
    fecharFonte();
    return saida;
  }
  /* Lê uma fonte de canais ao vivo (catalogo.txt ou M3U). Lista pouco confiável entra com no máximo 6 fontes por canal,
     para não gastar as 24 vagas do canal com espelhos que nunca abrem. */
  function lerEntradasCanais(texto, ehCatalogo, confiavel) {
    var entradas = ehCatalogo ? lerCatalogoCanais(texto) : lerM3u(texto);
    if (confiavel) return entradas;
    var contagem = {}, saida = [];
    entradas.forEach(function (e) {
      var k = normalizar(nomeLimpo(e.nome));
      if (!k) return;
      if ((contagem['$' + k] || 0) >= TETO_FRACAS) return;
      contagem['$' + k] = (contagem['$' + k] || 0) + 1;
      saida.push(e);
    });
    return saida;
  }
  /* extras.txt (ramo "listas" do iptv-dinamica), no mesmo formato que o Extras.java do Android lê:
       =chave1 chave2 ...   +url<TAB>origem<TAB>confiança   -> reservas de um canal nosso
       *nome<TAB>logo<TAB>categoria  +url<TAB>origem<TAB>confiança -> canal "Descoberto" (confiança >= 80)
     Anexa até 6 reservas novas no fim das fontes de cada canal (a nossa continua sendo a primeira) e
     acrescenta os Descobertos que ainda não existem. Modifica e devolve a lista de canais. */
  function aplicarExtras(itens, texto) {
    var MAX_EXTRA = 6, CONF_MINIMA = 80, blocos = [], atual = null;
    String(texto || '').replace(/^\uFEFF/, '').split(/\r?\n/).forEach(function (linha) {
      if (!linha || linha.charAt(0) === '#') return;
      var t = linha.charAt(0);
      if (t === '=') {
        atual = { chaves: linha.slice(1).trim().split(/\s+/).filter(Boolean), nome: '', logo: '', fontes: [], conf: 0 };
        blocos.push(atual);
      } else if (t === '*') {
        var c = linha.slice(1).split('\t');
        atual = { chaves: [], nome: (c[0] || '').trim(), logo: (c[1] || '').trim(), fontes: [], conf: 0 };
        blocos.push(atual);
      } else if (t === '+' && atual) {
        var d = linha.slice(1).split('\t'), u = (d[0] || '').trim();
        if (!u || !utilizavel(u)) return;
        atual.fontes.push(mestre(u));
        var conf = parseInt((d[2] || '').trim(), 10) || 0;
        if (conf > atual.conf) atual.conf = conf;
      }
    });
    var porChave = {}, nossas = {};
    itens.forEach(function (it) {
      candidatas(it.nome).forEach(function (k) {
        nossas['$' + k] = true;
        if (!porChave['$' + k]) porChave['$' + k] = it;
      });
    });
    function anexar(alvo, novas) {
      var somadas = 0;
      novas.forEach(function (u) {
        if (somadas >= MAX_EXTRA) return;
        if (alvo.fontes.some(function (f) { return f.url === u; })) return;
        alvo.fontes.push({ url: u, qualidade: '', cabecalho: false, versao: '', referer: '', ua: '' });
        somadas++;
      });
      return somadas > 0;
    }
    var descobertos = [];
    blocos.forEach(function (b) {
      if (b.chaves.length) {
        var alvo = null;
        for (var i = 0; i < b.chaves.length && !alvo; i++) alvo = porChave['$' + b.chaves[i]] || null;
        if (alvo) anexar(alvo, b.fontes);
      } else if (b.conf >= CONF_MINIMA && b.fontes.length && b.nome) {
        var repetido = candidatas(b.nome).some(function (k) { return nossas['$' + k]; });
        if (repetido) return;
        b.fontes.slice(0, MAX_EXTRA).forEach(function (u) {
          descobertos.push({ nome: b.nome, logo: b.logo, grupo: 'Descobertos', qualidade: '', cabecalho: false, url: u });
        });
      }
    });
    montar(descobertos, 'canal').forEach(function (it) {
      var ja = null;
      for (var i = 0; i < itens.length && !ja; i++) if (itens[i].id === it.id) ja = itens[i];
      if (ja) anexar(ja, it.fontes.map(function (f) { return f.url; }));
      else itens.push(it);
    });
    return itens;
  }

  var L = { normalizar: normalizar, nomeLimpo: nomeLimpo, semAno: semAno, mestre: mestre, utilizavel: utilizavel, lerM3u: lerM3u,
    montar: montar, grupos: grupos, infantil: infantil, recentes: recentes, buscar: buscar, base: base, api: api,
    doXtream: doXtream, episodiosXtream: episodiosXtream, tempo: tempo,
    guiaDaLista: guiaDaLista, naVersao: naVersao, temDuas: temDuas, adulto: adulto, letraDe: letraDe, alfabetica: alfabetica,
    hostDe: hostDe, anotarFonte: anotarFonte, ordenarFontes: ordenarFontes,
    ordenarCatalogo: ordenarCatalogo, hashJava: hashJava, arquivoSinopse: arquivoSinopse, lerSinopses: lerSinopses,
    lerGuia: lerGuia, agoraEDepois: agoraEDepois,
    lerLinhas: lerLinhas, lerCatalogo: lerCatalogo, lerBases: lerBases, lerEpisodios: lerEpisodios, resolverLinks: resolverLinks,
    candidatas: candidatas, lerCatalogoCanais: lerCatalogoCanais, lerEntradasCanais: lerEntradasCanais, aplicarExtras: aplicarExtras };
  if (typeof module !== 'undefined' && module.exports) module.exports = L; else raiz.L = L;
})(this);
