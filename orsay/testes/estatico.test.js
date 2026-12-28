'use strict';
/* Verificacoes estaticas do port Orsay: sintaxe, APIs proibidas (Tizen/webOS/hls.js),
 * recursos modernos que o navegador Legacy nao garante, estrutura do widget e CSS antigo. */
const test = require('node:test'), a = require('node:assert');
const fs = require('node:fs'), path = require('node:path'), cp = require('node:child_process');
const RAIZ = path.resolve(__dirname, '..');
const APP = path.join(RAIZ, 'app');
const ler = p => fs.readFileSync(path.join(RAIZ, p), 'utf8');

function semComentarios(src) {
  return src.replace(/\/\*[\s\S]*?\*\//g, '').replace(/(^|[^:"'\\])\/\/[^\n\r]*/g, '$1');
}
function semTextos(src) {
  return src.replace(/'(?:\\.|[^'\\\n\r])*'/g, "''").replace(/"(?:\\.|[^"\\\n\r])*"/g, '""');
}
function codigo(p) { return semTextos(semComentarios(ler(p))); }

const JS_APP = ['app/js/config.js', 'app/js/ui/icones.js', 'app/js/core/logica.js', 'app/js/platform/orsay.js',
  'app/js/platform/player.js', 'app/js/ui/app.js'];

test('todos os scripts do app sao ES5 validos para o motor (node --check)', () => {
  for (const rel of JS_APP) {
    const r = cp.spawnSync(process.execPath, ['--check', path.join(RAIZ, rel)], { encoding: 'utf8' });
    a.equal(r.status, 0, rel + ': ' + (r.stderr || ''));
  }
});

