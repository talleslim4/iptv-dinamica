'use strict';
/* Teste de ponta a ponta da PRÉVIA do widget no Chrome headless (CDP), sem dependências npm.
 *
 * O que ele prova: o app carrega sem erros de script, a interface renderiza em 1280x720,
 * o controle remoto sintético navega menu/conteúdo, o player HTML5 de prévia toca um MP4 local,
 * o failover de fontes funciona (fonte 404 -> fonte boa), pausa/busca/Continuar assistindo,
 * favoritos com OK longo, fallback de OK sem keyup, campo de busca (Backspace não é sequestrado)
 * e a tela de diagnóstico. Também salva capturas em orsay/docs/capturas/.
 *
 * O que ele NÃO prova: nada sobre a TV física, os plugins Legacy (INFOLINK/SEF) ou o WebKit do Orsay.
 * Por isso o Player aparece como "backend html5" (prévia) e o OrsayTV como "Modo: Navegador".
 *
 * Requer: Chrome/Chromium instalado (ou CHROME_PATH) e ffmpeg no PATH (só para gerar o MP4 de teste).
 * Rode: node --test orsay/testes/chrome.test.js
 */
const { test, before, after } = require('node:test');
const a = require('node:assert');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const http = require('node:http');
const cp = require('node:child_process');

const RAIZ = path.resolve(__dirname, '..');
const APP = path.join(RAIZ, 'app');
const CAPTURAS = path.join(RAIZ, 'docs', 'capturas');

const MIME = {
  '.html': 'text/html; charset=utf-8', '.js': 'application/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8', '.ttf': 'font/ttf', '.otf': 'font/otf',
  '.png': 'image/png', '.svg': 'image/svg+xml', '.json': 'application/json; charset=utf-8',
  '.txt': 'text/plain; charset=utf-8'
};

function esperar(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }

function acharChrome() {
  const candidatos = [process.env.CHROME_PATH,
    'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe',
    'C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe',
    'C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe',
    '/usr/bin/google-chrome', '/usr/bin/chromium', '/usr/bin/chromium-browser',
    '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'];
  for (const c of candidatos) if (c && fs.existsSync(c)) return c;
  return null;
}

function gerarVideo(destino) {
  const r = cp.spawnSync('ffmpeg', ['-y', '-hide_banner', '-loglevel', 'error', '-f', 'lavfi', '-i',
    'testsrc=size=320x180:rate=12', '-t', '45', '-c:v', 'libx264', '-preset', 'veryfast', '-crf', '34',
    '-profile:v', 'baseline', '-pix_fmt', 'yuv420p', '-g', '12', '-movflags', '+faststart', destino],
    { encoding: 'utf8' });
  return r.status === 0 && fs.existsSync(destino) && fs.statSync(destino).size > 0;
}

/* ------------------------------------------------------------------ servidor local de prévia */
function criarServidor(videoBuf, playlist) {
  return http.createServer(function (req, res) {
    const u = new URL(req.url, 'http://127.0.0.1');
    let p;
    try { p = decodeURIComponent(u.pathname); } catch (e) { p = u.pathname; }
    const m = req.method || 'GET';
    function simples(status, tipo, corpo) {
      res.writeHead(status, { 'Content-Type': tipo, 'Content-Length': Buffer.byteLength(corpo), 'Cache-Control': 'no-store' });
      res.end(m === 'HEAD' ? undefined : corpo);
    }
    if (p.startsWith('/$MANAGER_WIDGET/')) { return simples(200, 'application/javascript; charset=utf-8', '/* stub: API Legacy ausente na previa */\n'); }
    if (p === '/favicon.ico') { res.writeHead(204); return res.end(); }
    if (p === '/teste.m3u') { return simples(200, 'audio/x-mpegurl; charset=utf-8', playlist()); }
    if (p === '/nao-existe.mp4') { return simples(404, 'text/plain; charset=utf-8', 'nao existe'); }
    if (p === '/video.mp4' || p === '/canal-um' || p === '/canal-dois') {
      const total = videoBuf.length, range = req.headers.range;
      if (range) {
        const mm = /^bytes=(\d*)-(\d*)$/.exec(String(range));
        let ini = mm && mm[1] ? parseInt(mm[1], 10) : 0, fim = mm && mm[2] ? parseInt(mm[2], 10) : total - 1;
        if (!isFinite(ini) || ini < 0) ini = 0;
        if (!isFinite(fim) || fim >= total) fim = total - 1;
        if (ini > fim || ini >= total) { res.writeHead(416, { 'Content-Range': 'bytes */' + total }); return res.end(); }
        res.writeHead(206, { 'Content-Type': 'video/mp4', 'Content-Range': 'bytes ' + ini + '-' + fim + '/' + total,
          'Accept-Ranges': 'bytes', 'Content-Length': fim - ini + 1, 'Cache-Control': 'no-store' });
        return res.end(m === 'HEAD' ? undefined : videoBuf.subarray(ini, fim + 1));
      }
      res.writeHead(200, { 'Content-Type': 'video/mp4', 'Accept-Ranges': 'bytes', 'Content-Length': total, 'Cache-Control': 'no-store' });
      return res.end(m === 'HEAD' ? undefined : videoBuf);
    }
    // Arquivos estáticos do app (somente leitura, sem sair da pasta app/).
    const rel = p === '/' ? '/index.html' : p;
    const alvo = path.normalize(path.join(APP, rel));
    if (!alvo.startsWith(APP + path.sep) || !fs.existsSync(alvo) || !fs.statSync(alvo).isFile()) {
      return simples(404, 'text/plain; charset=utf-8', 'nao encontrado');
    }
    if (m !== 'GET' && m !== 'HEAD') { res.writeHead(405); return res.end(); }
    const corpo = fs.readFileSync(alvo);
    res.writeHead(200, { 'Content-Type': MIME[path.extname(alvo).toLowerCase()] || 'application/octet-stream',
      'Content-Length': corpo.length, 'Cache-Control': 'no-store' });
    res.end(m === 'HEAD' ? undefined : corpo);
  });
}

