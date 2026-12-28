/* Minha TV - adaptador da plataforma Samsung Orsay (Legacy Platform / Smart TV 2011-2015).
 *
 * Este arquivo NAO usa Tizen (tizen.*), webapis.avplay, Luna/webOS nem Node.
 * Ele conversa apenas com as APIs Legacy confirmadas em documentacao e em widgets reais:
 *   - Common.API.Widget   (sendReadyEvent, sendReturnEvent, sendExitEvent, blockNavigation)
 *   - Common.API.TVKeyValue (constantes de tecla; os codigos crus tambem sao aceitos)
 *   - <object id="pluginPlayer" classid="clsid:SAMSUNG-INFOLINK-PLAYER">
 *   - <object id="pluginSEF" classid="clsid:SAMSUNG-INFOLINK-SEF">
 *   - <object id="PluginAppCommon" classid="clsid:SAMSUNG-INFOLINK-APPCOMMON"> (registro opcional de teclas de midia)
 *   - <object id="pluginNNavi" classid="clsid:SAMSUNG-INFOLINK-NNAVI"> (somente diagnostico: GetModelCode)
 *   - ciclo de vida: window.onShow / onPause / onResume / onHide
 *
 * Fora da TV (Chrome/Chromium comum) as APIs nao existem: o modo vira "navegador" e o
 * player usa <video> HTML5 apenas como previa de interface. Isso NAO prova nada sobre a TV.
 */
