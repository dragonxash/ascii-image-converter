// PWA 验证：经 CDP 检查 manifest / Service Worker 注册 / 缓存命中 / 离线重开
// 依赖 Node 22 全局 WebSocket。CDP 目标从 127.0.0.1:9225/json 拉取。
import http from 'node:http';

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function httpJson(path) {
  return new Promise((resolve, reject) => {
    http.get({ host: '127.0.0.1', port: 9225, path }, (res) => {
      let b = '';
      res.on('data', (c) => (b += c));
      res.on('end', () => { try { resolve(JSON.parse(b)); } catch (e) { reject(e); } });
    }).on('error', reject);
  });
}

const targets = await httpJson('/json');
const page = targets.find((t) => t.type === 'page' && t.url.includes('8765'));
if (!page) { console.error('NO PAGE TARGET', targets.map((t) => t.url)); process.exit(1); }

const ws = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((r) => ws.addEventListener('open', r, { once: true }));

let seq = 0;
const pending = new Map();
ws.addEventListener('message', (ev) => {
  const m = JSON.parse(ev.data);
  if (m.id && pending.has(m.id)) { pending.get(m.id)(m); pending.delete(m.id); }
});
function cmd(method, params = {}) {
  const id = ++seq;
  return new Promise((resolve) => { pending.set(id, resolve); ws.send(JSON.stringify({ id, method, params })); });
}
async function evaluate(expression) {
  const r = await cmd('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true });
  if (r.result?.exceptionDetails) return { error: r.result.exceptionDetails.text, ...(r.result.result?.value || {}) };
  return r.result?.result?.value;
}

console.log('== 1. 等 SW 激活 ==');
let swState;
for (let i = 0; i < 30; i++) {
  swState = await evaluate(`(async()=>{
    if(!('serviceWorker' in navigator)) return 'no-sw-api';
    const rs = await navigator.serviceWorker.getRegistrations();
    if(!rs.length) return 'no-registration';
    return rs[0].active ? 'active' : (rs[0].installing?'installing':(rs[0].waiting?'waiting':'inactive'));
  })()`);
  if (swState === 'active') break;
  await sleep(300);
}
console.log('SW state:', swState);

console.log('== 2. manifest 解析 ==');
const manifest = await evaluate(`fetch('manifest.json').then(r=>r.json()).then(j=>({name:j.name,icons:j.icons.length,display:j.display}))`);
console.log('manifest:', JSON.stringify(manifest));

console.log('== 3. 缓存条目数 ==');
const cacheKeys = await evaluate(`(async()=>{const ks=await caches.keys();let count=0;if(ks.length){const c=await caches.open(ks[0]);count=(await c.keys()).length;}return {names:ks,count};})()`);
console.log('caches:', JSON.stringify(cacheKeys));

console.log('== 4. 离线重开（page reload with offline emulation）==');
await cmd('Network.enable');
await cmd('Network.emulateNetworkConditions', { offline: true, latency: 0, downloadThroughput: 0, uploadThroughput: 0 });
await cmd('Page.navigate', { url: 'http://127.0.0.1:8765/' });
await sleep(1500);
const offline = await evaluate(`({title:document.title, brand:!!document.querySelector('.brand'), presetCount:document.querySelectorAll('#presetRow .chip').length, bodyLen:document.body.innerText.length})`);
console.log('offline reload:', JSON.stringify(offline));

// 恢复网络
await cmd('Network.emulateNetworkConditions', { offline: false, latency: 0, downloadThroughput: -1, uploadThroughput: -1 });

const ok = swState === 'active' && manifest?.icons === 3 && cacheKeys?.count >= 20 && offline?.brand === true && offline?.bodyLen > 100;
console.log(ok ? '\nRESULT: PWA PASS' : '\nRESULT: PWA FAIL');
ws.close();
process.exit(ok ? 0 : 1);
