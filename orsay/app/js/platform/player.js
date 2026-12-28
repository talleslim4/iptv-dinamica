/* Minha TV - motor de reproducao para Samsung Orsay (Legacy Platform).
 *
 * Backends, em ordem de preferencia:
 *   1. INFOLINK-PLAYER  (<object id="pluginPlayer" classid="clsid:SAMSUNG-INFOLINK-PLAYER">)
 *   2. SEF              (<object id="pluginSEF" classid="clsid:SAMSUNG-INFOLINK-SEF">)
 *   3. HTML5 <video>    SOMENTE fora da TV (previa de interface em navegador/desktop).
 *      Na TV nunca ha queda silenciosa para HTML5: se os plugins Legacy faltarem, o player avisa erro.
 *
 * Nao usa webapis.avplay, Tizen, hls.js, MSE, Promise ou classList. ES5 de proposito.
 *
 * Ciclo de uma sessao (INFOLINK):
 *   liga callbacks nomeados em window.MinhaTVPlayer (nomes unicos por sessao; callbacks de sessoes
 *   antigas viram funcoes vazias) -> InitPlayer(url) -> SetDisplayArea(0,0,960,540) -> StartPlayback(0)
 *   OnBufferingComplete / primeiro OnCurrentPlayTime  -> "pronto"
 *   OnCurrentPlayTime (ms) -> aoTempo(ms) ; OnStreamInfoReady -> GetDuration() (ms) -> aoDuracao(ms)
 *   OnRenderingComplete (fim do stream) -> aoFim
 *   OnConnectionFailed/OnNetworkDisconnected/OnStreamNotFound/OnRenderError/OnAuthenticationFailed -> aoErro(motivo)
 *   parar(): desativa a sessao, troca os callbacks por funcoes vazias e chama Stop().
 *   Ao vivo:  url HLS + "|HLSSLIDING|COMPONENT=HLS" ; VOD (filme/serie): url HLS + "|COMPONENT=HLS".
 */