/* ------------------------------------------------------------------ Chrome + CDP */
function abrirChrome(exe) {
  const perfil = fs.mkdtempSync(path.join(os.tmpdir(), 'orsay-chrome-'));
  const args = ['--headless=new', '--remote-debugging-port=0', '--user-data-dir=' + perfil, '--no-first-run',
    '--no-default-browser-check', '--disable-gpu', '--disable-extensions', '--hide-scrollbars', '--mute-audio',
    '--window-size=1280,720', '--autoplay-policy=no-user-gesture-required', '--disable-background-networking',
    '--disable-sync', '--disable-component-update', 'about:blank'];
  const proc = cp.spawn(exe, args, { stdio: ['ignore', 'ignore', 'pipe'] });
  return new Promise(function (resolve, reject) {
    let buf = '', resolvido = false;
    const t = setTimeout(function () { if (!resolvido) reject(new Error('Chrome nao abriu o DevTools em 25s: ' + buf.slice(-400))); }, 25000);
    proc.stderr.on('data', function (d) {
      buf += d.toString();
      const m = buf.match(/DevTools listening on (ws:\/\/[^\s]+)/);
      if (m && !resolvido) { resolvido = true; clearTimeout(t); resolve({ proc, perfil, porta: Number(new URL(m[1]).port) }); }
    });
    proc.on('exit', function (c) { if (!resolvido) { clearTimeout(t); reject(new Error('Chrome saiu antes do DevTools (codigo ' + c + ')')); } });
  });
}

function conectar(wsUrl) {
  return new Promise(function (resolve, reject) {
    const ws = new WebSocket(wsUrl);
    let seq = 0; const pend = new Map(), ouvintes = [];
    ws.addEventListener('open', function () {
      resolve({
        send: function (method, params) {
          return new Promise(function (res, rej) {
            const id = ++seq; pend.set(id, { res, rej });
            ws.send(JSON.stringify({ id, method, params: params || {} }));
          });
        },
        on: function (f) { ouvintes.push(f); },
        fechar: function () { try { ws.close(); } catch (e) { /* ignora */ } }
      });
    });
    ws.addEventListener('error', function () { reject(new Error('falha no WebSocket do DevTools')); });
    ws.addEventListener('message', function (ev) {
      let msg; try { msg = JSON.parse(String(ev.data)); } catch (e) { return; }
      if (msg.id && pend.has(msg.id)) {
        const p = pend.get(msg.id); pend.delete(msg.id);
        if (msg.error) p.rej(new Error(msg.error.message || JSON.stringify(msg.error))); else p.res(msg.result);
      } else if (msg.method) {
        ouvintes.forEach(function (f) { try { f(msg); } catch (e) { /* ignora */ } });
      }
    });
  });
}

/* ------------------------------------------------------------------ estado compartilhado */
let cdp = null, chrome = null, servidor = null, base = '', tmpDir = '', motivoSkip = '';
const erros = [];          // erros de JS/console coletados durante TODO o teste
const logErros = [];       // entradas de rede/Log (404 esperados do teste de failover)
let semCatalogo = false;   // true só no teste "sem lista configurada": serve config.js com CATALOGO_PADRAO = ''

async function ev(expr) {
  const r = await cdp.send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true });
  if (r.exceptionDetails) {
    const d = r.exceptionDetails;
    throw new Error('Erro na pagina: ' + ((d.exception && d.exception.description) || d.text));
  }
  return r.result.value;
}
async function enviarTecla(tipo, codigo) {
  return ev('(function(){ var e=document.createEvent("Event"); e.initEvent(' + JSON.stringify(tipo) + ', true, true); e.keyCode=' +
    Number(codigo) + '; e.which=' + Number(codigo) + '; document.dispatchEvent(e); return e.defaultPrevented; })()');
}
async function teclar(codigo) { const p = await enviarTecla('keydown', codigo); await enviarTecla('keyup', codigo); return p; }
async function esperarPor(expr, ms, desc) {
  const limite = Date.now() + (ms || 8000);
  while (Date.now() < limite) {
    try { if (await ev('!!(' + expr + ')')) return true; } catch (e) { /* tenta de novo */ }
    await esperar(80);
  }
  throw new Error('Tempo esgotado esperando: ' + (desc || expr));
}
async function capturar(nome) {
  const r = await cdp.send('Page.captureScreenshot', { format: 'png' });
  fs.mkdirSync(CAPTURAS, { recursive: true });
  fs.writeFileSync(path.join(CAPTURAS, nome + '.png'), Buffer.from(r.data, 'base64'));
}
async function focarTexto() {
  return ev('(function(){ var e=document.querySelector(".foco"); return e ? String(e.textContent || "") : ""; })()');
}

