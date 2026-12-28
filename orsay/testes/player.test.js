'use strict';
/* Testes do motor Legacy (orsay/app/js/platform/player.js) com plugins simulados.
 * Nada aqui roda na TV: os mocks seguem a documentacao Device API V2.20 e o uso real
 * de INFOLINK-PLAYER / SEF em widgets Orsay (Emby, BBC bigscreen-player). */
const test = require('node:test'), a = require('node:assert');
const M = require('../app/js/platform/player.js');

function esperar(ms) { return new Promise(r => setTimeout(r, ms)); }

/* Plugin INFOLINK-PLAYER simulado: metodos viram registros de chamadas; callbacks nomeados
 * ficam gravados como propriedades (o nome aponta para window.MinhaTVPlayer.<chave>). */
function pluginInfolink(win, opcoes) {
  opcoes = opcoes || {};
  const p = { chamadas: [], estado: null, duracao: 120000 };
  function reg(nome, retorno) {
    p[nome] = function () {
      const args = Array.prototype.slice.call(arguments);
      p.chamadas.push([nome].concat(args));
      if (opcoes[nome]) return opcoes[nome].apply(null, args);
      return retorno === undefined ? 1 : retorno;
    };
  }
  ['InitPlayer', 'StartPlayback', 'Stop', 'Pause', 'Resume', 'JumpForward', 'JumpBackward', 'ResumePlay',
    'SetDisplayArea', 'SetTotalBufferSize'].forEach(n => reg(n, 1));
  p.GetDuration = function () { p.chamadas.push(['GetDuration']); return p.duracao; };
  p.nomes = function (sufixo) { return p['On' + sufixo]; };
  return p;
}
function evento(win, nomeNoPlugin) {
  // nomeNoPlugin = "MinhaTVPlayer.s1_OnBufferingComplete"
  const partes = String(nomeNoPlugin || '').split('.');
  if (partes.length !== 2 || partes[0] !== 'MinhaTVPlayer') throw new Error('callback fora de MinhaTVPlayer: ' + nomeNoPlugin);
  win.MinhaTVPlayer[partes[1]]();
}
function eventoCom(win, nomeNoPlugin, ...args) {
  const partes = String(nomeNoPlugin || '').split('.');
  win.MinhaTVPlayer[partes[1]].apply(null, args);
}
function nomes(chamadas) { return chamadas.map(c => c[0]); }

function janela(opcoes) {
  opcoes = opcoes || {};
  const win = { MinhaTVPlayer: {} };
  const nos = {};
  if (opcoes.infolink) { nos.pluginPlayer = opcoes.infolink; }
  if (opcoes.sef) { nos.pluginSEF = opcoes.sef; }
  if (opcoes.documento !== false) {
    win.document = {
      getElementById: id => nos[id] || null,
      createElement: tag => {
        if (tag === 'video') return (opcoes.criarVideo || videoFalso)();
        return {};
      },
      body: { appendChild: function (x) { this.filhos = (this.filhos || []).concat([x]); } }
    };
  }
  win.OrsayTV = { emTV: function () { return !!opcoes.emTV; } };
  return { win, nos };
}

function videoFalso() {
  const v = {
    style: {}, filhos: [], chamadas: [], currentTime: 0, duration: NaN, src: '', plays: 0,
    setAttribute: function () {}, removeAttribute: function (n) { v.chamadas.push('removeAttribute:' + n); },
    appendChild: function () {}, load: function () { v.chamadas.push('load'); },
    play: function () { v.plays++; v.chamadas.push('play'); return { then: function () { return this; }, catch: function () { return this; } }; },
    pause: function () { v.chamadas.push('pause'); }
  };
  return v;
}

