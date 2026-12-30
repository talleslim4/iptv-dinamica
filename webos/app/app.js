/* Minha TV para LG (webOS) e Samsung (Tizen): telas, foco do controle remoto e player. ES5 de propósito (webOS 3 = Chrome 38). */
(function () {
  'use strict';
  var POR_FILEIRA = 16;
  var T = { ESQ: 37, CIMA: 38, DIR: 39, BAIXO: 40, OK: 13, VOLTAR: 461, CHMAIS: 33, CHMENOS: 34,
    PLAY: 415, PAUSA: 19, PARAR: 413, RECUAR: 412, AVANCAR: 417 };
  /* Códigos da Samsung -> os da LG, que o app usa. 65376/65385: Pronto e Cancelar do teclado na tela. */
  var SAMSUNG = { 10009: T.VOLTAR, 427: T.CHMAIS, 428: T.CHMENOS, 65376: T.OK, 65385: T.VOLTAR };
  var PLAY_PAUSA = 10252;
  if (window.tizen && tizen.tvinputdevice) {
    // A Samsung só entrega estas teclas depois de registradas.
    ['MediaPlay', 'MediaPause', 'MediaPlayPause', 'MediaStop', 'MediaRewind', 'MediaFastForward', 'ChannelUp', 'ChannelDown'].forEach(function (t) {
      try { tizen.tvinputdevice.registerKey(t); } catch (e) { /* controle sem essa tecla */ }
    });
  }

  /* ------------------------------------------------------------ utilidades */
  function $(id) { return document.getElementById(id); }
  function el(tag, classe, texto) {
    var e = document.createElement(tag);
    if (classe) e.className = classe;
    if (texto != null) e.textContent = texto;
    return e;
  }
  function por(pai) { for (var i = 1; i < arguments.length; i++) pai.appendChild(arguments[i]); return pai; }
  function limpar(e) { while (e.firstChild) e.removeChild(e.firstChild); }
  function mostrar(e, sim) { e.classList[sim ? 'remove' : 'add']('oculto'); }
function temAvplay() { try { return !!(window.tizen && window.webapis && window.webapis.avplay); } catch (e) { return false; } }
function marcarAvplay(ativo) { try { document.documentElement.classList[ativo ? 'add' : 'remove']('avplay-ativo'); } catch (e) {} }
  function icone(n) {
    var s = document.createElement('span');
    s.innerHTML = '<svg viewBox="0 0 24 24"><path d="' + window.ICONES[n] + '"/></svg>';
    return s.firstChild;
  }
  function fundo(e, url) {
    e.style.backgroundImage = /^https?:\/\//i.test(url || '') ? 'url("' + url.replace(/["\\\n\r]/g, encodeURIComponent) + '")' : '';
  }
  function ler(chave, padrao) {
    try { var v = JSON.parse(localStorage.getItem(chave)); return v == null ? padrao : v; } catch (e) { return padrao; }
  }
  function gravar(chave, v) { try { localStorage.setItem(chave, JSON.stringify(v)); } catch (e) { /* cheio */ } }
  var tLoaderFim = null;
  function fimCarregando() {
    var x = document.getElementById('carregando');
    if (!x || (' ' + x.className + ' ').indexOf(' some ') >= 0) return;
    x.className += ' some';
    clearTimeout(tLoaderFim);
    tLoaderFim = setTimeout(function () { if (x && x.parentNode) x.parentNode.removeChild(x); }, 420);
  }
  function baixar(url, ok, falha, ms) {
    // Listas/episodios do nosso repositorio sempre frescos (o CDN do GitHub guarda ~5 min).
    if (/^https?:\/\/(raw\.githubusercontent\.com\/talleslim4\/iptv-dinamica|talleslim4\.github\.io\/iptv-dinamica)\//i.test(url)) {
      url += (url.indexOf('?') >= 0 ? '&' : '?') + 'v=' + Date.now();
    }
    var x = new XMLHttpRequest();
    x.open('GET', url, true);
    x.timeout = ms || 45000;
    x.onload = function () { if (x.status === 200 || (x.status === 0 && x.responseText)) ok(x.responseText); else falha('o servidor respondeu ' + x.status); };
    x.onerror = function () { falha('sem resposta do endereço'); };
    x.ontimeout = function () { falha('demorou demais'); };
    x.send();
  }
  function baixarJson(url, ok, falha) {
    baixar(url, function (t) { var j; try { j = JSON.parse(t); } catch (e) { return falha('resposta inesperada do servidor'); } ok(j); }, falha);
  }
  var tAviso;
  function avisar(texto, ms) {
    clearTimeout(tAviso);
    $('aviso').textContent = texto || '';
    mostrar($('aviso'), !!texto);
    if (texto && ms !== 0) tAviso = setTimeout(function () { mostrar($('aviso'), false); }, ms || 2500);
  }

  /* ------------------------------------------------------------ dados */
  var itens = [], porId = {}, carregando = false, erroLista = '', canaisErro = '';
  var config = ler('config', null) || (window.CATALOGO_PADRAO ? { tipo: 'catalogo', base: window.CATALOGO_PADRAO }
    : (window.LISTA_PADRAO ? { tipo: 'm3u', url: window.LISTA_PADRAO } : { tipo: 'teste' }));
  var catalogo = null;        // config.tipo === 'catalogo': { base, fileiras, letras: {f: {}, s: {}}, home, canais }
  var favoritos = ler('favoritos', []);
  var continuar = ler('continuar', []);       // [{id, ep, nome, logo, pos, dur}] mais recente primeiro
  var lembretes = ler('lembretes', {});       // id -> resumo do item (Minha lista/Continuar sem baixar o catálogo inteiro)
  var basesSeries = ler('basesSeries', null) || { em: 0, urls: [] };

  var fonteBoa = ler('fonteBoa', {});         // canal -> endereço da última fonte que tocou
  var versao = ler('versao', 'dub');
  var semAdulto = ler('semAdulto', true);
  var todosItens = [], guia = {}, tGuia;

  function agora() { return Date.now() / 1000; }
  function ehCatalogo() { return !!config && config.tipo === 'catalogo'; }

  /* No catálogo em pedaços nem todo título está na memória: guarda um resumo dos favoritos e de "Continuar assistindo". */
  function resumo(it) {
    var r = { id: it.id, tipo: it.tipo, nome: it.nome, logo: it.logo, grupo: it.grupo, ano: it.ano, fontes: it.fontes || [] };
    if (it.catalogoLetra != null) { r.catalogoLetra = it.catalogoLetra; r.catalogoParte = it.catalogoParte; }
    if (it.sinopse) r.sinopse = it.sinopse;
    if (it.xid) r.xid = it.xid;
    return r;
  }
  function lembrar(it) {
    if (!ehCatalogo() || !it || !it.id) return;
    lembretes['$' + it.id] = resumo(it);
    var chaves = Object.keys(lembretes);
    if (chaves.length > 120) {
      var uteis = {}, ids = favoritos.concat(continuar.map(function (c) { return c.id; }));
      chaves.forEach(function (k) { if (ids.indexOf(k.slice(1)) >= 0) uteis[k] = lembretes[k]; });
      uteis['$' + it.id] = resumo(it);
      lembretes = uteis;
    }
    gravar('lembretes', lembretes);
  }
  function lembreteDe(id) { return lembretes['$' + id] || null; }
  function itemDeId(id) { return porId['$' + id] || (ehCatalogo() ? lembreteDe(id) : null); }
  function semAdultos(lista) { return semAdulto ? lista.filter(function (i) { return !L.adulto(i); }) : lista; }

  /* Catálogo: baixa só o arquivo da letra pedida (cat-f-A.txt, cat-s-A.txt...) e junta ao que já está na memória. */
  var LETRAS_CAT = '0ABCDEFGHIJKLMNOPQRSTUVWXYZ'.split('');
  function letraDoTitulo(txt) { var c = L.normalizar(txt).charAt(0).toUpperCase(); return /^[A-Z]$/.test(c) ? c : '0'; }
  function acrescentar(novos) {
    var entrou = false;
    (novos || []).forEach(function (it) {
      if (!it || porId['$' + it.id] || (semAdulto && L.adulto(it))) return;
      itens.push(it); porId['$' + it.id] = it;
      if (!todosItens.some(function (x) { return x.id === it.id; })) todosItens.push(it);
      entrou = true;
    });
    return entrou;
  }
  function carregarLetra(tipo, letra, ok, falha) {
    if (!catalogo) { if (falha) falha('catálogo não carregado'); return; }
    var reg = catalogo.letras[tipo === 'filme' ? 'f' : 's'], atual = reg['$' + letra];
    if (atual && atual.estado === 'erro') { delete reg['$' + letra]; atual = null; }
    if (atual) {
      if (atual.estado === 'ok') { if (ok) ok(semAdultos(atual.itens)); }
      else atual.espera.push({ ok: ok, falha: falha });
      return;
    }
    atual = reg['$' + letra] = { estado: 'carregando', itens: [], espera: [{ ok: ok, falha: falha }] };
    baixar(catalogo.base + '/' + (tipo === 'filme' ? 'cat-f-' : 'cat-s-') + letra + '.txt', function (t) {
      var novos = L.lerCatalogo(t);
      if (!novos.length) {
        atual.estado = 'erro'; atual.erro = 'nenhum título encontrado';
        atual.espera.forEach(function (w) { if (w.falha) w.falha(atual.erro); });
      } else {
        atual.estado = 'ok'; atual.itens = novos; acrescentar(novos);
        atual.espera.forEach(function (w) { if (w.ok) w.ok(semAdultos(novos)); });
      }
      atual.espera = [];
    }, function (m) {
      atual.estado = 'erro'; atual.erro = m;
      atual.espera.forEach(function (w) { if (w.falha) w.falha(m); });
      atual.espera = [];
    });
  }

  /* Episódios das séries: indice.txt (servidores dos códigos "N:id") + series-LETRA-PARTE.txt no site de filmes. */
  var indiceSeries = { em: 0, bases: null, pedindo: [] }, atualizandoBases = false;
  function urlsDosEpisodios() {
    var urls = [];
    ((basesSeries && basesSeries.urls) || []).concat(window.SERIES_BASES || []).forEach(function (u) {
      u = L.base(u); if (u && urls.indexOf(u) < 0) urls.push(u);
    });
    return urls;
  }
  function atualizarBasesSeries() {
    if (atualizandoBases || (basesSeries.em && Date.now() - basesSeries.em < 7200000 && basesSeries.urls.length)) return;
    atualizandoBases = true;
    baixarJson('https://talleslim4.github.io/iptv-dinamica/fontes.json', function (j) {
      atualizandoBases = false;
      var urls = [];
      ((j && j.filmes) || []).concat(window.SERIES_BASES || []).forEach(function (u) { u = L.base(u); if (u && urls.indexOf(u) < 0) urls.push(u); });
      if (urls.length) { basesSeries = { em: Date.now(), urls: urls }; gravar('basesSeries', basesSeries); }
    }, function () { atualizandoBases = false; });
  }
  function basesDosLinks(ok) {
    if (indiceSeries.bases && Date.now() - indiceSeries.em < 7200000) return ok(indiceSeries.bases);
    indiceSeries.pedindo.push(ok);
    if (indiceSeries.pedindo.length > 1) return;
    var fila = urlsDosEpisodios();
    (function tentar() {
      if (!fila.length) return entregar(indiceSeries.bases || {});
      baixar(fila.shift() + '/indice.txt', function (t) {
        var b = L.lerBases(t);
        if (!Object.keys(b).length) return tentar();
        indiceSeries.em = Date.now(); indiceSeries.bases = b;
        entregar(b);
      }, tentar);
    })();
    function entregar(b) {
      var espera = indiceSeries.pedindo; indiceSeries.pedindo = [];
      espera.forEach(function (fn) { try { fn(b); } catch (e) { /* segue para os outros */ } });
    }
  }
  function carregarEpisodios(it, ok, falha) {
    if (it.eps) return ok(it.eps);
    basesDosLinks(function (bases) {
      var fila = urlsDosEpisodios(), letra = it.catalogoLetra || '0', parte = it.catalogoParte || '0', ultimo = '';
      (function tentar() {
        if (!fila.length) return falha(ultimo || 'os servidores de episódios não responderam');
        baixar(fila.shift() + '/series-' + letra + '-' + parte + '.txt', function (t) {
          var eps = L.lerEpisodios(t, it.nome, bases);
          if (eps.length) { it.eps = eps; return ok(eps); }
          ultimo = 'episódios não encontrados'; tentar();
        }, function (m) { ultimo = m; tentar(); });
      })();
    });
  }
  function abrirGuia(url) {
    clearTimeout(tGuia);
    if (!url) { guia = {}; return; }
    baixar(url, function (t) { L.lerGuia(t, agora(), function (g) {
      guia = g;
      if (secao && secao.id === 'aovivo' && gradeCanais) gradeCanais.trocar(gradeCanais.dados, true);
      var bn = $('conteudo') && $('conteudo').querySelector('.banner.canal');
      if (bn && bn.atualizar) bn.atualizar();
    }); }, function () {});
    tGuia = setTimeout(function () { abrirGuia(url); }, 3600000);
  }
  function favorito(it) { return favoritos.indexOf(it.id) >= 0; }
  function alternarFavorito(it) {
    var i = favoritos.indexOf(it.id);
    if (i >= 0) favoritos.splice(i, 1); else { favoritos.unshift(it.id); lembrar(it); }
    gravar('favoritos', favoritos);
    avisar(i >= 0 ? 'Removido da Minha lista' : '★ Guardado na Minha lista');
  }
  function doTipo(t) { return itens.filter(function (i) { return i.tipo === t; }); }
  function meus() { return favoritos.map(itemDeId).filter(Boolean); }
  function receber(novos) {
    todosItens = novos;
    itens = semAdulto ? novos.filter(function (i) { return !L.adulto(i); }) : novos; porId = {};
    itens.forEach(function (i) { porId['$' + i.id] = i; });
    carregando = false; erroLista = '';
  }
  /* Canais ao vivo das mesmas fontes que o app Android já traz: catalogo.txt do Saimo e do GitHub, listas M3U públicas,
     extras.txt (reservas + Descobertos) e o guia. Cada lista tem seu tempo; a que falhar fica de fora sem travar as outras. */
  function carregarCanaisPadrao(ok, falha) {
    var fontes = window.FONTES_AO_VIVO || [], porFonte = [], extras = '', faltam = fontes.length + (window.EXTRAS_PADRAO ? 1 : 0), entregue = false;
    if (!faltam) return falha('nenhuma fonte de canais configurada');
    function terminar() {
      if (--faltam > 0 || entregue) return;
      entregue = true;
      var entradas = [];
      fontes.forEach(function (f, i) { if (porFonte[i]) entradas = entradas.concat(porFonte[i]); });
      var canais;
      try {
        canais = L.montar(entradas, 'canal');
        if (canais.length && extras) L.aplicarExtras(canais, extras);
      } catch (e) { return falha('não foi possível montar a lista de canais'); }
      if (canais.length) ok(canais);
      else falha('nenhuma lista de canais respondeu');
    }
    if (window.EXTRAS_PADRAO) baixar(window.EXTRAS_PADRAO, function (t) { extras = t; terminar(); }, terminar, 20000);
    fontes.forEach(function (f, i) {
      baixar(f.url, function (t) {
        try { porFonte[i] = L.lerEntradasCanais(t, !!f.catalogo, f.confiavel !== false); } catch (e) { porFonte[i] = []; }
        terminar();
      }, terminar, 25000);
    });
  }

  var carga = 0;   // cada abertura de lista ganha um número; resposta atrasada de uma abertura antiga é ignorada
  function carregar(c, pronto, falha) {
    var meu = ++carga;
    function ok(x) { if (meu === carga) pronto(x); }
    function erro(m) { if (meu === carga) falha(m); }
    if (c.tipo === 'teste') return setTimeout(function () { ok(L.montar(L.lerM3u(window.LISTA_TESTE))); }, 0);
    if (c.tipo === 'catalogo') {
      var base = L.base(c.base || window.CATALOGO_PADRAO), novoCat = { base: base, fileiras: [], letras: { f: {}, s: {} }, home: [], canais: [] };
      if (!base) return erro('endereço do catálogo não informado');
      atualizarBasesSeries();
      var canais = [], erroCanais = '', erroCat = '', prontos = 0;
      var juntarTudo = function () {
        if (++prontos < 2 || meu !== carga) return;
        canaisErro = canais.length ? '' : (erroCanais || 'os canais ao vivo não carregaram');
        if (!canais.length && !novoCat.home.length) {
          return erro(erroCanais && erroCat ? 'canais: ' + erroCanais + '; catálogo: ' + erroCat : (erroCat || erroCanais || 'as fontes não responderam'));
        }
        novoCat.canais = canais; novoCat.erro = erroCat || '';
        catalogo = novoCat;
        if (canais.length) abrirGuia(c.guia || window.GUIA_PADRAO || '');
        ok(canais.concat(novoCat.home));
        // Deixa o ano vigente pronto na memória: ao abrir Filmes ou Séries, a lista aparece sem espera.
        setTimeout(function () {
          if (catalogo !== novoCat) return;
          var ano = String(new Date().getFullYear());
          carregarLetra('filme', ano, null, null);
          carregarLetra('serie', ano, null, null);
        }, 700);
      };
      carregarCanaisPadrao(function (lista) { canais = lista; juntarTudo(); }, function (m) { erroCanais = m; juntarTudo(); });
      baixar(base + '/linhas.txt', function (t) {
        var lido = L.lerLinhas(t);
        if (!lido.itens.length) { erroCat = 'nenhum filme ou série encontrado no catálogo'; return juntarTudo(); }
        novoCat.fileiras = lido.fileiras; novoCat.home = lido.itens; juntarTudo();
      }, function (m) { erroCat = m; juntarTudo(); });
      return;
    }
    if (c.tipo === 'm3u') {
      (function tentar(url, reserva) {
        function ruim(m) { if (reserva) tentar(reserva, ''); else erro(m); }
        baixar(url, function (t) {
          var novos = L.montar(L.lerM3u(t));
          if (!novos.length) return ruim('nenhum canal encontrado nesse endereço');
          abrirGuia(c.guia || L.guiaDaLista(t) || window.GUIA_PADRAO || '');
          ok(novos);
        }, ruim);
      })(c.url, c.reserva);
      return;
    }
    baixarJson(L.api(c), function (r) {
      var u = r && r.user_info;
      if (!u) return erro('o servidor não respondeu como Xtream');
      if (String(u.auth) === '0' || /banned|disabled|expired/i.test(u.status || '')) return erro('conta não está ativa');
      var partes = [['canal', 'get_live_categories', 'get_live_streams'], ['filme', 'get_vod_categories', 'get_vod_streams'],
        ['serie', 'get_series_categories', 'get_series']], tudo = [], k = 0;
      (function proxima() {
        if (k === partes.length) return tudo.length ? (abrirGuia(L.base(c.servidor) + '/xmltv.php?username=' + encodeURIComponent(c.usuario) + '&password=' + encodeURIComponent(c.senha)), ok(tudo)) : erro('a conta não tem canais');
        var p = partes[k++];
        function seguir(cats, lista) { tudo = tudo.concat(L.doXtream(c, p[0], cats, lista)); proxima(); }
        baixarJson(L.api(c, '&action=' + p[1]), pedir, function () { pedir([]); });
        function pedir(cats) {
          baixarJson(L.api(c, '&action=' + p[2]), function (l) { seguir(cats, l); }, function () { seguir(cats, []); });
        }
      })();
    }, erro);
  }

  /* ------------------------------------------------------------ foco */
  var foco = null;
  function tem(e, raiz) { return !!e && raiz.contains(e); }
  function escopo() {
    if (!$('player').classList.contains('oculto')) return $('painel') || null;
    if (!$('detalhe').classList.contains('oculto')) return $('detalhe');
    return $('app');
  }
  function focar(e, semRolar) {
    if (!e) return;
    if (foco && foco !== e) foco.classList.remove('foco');
    foco = e;
    e.classList.add('foco');
    if (!semRolar) revelar(e);
    if (e.aoFocar) e.aoFocar();
  }
  function revelar(e) {
    for (var p = e.parentNode; p && p !== document.body; p = p.parentNode) {
      if (p.classList && p.classList.contains('vista')) {
        // Focar no banner (ou em algo dentro dele) volta a tela ao topo, para o banner nao ficar cortado.
        var bn = p.querySelector('.banner');
        if (bn && bn.contains(e)) { p.scrollTop = 0; continue; }
      }
      if (!p.classList || !p.classList.contains('rola')) continue;
      var a = e.getBoundingClientRect(), b = p.getBoundingClientRect();
      var my = p.classList.contains('vista') ? 100 : 8, mx = p.classList.contains('vista') ? 0 : 60;
      if (a.top < b.top + my) p.scrollTop -= b.top + my - a.top;
      else if (a.bottom > b.bottom - my) p.scrollTop += a.bottom - b.bottom + my;
      if (mx) {
        if (a.left < b.left + mx) p.scrollLeft -= b.left + mx - a.left;
        else if (a.right > b.right - mx) p.scrollLeft += a.right - b.right + mx;
      }
    }
    desenharPreguicosos();
  }
  function mover(dir) {
    var raiz = escopo();
    if (!raiz) return;
    if (!tem(foco, raiz)) return focar(raiz.querySelector('.f'));
    if (foco.vg && foco.vg.mover(foco.i, dir)) return;
    var noRail = tem(foco, $('rail')), a = foco.getBoundingClientRect(), melhor = null, nota = 1e9;
    if (noRail && dir === T.DIR) return entrar();
    var todos = raiz.querySelectorAll('.f');
    for (var i = 0; i < todos.length; i++) {
      var c = todos[i];
      if (c === foco || !c.offsetWidth) continue;
      if (raiz === $('app') && tem(c, $('rail')) !== noRail) continue;
      var b = c.getBoundingClientRect(), d, lado;
      if (c.vg) {                                     // só conta a parte do cartão visível na grade
        var cx = c.vg.caixa.getBoundingClientRect();
        if (b.bottom < cx.top + 10 || b.top > cx.bottom - 10) continue;
        b = { left: b.left, right: b.right, top: Math.max(b.top, cx.top), bottom: Math.min(b.bottom, cx.bottom) };
      }
      if (dir === T.ESQ || dir === T.DIR) {
        d = dir === T.DIR ? b.left - a.right : a.left - b.right;
        lado = Math.max(0, Math.max(a.top, b.top) - Math.min(a.bottom, b.bottom));
        if (lado > 0) continue;                       // ◀ ▶ não mudam de fileira
      } else {
        d = dir === T.BAIXO ? b.top - a.bottom : a.top - b.bottom;
        lado = Math.max(0, Math.max(a.left, b.left) - Math.min(a.right, b.right)) + Math.abs(a.left - b.left) / 50;
      }
      if (d < -6) continue;
      var n = d * 4 + lado;
      if (n < nota) { nota = n; melhor = c; }
    }
    if (melhor && melhor.classList.contains('chip') && !tem(foco, melhor.parentNode)) melhor = melhor.parentNode.querySelector('.ativo') || melhor;
    if (melhor) return melhor.vg && dir === T.BAIXO && !foco.vg ? melhor.vg.focar(melhor.vg.ultimo) : focar(melhor);
    if (dir === T.ESQ && raiz === $('app') && !noRail) focar($('menu').querySelector('.ativo'));
  }
  function entrar() {
    aplicarSecao();
    var v = $('conteudo');
    var alvo = v.querySelector('.cel') || v.querySelector('.f');
    if (v.querySelector('.campo')) alvo = v.querySelector('.campo');
    if (alvo && alvo.vg) alvo.vg.focar(alvo.vg.ultimo); else focar(alvo);
  }
  function focavel(e, aoOk, aoSegurar) { e.classList.add('f'); e.aoOk = aoOk; e.aoSegurar = aoSegurar; return e; }
  function alvoDe(e) { while (e && e !== document) { if (e.classList && e.classList.contains('f')) return e; e = e.parentNode; } return null; }

  /* Magic Remote: passar o ponteiro foca, clicar abre, segurar guarda. */
  document.addEventListener('mouseover', function (ev) {
    var a = alvoDe(ev.target), r = escopo();
    if (a && r && tem(a, r) && a !== foco && !tem(a, $('rail'))) focar(a, true);
  });
  var tMouse, seguroMouse = false;
  document.addEventListener('mousedown', function (ev) {
    var a = alvoDe(ev.target);
    seguroMouse = false;
    clearTimeout(tMouse);
    if (a && a.aoSegurar) tMouse = setTimeout(function () { seguroMouse = true; a.aoSegurar(); }, 700);
  });
  document.addEventListener('mouseup', function () { clearTimeout(tMouse); });
  document.addEventListener('click', function (ev) {
    if (P.aberto() && !$('painel')) return P.ok();
    var a = alvoDe(ev.target), r = escopo();
    if (seguroMouse || !a || !r || !tem(a, r)) return;
    focar(a, true);
    if (a.aoOk) a.aoOk();
  });
  document.addEventListener('wheel', function (ev) {
    for (var p = ev.target; p && p !== document; p = p.parentNode) {
      if (p.classList && p.classList.contains('rola') && p.scrollHeight > p.clientHeight + 4) { p.scrollTop += ev.deltaY > 0 ? 200 : -200; desenharPreguicosos(); return; }
    }
  });

  /* ------------------------------------------------------------ lista/grade virtual */
  /* Só existem no DOM as linhas perto da tela: listas de milhares de itens continuam leves. */
  function Grade(altura, colunas, larg, alt, criar) {
    var self = this;
    this.caixa = el('div', 'rola vgrid');
    this.caixa.style.height = altura + 'px';
    this.dentro = el('div', 'dentro');
    this.caixa.appendChild(this.dentro);
    this.altura = altura; this.cols = colunas; this.larg = larg; this.alt = alt; this.criar = criar;
    this.dados = []; this.cels = {}; this.ultimo = 0;
    this.caixa.addEventListener('scroll', function () { self.pintar(); });
  }
  Grade.prototype.trocar = function (dados, manter) {
    var tinhaFoco = foco && foco.vg === this ? foco.i : -1;
    this.dados = dados;
    for (var k in this.cels) this.dentro.removeChild(this.cels[k]);
    this.cels = {};
    this.dentro.style.height = Math.ceil(dados.length / this.cols) * this.alt + 'px';
    if (!manter) { this.ultimo = 0; this.caixa.scrollTop = 0; }
    this.ultimo = Math.max(0, Math.min(this.ultimo, dados.length - 1));
    this.pintar();
    if (manter && tinhaFoco >= 0 && this.cels[tinhaFoco]) focar(this.cels[tinhaFoco], true);
  };
  Grade.prototype.pintar = function () {
    var l0 = Math.max(0, Math.floor(this.caixa.scrollTop / this.alt) - 1);
    var l1 = Math.ceil((this.caixa.scrollTop + this.altura) / this.alt) + 1;
    var de = l0 * this.cols, ate = Math.min(this.dados.length, l1 * this.cols), k, i;
    for (k in this.cels) if ((+k < de || +k >= ate) && this.cels[k] !== foco) { this.dentro.removeChild(this.cels[k]); delete this.cels[k]; }
    for (i = de; i < ate; i++) {
      if (this.cels[i]) continue;
      var c = this.criar(this.dados[i], i);
      c.classList.add('cel');
      c.style.left = (i % this.cols) * this.larg + 'px';
      c.style.top = Math.floor(i / this.cols) * this.alt + 'px';
      c.vg = this; c.i = i;
      this.cels[i] = c;
      this.dentro.appendChild(c);
    }
  };
  Grade.prototype.focar = function (i) {
    if (!this.dados.length) return;
    var topo = Math.floor(i / this.cols) * this.alt, s = this.caixa.scrollTop;
    if (topo < s) this.caixa.scrollTop = topo;
    else if (topo + this.alt > s + this.altura) this.caixa.scrollTop = topo + this.alt - this.altura;
    this.pintar();
    this.ultimo = i;
    focar(this.cels[i], true);
  };
  Grade.prototype.mover = function (i, dir) {
    var n = this.dados.length, c = this.cols, novo = i;
    if (dir === T.CIMA) novo = i - c;
    else if (dir === T.BAIXO) { novo = i + c; if (novo >= n && Math.floor(i / c) < Math.floor((n - 1) / c)) novo = n - 1; }
    else if (dir === T.ESQ) { if (i % c === 0) return false; novo = i - 1; }
    else { if (i % c === c - 1 || i + 1 >= n) return true; novo = i + 1; }
    if (novo < 0) return false;
    if (novo >= n) return true;
    this.focar(novo);
    return true;
  };

  /* Capas das fileiras só carregam quando chegam perto da tela. */
  var preguicosos = [];
  function capa(e, url) { e.capaUrl = url; preguicosos.push(e); }
  var tPreg;
  function desenharPreguicosos() {
    clearTimeout(tPreg);
    tPreg = setTimeout(function () {
      preguicosos = preguicosos.filter(function (e) {
        if (!document.body.contains(e)) return false;
        var r = e.getBoundingClientRect();
        if (!r.width || r.top > 1300 || r.bottom < -200 || r.left > 2300 || r.right < 0) return true;
        fundo(e, e.capaUrl);
        return false;
      });
    }, 60);
  }

  /* ------------------------------------------------------------ cartões */
  function subtitulo(it) {
    if (it.tipo === 'canal') return 'Ao vivo';
    return (it.ano ? it.ano + ' · ' : '') + it.grupo;
  }
  function poster(it, opc) {
    opc = opc || {};
    var p = el('div', 'poster t' + it.tipo), c = el('div', 'capa'), txt = el('div', 'txt');
    capa(c, it.logo);
    por(txt, el('div', 't', (favorito(it) ? '★ ' : '') + L.semAno(it.nome)), el('div', 'd uma', opc.sub || subtitulo(it)));
    if (opc.prog != null) { var b = el('div', 'barra'), i = el('i'); i.style.width = Math.round(opc.prog * 100) + '%'; por(txt, por(b, i)); }
    por(p, c, el('div', 'veu'), txt);
    return focavel(p, opc.ok || function () { abrir(it, opc.lista); }, opc.segurar || function () {
      alternarFavorito(it);
      p.querySelector('.t').textContent = (favorito(it) ? '★ ' : '') + L.semAno(it.nome);
    });
  }
  function relogio(s) { var h = new Date(s * 1000); return ('0' + h.getHours()).slice(-2) + ':' + ('0' + h.getMinutes()).slice(-2); }
  /* Programa do guia para um canal (agora e proximo). Sem grade propria, o Globoplay Novelas usa a grade do Viva. */
  function programaDe(it) {
    var p = L.agoraEDepois(guia, it.nome, agora());
    if (!p[0] && /novelas/i.test(it.nome)) p = L.agoraEDepois(guia, 'Viva', agora());
    return p;
  }
  function linhaCanal(it, lista) {
    var l = el('div', 'linha'), lg = el('div', 'logo'), n = el('div', 'n uma');
    fundo(lg, it.logo);
    function nome() { limpar(n); if (favorito(it)) n.appendChild(el('span', 'estrela', '★ ')); n.appendChild(document.createTextNode(it.nome)); }
    nome();
    var p = programaDe(it), c1 = el('div', 'c1'), c2 = el('div', 'c2'), c3 = el('div', 'c3');
    por(c1, n, el('div', 'nota uma', it.grupo));
    por(c2, el('div', 'uma' + (p[0] ? '' : ' nota'), p[0] ? p[0].t : 'Programação não informada'));
    if (p[0]) {
      var b = el('div', 'barra'), i = el('i'); i.style.width = 100 * (agora() - p[0].i) / (p[0].f - p[0].i) + '%';
      por(c2, por(el('div', 'and'), el('span', 'hr', relogio(p[0].i)), por(b, i)));
    }
    if (p[1]) por(c3, el('div', 'nota uma prox', p[1].t), el('div', 'hr', relogio(p[1].i)));
    por(l, lg, c1, c2, c3);
    l.style.width = '1440px';
    return focavel(l, function () { abrir(it, lista()); }, function () { alternarFavorito(it); nome(); });
  }
  function abrir(it, lista) {
    if (it.tipo === 'canal') P.tocarCanal(it, (lista || [it]).filter(function (x) { return x.tipo === 'canal'; }));
    else abrirDetalhe(it);
  }

  /* ------------------------------------------------------------ menu e seções */
  var SECOES = [
    { id: 'inicio', nome: 'Início', vista: vistaInicio },
    { id: 'aovivo', nome: 'Ao vivo', vista: vistaAoVivo },
    { id: 'filmes', nome: 'Filmes', vista: function () { return ehCatalogo() ? vistaCatalogo('filme') : vistaPosters('Filmes', doTipo('filme')); } },
    { id: 'series', nome: 'Séries', vista: function () { return ehCatalogo() ? vistaCatalogo('serie') : vistaPosters('Séries', doTipo('serie')); } },
    { id: 'infantil', nome: 'Infantil', vista: function () {
      return vistaPosters('Infantil', itens.filter(L.infantil), ehCatalogo() ? 'Nenhum canal infantil nas fontes ao vivo.' : '');
    } },
    { id: 'lista', nome: 'Minha lista', vista: function () { return vistaPosters('Minha lista', meus(), 'Segure OK num canal, filme ou série para guardar aqui.'); } },
    { id: 'buscar', nome: 'Buscar', vista: vistaBusca },
    { id: 'ajustes', nome: 'Ajustes', vista: vistaAjustes }
  ];
  var secao = null, pendente = null, tSecao;
  function montarMenu() {
    SECOES.forEach(function (s) {
      var m = el('div', 'mi' + (s.id === 'ajustes' ? ' rodape' : ''));
      por(m, icone(s.id), el('span', 'uma', s.nome));
      focavel(m, function () { pendente = s; entrar(); });
      m.aoFocar = function () {
        for (var i = 0; i < SECOES.length; i++) SECOES[i].item.classList[SECOES[i] === s ? 'add' : 'remove']('ativo');
        pendente = s;
        clearTimeout(tSecao);
        tSecao = setTimeout(aplicarSecao, 180);
      };
      s.item = m;
      $('menu').appendChild(m);
    });
    ajustarMenu();
  }
  function ajustarMenu() {
    // No modo padrão (catálogo + fontes ao vivo) o Infantil mostra os canais infantis das fontes ao vivo.
    SECOES.forEach(function (s) { if (s.item) mostrar(s.item, true); });
  }
  function aplicarSecao() {
    clearTimeout(tSecao);
    if (pendente && pendente !== secao) { secao = pendente; desenhar(); }
  }
  function desenhar() {
    preguicosos = [];
    limpar($('conteudo'));
    $('conteudo').appendChild(secao.vista());
    desenharPreguicosos();
  }
  function irPara(id) {
    SECOES.forEach(function (s) { if (s.id === id) { focar(s.item); aplicarSecao(); } });
  }
  function vazio(texto) { return el('div', 'vazio', carregando ? 'Carregando a lista…' : erroLista || (!config ? 'Nenhuma lista configurada. Abra Ajustes para informar a sua.' : texto)); }
  function topo(titulo) { return por(el('div', 'topo'), el('h1', '', titulo)); }

  function vistaInicio() {
    var v = el('div', 'vista rola');
    if (ehCatalogo()) return vistaInicioCatalogo(v);
    if (!itens.length) return por(v, vazio('A lista está vazia.'));
    var filmes = doTipo('filme');
    var destaques = L.recentes(filmes.filter(function (f) { return f.logo; }), 3);
    var dest = canaisDestaque();
    if (dest.length) v.appendChild(bannerCanais(dest));
    else if (destaques.length) v.appendChild(banner(destaques));
    var seguir = continuar.map(function (c) { return { c: c, it: porId['$' + c.id] }; }).filter(function (x) { return x.it; });
    if (seguir.length) {
      fileira(v, 'Continuar assistindo', seguir, function (x) {
        var card = poster(x.it, { sub: x.c.ep ? 'T' + x.c.ep.t + ' · Episódio ' + x.c.ep.n : null, prog: x.c.dur ? x.c.pos / x.c.dur : 0,
          segurar: function () { tirarContinuar(x.c.id); desenhar(); focar($('conteudo').querySelector('.f')); avisar('Removido de Continuar assistindo'); } });
        return card;
      }, 'Segure OK para remover');
    }
    var vivos = meus().filter(function (i) { return i.tipo === 'canal'; });
    var canais = doTipo('canal');
    if (vivos.length) fileira(v, 'Ao vivo agora', vivos, function (i) { return poster(i, { lista: vivos }); });
    else if (canais.length) fileira(v, 'Canais', canais, function (i) { return poster(i, { lista: canais }); });
    if (filmes.length) fileira(v, 'Filmes recentes', L.recentes(filmes, POR_FILEIRA), poster1);
    var series = doTipo('serie');
    if (series.length) fileira(v, 'Séries recentes', L.recentes(series, POR_FILEIRA), poster1);
    var inf = itens.filter(L.infantil);
    if (inf.length) fileira(v, 'Infantil', inf, function (i) { return poster(i, { lista: inf }); });
    v.appendChild(por(el('div'), el('div'))).style.height = '80px';
    return v;
  }
  /* Início do modo padrão: canais ao vivo das fontes pré-instaladas + fileiras de linhas.txt ("Em alta", "Filmes populares", "Séries populares"). */
  function vistaInicioCatalogo(v) {
    if (!itens.length) return por(v, vazio('O catálogo está vazio.'));
    var canais = doTipo('canal'), vivos = meus().filter(function (i) { return i.tipo === 'canal'; });
    var base = catalogo && catalogo.fileiras.length ? catalogo.fileiras[0].itens : itens.filter(function (i) { return i.tipo !== 'canal'; });
    var destaques = L.recentes(base.filter(function (f) { return f.tipo === 'filme' && f.logo; }), 3);
    var dest = canaisDestaque();
    if (dest.length) v.appendChild(bannerCanais(dest));
    else if (destaques.length) v.appendChild(banner(destaques));
    if (vivos.length) fileira(v, 'Ao vivo agora', vivos, function (i) { return poster(i, { lista: vivos }); });
    else if (canais.length) fileira(v, 'Canais ao vivo', canais, function (i) { return poster(i, { lista: canais }); });
    var seguir = continuar.map(function (c) { return { c: c, it: itemDeId(c.id) }; }).filter(function (x) { return x.it; });
    if (seguir.length) {
      fileira(v, 'Continuar assistindo', seguir, function (x) {
        return poster(x.it, { sub: x.c.ep ? 'T' + x.c.ep.t + ' · Episódio ' + x.c.ep.n : null, prog: x.c.dur ? x.c.pos / x.c.dur : 0,
          segurar: function () { tirarContinuar(x.c.id); desenhar(); focar($('conteudo').querySelector('.f')); avisar('Removido de Continuar assistindo'); } });
      }, 'Segure OK para remover');
    }
    var favor = meus();
    if (favor.length) fileira(v, 'Minha lista', favor, poster1);
    var inf = canais.filter(L.infantil);
    if (inf.length) fileira(v, 'Infantil', inf, function (i) { return poster(i, { lista: inf }); });
    (catalogo ? catalogo.fileiras : []).forEach(function (f) {
      if (f.itens.length) fileira(v, f.titulo, f.itens, poster1);
    });
    v.appendChild(por(el('div'), el('div'))).style.height = '80px';
    return v;
  }
  function poster1(it) { return poster(it); }
  function fileira(v, titulo, lista, criar, nota) {
    var f = el('div', 'fileira'), h = el('h2', '', titulo), p = el('div', 'pista rola');
    if (nota) h.appendChild(el('span', '', nota));
    lista.slice(0, POR_FILEIRA).forEach(function (x) { p.appendChild(criar(x)); });
    v.appendChild(por(f, h, p));
  }
  function banner(lista) {
    var b = el('div', 'banner'), arte = el('div', 'arte'), corpo = el('div', 'corpo'), k = 0;
    var selo = el('span', 'selo'), t = el('h1'), d = el('div', 'nota'), acoes = el('div', 'acoes');
    function pintar() {
      var f = lista[k];
      fundo(arte, f.logo);
      selo.textContent = f.ano ? 'LANÇAMENTO ' + f.ano : 'DESTAQUE';
      t.textContent = L.semAno(f.nome);
      d.textContent = subtitulo(f) + (lista.length > 1 ? '  ·  ' + (k + 1) + ' de ' + lista.length : '');
    }
    por(acoes, botao('Assistir agora', function () { abrirDetalhe(lista[k]); P.tocarVod(lista[k]); }, true, 'play'),
      botao('Minha lista', function () { alternarFavorito(lista[k]); }, false, 'mais'));
    if (lista.length > 1) por(acoes, botao('Próximo destaque', function () { k = (k + 1) % lista.length; pintar(); }));
    pintar();
    return por(b, arte, el('div', 'v1'), por(corpo, selo, t, d, acoes));
  }
  /* Canais em destaque no banner do Inicio: nomes digitados em Ajustes (padrao: Globoplay Novelas). */
  function canaisDestaque() {
    var nomes = ler('destaquesNomes', ['Globoplay Novelas']), canais = doTipo('canal'), out = [];
    function chave(s) { return String(s).toLowerCase().replace(/\s+/g, ''); }
    nomes.forEach(function (n) {
      var k = chave(n);
      if (!k) return;
      canais.forEach(function (c) { if (out.length < 10 && out.indexOf(c) < 0 && chave(c.nome).indexOf(k) >= 0) out.push(c); });
    });
    return out;
  }
  /* Banner de canais: logo a esquerda; a direita, o programa no ar agora e o proximo. */
  function bannerCanais(lista) {
    var b = el('div', 'banner canal'), esq = el('div', 'esq'), dir = el('div', 'dir'), k = 0;
    var selo = el('span', 'selo', 'AO VIVO'), info = el('div'), acoes = el('div', 'acoes');
    function atual() { return lista[k]; }
    function pintar() {
      var it = atual();
      limpar(esq); limpar(info);
      var logo = /novelas/i.test(it.nome) ? 'globoplay-novelas.svg' : it.logo;
      if (logo) {
        var img = el('img'); img.src = logo; img.alt = it.nome;
        esq.appendChild(img);
      } else esq.appendChild(el('h1', '', it.nome));
      var p = programaDe(it);
      if (p[0]) {
        info.appendChild(el('div', 'nota', 'No ar agora'));
        info.appendChild(el('h1', '', p[0].t));
        if (p[1]) info.appendChild(el('div', 'nota', 'Depois: ' + p[1].t + ' (' + relogio(p[1].i) + ')'));
      } else {
        info.appendChild(el('div', 'nota', 'Ao vivo agora'));
        info.appendChild(el('h1', '', it.nome));
      }
    }
    por(acoes, botao('Assistir agora', function () { P.tocarCanal(atual(), [atual()]); }, true, 'play'));
    if (lista.length > 1) por(acoes, botao('Proximo canal', function () { k = (k + 1) % lista.length; pintar(); }));
    pintar();
    b.atualizar = pintar;   // o guia pode chegar depois: atualiza o texto sem redesenhar
    return por(b, esq, por(dir, selo, info, acoes));
  }
  function botao(texto, ok, principal, ic) {
    var b = el('div', 'botao' + (principal ? ' principal' : ''));
    if (ic) b.appendChild(icone(ic));
    b.appendChild(document.createTextNode(texto));
    return focavel(b, ok);
  }
  function chips(abas, escolher, atual) {
    var c = el('div', 'chips rola');
    abas.forEach(function (a, i) {
      var x = focavel(el('div', 'chip' + (i === (atual || 0) ? ' ativo' : ''), a), function () { mover(T.BAIXO); });
      x.aoFocar = function () {
        if (x.classList.contains('ativo')) return;
        c.querySelector('.ativo').classList.remove('ativo');
        x.classList.add('ativo');
        escolher(i);
      };
      c.appendChild(x);
    });
    return c;
  }

  var tRelogio, gradeCanais = null;
  function vistaAoVivo() {
    var v = el('div', 'vista'), canais = doTipo('canal'), tp = topo('Ao vivo');
    if (!canais.length) return por(v, tp, vazio(ehCatalogo() ? (canaisErro || 'Nenhum canal ao vivo carregou agora. Confira a internet da TV e abra o app de novo.') : 'A lista não tem canais ao vivo.'));
    var rel = el('div', 'relogio');
    var minuto = '';
    function hora() {
      var h = relogio(agora());
      if (h === minuto) return;
      var primeira = !minuto; minuto = h; rel.textContent = h;
      if (!primeira && !P.aberto() && document.body.contains(g.caixa)) g.trocar(g.dados, true);   // anda a barra do programa
    }
    clearInterval(tRelogio); tRelogio = setInterval(hora, 20000);
    por(tp, el('span', 'selo vivo', 'AO VIVO'), el('div', 'cresce'), rel);
    var abas = [{ titulo: 'Todos', itens: canais }].concat(L.grupos(canais));
    var fav = meus().filter(function (i) { return i.tipo === 'canal'; });
    if (fav.length) abas.unshift({ titulo: 'Favoritos', itens: fav });
    var inicial = fav.length ? 1 : 0;
    var g = gradeCanais = new Grade(744, 1, 1440, 124, function (it) { return linhaCanal(it, function () { return g.dados; }); });
    g.trocar(abas[inicial].itens); hora();
    var cab = por(el('div', 'cab'), el('div', 'c1', 'CANAL'), el('div', 'c2', 'AGORA'), el('div', 'c3', 'A SEGUIR'));
    return por(v, tp, chips(abas.map(function (a) { return a.titulo; }), function (i) { g.trocar(abas[i].itens); }, inicial), cab, g.caixa,
      el('div', 'nota', 'OK assiste ao canal  ·  Segure OK para favoritar  ·  ◀ Volta ao menu'));
  }
  function gradePosters(altura) {
    var g = new Grade(altura, 5, 290, 412, function (it) {
      var p = poster(it, { lista: g.dados });
      var c = p.querySelector('.capa'); fundo(c, it.logo);
      return p;
    });
    return g;
  }
  function vistaPosters(titulo, lista, dica) {
    var v = el('div', 'vista'), tp = topo(titulo);
    if (!lista.length) return por(v, tp, vazio(dica || 'Nada por aqui: a lista não tem itens desta seção.'));
    var abas = [{ titulo: 'Todos', itens: lista }].concat(L.grupos(lista));
    if (abas.length === 2) abas.pop();
    var az = lista.length > POR_FILEIRA;
    if (az) abas.splice(1, 0, { titulo: 'A a Z' });
    var g = gradePosters(824), letras = el('div', 'chips rola oculto'), ordenados = null, primeira = {};
    function escolher(a) {
      var eAZ = !a.itens;
      if (eAZ && !ordenados) {
        ordenados = L.alfabetica(lista);
        ordenados.forEach(function (it, i) { var l = L.letraDe(it); if (primeira[l] == null) primeira[l] = i; });
        '#ABCDEFGHIJKLMNOPQRSTUVWXYZ'.split('').forEach(function (l) {
          if (primeira[l] == null) return;
          var x = focavel(el('div', 'chip', l), function () { g.focar(primeira[l]); });
          x.aoFocar = function () { g.caixa.scrollTop = Math.floor(primeira[l] / g.cols) * g.alt; g.ultimo = primeira[l]; g.pintar(); };
          letras.appendChild(x);
        });
      }
      mostrar(letras, eAZ);
      g.altura = eAZ ? 738 : 824; g.caixa.style.height = g.altura + 'px';
      g.trocar(eAZ ? ordenados : a.itens);
    }
    g.trocar(lista);
    por(tp, el('div', 'cresce'), el('span', 'nota', lista.length + ' títulos'));
    return por(v, tp, chips(abas.map(function (a) { return a.titulo; }), function (i) { escolher(abas[i]); }), letras, g.caixa);
  }
  /* Filmes e séries do catálogo: primeiro botão = ano vigente (cat-f-2026.txt / cat-s-2026.txt, tudo numa
     requisição só, já deixado pronto na memória ao abrir o app); depois as letras (cat-f-A.txt...). Passar o foco
     pelos botões não baixa nada; OK baixa o que foi escolhido. Se o arquivo do ano não existir, cai na letra #.
     A segunda fileira de botões ordena os títulos: A–Z, ano mais novo primeiro ou ano mais antigo primeiro. */
  var ORDENS_CAT = [{ id: 'az', nome: 'A–Z' }, { id: 'novos', nome: 'Ano: mais novos' }, { id: 'antigos', nome: 'Ano: mais antigos' }];
  var ordensCat = ler('ordensCat', {});
  function vistaCatalogo(tipo) {
    var titulo = tipo === 'filme' ? 'Filmes' : 'Séries', v = el('div', 'vista'), tp = topo(titulo);
    if (!catalogo) return por(v, tp, vazio('Abra o catálogo em Ajustes.'));
    var nota = el('span', 'nota', ''), g = gradePosters(738), atual = -1, itensLetra = null;
    var chaveOrdem = tipo === 'filme' ? 'f' : 's', ordem = ordensCat['$' + chaveOrdem] || 'az';
    if (!ORDENS_CAT.some(function (o) { return o.id === ordem; })) ordem = 'az';
    var anoAtual = String(new Date().getFullYear());
    var opcoes = [anoAtual].concat(LETRAS_CAT);   // a chave também é o nome do arquivo: "2026" ou a letra
    por(tp, el('div', 'cresce'), nota);
    var chipBox = el('div', 'chips rola'), sortBox = el('div', 'chips rola');
    sortBox.style.margin = '0 0 16px';
    function marcar(i) {
      var cs = chipBox.querySelectorAll('.chip');
      for (var k = 0; k < cs.length; k++) cs[k].classList[k === i ? 'add' : 'remove']('ativo');
    }
    function marcarOrdem() {
      var cs = sortBox.querySelectorAll('.chip');
      for (var k = 0; k < cs.length; k++) cs[k].classList[ORDENS_CAT[k].id === ordem ? 'add' : 'remove']('ativo');
    }
    function mostrarItens() {
      if (!itensLetra) return;
      nota.textContent = itensLetra.length + ' títulos';
      g.trocar(L.ordenarCatalogo(itensLetra, ordem));
    }
    function escolher(i, irParaGrade) {
      var chave = opcoes[i], reg = catalogo.letras[chaveOrdem];
      atual = i; marcar(i);
      if (reg['$' + chave] && reg['$' + chave].estado === 'ok') {
        itensLetra = semAdultos(reg['$' + chave].itens);
        mostrarItens();
        if (irParaGrade && g.dados.length) g.focar(0);
        return;
      }
      if (i === 0 && reg['$' + chave] && reg['$' + chave].estado === 'erro') { escolher(1, irParaGrade); return; }   // catálogo antigo, sem o arquivo do ano
      itensLetra = null;
      nota.textContent = 'Carregando…';
      g.trocar([]);
      carregarLetra(tipo, chave, function (lista) {
        if (atual !== i) return;
        itensLetra = lista;
        mostrarItens();
        if (irParaGrade && foco && foco.parentNode === chipBox && g.dados.length) g.focar(0);
      }, function (m) {
        if (atual !== i) return;
        if (i === 0) { escolher(1, irParaGrade); return; }   // sem o arquivo do ano: abre a letra #
        nota.textContent = 'Não carregou (' + m + '). Aperte OK para tentar de novo.';
      });
    }
    opcoes.forEach(function (chave, i) {
      var x = focavel(el('div', 'chip' + (i === 0 ? ' ativo' : ''), i === 0 ? chave : (chave === '0' ? '#' : chave)), function () { escolher(i, true); });
      chipBox.appendChild(x);
    });
    ORDENS_CAT.forEach(function (o) {
      var x = focavel(el('div', 'chip' + (o.id === ordem ? ' ativo' : ''), o.nome), function () { mover(T.BAIXO); });
      x.aoFocar = function () {
        if (ordem === o.id) return;
        ordem = o.id; ordensCat['$' + chaveOrdem] = ordem; gravar('ordensCat', ordensCat);
        marcarOrdem(); mostrarItens();
      };
      sortBox.appendChild(x);
    });
    por(v, tp, chipBox, sortBox, g.caixa);
    escolher(0, false);
    return v;
  }

  /* ------------------------------------------------------------ busca e formulários */
  function campo(valor, dica, aoEnviar) {
    var c = el('input', 'campo');
    c.type = 'text'; c.value = valor || ''; c.placeholder = dica;
    c.setAttribute('autocomplete', 'off'); c.setAttribute('autocapitalize', 'off'); c.setAttribute('spellcheck', 'false');
    c.aoEnviar = aoEnviar;
    return focavel(c, function () { c.focus(); });
  }
  var ultimaBusca = '';
  function vistaBusca() {
    var v = el('div', 'vista'), tipos = ['', 'canal', 'filme', 'serie'], tipo = '', t, nota = el('div', 'nota');
    var g = gradePosters(740);
    /* No catálogo a busca não baixa o busca.txt inteiro (10 MB): procura no que já está carregado e pede só a letra inicial digitada. */
    function pedirLetra(termo) {
      if (!ehCatalogo() || !catalogo) return;
      var letra = letraDoTitulo(termo);
      [['filme', 'f'], ['serie', 's']].forEach(function (p) {
        if (catalogo.letras[p[1]]['$' + letra]) return;
        carregarLetra(p[0], letra, function () { if (document.body.contains(c)) filtrar(); }, function () { if (document.body.contains(c)) filtrar(); });
      });
    }
    function filtrar() {
      var termo = c.value.trim();
      if (termo) pedirLetra(termo);
      var r = L.buscar(itens, termo, tipo);
      g.trocar(r);
      nota.textContent = !termo ? 'Aperte OK para digitar' : r.length ? r.length + ' resultados  ·  ▼ vai aos resultados'
        : ehCatalogo() ? 'Nada encontrado. Em filmes e séries, a busca carrega a letra inicial do título digitado.' : 'Nada encontrado';
    }
    var c = campo(ultimaBusca, 'Buscar canais, filmes e séries', function () { mover(T.BAIXO); });
    c.addEventListener('input', function () { ultimaBusca = c.value; clearTimeout(t); t = setTimeout(filtrar, 200); });
    por(v, c, chips(['Tudo', 'Canais', 'Filmes', 'Séries'], function (i) { tipo = tipos[i]; filtrar(); }), g.caixa, nota);
    filtrar();
    return v;
  }
  function vistaAjustes() {
    var v = el('div', 'vista rola'), c = config || (window.CATALOGO_PADRAO ? { tipo: 'catalogo' } : { tipo: 'm3u' });
    var modo = c.tipo === 'catalogo' ? 'catalogo' : c.tipo === 'xtream' ? 'xtream' : 'm3u', f = el('div', 'form'), estado = el('div', 'estado');
    function rotulado(nome, cp) { por(f, el('div', 'rotulo', nome), cp); return cp; }
    function pintar() {
      limpar(f);
      var cs;
      if (modo === 'catalogo') {
        cs = [rotulado('Endereço do catálogo de filmes e séries (opcional)', campo(c.base || window.CATALOGO_PADRAO || '', 'https://…/filmes'))];
        por(f, el('div', 'nota', 'Este é o modo padrão e já vem pronto: canais ao vivo, guia de programação, filmes e séries das mesmas fontes do app Android. Aqui você só troca o catálogo de filmes e séries, se quiser.'));
      } else if (modo === 'm3u') cs = [rotulado('Endereço da lista (M3U)', campo(c.url, 'https://…/lista.m3u')),
        rotulado('Endereço reserva, se o primeiro não abrir (opcional)', campo(c.reserva, 'https://…')),
        rotulado('Guia de programação XMLTV (opcional)', campo(c.guia, 'usa o guia do app ou o da lista'))];
      else {
        cs = [rotulado('Servidor', campo(c.servidor, 'http://servidor.com:8080')), rotulado('Usuário', campo(c.usuario, 'seu usuário')), rotulado('Senha', campo(c.senha, 'sua senha'))];
        cs[2].type = 'password';
      }
      function salvar() {
        var ok = modo === 'catalogo' ? !!(cs[0].value.trim() || window.CATALOGO_PADRAO) : modo === 'm3u' ? !!cs[0].value.trim() : cs.every(function (x) { return x.value.trim(); });
        if (!ok) { estado.textContent = modo === 'm3u' ? 'Informe o endereço da lista.' : modo === 'catalogo' ? 'Informe o endereço do catálogo.' : 'Preencha todos os campos.'; return; }
        var nova = modo === 'catalogo' ? { tipo: 'catalogo', base: L.base(cs[0].value.trim() || window.CATALOGO_PADRAO) }
          : modo === 'm3u' ? { tipo: 'm3u', url: L.base(cs[0].value), reserva: L.base(cs[1].value), guia: L.base(cs[2].value) }
          : { tipo: 'xtream', servidor: cs[0].value.trim(), usuario: cs[1].value.trim(), senha: cs[2].value };
        abrirLista(nova);
      }
      function abrirLista(nova) {
        estado.textContent = 'Abrindo a lista…';
        carregar(nova, function (novos) {
          config = nova; gravar('config', nova);
          if (nova.tipo !== 'catalogo') catalogo = null;
          receber(novos); ajustarMenu();
          var nc = 0; novos.forEach(function (x) { if (x.tipo === 'canal') nc++; });
          estado.textContent = nova.tipo === 'catalogo' ? 'Pronto: ' + nc + ' canais ao vivo, ' + (novos.length - nc) + ' filmes e séries.' : 'Pronto: ' + novos.length + ' itens.';
          avisar('Lista carregada');
        }, function (m) { estado.textContent = 'Não abriu: ' + m + '.'; });
      }
      cs.forEach(function (x, i) { x.aoEnviar = function () { focar(cs[i + 1] || f.querySelector('.botao')); }; });
      por(f, por(el('div', 'acoes'), botao(modo === 'catalogo' ? 'Abrir catálogo' : 'Salvar e abrir', salvar, true), botao('Vídeos de teste', function () { abrirLista({ tipo: 'teste' }); }), botao('Apagar lista', function () {
        config = null; catalogo = null; localStorage.removeItem('config'); ajustarMenu(); receber([]); c = { tipo: modo }; pintar(); focar(f.querySelector('.f'));
        estado.textContent = 'Lista apagada. Favoritos mantidos.';
      })));
    }
    pintar();
    /* Canais do banner do Inicio: nomes separados por virgula (padrao Globoplay Novelas). */
    var fd = el('div', 'form'), estadoD = el('div', 'estado');
    (function () {
      var atualNomes = ler('destaquesNomes', ['Globoplay Novelas']).join(', ');
      var cd = campo(atualNomes, 'ex.: Globoplay Novelas, Viva');
      por(fd, el('div', 'rotulo', 'Canais no banner do Início (nomes separados por vírgula)'), cd,
        por(el('div', 'acoes'), botao('Salvar banner', function () {
          var nomes = cd.value.split(',').map(function (s) { return s.replace(/^\s+|\s+$/g, ''); }).filter(Boolean);
          gravar('destaquesNomes', nomes);
          estadoD.textContent = nomes.length ? 'Salvo: ' + nomes.join(', ') + '. Abra o Início para ver.' : 'Salvo sem canais: o banner some do Início.';
        }, true)));
    })();
    var filtro = botao('', function () { semAdulto = !semAdulto; gravar('semAdulto', semAdulto); receber(todosItens); rotular(); });
    function rotular() { filtro.textContent = 'Conteúdo adulto: ' + (semAdulto ? 'oculto' : 'visível'); }
    rotular(); filtro.style.marginTop = '24px';
    var modos = ['m3u', 'xtream', 'catalogo'];
    return por(v, topo('Ajustes'), chips(['Lista M3U', 'Conta Xtream', 'Canais, filmes e séries'], function (i) { modo = modos[i]; estado.textContent = ''; pintar(); }, modo === 'm3u' ? 0 : modo === 'xtream' ? 1 : 2),
      f, estado, fd, estadoD, filtro, el('div', 'nota', 'Os dados ficam só nesta TV. Segure OK num canal, filme ou série para guardar na Minha lista.'));
  }

  /* ------------------------------------------------------------ filme e série */
  /* Sinopses (mesmo esquema do app Android): um arquivo pequeno por letra do hash do título sem o ano.
     O título exato (com ano) tem preferência; se não estiver, vale o título sem ano. Sem sinopse, o texto fica escondido. */
  var textosSinopse = {}, pedidosSinopse = {}, sinopses = {};
  function carregarSinopse(it, aoPronto) {
    if (!it || (it.tipo !== 'filme' && it.tipo !== 'serie')) return;
    var tipo = it.tipo === 'serie' ? 's' : 'f', chave = tipo + '\t' + it.nome;
    if (it.sinopse != null) { if (aoPronto) aoPronto(it.sinopse); return; }
    if (sinopses.hasOwnProperty('$' + chave)) { it.sinopse = sinopses['$' + chave]; if (aoPronto) aoPronto(it.sinopse); return; }
    var base = window.SINOPSES_URL; if (!base) return;
    var arq = L.arquivoSinopse(it.nome), fila = pedidosSinopse['$' + arq];
    function entregar(txt) {
      var s = L.lerSinopses(txt, it.tipo, it.nome);
      sinopses['$' + chave] = s; it.sinopse = s;
      if (aoPronto) aoPronto(s);
    }
    if (textosSinopse.hasOwnProperty('$' + arq)) return entregar(textosSinopse['$' + arq]);
    if (fila) { fila.push(entregar); return; }
    fila = pedidosSinopse['$' + arq] = [entregar];
    baixar(base + arq + '.txt', function (t) {
      textosSinopse['$' + arq] = t;
      delete pedidosSinopse['$' + arq];
      fila.forEach(function (fn) { try { fn(t); } catch (e) { /* segue para os outros títulos */ } });
    }, function () { delete pedidosSinopse['$' + arq]; }, 12000);
  }
  var focoAntes = null, detalheAtual = null;
  function abrirDetalhe(it) {
    var d = $('detalhe');
    if (d.classList.contains('oculto')) focoAntes = foco;
    limpar(d); detalheAtual = it;
    var bg = el('div', 'fundo'), cp = el('div', 'capa'), info = el('div', 'info'), sin = el('div', 'sin' + (it.sinopse ? '' : ' oculto'), it.sinopse || '');
    fundo(bg, it.logo); fundo(cp, it.logo);
    function mostrarSinopse(txt) {
      if (detalheAtual !== it || !txt) return;
      sin.textContent = txt; mostrar(sin, true);
    }
    var ac = el('div'), eps = el('div');
    por(info, el('h1', '', L.semAno(it.nome)), el('div', 'nota', subtitulo(it)), sin, ac, eps);
    var voltar = botao('Voltar', fecharDetalhe, false, 'voltar'); voltar.classList.add('voltar');
    por(d, bg, el('div', 'veu'), voltar, cp, info);
    mostrar(d, true);
    var c = pendenteDe(it.id);
    function lista() {
      var b = botao(favorito(it) ? '★ Na Minha lista' : 'Minha lista', function () { alternarFavorito(it); b.textContent = favorito(it) ? '★ Na Minha lista' : 'Minha lista'; });
      return b;
    }
    var temBotaoVersao = false;
    function botaoVersao() {
      if (temBotaoVersao) return;
      var duas = it.tipo === 'filme' ? L.temDuas(it.fontes || []) : (it.eps || []).some(function (e) { return L.temDuas(e.fontes); });
      if (!duas) return;
      temBotaoVersao = true;
      var b = botao('', function () { versao = versao === 'dub' ? 'leg' : 'dub'; gravar('versao', versao); rotulo(); });
      function rotulo() { b.textContent = 'Versão: ' + (versao === 'dub' ? 'Dublado em português' : 'Legendado'); }
      rotulo(); ac.appendChild(b);
    }
    if (it.tipo === 'filme') {
      if (c) por(ac, botao('Continuar de ' + L.tempo(c.pos), function () { P.tocarVod(it, null, c.pos); }, true, 'play'), botao('Do início', function () { P.tocarVod(it, null, 0); }));
      else por(ac, botao('Assistir', function () { P.tocarVod(it); }, true, 'play'));
      por(ac, lista()); botaoVersao();
      if (!it.sinopse) {
        if (it.xid && config && config.tipo === 'xtream') baixarJson(L.api(config, '&action=get_vod_info&vod_id=' + it.xid), function (r) {
          it.sinopse = (r && r.info && (r.info.plot || r.info.description)) || ''; mostrarSinopse(it.sinopse);
        }, function () {});
        else carregarSinopse(it, mostrarSinopse);
      }
    } else {
      por(ac, lista()); botaoVersao();
      if (!it.sinopse) carregarSinopse(it, mostrarSinopse);
      if (it.eps) episodios();
      else if (it.xid && config && config.tipo === 'xtream') {
        eps.appendChild(el('div', 'estado', 'Carregando episódios…'));
        baixarJson(L.api(config, '&action=get_series_info&series_id=' + it.xid), function (r) {
          it.eps = L.episodiosXtream(config, r); botaoVersao(); if (detalheAtual === it) episodios();
        }, function (m) { eps.firstChild.textContent = 'Não carregou: ' + m; });
      } else if (it.catalogoLetra != null) {
        eps.appendChild(el('div', 'estado', 'Carregando episódios…'));
        carregarEpisodios(it, function () { botaoVersao(); if (detalheAtual === it) episodios(); },
          function (m) { if (detalheAtual === it && eps.firstChild) eps.firstChild.textContent = 'Não carregou: ' + m; });
      } else {
        eps.appendChild(el('div', 'estado', 'Sem episódios.'));
      }
    }
    function episodios() {
      limpar(eps);
      if (!it.eps.length) { eps.appendChild(el('div', 'estado', 'Sem episódios.')); return; }
      var ts = []; it.eps.forEach(function (e) { if (ts.indexOf(e.t) < 0) ts.push(e.t); });
      var g = new Grade(490, 1, 1240, 98, function (e) {
        var l = el('div', 'linha'); l.style.width = '1230px'; l.style.height = '86px';
        var p = c && c.ep && c.ep.t === e.t && c.ep.n === e.n;
        por(l, el('div', 'n uma', e.n + '.  ' + e.nome), el('div', 'g uma', p ? 'Continuar de ' + L.tempo(c.pos) : ''));
        return focavel(l, function () { P.tocarVod(it, e, p ? c.pos : 0); });
      });
      function temporada(t) { return it.eps.filter(function (e) { return e.t === t; }); }
      var i0 = c && c.ep ? Math.max(0, ts.indexOf(c.ep.t)) : 0;
      por(eps, chips(ts.map(function (t) { return 'Temporada ' + t; }), function (i) { g.trocar(temporada(ts[i])); }, i0), g.caixa);
      g.trocar(temporada(ts[i0]));
      if (c && c.ep) g.dados.forEach(function (e, i) { if (e.n === c.ep.n) g.ultimo = i; });
      if (!P.aberto() && foco && tem(foco, ac)) g.focar(g.ultimo);
    }
    if (!tem(foco, eps)) focar(ac.querySelector('.f'));
    if (it.eps && it.eps.length) { var ce = eps.querySelector('.cel'); if (ce) ce.vg.focar(ce.vg.ultimo); }
  }
  function fecharDetalhe() {
    mostrar($('detalhe'), false); limpar($('detalhe')); detalheAtual = null;
    voltarAoFoco();
  }
  function voltarAoFoco() {
    // Início e Minha lista mudam com o que foi assistido ou guardado.
    if (secao.id === 'inicio' || secao.id === 'lista') {
      var v = $('conteudo').firstChild, s = v ? v.scrollTop : 0, todos = [].slice.call($('conteudo').querySelectorAll('.f')), i = todos.indexOf(focoAntes);
      desenhar(); $('conteudo').firstChild.scrollTop = s;
      todos = $('conteudo').querySelectorAll('.f');
      return focar(todos[Math.min(Math.max(i, 0), todos.length - 1)] || secao.item);
    }
    focar(focoAntes && document.body.contains(focoAntes) ? focoAntes : secao.item);
  }
  function pendenteDe(id) { for (var i = 0; i < continuar.length; i++) if (continuar[i].id === id) return continuar[i]; return null; }
  function tirarContinuar(id) { continuar = continuar.filter(function (c) { return c.id !== id; }); gravar('continuar', continuar); }

  /* ------------------------------------------------------------ player */
  var P = (function () {
    var tela = $('player'), video, hls, item, ep, lista = [], fontes = [], k = 0, tentadas = 0, vivo = false, comecou = false, manual = false;
    var avAtivo = false, avPronto = false, avPausou = false, avPos = 0, avDur = 0, avTimer = null, avFallbackHtml = false, avUrlAtual = '';
    var tLimite, tBarra, tFaixa, tZap, tBusca, alvoBusca = null, passos = 0, ultimaGravacao = 0, vez = 0, focoP;
    var pc, tit, sub, tm, bar, dica, faixa;
    var sondas = {}, pedidosSonda = {}, ultimoErro = 0, pausado = false, espera = null;
    var rodada = 0, sondou = {}, visitada = {}, usada = {}, corrida = false, tTalvez = null, tTroca = null, candTroca = -1, inicioTentativa = 0;
    var GRACE_TROCA = 350, GRACE_TALVEZ = 1600;

    function aberto() { return !tela.classList.contains('oculto'); }
    function tentarTocar() {
      if (!aberto() || manual === 'fim' || pausado) return;
      if (avAtivo) {
        if (avPronto && !avPausou) { try { window.webapis.avplay.play(); } catch (e) {} }
        return;
      }
      if (!video) return;
      var pr = video.play(); if (pr && pr['catch']) pr['catch'](function () {});
    }
    function pausadoAgora() { return avAtivo ? avPausou : (!video || video.paused); }
    function posAgora() { return avAtivo ? avPos : (video ? video.currentTime : 0); }
    function durAgora() { return avAtivo ? avDur : (video ? video.duration : 0); }
    function temImagem() { return avAtivo ? !!(comecou || avPronto) : !!(video && video.readyState >= 1 && !video._erro); }
    function marcarTocando() {
      if (!comecou) tentadas = 0;
      if (!comecou) { desde = Date.now(); anotarTempo(); if (!vivo) anotarVod(fontes[k].url, true); }
      comecou = true; pausado = false; espera = null; clearTimeout(tLimite); clearTimeout(tTalvez); clearTimeout(tTroca); candTroca = -1; avisar('');
      if (vivo) precarregarProximo();
      if (vivo && fonteBoa[item.id] !== fontes[k].url) { fonteBoa[item.id] = fontes[k].url; gravar('fonteBoa', fonteBoa); }
      if (avAtivo) avPausou = false;
    }
    function pararAv() {
      clearInterval(avTimer); avTimer = null;
      if (avAtivo || avPronto) {
        try { window.webapis.avplay.stop(); } catch (e1) {}
        try { window.webapis.avplay.close(); } catch (e2) {}
      }
      avAtivo = false; avPronto = false; avPausou = false; avPos = 0; avDur = 0;
      marcarAvplay(false);
    }
    function montar() {
      limpar(tela);
      video = el('video'); video.autoplay = true; video.preload = 'auto';
      video.setAttribute('playsinline', ''); video.setAttribute('webkit-playsinline', '');
      pc = el('div', 'pc oculto'); tit = el('div', 't uma'); sub = el('div', 's uma'); tm = el('div', 'tm'); dica = el('div', 'dica');
      var b = el('div', 'barra'); bar = el('i'); b.appendChild(bar); b.style.height = '12px';
      faixa = el('div', 'faixa oculto');
      por(tela, video, por(pc, tit, sub, tm, b, dica), faixa);
      // Em algumas TVs o play() feito depois de uma espera (fora do aperto do botão) é recusado; tenta de novo quando o vídeo fica pronto.
      video.addEventListener('loadedmetadata', function () { if (!comecou) tentarTocar(); });
      video.addEventListener('loadeddata', function () { if (!comecou) tentarTocar(); });
      video.addEventListener('canplay', function () { if (!comecou) tentarTocar(); });
      video.addEventListener('playing', marcarTocando);
      video.addEventListener('waiting', function () { if (comecou && vivo) limite(20000); });
      video.addEventListener('timeupdate', function () { clearTimeoutSeAndou(); pintar(); if (!vivo && Date.now() - ultimaGravacao > 10000) guardar(); });
      video.addEventListener('error', function () {
        if (this !== video || avAtivo) return;
        if (!doJs && (video.getAttribute('src') || video.firstChild)) {
          var e = video.error; ultimoErro = e && e.code ? e.code : 0;
          video._erro = true;
          // Se a sondagem ainda está em andamento, ela decide: pode ter o endereço final (sem redirecionamento) para tentar.
          if (espera && espera === fontes[k].url && pedidosSonda['$' + espera]) return;
          falhou();
        }
      });
      video.addEventListener('ended', function () { var d = video.duration; if (vivo || (isFinite(d) && video.currentTime < d - 30)) falhou(); else acabou(); });
      tVigia = tVigia || setInterval(vigiar, 3000);
    }
    /* Imagem parada sem erro nenhum: a posição não anda por 15 s com o vídeo em "tocando". */
    var tVigia = null, posVigia = -1, parado = 0;
    function vigiar() {
      if (!aberto() || documentoOculto() || manual === 'fim' || alvoBusca != null) { parado = 0; return; }
      if (pausadoAgora()) { parado = 0; return; }
      var atual = posAgora();
      if (!comecou || !atual) { parado = 0; return; }
      if (atual !== posVigia) { posVigia = atual; parado = 0; return; }
      if (++parado >= 5) { parado = 0; if (avAtivo) avErro(); else falhou(); }
    }
    function documentoOculto() { return !!document.hidden; }
    var tAnt = -1;
    function clearTimeoutSeAndou() { var p = posAgora(); if (comecou && p !== tAnt) { tAnt = p; clearTimeout(tLimite); } }
    function limite(ms) {
      clearTimeout(tLimite);
      tLimite = setTimeout(function () {
        if (avAtivo) { if (!comecou) { if (!ultimoErro) ultimoErro = -1; avErro(); } return; }
        // O vídeo já carregou mas ficou parado (a TV recusou o play automático): tenta tocar de novo antes de trocar de fonte.
        if (!vivo && !pausado && video && !comecou && video.readyState >= 2 && video.paused) {
          tentarTocar();
          tLimite = setTimeout(function () { if (!comecou) { if (!ultimoErro) ultimoErro = -1; falhou(); } }, 6000);
          return;
        }
        if (!ultimoErro) ultimoErro = -1; falhou();
      }, ms);
    }
    function soltar() {
      clearTimeout(tLimite); espera = null;
      pararAv();
      if (hls) { hls.destroy(); hls = null; }
      if (video) { video.pause(); limpar(video); video.removeAttribute('src'); video.load(); }
    }
    function ehHls(url) { return /\.m3u8($|\?)/i.test(url) || (vivo && !/\.(ts|mp4|mkv)($|\?)/i.test(url)); }
    /* Os dois players: 'tv' (nativo) e 'js' (hls.js). Mede quanto cada um leva para abrir em cada servidor
       e usa o mais rápido. O que falha onde o outro abre fica com tempo RUIM. Vale por 7 dias. */
    var tempos = ler('tempos', {}), RUIM = 99999, modo = 'tv', inicio = 0, trocouModo = false;
    function servidor(url) { return url.split('/')[2] || url; }
    function outro(m) { return m === 'js' ? 'tv' : 'js'; }
    function melhorModo(url) {
      var t = tempos[servidor(url)];
      if (!t || Date.now() - t.em > 7 * 86400000) return 'tv';
      if (!reaberturas && t.tv == null) return 'tv';
      if (!reaberturas && t.js == null) return 'js';
      return (t.js == null ? RUIM : t.js) < (t.tv == null ? RUIM : t.tv) ? 'js' : 'tv';
    }
    function anotarTempo() {
      if (!podeTrocar) return;
      var h = servidor(fontes[k].url), t = tempos[h];
      if (!t || Date.now() - t.em > 7 * 86400000) t = tempos[h] = { em: Date.now() };
      t[modo] = Date.now() - inicio;
      if (trocouModo) t[outro(modo)] = RUIM;
      var hs = Object.keys(tempos);
      if (hs.length > 200) delete tempos[hs[0]];
      gravar('tempos', tempos);
    }
    /* Filmes e séries: guarda quanto cada servidor levou para começar a tocar (ou que não abriu).
       Na próxima vez, os servidores que já abriram rápido nesta TV são tentados primeiro. */
    var temposVod = ler('temposVod', {});
    function anotarVod(url, ok) {
      if (!url) return;
      temposVod = L.anotarFonte(temposVod, url, ok, ok ? Math.max(0, Date.now() - inicio) : 0);
      gravar('temposVod', temposVod);
    }
    var podeTrocar = false;
    /* Filmes e séries: sonda o endereço em paralelo (só até chegarem os cabeçalhos, sem baixar o vídeo).
       - 'ok': respondeu vídeo; guarda o endereço final (depois de redirecionamentos) para entregar direto ao player;
       - 'ruim': não respondeu em 4 s, deu erro HTTP ou devolveu página/html em vez de vídeo → pula para a próxima fonte;
       - 'talvez': o teste foi barrado (CORS/rede); o player continua com o endereço original.
       O resultado fica guardado 5 min, então trocar de fonte depois é imediato. */
    var SONDA_MS = 4000, SONDA_VALIDA = 300000;
    function sondar(url, aoFim) {
      var chave = '$' + url, c = sondas[chave];
      if (c && Date.now() - c.em < SONDA_VALIDA) return aoFim(c);
      if (!/^https?:\/\//i.test(url)) return aoFim({ estado: 'talvez', url: url, em: Date.now() });
      var fila = pedidosSonda[chave];
      if (fila) { fila.push(aoFim); return; }
      fila = pedidosSonda[chave] = [aoFim];
      var x = new XMLHttpRequest(), pronto = false, comeco = Date.now();
      function fim(r) {
        if (pronto) return; pronto = true; clearTimeout(t);
        try { x.abort(); } catch (e) { /* já parado */ }
        if (r.ms == null) r.ms = Date.now() - comeco;
        r.em = Date.now(); r.url = String(r.url || url).replace(/#.*$/, '') || url;
        delete pedidosSonda[chave]; sondas[chave] = r;
        fila.forEach(function (fn) { try { fn(r); } catch (e) { /* segue para os outros */ } });
      }
      var t = setTimeout(function () { fim({ estado: 'ruim', motivo: 'tempo', url: url }); }, SONDA_MS + 600);
      x.onreadystatechange = function () {
        if (pronto || x.readyState < 2) return;
        var st = x.status, ct = ''; try { ct = String(x.getResponseHeader('Content-Type') || '').toLowerCase(); } catch (e) { /* sem cabeçalho legível */ }
        var final = x.responseURL || url;
        if (st >= 200 && st < 400) {
          if (/text\/html|application\/json|text\/plain|application\/xhtml/.test(ct)) return fim({ estado: 'ruim', motivo: 'nao e video', url: final });
          return fim({ estado: 'ok', url: final });
        }
        if (st >= 400) return fim({ estado: 'ruim', motivo: 'http ' + st, url: final });
        if (x.readyState === 4) {
          // Alguns navegadores entregam o tempo esgotado aqui (status 0) antes do ontimeout.
          if (Date.now() - comeco >= SONDA_MS - 80) return fim({ estado: 'ruim', motivo: 'tempo', url: url });
          return fim({ estado: 'talvez', url: url });
        }
      };
      x.onerror = function () { fim({ estado: 'talvez', url: url }); };
      x.ontimeout = function () { fim({ estado: 'ruim', motivo: 'tempo', url: url }); };
      try { x.open('GET', url, true); x.timeout = SONDA_MS; x.send(); } catch (e) { fim({ estado: 'talvez', url: url }); }
    }
    function sondaFresca(url) {
      var c = sondas['$' + url];
      return c && Date.now() - c.em < SONDA_VALIDA ? c : null;
    }
    function sondaRuim(url) {
      var c = sondaFresca(url);
      return !!c && c.estado === 'ruim';
    }
    function temOutraFonte() {
      for (var i = 0; i < fontes.length; i++) {
        if (i === k || usada[i]) continue;
        if (!sondaRuim(fontes[i].url)) return true;
      }
      return false;
    }
    function podeTrocarAgora() {
      return !vivo && corrida && aberto() && !document.hidden && !comecou && manual !== 'fim' && !pausado &&
        !temImagem();
    }
    /* Filmes e séries: sonda todas as fontes de uma vez (só até os cabeçalhos, sem baixar o vídeo).
       Quem responder primeiro vira candidato; a fonte atual continua tocando e só é trocada se ainda
       não tiver dado imagem. Assim uma fonte morta ou lenta não prende o player por 10 s. */
    function sondarTodas() {
      if (vivo || !fontes.length) return;
      var r = rodada;
      fontes.forEach(function (f, i) {
        if (sondou[i] || usada[i]) return;
        sondou[i] = true;
        sondar(f.url, function (res) {
          if (r !== rodada || vivo || document.hidden || !aberto() || manual === 'fim') return;
          if (!fontes[i] || usada[i]) return;
          if (i !== k) aoResponderOutra(i);
          // A fonte atual tem o próprio tratamento em tocar().
        });
      });
    }
    function aoResponderOutra(i) {
      var c = sondaFresca(fontes[i].url);
      if (!c || c.estado !== 'ok' || visitada[i]) return;
      if (!podeTrocarAgora()) return;
      var falta = GRACE_TROCA - (Date.now() - inicioTentativa);
      if (falta <= 0) { candTroca = -1; return trocarPara(i); }
      if (candTroca === i) return;
      var atual = candTroca >= 0 && fontes[candTroca] ? sondaFresca(fontes[candTroca].url) : null;
      if (atual && atual.estado === 'ok' && atual.ms <= c.ms) return;
      clearTimeout(tTroca); candTroca = i;
      tTroca = setTimeout(function () { conferirTroca(i); }, falta);
    }
    function conferirTroca(i) {
      if (i !== candTroca) return;
      candTroca = -1;
      if (usada[i] || !fontes[i] || !podeTrocarAgora()) return;
      var c = sondaFresca(fontes[i].url);
      if (!c || c.estado !== 'ok') return;
      var falta = GRACE_TROCA - (Date.now() - inicioTentativa);
      if (falta > 0) { candTroca = i; tTroca = setTimeout(function () { conferirTroca(i); }, falta); return; }
      trocarPara(i);
    }
    function trocarPara(i) {
      if (i < 0 || i >= fontes.length || usada[i] || !podeTrocarAgora()) return;
      clearTimeout(tTroca); candTroca = -1;
      k = i;
      var v = ++vez;
      // Fora da pilha do callback, para não desmontar o vídeo no meio de um evento.
      setTimeout(function () { if (aberto() && v === vez) tocar(alvoInicial); }, 0);
    }
    /* Sondagem barrada (CORS/rede) não condena a fonte: o player ainda pode tocá-la. Dá 1,6 s para
       aparecer imagem; se houver outra fonte para tentar, parte para ela sem esperar os 10 s. */
    function agendarTalvez(url, minha) {
      if (avAtivo) return;
      clearTimeout(tTalvez);
      if (vivo || fontes.length < 2) return;
      tTalvez = setTimeout(function () {
        if (minha !== vez || !aberto() || comecou || manual === 'fim') return;
        if (!fontes[k] || fontes[k].url !== url) return;
        if (video && video._erro) { falhou(); return; }
        if (video && video.readyState >= 1) return;
        if (!temOutraFonte()) return;
        ultimoErro = 2; falhou();
      }, GRACE_TALVEZ);
    }
    function tocar(pos, forcado) {
      soltar(); montar();
      comecou = false; manual = false; tAnt = -1; ultimoErro = 0; pausado = false; reserva = false; avFallbackHtml = false;
      clearTimeout(tTalvez); clearTimeout(tTroca); candTroca = -1;
      var f = fontes[k], minha = ++vez;
      inicioTentativa = Date.now(); visitada[k] = true;
      var texto;
      if (vivo) texto = k > 0 ? 'Tentando a fonte ' + (k + 1) + ' de ' + fontes.length + '…'
        : 'Abrindo ' + item.nome + (fontes.length > 1 ? '  ·  fonte ' + (k + 1) + ' de ' + fontes.length : '') + '…';
      else texto = tentadas > 0 ? 'Tentativa ' + Math.min(tentadas + 1, fontes.length) + ' de ' + fontes.length + ' · buscando uma fonte que funcione…'
        : k > 0 && !forcado && corrida ? 'Conectando pela fonte ' + (k + 1) + ' de ' + fontes.length + '…'
        : 'Abrindo ' + (ep ? 'episódio ' + ep.n : item.nome) + (fontes.length > 1 ? '  ·  fonte ' + (k + 1) + ' de ' + fontes.length : '') + '…';
      avisar(texto, 0);
      consertos = 0; doJs = false; desde = 0;
      if (vivo) return abrirFonte(f.url, pos, forcado, minha);
      // O AVPlay da Samsung nao segue o redirecionamento 302 da API do Saimo (API -> R2).
      // Primeiro a sondagem XHR acha o endereco final (assinado) e so entao o AVPlay abre o MP4 direto.
      sondarTodas();
      if (temAvplay()) {
        var ca = sondaFresca(f.url);
        if (ca) {
          if (ca.estado === 'ruim') { ultimoErro = ca.motivo === 'tempo' ? -1 : 4; return falhou(); }
          return abrirFonte(ca.estado === 'ok' && ca.url ? ca.url : f.url, pos, forcado, minha);
        }
        sondar(f.url, function (ra) {
          if (minha !== vez || !aberto() || manual === 'fim') return;
          if (ra.estado === 'ruim') { ultimoErro = ra.motivo === 'tempo' ? -1 : 4; return falhou(); }
          abrirFonte(ra.estado === 'ok' && ra.url ? ra.url : f.url, pos, forcado, minha);
        });
        return;
      }
      var c = sondaFresca(f.url);
      if (c) {
        if (c.estado === 'ruim') { ultimoErro = c.motivo === 'tempo' ? -1 : 4; return falhou(); }
        abrirFonte(c.estado === 'ok' ? c.url : f.url, pos, forcado, minha);
        if (c.estado === 'talvez') agendarTalvez(f.url, minha);
        return;
      }
      // Começa a carregar já pelo endereço original, sem esperar a sondagem; ela corre em paralelo.
      espera = f.url;
      abrirFonte(f.url, pos, forcado, minha);
      sondar(f.url, function (r) {
        if (minha !== vez || !aberto()) return;
        // Se o player já está carregando ou tocando pelo endereço original, não mexe (o redirecionamento funcionou).
        if (comecou || (video && video.readyState >= 1 && !video._erro)) {
          if (espera === f.url) espera = null;
          if (r.estado === 'ruim') sondas['$' + f.url] = { estado: 'ok', url: f.url, em: Date.now(), ms: r.ms };
          return;
        }
        if (espera === f.url) espera = null;
        // Ainda sem imagem: fonte que não responde é pulada; fonte boa com redirecionamento recebe o endereço final.
        if (r.estado === 'ruim') { ultimoErro = r.motivo === 'tempo' ? -1 : 4; return falhou(); }
        if (r.estado === 'ok' && r.url && r.url !== f.url) return abrirFonte(r.url, pos, forcado, minha);
        if (r.estado === 'talvez') {
          if (video && video._erro) { ultimoErro = 2; return falhou(); }
          return agendarTalvez(f.url, minha);
        }
        if (r.estado === 'ok') clearTimeout(tTalvez);
        if (video && video._erro) return falhou();
      });
    }
    function abrirAvplay(url, pos, forcado, minha) {
      var av = window.webapis.avplay;
      pararAv();
      if (!av) return abrirHtml(url, pos, forcado, minha);
      avAtivo = true; avPronto = false; avPausou = false; avPos = pos || 0; avDur = 0;
      avUrlAtual = url || '';
      ultimoErro = 0; if (video) video._erro = false; podeTrocar = false; reserva = false; trocouModo = false; inicio = Date.now();
      marcarAvplay(true);
      limite(vivo ? 15000 : 10000);
      var f = fontes[k] || {};
      try {
        av.open(url);
        try { av.setDisplayRect(0, 0, 1920, 1080); } catch (e1) {}
        try { av.setDisplayMethod('PLAYER_DISPLAY_MODE_AUTO_ASPECT_RATIO'); } catch (e2) {}
        try {
          if (vivo) {
            av.setBufferingParam('PLAYER_BUFFER_FOR_PLAY', 'PLAYER_BUFFER_SIZE_IN_SECOND', 1);
            av.setBufferingParam('PLAYER_BUFFER_FOR_RESUME', 'PLAYER_BUFFER_SIZE_IN_SECOND', 2);
          } else {
            av.setBufferingParam('PLAYER_BUFFER_FOR_PLAY', 'PLAYER_BUFFER_SIZE_IN_SECOND', 3);
            av.setBufferingParam('PLAYER_BUFFER_FOR_RESUME', 'PLAYER_BUFFER_SIZE_IN_SECOND', 5);
          }
        } catch (e3) {}
        var ua = f.ua || f.userAgent || '';
        if (ua) { try { av.setStreamingProperty('USER_AGENT', ua); } catch (e4) {} }
        if (f.referer) { try { av.setStreamingProperty('CUSTOM_MESSAGE', 'Referer: ' + f.referer + '\r\n'); } catch (e5) {} }
        if (f.chave) {
          var partesChave = String(f.chave).split(':');
          if (partesChave.length === 2) {
            try { av.setDrm('CLEARKEY', 'SetProperties', JSON.stringify({ drm_type: 'CLEARKEY', keys: [{ key_id: partesChave[0], key: partesChave[1] }] })); } catch (e6) {}
          }
        }
        av.setListener({
          onbufferingstart: function () {},
          onbufferingcomplete: function () {
            if (minha !== vez || !avAtivo || comecou) return;
            try { if (av.getState && av.getState() === 'PLAYING') marcarTocando(); } catch (e7) {}
          },
          oncurrentplaytime: function (ms) {
            if (minha !== vez || !avAtivo) return;
            avPos = (Number(ms) || 0) / 1000;
            if (!comecou) marcarTocando();
            clearTimeoutSeAndou();
            if (barraVisivel()) pintar();
            if (!vivo && Date.now() - ultimaGravacao > 10000) guardar();
          },
          onstreamcompleted: function () {
            if (minha !== vez || !avAtivo) return;
            if (vivo) avErro(); else acabou();
          },
          onerror: function () {
            if (minha !== vez || !avAtivo) return;
            avErro();
          }
        });
        av.prepareAsync(function () {
          if (minha !== vez || !avAtivo) return;
          avPronto = true;
          try { av.play(); } catch (e8) { avErro(); return; }
          if (pos && !vivo) {
            setTimeout(function () {
              if (minha === vez && avAtivo) {
                try { av.seekTo(Math.round(pos * 1000), function () {}, function () {}); } catch (e9) {}
              }
            }, 900);
          }
          avTimer = setInterval(function () {
            if (minha !== vez || !avAtivo) return;
            try { var d = av.getDuration(); if (!isNaN(d) && d > 0) avDur = d / 1000; } catch (e10) {}
            try { var p = av.getCurrentTime(); if (!isNaN(p)) avPos = p / 1000; } catch (e11) {}
            if (comecou) { clearTimeoutSeAndou(); if (!vivo && Date.now() - ultimaGravacao > 10000) guardar(); if (barraVisivel()) pintar(); }
          }, 700);
        }, function () { if (minha === vez && avAtivo) avErro(); });
      } catch (e12) { avErro(); }
    }
    function avErro() {
      if (!aberto() || manual === 'fim') return;
      var eraAv = avAtivo, posAntes = avPos;
      pararAv();
      if (eraAv && !comecou && !avFallbackHtml) {
        avFallbackHtml = true; ultimoErro = 0;
        return abrirHtml(avUrlAtual || fontes[k].url, alvoInicial, true, vez);
      }
      // Guarda onde o AVPlay estava para a proxima fonte continuar do mesmo ponto.
      if (!vivo && posAntes) alvoInicial = posAntes;
      falhou();
    }
    function abrirFonte(url, pos, forcado, minha) {
      if (temAvplay()) return abrirAvplay(url, pos, forcado, minha);
      return abrirHtml(url, pos, forcado, minha);
    }
    function abrirHtml(url, pos, forcado, minha) {
      ultimoErro = 0; if (video) video._erro = false; marcarAvplay(false);
      if (pos) video.addEventListener('loadedmetadata', function () { video.currentTime = pos; });
      var podeJs = ehHls(url) && window.Hls && Hls.isSupported(), nativo = !!video.canPlayType('application/vnd.apple.mpegurl');
      podeTrocar = podeJs && nativo; trocouModo = !!forcado; inicio = Date.now();
      modo = !podeJs ? 'tv' : !nativo ? 'js' : forcado || melhorModo(url);
      reserva = podeTrocar && !forcado;
      // Com outro player para tentar, a espera é curta. Filmes/séries em MP4: 10 s por fonte (antes eram 30 s).
      limite(reserva ? (vivo ? 7000 : 10000) : vivo ? 15000 : 10000);
      if (modo === 'js') {
        // startLevel 0: começa pela qualidade mais baixa e o hls.js sobe sozinho depois.
        // Buffer maior e folga de 3 segmentos da borda ao vivo: menos travadas. Teto de qualidade: ver abaixo.
        hls = new Hls({ maxBufferLength: 60, backBufferLength: 30, startFragPrefetch: true, startLevel: 0,
          liveSyncDurationCount: 3, capLevelToPlayerSize: true, nudgeMaxRetry: 5 });
        hls.on(Hls.Events.ERROR, function (e, d) { if (!d.fatal || minha !== vez) return;
          // Tropeço no meio: o hls.js retoma sozinho até 3 vezes.
          if (comecou && consertos < 3 && (d.type === 'networkError' || d.type === 'mediaError')) {
            consertos++; limite(15000);
            if (d.type === 'mediaError') hls.recoverMediaError(); else hls.startLoad();
          } else falhou();
        });
        doJs = true; hls.loadSource(url); hls.attachMedia(video);
      } else if (!ehHls(url)) {
        // MP4/MKV direto: o endereço vai no próprio <video>. O <source> criado na hora nem sempre é aceito na Samsung.
        video.src = url; video.load();
      } else {
        var s = el('source'); s.src = url; s.type = 'application/vnd.apple.mpegurl';
        s.addEventListener('error', function () { if (minha === vez) falhou(); });
        video.appendChild(s); video.load();
      }
      tentarTocar();
    }
    function encerrarFontes() {
      manual = 'fim'; soltar();
      clearTimeout(tTroca); clearTimeout(tTalvez); candTroca = -1;
      fontes.forEach(function (f) { delete sondas['$' + f.url]; });   // ao tentar de novo (OK), sonda tudo de novo
      sondou = {};
      var motivo = ultimoErro === -1 ? 'o servidor demorou para responder'
        : ultimoErro === 2 ? 'falha de rede'
        : ultimoErro === 3 ? 'o vídeo não pôde ser decodificado'
        : ultimoErro === 4 ? 'endereço ou formato não aceito pela TV' : '';
      avisar(vivo ? 'Sem sinal neste canal  ·  ▲ ▼ outro canal  ·  OK tenta de novo'
        : 'Não foi possível abrir' + (motivo ? ' (' + motivo + ')' : '') + '  ·  OK tenta de novo', 0);
    }
    /* Escolhe a próxima fonte do filme/série. Se alguma já respondeu que tem vídeo, vai direto na mais
       rápida; senão segue a ordem, pulando as que a sonda já reprovou. */
    function avancar(pos) {
      var escolhida = -1, melhor = Infinity, i, j, n, c, p;
      for (i = 0; i < fontes.length; i++) {
        if (usada[i]) continue;
        c = sondaFresca(fontes[i].url);
        if (c && c.estado === 'ok') {
          p = c.ms == null ? 99999 : c.ms;
          if (p < melhor) { melhor = p; escolhida = i; }
        }
      }
      if (escolhida < 0) {
        for (n = 1; n <= fontes.length; n++) {
          j = (k + n) % fontes.length;
          if (usada[j]) continue;
          if (sondaRuim(fontes[j].url)) {
            usada[j] = true; tentadas++;
            anotarVod(fontes[j].url, false);
            delete sondas['$' + fontes[j].url];
            continue;
          }
          escolhida = j; break;
        }
      }
      if (escolhida < 0) return encerrarFontes();
      k = escolhida;
      var v = vez;
      // Fora da pilha do evento de erro, para não desmontar o vídeo dentro dele.
      setTimeout(function () { if (aberto() && v === vez) tocar(pos); }, 0);
    }
    function falhou() {
      if (!aberto() || manual === 'fim') return;
      var pos = vivo ? 0 : (posAgora() || alvoInicial);
      alvoInicial = pos;
      vez++; clearTimeout(tLimite); clearTimeout(tTalvez); clearTimeout(tTroca); candTroca = -1; espera = null;
      if (fontes[k]) delete sondas['$' + fontes[k].url];
      if (reserva && !comecou) {
        reserva = false;
        var w = vez; setTimeout(function () { if (aberto() && w === vez) tocar(pos, outro(modo)); }, 0);
        return;
      }
      // Já estava tocando: reabre a mesma fonte até 3 vezes (ao vivo) ou 1 vez (filme/série) antes de trocar, como no Android.
      var maxReab = vivo ? 3 : 1;
      if (comecou && Date.now() - desde > 60000) reaberturas = 0;
      if (comecou && reaberturas < maxReab) {
        var z = vez, pausa = reaberturas++ * 2000;
        avisar('Reconectando…', 0);
        setTimeout(function () { if (aberto() && z === vez) tocar(pos); }, pausa);
        return;
      }
      if (!comecou && reaberturas && reaberturas < maxReab) {
        var y = vez, tempo = reaberturas++ * 2000;
        avisar('Reconectando…', 0);
        setTimeout(function () { if (aberto() && y === vez) tocar(pos); }, tempo);
        return;
      }
      reaberturas = 0;
      if (vivo) {
        tentadas++;
        if (tentadas >= fontes.length) return encerrarFontes();
        k = (k + 1) % fontes.length;
        // Fora da pilha do evento de erro, para não desmontar o vídeo dentro dele.
        var v = vez; setTimeout(function () { if (aberto() && v === vez) tocar(pos); }, 0);
        return;
      }
      if (fontes[k] && !comecou) anotarVod(fontes[k].url, false);
      if (fontes[k]) usada[k] = true;
      tentadas++;
      avancar(pos);
    }
    var alvoInicial = 0, reserva = false, reaberturas = 0, desde = 0, consertos = 0, doJs = false;   // reserva: a fonte atual ainda pode ser tentada pelo outro player
    function iniciar(pos, qual) {
      if (!aberto()) focoP = foco;
      rodada++; clearTimeout(tTroca); clearTimeout(tTalvez); candTroca = -1;
      sondou = {}; visitada = {}; usada = {}; corrida = true;
      fontes.forEach(function (f) { delete sondas['$' + f.url]; });
      k = Math.max(0, qual || 0); reaberturas = 0; tentadas = 0; alvoInicial = pos || 0; alvoBusca = null; ultimaGravacao = Date.now();
      mostrar(tela, true); tocar(pos);
    }
    function tocarCanal(it, l) {
      if (!it.fontes.length) return avisar('Canal sem fonte compatível');
      vivo = true; item = it; ep = null; lista = l; fontes = it.fontes; iniciar(0, fontes.map(function (f) { return f.url; }).indexOf(fonteBoa[it.id])); mostrarFaixa();
    }
    function tocarVod(it, e, pos) {
      if (it.tipo === 'serie' && !e) return;
      vivo = false; item = it; ep = e || null;
      fontes = L.ordenarFontes(L.naVersao((e || it).fontes, versao), temposVod);
      if (!fontes.length) return avisar('Sem fonte compatível');
      iniciar(pos);
    }
    /* Depois que o canal começa, busca só o endereço (playlist) do próximo da lista.
       Assim, ao trocar de canal, a conexão com o servidor já está quente. Não toca nada. */
    function precarregarProximo() {
      var n = lista.length;
      if (n < 2 || !item) return;
      var prox = lista[(lista.indexOf(item) + 1) % n];
      if (!prox || !prox.fontes || !prox.fontes.length) return;
      var u = fonteBoa[prox.id] || prox.fontes[0].url;
      if (!u) return;
      var x = new XMLHttpRequest();
      x.open('GET', u, true); x.timeout = 8000;
      x.onload = x.onerror = x.ontimeout = function () {};
      x.send();
    }
    function mostrarFaixa() {
      var i = lista.indexOf(item), n = lista.length;
      limpar(faixa);
      if (n > 1) faixa.appendChild(el('div', 'uma', '▲  ' + lista[(i - 1 + n) % n].nome));
      por(faixa, por(el('div', 'at uma'), el('span', 'selo vivo', 'AO VIVO'), document.createTextNode(item.nome)));
      if (n > 1) faixa.appendChild(el('div', 'uma', '▼  ' + lista[(i + 1) % n].nome));
      mostrar(faixa, true); clearTimeout(tFaixa); tFaixa = setTimeout(function () { mostrar(faixa, false); }, 4000);
    }
    function zapear(d) {
      if (lista.length < 2) return;
      item = lista[(lista.indexOf(item) + d + lista.length) % lista.length];
      vez++; soltar(); mostrarFaixa(); avisar('');
      // Segurando ▲ ▼ só o canal em que parar é aberto.
      clearTimeout(tZap); tZap = setTimeout(function () { if (aberto()) tocarCanal(item, lista); }, 300);
    }
    function trocar(d) {
      if (fontes.length < 2) return avisar('Este item só tem uma fonte');
      var pos = vivo ? 0 : (posAgora() || alvoInicial);
      // Escolha manual: não deixa a corrida automática puxar de volta para outra fonte enquanto carrega.
      corrida = false; usada = {}; clearTimeout(tTroca); candTroca = -1;
      k = (k + d + fontes.length) % fontes.length; tentadas = 0; reaberturas = 0; tocar(pos);
    }
    function barraVisivel() { return !pc.classList.contains('oculto'); }
    function mostrarBarra(fixa) {
      tit.textContent = item.nome;
      sub.textContent = (ep ? 'T' + ep.t + ' · ' + ep.n + '. ' + ep.nome : subtitulo(item)) + (fontes.length > 1 ? '  ·  Fonte ' + (k + 1) + ' de ' + fontes.length : '');
      dica.textContent = vivo ? 'OK pausa  ·  ◀ ▶ troca a fonte  ·  ▲ ▼ troca o canal' : 'OK pausa  ·  ◀ ▶ avança  ·  ▼ áudio e legenda' + (fontes.length > 1 ? '  ·  ▲ troca a fonte' : '');
      mostrar(pc, true); pintar(); clearTimeout(tBarra);
      if (!fixa) tBarra = setTimeout(function () { if (!pausadoAgora()) mostrar(pc, false); }, 4500);
    }
    function pintar() {
      if (!barraVisivel()) return;
      var d = durAgora(), t = alvoBusca != null ? alvoBusca : posAgora();
      bar.parentNode.style.display = vivo ? 'none' : '';
      tm.textContent = vivo ? '' : L.tempo(t) + ' / ' + (isFinite(d) && d ? L.tempo(d) : '--:--');
      bar.style.width = isFinite(d) && d ? 100 * t / d + '%' : '0';
    }
    function buscar(s) {
      var d = durAgora();
      if (!comecou || !isFinite(d) || !d) return mostrarBarra();
      if (alvoBusca == null) { alvoBusca = posAgora(); passos = 0; }
      passos++;
      alvoBusca = Math.max(0, Math.min(d - 5, alvoBusca + s * (passos > 20 ? 120 : passos > 8 ? 60 : 10)));
      mostrarBarra(); clearTimeout(tBusca);
      tBusca = setTimeout(function () {
        if (alvoBusca != null) {
          if (avAtivo) { try { window.webapis.avplay.seekTo(Math.round(alvoBusca * 1000), function () {}, function () {}); } catch (e) {} avPos = alvoBusca; }
          else video.currentTime = alvoBusca;
        }
        alvoBusca = null;
      }, 500);
    }
    function ok() {
      if (manual === 'fim') {
        pausado = false;
        if (vivo) { tentadas = 0; reaberturas = 0; return tocar(alvoInicial); }
        return iniciar(alvoInicial);
      }
      if (pausadoAgora()) {
        pausado = false;
        if (avAtivo) { avPausou = false; try { window.webapis.avplay.play(); } catch (e1) {} }
        else tentarTocar();
        mostrarBarra();
      } else {
        pausado = true;
        if (avAtivo) { avPausou = true; try { window.webapis.avplay.pause(); } catch (e2) {} }
        else video.pause();
        mostrarBarra(true); guardar();
      }
    }
    function guardar() {
      if (vivo || !comecou) return;
      var t = posAgora(), d = durAgora(); d = isFinite(d) ? d : 0;
      ultimaGravacao = Date.now();
      if (!t || t < 30) return;
      tirarContinuar(item.id);
      if (d && t > d * 0.95) return;
      continuar.unshift({ id: item.id, ep: ep ? { t: ep.t, n: ep.n } : null, pos: Math.floor(t), dur: Math.floor(d) });
      continuar = continuar.slice(0, 40); gravar('continuar', continuar);
      lembrar(item);
    }
    function acabou() {
      tirarContinuar(item.id);
      var i = ep ? item.eps.indexOf(ep) : -1;
      if (ep && item.eps[i + 1]) return tocarVod(item, item.eps[i + 1], 0);
      fechar();
    }
    function fechar() {
      guardar(); vez++; rodada++; clearTimeout(tTroca); clearTimeout(tTalvez); candTroca = -1;
      clearTimeout(tZap); clearTimeout(tBusca); clearTimeout(tBarra);
      fecharPainel(); soltar(); mostrar(tela, false); limpar(tela); avisar('');
      if (detalheAtual) abrirDetalhe(detalheAtual);
      else { focoAntes = focoP; voltarAoFoco(); }
    }
    /* Áudio e legenda: as faixas do HLS (hls.js) ou as que a TV expõe no <video>. */
    function abrirPainel() {
      if (avAtivo) return avisar('Use o controle da TV para trocar as faixas');
      var p = el('div'); p.id = 'painel';
      function grupo(titulo, faixas) { if (faixas.length) { por(p, el('div', 'rotulo', titulo)); faixas.forEach(function (f) { p.appendChild(f); }); } }
      function op(nome, marcada, acao) { return focavel(el('div', 'opcao uma' + (marcada ? ' marcada' : ''), (marcada ? '✓ ' : '') + nome), function () { acao(); fecharPainel(); mostrarBarra(); }); }
      function nomeDe(f, i) { return f.name || f.label || f.language || f.lang || 'Faixa ' + (i + 1); }
      var aud = [], leg = [], i, a = video.audioTracks || [], x = video.textTracks || [];
      if (hls) {
        hls.audioTracks.forEach(function (f, n) { aud.push(op(nomeDe(f, n), n === hls.audioTrack, function () { hls.audioTrack = n; })); });
        hls.subtitleTracks.forEach(function (f, n) { leg.push(op(nomeDe(f, n), n === hls.subtitleTrack, function () { hls.subtitleTrack = n; hls.subtitleDisplay = true; })); });
        if (leg.length) leg.unshift(op('Sem legenda', hls.subtitleTrack < 0, function () { hls.subtitleTrack = -1; }));
      } else {
        for (i = 0; i < a.length; i++) (function (n) { aud.push(op(nomeDe(a[n], n), a[n].enabled, function () { for (var z = 0; z < a.length; z++) a[z].enabled = z === n; })); })(i);
        var ligada = false;
        for (i = 0; i < x.length; i++) (function (n) { var on = x[n].mode === 'showing'; ligada = ligada || on; leg.push(op(nomeDe(x[n], n), on, function () { for (var z = 0; z < x.length; z++) x[z].mode = z === n ? 'showing' : 'disabled'; })); })(i);
        if (leg.length) leg.unshift(op('Sem legenda', !ligada, function () { for (var z = 0; z < x.length; z++) x[z].mode = 'disabled'; }));
      }
      grupo('Áudio', aud); grupo('Legenda', leg);
      if (!aud.length && !leg.length) return avisar('Este vídeo não tem outras faixas de áudio ou legenda');
      tela.appendChild(p); focar(p.querySelector('.marcada') || p.querySelector('.f'));
    }
    function fecharPainel() { var p = $('painel'); if (p) p.parentNode.removeChild(p); }
    function tecla(c) {
      if ($('painel')) { if (c === T.VOLTAR) fecharPainel(); return c === T.VOLTAR; }
      if (c === T.VOLTAR || c === T.PARAR) {
        if (c === T.VOLTAR && !vivo && barraVisivel() && !pausadoAgora()) { mostrar(pc, false); return true; }
        fechar(); return true;
      }
      if (c === T.OK) { ok(); return true; }
      if (c === T.PLAY) { if (pausadoAgora() || manual === 'fim') ok(); return true; }
      if (c === T.PAUSA) { if (!pausadoAgora()) ok(); return true; }
      if (vivo) {
        if (c === T.CIMA || c === T.CHMAIS) zapear(-1);
        else if (c === T.BAIXO || c === T.CHMENOS) zapear(1);
        else if (c === T.ESQ) trocar(-1);
        else if (c === T.DIR) trocar(1);
        return true;
      }
      if (c === T.ESQ || c === T.RECUAR) buscar(-1);
      else if (c === T.DIR || c === T.AVANCAR) buscar(1);
      else if (c === T.BAIXO) { if (barraVisivel()) abrirPainel(); else mostrarBarra(); }
      else if (c === T.CIMA) { if (barraVisivel() && fontes.length > 1) trocar(1); else mostrarBarra(); }
      return true;
    }
    // Ao sair para outro app a TV toma o decodificador: guarda a posição e reabre na volta.
    document.addEventListener('visibilitychange', function () {
      if (!aberto()) return;
      if (document.hidden) { guardar(); alvoInicial = vivo ? 0 : (posAgora() || alvoInicial); vez++; soltar(); }
      else {
        // A TV pode ter cortado a rede em segundo plano; não deixa uma sondagem antiga condenar a fonte atual.
        if (fontes[k]) delete sondas['$' + fontes[k].url];
        tentadas = 0; tocar(alvoInicial);
      }
    });
    return { aberto: aberto, tocarCanal: tocarCanal, tocarVod: tocarVod, tecla: tecla, ok: ok, video: function () { return video; } };
  })();

  /* ------------------------------------------------------------ teclas */
  var okAlvo = null, okTempo, okLongo = false;
  document.addEventListener('keydown', function (ev) {
    var c = SAMSUNG[ev.keyCode] || ev.keyCode;
    if (c === PLAY_PAUSA) c = P.aberto() ? T.OK : 0;
    if (c === 27 || (c === 8 && document.activeElement.tagName !== 'INPUT')) c = T.VOLTAR;   // teclado, no simulador
    var at = document.activeElement;
    if (at && at.tagName === 'INPUT') {
      if (c === T.OK) { at.blur(); if (at.aoEnviar) at.aoEnviar(); okAlvo = null; ev.preventDefault(); }
      else if (c === T.CIMA || c === T.BAIXO) { at.blur(); focar(at); mover(c); ev.preventDefault(); }
      else if (c === T.VOLTAR) { at.blur(); focar(at); ev.preventDefault(); }
      return;
    }
    if (P.aberto() && P.tecla(c) && !($('painel') && c !== T.VOLTAR && c !== T.BAIXO)) { okAlvo = null; ev.preventDefault(); return; }
    if (c === T.OK) {
      ev.preventDefault();
      if (okAlvo || ev.repeat) return;
      okAlvo = foco; okLongo = false;
      okTempo = setTimeout(function () { if (okAlvo && okAlvo.aoSegurar) { okLongo = true; okAlvo.aoSegurar(); } }, 700);
    } else if (c >= 37 && c <= 40) { ev.preventDefault(); mover(c); }
    else if (c === T.VOLTAR) { ev.preventDefault(); voltar(); }
  });
  document.addEventListener('keyup', function (ev) {
    if ((SAMSUNG[ev.keyCode] || ev.keyCode) !== T.OK || !okAlvo) return;
    clearTimeout(okTempo);
    var a = okAlvo; okAlvo = null;
    if (!okLongo && a.aoOk && a === foco) a.aoOk();
  });
  function voltar() {
    if (!$('detalhe').classList.contains('oculto')) return fecharDetalhe();
    if (!tem(foco, $('rail'))) return focar(secao.item);
    if (secao.id !== 'inicio') return irPara('inicio');
    if (window.tizen && tizen.application) return tizen.application.getCurrentApplication().exit();
    var so = window.webOSSystem || window.PalmSystem;
    if (so && so.platformBack) so.platformBack(); else window.close();
  }

  /* ------------------------------------------------------------ partida */
  montarMenu();
  if (config) {
    carregando = true;
    irPara('inicio');
    carregar(config, function (novos) {
      receber(novos);
      fimCarregando();
      // Quem já entrou em Ajustes ou está digitando não perde a tela.
      if (secao.id !== 'ajustes' && document.activeElement.tagName !== 'INPUT') {
        var dentro = !tem(foco, $('rail'));
        desenhar(); if (dentro) entrar();
      }
    }, function (m) { carregando = false; erroLista = 'Não foi possível abrir a lista: ' + m + '. Confira em Ajustes.'; fimCarregando(); if (secao.id !== 'ajustes') desenhar(); });
  } else { fimCarregando(); irPara('ajustes'); entrar(); }
})();