before(async function () {
  const exe = acharChrome();
  if (!exe) { motivoSkip = 'Chrome/Chromium nao encontrado (defina CHROME_PATH)'; return; }
  tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'orsay-previa-'));
  const video = path.join(tmpDir, 'video.mp4');
  if (!gerarVideo(video)) { motivoSkip = 'ffmpeg nao disponivel para gerar o video de teste'; return; }
  const videoBuf = fs.readFileSync(video);
  // A playlist é montada só depois que o servidor sobe (a porta aleatória já está em `base`).
  const sv = criarServidor(videoBuf, function () {
    return [
      '#EXTM3U',
      '#EXTINF:-1 group-title="Teste",Canal Local Um',
      base + '/canal-um',
      '#EXTINF:-1 group-title="Teste",Canal Local Dois',
      base + '/canal-dois',
      '#EXTINF:-1 group-title="Filmes",Filme Local (2024)',
      base + '/nao-existe.mp4',
      '#EXTINF:-1 group-title="Filmes",Filme Local (2024)',
      base + '/video.mp4',
      '#EXTINF:-1 group-title="Filmes",Outro Filme (2023)',
      base + '/video.mp4'
    ].join('\n');
  });
  servidor = sv;
  await new Promise(function (res, rej) { sv.on('error', rej); sv.listen(0, '127.0.0.1', res); });
  base = 'http://127.0.0.1:' + sv.address().port;

  chrome = await abrirChrome(exe);
  const lista = await (await fetch('http://127.0.0.1:' + chrome.porta + '/json/list')).json();
  const pagina = lista.find(function (x) { return x.type === 'page'; });
  if (!pagina) throw new Error('Chrome sem alvo de pagina');
  cdp = await conectar(pagina.webSocketDebuggerUrl);
  cdp.on(function (m) {
    // Nada de rede externa durante o teste: só o servidor local responde; o resto é bloqueado.
    if (m.method === 'Fetch.requestPaused') {
      const pedido = m.params;
      const u = String((pedido.request && pedido.request.url) || '');
      // No teste "sem lista configurada": entrega o config.js com o catálogo padrão zerado, para o app
      // cair no galho sem config (que abre Ajustes em vez de tentar o catálogo embutido).
      if (semCatalogo && /\/js\/config\.js(\?|$)/.test(u)) {
        const original = fs.readFileSync(path.join(APP, 'js', 'config.js'), 'utf8');
        const corpo = original.replace(/window\.CATALOGO_PADRAO\s*=\s*'[^']*';/, "window.CATALOGO_PADRAO = '';");
        cdp.send('Fetch.fulfillRequest', { requestId: pedido.requestId, responseCode: 200,
          responseHeaders: [{ name: 'Content-Type', value: 'application/javascript; charset=utf-8' }],
          body: Buffer.from(corpo, 'utf8').toString('base64') }).catch(function () {});
        return;
      }
      const local = u.indexOf(base + '/') === 0 || u.indexOf('data:') === 0 || u.indexOf('blob:') === 0;
      cdp.send(local ? 'Fetch.continueRequest' : 'Fetch.failRequest', local ? { requestId: pedido.requestId } : { requestId: pedido.requestId, errorReason: 'BlockedByClient' }).catch(function () {});
      return;
    }
    if (m.method === 'Runtime.exceptionThrown') {
      const d = m.params.exceptionDetails;
      erros.push('excecao: ' + (((d.exception && d.exception.description) || d.text) + '').split('\n')[0]);
    } else if (m.method === 'Runtime.consoleAPICalled' && (m.params.type === 'error' || m.params.type === 'warning')) {
      erros.push('console.' + m.params.type + ': ' + m.params.args.map(function (x) { return x.value !== undefined ? String(x.value) : (x.description || ''); }).join(' '));
    } else if (m.method === 'Log.entryAdded' && m.params.entry.level === 'error') {
      logErros.push({ texto: m.params.entry.text, url: m.params.entry.url || '' });
    }
  });
  await cdp.send('Runtime.enable');
  await cdp.send('Page.enable');
  await cdp.send('Log.enable');
  await cdp.send('Fetch.enable', { patterns: [{ urlPattern: '*', requestStage: 'Request' }] });
  await cdp.send('Emulation.setDeviceMetricsOverride', { width: 1280, height: 720, screenWidth: 1280, screenHeight: 720, deviceScaleFactor: 1, mobile: false });
  // Semeia a lista M3U local só na primeira carga; recargas posteriores preservam o que o teste gravou.
  await cdp.send('Page.addScriptToEvaluateOnNewDocument', {
    source: '(function(){ try { if (!localStorage.getItem("__orsay_teste_semeado")) {' +
      ' localStorage.setItem("config", JSON.stringify({ tipo: "m3u", url: ' + JSON.stringify(base + '/teste.m3u') + ' }));' +
      ' localStorage.removeItem("favoritos"); localStorage.removeItem("continuar"); localStorage.removeItem("fonteBoa");' +
      ' localStorage.removeItem("semAdulto"); localStorage.setItem("__orsay_teste_semeado", "1"); } } catch (e) {} })();'
  });

  await cdp.send('Page.navigate', { url: base + '/index.html' });
  await esperarPor('document.readyState === "complete" && !!document.querySelector("#conteudo .poster")', 15000, 'tela inicial com cartoes');
  await ev('document.fonts && document.fonts.ready ? document.fonts.ready.then(function(){ return true; }) : true');
  await esperar(150);
});

after(async function () {
  if (cdp) cdp.fechar();
  if (chrome && chrome.proc) {
    try {
      if (process.platform === 'win32') cp.spawnSync('taskkill', ['/PID', String(chrome.proc.pid), '/T', '/F'], { stdio: 'ignore' });
      else chrome.proc.kill('SIGKILL');
    } catch (e) { /* ignora */ }
  }
  if (servidor) { try { servidor.close(); } catch (e) { /* ignora */ } }
  if (chrome && chrome.perfil) { try { fs.rmSync(chrome.perfil, { recursive: true, force: true, maxRetries: 5, retryDelay: 100 }); } catch (e) { /* ignora */ } }
  if (tmpDir) { try { fs.rmSync(tmpDir, { recursive: true, force: true }); } catch (e) { /* ignora */ } }
});