function coletor() {
  const ev = { ok: [], erro: [], fim: 0, tempo: [], duracao: [], buffer: [] };
  return {
    ev,
    cb: {
      aoPronto: () => ev.ok.push(Date.now()),
      aoTempo: ms => ev.tempo.push(ms),
      aoDuracao: ms => ev.duracao.push(ms),
      aoBuffer: p => ev.buffer.push(p),
      aoFim: () => { ev.fim++; },
      aoErro: (m, d) => ev.erro.push([m, d])
    }
  };
}

test('prepararUrl: HLS recebe COMPONENT=HLS; ao vivo recebe HLSSLIDING; MP4 fica igual', () => {
  a.equal(M.prepararUrl('http://x/filme.m3u8', false), 'http://x/filme.m3u8|COMPONENT=HLS');
  a.equal(M.prepararUrl('http://x/filme.m3u8?token=1', false), 'http://x/filme.m3u8?token=1|COMPONENT=HLS');
  a.equal(M.prepararUrl('http://x/canal.m3u8', true), 'http://x/canal.m3u8|HLSSLIDING|COMPONENT=HLS');
  a.equal(M.prepararUrl('http://x/ao-vivo', true), 'http://x/ao-vivo|HLSSLIDING|COMPONENT=HLS');
  a.equal(M.prepararUrl('http://x/filme.mp4', false), 'http://x/filme.mp4');
  a.equal(M.prepararUrl('http://x/ja.m3u8|COMPONENT=HLS', false), 'http://x/ja.m3u8|COMPONENT=HLS');
  a.equal(M.prepararUrl('', true), '');
  a.ok(M.ehHls('http://x/a.m3u8?y=1', false)); a.ok(!M.ehHls('http://x/a.mp4', true));
});

test('deteccao: INFOLINK tem prioridade; SEF depois; HTML5 so fora da TV; na TV sem plugin = nenhum', () => {
  a.equal(M.criar(janela({ infolink: pluginInfolink(null), sef: { Open() {}, Execute() {}, Close() {} }, emTV: true }).win).modo(), 'infolink');
  a.equal(M.criar(janela({ sef: { Open() {}, Execute() {}, Close() {} }, emTV: true }).win).modo(), 'sef');
  a.equal(M.criar(janela({ emTV: false }).win).modo(), 'html5');
  a.equal(M.criar(janela({ emTV: true }).win).modo(), 'nenhum');
  a.deepEqual(M.AREAS.cheia, [0, 0, 960, 540]);
  a.deepEqual(M.AREAS.osd, [140, 0, 680, 383]);
});

test('INFOLINK: InitPlayer -> SetDisplayArea -> StartPlayback; callbacks nomeados por sessao; pronto, duracao, tempo e fim com Stop', () => {
  const { win, nos } = janela({ emTV: true });
  const p = nos.pluginPlayer = pluginInfolink(win);
  const pl = M.criar(win);
  const c = coletor();
  a.equal(pl.abrir({ url: 'http://cdn/filme.m3u8?t=1', vivo: false, posicao: 0, callbacks: c.cb }), true);
  a.equal(pl.modo(), 'infolink'); a.equal(pl.estado(), 'abrindo'); a.ok(pl.aguardando());
  a.deepEqual(p.chamadas, [
    ['SetTotalBufferSize', 40 * 1024 * 1024],
    ['InitPlayer', 'http://cdn/filme.m3u8?t=1|COMPONENT=HLS'],
    ['SetDisplayArea', 0, 0, 960, 540],
    ['StartPlayback', 0]
  ]);
  // Todos os callbacks exigidos pelo player Orsay foram ligados a nomes em MinhaTVPlayer.
  ['OnBufferingStart', 'OnBufferingProgress', 'OnBufferingComplete', 'OnStreamInfoReady', 'OnCurrentPlayTime',
    'OnRenderingComplete', 'OnConnectionFailed', 'OnNetworkDisconnected', 'OnAuthenticationFailed', 'OnRenderError',
    'OnStreamNotFound', 'OnResolutionChanged'].forEach(n => {
    a.match(p[n], /^MinhaTVPlayer\.s\d+_/);
    a.equal(typeof win.MinhaTVPlayer[p[n].split('.')[1]], 'function');
  });
  a.ok(p.OnBufferingComplete.startsWith('MinhaTVPlayer.s1_'));
  // OnCurrentPlayTime(0) antes do buffering nao marca pronto.
  eventoCom(win, p.OnCurrentPlayTime, 0);
  a.equal(pl.pronto(), false); a.equal(c.ev.ok.length, 0);
  evento(win, p.OnBufferingComplete);
  a.equal(pl.pronto(), true); a.equal(pl.tocando(), true); a.equal(c.ev.ok.length, 1);
  // Repetir buffering complete nao dispara aoPronto de novo.
  evento(win, p.OnBufferingComplete); a.equal(c.ev.ok.length, 1);
  evento(win, p.OnStreamInfoReady);
  a.ok(c.ev.duracao.length >= 1 && c.ev.duracao.every(d => d === 120000));
  eventoCom(win, p.OnCurrentPlayTime, 5400);
  a.deepEqual(c.ev.tempo, [5400]); a.equal(pl.tempo(), 5400); a.equal(pl.duracao(), 120000);
  evento(win, p.OnRenderingComplete);
  a.equal(c.ev.fim, 1); a.equal(pl.estado(), 'parado');
  a.deepEqual(p.chamadas.slice(-1), [['Stop']]);
  // Evento tardio depois de parar nao chega mais ao app.
  win.MinhaTVPlayer.s1_OnCurrentPlayTime(9000);
  a.deepEqual(c.ev.tempo, [5400]);
});