test('nenhum recurso de Tizen, webOS, hls.js ou APIs modernas no codigo executavel', () => {
  const proibidos = [
    [/\bclassList\b/, 'classList'], [/\btextContent\b/, 'textContent'], [/\binnerHTML\b/, 'innerHTML'],
    [/\bouterHTML\b/, 'outerHTML'], [/\binsertAdjacentHTML\b/, 'insertAdjacentHTML'],
    [/\.timeout\b/, 'XHR.timeout'], [/\btizen\b/i, 'tizen'], [/\bwebapis\b/i, 'webapis'],
    [/\bwebOS\b/i, 'webOS'], [/\bavplay\b/i, 'avplay'], [/\bhls\.js\b/i, 'hls.js'], [/\bHls\b/, 'Hls'],
    [/\bvisibilitychange\b/, 'visibilitychange'], [/\bfetch\s*\(/, 'fetch'], [/\bXMLHttpRequest\b.*\bonload\b/, 'xhr.onload'],
    [/\bPromise\b/, 'Promise'], [/\basync\b/, 'async'], [/\bawait\b/, 'await'], [/=>/, 'arrow function'],
    [/\b(let|const)\s+[A-Za-z_$]/, 'let/const'], [/\bclass\s+[A-Za-z_$]/, 'class'], [/\bObject\.assign\b/, 'Object.assign'],
    [/\bArray\.from\b/, 'Array.from'], [/\.includes\s*\(/, 'String/Array.includes'], [/\.find\s*\(/, 'Array.find'],
    [/\.findIndex\s*\(/, 'Array.findIndex'], [/\.closest\s*\(/, 'Element.closest'], [/\.matches\s*\(/, 'Element.matches'],
    [/\bSymbol\b/, 'Symbol'], [/\bWeakMap\b/, 'WeakMap'], [/\bProxy\b/, 'Proxy'], [/\bReflect\b/, 'Reflect'],
    [/\?\.[A-Za-z_$[(]/, 'optional chaining'], [/\?\?/, 'nullish coalescing']
  ];
  for (const rel of JS_APP) {
    const c = codigo(rel);
    for (const [re, nome] of proibidos) a.ok(!re.test(c), rel + ': uso proibido de ' + nome);
    const semC = semComentarios(ler(rel));
    a.ok(!/`/.test(semC), rel + ': template literal (crase)');
  }
  // localStorage so pode aparecer dentro do adaptador orsay.js (com teste e queda para memoria).
  for (const rel of JS_APP) {
    if (rel.endsWith('orsay.js')) continue;
    a.ok(!/localStorage/.test(codigo(rel)), rel + ': acesso direto a localStorage');
  }
});

test('logica.js e copia identica a do app webOS/Tizen (mesmas regras de catalogo, fontes e Xtream)', () => {
  // O checkout do Windows converte o original para CRLF (core.autocrlf); o widget Orsay e mantido em LF
  // pelo .gitattributes. A comparacao ignora somente o fim de linha.
  const semCR = b => Buffer.from(String(b).replace(/\r\n/g, '\n'), 'utf8');
  const orsay = semCR(fs.readFileSync(path.join(RAIZ, 'app/js/core/logica.js')));
  const original = semCR(fs.readFileSync(path.join(RAIZ, '../webos/app/logica.js')));
  a.ok(orsay.equals(original), 'logica.js divergiu do original');
});

test('config.js: versao do port igual a do config.xml; fontes e constantes Orsay presentes', () => {
  const cfg = ler('app/js/config.js'), xml = ler('config.xml');
  const verCfg = cfg.match(/VERSAO:\s*'([^']+)'/); const verXml = xml.match(/<ver[^>]*>([^<]+)<\/ver>/);
  a.ok(verCfg && verXml); a.equal(verCfg[1], verXml[1]);
  for (const chave of ['CATALOGO_PADRAO', 'SERIES_BASES', 'FONTES_AO_VIVO', 'EXTRAS_PADRAO', 'GUIA_PADRAO',
    'SINOPSES_URL', 'LISTA_TESTE', 'ORSay', 'AREA_OSD', 'LIMITE_ABERTURA', 'REGISTRAR_TECLAS_MIDIA', 'SEGURAR_MS', 'OK_SEM_KEYUP_MS']) {
    a.ok(chave === 'ORSay' ? /window\.ORSay\s*=/.test(cfg) : new RegExp('(window\\.' + chave + '|' + chave + ':)').test(cfg), 'config.js sem ' + chave);
  }
  // area OSD 16:9 dentro do plano 960x540
  const m = cfg.match(/AREA_OSD:\s*\[(\d+),\s*(\d+),\s*(\d+),\s*(\d+)\]/);
  a.ok(m); const [x, y, w, h] = m.slice(1).map(Number);
  a.ok(x >= 0 && y >= 0 && x + w <= 960 && y + h <= 540 && Math.abs(w / h - 16 / 9) < 0.01);
});

test('index.html: plugins Legacy, ancora de foco e ordem dos scripts; nada externo', () => {
  const html = ler('app/index.html');
  for (const id of ['pluginPlayer', 'pluginSEF', 'PluginAppCommon', 'pluginNNavi', 'key-anchor', 'palco', 'app', 'rail', 'menu',
    'conteudo', 'detalhe', 'player', 'diagnostico', 'aviso']) {
    a.match(html, new RegExp('id="' + id + '"'), 'index.html sem #' + id);
  }
  for (const cls of ['clsid:SAMSUNG-INFOLINK-PLAYER', 'clsid:SAMSUNG-INFOLINK-SEF', 'clsid:SAMSUNG-INFOLINK-APPCOMMON', 'clsid:SAMSUNG-INFOLINK-NNAVI']) {
    a.ok(html.includes(cls), 'index.html sem ' + cls);
  }
  a.ok(!/<script[^>]+(async|defer|type="module")/i.test(html), 'script async/defer/module nao e confiavel no Orsay');
  a.ok(!/(src|href)\s*=\s*["']https?:/i.test(html), 'index.html nao deve carregar recurso externo');
  const ordem = ['$MANAGER_WIDGET/Common/API/Widget.js', '$MANAGER_WIDGET/Common/API/TVKeyValue.js',
    'js/config.js', 'js/ui/icones.js', 'js/core/logica.js', 'js/platform/orsay.js', 'js/platform/player.js', 'js/ui/app.js'];
  let pos = -1;
  for (const s of ordem) { const i = html.indexOf(s); a.ok(i > pos, 'ordem de script errada em: ' + s); pos = i; }
  // Os scripts locais realmente existem em app/.
  for (const m of html.matchAll(/<script[^>]+src="([^"]+)"/g)) {
    if (m[1].startsWith('$MANAGER_WIDGET/')) continue;
    a.ok(fs.existsSync(path.join(APP, m[1])), 'script ausente: ' + m[1]);
  }
  a.ok(fs.existsSync(path.join(APP, 'estilo.css')));
});

test('estilo.css: palco 1920x1080 reduzido para 1280x720, fontes locais e fallbacks do WebKit antigo', () => {
  const css = ler('app/estilo.css'), limpo = css.replace(/\/\*[\s\S]*?\*\//g, '');
  a.ok(!/https?:\/\//i.test(limpo), 'CSS nao deve baixar recurso externo');
  a.ok(!/\bvar\s*\(--/.test(limpo), 'CSS sem variaveis (WebKit antigo nao suporta)');
  a.ok(!/\b(?:gap|inset|row-gap|column-gap)\s*:/.test(limpo), 'CSS sem gap/inset');
  a.ok(!/display\s*:\s*(?:grid|inline-grid)/.test(limpo), 'CSS sem grid');
  a.ok(!/\b(?:min|max|clamp)\(/.test(limpo), 'CSS sem min/max/clamp');
  // Palco: quadro 1920x1080 dentro de 1280x720 (fator 2/3).
  a.match(limpo, /html,body\{[^}]*width:1280px;height:720px/);
  a.match(limpo, /#palco\{[^}]*width:1920px;height:1080px[^}]*-webkit-transform:scale\(0\.6666667\)/);
  // Toda fonte referenciada existe em app/fontes.
  for (const m of limpo.matchAll(/url\(([^)]+)\)/g)) {
    const u = m[1].replace(/^['"]|['"]$/g, '');
    a.ok(!/^https?:/i.test(u), 'url externa no CSS: ' + u);
    a.ok(fs.existsSync(path.join(APP, u)), 'arquivo referenciado no CSS nao existe: ' + u);
  }
  // Cada bloco com display:flex precisa do fallback display:-webkit-box; idem align-items.
  for (const bloco of limpo.split('}')) {
    if (/\bdisplay\s*:\s*flex/.test(bloco)) a.match(bloco, /display\s*:\s*-webkit-box/, 'bloco flex sem -webkit-box: ' + bloco.slice(0, 80));
    if (/\balign-items\s*:/.test(bloco)) a.match(bloco, /-webkit-box-align\s*:/, 'bloco align-items sem -webkit-box-align: ' + bloco.slice(0, 80));
    if (/\bflex\s*:\s*1/.test(bloco)) a.match(bloco, /-webkit-box-flex\s*:\s*1/, 'bloco flex:1 sem -webkit-box-flex: ' + bloco.slice(0, 80));
    if (/[^-]background\s*:\s*(?:-webkit-)?linear-gradient/.test(bloco)) a.match(bloco, /-webkit-(?:linear-)?gradient/, 'gradiente sem prefixo: ' + bloco.slice(0, 80));
  }
  for (const cls of ['.orsay-video', '#diagnostico', '#aviso', '.diag-linha', '.foco', '.oculto']) a.ok(limpo.includes(cls), 'CSS sem ' + cls);
});

test('config.xml e widget.info atendem ao formato Orsay confirmado', () => {
  const xml = ler('config.xml'), wi = ler('widget.info');
  a.match(xml, /<widget xmlns="http:\/\/www\.samsung\.com\/">/);
  for (const [tag, valor] of [['ver', null], ['width', '1280'], ['height', '720'], ['type', 'user'], ['fullwidget', 'y'],
    ['autoUpdate', 'n'], ['srcctl', 'y'], ['ticker', 'n'], ['childlock', 'n'], ['videomute', 'n'], ['dcont', 'y']]) {
    const m = xml.match(new RegExp('<' + tag + '[^>]*>([^<]*)</' + tag + '>'));
    a.ok(m, 'config.xml sem <' + tag + '>'); if (valor !== null) a.equal(m[1], valor, 'config.xml <' + tag + '>');
  }
  a.match(xml, /<widgetname[^>]*>Minha TV<\/widgetname>/);
  a.match(xml, /<author[^>]*><name[^>]*>[^<]+<\/name><\/author>/);
  a.match(xml, /<description[^>]*>[^<]+<\/description>/);
  a.ok(!/\.wgt/i.test(xml), 'config.xml nao pode citar .wgt (Tizen)');
  for (const campo of ['ThumbIcon', 'BigThumbIcon', 'ListIcon', 'BigListIcon']) {
    const m = xml.match(new RegExp('<' + campo + '[^>]*>([^<]+)</' + campo + '>'));
    a.ok(m, 'config.xml sem ' + campo); a.ok(fs.existsSync(path.join(RAIZ, m[1])), 'icone ausente: ' + m[1]);
  }
  a.equal(wi.replace(/\r\n/g, '\n'), 'Use Alpha Blending? = Yes\nScreen Resolution = 1280x720\n');
});

test('ferramentas Python compilam e orsay nao contem .wgt nem codigo Tizen', () => {
  for (const py of ['ferramentas/empacotar.py', 'ferramentas/servidor.py']) {
    const r = cp.spawnSync('python', ['-m', 'py_compile', path.join(RAIZ, py)], { encoding: 'utf8' });
    a.equal(r.status, 0, py + ': ' + (r.stderr || r.stdout));
  }
  const arquivos = [];
  (function andar(d) { for (const e of fs.readdirSync(d, { withFileTypes: true })) { const p = path.join(d, e.name); if (e.isDirectory()) andar(p); else arquivos.push(p); } })(RAIZ);
  a.ok(!arquivos.some(p => /\.wgt$/i.test(p)), 'nao deve existir .wgt no port Orsay');
  for (const p of arquivos.filter(p => /\.(js|html|css|py)$/.test(p))) {
    const txt = fs.readFileSync(p, 'utf8');
    a.ok(!/hls\.js|webapis\.avplay|clsid:SAMSUNG-INFOLINK.*TIZEN/i.test(txt) || /teste|proibid|nao usa|sem hls/i.test(txt), p + ': referencia suspeita a Tizen/hls.js');
  }
});