/* ------------------------------------------------------------------ testes */
test('carrega a tela Início sem erros de script, em modo Navegador (prévia)', async function (t) {
  if (motivoSkip) return t.skip(motivoSkip);
  a.equal(await ev('document.title'), 'Minha TV');
  a.deepEqual(await ev('(function(){ var o=[], e=document.querySelectorAll("#menu .mi"); for (var i=0;i<e.length;i++) o.push(String(e[i].textContent).replace(/^\\s+|\\s+$/g,"")); return o; })()'),
    ['Início', 'Ao vivo', 'Filmes', 'Séries', 'Infantil', 'Minha lista', 'Buscar', 'Ajustes']);
  a.equal(await ev('document.querySelector("#menu .mi.foco") === document.querySelector("#menu .mi")'), true, 'foco inicial no Início do menu');
  // A tela Início não tem título h1 (só fileiras); confere que a vista certa foi montada.
  a.equal(await ev('!!document.querySelector("#conteudo .vista") && document.querySelectorAll("#conteudo .vista").length === 1'), true);
  const titulos = await ev('(function(){ var f=document.querySelectorAll("#conteudo .fileira h2"), o=[]; for (var i=0;i<f.length;i++) o.push(String(f[i].textContent)); return o; })()');
  a.ok(titulos.some(function (x) { return /Canais/.test(x); }), 'fileira de canais: ' + titulos.join(' | '));
  a.ok(titulos.some(function (x) { return /Filmes recentes/.test(x); }), 'fileira de filmes: ' + titulos.join(' | '));
  const posters = await ev('(function(){ var p=document.querySelectorAll("#conteudo .poster"), o=[]; for (var i=0;i<p.length;i++) o.push(String(p[i].querySelector(".t").textContent)); return o; })()');
  a.equal(posters.length, 4, 'posters: ' + posters.join(' | '));
  a.deepEqual(posters, ['Canal Local Um', 'Canal Local Dois', 'Filme Local', 'Outro Filme']);
  // Tudo dentro do palco 1280x720 e sem rolagem na janela.
  const dim = await ev('(function(){ var p=document.getElementById("palco").getBoundingClientRect(); return { w: p.width, h: p.height, l: p.left, t: p.top, sw: document.documentElement.scrollWidth, sh: document.documentElement.scrollHeight }; })()');
  a.deepEqual(dim, { w: 1280, h: 720, l: 0, t: 0, sw: 1280, sh: 720 });
  const diag = await ev('window.MinhaTVDiag()');
  a.match(diag, /Modo: Navegador \(previa; nao prova funcionamento na TV\)/);
  a.match(diag, /Versao do port: 1\.7\.4-orsay\.1/);
  a.match(diag, /pluginPlayer \(INFOLINK Player\): InitPlayer nao, StartPlayback nao, Stop nao/);
  a.match(diag, /Armazenamento: localStorage/);
  a.match(diag, /Player: backend html5 \(parado\)/);
  a.deepEqual(erros, [], 'sem erros de script/console');
  await capturar('01-inicio');
});

test('controle remoto: setas andam no menu e no conteúdo; OK abre canal ao vivo; pausa/continua; Voltar fecha', async function (t) {
  if (motivoSkip) return t.skip(motivoSkip);
  // ► entra no conteúdo (primeiro cartão: Canal Local Um)
  await teclar(39);
  a.equal(await ev('String(document.querySelector("#conteudo .foco .t").textContent)'), 'Canal Local Um');
  // ► vai ao segundo cartão e ◄ volta
  await teclar(39);
  a.equal(await ev('String(document.querySelector("#conteudo .foco .t").textContent)'), 'Canal Local Dois');
  await teclar(37);
  a.equal(await ev('String(document.querySelector("#conteudo .foco .t").textContent)'), 'Canal Local Um');
  // OK (13) abre o canal no player HTML5 de prévia
  await teclar(13);
  await esperarPor('!document.getElementById("player").className.match(/oculto/) && window.Player.estado() === "tocando"', 10000, 'canal ao vivo tocando');
  a.equal(await ev('window.Player.backend()'), 'html5');
  a.equal(await ev('window.Player.modo()'), 'html5');
  const faixa = await ev('(function(){ var f=document.querySelector("#player .faixa"); return { oculto: /oculto/.test(f.className), txt: String(f.textContent) }; })()');
  a.equal(faixa.oculto, false, 'faixa do canal visível');
  a.match(faixa.txt, /AO VIVO/); a.match(faixa.txt, /Canal Local Um/);
  a.match(faixa.txt, /Canal Local Dois/);
  a.equal(await ev('window.Player.area ? "ok" : "sem-area"'), 'ok');
  await esperarPor('(function(){ var v=document.querySelector("#player video.orsay-video"); return !!v && !v.paused && v.currentTime > 0.2; })()', 6000, 'video avancando');
  a.equal(await ev('document.querySelectorAll("#player video.orsay-video").length'), 1);
  a.match(await ev('window.Player.diagnostico().join("\\n")'), /sessao ativa: html5, tocando, pronto/);
  a.match(await ev('window.Player.urlAtual()'), /\/canal-um$/);
  a.equal(await ev('JSON.parse(localStorage.getItem("fonteBoa") || "{}")["canal:canal local um"] || ""'), await ev('window.Player.urlAtual()'));
  await esperar(250);
  await capturar('02-ao-vivo');
  // OK pausa (mostra a barra fixa); OK de novo continua
  await teclar(13);
  a.equal(await ev('window.Player.pausado()'), true);
  a.equal(await ev('document.querySelector("#player video.orsay-video").paused'), true);
  a.equal(await ev('(function(){ var c=document.querySelector("#player .pc"); return !!c && !/oculto/.test(c.className); })()'), true, 'barra de controles visível ao pausar');
  a.match(await ev('String(document.querySelector("#player .pc .t").textContent)'), /Canal Local Um/);
  await esperar(200);
  await capturar('03-ao-vivo-pausado');
  await teclar(13);
  a.equal(await ev('window.Player.pausado()'), false);
  await esperarPor('(function(){ var v=document.querySelector("#player video.orsay-video"); return !!v && !v.paused; })()', 4000, 'video retomado');
  // Voltar (461) fecha o player e devolve o foco ao cartão
  await teclar(461);
  await esperarPor('window.Player.estado() === "parado"', 4000, 'player parado');
  a.equal(await ev('(function(){ return /oculto/.test(document.getElementById("player").className); })()'), true);
  a.equal(await ev('window.MinhaTV.P.aberto()'), false);
  a.equal(await ev('String(document.querySelector("#conteudo .foco .t").textContent)'), 'Canal Local Um');
  a.equal(await ev('document.querySelectorAll("#player video").length'), 0, 'video removido da tela do player');
});