(function (raiz) {
  'use strict';

  var T = { ESQ: 37, CIMA: 38, DIR: 39, BAIXO: 40, OK: 13, VOLTAR: 461, CHMAIS: 33, CHMENOS: 34,
    PLAY: 415, PAUSA: 19, PARAR: 413, RECUAR: 412, AVANCAR: 417, SAIR: 45 };
  var PLAY_PAUSA = 10252;

  function criar(win, doc) {
    win = win || {};
    doc = doc || win.document || null;
    var widget = null, keys = null, iniciado = false, readyEnviado = false;
    var ganchos = {}, diagMidia = 'nao tentado', bloqueioAvisado = false, falhaWidget = '';
    var teclas = [], ultima = null, guardado = undefined, memoria = {};
    var erros = [];

    function log(msg) {
      if (erros.length > 30) erros.shift();
      erros.push(String(msg));
    }
    function erroTxt(e) { return String((e && e.message) || e); }
    function elemento(id) { try { return doc && doc.getElementById ? doc.getElementById(id) : null; } catch (e) { return null; } }
    function tem(obj, nome) { try { return !!(obj && obj[nome] !== undefined && obj[nome] !== null); } catch (e) { return false; } }

    /* ---------------------------------------------------------- deteccao */
    function detectarApis() {
      var C = win.Common;
      if (C && C.API && C.API.Widget && !widget) {
        try { widget = new C.API.Widget(); }
        catch (e1) {
          falhaWidget = erroTxt(e1);
          try { widget = C.API.Widget(); } catch (e2) { widget = null; falhaWidget = erroTxt(e2); }
        }
      }
      if (C && C.API && C.API.TVKeyValue && !keys) {
        try { keys = new C.API.TVKeyValue(); } catch (e3) { keys = null; }
      }
    }
    detectarApis();

    function emTV() {
      if (widget) return true;
      if (tem(elemento('pluginPlayer'), 'InitPlayer')) return true;
      if (tem(elemento('pluginSEF'), 'Open')) return true;
      if (tem(elemento('PluginAppCommon'), 'RegisterPlaybackKey')) return true;
      return false;
    }

    function modo() { return emTV() ? 'orsay' : 'navegador'; }

    /* ---------------------------------------------------------- teclado */
    /* Converte o codigo cru do controle (Legacy / navegador) no codigo interno do app. */
    function tecla(codigo) {
      codigo = Number(codigo) || 0;
      var k = keys;
      if (codigo === 13 || codigo === 29443 || codigo === 65376 || (k && codigo === k.KEY_ENTER)) return T.OK;
      if (codigo === 4 || codigo === 37 || (k && codigo === k.KEY_LEFT)) return T.ESQ;
      if (codigo === 5 || codigo === 39 || (k && codigo === k.KEY_RIGHT)) return T.DIR;
      if (codigo === 29460 || codigo === 38 || (k && codigo === k.KEY_UP)) return T.CIMA;
      if (codigo === 29461 || codigo === 40 || (k && codigo === k.KEY_DOWN)) return T.BAIXO;
      if (codigo === 88 || codigo === 27 || codigo === 8 || codigo === 461 || codigo === 10009 || codigo === 65385 ||
          (k && codigo === k.KEY_RETURN)) return T.VOLTAR;
      if (codigo === 45 || (k && k.KEY_EXIT !== undefined && codigo === k.KEY_EXIT)) return T.SAIR;
      if (codigo === 70 || codigo === 413 || (k && codigo === k.KEY_STOP)) return T.PARAR;
      if (codigo === 71 || codigo === 415 || (k && codigo === k.KEY_PLAY)) return T.PLAY;
      if (codigo === 72 || codigo === 417 || (k && k.KEY_FF !== undefined && codigo === k.KEY_FF)) return T.AVANCAR;
      if (codigo === 69 || codigo === 412 || (k && k.KEY_REWIND !== undefined && codigo === k.KEY_REWIND)) return T.RECUAR;
      if (codigo === 74 || codigo === 19 || (k && codigo === k.KEY_PAUSE)) return T.PAUSA;
      if (codigo === 10252 || codigo === 179 || (k && k.KEY_PLAY_PAUSE !== undefined && codigo === k.KEY_PLAY_PAUSE)) return PLAY_PAUSA;
      if (codigo === 427 || codigo === 33 || (k && k.KEY_CHUP !== undefined && codigo === k.KEY_CHUP)) return T.CHMAIS;
      if (codigo === 428 || codigo === 34 || (k && k.KEY_CHDOWN !== undefined && codigo === k.KEY_CHDOWN)) return T.CHMENOS;
      return 0;
    }

    function anotarTecla(codigo) {
      ultima = { cru: Number(codigo) || 0, interno: tecla(codigo) };
      teclas.push(ultima.cru);
      if (teclas.length > 16) teclas.shift();
    }

    /* ---------------------------------------------------------- widget */
    function focarAncora() {
      var a = elemento('key-anchor');
      if (a && a.focus) { try { a.focus(); } catch (e) { /* sem foco programatico */ } }
    }
    function bloquear(ev) {
      if (ev && ev.preventDefault) { try { ev.preventDefault(); } catch (e) { /* evento sintetico */ } }
      if (widget && widget.blockNavigation) {
        try { widget.blockNavigation(ev); }
        catch (e2) { if (!bloqueioAvisado) { bloqueioAvisado = true; log('blockNavigation: ' + erroTxt(e2)); } }
      }
    }
    function registrarTeclasMidia() {
      var ac = elemento('PluginAppCommon');
      if (!tem(ac, 'RegisterPlaybackKey')) { diagMidia = 'PluginAppCommon ausente'; return; }
      try {
        var r = ac.RegisterPlaybackKey();
        var n = Number(r);
        diagMidia = 'retorno ' + r + (isFinite(n) ? (n > 0 ? ' (ok)' : ' (falhou)') : '');
      } catch (e) { diagMidia = 'erro: ' + erroTxt(e); }
    }
    function chamarGancho(tipo) {
      var f = ganchos[tipo];
      if (typeof f === 'function') { try { f(tipo); } catch (e) { log('gancho ' + tipo + ': ' + erroTxt(e)); } }
    }
    function instalarCiclo() {
      win.onShow = function () { chamarGancho('mostrar'); };
      win.onPause = function () { chamarGancho('pausar'); };
      win.onResume = function () { chamarGancho('retomar'); };
      win.onHide = function () { chamarGancho('pausar'); };
    }
    /* opcoes: { aoCiclo: function(tipo) }  -  tipo: 'mostrar' | 'pausar' | 'retomar' */
    function iniciar(opcoes) {
      opcoes = opcoes || {};
      ganchos = { pausar: opcoes.aoCiclo, retomar: opcoes.aoCiclo, mostrar: opcoes.aoCiclo };
      if (iniciado) { focarAncora(); return; }
      iniciado = true;
      detectarApis();
      instalarCiclo();
      focarAncora();
      if (widget && widget.sendReadyEvent) {
        try { widget.sendReadyEvent(); readyEnviado = true; }
        catch (e) { log('sendReadyEvent: ' + erroTxt(e)); }
      }
      if (win.ORSay && win.ORSay.REGISTRAR_TECLAS_MIDIA === false) diagMidia = 'desativado (ORSay.REGISTRAR_TECLAS_MIDIA = false)';
      else registrarTeclasMidia();
    }

    function sair(exit) {
      if (widget) {
        try {
          if (exit && widget.sendExitEvent) { widget.sendExitEvent(); return true; }
          if (!exit && widget.sendReturnEvent) { widget.sendReturnEvent(); return true; }
        } catch (e) { log((exit ? 'sendExitEvent' : 'sendReturnEvent') + ': ' + erroTxt(e)); }
        return false;
      }
      if (win.close) { try { win.close(); } catch (e2) { /* navegador bloqueia */ } }
      return false;
    }

    /* ---------------------------------------------------------- armazenamento */
    function armazenamento() {
      if (guardado !== undefined) return guardado;
      guardado = null;
      try {
        var ls = win.localStorage;
        if (ls) {
          var k = '__minhatv_teste__';
          ls.setItem(k, '1'); ls.removeItem(k);
          guardado = ls;
        }
      } catch (e) { guardado = null; }
      return guardado;
    }
    function ler(chave, padrao) {
      var t = null, ls = armazenamento();
      try { t = ls ? ls.getItem(chave) : (memoria.hasOwnProperty('$' + chave) ? memoria['$' + chave] : null); } catch (e) { t = null; }
      if (t == null) return padrao;
      try { var v = JSON.parse(t); return v == null ? padrao : v; } catch (e2) { return padrao; }
    }
    function gravar(chave, valor) {
      var t;
      try { t = JSON.stringify(valor); } catch (e) { return false; }
      memoria['$' + chave] = t;
      var ls = armazenamento();
      if (ls) { try { ls.setItem(chave, t); return true; } catch (e2) { /* cota cheia: fica na memoria */ } }
      return false;
    }
    function apagar(chave) {
      delete memoria['$' + chave];
      var ls = armazenamento();
      if (ls) { try { ls.removeItem(chave); } catch (e) { /* sem armazenamento */ } }
    }

    /* ---------------------------------------------------------- diagnostico */
    function modelo() {
      var navi = elemento('pluginNNavi');
      if (!navi || !navi.GetModelCode) return 'NNavi ausente';
      try { return String(navi.GetModelCode()); } catch (e) { return 'GetModelCode falhou'; }
    }
    function disponivel(obj, nome) { return tem(obj, nome) ? 'sim' : 'nao'; }
    function diagnostico() {
      var plat = elemento('pluginPlayer'), sef = elemento('pluginSEF'), ac = elemento('PluginAppCommon');
      var ua = (win.navigator && win.navigator.userAgent) || '';
      var linhas = [
        'Modo: ' + (emTV() ? 'Orsay (TV)' : 'Navegador (previa; nao prova funcionamento na TV)'),
        'Versao do port: ' + ((win.ORSay && win.ORSay.VERSAO) || '?'),
        'Common.API.Widget: ' + (widget ? 'sim' : 'nao') + (falhaWidget ? ' (' + falhaWidget + ')' : '') +
          ' | Ready enviado: ' + (readyEnviado ? 'sim' : 'nao') + ' | TVKeyValue: ' + (keys ? 'sim' : 'nao'),
        'pluginPlayer (INFOLINK Player): InitPlayer ' + disponivel(plat, 'InitPlayer') + ', StartPlayback ' + disponivel(plat, 'StartPlayback') + ', Stop ' + disponivel(plat, 'Stop'),
        'pluginSEF: Open ' + disponivel(sef, 'Open') + ', Execute ' + disponivel(sef, 'Execute'),
        'PluginAppCommon: ' + (ac ? 'presente' : 'ausente') + ' | Registro de teclas de midia: ' + diagMidia,
        'Modelo (NNavi): ' + modelo(),
        'Armazenamento: ' + (armazenamento() ? 'localStorage' : 'memoria (nao persiste ao fechar)'),
        'Viewport: ' + (win.innerWidth || '?') + ' x ' + (win.innerHeight || '?') + ' | Tela: ' + ((win.screen && (win.screen.width + ' x ' + win.screen.height)) || '?'),
        'Ultima tecla: ' + (ultima ? (ultima.cru + ' -> ' + ultima.interno) : '(nenhuma)') + ' | Historico: ' + (teclas.join(', ') || '(vazio)'),
        'User-Agent: ' + ua
      ];
      if (erros.length) linhas.push('Ocorrencias: ' + erros.slice(-5).join(' | '));
      return linhas;
    }

    return {
      T: T,
      PLAY_PAUSA: PLAY_PAUSA,
      iniciar: iniciar,
      emTV: emTV,
      modo: modo,
      tecla: tecla,
      anotarTecla: anotarTecla,
      bloquear: bloquear,
      sair: sair,
      focarAncora: focarAncora,
      ler: ler,
      gravar: gravar,
      apagar: apagar,
      armazenamentoOk: function () { return !!armazenamento(); },
      diagnostico: diagnostico,
      ultimaTecla: function () { return ultima; },
      nome: 'OrsayTV'
    };
  }

  var auto = null;
  if (typeof window !== 'undefined' && window.document) auto = criar(window, window.document);
  if (auto) window.OrsayTV = auto;
  if (typeof module !== 'undefined' && module.exports) module.exports = { criar: criar, T: T, PLAY_PAUSA: PLAY_PAUSA };
})(typeof window !== 'undefined' ? window : this);
