// 本地验证 A(RLE 颜色压缩) + B(壳缓存 + 增量注入)。
// 关键：从 Kotlin 源码"真实提取" VIEWER_JS 与 buildShell 的字面量，
// 避免复刻偏差 —— 测的就是将打进 APK 的那份 viewer 逻辑。
import { readFileSync } from 'node:fs';
import { spawn } from 'node:child_process';

const path = process.argv[2] || 'M:/WorkBuddy-workspace/ascii-image-converter/AsciiConverterApp/app/src/main/java/com/dragonxash/asciiconverter/core/HtmlPreview.kt';
const kt = readFileSync(path, 'utf8');

// ---- 1. 提取 VIEWER_JS（三引号原样字符串）----
const m = kt.match(/const val VIEWER_JS = """([\s\S]*?)"""/);
if (!m) throw new Error('未找到 VIEWER_JS');
const viewerJs = m[1];

// ---- 2. 提取 buildShell 内所有 append 字面量，遇 VIEWER_JS 插入真实脚本 ----
const bs = kt.match(/private fun buildShell\(\): String = buildString\([\s\S]*?\n    \}\n/);
if (!bs) throw new Error('未找到 buildShell');
const parts = [];
const re = /append\(("(?:[^"\\]|\\.)*"|VIEWER_JS)\)/g;
let g;
while ((g = re.exec(bs[0])) !== null) {
  if (g[1] === 'VIEWER_JS') parts.push(viewerJs);
  else parts.push(JSON.parse(g[1])); // Kotlin 字符串转义与 JSON 兼容
}
const shellHtml = parts.join('');
console.log(`[壳] VIEWER_JS ${viewerJs.length} 字符, 壳 HTML ${shellHtml.length} 字符`);

// ---- 3. 按 Kotlin encodeTint 逐行复刻，生成测试数据 ----
const HEX = '0123456789ABCDEF';
function hex6(color) {
  let s = '';
  for (let sh = 20; sh >= 0; sh -= 4) s += HEX[(color >> sh) & 0xF];
  return s;
}
function encodeTint(colors) { // colors: 每行颜色 int 数组
  const raw = ['0'], rle = [];
  let runColor = -1, runLen = 0;
  const pushColor = (out, color) => { for (const c of hex6(color & 0xFFFFFF)) out.push(c); };
  const appendRun = (out, color, len) => {
    while (len > 0) {
      const chunk = Math.min(len, 4095);
      pushColor(out, color);
      out.push(HEX[(chunk >> 8) & 0xF], HEX[(chunk >> 4) & 0xF], HEX[chunk & 0xF]);
      len -= chunk;
    }
  };
  for (const color of colors) {
    pushColor(raw, color);
    if (color === runColor) runLen++;
    else {
      if (runLen > 0) appendRun(rle, runColor, runLen);
      runColor = color; runLen = 1;
    }
  }
  if (runLen > 0) appendRun(rle, runColor, runLen);
  return (rle.length + 1 < raw.length) ? '1' + rle.join('') : raw.join('');
}

const RED = 0xFF0000, BLUE = 0x0000FF, GREEN = 0x00FF00, WHITE = 0xFFFFFF;
const cases = [];
cases.push({ name: '全同色100', cells: Array.from({length:100},()=>({c:'A',v:RED})) });
cases.push({ name: '逐字符异色50', cells: Array.from({length:50},(_,i)=>({c:'B',v:(i*7919)&0xFFFFFF})) });
cases.push({ name: '超长游程5000', cells: Array.from({length:5000},()=>({c:'@',v:GREEN})) });
cases.push({ name: '混合分段', cells: [
  ...Array.from({length:30},()=>({c:'#',v:WHITE})),
  ...Array.from({length:45},()=>({c:'*',v:BLUE})),
  ...Array.from({length:12},(_,i)=>({c:'+',v:(i*104729)&0xFFFFFF})),
  ...Array.from({length:60},()=>({c:'.',v:RED})),
] });
cases.push({ name: '纯黑合法色', cells: Array.from({length:20},()=>({c:'0',v:0x000000})) });