test('ao vivo: CIMA/BAIXO troca de canal (zapping) com faixa e nova sessão no player', async function (t) {
  if (motivoSkip) return t.skip(motivoSkip);
  await teclar(13); // abre Canal Local Um de novo
  await esperarPor('window.Player.estado() === "tocando" && /\\/canal-um$/.test(window.Player.urlAtual())', 10000, 'canal um tocando');
  await teclar(40); // BAIXO = próximo canal
  await esperarPor('/\\/canal-dois$/.test(window.Player.urlAtual()) && window.Player.estado() === "tocando"', 10000, 'canal dois tocando');
  const faixa = await ev('String(document.querySelector("#player .faixa").textContent)');
  a.match(faixa, /Canal Local Dois/);
  a.equal(await ev('document.querySelector("#player .faixa").className.indexOf("oculto") < 0'), true);
  // CHMAIS/CHMENOS (33/34) fazem o mesmo que CIMA/BAIXO no modo ao vivo
  await teclar(33);
  await esperarPor('/\\/canal-um$/.test(window.Player.urlAtual()) && window.Player.estado() === "tocando"', 10000, 'volta ao canal um com CHMAIS');
  await teclar(413); // PARAR também fecha o player
  await esperarPor('window.Player.estado() === "parado" && window.MinhaTV.P.aberto() === false', 4000, 'player fechado por PARAR');
});

test('filmes: OK abre o detalhe; Assistir faz failover (fonte 404 -> boa) no HTML5; pausa, busca e Continuar assistindo', async function (t) {
  if (motivoSkip) return t.skip(motivoSkip);
  await ev('window.MinhaTV.irPara("filmes")');
  await esperarPor('document.querySelector("#conteudo h1") && String(document.querySelector("#conteudo h1").textContent) === "Filmes"', 4000, 'seção Filmes');
  a.equal(await ev('String(document.querySelector("#conteudo .poster .t").textContent)'), 'Filme Local', 'primeiro cartão da grade de Filmes');
  // ► entra direto na grade (primeiro cartão), OK abre o detalhe
  await teclar(39);
  a.equal(await ev('String(document.querySelector("#conteudo .foco .t").textContent)'), 'Filme Local');
  await teclar(13);
  await esperarPor('!document.getElementById("detalhe").className.match(/oculto/)', 4000, 'tela de detalhe');
  a.equal(await ev('String(document.querySelector("#detalhe h1").textContent)'), 'Filme Local');
  const botoes = await ev('(function(){ var b=document.querySelectorAll("#detalhe .botao"), o=[]; for (var i=0;i<b.length;i++) o.push(String(b[i].textContent)); return o; })()');
  a.ok(botoes.indexOf('Assistir') >= 0, 'botões do detalhe: ' + botoes.join(' | '));
  a.ok(botoes.indexOf('Minha lista') >= 0);
  a.match(await ev('String(document.querySelector("#detalhe .foco").textContent)'), /^Assistir$/);
  await esperar(150);
  await capturar('04-detalhe');
  // OK em Assistir: fonte 1 responde 404, o app sonda e cai para a fonte 2 (mesmo filme)
  await teclar(13);
  await esperarPor('!document.getElementById("player").className.match(/oculto/) && window.Player.estado() === "tocando"', 12000, 'filme tocando após failover');
  await esperarPor('/\\/video\\.mp4$/.test(window.Player.urlAtual())', 4000, 'fonte boa selecionada');
  const evs = await ev('window.Player.eventos().join("\\n")');
  a.match(evs, /abrir html5 VOD pos=0 url=.*\/nao-existe\.mp4/);
  a.match(evs, /abrir html5 VOD pos=0 url=.*\/video\.mp4/);
  a.match(evs, /pronto \(html5\)/);
  a.match(await ev('window.Player.diagnostico().join("\\n")'), /sessao ativa: html5, tocando, pronto/);
  await esperarPor('(function(){ var v=document.querySelector("#player video.orsay-video"); return !!v && !v.paused && v.currentTime > 0.2; })()', 6000, 'video do filme avancando');
  // pausa: barra mostra o título e "Fonte 2 de 2"
  await teclar(13);
  a.equal(await ev('window.Player.pausado()'), true);
  const sub = await ev('String(document.querySelector("#player .pc .s").textContent)');
  a.match(sub, /Fonte 2 de 2/, 'indica a segunda fonte: ' + sub);
  a.equal(await ev('String(document.querySelector("#player .pc .t").textContent)'), 'Filme Local (2024)');
  await esperar(150);
  await capturar('05-filme-pausado');
  await teclar(13); // continua
  a.equal(await ev('window.Player.pausado()'), false);
  // AVANÇAR (417) busca +10 s por toque (aplicado 500 ms depois)
  const t0 = await ev('document.querySelector("#player video.orsay-video").currentTime');
  await teclar(417);
  await esperarPor('window.Player.tempo() >= ' + Math.round((t0 + 9) * 1000), 3000, 'salto de +10s');
  await teclar(417);
  await esperarPor('window.Player.tempo() >= ' + Math.round((t0 + 19) * 1000), 3000, 'segundo salto de +10s');
  await teclar(417);
  await esperarPor('window.Player.tempo() >= ' + Math.round((t0 + 29) * 1000), 3000, 'terceiro salto de +10s');
  const tAgora = await ev('document.querySelector("#player video.orsay-video").currentTime');
  a.ok(tAgora >= 29, 'currentTime depois de 3 saltos: ' + tAgora);
  // pausa aos ~30 s: guarda "Continuar assistindo" (mínimo 30 s)
  await teclar(13);
  a.equal(await ev('window.Player.pausado()'), true);
  const cont = JSON.parse(await ev('localStorage.getItem("continuar") || "[]"'));
  const salvo = cont.filter(function (c) { return c.id === 'filme:filme local 2024'; })[0];
  a.ok(salvo, 'continuar gravado: ' + JSON.stringify(cont));
  a.ok(salvo.pos >= 29 && salvo.pos <= 60, 'posição salva: ' + salvo.pos);
  a.ok(salvo.dur >= 44 && salvo.dur <= 46, 'duração salva (ms->s): ' + salvo.dur);
  // Voltar com a pausa ativa fecha o player e reabre o detalhe, agora com "Continuar de"
  await teclar(461);
  await esperarPor('window.Player.estado() === "parado" && !document.getElementById("detalhe").className.match(/oculto/)', 5000, 'detalhe reaberto');
  const b2 = await ev('(function(){ var b=document.querySelectorAll("#detalhe .botao"), o=[]; for (var i=0;i<b.length;i++) o.push(String(b[i].textContent)); return o; })()');
  a.ok(b2.some(function (x) { return /^Continuar de \d+:\d\d$/.test(x); }), 'botão Continuar de: ' + b2.join(' | '));
  a.ok(b2.indexOf('Do início') >= 0);
  await teclar(461); // fecha o detalhe
  await esperarPor('document.getElementById("detalhe").className.match(/oculto/)', 4000, 'detalhe fechado');
  // Início mostra a fileira "Continuar assistindo"
  await ev('window.MinhaTV.irPara("inicio")');
  await esperarPor('(function(){ var f=document.querySelectorAll("#conteudo .fileira h2"), o=[]; for (var i=0;i<f.length;i++) o.push(String(f[i].textContent)); return o.some(function(x){ return /Continuar assistindo/.test(x); }); })()', 5000, 'fileira Continuar assistindo');
  const contTit = await ev('(function(){ var fs=document.querySelectorAll("#conteudo .fileira"), o=[]; for (var i=0;i<fs.length;i++) { if (/Continuar assistindo/.test(fs[i].textContent)) o.push(String(fs[i].querySelector(".poster .t").textContent)); } return o; })()');
  a.deepEqual(contTit, ['Filme Local']);
});

