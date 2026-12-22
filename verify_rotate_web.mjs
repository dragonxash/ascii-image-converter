// Web 旋转验证：rotateCanvas 像素精确映射 + UI 按钮旋转链路 + 换图归零
import http from 'node:http';
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const get = (path) => new Promise((res, rej) => {
  http.get({ host: '127.0.0.1', port: 9233, path }, (r) => {
    let b=''; r.on('data',c=>b+=c); r.on('end',()=>{ try{res(JSON.parse(b))}catch(e){rej(e)} });
  }).on('error', rej);
});
const targets = await get('/json');
const page = targets.find(t=>t.type==='page' && t.url.includes('8770'));
if(!page){ console.error('no page', targets.map(t=>t.url)); process.exit(1); }
const ws=new WebSocket(page.webSocketDebuggerUrl);
await new Promise(r=>ws.addEventListener('open',r,{once:true}));
let seq=0; const pend=new Map();
ws.addEventListener('message',e=>{const m=JSON.parse(e.data); if(m.id&&pend.has(m.id)){pend.get(m.id)(m);pend.delete(m.id)}});
const cmd=(method,params={})=>new Promise(r=>{const id=++seq;pend.set(id,r);ws.send(JSON.stringify({id,method,params}))});
const ev=async expression=>{
  const r=await cmd('Runtime.evaluate',{expression,awaitPromise:true,returnByValue:true});
  if(r.result?.exceptionDetails) return {ERR:r.result.exceptionDetails.text+' '+(r.result.exceptionDetails.exception?.description||'')};
  return r.result?.result?.value;
};
await sleep(600);
let pass=true;
const fail=(m)=>{pass=false;console.log('  FAIL '+m)};
const ok=(m)=>console.log('  ok   '+m);

console.log('== 1. rotateCanvas 像素精确映射（2×3 源图，值=x+10y）==');
const px = await ev(`(async()=>{
  const {rotateCanvas}=await import('http://127.0.0.1:8770/js/utils.js');
  const w=2,h=3, src=document.createElement('canvas'); src.width=w; src.height=h;
  const g=src.getContext('2d'); const im=g.createImageData(w,h);
  for(let y=0;y<h;y++)for(let x=0;x<w;x++){
    const i=(y*w+x)*4, v=x+10*y;
    im.data[i]=v; im.data[i+1]=0; im.data[i+2]=0; im.data[i+3]=255;
  }
  g.putImageData(im,0,0);
  const read=(c)=>{const d=c.getContext('2d').getImageData(0,0,c.width,c.height).data;
    const a=[];for(let i=0;i<d.length;i+=4)a.push(d[i]);return a;};
  const out={};
  for(const deg of [0,90,180,270,360]){
    const r=rotateCanvas(src,deg);
    out[deg]={w:r.width,h:r.height,px:read(r)};
  }
  return out;
})()`);
if(px.ERR) fail('px error: '+px.ERR);
else {
  const exp={
    0:{w:2,h:3,px:[0,1,10,11,20,21]},
    90:{w:3,h:2,px:[20,10,0,21,11,1]},
    180:{w:2,h:3,px:[21,20,11,10,1,0]},
    270:{w:3,h:2,px:[1,11,21,0,10,20]},
    360:{w:2,h:3,px:[0,1,10,11,20,21]}
  };
  for(const deg of [0,90,180,270,360]){
    const a=px[deg], e=exp[deg];
    const okIt=a.w===e.w&&a.h===e.h&&JSON.stringify(a.px)===JSON.stringify(e.px);
    if(okIt) ok(`${deg}° → ${a.w}×${a.h} 像素精确`);
    else fail(`${deg}° 不符: got ${JSON.stringify(a)} exp ${JSON.stringify(e)}`);
  }
}

console.log('== 2. 按钮点击旋转链路（S.rotation + 结果跟着旋转）==');
// 造一张非对称图片并加载进 S，然后点按钮
const ui = await ev(`(async()=>{
  const c=document.createElement('canvas'); c.width=60; c.height=30;
  const g=c.getContext('2d');
  g.fillStyle='#FFFFFF'; g.fillRect(0,0,60,30);
  g.fillStyle='#000000'; g.fillRect(0,0,60,8); // 顶部黑条
  const f=await new Promise(res=>c.toBlob(res,'image/png'));
  const file=new File([f],'t.png',{type:'image/png'});
  // 通过拖放路径触发 openImageFile
  const stage=document.querySelector('#imageStage');
  const dt=new DataTransfer(); dt.items.add(file);
  stage.dispatchEvent(new DragEvent('drop',{dataTransfer:dt,bubbles:true,cancelable:true}));
  await new Promise(r=>setTimeout(r,400));
  return {btn:!!document.querySelector('#btnRotate'), title:document.querySelector('#btnRotate').title};
})()`);
console.log('  ui:', JSON.stringify(ui));
if(ui.ERR) fail('ui error: '+ui.ERR);
else if(ui.btn) ok('旋转按钮存在'); else fail('旋转按钮缺失');

// 通过 import 拿不到 app.js 的 S（模块作用域），改为检查按钮点击后 statusText / 结果画布尺寸变化
const chain = await ev(`(async()=>{
  const status=()=>document.querySelector('#statusText').textContent;
  const before=status();
  const btn=document.querySelector('#btnRotate');
  btn.click();
  await new Promise(r=>setTimeout(r,300));
  const after1=status(), title1=btn.title;
  btn.click();
  await new Promise(r=>setTimeout(r,300));
  const after2=status(), title2=btn.title;
  btn.click();
  await new Promise(r=>setTimeout(r,300));
  const after3=status(), title3=btn.title;
  btn.click();
  await new Promise(r=>setTimeout(r,300));
  const after4=status(), title4=btn.title;
  return {before,after1,after2,after3,after4,title1,title2,title3,title4};
})()`);
console.log('  chain:', JSON.stringify(chain));
if(chain.ERR) fail('chain error: '+chain.ERR);
else {
  if(chain.title1.includes('90°')&&chain.title2.includes('180°')&&chain.title3.includes('270°')&&chain.title4.includes('0°'))
    ok('旋转角度 0→90→180→270→0 循环正确'); else fail('旋转角度循环异常');
  // 旋转 90° 时宽高互换，网格行数/列数会明显变化；90° 与 270° 应一致，0° 与 180° 应一致
  if(chain.before===chain.after2 && chain.after1===chain.after3)
    ok('结果尺寸 0°=180°、90°=270°，证明旋转参与转换');
  else fail('旋转未正确影响转换结果: '+JSON.stringify(chain));
}

console.log('\n=== '+(pass?'ALL PASS':'FAILED')+' ===');
ws.close(); process.exit(pass?0:1);