const lines = cases.map(cs => cs.cells.map(x => x.c).join(''));
const colors = cases.map(cs => encodeTint(cs.cells.map(x => x.v)));
const expected = cases.map(cs => cs.cells.map(x => hex6(x.v)));
const cols = Math.max(...lines.map(l => l.length));
const rleCount = colors.filter(s=>s[0]==='1').length;
console.log(`[数据] ${cases.length} 行, cols=${cols}, RLE命中=${rleCount}/${cases.length}`);
for (let i=0;i<cases.length;i++){
  const rawN = expected[i].length*6;
  console.log(`  ${cases[i].name}: 原色串 ${rawN} -> 编码 ${colors[i].length-1} (${colors[i][0]==='1'?'RLE':'raw/fallback'}, 压缩 ${(rawN/(colors[i].length-1)).toFixed(1)}x)`);
}

// ---- 4. CDP：加载真实壳，注入数据，验证 DOM ----
const DEBUG_PORT = 9230;
const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const chrome = spawn(CHROME, [
  '--headless=new','--disable-gpu','--no-first-run','--no-default-browser-check',
  `--remote-debugging-port=${DEBUG_PORT}`,
  `--user-data-dir=M:/WorkBuddy-workspace/.chrome-htmlpreview-test`,
  'about:blank'
], { stdio: 'ignore' });
process.on('exit', ()=>{ try{chrome.kill();}catch{} });

async function waitFor(url, ms=8000){
  const t=Date.now();
  while(Date.now()-t<ms){
    try{ const r=await fetch(url); if(r.ok) return await r.json(); }catch{}
    await new Promise(r=>setTimeout(r,100));
  }
  throw new Error('CDP 未就绪: '+url);
}
const targets = await waitFor(`http://127.0.0.1:${DEBUG_PORT}/json`);
const page = targets.find(t=>t.type==='page');
const ws = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((res,rej)=>{ws.onopen=res;ws.onerror=rej;});
let seq=0; const pending=new Map();
ws.onmessage=(e)=>{ const msg=JSON.parse(e.data); if(msg.id&&pending.has(msg.id)){ pending.get(msg.id)(msg); pending.delete(msg.id); } };
function call(method, params={}) {
  return new Promise((res)=>{ const id=++seq; pending.set(id,(m)=>res(m)); ws.send(JSON.stringify({id,method,params})); });
}
async function evaluate(expr){
  const r=await call('Runtime.evaluate',{expression:expr,returnByValue:true,awaitPromise:true});
  if(r.result?.exceptionDetails) throw new Error('JS 异常: '+JSON.stringify(r.result.exceptionDetails));
  return r.result?.result?.value;
}

await call('Page.enable');
await call('Runtime.enable');
// 用 data URL 导航，确保内联 <script> 被正常解析执行。
const dataUrl = 'data:text/html;base64,' + Buffer.from(shellHtml,'utf8').toString('base64');
await call('Page.navigate',{url:dataUrl});
await new Promise(r=>setTimeout(r,400));
// 诊断：壳里的 viewer 是否已把接口挂到 window
const apiReady = await evaluate(`typeof window.__setData`);
console.log(`[壳] window.__setData 类型 = ${apiReady}`);
if (apiReady !== 'function') throw new Error('壳脚本未执行，__setData 不存在');