test('favoritos: segurar OK (700 ms) marca o canal sem abrir o player; Minha lista mostra o favorito', async function (t) {
  if (motivoSkip) return t.skip(motivoSkip);
  await esperarPor('!!document.querySelector("#menu .mi.foco") && /Início/.test(String(document.querySelector("#menu .mi.foco").textContent))', 4000, 'foco no menu Início');
  await teclar(39); // entra no conteúdo (a primeira fileira agora é "Continuar assistindo")
  // desce até a fileira "Canais" e para em Canal Local Um
  for (let i = 0; i < 4 && !/^Canal Local Um$/.test(await ev('String(document.querySelector("#conteudo .foco .t").textContent)')); i++) await teclar(40);
  a.equal(await ev('String(document.querySelector("#conteudo .foco .t").textContent)'), 'Canal Local Um');
  await enviarTecla('keydown', 13);       // segura OK
  await esperar(900);
  a.equal(await ev('window.MinhaTV.P.aberto()'), false, 'segurar OK não abre o player');
  await enviarTecla('keyup', 13);         // solta: não deve clicar
  await esperar(150);
  a.equal(await ev('window.MinhaTV.P.aberto()'), false, 'soltar depois de segurar não clica');
  const favs = JSON.parse(await ev('localStorage.getItem("favoritos") || "[]"'));
  a.deepEqual(favs, ['canal:canal local um']);
  a.equal(await ev('String(document.querySelector("#conteudo .foco .t").textContent)'), '★ Canal Local Um');
  await ev('window.MinhaTV.irPara("lista")');
  await esperarPor('(function(){ var p=document.querySelectorAll("#conteudo .poster"); return p.length === 1 && /Canal Local Um/.test(p[0].textContent); })()', 4000, 'Minha lista com o favorito');
  // tira o favorito segurando OK de novo
  await teclar(39);
  await enviarTecla('keydown', 13); await esperar(900); await enviarTecla('keyup', 13);
  await esperarPor('JSON.parse(localStorage.getItem("favoritos") || "[]").length === 0', 3000, 'favorito removido');
  await ev('window.MinhaTV.irPara("inicio")');
  await esperar(250);
});

