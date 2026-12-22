// 主程序：状态管理 + UI 绑定 + 预览 + 导出导入
import {
  MAX_CHAR_LINE_WIDTH, MIN_CHAR_LINE_WIDTH, DEFAULT_IMPORT_WIDTH,
  parseColor, clamp
} from './core/constants.js';
import { defaultOptions, PRESETS, PRESET_NAMES, applyPreset, detectPreset, recommendedBackground } from './core/presets.js';
import { DITHER_MODES } from './core/quantizer.js';
import { convert, importText, maxUsefulColumns } from './core/converter.js';
import { TEXT_FORMATS, encodeAnsi, decodeAnsi, styleResolve, styleEmbed, detectFormat } from './core/ansitext.js';
import { encodeAsp, decodeAsp } from './core/asp.js';
import { encodeGif, canvasFrame } from './core/gifencoder.js';
import { canvasToBytes, saveBlob, loadImageCanvas, rotateCanvas, toast, storeGet, storeSet } from './utils.js';
import { setLang, getLang, t, applyI18n } from './ui/i18n.js';
import { askNumber, askPresetParams, editPalette } from './ui/dialogs.js';
import { openDisguiseDialog } from './ui/disguise.js';
import { openBatchDialog } from './ui/batch.js';
import { TextPreview } from './ui/textpreview.js';

const MIME = { PNG:'image/png', JPG:'image/jpeg', BMP:'image/bmp', WEBP:'image/webp', GIF:'image/gif' };
const EXT  = { PNG:'png', JPG:'jpg', BMP:'bmp', WEBP:'webp', GIF:'gif' };

// ---- 应用状态 ----
const S = {
  options: applyPreset(defaultOptions(), 'Terminal'),
  activePreset: 'Terminal',
  sourceCanvas: null,      // 原始图片
  rotation: 0,             // 源图顺时针旋转角度（0/90/180/270），换图归零
  result: null,            // { canvas, grid, text, ... }
  importedText: null,      // 导入的文本（文字源）
  sourceIsText: false,
  textFormat: 'TrueColor', // 文本着色模式
  outputFormat: 'PNG',
  previewBg: 'PureBlack',
  zoom: clamp(parseFloat(storeGet('preview_zoom','1'))||1, 0.1, 16),
  activeTab: 'image',
  quickWidths: [0, 320, 120], // slot0=原始大小(动态)
  presetOverrides: {},     // { presetName: {cols, fill} }
  ditherChoice: 'Bayer2',
};

const BG_CSS = { PureBlack:'#000000', DarkBlack:'#121212', White:'#FFFFFF',
  Transparent:'repeating-conic-gradient(#4A4A4A 0% 25%, #D8D8D8 0% 50%) 0 0 / 16px 16px' };

const $ = s => document.querySelector(s);
const $$ = s => [...document.querySelectorAll(s)];

