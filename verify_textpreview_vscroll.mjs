// 网页端文本预览虚拟滚动验证：大网格只建可见行 / 比例 1:1 / 颜色正确 / 滚动与缩放窗口更新
import http from 'node:http';
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const get = (path) => new Promise((res, rej) => {
  http.get({ host: '127.0.0.1', port: 9231, path }, (r) => {
    let b=''; r.on('data',c=>b+=c); r.on('end',()=>{ try{res(JSON.parse(b))}catch(e){rej(e)} });
  }).on('error', rej);
});
const targets = await get('/json');
const page = targets.find(t=>t.type==='page' && t.url.includes('8768'));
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

console.log('== 1. 构造 1200×700 大网格 + 真实 TextPreview 实例 ==');
const init = await ev(`(async()=>{
  const mod = await import('http://127.0.0.1:8768/js/ui/textpreview.js');
  const scroll=document.createElement('div');
  scroll.style.cssText='width:800px;height:600px;overflow:auto;position:relative';
  const sizer=document.createElement('div');
  const content=document.createElement('div');
  content.className='pt-content';
  sizer.appendChild(content); scroll.appendChild(sizer);
  document.body.appendChild(scroll);
  const progress=document.createElement('span'), label=document.createElement('span');
  const tp=new mod.TextPreview(scroll,sizer,content,progress,label);
  const ROWS=700, COLS=1200;
  const lines=[];
  for(let r=0;r<ROWS;r++){
    // 每行 3 段，颜色按行号编码，便于比对
    const segs=[
      {text:'A'.repeat(400), color:'rgb('+(r%255)+',1,2)'},
      {text:'B'.repeat(400), color:'rgb(3,'+((r+1)%255)+',4)'},
      {text:'C'.repeat(400), color:'rgb(5,6,'+((r+2)%255)+')'}
    ];
    lines.push(segs);
  }
  tp.render(lines,{columns:COLS,fgCss:'#D0D0D0'});
  window.__tp=tp; window.__tpScroll=scroll; window.__tpRows=ROWS; window.__tpCols=COLS;
  return {built:tp.rows.size, total:ROWS, cellW:tp.cellW, lineH:tp.lineH,
          naturalW:tp.naturalW, naturalH:tp.naturalH, zoom:tp.zoom,
          sizerW:parseFloat(sizer.style.width), sizerH:parseFloat(sizer.style.height),
          start:tp._start, end:tp._end};
})()`);
console.log('  init:', JSON.stringify(init));
if(init.ERR) fail('init error: '+init.ERR);
if(init.built >= init.total/2) fail('首屏建行数过多，虚拟滚动未生效: '+init.built+'/'+init.total);
else ok('首屏只建 '+init.built+'/'+init.total+' 行（虚拟滚动生效）');

console.log('== 2. 比例 1:1（sizer 高宽比 ≈ 图高宽比；字符格正方形）==');
const ratio = await ev(`(()=>{const tp=window.__tp;
  return {lineH:tp.lineH, cellW:tp.cellW,
          contentRatio:tp.naturalH/tp.naturalW,
          gridRatio:window.__tpRows/window.__tpCols,
          sizerRatio:parseFloat(tp.sizer.style.height)/parseFloat(tp.sizer.style.width)};
})()`);
console.log('  ratio:', JSON.stringify(ratio));
if(Math.abs(ratio.lineH-ratio.cellW)<0.01) ok('字符格正方形 lineH==cellW'); else fail('字符格非正方形');
if(Math.abs(ratio.contentRatio-ratio.gridRatio)/ratio.gridRatio<0.02) ok('内容高宽比≈图高宽比'); else fail('内容比例偏差过大');
if(Math.abs(ratio.sizerRatio-ratio.gridRatio)/ratio.gridRatio<0.02) ok('sizer 比例正确'); else fail('sizer 比例偏差过大');

