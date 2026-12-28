'use strict';
/* Testes do adaptador Samsung Orsay (orsay/app/js/platform/orsay.js).
 * Mocks reproduzem apenas as APIs Legacy documentadas: Common.API.Widget, Common.API.TVKeyValue,
 * plugins INFOLINK e ciclo de vida do widget. Nao substituem teste em TV fisica. */
const test = require('node:test'), a = require('node:assert');
const { criar, T, PLAY_PAUSA } = require('../app/js/platform/orsay.js');

function ambiente(opcoes) {
  opcoes = opcoes || {};
  const nos = {};
  const win = { navigator: { userAgent: opcoes.ua || 'Mozilla/5.0 (SMART-TV; Linux; Tizen) FakeOrsayTest' },
    innerWidth: 1280, innerHeight: 720, screen: { width: 1920, height: 1080 } };
  const doc = { getElementById: id => nos[id] || null };
  if (opcoes.widget) {
    win.Common = { API: { Widget: function () { return opcoes.widget; } } };
  }
  if (opcoes.keys) {
    win.Common = win.Common || { API: {} };
    win.Common.API.TVKeyValue = function () { return opcoes.keys; };
  }
  if (opcoes.infolink) nos.pluginPlayer = opcoes.infolink;
  if (opcoes.sef) nos.pluginSEF = opcoes.sef;
  if (opcoes.appcommon) nos.PluginAppCommon = opcoes.appcommon;
  if (opcoes.nnavi) nos.pluginNNavi = opcoes.nnavi;
  if (opcoes.ancora) nos['key-anchor'] = opcoes.ancora;
  if (opcoes.storage !== undefined) win.localStorage = opcoes.storage;
  return { win, doc, nos };
}
function widgetFalso() {
  const w = { chamadas: [], ready: 0, exit: 0, ret: 0, block: 0, falharBlock: false };
  w.sendReadyEvent = function () { w.ready++; w.chamadas.push('sendReadyEvent'); };
  w.sendExitEvent = function () { w.exit++; w.chamadas.push('sendExitEvent'); };
  w.sendReturnEvent = function () { w.ret++; w.chamadas.push('sendReturnEvent'); };
  w.blockNavigation = function (ev) { w.block++; if (w.falharBlock) throw new Error('block indisponivel'); w.chamadas.push('blockNavigation'); if (ev && ev.__marca) ev.__marca.push('block'); };
  return w;
}
function storageFalso() {
  const m = new Map();
  return { mapa: m, getItem: k => (m.has(k) ? m.get(k) : null), setItem: (k, v) => { m.set(k, String(v)); }, removeItem: k => { m.delete(k); } };
}

test('teclas: codigos crus Legacy e de navegador viram os codigos internos do app', () => {
  const { win, doc } = ambiente();
  const t = criar(win, doc);
  const casos = [
    [4, T.ESQ], [37, T.ESQ], [5, T.DIR], [39, T.DIR], [29460, T.CIMA], [38, T.CIMA], [29461, T.BAIXO], [40, T.BAIXO],
    [13, T.OK], [29443, T.OK], [65376, T.OK], [88, T.VOLTAR], [27, T.VOLTAR], [8, T.VOLTAR], [461, T.VOLTAR],
    [10009, T.VOLTAR], [65385, T.VOLTAR], [45, T.SAIR], [70, T.PARAR], [413, T.PARAR], [71, T.PLAY], [415, T.PLAY],
    [72, T.AVANCAR], [417, T.AVANCAR], [69, T.RECUAR], [412, T.RECUAR], [74, T.PAUSA], [19, T.PAUSA],
    [10252, PLAY_PAUSA], [179, PLAY_PAUSA], [427, T.CHMAIS], [33, T.CHMAIS], [428, T.CHMENOS], [34, T.CHMENOS],
    [0, 0], [999, 0], [undefined, 0]
  ];
  for (const [cru, esperado] of casos) a.equal(t.tecla(cru), esperado, 'tecla ' + cru);
  a.deepEqual([T.ESQ, T.CIMA, T.DIR, T.BAIXO, T.OK, T.VOLTAR, T.CHMAIS, T.CHMENOS, T.PLAY, T.PAUSA, T.PARAR, T.RECUAR, T.AVANCAR, T.SAIR],
    [37, 38, 39, 40, 13, 461, 33, 34, 415, 19, 413, 412, 417, 45]);
});