test('OK sem keyup: clique é confirmado pelo temporizador de fallback; Backspace no campo de busca não é sequestrado', async function (t) {
  if (motivoSkip) return t.skip(motivoSkip);
  // Foco por mouseover (o app foca o elemento sob o ponteiro) no botão "Conteúdo adulto"
  await ev('window.MinhaTV.irPara("ajustes")');
  await esperarPor('document.querySelector("#conteudo h1") && String(document.querySelector("#conteudo h1").textContent) === "Ajustes"', 4000, 'seção Ajustes');
  await ev('(function(){ var b=document.querySelectorAll("#conteudo .botao"), alvo=null; for (var i=0;i<b.length;i++) if (/^Conteúdo adulto:/.test(b[i].textContent)) alvo=b[i];' +
    ' if (!alvo) throw new Error("botao filtro ausente"); alvo.dispatchEvent(new MouseEvent("mouseover", { bubbles: true })); return true; })()');
  a.equal(await ev('String(document.querySelector("#conteudo .foco").textContent)'), 'Conteúdo adulto: oculto');
  await enviarTecla('keydown', 13);       // sem keyup
  await esperar(300);
  a.equal(await ev('String(document.querySelector("#conteudo .foco").textContent)'), 'Conteúdo adulto: oculto', 'não clica no keydown');
  await esperarPor('String(document.querySelector("#conteudo .foco").textContent) === "Conteúdo adulto: visível"', 2500, 'fallback do OK (1600 ms)');
  a.equal(await ev('localStorage.getItem("semAdulto")'), 'false');
  await ev('(function(){ var e=document.createEvent("Event"); e.initEvent("keydown", true, true); e.keyCode=13; e.which=13; document.dispatchEvent(e); })()');
  await enviarTecla('keyup', 13);         // agora com keyup: cancela o fallback e clica na hora
  await esperar(150);
  a.equal(await ev('String(document.querySelector("#conteudo .foco").textContent)'), 'Conteúdo adulto: oculto');
  a.equal(await ev('localStorage.getItem("semAdulto")'), 'true');

  // Busca: ► foca o campo, OK dá foco real ao <input>, digitar filtra
  await ev('window.MinhaTV.irPara("buscar")');
  await esperarPor('!!document.querySelector("#conteudo .campo")', 4000, 'seção Buscar');
  await teclar(39);
  a.equal(await ev('document.querySelector("#conteudo .foco") === document.querySelector("#conteudo .campo")'), true, 'campo de busca focado');
  await teclar(13);
  a.equal(await ev('document.activeElement === document.querySelector("#conteudo .campo")'), true, 'input com foco real do DOM');
  await ev('(function(){ var c=document.querySelector("#conteudo .campo"); c.value="dois"; c.dispatchEvent(new Event("input", { bubbles: true })); return true; })()');
  await esperarPor('document.querySelectorAll("#conteudo .poster").length === 1 && /Canal Local Dois/.test(String(document.querySelector("#conteudo .poster").textContent))', 3000, 'resultado da busca');
  a.match(await ev('String(document.querySelector("#conteudo .nota").textContent)'), /^1 resultados/);
  // Backspace (8) dentro do input: não vira Voltar e não é bloqueado
  const prevBS = await teclar(8);
  a.equal(prevBS, false, 'Backspace não deve ser bloqueado no input');
  a.equal(await ev('document.activeElement === document.querySelector("#conteudo .campo")'), true, 'continua no input');
  a.equal(await ev('!!document.querySelector("#conteudo .campo")'), true, 'continua na seção Buscar');
  a.equal(await ev('window.MinhaTV.P.aberto()'), false);
  // Voltar (461) no input: só tira o foco do input (não fecha a seção)
  const prevVoltar = await teclar(461);
  a.equal(prevVoltar, true, 'Voltar é bloqueado no input');
  a.equal(await ev('document.activeElement !== document.querySelector("#conteudo .campo")'), true, 'input perdeu o foco');
  a.equal((await ev('String(document.querySelector("#conteudo .nota").textContent)')).indexOf('1 resultados'), 0, 'resultado da busca preservado');
  a.equal(await ev('document.querySelector("#conteudo .foco") === document.querySelector("#conteudo .campo")'), true, 'foco lógico segue no campo');
  await ev('window.MinhaTV.irPara("inicio")');
  await esperar(250);
});