test('INFOLINK: primeiro OnCurrentPlayTime > 0 tambem marca pronto; erro de rede vira aoErro e Stop', () => {
  const { win, nos } = janela({ emTV: true });
  const p = nos.pluginPlayer = pluginInfolink(win);
  const pl = M.criar(win), c = coletor();
  pl.abrir({ url: 'http://cdn/ao-vivo.m3u8', vivo: true, callbacks: c.cb });
  a.deepEqual(p.chamadas[1], ['InitPlayer', 'http://cdn/ao-vivo.m3u8|HLSSLIDING|COMPONENT=HLS']);
  eventoCom(win, p.OnCurrentPlayTime, 1200);
  a.equal(pl.pronto(), true); a.equal(c.ev.ok.length, 1); a.deepEqual(c.ev.tempo, [1200]);
  evento(win, p.OnConnectionFailed);
  a.deepEqual(c.ev.erro, [['conexao', 'OnConnectionFailed']]);
  a.equal(pl.estado(), 'parado');
  a.equal(p.chamadas[p.chamadas.length - 1][0], 'Stop');
});

test('INFOLINK: codigos de erro restantes sao classificados (auth, render, nao-encontrado)', () => {
  for (const [eventoNome, motivo] of [['OnNetworkDisconnected', 'conexao'], ['OnAuthenticationFailed', 'auth'],
    ['OnRenderError', 'render'], ['OnStreamNotFound', 'nao-encontrado']]) {
    const { win, nos } = janela({ emTV: true });
    const p = nos.pluginPlayer = pluginInfolink(win);
    const pl = M.criar(win), c = coletor();
    pl.abrir({ url: 'http://cdn/x.mp4', callbacks: c.cb });
    eventoCom(win, p[eventoNome], 7);
    a.equal(c.ev.erro[0][0], motivo, eventoNome);
    a.equal(pl.estado(), 'parado');
  }
});