test('teclas: constantes Common.API.TVKeyValue tambem sao reconhecidas', () => {
  const keys = { KEY_ENTER: 500, KEY_LEFT: 501, KEY_RIGHT: 502, KEY_UP: 503, KEY_DOWN: 504, KEY_RETURN: 505,
    KEY_EXIT: 506, KEY_STOP: 507, KEY_PLAY: 508, KEY_FF: 509, KEY_REWIND: 510, KEY_PAUSE: 511,
    KEY_PLAY_PAUSE: 512, KEY_CHUP: 513, KEY_CHDOWN: 514 };
  const { win, doc } = ambiente({ keys });
  const t = criar(win, doc);
  a.equal(t.tecla(500), T.OK); a.equal(t.tecla(501), T.ESQ); a.equal(t.tecla(502), T.DIR);
  a.equal(t.tecla(503), T.CIMA); a.equal(t.tecla(504), T.BAIXO); a.equal(t.tecla(505), T.VOLTAR);
  a.equal(t.tecla(506), T.SAIR); a.equal(t.tecla(507), T.PARAR); a.equal(t.tecla(508), T.PLAY);
  a.equal(t.tecla(509), T.AVANCAR); a.equal(t.tecla(510), T.RECUAR); a.equal(t.tecla(511), T.PAUSA);
  a.equal(t.tecla(512), PLAY_PAUSA); a.equal(t.tecla(513), T.CHMAIS); a.equal(t.tecla(514), T.CHMENOS);
});

test('anotarTecla guarda a ultima e um historico curto para diagnostico', () => {
  const { win, doc } = ambiente();
  const t = criar(win, doc);
  for (let i = 1; i <= 20; i++) t.anotarTecla(i === 20 ? 13 : 40);
  t.anotarTecla(13);
  a.deepEqual(t.ultimaTecla(), { cru: 13, interno: T.OK });
  const linha = t.diagnostico().find(l => l.startsWith('Ultima tecla:'));
  a.match(linha, /^Ultima tecla: 13 -> 13 \| Historico:/);
  const hist = linha.split('Historico: ')[1].split(', ');
  a.equal(hist.length, 16);
  a.equal(hist[hist.length - 1], '13');
});

test('bloquear chama preventDefault e blockNavigation; falha do widget nao derruba e aparece no diagnostico', () => {
  const w = widgetFalso();
  const { win, doc } = ambiente({ widget: w });
  const t = criar(win, doc);
  const ev = { prevented: false, __marca: [], preventDefault() { this.prevented = true; } };
  t.bloquear(ev);
  a.equal(ev.prevented, true); a.equal(w.block, 1); a.deepEqual(ev.__marca, ['block']);
  t.bloquear(null); a.equal(w.block, 2);
  // sem widget, so preventDefault
  const { win: w2, doc: d2 } = ambiente();
  const t2 = criar(w2, d2);
  const ev2 = { prevented: false, preventDefault() { this.prevented = true; } };
  t2.bloquear(ev2); a.equal(ev2.prevented, true);
  // erro do blockNavigation e registrado uma unica vez
  const w3 = widgetFalso(); w3.falharBlock = true;
  const { win: w4, doc: d4 } = ambiente({ widget: w3 });
  const t3 = criar(w4, d4);
  t3.bloquear(ev); t3.bloquear(ev);
  const diag = t3.diagnostico().join('\n');
  a.match(diag, /Ocorrencias: .*blockNavigation: block indisponivel/);
  a.equal((diag.match(/blockNavigation: block indisponivel/g) || []).length, 1);
});