// ---- 初始化 UI ----
function buildChips(){
  // 预设
  const pr=$('#presetRow'); pr.innerHTML='';
  PRESET_NAMES.forEach(name=>{
    const b=document.createElement('button');
    b.className='chip'; b.dataset.preset=name; b.textContent=PRESETS[name].label;
    b.onclick=()=>applyPresetByName(name);
    let timer, long=false;
    b.onpointerdown=()=>{ long=false; timer=setTimeout(async()=>{
      long=true;
      const cur=S.presetOverrides[name] || {cols:PRESETS[name].charLineWidth, fill:PRESETS[name].colorFillRate};
      const v=await askPresetParams(PRESETS[name].label,cur.cols,cur.fill);
      if(v){ S.presetOverrides[name]=v; applyPresetByName(name); toast(t('saved')); }
    },600); };
    b.onpointerup=()=>clearTimeout(timer);
    b.onpointerleave=()=>clearTimeout(timer);
    pr.appendChild(b);
  });
  // 抖动族芯片（用代表算法，长按弹同族菜单）
  const dr=$('#ditherRow'); dr.innerHTML='';
  const families=[
    {label:'不抖动', modes:['None']},
    {label:'有序抖动', modes:['Bayer2','Bayer4','Ordered','Bayer16','Clustered']},
    {label:'误差扩散', modes:['Diffuse','Atkinson','Stucki','Burkes','SierraLite','Jjn']},
    {label:'噪声抖动', modes:['BlueNoise','WhiteNoise']}
  ];
  families.forEach(fam=>{
    const b=document.createElement('button');
    b.className='chip'; b.dataset.modes=fam.modes.join(',');
    b.textContent=fam.label;
    b.onclick=()=>{ const m=fam.modes[0]; setDither(m); };
    let timer;
    b.onpointerdown=()=>{ timer=setTimeout(()=>showDitherMenu(fam.modes,b),600); };
    b.onpointerup=()=>clearTimeout(timer);
    b.onpointerleave=()=>clearTimeout(timer);
    dr.appendChild(b);
  });
  // 文本格式
  const tr=$('#textFormatRow'); tr.innerHTML='';
  const fmtLabels={Plain:'纯字符',Palette16:'16 色',TrueColor:'真彩'};
  TEXT_FORMATS.forEach(f=>{
    const b=document.createElement('button');
    b.className='chip'; b.dataset.fmt=f; b.textContent=fmtLabels[f];
    b.onclick=()=>{ S.textFormat=f; syncChips(); if(S.result) refreshTextPreview(); };
    tr.appendChild(b);
  });
  // 输出格式
  const fr=$('#formatRow'); fr.innerHTML='';
  ['PNG','JPG','BMP','WEBP','GIF'].forEach(f=>{
    const b=document.createElement('button');
    b.className='chip'; b.dataset.format=f; b.textContent=f;
    b.onclick=()=>{ S.outputFormat=f; syncChips(); };
    fr.appendChild(b);
  });
  // 背景
  const br=$('#bgRow'); br.innerHTML='';
  const bgs={PureBlack:'纯黑',DarkBlack:'深黑',White:'白',Transparent:'透明'};
  Object.entries(bgs).forEach(([k,label])=>{
    const b=document.createElement('button');
    b.className='chip'; b.dataset.bg=k; b.textContent=label;
    b.onclick=()=>{ S.previewBg=k; syncChips(); applyBg(); };
    br.appendChild(b);
  });
}

function showDitherMenu(modes, anchor){
  const labels={None:'不抖动',Bayer2:'有序 · Bayer 2×2',Bayer4:'有序 · Bayer 4×4',Ordered:'有序 · Bayer 8×8',Bayer16:'有序 · Bayer 16×16',Clustered:'有序 · 聚点半色调',Diffuse:'误差扩散 · Floyd–Steinberg',Atkinson:'误差扩散 · Atkinson',Stucki:'误差扩散 · Stucki',Burkes:'误差扩散 · Burkes',SierraLite:'误差扩散 · Sierra Lite',Jjn:'误差扩散 · JJN',BlueNoise:'噪声 · 蓝噪声',WhiteNoise:'噪声 · 白噪声'};
  const mask=document.createElement('div');
  mask.className='modal-mask';
  mask.innerHTML=`<div class="modal" style="max-width:420px"><h3>选择抖动算法</h3>
    <div style="display:flex;flex-direction:column;gap:6px">${modes.map(m=>`<button class="btn" data-m="${m}" style="text-align:left">${labels[m]}</button>`).join('')}</div>
    <div class="modal-actions"><button class="btn" id="mClose">关闭</button></div></div>`;
  mask.addEventListener('mousedown',e=>{if(e.target===mask)mask.remove();});
  document.getElementById('modalRoot').appendChild(mask);
  mask.querySelectorAll('[data-m]').forEach(b=>b.onclick=()=>{setDither(b.dataset.m);mask.remove();});
  mask.querySelector('#mClose').onclick=()=>mask.remove();
}
function setDither(m){ S.ditherChoice=m; S.options.dither=m; S.activePreset=detectPreset(S.options); syncChips(); requestConvert(); }