test('INFOLINK: ResumePlay para posicao > 0; se recusado cai em InitPlayer + StartPlayback(posicao)', () => {
  let { win, nos } = janela({ emTV: true });
  let p = nos.pluginPlayer = pluginInfolink(win);
  let pl = M.criar(win);
  pl.abrir({ url: 'http://cdn/f.mp4', posicao: 42, callbacks: coletor().cb });
  a.deepEqual(p.chamadas, [
    ['SetTotalBufferSize', 40 * 1024 * 1024],
    ['SetDisplayArea', 0, 0, 960, 540],
    ['ResumePlay', 'http://cdn/f.mp4', 42]
  ]);
  pl.parar();
  ({ win, nos } = janela({ emTV: true }));
  p = nos.pluginPlayer = pluginInfolink(win, { ResumePlay: () => 0 });
  pl = M.criar(win);
  pl.abrir({ url: 'http://cdn/f.mp4', posicao: 42, callbacks: coletor().cb });
  a.deepEqual(nomes(p.chamadas), ['SetTotalBufferSize', 'SetDisplayArea', 'ResumePlay', 'InitPlayer', 'SetDisplayArea', 'StartPlayback']);
  a.deepEqual(p.chamadas[p.chamadas.length - 1], ['StartPlayback', 42]);
});

test('INFOLINK: Recusa de InitPlayer/StartPlayback cai para o SEF na mesma sessao', () => {
  const { win, nos } = janela({ emTV: true });
  const p = nos.pluginPlayer = pluginInfolink(win, { InitPlayer: () => 0 });
  const sef = nos.pluginSEF = { chamadas: [], Open: function () { this.chamadas.push(['Open'].concat([].slice.call(arguments))); return 1; },
    Execute: function () { const x = [].slice.call(arguments); this.chamadas.push(x); return x[0] === 'GetDuration' ? 5000 : 1; },
    Close: function () { this.chamadas.push(['Close']); } };
  const pl = M.criar(win), c = coletor();
  a.equal(pl.abrir({ url: 'http://cdn/f.m3u8', callbacks: c.cb }), true);
  a.deepEqual(nomes(p.chamadas), ['SetTotalBufferSize', 'InitPlayer', 'Stop']);
  a.deepEqual(sef.chamadas[0], ['Open', 'StreamingPlayer', '1.0', 'StreamingPlayer']);
  a.deepEqual(sef.chamadas[1], ['SetDisplayArea', 0, 0, 960, 540]);
  a.deepEqual(sef.chamadas[2], ['InitPlayer', 'http://cdn/f.m3u8|COMPONENT=HLS']);
  a.deepEqual(sef.chamadas[3], ['StartPlayback', 0]);
  a.equal(c.ev.erro.length, 0);
  a.equal(pl.backend(), 'sef');
  sef.OnEvent(12); a.equal(c.ev.ok.length, 1);
  sef.OnEvent(14, 2500); a.deepEqual(c.ev.tempo, [2500]);
  pl.parar();
  a.deepEqual(sef.chamadas.slice(-2), [['Stop'], ['Close']]);
});

test('INFOLINK: sem SEF, InitPlayer 0/StartPlayback 0 entregam aoErro(init/inicio) e chamam Stop', () => {
  for (const [metodo, motivo] of [['InitPlayer', 'init'], ['StartPlayback', 'inicio']]) {
    const { win, nos } = janela({ emTV: true });
    const p = nos.pluginPlayer = pluginInfolink(win, { [metodo]: () => 0 });
    const pl = M.criar(win), c = coletor();
    a.equal(pl.abrir({ url: 'http://cdn/f.mp4', callbacks: c.cb }), true);
    a.equal(c.ev.erro[0][0], motivo);
    a.equal(p.chamadas[p.chamadas.length - 1][0], 'Stop');
  }
});