test('diagnóstico: botão em Ajustes abre a tela sobre o palco, mostra os dados e Voltar fecha', async function (t) {
  if (motivoSkip) return t.skip(motivoSkip);
  await ev('window.MinhaTV.irPara("ajustes")');
  await esperarPor('String(document.querySelector("#conteudo h1").textContent) === "Ajustes"', 4000, 'seção Ajustes');
  await teclar(39); // entra no conteúdo (primeiro campo)
  // Desce até "Conteúdo adulto" e anda para a direita até "Diagnóstico da TV"
  // (os dois botões são inline-block e ficam lado a lado; BAIXO sozinho para no filtro).
  let achou = false, seq = [];
  for (let i = 0; i < 30 && !achou; i++) {
    const antes = await focarTexto();
    seq.push(antes.replace(/\s+/g, ' ').slice(0, 28));
    achou = /^Diagnóstico da TV$/.test(antes);
    if (achou) break;
    if (/^Conteúdo adulto:/.test(antes)) { await teclar(39); achou = /^Diagnóstico da TV$/.test(await focarTexto()); break; }
    await teclar(40);
    if (await focarTexto() === antes) await teclar(39); // nada abaixo: tenta a direita
  }
  a.equal(achou, true, 'foco chegou ao botão Diagnóstico da TV; percurso: ' + seq.join(' > '));
  await teclar(13);
  await esperarPor('!document.getElementById("diagnostico").className.match(/oculto/)', 3000, 'overlay de diagnóstico');
  const linhas = await ev('(function(){ var l=document.querySelectorAll("#diagnostico .diag-linha"), o=[]; for (var i=0;i<l.length;i++) o.push(String(l[i].textContent)); return o; })()');
  a.ok(linhas.length >= 12, 'linhas de diagnóstico: ' + linhas.length);
  const tudo = linhas.join('\n');
  a.match(tudo, /^Modo: Navegador \(previa; nao prova funcionamento na TV\)/m);
  a.match(tudo, /^Versao do port: 1\.7\.4-orsay\.1/m);
  a.match(tudo, /^Common\.API\.Widget: nao \| Ready enviado: nao \| TVKeyValue: nao/m);
  a.match(tudo, /^pluginPlayer \(INFOLINK Player\): InitPlayer nao, StartPlayback nao, Stop nao/m);
  a.match(tudo, /^pluginSEF: Open nao, Execute nao/m);
  a.match(tudo, /^PluginAppCommon: (presente|ausente)/m);
  a.match(tudo, /^Modelo \(NNavi\): /m);
  a.match(tudo, /^Armazenamento: localStorage/m);
  a.match(tudo, /^Viewport: 1280 x 720 \| Tela: 1280 x 720/m);
  a.match(tudo, /^Ultima tecla: 13 -> 13 \| Historico: /m);
  a.match(tudo, /^Player: backend html5 \(parado\)/m);
  a.match(tudo, /^Area do video: (cheia|osd) \[/m);
  a.match(tudo, /^Armazenamento por chave: config=sim, favoritos=0, continuar=1/m);
  a.equal(await ev('document.querySelector("#diagnostico .foco") && /^Fechar$/.test(String(document.querySelector("#diagnostico .foco").textContent))'), true, 'foco no botão Fechar');
  await esperar(150);
  await capturar('06-diagnostico');
  const prev = await teclar(461);
  a.equal(prev, true);
  a.equal(await ev('document.getElementById("diagnostico").className.match(/oculto/) !== null'), true, 'diagnóstico fechado');
  a.equal(await ev('/^Diagnóstico da TV$/.test(String(document.querySelector("#conteudo .foco").textContent))'), true, 'foco volta ao botão');
  a.equal(await ev('document.querySelectorAll("#diagnostico .diag-linha").length'), 0, 'conteúdo do diagnóstico limpo ao fechar');
  a.ok((await ev('window.MinhaTVDiag()')).indexOf('Modo: Navegador') >= 0, 'MinhaTVDiag() continua disponível');
});

test('sem lista salva o app abre com os Vídeos de teste; em Ajustes, salvar uma M3U local carrega os itens', async function (t) {
  if (motivoSkip) return t.skip(motivoSkip);
  // Sem lista gravada e sem catálogo padrão (o teste serve config.js com CATALOGO_PADRAO vazio), o app
  // usa a LISTA_TESTE embutida (mesmo comportamento do app original quando não há config).
  semCatalogo = true;
  await ev('localStorage.removeItem("config"); true');
  await cdp.send('Page.reload', { ignoreCache: true });
  await esperarPor('document.readyState === "complete" && document.querySelectorAll("#conteudo .poster").length === 7', 12000, 'Início com os 7 itens de LISTA_TESTE');
  const teste = await ev('(function(){ var p=document.querySelectorAll("#conteudo .poster"), o=[]; for (var i=0;i<p.length;i++) o.push(String(p[i].querySelector(".t").textContent)); return o; })()');
  a.deepEqual(teste, ['Teste 1 - HLS Apple', 'Teste 2 - HLS com dois áudios', 'Teste 3 - HLS Big Buck Bunny', 'Teste 4 - Ao vivo de verdade', 'Teste 5 - Troca de fonte', 'Sintel - trailer', 'Big Buck Bunny - trecho 1080p']);
  a.equal(await ev('localStorage.getItem("config")'), null, 'nada foi gravado ainda');
  // vai a Ajustes pelo menu (como o usuário faria)
  await ev('window.MinhaTV.irPara("ajustes")');
  await esperarPor('!!document.querySelector("#conteudo .chip") && !!document.querySelector("#conteudo h1") && String(document.querySelector("#conteudo h1").textContent) === "Ajustes"', 4000, 'Ajustes');
  a.equal(await ev('document.querySelectorAll("#conteudo .campo").length'), 3, 'formulário M3U (3 campos)');
  a.equal(await ev('String(document.querySelector("#conteudo .chip.ativo").textContent)'), 'Lista M3U', 'chip Lista M3U ativo');
  await teclar(39); // ► sai do menu e entra no formulário, no primeiro campo
  a.equal(await ev('document.querySelector("#conteudo .foco") === document.querySelector("#conteudo .campo")'), true, 'foco lógico no primeiro campo');
  await ev('(function(){ var c=document.querySelector("#conteudo .campo"); c.value=' + JSON.stringify(base + '/teste.m3u') + '; return c.value; })()');
  // clica em "Salvar e abrir"
  await ev('(function(){ var b=document.querySelectorAll("#conteudo .botao"); for (var i=0;i<b.length;i++) if (/^Salvar e abrir$/.test(b[i].textContent)) { b[i].click(); return true; } return false; })()');
  await esperarPor('String(document.querySelector("#conteudo .estado").textContent).indexOf("Pronto:") === 0', 6000, 'lista salva');
  a.equal(await ev('String(document.querySelector("#conteudo .estado").textContent)'), 'Pronto: 4 itens.');
  a.equal(JSON.parse(await ev('localStorage.getItem("config")')).url, base + '/teste.m3u');
  // a lista está disponível nas seções
  await ev('window.MinhaTV.irPara("inicio")');
  // 5 cartões: "Filme Local" aparece em Continuar assistindo e em Filmes recentes; + 2 canais + Outro Filme.
  await esperarPor('document.querySelectorAll("#conteudo .poster").length === 5', 4000, 'Início com os cartões da nova lista');
  const posters = await ev('(function(){ var p=document.querySelectorAll("#conteudo .poster"), o=[]; for (var i=0;i<p.length;i++) o.push(String(p[i].querySelector(".t").textContent)); return o; })()');
  a.deepEqual(posters, ['Filme Local', 'Canal Local Um', 'Canal Local Dois', 'Filme Local', 'Outro Filme']);
  await esperar(200);
  await capturar('07-inicio-apos-configurar');
});

test('nenhum erro de script/console durante todo o percurso; rede só falhou no 404 provocado pelo failover', async function (t) {
  if (motivoSkip) return t.skip(motivoSkip);
  a.deepEqual(erros, []);
  // Falhas de rede aceitáveis: o 404 provocado de propósito no failover e pedidos externos
  // (guia/sinopses) bloqueados pelo próprio teste; nenhum recurso local pode ter falhado.
  const locais = logErros.filter(function (e) { return String(e.url || '').indexOf(base) === 0; });
  const inesperados = locais.filter(function (e) { return !/\/nao-existe\.mp4/.test(e.url || ''); });
  a.deepEqual(inesperados, []);
  a.ok(locais.some(function (e) { return /\/nao-existe\.mp4/.test(e.url || ''); }), 'o 404 da primeira fonte do filme apareceu no log');
});