test('iniciar: foca ancora, envia ready, instala ciclo de vida e registra teclas de midia; segunda chamada so refoca', () => {
  const w = widgetFalso(), ac = { chamadas: [], RegisterPlaybackKey() { this.chamadas.push('reg'); return 1; } };
  let foco = 0;
  const ancora = { focus() { foco++; } };
  const { win, doc } = ambiente({ widget: w, appcommon: ac, ancora });
  const t = criar(win, doc);
  a.equal(t.modo(), 'orsay'); a.equal(t.emTV(), true);
  const ciclos = [];
  t.iniciar({ aoCiclo: tipo => ciclos.push(tipo) });
  a.equal(foco, 1); a.equal(w.ready, 1); a.deepEqual(ac.chamadas, ['reg']);
  a.equal(typeof win.onShow, 'function'); a.equal(typeof win.onPause, 'function');
  a.equal(typeof win.onResume, 'function'); a.equal(typeof win.onHide, 'function');
  win.onShow(); win.onPause(); win.onHide(); win.onResume();
  a.deepEqual(ciclos, ['mostrar', 'pausar', 'pausar', 'retomar']);
  t.iniciar({ aoCiclo: tipo => ciclos.push('novo:' + tipo) });
  a.equal(foco, 2); a.equal(w.ready, 1);
  win.onPause(); a.deepEqual(ciclos.slice(-1), ['novo:pausar']);
});

test('emTV: detecta Widget, pluginPlayer, SEF ou AppCommon; sem nada e navegador', () => {
  const a1 = ambiente(); a.equal(criar(a1.win, a1.doc).modo(), 'navegador'); a.equal(criar(a1.win, a1.doc).emTV(), false);
  const x1 = ambiente({ infolink: { InitPlayer() {} } }); a.equal(criar(x1.win, x1.doc).emTV(), true);
  const x2 = ambiente({ sef: { Open() {} } }); a.equal(criar(x2.win, x2.doc).emTV(), true);
  const x3 = ambiente({ appcommon: { RegisterPlaybackKey() {} } }); a.equal(criar(x3.win, x3.doc).emTV(), true);
  const x4 = ambiente({ widget: widgetFalso() }); a.equal(criar(x4.win, x4.doc).emTV(), true);
  // metodo presente porem nulo nao conta
  const x5 = ambiente({ infolink: { InitPlayer: null } }); a.equal(criar(x5.win, x5.doc).emTV(), false);
});

test('sair: usa sendExitEvent/sendReturnEvent quando ha widget; sem widget tenta window.close', () => {
  const w = widgetFalso();
  const { win, doc } = ambiente({ widget: w });
  const t = criar(win, doc);
  let fechou = 0; win.close = () => { fechou++; };
  a.equal(t.sair(true), true); a.equal(t.sair(false), true);
  a.equal(w.exit, 1); a.equal(w.ret, 1); a.equal(fechou, 0);
  const vazio = ambiente();
  let f2 = 0; vazio.win.close = () => { f2++; };
  const t2 = criar(vazio.win, vazio.doc);
  a.equal(t2.sair(true), false); a.equal(f2, 1);
  a.equal(t2.sair(false), false); a.equal(f2, 2);
});

test('armazenamento: usa localStorage quando disponivel e persiste entre instancias', () => {
  const ls = storageFalso();
  const a1 = ambiente({ storage: ls });
  const t1 = criar(a1.win, a1.doc);
  a.equal(t1.armazenamentoOk(), true);
  a.equal(t1.ler('config', null), null);
  a.equal(t1.gravar('config', { tipo: 'm3u', url: 'http://x/a.m3u' }), true);
  a.deepEqual(t1.ler('config', null), { tipo: 'm3u', url: 'http://x/a.m3u' });
  a.equal(t1.gravar('continuar', [{ id: 'a', pos: 12 }]), true);
  const t2 = criar(a1.win, a1.doc);
  a.deepEqual(t2.ler('continuar', []), [{ id: 'a', pos: 12 }]);
  t2.apagar('continuar');
  a.deepEqual(t2.ler('continuar', []), []);
  a.equal(ls.mapa.has('continuar'), false);
  // JSON invalido nao quebra: devolve o padrao
  ls.mapa.set('ruim', '{nao json');
  a.equal(t2.ler('ruim', 'padrao'), 'padrao');
});