function syncChips(){
  $$('#presetRow .chip').forEach(c=>c.classList.toggle('selected',c.dataset.preset===S.activePreset));
  $$('#ditherRow .chip').forEach(c=>{
    const modes=c.dataset.modes.split(',');
    c.classList.toggle('selected',modes.includes(S.options.dither));
  });
  $$('#textFormatRow .chip').forEach(c=>c.classList.toggle('selected',c.dataset.fmt===S.textFormat));
  $$('#formatRow .chip').forEach(c=>c.classList.toggle('selected',c.dataset.format===S.outputFormat));
  $$('#bgRow .chip').forEach(c=>c.classList.toggle('selected',c.dataset.bg===S.previewBg));
  $$('#widthRow .pill').forEach(p=>{
    const slot=+p.dataset.slot;
    const w = slot===0 ? (S.sourceCanvas?maxUsefulColumns(S.sourceCanvas.width,S.sourceCanvas.height):0) : S.quickWidths[slot];
    p.classList.toggle('selected', S.options.charLineWidth===w && w>0);
  });
}

function applyPresetByName(name){
  let opts=applyPreset(defaultOptions(),name);
  const over=S.presetOverrides[name];
  if(over){ opts.charLineWidth=over.cols; opts.colorFillRate=over.fill; }
  S.options=opts;
  S.activePreset=name;
  S.previewBg=recommendedBackground(name);
  syncUIFromState();
  applyBg();
  requestConvert();
}

function syncUIFromState(){
  const o=S.options;
  $('#charWidth').value=o.charLineWidth;
  $('#charWidthVal').textContent=`${o.charLineWidth} ${t('columns')}`;
  $('#colorFill').value=Math.round(o.colorFillRate*100);
  $('#colorFillVal').textContent=`${Math.round(o.colorFillRate*100)}%`;
  $('#aspect').value=Math.round(o.textAspectRatio*100);
  $('#aspectVal').textContent=`${Math.round(o.textAspectRatio*100)}%`;
  $('#blocksOnly').checked=o.blocksOnly;
  $('#pc98').checked=o.pc98Palette;
  $('#reverseChar').checked=o.reverseChar;
  $('#reverseColor').checked=o.reverseColor;
  $('#keepColor').checked=o.keepImageColor;
  $('#monospace').checked=o.useMonospaceFont;
  $('#pc98Panel').hidden=!o.pc98Palette;
  updateDisabledZone();
  syncChips();
}
function updateDisabledZone(){
  const dis=S.options.blocksOnly;
  $('#disabledZone').classList.toggle('disabled-zone',dis);
  $('#disabledZone2').classList.toggle('disabled-zone',dis);
  $('#reverseChar').disabled=dis;
  $('#reverseColor').disabled=dis;
}
function applyBg(){
  const css=BG_CSS[S.previewBg];
  $('#imageStage').style.background=css;
  $('#textStage').style.background=css;
}

// ---- 转换调度（防抖） ----
let convertTimer=null;
function requestConvert(){
  clearTimeout(convertTimer);
  convertTimer=setTimeout(doConvert,80);
}
function doConvert(){
  if(!S.sourceCanvas && !S.sourceIsText){ return; }
  try{
    if(S.sourceIsText && S.importedText!=null){
      S.result=importText(S.importedText,S.options,DEFAULT_IMPORT_WIDTH);
    }else if(S.sourceCanvas){
      // 旋转叠加在源图上、参与转换，字符画内容与导出方向一致
      const src=rotateCanvas(S.sourceCanvas,S.rotation);
      S.result=convert(src,S.options);
    }
    refreshImagePreview();
    refreshTextPreview();
    const r=S.result;
    $('#statusText').textContent=`${r.columns} × ${r.rows} · ${r.charCount.toLocaleString()} 字符`;
    $('#infoText').textContent=`${r.columns}×${r.rows}`;
  }catch(e){
    toast('转换失败：'+e.message);
    console.error(e);
  }
}

// ---- 图片预览 ----
function refreshImagePreview(){
  const cv=$('#imageCanvas');
  if(!S.result){ cv.style.display='none'; $('#emptyState').style.display='block'; return; }
  cv.style.display='block'; $('#emptyState').style.display='none';
  const src=S.result.canvas;
  cv.width=src.width; cv.height=src.height;
  cv.getContext('2d').drawImage(src,0,0);
  applyZoom();
}
function applyZoom(){
  const cv=$('#imageCanvas');
  cv.style.transform=`scale(${S.zoom})`;
  $('#zoomLabel').textContent=`${Math.round(S.zoom*100)}%`;
}
function setZoom(z){
  S.zoom=clamp(z,0.1,16);
  storeSet('preview_zoom', S.zoom);
  applyZoom();
}

