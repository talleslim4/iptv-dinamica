/* Minha TV para Samsung Tizen 2.3 / 2.4 / 3.0 (TVs 2015 a 2017).
 * Nessas versões o <video> da web NÃO toca HLS e não há Media Source Extensions,
 * então o hls.js não roda. O vídeo passa pelo player nativo webapis.avplay, que
 * é o único que abre .m3u8 nestas TVs. Este arquivo faz a ponte entre a interface
 * de <video> usada pelo app.js e o AVPlay. Carregado antes do app.js.
 */
(function () {
  'use strict';
  if (!window.tizen || !window.webapis || !window.webapis.avplay) return;
  var AP = window.webapis.avplay;
  window.Hls = undefined;

  var ativo = null, obj = null, estado = 'NONE', duracao = 0, posicao = 0, erro = 0, querTocar = false;

  function segura(fn) { try { return fn(); } catch (e) { return null; } }
  function dispara(e, nome) {
    if (!e) return;
    segura(function () {
      var ev = document.createEvent('Event');
      ev.initEvent(nome, false, false);
      e.dispatchEvent(ev);
    });
  }
  function falha(e, cod) {
    erro = cod || 4;
    if (e) e._erro = true;
    dispara(e, 'error');
  }
  function garantirObj() {
    if (obj && obj.parentNode) return;
    obj = document.createElement('object');
    obj.type = 'application/avplayer';
    obj.style.cssText = 'position:absolute;top:0;left:0;width:1920px;height:900px;background:#000;z-index:-1';
    document.body.appendChild(obj);
  }
  function fechar() {
    querTocar = false;
    segura(function () { if (estado === 'PLAYING' || estado === 'PAUSED') AP.stop(); });
    segura(function () { if (estado !== 'NONE') AP.close(); });
    estado = 'NONE'; duracao = 0; posicao = 0; erro = 0; ativo = null;
  }
  function pronto(e, pos) {
    if (!e || ativo !== e) return;
    estado = 'READY';
    erro = 0;
    duracao = Number(segura(function () { return AP.getDuration(); })) / 1000 || 0;
    if (pos > 0) segura(function () { AP.seekTo(Math.round(pos * 1000)); });
    dispara(e, 'loadedmetadata');
    dispara(e, 'loadeddata');
    dispara(e, 'canplay');
    if (querTocar) tocar(e);
  }
  function tocar(e) {
    if (!e || ativo !== e || estado === 'NONE' || estado === 'IDLE') {
      if (e && ativo === e && estado === 'IDLE') querTocar = true;
      return;
    }
    try {
      if (estado === 'READY' || estado === 'PAUSED') AP.play();
      estado = 'PLAYING'; querTocar = false;
      dispara(e, 'playing');
    } catch (err) { falha(e, 4); }
  }
  function abrir(e, url, pos) {
    fechar();
    ativo = e;
    url = String(url || '').replace(/^javascript:/i, '');
    if (!url) return;
    garantirObj();
    var listener = {
      onbufferingstart: function () { dispara(ativo, 'waiting'); },
      onbufferingprogress: function () {},
      onbufferingcomplete: function () { dispara(ativo, 'canplay'); },
      oncurrentplaytime: function (ms) {
        if (!ativo) return;
        posicao = Number(ms || 0) / 1000;
        dispara(ativo, 'timeupdate');
      },
      onstreamcompleted: function () {
        if (!ativo) return;
        segura(function () { AP.stop(); });
        estado = 'IDLE';
        dispara(ativo, 'ended');
      },
      onerror: function () { falha(ativo, 3); },
      onplayerror: function () { falha(ativo, 3); }
    };
    try {
      AP.setListener(listener);
      AP.open(url);
      estado = 'IDLE';
      segura(function () { AP.setDisplayRect(0, 0, 1920, 900); });
      segura(function () { AP.setDisplayMethod('PLAYER_DISPLAY_MODE_LETTER_BOX'); });
      if (AP.prepareAsync) {
        AP.prepareAsync(function () { pronto(e, pos); }, function () { falha(e, 4); });
      } else {
        AP.prepare();
        pronto(e, pos);
      }
    } catch (err) { falha(e, 4); }
  }

  var criar = document.createElement;
  document.createElement = function (tag) {
    var e = criar.apply(document, arguments);
    if (String(tag).toLowerCase() !== 'video') return e;
    e.className = 'avplay';
    Object.defineProperty(e, 'autoplay', { value: true, writable: true, configurable: true });
    Object.defineProperty(e, 'preload', { value: 'auto', writable: true, configurable: true });
    Object.defineProperty(e, 'audioTracks', { value: [], configurable: true });
    Object.defineProperty(e, 'textTracks', { value: [], configurable: true });
    Object.defineProperty(e, 'src', {
      configurable: true,
      get: function () { return e.getAttribute('src') || ''; },
      set: function (v) { e.setAttribute('src', v); }
    });
    Object.defineProperty(e, 'currentTime', {
      configurable: true,
      get: function () { return posicao; },
      set: function (v) {
        var ms = Math.round(Number(v || 0) * 1000);
        posicao = ms / 1000;
        segura(function () { if (estado !== 'NONE' && estado !== 'IDLE') AP.seekTo(ms); });
      }
    });
    Object.defineProperty(e, 'duration', { configurable: true, get: function () { return duracao; } });
    Object.defineProperty(e, 'paused', { configurable: true, get: function () { return estado !== 'PLAYING'; } });
    Object.defineProperty(e, 'readyState', { configurable: true, get: function () {
      return (estado === 'READY' || estado === 'PLAYING' || estado === 'PAUSED') ? 4 : 0;
    } });
    Object.defineProperty(e, 'error', { configurable: true, get: function () { return erro ? { code: erro } : null; } });
    e.canPlayType = function (t) { return /mpegurl|mp4|mpeg|h264/i.test(String(t || '')) ? 'probably' : ''; };
    e.play = function () { tocar(e); };
    e.pause = function () {
      if (ativo !== e || estado !== 'PLAYING') return;
      segura(function () { AP.pause(); });
      estado = 'PAUSED';
    };
    e.load = function () {
      if (ativo === e && estado !== 'NONE') fechar();
      var u = e.getAttribute('src');
      if (!u && e.firstChild) {
        u = (e.firstChild.getAttribute && e.firstChild.getAttribute('src')) || e.firstChild.src || '';
      }
      if (u) abrir(e, u, 0);
    };
    return e;
  };
})();