test('armazenamento: sem localStorage cai para memoria e avisa no diagnostico', () => {
  const quebrado = { getItem() { throw new Error('negado'); }, setItem() { throw new Error('negado'); }, removeItem() { throw new Error('negado'); } };
  const { win, doc } = ambiente({ storage: quebrado });
  const t = criar(win, doc);
  a.equal(t.armazenamentoOk(), false);
  a.equal(t.gravar('x', { a: 1 }), false);
  a.deepEqual(t.ler('x', null), { a: 1 });
  t.apagar('x'); a.equal(t.ler('x', 'sumiu'), 'sumiu');
  a.match(t.diagnostico().join('\n'), /Armazenamento: memoria \(nao persiste ao fechar\)/);
  // setItem estourando cota: o armazenamento e tratado como indisponivel e tudo cai para a memoria
  const semEscrita = storageFalso(); semEscrita.mapa.set('antigo', JSON.stringify({ ok: true }));
  semEscrita.setItem = () => { throw new Error('cota'); };
  const amb2 = ambiente({ storage: semEscrita });
  const t2 = criar(amb2.win, amb2.doc);
  a.equal(t2.armazenamentoOk(), false);
  a.equal(t2.ler('antigo', 'sem-ls'), 'sem-ls');
  a.equal(t2.gravar('novo', 1), false);
  a.equal(t2.ler('novo', 0), 1); // ficou na memoria
});

test('diagnostico: modo, APIs, NNavi, armazenamento, viewport, UA e teclas', () => {
  const w = widgetFalso(), ac = { RegisterPlaybackKey() { return 0; } };
  const infolink = { InitPlayer() {}, StartPlayback() {}, Stop() {} };
  const sef = { Open() {}, Execute() {} };
  const nnavi = { GetModelCode() { return 'T-N14MJUABC-1080.0'; } };
  const ls = storageFalso();
  let foco = 0;
  const amb = ambiente({ widget: w, appcommon: ac, infolink, sef, nnavi, storage: ls, ancora: { focus() { foco++; } } });
  amb.win.ORSay = { VERSAO: '1.7.4-orsay.1' };
  const t = criar(amb.win, amb.doc);
  t.iniciar({});
  t.anotarTecla(29460); t.anotarTecla(13);
  const d = t.diagnostico().join('\n');
  a.match(d, /Modo: Orsay \(TV\)/);
  a.match(d, /Versao do port: 1\.7\.4-orsay\.1/);
  a.match(d, /Common\.API\.Widget: sim \| Ready enviado: sim \| TVKeyValue: nao/);
  a.match(d, /pluginPlayer \(INFOLINK Player\): InitPlayer sim, StartPlayback sim, Stop sim/);
  a.match(d, /pluginSEF: Open sim, Execute sim/);
  a.match(d, /PluginAppCommon: presente \| Registro de teclas de midia: retorno 0 \(falhou\)/);
  a.match(d, /Modelo \(NNavi\): T-N14MJUABC-1080\.0/);
  a.match(d, /Armazenamento: localStorage/);
  a.match(d, /Viewport: 1280 x 720 \| Tela: 1920 x 1080/);
  a.match(d, /Ultima tecla: 13 -> 13 \| Historico: 29460, 13/);
  a.match(d, /User-Agent: .*FakeOrsayTest/);
  a.equal(foco, 1);
  // sem APIs: modo navegador e campos "ausente/nao"
  const amb2 = ambiente();
  const d2 = criar(amb2.win, amb2.doc).diagnostico().join('\n');
  a.match(d2, /Modo: Navegador \(previa; nao prova funcionamento na TV\)/);
  a.match(d2, /Common\.API\.Widget: nao \| Ready enviado: nao \| TVKeyValue: nao/);
  a.match(d2, /PluginAppCommon: ausente/);
  a.match(d2, /Modelo \(NNavi\): NNavi ausente/);
  a.match(d2, /Armazenamento: memoria/);
});

test('iniciar: ORSay.REGISTRAR_TECLAS_MIDIA = false desliga o RegisterPlaybackKey e aparece no diagnostico', () => {
  const ac = { chamadas: 0, RegisterPlaybackKey() { this.chamadas++; return 1; } };
  const amb = ambiente({ widget: widgetFalso(), appcommon: ac });
  amb.win.ORSay = { REGISTRAR_TECLAS_MIDIA: false };
  const t = criar(amb.win, amb.doc);
  t.iniciar({});
  a.equal(ac.chamadas, 0);
  a.match(t.diagnostico().join('\n'), /Registro de teclas de midia: desativado \(ORSay\.REGISTRAR_TECLAS_MIDIA = false\)/);
  // com a flag true (ou ausente) volta a registrar
  const amb2 = ambiente({ widget: widgetFalso(), appcommon: ac });
  amb2.win.ORSay = { REGISTRAR_TECLAS_MIDIA: true };
  criar(amb2.win, amb2.doc).iniciar({});
  a.equal(ac.chamadas, 1);
});