// ---- 文本预览（高性能 DOM 渲染：比例锁定 + 分片异步 + 可选中 + 滚轮缩放）----
let textPreview=null;
function initTextPreview(){
  textPreview=new TextPreview(
    $('#virtualScroll'), $('#ptSizer'), $('#ptContent'),
    $('#ptProgress'), $('#ptZoomLabel')
  );
}

/**
 * 构建着色行。用图片网格 grid（aspect=1 的行数）保证 1:1 比例；
 * 每行内把连续同色字符合并进一个 <span>，显著减少 DOM 节点。
 */
function buildTextLines(){
  if(!S.result) return {lines:[], columns:1};
  // 关键：用 grid 而非 textGrid。grid.rows = columns × (图高/图宽)，
  // 配合正方形字符格(line-height=字符宽)即可严格 1:1。
  const grid=S.result.grid;
  const plain=S.textFormat==='Plain';
  const bgLight=S.previewBg==='White';
  const lines=[];

  for(let r=0;r<grid.rows;r++){
    const segs=[];
    let curColor=null, run='';
    for(let c=0;c<grid.columns;c++){
      const ch=grid.charAt(c,r);
      let css=null;
      if(!plain){
        const color=grid.colorAt(c,r); // ARGB(含 alpha)
        let eff=color;
        // 白底时纯黑文字换深色墨，避免看不见（与手机端一致）
        if(bgLight && (eff&0xFFFFFF)===0x000000) eff=(eff&0xFF000000)|0x111111;
        css=`rgb(${(eff>>16)&255},${(eff>>8)&255},${eff&255})`;
      }
      if(css!==curColor){
        if(run){ segs.push({text:run,color:curColor}); run=''; }
        curColor=css;
      }
      run+=ch;
    }
    if(run) segs.push({text:run,color:curColor});
    lines.push(segs);
  }
  return {lines:lines.length?lines:[[]], columns:grid.columns};
}

function refreshTextPreview(){
  if(!textPreview) return;
  const {lines,columns}=buildTextLines();
  const fg=S.previewBg==='White'?'#111111':'#D0D0D0';
  textPreview.render(lines,{columns,fgCss:fg});
}

function currentText(){
  if(!S.result) return '';
  return encodeAnsi(S.result.textGrid,S.textFormat);
}

// ---- 导出 ----
async function exportImage(){
  if(!S.result){ toast('请先打开图片'); return; }
  const fmt=S.outputFormat;
  const cv=S.result.canvas;
  try{
    let bytes;
    if(fmt==='GIF'){
      const frames=[canvasFrame(cv,10)];
      bytes=encodeGif(cv.width,cv.height,frames,1);
    }else{
      bytes=await canvasToBytes(cv,MIME[fmt]);
    }
    saveBlob(bytes,MIME[fmt],`ascii_${Date.now()}.${EXT[fmt]}`);
    toast(t('exported'));
  }catch(e){ toast('导出失败：'+e.message); }
}
function exportTxt(){
  if(!S.result){ toast('请先打开图片'); return; }
  let text=currentText();
  text=styleEmbed(text,S.activePreset==='Custom'?'Terminal':S.activePreset,S.textFormat);
  saveBlob(new Blob([text],{type:'text/plain;charset=utf-8'}),'text/plain',`ascii_${Date.now()}.txt`);
  toast(t('exported'));
}
async function exportAsp(){
  if(!S.result){ toast('请先打开图片'); return; }
  let text=currentText();
  text=styleEmbed(text,S.activePreset==='Custom'?'Terminal':S.activePreset,S.textFormat);
  const bytes=await encodeAsp(text,S.result.columns);
  saveBlob(bytes,'application/octet-stream',`ascii_${Date.now()}.asp`);
  toast(t('exported'));
}