test('SEF: Open/Execute, OnEvent 1..14, Jump e Close', () => {
  const { win, nos } = janela({ emTV: true });
  const sef = nos.pluginSEF = { chamadas: [], aberto: 0, duracao: 90000,
    Open: function () { this.aberto++; this.chamadas.push(['Open'].concat([].slice.call(arguments))); return 1; },
    Execute: function (cmd) {
      const x = [].slice.call(arguments); this.chamadas.push(x);
      if (cmd === 'GetDuration') return this.duracao;
      return 1;
    },
    Close: function () { this.chamadas.push(['Close']); } };
  const pl = M.criar(win), c = coletor();
  a.equal(pl.modo(), 'sef');
  pl.abrir({ url: 'http://cdn/ao-vivo', vivo: true, callbacks: c.cb });
  a.deepEqual(sef.chamadas[0], ['Open', 'StreamingPlayer', '1.0', 'StreamingPlayer']);
  a.deepEqual(sef.chamadas[1], ['SetDisplayArea', 0, 0, 960, 540]);
  a.deepEqual(sef.chamadas[2], ['InitPlayer', 'http://cdn/ao-vivo|HLSSLIDING|COMPONENT=HLS']);
  a.deepEqual(sef.chamadas[3], ['StartPlayback', 0]);
  sef.OnEvent(9); // STREAM_INFO_READY
  a.deepEqual(c.ev.duracao, [90000]);
  sef.OnEvent(12); // BUFFERING_COMPLETE
  a.equal(pl.pronto(), true); a.equal(c.ev.ok.length, 1);
  sef.OnEvent(14, 12345); a.deepEqual(c.ev.tempo, [12345]);
  a.equal(pl.buscar(5), true);
  a.deepEqual(sef.chamadas[sef.chamadas.length - 1], ['JumpBackward', 7]);
  a.equal(pl.buscar(50), true);
  a.deepEqual(sef.chamadas[sef.chamadas.length - 1], ['JumpForward', 45]);
  sef.OnEvent(8); // RENDERING_COMPLETE
  a.equal(c.ev.fim, 1);
  a.deepEqual(sef.chamadas.slice(-2), [['Stop'], ['Close']]);
  // SEF nao-HLS usa o player "Player".
  const j2 = janela({ emTV: true });
  const s2 = j2.nos.pluginSEF = { chamadas: [], Open: function () { this.chamadas.push(['Open'].concat([].slice.call(arguments))); return 1; }, Execute: function () { this.chamadas.push([].slice.call(arguments)); return 1; }, Close() {} };
  const p2 = M.criar(j2.win); p2.abrir({ url: 'http://cdn/filme.mp4', callbacks: coletor().cb });
  a.deepEqual(s2.chamadas[0], ['Open', 'Player', '1.010', 'Player']);
  a.deepEqual(s2.chamadas[3], ['StartPlayback', 0]);
});

test('SEF: erros 1,2,3,4,6 viram motivos e param a sessao', () => {
  const casos = [[1, 'conexao'], [2, 'auth'], [3, 'nao-encontrado'], [4, 'conexao'], [6, 'render']];
  for (const [cod, motivo] of casos) {
    const { win, nos } = janela({ emTV: true });
    const sef = nos.pluginSEF = { chamadas: [], Open: () => 1, Execute: function (c) { this.chamadas.push([].slice.call(arguments)); return 1; }, Close: function () { this.chamadas.push(['Close']); } };
    const pl = M.criar(win), c = coletor();
    pl.abrir({ url: 'http://cdn/f.mp4', callbacks: c.cb });
    sef.OnEvent(cod, 0);
    a.equal(c.ev.erro[0][0], motivo, 'evento ' + cod);
    a.equal(pl.estado(), 'parado'); a.ok(sef.chamadas.some(x => x[0] === 'Close'));
  }
});

test('areas: alternar cheia/osd chama SetDisplayArea no plano 960x540', () => {
  const { win, nos } = janela({ emTV: true });
  const p = nos.pluginPlayer = pluginInfolink(win);
  const pl = M.criar(win);
  pl.abrir({ url: 'http://cdn/f.mp4', callbacks: coletor().cb });
  pl.area('osd'); a.deepEqual(p.chamadas[p.chamadas.length - 1], ['SetDisplayArea', 140, 0, 680, 383]);
  pl.area('cheia'); a.deepEqual(p.chamadas[p.chamadas.length - 1], ['SetDisplayArea', 0, 0, 960, 540]);
  pl.area('qualquer'); a.deepEqual(p.chamadas[p.chamadas.length - 1], ['SetDisplayArea', 0, 0, 960, 540]);
});

