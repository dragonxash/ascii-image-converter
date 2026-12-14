// 缩放记忆验证（Web）：按钮放大→localStorage 落盘→reload 恢复→复位清零
import http from 'node:http';
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const get = (path) => new Promise((res, rej) => {
  http.get({ host: '127.0.0.1', port: 9226, path }, (r) => {
    let b=''; r.on('data',c=>b+=c); r.on('end',()=>{ try{res(JSON.parse(b))}catch(e){rej(e)} });
  }).on('error', rej);
});
const targets = await get('/json');
const page = targets.find(t=>t.type==='page' && t.url.includes('8766'));
if(!page){ console.error('no page', targets.map(t=>t.url)); process.exit(1); }
const ws=new WebSocket(page.webSocketDebuggerUrl);
await new Promise(r=>ws.addEventListener('open',r,{once:true}));
let seq=0; const pend=new Map();
ws.addEventListener('message',e=>{const m=JSON.parse(e.data); if(m.id&&pend.has(m.id)){pend.get(m.id)(m);pend.delete(m.id)}});
const cmd=(method,params={})=>new Promise(r=>{const id=++seq;pend.set(id,r);ws.send(JSON.stringify({id,method,params}))});
const ev=async expression=>{const r=await cmd('Runtime.evaluate',{expression,awaitPromise:true,returnByValue:true}); return r.result?.exceptionDetails?.text ? {ERR:r.result.exceptionDetails.text} : r.result?.result?.value;};

await sleep(800);
console.log('== 1. 初始倍数 ==');
console.log('zoom label:', await ev(`document.querySelector('#zoomLabel').textContent`));
console.log('localStorage:', await ev(`localStorage.getItem('preview_zoom')`));

console.log('== 2. 连点放大 3 次 ==');
await ev(`for(let i=0;i<3;i++) document.querySelector('#zoomIn').click(); true`);
await sleep(100);
const afterZoom = await ev(`({label:document.querySelector('#zoomLabel').textContent, stored:localStorage.getItem('preview_zoom'), transform:document.querySelector('#imageCanvas').style.transform})`);
console.log('after zoom:', JSON.stringify(afterZoom));

console.log('== 3. reload 后恢复 ==');
await cmd('Page.reload',{ignoreCache:false});
await sleep(1200);
const afterReload = await ev(`({label:document.querySelector('#zoomLabel').textContent, stored:localStorage.getItem('preview_zoom'), transform:document.querySelector('#imageCanvas').style.transform})`);
console.log('after reload:', JSON.stringify(afterReload));

console.log('== 4. 点复位 ==');
await ev(`document.querySelector('#zoomReset').click(); true`);
await sleep(100);
const afterReset = await ev(`({label:document.querySelector('#zoomLabel').textContent, stored:localStorage.getItem('preview_zoom')})`);
console.log('after reset:', JSON.stringify(afterReset));

const pass =
  afterZoom.label === '195%' && parseFloat(afterZoom.stored) > 1.9 &&
  afterReload.label === '195%' &&
  afterReset.label === '100%' && parseFloat(afterReset.stored) === 1;
console.log(pass ? '\nRESULT: ZOOM MEMORY PASS' : '\nRESULT: ZOOM MEMORY FAIL');
ws.close(); process.exit(pass?0:1);