// ---- 导入文字 ----
async function importTextFile(file){
  try{
    let text;
    if(file.name.toLowerCase().endsWith('.asp')){
      const buf=new Uint8Array(await file.arrayBuffer());
      const decoded=await decodeAsp(buf);
      if(!decoded){ toast('ASP 文件损坏'); return; }
      text=decoded.text;
    }else{
      text=await file.text();
    }
    const {mark,clean}=styleResolve(text);
    if(mark.preset && PRESETS[mark.preset]) applyPresetByName(mark.preset);
    if(mark.format && TEXT_FORMATS.includes(mark.format)) S.textFormat=mark.format;
    S.importedText=clean;
    S.sourceIsText=true;
    S.sourceCanvas=null;
    S.rotation=0; // 文字源没有旋转概念
    $('#statusText').textContent=`文字源 · ${clean.length} 字符`;
    syncUIFromState();
    doConvert();
    switchTab('image');
    toast('已导入并识别风格：'+mark.preset+' / '+mark.format);
  }catch(e){ toast('导入失败：'+e.message); }
}

// ---- 打开图片 ----
async function openImageFile(file){
  try{
    S.sourceCanvas=await loadImageCanvas(file);
    S.sourceIsText=false;
    S.importedText=null;
    S.rotation=0; // 新图从原始方向开始
    $('#btnRotate').title='顺时针旋转 90°（当前 0°）';
    const max=maxUsefulColumns(S.sourceCanvas.width,S.sourceCanvas.height);
    if(S.options.charLineWidth>max) S.options.charLineWidth=max;
    syncUIFromState();
    doConvert();
    switchTab('image');
  }catch(e){ toast('图片打开失败：'+e.message); }
}

function switchTab(tab){
  S.activeTab=tab;
  $$('#previewTabs .seg-btn').forEach(b=>b.classList.toggle('active',b.dataset.tab===tab));
  $('#imageStage').style.display=tab==='image'?'flex':'none';
  $('#textStage').style.display=tab==='text'?'block':'none';
  if(tab==='text') refreshTextPreview();
}