test('pausar/continuar: so depois de pronto; estado e retorno do plugin sao respeitados', () => {
  const { win, nos } = janela({ emTV: true });
  const p = nos.pluginPlayer = pluginInfolink(win, { Pause: () => 1, Resume: () => 1 });
  const pl = M.criar(win);
  pl.abrir({ url: 'http://cdn/f.mp4', callbacks: coletor().cb });
  a.equal(pl.pausar(), false);
  evento(win, p.OnBufferingComplete);
  a.equal(pl.pausar(), true); a.equal(pl.pausado(), true); a.equal(pl.tocando(), false);
  a.equal(pl.continuar(), true); a.equal(pl.pausado(), false); a.equal(pl.tocando(), true);
  a.ok(p.chamadas.some(x => x[0] === 'Pause')); a.ok(p.chamadas.some(x => x[0] === 'Resume'));
  pl.parar();
  a.equal(pl.pausar(), false); a.equal(pl.continuar(), false);
});

test('buscar: JumpForward/JumpBackward em segundos; se o plugin recusar, reabre no alvo', () => {
  let { win, nos } = janela({ emTV: true });
  let p = nos.pluginPlayer = pluginInfolink(win);
  let pl = M.criar(win);
  pl.abrir({ url: 'http://cdn/filme.mp4', callbacks: coletor().cb });
  evento(win, p.OnBufferingComplete);
  eventoCom(win, p.OnCurrentPlayTime, 60000);
  a.equal(pl.buscar(30), true);
  a.deepEqual(p.chamadas[p.chamadas.length - 1], ['JumpBackward', 30]);
  a.equal(pl.tempo(), 30000);
  a.equal(pl.buscar(50), true);
  a.deepEqual(p.chamadas[p.chamadas.length - 1], ['JumpForward', 20]);
  pl.parar();

  ({ win, nos } = janela({ emTV: true }));
  p = nos.pluginPlayer = pluginInfolink(win, { JumpForward: () => 0 });
  pl = M.criar(win);
  pl.abrir({ url: 'http://cdn/filme.mp4', callbacks: coletor().cb });
  evento(win, p.OnBufferingComplete);
  eventoCom(win, p.OnCurrentPlayTime, 10000);
  a.equal(pl.buscar(70), true);
  // Sequencia: JumpForward(60) recusado -> Stop -> SetDisplayArea -> ResumePlay(url, 70)
  a.deepEqual(p.chamadas.slice(-4), [['JumpForward', 60], ['Stop'], ['SetDisplayArea', 0, 0, 960, 540], ['ResumePlay', 'http://cdn/filme.mp4', 70]]);
  a.equal(pl.tempo(), 70000); a.equal(pl.estado(), 'tocando');
});

test('watchdog: sem sinal de vida dispara aoErro(tempo) e para a sessao', async () => {
  const { win, nos } = janela({ emTV: true });
  const p = nos.pluginPlayer = pluginInfolink(win);
  const pl = M.criar(win, { limiteAbertura: 25 }), c = coletor();
  pl.abrir({ url: 'http://cdn/f.mp4', callbacks: c.cb });
  await esperar(70);
  a.deepEqual(c.ev.erro.map(e => e[0]), ['tempo']);
  a.equal(pl.estado(), 'parado');
  a.equal(p.chamadas[p.chamadas.length - 1][0], 'Stop');
});