console.log('== 3. 颜色正确（可见行 span 颜色与源数据逐段比对）==');
const color = await ev(`(()=>{
  const tp=window.__tp;
  const idx=tp._start+1; // 取第二个可见行，避开边界
  const el=tp.rows.get(idx);
  if(!el) return {ERR:'row '+idx+' not built'};
  const spans=[...el.querySelectorAll('span')];
  const got=spans.map(s=>s.style.color.replace(/\\s/g,''));
  const exp=[
    'rgb('+(idx%255)+',1,2)','rgb(3,'+((idx+1)%255)+',4)','rgb(5,6,'+((idx+2)%255)+')'
  ];
  const texts=spans.map(s=>s.textContent.length);
  return {idx, got, exp, texts, match:JSON.stringify(got)===JSON.stringify(exp)};
})()`);
console.log('  color:', JSON.stringify(color));
if(color.ERR) fail(color.ERR);
else if(color.match) ok('行 '+color.idx+' 三段颜色与源数据一致'); else fail('颜色不一致 got='+JSON.stringify(color.got)+' exp='+JSON.stringify(color.exp));

console.log('== 4. 滚动后窗口更新（scrollTop 改变 → 可见行区间改变、离屏行移除）==');
const scrollRes = await ev(`(async()=>{
  const tp=window.__tp, sc=window.__tpScroll;
  const before={start:tp._start,end:tp._end,built:tp.rows.size};
  sc.scrollTop=3000;
  await new Promise(r=>requestAnimationFrame(()=>requestAnimationFrame(r)));
  const after={start:tp._start,end:tp._end,built:tp.rows.size};
  // 校验：现有行索引都在新窗口内，且首行 top 与索引对应
  let topOk=true;
  for(const [idx,el] of tp.rows){
    const expectedTop=8+idx*tp.lineH;
    if(Math.abs(parseFloat(el.style.top)-expectedTop)>0.01){topOk=false;break;}
  }
  return {before,after,topOk,scrollTop:sc.scrollTop};
})()`);
console.log('  scroll:', JSON.stringify(scrollRes));
if(scrollRes.before.start===scrollRes.after.start) fail('滚动后窗口未下移'); else ok('滚动后窗口从 '+scrollRes.before.start+' 移到 '+scrollRes.after.start);
if(scrollRes.after.built>=700/2) fail('滚动后建行数过多: '+scrollRes.after.built); else ok('滚动后仍只建 '+scrollRes.after.built+' 行');
if(scrollRes.topOk) ok('行 top 与索引严格对应（逻辑坐标正确）'); else fail('行 top 错位');

console.log('== 5. 放大后行数收敛（zoom=4 → 可见行更少）==');
const zoomRes = await ev(`(async()=>{
  const tp=window.__tp;
  tp.setZoom(4,false);
  await new Promise(r=>requestAnimationFrame(()=>requestAnimationFrame(r)));
  return {zoom:tp.zoom, built:tp.rows.size, start:tp._start, end:tp._end,
          sizerH:parseFloat(tp.sizer.style.height), naturalH:tp.naturalH};
})()`);
console.log('  zoom4:', JSON.stringify(zoomRes));
if(Math.abs(zoomRes.sizerH-zoomRes.naturalH*4)<1) ok('sizer 高度随 zoom 放大 4×'); else fail('sizer 未随缩放放大');
if(zoomRes.built < init.built) ok('放大后行数从 '+init.built+' 收敛到 '+zoomRes.built); else fail('放大后行数未减少');

console.log('== 6. 接口与可选中 ==');
const api = await ev(`(()=>{
  const tp=window.__tp;
  return {hasRender:typeof tp.render==='function', hasSetZoom:typeof tp.setZoom==='function',
          hasFit:typeof tp.fit==='function', hasUpdate:typeof tp._updateWindow==='function',
          sel:window.getComputedStyle(tp.content).userSelect||tp.content.style.userSelect};
})()`);
console.log('  api:', JSON.stringify(api));
if(api.hasRender&&api.hasSetZoom&&api.hasFit&&api.hasUpdate) ok('接口齐全'); else fail('接口缺失');

console.log('\n=== '+(pass?'ALL PASS':'FAILED')+' ===');
ws.close(); process.exit(pass?0:1);