// ---- 事件绑定 ----
function bindEvents(){
  // 顶部
  $('#btnOpenImage').onclick=()=>$('#fileImage').click();
  $('#fileImage').onchange=e=>{ if(e.target.files[0]) openImageFile(e.target.files[0]); e.target.value=''; };
  $('#btnImportText').onclick=()=>$('#fileText').click();
  $('#fileText').onchange=e=>{ if(e.target.files[0]) importTextFile(e.target.files[0]); e.target.value=''; };
  $('#btnDisguise').onclick=openDisguiseDialog;
  $('#btnBatch').onclick=()=>openBatchDialog(()=>({...S.options}),S.outputFormat);
  $('#langSelect').onchange=e=>{ setLang(e.target.value); syncI18nDynamic(); };

  // 滑杆
  $('#charWidth').oninput=e=>{
    S.options.charLineWidth=+e.target.value;
    $('#charWidthVal').textContent=`${e.target.value} ${t('columns')}`;
    S.activePreset=detectPreset(S.options);
    syncChips(); requestConvert();
  };
  $('#colorFill').oninput=e=>{
    S.options.colorFillRate=(+e.target.value)/100;
    $('#colorFillVal').textContent=`${e.target.value}%`;
    S.activePreset=detectPreset(S.options);
    syncChips(); requestConvert();
  };
  $('#colorFillVal').onclick=async()=>{
    const v=await askNumber('彩色填充 %',Math.round(S.options.colorFillRate*100),0,100);
    if(v!=null){ S.options.colorFillRate=v/100;
      $('#colorFill').value=v; $('#colorFillVal').textContent=`${v}%`;
      S.activePreset=detectPreset(S.options);syncChips();requestConvert(); }
  };
  $('#aspect').oninput=e=>{
    S.options.textAspectRatio=(+e.target.value)/100;
    $('#aspectVal').textContent=`${e.target.value}%`;
    requestConvert();
  };

  // 开关
  const sw=(id,key)=>{ $(id).onchange=e=>{
    S.options[key]=e.target.checked;
    S.activePreset=detectPreset(S.options);
    if(key==='blocksOnly') updateDisabledZone();
    syncChips(); requestConvert();
  }; };
  sw('#blocksOnly','blocksOnly'); sw('#pc98','pc98Palette');
  sw('#reverseChar','reverseChar'); sw('#reverseColor','reverseColor');
  sw('#keepColor','keepImageColor'); sw('#monospace','useMonospaceFont');
  $('#pc98').onchange=function(){ S.options.pc98Palette=this.checked; $('#pc98Panel').hidden=!this.checked; S.activePreset=detectPreset(S.options);syncChips();requestConvert(); };

  // 宽度胶囊
  $$('#widthRow .pill').forEach(p=>{
    const slot=+p.dataset.slot;
    let timer;
    p.onpointerdown=()=>{ timer=setTimeout(async()=>{
      const cur=slot===0?0:S.quickWidths[slot];
      const v=await askNumber(`自定义宽度 ${slot}`,cur||320,MIN_CHAR_LINE_WIDTH,MAX_CHAR_LINE_WIDTH);
      if(v!=null){ S.quickWidths[slot]=v; $(`#w${slot}val`)&&($(`#w${slot}val`).textContent=v); syncChips(); toast(t('saved')); }
    },600); };
    p.onpointerup=()=>clearTimeout(timer);
    p.onpointerleave=()=>clearTimeout(timer);
    p.onclick=()=>{
      if(slot===0){
        if(!S.sourceCanvas){toast('请先打开图片');return;}
        S.options.charLineWidth=maxUsefulColumns(S.sourceCanvas.width,S.sourceCanvas.height);
      }else{
        S.options.charLineWidth=S.quickWidths[slot];
      }
      S.activePreset=detectPreset(S.options);
      syncUIFromState(); requestConvert();
    };
  });

  // 自动取色 / 调色板
  $('#autoPalette').onclick=()=>{ S.options.customPalette=null; toast('已恢复自动取色'); requestConvert(); };
  $('#btnPalette').onclick=async()=>{
    const cur=S.result&&S.result.grid?S.result.grid.palette:null;
    const colors=await editPalette(cur);
    if(colors){ S.options.customPalette=colors; requestConvert(); }
  };

  // 预览标签
  $$('#previewTabs .seg-btn').forEach(b=>b.onclick=()=>switchTab(b.dataset.tab));
  // 主工具栏：旋转源图（顺时针 90°，四次回到原位）
  $('#btnRotate').onclick=()=>{
    if(!S.sourceCanvas || S.sourceIsText){ toast('请先打开图片'); return; }
    S.rotation=(S.rotation+90)%360;
    $('#btnRotate').title=`顺时针旋转 90°（当前 ${S.rotation}°）`;
    toast(`已旋转 ${S.rotation}°`);
    requestConvert();
  };
  // 主工具栏缩放（图片预览）
  $('#zoomIn').onclick=()=>setZoom(S.zoom*1.25);
  $('#zoomOut').onclick=()=>setZoom(S.zoom/1.25);
  $('#zoomReset').onclick=()=>setZoom(1);
  // 文本预览 HUD 缩放 + 适应窗口
  $('#ptZoomIn').onclick=()=>textPreview&&textPreview.setZoom(textPreview.getZoom()*1.25,true);
  $('#ptZoomOut').onclick=()=>textPreview&&textPreview.setZoom(textPreview.getZoom()/1.25,true);
  $('#ptZoomFit').onclick=()=>textPreview&&textPreview.fit();

  // 导出
  $('#btnExportImage').onclick=exportImage;
  $('#btnExportTxt').onclick=exportTxt;
  $('#btnExportAsp').onclick=exportAsp;

  // 拖放图片到预览区
  const stage=$('#imageStage');
  stage.ondragover=e=>e.preventDefault();
  stage.ondrop=e=>{ e.preventDefault(); const f=e.dataTransfer.files[0]; if(f&&f.type.startsWith('image/'))openImageFile(f); };
  // 文本预览为纯 DOM 自动布局，无需在 resize 时重绘
}

function syncI18nDynamic(){
  $('#charWidthVal').textContent=`${S.options.charLineWidth} ${t('columns')}`;
  if(textPreview){ textPreview.strings.rendering=t('ptRendering'); textPreview.strings.loaded=t('ptLoaded'); }
}
function init(){
  applyI18n();
  initTextPreview();
  buildChips();
  bindEvents();
  applyPresetByName('Terminal');
  applyBg();
  applyZoom();  // 让 zoomLabel 反映记住的倍数（换图后 renderImage 也会再应用一次）
}
init();