function jsStr(s){ return "'" + s.replace(/\\/g,'\\\\').replace(/'/g,"\\'").replace(/\n/g,'\\n').replace(/</g,'\\u003C') + "'"; }
const dataExpr = `window.__setData({cols:${cols},rows:${lines.length},aspect:0.5,domFont:9,sample:'0000000000',over:6,s0:1,fg:'FFCC00',lines:[${lines.map(jsStr).join(',')}],colors:[${colors.map(c=>c===null?'null':jsStr(c)).join(',')}]})`;
await evaluate(dataExpr);

// DOM 里每个 span 的 color 会被浏览器规范化成 rgb(r, g, b)。统一转回 hex。
const dump = await evaluate(`(function(){
  function toHex(s){
    var m=s.match(/rgb\\((\\d+),\\s*(\\d+),\\s*(\\d+)\\)/);
    if(m) return [1,2,3].map(function(i){return ('0'+(+m[i]).toString(16)).slice(-2);}).join('').toUpperCase();
    if(s.charAt(0)==='#') return s.slice(1).toUpperCase();
    return s;
  }
  var rows=document.querySelectorAll('#content .row');
  var out=[];
  for(var i=0;i<rows.length;i++){
    var sp=rows[i].querySelectorAll('span');
    var spans=[];
    for(var j=0;j<sp.length;j++) spans.push([toHex(sp[j].style.color),sp[j].textContent]);
    out.push({text:rows[i].textContent,spans:spans});
  }
  return {rows:out, bg:document.body.style.background, hud:document.getElementById('lbl').textContent};
})()`);

console.log(`\n[渲染] 首屏行数=${dump.rows.length}, HUD="${dump.hud}"`);
let pass=true;
const fail=(msg)=>{ pass=false; console.log('  FAIL '+msg); };

// 关键回归检查：真实行字号必须 == 测宽探针字号(DOMFONT=9)，否则真实字宽≠cellW、整图变扁。
// 这次 bug 就是 __setData 漏设 content.fontSize，行文字退回默认 16px。
const widthCheck = await evaluate(`(function(){
  var content=document.getElementById('content');
  var row=document.querySelector('#content .row');
  var span=row?row.querySelector('span'):null;
  function px(el){return el?parseFloat(getComputedStyle(el).fontSize):-1;}
  return {domFont:9, contentFont:px(content), rowFont:px(row), spanFont:px(span)};
})()`);
console.log(`[宽度] 探针=${widthCheck.domFont}px, #content=${widthCheck.contentFont}px, .row=${widthCheck.rowFont}px, span=${widthCheck.spanFont}px`);
if (Math.abs(widthCheck.rowFont - widthCheck.domFont) > 0.01) fail(`真实行字号 ${widthCheck.rowFont}px != 探针字号 ${widthCheck.domFont}px — 图会变扁`);
if (widthCheck.spanFont > 0 && Math.abs(widthCheck.spanFont - widthCheck.domFont) > 0.01) fail(`span 字号 ${widthCheck.spanFont}px != 探针字号`);

for (const row of dump.rows) {
  const idx = lines.indexOf(row.text);
  if (idx < 0) { fail(`渲染行文本未在输入中: "${row.text.slice(0,20)}"`); continue; }
  const exp = expected[idx];
  let p=0, ok=true;
  for (const [gotHex,text] of row.spans) {
    for (let k=0;k<text.length;k++) {
      const want = exp[p];
      if (gotHex !== want) { ok=false; fail(`行${idx} 位置${p} 颜色 got=${gotHex} want=${want}`); break; }
      p++;
    }
    if(!ok) break;
  }
  if (ok && p !== row.text.length) fail(`行${idx} 覆盖字符数 ${p} != ${row.text.length}`);
}

// B: 背景增量切换，验证 DOM 不重建
const beforeMark = await evaluate(`(function(){var r=document.querySelectorAll('#content .row');return {n:r.length, first:r[0]?r[0].textContent:null};})()`);
await evaluate(`window.__setBg('rgb(255, 0, 0)')`);
const afterBg = await evaluate(`document.body.style.background`);
const afterMark = await evaluate(`(function(){var r=document.querySelectorAll('#content .row');return {n:r.length, first:r[0]?r[0].textContent:null};})()`);
if (!afterBg.includes('255')) fail(`__setBg 未生效: ${afterBg}`);
if (JSON.stringify(beforeMark)!==JSON.stringify(afterMark)) fail(`切背景导致 DOM 变化`);
else console.log(`[B] 背景切换 DOM 不变 (${beforeMark.n} 行) ✓`);

const hasApi = await evaluate(`typeof window.releasePreviewData==='function' && typeof window.__setData==='function' && typeof window.__setBg==='function'`);
if (!hasApi) fail('缺少 __setData/__setBg/releasePreviewData 接口');

// ---- 7. 大网格虚拟滚动：1200 列 x 700 行，验证 DOM 行数恒定、颜色正确 ----
const BIG_ROWS = 700, BIG_COLS = 1200;
const bigLines = [], bigColors = [], bigExpected = [];
for (let r=0;r<BIG_ROWS;r++){
  const cells=[];
  for (let c=0;c<BIG_COLS;c++){
    // 每行用 20 段同色，模拟真实字符画的大块同色区域
    const v = ((Math.floor(c/60)+r)%8)*0x202020 + 0x101010;
    cells.push({c:'@',v});
  }
  bigLines.push(cells.map(x=>x.c).join(''));
  bigColors.push(encodeTint(cells.map(x=>x.v)));
  bigExpected.push(cells.map(x=>hex6(x.v)));
}
const bigRawBytes = bigExpected.reduce((a,e)=>a+e.length*6,0);
const bigEncBytes = bigColors.reduce((a,s)=>a+s.length-1,0);
console.log(`\n[大网格] ${BIG_COLS}x${BIG_ROWS}, 颜色数据 ${bigRawBytes} -> ${bigEncBytes} 字符 (压缩 ${(bigRawBytes/bigEncBytes).toFixed(1)}x)`);
const bigDataExpr = `window.__setData({cols:${BIG_COLS},rows:${BIG_ROWS},aspect:0.5,domFont:9,sample:'0000000000',over:6,s0:1,fg:'FFFFFF',lines:[${bigLines.map(jsStr).join(',')}],colors:[${bigColors.map(jsStr).join(',')}]})`;
const t0 = Date.now();
await evaluate(bigDataExpr);
const bigRenderMs = Date.now()-t0;
// fit 默认把 scale 压到"看全图"，此时所有行都在视口内、渲染全部行是预期行为。
// 虚拟滚动的价值在放大看细节时体现——连点放大按钮后再检查行数是否被限制。
for (let i=0;i<12;i++) await evaluate(`document.getElementById('zin').click()`);
const bigDump = await evaluate(`(function(){
  function toHex(s){var m=s.match(/rgb\\((\\d+),\\s*(\\d+),\\s*(\\d+)\\)/);if(m)return [1,2,3].map(function(i){return ('0'+(+m[i]).toString(16)).slice(-2);}).join('').toUpperCase();if(s.charAt(0)==='#')return s.slice(1).toUpperCase();return s;}
  var rows=document.querySelectorAll('#content .row');var out=[];
  for(var i=0;i<rows.length;i++){var r=rows[i],sp=r.querySelectorAll('span'),spans=[];for(var j=0;j<sp.length;j++)spans.push([toHex(sp[j].style.color),sp[j].textContent]);out.push({idx:Math.round(parseFloat(r.style.top)/ (parseFloat(r.style.lineHeight)||1)),spans:spans});}
  return {rows:out,nodes:document.querySelectorAll('#content *').length};
})()`);
console.log(`[大网格] __setData 注入+首屏渲染 ${bigRenderMs}ms, DOM 行数=${bigDump.rows.length}, 节点数=${bigDump.nodes}`);
if (bigRenderMs > 1500) fail(`大网格首屏渲染过慢 ${bigRenderMs}ms`);
if (bigDump.rows.length > 60) fail(`虚拟滚动未生效：渲染了 ${bigDump.rows.length} 行`);
// 抽验前 3 行的颜色（按 top/lineHeight 反推行号）
let bigOk=true;
for (const row of bigDump.rows.slice(0,3)) {
  const ri = row.idx;
  const exp = bigExpected[ri];
  if (!exp) { continue; }
  let p=0;
  for (const [gotHex,text] of row.spans) {
    for (let k=0;k<text.length;k++){ if(gotHex!==exp[p]){ bigOk=false; fail(`大网格行${ri} 位置${p} got=${gotHex} want=${exp[p]}`); break;} p++; }
    if(!bigOk)break;
  }
}
if (bigOk) console.log(`[大网格] 颜色抽检正确 ✓`);

ws.close();
console.log(`\n=== ${pass ? 'ALL PASS' : 'FAILED'} ===`);
process.exit(pass?0:1);