(function (raiz) {
  'use strict';

  var EVENTOS_SEF = { CONNECTION_FAILED: 1, AUTHENTICATION_FAILED: 2, STREAM_NOT_FOUND: 3, NETWORK_DISCONNECTED: 4,
    RENDER_ERROR: 6, RENDERING_START: 7, RENDERING_COMPLETE: 8, STREAM_INFO_READY: 9, DECODING_COMPLETE: 10,
    BUFFERING_START: 11, BUFFERING_COMPLETE: 12, BUFFERING_PROGRESS: 13, CURRENT_PLAYBACK_TIME: 14 };
  var AREAS = { cheia: [0, 0, 960, 540], osd: [140, 0, 680, 383] };

  function ehHls(url, vivo) {
    url = String(url || '');
    if (/\.m3u8(\?|$|#)/i.test(url)) return true;
    if (vivo && !/\.(ts|mp4|mkv|webm|flv|mp3|aac)($|\?|#)/i.test(url)) return true;
    return false;
  }
  /* Sufixos usados pelos players Legacy (Emby/SamsungSmartTV e BBC bigscreen-player) para HLS. */
  function prepararUrl(url, vivo) {
    url = String(url || '');
    if (!url || url.indexOf('|') >= 0) return url;
    if (!ehHls(url, vivo)) return url;
    return url + (vivo ? '|HLSSLIDING|COMPONENT=HLS' : '|COMPONENT=HLS');
  }

  function criar(win, opcoes) {
    win = win || {};
    opcoes = opcoes || {};
    var doc = win.document || null;
    var registry = opcoes.registry || win.MinhaTVPlayer || (win.MinhaTVPlayer = {});
    var LIMITE = Number(opcoes.limiteAbertura) > 0 ? Number(opcoes.limiteAbertura) : 20000;
    var emTV = typeof opcoes.emTV === 'function' ? opcoes.emTV : function () {
      try { return !!(win.OrsayTV && win.OrsayTV.emTV && win.OrsayTV.emTV()); } catch (e) { return false; }
    };
    var proxId = 0, atual = null, areaAtual = 'cheia', tela = null, videoHtml5 = null, bufConfigurado = false;
    var diag = { eventos: [], ultimaUrl: '', ultimoErro: '' };

    function log(msg) {
      msg = String(msg);
      diag.eventos.push(msg);
      if (diag.eventos.length > 40) diag.eventos.shift();
      if (typeof opcoes.aoLog === 'function') { try { opcoes.aoLog(msg); } catch (e) { /* log nao derruba o player */ } }
    }
    function erroTxt(e) { return String((e && e.message) || e); }
    function ignorar() {}
    function isAtiva(s) { return !!s && s.ativa && s === atual; }
    function elemento(id) { try { return doc && doc.getElementById ? doc.getElementById(id) : null; } catch (e) { return null; } }
    function tem(obj, nome) { try { return !!(obj && obj[nome] !== undefined && obj[nome] !== null); } catch (e) { return false; } }
    function plugin(id) { return elemento(id); }

    function detectar() {
      var p = plugin('pluginPlayer');
      if (tem(p, 'InitPlayer') && tem(p, 'StartPlayback') && tem(p, 'Stop')) return { nome: 'infolink', plugin: p };
      var s = plugin('pluginSEF');
      if (tem(s, 'Open') && tem(s, 'Execute') && tem(s, 'Close')) return { nome: 'sef', plugin: s };
      if (!emTV() && doc && doc.createElement) return { nome: 'html5', plugin: null };
      return { nome: 'nenhum', plugin: null };
    }

    function notificar(s, nome, a, b) {
      if (!isAtiva(s)) return;
      var cb = s.cb && s.cb[nome];
      if (typeof cb === 'function') {
        try { cb(a, b); } catch (e) { log('callback ' + nome + ': ' + erroTxt(e)); }
      }
    }
    function nomeCb(s, nome, fn) {
      var chave = 's' + s.id + '_' + nome;
      registry[chave] = function (a, b) {
        if (!isAtiva(s) || s.ignorarEventos) return;
        try { fn(a, b); } catch (e) { log('evento ' + nome + ': ' + erroTxt(e)); }
      };
      s.chaves.push(chave);
      return 'MinhaTVPlayer.' + chave;
    }

    /* ------------------------------------------------------------ areas do plano de video */
    function aplicarArea(s, plugin, backend) {
      var a = AREAS[areaAtual] || AREAS.cheia;
      try {
        if (backend === 'infolink') { if (tem(plugin, 'SetDisplayArea')) plugin.SetDisplayArea(a[0], a[1], a[2], a[3]); }
        else if (backend === 'sef') { plugin.Execute('SetDisplayArea', a[0], a[1], a[2], a[3]); }
      } catch (e) { log('SetDisplayArea: ' + erroTxt(e)); }
    }
    /* 'cheia' = tela toda (960x540 no plano do player); 'osd' = 16:9 menor no topo, deixando a faixa de baixo livre. */
    function area(modo) {
      areaAtual = (modo === 'osd') ? 'osd' : 'cheia';
      var s = atual;
      if (!s) return;
      if (s.backend === 'infolink' || s.backend === 'sef') aplicarArea(s, s.plugin, s.backend);
    }

    /* ------------------------------------------------------------ estados da sessao */
    function atualizarInfo(s) {
      var d = 0;
      try {
        if (s.backend === 'infolink' && tem(s.plugin, 'GetDuration')) d = Number(s.plugin.GetDuration());
        else if (s.backend === 'sef' && tem(s.plugin, 'Execute')) d = Number(s.plugin.Execute('GetDuration'));
      } catch (e) { d = 0; }
      if (isFinite(d) && d > 0) {
        s.duracao = d;
        notificar(s, 'aoDuracao', d);
      }
    }
    function marcarPronto(s) {
      if (!isAtiva(s) || s.pronto) return;
      s.pronto = true; s.pausado = false; s.estado = 'tocando';
      clearTimeout(s.watchdog); s.watchdog = null;
      log('pronto (' + s.backend + ')');
      atualizarInfo(s);
      if (!isAtiva(s)) return;
      notificar(s, 'aoPronto');
    }
    function tempoRecebido(s, ms) {
      ms = Number(ms);
      if (!isFinite(ms) || ms < 0) return;
      if (!s.pronto) { if (ms > 0) marcarPronto(s); else return; }
      if (!isAtiva(s)) return;
      s.tempo = ms;
      notificar(s, 'aoTempo', ms);
    }
    function finalizarFim(s) {
      if (!isAtiva(s)) return;
      s.estado = 'fim';
      log('fim do stream (' + s.backend + ')');
      notificar(s, 'aoFim');
      if (atual === s) parar();   // o app nao trocou de sessao: para para nao receber eventos periodicos
    }
    function dispararErro(s, motivo, detalhe) {
      if (!isAtiva(s)) return;
      s.estado = 'erro'; diag.ultimoErro = motivo;
      log('erro ' + motivo + (detalhe ? ': ' + detalhe : ''));
      notificar(s, 'aoErro', motivo, detalhe || '');
      if (atual === s) parar();
    }
    function armarWatchdog(s) {
      clearTimeout(s.watchdog);
      s.watchdog = setTimeout(function () {
        s.watchdog = null;
        if (!isAtiva(s) || s.pronto) return;
        dispararErro(s, 'tempo', 'sem imagem em ' + LIMITE + ' ms');
      }, LIMITE);
    }

    /* ------------------------------------------------------------ backend INFOLINK Player */
    function ligarInfolink(s, p) {
      p.OnBufferingStart = nomeCb(s, 'OnBufferingStart', function () { notificar(s, 'aoBuffer', -1); });
      p.OnBufferingProgress = nomeCb(s, 'OnBufferingProgress', function (pct) { notificar(s, 'aoBuffer', Number(pct)); });
      p.OnBufferingComplete = nomeCb(s, 'OnBufferingComplete', function () { marcarPronto(s); });
      p.OnStreamInfoReady = nomeCb(s, 'OnStreamInfoReady', function () { atualizarInfo(s); });
      p.OnCurrentPlayTime = nomeCb(s, 'OnCurrentPlayTime', function (ms) { tempoRecebido(s, ms); });
      p.OnRenderingComplete = nomeCb(s, 'OnRenderingComplete', function () { finalizarFim(s); });
      p.OnConnectionFailed = nomeCb(s, 'OnConnectionFailed', function () { dispararErro(s, 'conexao', 'OnConnectionFailed'); });
      p.OnNetworkDisconnected = nomeCb(s, 'OnNetworkDisconnected', function () { dispararErro(s, 'conexao', 'OnNetworkDisconnected'); });
      p.OnAuthenticationFailed = nomeCb(s, 'OnAuthenticationFailed', function () { dispararErro(s, 'auth', 'OnAuthenticationFailed'); });
      p.OnRenderError = nomeCb(s, 'OnRenderError', function (code) { dispararErro(s, 'render', 'OnRenderError ' + code); });
      p.OnStreamNotFound = nomeCb(s, 'OnStreamNotFound', function () { dispararErro(s, 'nao-encontrado', 'OnStreamNotFound'); });
      p.OnResolutionChanged = nomeCb(s, 'OnResolutionChanged', function (w, h) { log('resolucao ' + w + 'x' + h); });
    }

    function limparCallbacks(s) {
      var i;
      for (i = 0; i < s.chaves.length; i++) registry[s.chaves[i]] = ignorar;
      s.chaves = [];
    }
    /* Se o INFOLINK recusar o inicio (InitPlayer/StartPlayback disserem 0/false), tenta o SEF na mesma sessao
     * antes de entregar erro ao app. Erros durante a reproducao continuam indo para o failover de fontes. */
    function trocarParaSef(s, motivo) {
      if (!isAtiva(s) || s.tentouSef) return false;
      var sef = plugin('pluginSEF');
      if (!tem(sef, 'Open') || !tem(sef, 'Execute') || !tem(sef, 'Close')) return false;
      s.tentouSef = true;
      log('INFOLINK recusou (' + motivo + '); tentando SEF');
      try { if (s.plugin && tem(s.plugin, 'Stop')) s.plugin.Stop(); } catch (e) { /* ignora */ }
      limparCallbacks(s);
      s.backend = 'sef'; s.plugin = sef; s.sefAberto = false; s.sefModo = '';
      iniciarSef(s);
      return true;
    }

    function iniciarInfolink(s) {
      var p = s.plugin;
      ligarInfolink(s, p);
      if (!isAtiva(s)) return;
      if (!bufConfigurado) {
        bufConfigurado = true;
        try { if (tem(p, 'SetTotalBufferSize')) p.SetTotalBufferSize(40 * 1024 * 1024); }
        catch (e0) { log('SetTotalBufferSize: ' + erroTxt(e0)); }
      }
      try {
        var r, usouResume = false;
        if (s.posInicial > 0 && tem(p, 'ResumePlay')) {
          aplicarArea(s, p, 'infolink');
          r = p.ResumePlay(s.urlPlayer, s.posInicial);
          log('ResumePlay(' + s.posInicial + 's) => ' + r);
          if (!isAtiva(s)) return;
          if (r === false || r === 0) {
            log('ResumePlay recusou; tentando InitPlayer + StartPlayback na posicao');
          } else usouResume = true;
        }
        if (!usouResume) {
          r = p.InitPlayer(s.urlPlayer);
          log('InitPlayer => ' + r);
          if (!isAtiva(s)) return;
          if (r === false || r === 0) {
            if (!trocarParaSef(s, 'InitPlayer recusou')) dispararErro(s, 'init', 'InitPlayer recusou');
            return;
          }
          aplicarArea(s, p, 'infolink');
          if (!isAtiva(s)) return;
          var alvo = s.posInicial > 0 ? s.posInicial : 0;
          r = p.StartPlayback(alvo);
          log('StartPlayback(' + alvo + ') => ' + r);
          if (!isAtiva(s)) return;
          if (r === false || r === 0) {
            if (!trocarParaSef(s, 'StartPlayback recusou')) dispararErro(s, 'inicio', 'StartPlayback recusou');
            return;
          }
        }
      } catch (e) { log('iniciarInfolink: ' + erroTxt(e)); dispararErro(s, 'excecao', erroTxt(e)); return; }
      armarWatchdog(s);
    }

    /* ------------------------------------------------------------ backend SEF */
    function eventoSef(s, tipo, param) {
      switch (tipo) {
        case EVENTOS_SEF.CONNECTION_FAILED: case EVENTOS_SEF.NETWORK_DISCONNECTED:
          dispararErro(s, 'conexao', 'SEF evento ' + tipo); break;
        case EVENTOS_SEF.AUTHENTICATION_FAILED: dispararErro(s, 'auth', 'SEF AuthenticationFailed'); break;
        case EVENTOS_SEF.STREAM_NOT_FOUND: dispararErro(s, 'nao-encontrado', 'SEF StreamNotFound'); break;
        case EVENTOS_SEF.RENDER_ERROR: dispararErro(s, 'render', 'SEF RenderError ' + param); break;
        case EVENTOS_SEF.RENDERING_COMPLETE: finalizarFim(s); break;
        case EVENTOS_SEF.STREAM_INFO_READY: atualizarInfo(s); break;
        case EVENTOS_SEF.BUFFERING_START: notificar(s, 'aoBuffer', -1); break;
        case EVENTOS_SEF.BUFFERING_COMPLETE: marcarPronto(s); break;
        case EVENTOS_SEF.BUFFERING_PROGRESS: notificar(s, 'aoBuffer', Number(param)); break;
        case EVENTOS_SEF.CURRENT_PLAYBACK_TIME: tempoRecebido(s, param); break;
        default: break;
      }
    }
    function iniciarSef(s) {
      var p = s.plugin;
      try {
        if (ehHls(s.url, s.vivo)) { p.Open('StreamingPlayer', '1.0', 'StreamingPlayer'); s.sefModo = 'StreamingPlayer'; }
        else { p.Open('Player', '1.010', 'Player'); s.sefModo = 'Player'; }
        s.sefAberto = true;
      } catch (e) { return dispararErro(s, 'excecao', 'SEF Open: ' + erroTxt(e)); }
      p.OnEvent = function (tipo, param) {
        if (!isAtiva(s) || s.ignorarEventos) return;
        try { eventoSef(s, Number(tipo), param); } catch (e1) { log('SEF OnEvent: ' + erroTxt(e1)); }
      };
      try { p.Execute('SetDisplayArea', AREAS[areaAtual][0], AREAS[areaAtual][1], AREAS[areaAtual][2], AREAS[areaAtual][3]); }
      catch (e2) { /* SEF pode nao expor SetDisplayArea via Execute; segue com a area padrao */ }
      try {
        var r = p.Execute('InitPlayer', s.urlPlayer);
        log('SEF InitPlayer (' + s.sefModo + ') => ' + r);
        if (!isAtiva(s)) return;
        if (r === 0 || r === false || r === -1) return dispararErro(s, 'init', 'SEF InitPlayer retorno ' + r);
        var t = p.Execute('StartPlayback', s.posInicial > 0 ? s.posInicial : 0);
        log('SEF StartPlayback => ' + t);
        if (!isAtiva(s)) return;
        if (t === 0 || t === false || t === -1) return dispararErro(s, 'inicio', 'SEF StartPlayback retorno ' + t);
      } catch (e3) { dispararErro(s, 'excecao', 'SEF: ' + erroTxt(e3)); return; }
      armarWatchdog(s);
    }

    /* ------------------------------------------------------------ backend HTML5 (so previa no navegador) */
    function pararVideo(s) {
      var v = s && s.video;
      if (!v) return;
      try {
        v.onplaying = v.ontimeupdate = v.ondurationchange = v.onloadedmetadata = null;
        v.onwaiting = v.onended = v.onerror = v.onpause = null;
      } catch (e0) { /* ignora */ }
      try { v.pause(); } catch (e1) { /* ignora */ }
      try { v.removeAttribute('src'); v.load(); } catch (e2) { /* ignora */ }
      try { v.style.display = 'none'; } catch (e3) { /* ignora */ }
    }
    function montarVideo(v) {
      try {
        if (!v.parentNode) (tela || doc.body || doc.documentElement).appendChild(v);
        v.style.display = 'block';
        v.controls = false;
      } catch (e) { log('montarVideo: ' + erroTxt(e)); }
    }
    function iniciarHtml5(s) {
      if (!doc || !doc.createElement) return dispararErro(s, 'sem-player', 'HTML5 indisponivel');
      var v = videoHtml5;
      if (!v) {
        v = videoHtml5 = doc.createElement('video');
        try { v.setAttribute('playsinline', ''); v.setAttribute('webkit-playsinline', ''); } catch (e0) { /* ignora */ }
        v.autoplay = false; v.preload = 'auto';
      }
      v.className = 'orsay-video';
      s.video = v;
      montarVideo(v);
      v.onplaying = function () { if (!isAtiva(s)) return; s.pausado = false; marcarPronto(s); };
      v.ontimeupdate = function () {
        if (!isAtiva(s)) return;
        var ms = Math.round((v.currentTime || 0) * 1000);
        if (s.pronto) { s.tempo = ms; notificar(s, 'aoTempo', ms); } else tempoRecebido(s, ms);
      };
      v.onloadedmetadata = v.ondurationchange = function () {
        if (!isAtiva(s)) return;
        if (s.posInicial > 0 && !s.posAplicada) {
          s.posAplicada = true;
          try { v.currentTime = s.posInicial; } catch (e1) { /* ignora */ }
        }
        var d = v.duration;
        if (isFinite(d) && d > 0) { s.duracao = Math.round(d * 1000); notificar(s, 'aoDuracao', s.duracao); }
      };
      v.onwaiting = function () { if (isAtiva(s)) notificar(s, 'aoBuffer', -1); };
      v.onended = function () { if (isAtiva(s)) finalizarFim(s); };
      v.onerror = function () { if (isAtiva(s)) dispararErro(s, 'render', 'HTML5 media error ' + (v.error ? v.error.code : '?')); };
      try { v.src = s.url; v.load(); } catch (e2) { return dispararErro(s, 'excecao', erroTxt(e2)); }
      try {
        var pr = v.play();
        if (pr && typeof pr['catch'] === 'function') pr['catch'](function () { /* autoplay bloqueado: a previa aguarda interacao */ });
      } catch (e3) { /* alguns navegadores nao retornam Promise */ }
      armarWatchdog(s);
    }

    /* ------------------------------------------------------------ API publica */
    function parar() {
      var s = atual;
      if (!s) return;
      atual = null;
      s.ativa = false;
      clearTimeout(s.watchdog); s.watchdog = null;
      var i, chaves = s.chaves;
      for (i = 0; i < chaves.length; i++) registry[chaves[i]] = ignorar;
      try {
        if (s.backend === 'infolink') { if (s.plugin && tem(s.plugin, 'Stop')) s.plugin.Stop(); }
        else if (s.backend === 'sef') {
          try { if (s.sefAberto && s.plugin) s.plugin.Execute('Stop'); } catch (e1) { /* ignora */ }
          try { if (s.plugin) s.plugin.OnEvent = ignorar; } catch (e3) { /* ignora */ }
          try { if (s.plugin && tem(s.plugin, 'Close')) s.plugin.Close(); } catch (e2) { /* ignora */ }
          s.sefAberto = false;
        } else if (s.backend === 'html5') pararVideo(s);
      } catch (e) { log('parar: ' + erroTxt(e)); }
    }

    function abrir(o) {
      o = o || {};
      parar();
      var url = String(o.url || '');
      if (!url) return false;
      var d = detectar();
      if (d.nome === 'nenhum') {
        diag.ultimoErro = 'sem-player';
        log('sem-player: nenhum player Legacy disponivel');
        return false;
      }
      var pos = Number(o.posicao) > 0 ? Number(o.posicao) : 0;
      var s = {
        id: ++proxId, ativa: true, backend: d.nome, plugin: d.plugin, cb: (typeof o.callbacks === 'object' && o.callbacks) || {},
        url: url, urlPlayer: d.nome === 'html5' ? url : prepararUrl(url, !!o.vivo), vivo: !!o.vivo,
        posInicial: pos, posAplicada: false, tempo: pos * 1000, duracao: 0, pausado: false, pronto: false,
        estado: 'abrindo', chaves: [], sefAberto: false, sefModo: '', tentouSef: false, ignorarEventos: false, watchdog: null, video: null
      };
      atual = s;
      diag.ultimaUrl = s.urlPlayer;
      log('abrir ' + s.backend + ' ' + (s.vivo ? 'AO VIVO' : 'VOD') + ' pos=' + pos + ' url=' + s.urlPlayer);
      if (s.backend === 'infolink') iniciarInfolink(s);
      else if (s.backend === 'sef') iniciarSef(s);
      else iniciarHtml5(s);
      return true;
    }

    function pausar() {
      var s = atual;
      if (!s || !s.pronto) return false;
      if (s.backend === 'html5') {
        if (!s.video) return false;
        try { s.video.pause(); s.pausado = true; s.estado = 'pausado'; return true; } catch (e0) { return false; }
      }
      try {
        var r = s.backend === 'infolink' ? s.plugin.Pause() : s.plugin.Execute('Pause');
        if (r === false || r === 0 || r === -1) return false;
        s.pausado = true; s.estado = 'pausado';
        return true;
      } catch (e) { log('pausar: ' + erroTxt(e)); return false; }
    }

    function continuar() {
      var s = atual;
      if (!s) return false;
      if (s.backend === 'html5') {
        if (!s.video) return false;
        try {
          var pr = s.video.play();
          if (pr && typeof pr['catch'] === 'function') pr['catch'](ignorar);
          s.pausado = false; s.estado = 'tocando';
          return true;
        } catch (e0) { return false; }
      }
      try {
        var r = s.backend === 'infolink' ? s.plugin.Resume() : s.plugin.Execute('Resume');
        if (r === false || r === 0 || r === -1) return false;
        s.pausado = false; s.estado = 'tocando';
        return true;
      } catch (e) { log('continuar: ' + erroTxt(e)); return false; }
    }

    function reposicionar(s, alvoSeg) {
      if (!isAtiva(s)) return false;
      s.ignorarEventos = true;
      var ok = false;
      try {
        if (s.backend === 'infolink') {
          try { if (tem(s.plugin, 'Stop')) s.plugin.Stop(); } catch (e1) { /* ignora */ }
          if (tem(s.plugin, 'ResumePlay')) {
            aplicarArea(s, s.plugin, 'infolink');
            var r = s.plugin.ResumePlay(s.urlPlayer, alvoSeg);
            ok = !(r === false || r === 0);
          } else {
            var r2 = s.plugin.InitPlayer(s.urlPlayer);
            if (!(r2 === false || r2 === 0)) {
              aplicarArea(s, s.plugin, 'infolink');
              var r3 = s.plugin.StartPlayback(alvoSeg);
              ok = !(r3 === false || r3 === 0);
            }
          }
        } else if (s.backend === 'sef') {
          try { s.plugin.Execute('Stop'); } catch (e2) { /* ignora */ }
          var r4 = s.plugin.Execute('InitPlayer', s.urlPlayer);
          if (!(r4 === 0 || r4 === false || r4 === -1)) {
            var r5 = s.plugin.Execute('StartPlayback', alvoSeg);
            ok = !(r5 === 0 || r5 === false || r5 === -1);
          }
        } else if (s.backend === 'html5' && s.video) {
          s.video.currentTime = alvoSeg; ok = true;
        }
      } catch (e) { ok = false; log('reposicionar: ' + erroTxt(e)); }
      s.ignorarEventos = false;
      if (!isAtiva(s)) return false;
      if (ok) { s.tempo = alvoSeg * 1000; s.pausado = false; s.estado = 'tocando'; log('reposicionado para ' + alvoSeg + 's'); }
      return ok;
    }

    /* Busca (VOD): tenta JumpForward/JumpBackward (segundos relativos) e, se recusado, reabre no ponto. */
    function buscar(alvo) {
      var s = atual;
      if (!s || !s.pronto) return false;
      alvo = Number(alvo);
      if (!isFinite(alvo) || alvo < 0) return false;
      if (s.backend === 'html5') {
        if (!s.video) return false;
        try { s.video.currentTime = alvo; s.tempo = alvo * 1000; return true; } catch (e0) { return false; }
      }
      var atualSeg = s.tempo / 1000, dif = Math.round(alvo - atualSeg);
      if (Math.abs(alvo - atualSeg) < 1) return true;
      if (s.pausado) continuar();
      var ok = false;
      try {
        if (s.backend === 'infolink') {
          if (dif > 0 && tem(s.plugin, 'JumpForward')) { var r = s.plugin.JumpForward(dif); ok = !(r === false || r === 0); }
          else if (dif < 0 && tem(s.plugin, 'JumpBackward')) { var r2 = s.plugin.JumpBackward(-dif); ok = !(r2 === false || r2 === 0); }
        } else if (s.backend === 'sef') {
          var r3 = s.plugin.Execute(dif > 0 ? 'JumpForward' : 'JumpBackward', Math.abs(dif));
          ok = !(r3 === false || r3 === 0 || r3 === -1 || r3 === undefined || r3 === null);
        }
      } catch (e) { ok = false; }
      if (ok) { log('Jump ' + dif + 's aceito'); s.tempo = alvo * 1000; s.pausado = false; s.estado = 'tocando'; return true; }
      return reposicionar(s, alvo);
    }

    /* Faixas de audio/legenda: somente o backend HTML5 (previa) expoe listas; o player Legacy nao expoe. */
    function faixas() {
      var s = atual, r = { audio: [], legenda: [], legendaLigada: false };
      if (!s || s.backend !== 'html5' || !s.video) return r;
      var v = s.video, i, a = v.audioTracks || [], x = v.textTracks || [];
      for (i = 0; i < a.length; i++) r.audio.push({ nome: a[i].name || a[i].label || a[i].language || ('Faixa ' + (i + 1)), marcada: !!a[i].enabled, indice: i });
      for (i = 0; i < x.length; i++) { var on = x[i].mode === 'showing'; r.legendaLigada = r.legendaLigada || on; r.legenda.push({ nome: x[i].name || x[i].label || x[i].language || ('Faixa ' + (i + 1)), marcada: on, indice: i }); }
      return r;
    }
    function escolherAudio(indice) {
      var s = atual; if (!s || s.backend !== 'html5' || !s.video) return false;
      var a = s.video.audioTracks || [], i;
      for (i = 0; i < a.length; i++) a[i].enabled = (i === indice);
      return true;
    }
    function escolherLegenda(indice) {
      var s = atual; if (!s || s.backend !== 'html5' || !s.video) return false;
      var x = s.video.textTracks || [], i;
      for (i = 0; i < x.length; i++) x[i].mode = (i === indice) ? 'showing' : 'disabled';
      return true;
    }

    function anexar(el) {
      tela = el || null;
      if (videoHtml5 && tela && videoHtml5.parentNode !== tela) {
        try { tela.appendChild(videoHtml5); } catch (e) { /* ignora */ }
      }
    }

    function diagnostico() {
      var d = detectar();
      return [
        'Player: backend ' + d.nome + (atual ? ' (sessao ativa: ' + atual.backend + ', ' + atual.estado + (atual.pronto ? ', pronto' : '') + ')' : ' (parado)'),
        'Area do video: ' + areaAtual + ' [' + AREAS[areaAtual].join(', ') + ']',
        'Ultima URL enviada: ' + (diag.ultimaUrl || '(nenhuma)'),
        'Eventos: ' + (diag.eventos.slice(-6).join(' | ') || '(nenhum)')
      ];
    }

    return {
      modo: function () { return detectar().nome; },
      aguardando: function () { var s = atual; return !!(s && s.estado === 'abrindo'); },
      abrir: abrir,
      parar: parar,
      pausar: pausar,
      continuar: continuar,
      buscar: buscar,
      area: area,
      tempo: function () { return atual ? atual.tempo : 0; },
      duracao: function () { return atual ? atual.duracao : 0; },
      pronto: function () { return !!(atual && atual.pronto); },
      pausado: function () { return !!(atual && atual.pausado); },
      tocando: function () { return !!(atual && atual.pronto && !atual.pausado); },
      estado: function () { return atual ? atual.estado : 'parado'; },
      backend: function () { return atual ? atual.backend : detectar().nome; },
      urlAtual: function () { return atual ? atual.urlPlayer : ''; },
      anexar: anexar,
      faixas: faixas,
      escolherAudio: escolherAudio,
      escolherLegenda: escolherLegenda,
      diagnostico: diagnostico,
      eventos: function () { return diag.eventos.slice(); }
    };
  }

  var auto = null;
  if (typeof window !== 'undefined' && window.document) auto = criar(window, null);
  if (auto) window.Player = auto;
  if (typeof module !== 'undefined' && module.exports) {
    module.exports = { criar: criar, prepararUrl: prepararUrl, ehHls: ehHls, AREAS: AREAS, EVENTOS_SEF: EVENTOS_SEF };
  }
})(typeof window !== 'undefined' ? window : this);
