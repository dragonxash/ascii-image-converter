// 伪装图片对话框：动画 WebP 双帧 + 幻影坦克双模式
import { t } from './i18n.js';
import { closeModal } from './dialogs.js';
import { generateTank, compositeOver, drawHintImage, DEFAULT_PARAMS } from '../core/mirage.js';
import { encodeDisguiseWebp } from '../core/webp.js';
import { encodeGif, canvasFrame } from '../core/gifencoder.js';
import { saveBlob, loadImageCanvas, toast } from '../utils.js';

const root = () => document.getElementById('modalRoot');

function openWide(html){
  const mask=document.createElement('div');
  mask.className='modal-mask';
  mask.innerHTML=`<div class="modal wide">${html}</div>`;
  mask.addEventListener('mousedown',e=>{ if(e.target===mask) closeModal(); });
  root().appendChild(mask);
  return mask;
}

/** 从 file 事件读取到 canvas */
function pickCanvas(input){
  return new Promise(resolve=>{
    input.onchange=()=>{
      const f=input.files[0];
      if(f) loadImageCanvas(f).then(resolve).catch(()=>resolve(null));
    };
    input.value='';
    input.click();
  });
}

export function openDisguiseDialog(){
  const state={
    mode:'webp', // webp | tank
    hidden:null, outer:null,
    inner:null, cover:null,
    params:{...DEFAULT_PARAMS},
    firstMs:2000, secondMs:2000, quality:90,
    resultBytes:null, resultExt:'webp'
  };
  const mask=openWide(`
    <h3>🎭 伪装图片</h3>
    <div class="seg" id="modeTabs" style="margin-bottom:16px">
      <button class="seg-btn active" data-mode="webp">动画 WebP</button>
      <button class="seg-btn" data-mode="tank">幻影坦克</button>
    </div>

    <div id="webpPanel">
      <p class="hint">外显图决定分辨率；隐藏图会被强制缩放到相同尺寸。生成两帧动画：先显示外显图，再切换到隐藏图。</p>
      <div class="two-col" style="margin-top:12px">
        <div class="field"><label>外显图（先显示）</label><button class="btn" id="pickOuter" style="width:100%">选择外显图</button><span class="hint" id="outerName">未选择</span></div>
        <div class="field"><label>隐藏图（点开后显示）</label><button class="btn" id="pickHidden" style="width:100%">选择隐藏图</button><span class="hint" id="hiddenName">未选择</span></div>
      </div>
      <div class="param-grid">
        <div><div class="slider-head"><span>帧1时长</span><span class="accent-value" id="firstMsVal">2000ms</span></div><input type="range" id="firstMs" min="100" max="10000" step="100" value="2000"></div>
        <div><div class="slider-head"><span>帧2时长</span><span class="accent-value" id="secondMsVal">2000ms</span></div><input type="range" id="secondMs" min="100" max="10000" step="100" value="2000"></div>
      </div>
      <input type="file" id="fileOuter" accept="image/*" hidden><input type="file" id="fileHidden" accept="image/*" hidden>
    </div>

    <div id="tankPanel" hidden>
      <p class="hint">里图藏在 RGB 通道（直接可见），表图藏在 alpha 通道（叠在纯色背景上才显现）。同参数出图与手机端一致。</p>
      <div class="two-col" style="margin-top:12px">
        <div class="field"><label>里图（RGB，直接可见）</label><button class="btn" id="pickInner" style="width:100%">选择里图</button><span class="hint" id="innerName">未选择</span></div>
        <div class="field"><label>表图（alpha，背景上显现）</label><button class="btn" id="pickCover" style="width:100%">选择表图</button><span class="hint" id="coverName">未选择</span></div>
      </div>
      <div class="param-grid" id="tankParams">
        <div><div class="slider-head"><span>里图色阶</span><span class="accent-value" id="scaleInnerVal">0.30</span></div><input type="range" data-param="scaleInner" min="0" max="1" step="0.01" value="0.3"></div>
        <div><div class="slider-head"><span>表图色阶</span><span class="accent-value" id="scaleCoverVal">0.20</span></div><input type="range" data-param="scaleCover" min="0" max="1" step="0.01" value="0.2"></div>
        <div><div class="slider-head"><span>里图去色</span><span class="accent-value" id="desatInnerVal">0.00</span></div><input type="range" data-param="desatInner" min="0" max="1" step="0.01" value="0"></div>
        <div><div class="slider-head"><span>表图去色</span><span class="accent-value" id="desatCoverVal">0.00</span></div><input type="range" data-param="desatCover" min="0" max="1" step="0.01" value="0"></div>
        <div><div class="slider-head"><span>里图权重</span><span class="accent-value" id="weightInnerVal">0.70</span></div><input type="range" data-param="weightInner" min="0" max="1" step="0.01" value="0.7"></div>
      </div>
      <input type="file" id="fileInner" accept="image/*" hidden><input type="file" id="fileCover" accept="image/*" hidden>
    </div>

    <div class="preview-triple" id="previewTriple" hidden>
      <figure><canvas id="pvResult"></canvas><figcaption>结果</figcaption></figure>
      <figure><canvas id="pvBlack"></canvas><figcaption>黑底</figcaption></figure>
      <figure><canvas id="pvWhite"></canvas><figcaption>白底</figcaption></figure>
    </div>

    <div class="modal-actions">
      <button class="btn" id="btnCancel">${t('close')}</button>
      <button class="btn" id="btnSaveGif" hidden>导出 GIF</button>
      <button class="btn btn-primary" id="btnGenerate">生成</button>
      <button class="btn btn-primary" id="btnSave" hidden>保存图片</button>
    </div>
  `);

  const $=s=>mask.querySelector(s);
  const show=(id,on)=>{ $(id).hidden=!on; };

  // 模式切换
  $('#modeTabs').querySelectorAll('.seg-btn').forEach(btn=>{
    btn.onclick=()=>{
      $('#modeTabs').querySelectorAll('.seg-btn').forEach(b=>b.classList.remove('active'));
      btn.classList.add('active');
      state.mode=btn.dataset.mode;
      show('#webpPanel',state.mode==='webp');
      show('#tankPanel',state.mode==='tank');
      show('#previewTriple',false); show('#btnSave',false);
      show('#btnSaveGif',state.mode==='webp');
      $('#btnGenerate').hidden=false;
    };
  });
  show('#btnSaveGif',true);

  // 选图
  $('#pickOuter').onclick=async()=>{ const c=await pickCanvas($('#fileOuter')); if(c){state.outer=c;$('#outerName').textContent=`${c.width}×${c.height}`;resetResult();} };
  $('#pickHidden').onclick=async()=>{ const c=await pickCanvas($('#fileHidden')); if(c){state.hidden=c;$('#hiddenName').textContent=`${c.width}×${c.height}`;resetResult();} };
  $('#pickInner').onclick=async()=>{ const c=await pickCanvas($('#fileInner')); if(c){state.inner=c;$('#innerName').textContent=`${c.width}×${c.height}`;resetResult();recomputeTank();} };
  $('#pickCover').onclick=async()=>{ const c=await pickCanvas($('#fileCover')); if(c){state.cover=c;$('#coverName').textContent=`${c.width}×${c.height}`;resetResult();recomputeTank();} };

  // 滑块
  $('#firstMs').oninput=e=>{ state.firstMs=+e.target.value; $('#firstMsVal').textContent=state.firstMs+'ms'; };
  $('#secondMs').oninput=e=>{ state.secondMs=+e.target.value; $('#secondMsVal').textContent=state.secondMs+'ms'; };
  $('#tankParams').querySelectorAll('input[type=range]').forEach(inp=>{
    inp.oninput=e=>{
      const k=e.target.dataset.param; state.params[k]=+e.target.value;
      $(`#${k}Val`).textContent=(+e.target.value).toFixed(2);
      if(state.mode==='tank') recomputeTank();
    };
  });

  function resetResult(){
    state.resultBytes=null;
    show('#previewTriple',false); show('#btnSave',false); $('#btnGenerate').hidden=false;
  }

  // 幻影坦克实时预览
  function scaleCoverTo(canvas,w,h){
    const c=document.createElement('canvas'); c.width=w; c.height=h;
    const ctx=c.getContext('2d'); ctx.imageSmoothingQuality='high'; ctx.drawImage(canvas,0,0,w,h);
    return c;
  }
  function ctxImageData(canvas){ return canvas.getContext('2d').getImageData(0,0,canvas.width,canvas.height); }
  function dataToCanvas(data,w,h){
    const c=document.createElement('canvas'); c.width=w;c.height=h;
    c.getContext('2d').putImageData(new ImageData(data,w,h),0,0);
    return c;
  }
  function recomputeTank(){
    if(!state.inner||!state.cover) return;
    const w=state.inner.width,h=state.inner.height;
    const cover=scaleCoverTo(state.cover,w,h);
    const innerData=ctxImageData(state.inner).data;
    const coverData=ctxImageData(cover).data;
    const out=generateTank(innerData,coverData,w,h,state.params);
    drawPreview(dataToCanvas(out,w,h), compositeOver(out,[0,0,0]), compositeOver(out,[255,255,255]));
    // 生成 PNG 供保存
    dataToCanvas(out,w,h).toBlob(b=>b&&b.arrayBuffer().then(ab=>{state.resultBytes=new Uint8Array(ab);state.resultExt='png';}),'image/png');
  }

  function drawPreview(result,black,white){
    const draw=(sel,data,w,h)=>{
      const cv=$(sel); cv.width=w;cv.height=h;
      cv.getContext('2d').putImageData(new ImageData(data,w,h),0,0);
    };
    // result 是 canvas
    const r=$('#pvResult'); r.width=result.width;r.height=result.height;
    r.getContext('2d').drawImage(result,0,0);
    draw('#pvBlack',black,result.width,result.height);
    draw('#pvWhite',white,result.width,result.height);
    show('#previewTriple',true);
  }

  // 生成（动画 WebP）
  $('#btnGenerate').onclick=async()=>{
    if(state.mode==='webp'){
      if(!state.outer||!state.hidden){ toast('请先选择外显图和隐藏图'); return; }
      try{
        toast('正在生成动画 WebP…');
        state.resultBytes=await encodeDisguiseWebp(state.outer,state.hidden,state.firstMs,state.secondMs,state.quality);
        state.resultExt='webp';
        // 预览第一帧
        const cv=$('#pvResult'); cv.width=state.outer.width;cv.height=state.outer.height;
        cv.getContext('2d').drawImage(state.outer,0,0);
        // 黑底/白底：用白底引导图模拟「点开看原图」
        const w=state.outer.width,h=state.outer.height;
        const hint=drawHintImage(w,h,'点开看原图');
        const hintData=hint.getContext('2d').getImageData(0,0,w,h);
        const b=$('#pvBlack');b.width=w;b.height=h;b.getContext('2d').putImageData(hintData,0,0);
        const wh=$('#pvWhite');wh.width=w;wh.height=h;wh.getContext('2d').putImageData(hintData,0,0);
        show('#previewTriple',true);
        $('#btnGenerate').hidden=true; show('#btnSave',true);
        toast('生成完成');
      }catch(e){ toast('生成失败：'+e.message); }
    } else {
      if(!state.inner||!state.cover){ toast('请先选择里图和表图'); return; }
      recomputeTank();
      $('#btnGenerate').hidden=true; show('#btnSave',true);
      toast('生成完成');
    }
  };

  // 保存
  $('#btnSave').onclick=()=>{
    if(!state.resultBytes){ toast('请先生成'); return; }
    const mime=state.resultExt==='png'?'image/png':'image/webp';
    saveBlob(state.resultBytes,mime,`disguise_${Date.now()}.${state.resultExt}`);
    toast(t('exported'));
  };
  // 导出 GIF（动画）
  $('#btnSaveGif').onclick=async()=>{
    if(!state.outer||!state.hidden){ toast('请先选择外显图和隐藏图'); return; }
    try{
      toast('正在导出 GIF…');
      // 隐藏图缩放到外显尺寸
      const h=document.createElement('canvas');h.width=state.outer.width;h.height=state.outer.height;
      h.getContext('2d').drawImage(state.hidden,0,0,h.width,h.height);
      const frames=[
        canvasFrame(state.outer,Math.round(state.firstMs/10)),
        canvasFrame(h,Math.round(state.secondMs/10))
      ];
      const gif=encodeGif(state.outer.width,state.outer.height,frames,1);
      saveBlob(gif,'image/gif',`disguise_${Date.now()}.gif`);
      toast('GIF 已导出');
    }catch(e){ toast('GIF 导出失败：'+e.message); }
  };

  $('#btnCancel').onclick=closeModal;
}