test('callbacks de sessao antiga sao ignorados depois de abrir outra sessao', () => {
  const { win, nos } = janela({ emTV: true });
  const p = nos.pluginPlayer = pluginInfolink(win);
  const pl = M.criar(win), c1 = coletor(), c2 = coletor();
  pl.abrir({ url: 'http://cdn/a.mp4', callbacks: c1.cb });
  const antigos = { pronto: p.OnBufferingComplete, tempo: p.OnCurrentPlayTime, erro: p.OnConnectionFailed };
  const s1 = p.OnBufferingComplete.split('.')[1].split('_')[0];
  pl.abrir({ url: 'http://cdn/b.mp4', callbacks: c2.cb });
  const s2 = p.OnBufferingComplete.split('.')[1].split('_')[0];
  a.notEqual(s1, s2);
  evento(win, antigos.pronto); eventoCom(win, antigos.tempo, 5000); evento(win, antigos.erro);
  a.equal(c1.ev.ok.length, 0); a.equal(c1.ev.tempo.length, 0); a.equal(c1.ev.erro.length, 0);
  a.equal(c2.ev.ok.length, 0);
  evento(win, p.OnBufferingComplete);
  a.equal(c2.ev.ok.length, 1);
  // A sessao nova continua sendo a unica ativa.
  a.equal(pl.pronto(), true);
});

test('fora da TV: HTML5 <video> como previa; nunca na TV', async () => {
  const v = videoFalso();
  const { win } = janela({ emTV: false, criarVideo: () => v });
  const pl = M.criar(win), c = coletor();
  const tela = { appendChild: function (x) { this.filho = x; } };
  pl.anexar(tela);
  a.equal(pl.modo(), 'html5');
  a.equal(pl.abrir({ url: 'http://cdn/f.mp4', posicao: 12, callbacks: c.cb }), true);
  a.equal(tela.filho, v); a.equal(v.src, 'http://cdn/f.mp4'); a.equal(v.plays, 1);
  v.duration = 100; v.onloadedmetadata();
  a.deepEqual(c.ev.duracao, [100000]); a.equal(v.currentTime, 12);
  v.onplaying(); a.equal(pl.pronto(), true); a.equal(c.ev.ok.length, 1);
  v.currentTime = 15; v.ontimeupdate(); a.deepEqual(c.ev.tempo, [15000]);
  a.equal(pl.buscar(40), true); a.equal(v.currentTime, 40);
  a.equal(pl.pausar(), true); a.equal(pl.continuar(), true);
  v.onended(); a.equal(c.ev.fim, 1);
  a.ok(v.chamadas.includes('pause')); a.ok(v.chamadas.includes('removeAttribute:src'));

  // Na TV, sem plugins, nao ha queda silenciosa para HTML5.
  const sem = janela({ emTV: true });
  const pl2 = M.criar(sem.win), c2 = coletor();
  a.equal(pl2.modo(), 'nenhum');
  a.equal(pl2.abrir({ url: 'http://cdn/f.mp4', callbacks: c2.cb }), false);
  a.equal(c2.ev.erro.length, 0); a.equal(c2.ev.ok.length, 0);
  a.match(pl2.diagnostico()[0], /backend nenhum/);
  let html5Chamado = false;
  const w3 = { OrsayTV: { emTV: () => true }, document: { getElementById: () => null, createElement: () => { html5Chamado = true; return {}; } } };
  a.equal(M.criar(w3).abrir({ url: 'http://cdn/f.mp4' }), false);
  a.equal(html5Chamado, false);
});

test('diagnostico lista backend, area, ultima URL (inclusive query) e eventos', () => {
  const { win, nos } = janela({ emTV: true });
  nos.pluginPlayer = pluginInfolink(win);
  const pl = M.criar(win);
  a.match(pl.diagnostico()[0], /backend infolink/);
  pl.abrir({ url: 'http://cdn/filme.m3u8?token=abc', callbacks: coletor().cb });
  const d = pl.diagnostico().join('\n');
  a.match(d, /Area do video: cheia \[0, 0, 960, 540\]/);
  a.match(d, /http:\/\/cdn\/filme\.m3u8\?token=abc\|COMPONENT=HLS/);
  a.match(d, /abrir infolink VOD/);
  a.ok(Array.isArray(pl.eventos())); a.ok(pl.eventos().length >= 1);
});
