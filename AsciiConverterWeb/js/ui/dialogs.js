// 通用弹窗：数字输入 / 双数字 / 调色板 / 参数编辑
import { t } from './i18n.js';
import { toCss, parseColor, red, green, blue } from '../core/constants.js';
import { BUILT_IN_PALETTES, snapToPc98 } from '../core/quantizer.js';

const root = () => document.getElementById('modalRoot');

function openModal(html){
  const mask=document.createElement('div');
  mask.className='modal-mask';
  mask.innerHTML=`<div class="modal">${html}</div>`;
  mask.addEventListener('mousedown',e=>{ if(e.target===mask) closeModal(); });
  root().appendChild(mask);
  return mask;
}
export function closeModal(){ root().innerHTML=''; }

/** 单数字输入弹窗，返回 Promise<number|null> */
export function askNumber(title, value, min, max){
  return new Promise(resolve=>{
    const mask=openModal(`
      <h3>${title}</h3>
      <div class="field"><label>${min} ~ ${max}</label><input type="number" id="numInput" value="${value}" min="${min}" max="${max}"></div>
      <div class="modal-actions"><button class="btn" id="dlgCancel">${t('cancel')}</button><button class="btn btn-primary" id="dlgOk">${t('confirm')}</button></div>
    `);
    const input=mask.querySelector('#numInput'); input.focus(); input.select();
    const done=v=>{ closeModal(); resolve(v); };
    mask.querySelector('#dlgOk').onclick=()=>{
      let n=parseInt(input.value,10); if(isNaN(n)) n=value;
      done(Math.max(min,Math.min(max,n)));
    };
    mask.querySelector('#dlgCancel').onclick=()=>done(null);
    input.onkeydown=e=>{ if(e.key==='Enter') mask.querySelector('#dlgOk').click(); };
  });
}

/** 双数字输入（预设参数：列数 + 填充%） */
export function askPresetParams(presetLabel, cols, fill){
  return new Promise(resolve=>{
    const mask=openModal(`
      <h3>编辑「${presetLabel}」参数</h3>
      <div class="two-col">
        <div class="field"><label>字符宽度（列）</label><input type="number" id="pCols" value="${cols}" min="16" max="3000"></div>
        <div class="field"><label>彩色填充 %</label><input type="number" id="pFill" value="${Math.round(fill*100)}" min="0" max="100"></div>
      </div>
      <div class="modal-actions"><button class="btn" id="dlgCancel">${t('cancel')}</button><button class="btn btn-primary" id="dlgOk">${t('confirm')}</button></div>
    `);
    const done=v=>{ closeModal(); resolve(v); };
    mask.querySelector('#dlgOk').onclick=()=>{
      const c=Math.max(16,Math.min(3000,parseInt(mask.querySelector('#pCols').value,10)||cols));
      const f=Math.max(0,Math.min(100,parseInt(mask.querySelector('#pFill').value,10)||0))/100;
      done({cols:c,fill:f});
    };
    mask.querySelector('#dlgCancel').onclick=()=>done(null);
  });
}

/** 调色板编辑，返回 Promise<number[]|null>（16 个 ARGB 整数） */
export function editPalette(current){
  return new Promise(resolve=>{
    let colors=(current&&current.length>=16)?current.slice(0,16):BUILT_IN_PALETTES[0].colors.slice();
    const mask=openModal(`
      <h3>调色板编辑（16 色）</h3>
      <div class="field"><label>内置方案</label>
        <select id="palPreset">${BUILT_IN_PALETTES.map((p,i)=>`<option value="${i}">${p.name}</option>`).join('')}</select>
      </div>
      <div class="palette-grid" id="palGrid"></div>
      <p class="hint">点色块用系统取色器修改。每通道会自动吸附到 16 级（PC-98 精度）。</p>
      <div class="modal-actions"><button class="btn" id="dlgCancel">${t('cancel')}</button><button class="btn btn-primary" id="dlgOk">${t('confirm')}</button></div>
    `);
    const grid=mask.querySelector('#palGrid');
    const render=()=>{
      grid.innerHTML='';
      colors.forEach((c,i)=>{
        const cell=document.createElement('div');
        cell.className='palette-cell';
        cell.style.background=toCss(c);
        cell.title=`#${((c&0xFFFFFF).toString(16)).padStart(6,'0')}`;
        cell.onclick=()=>{
          const inp=document.createElement('input');
          inp.type='color'; inp.value=toCss(c);
          inp.oninput=()=>{ colors[i]=snapToPc98(parseColor(inp.value)); render(); };
          inp.click();
        };
        grid.appendChild(cell);
      });
    };
    render();
    mask.querySelector('#palPreset').onchange=e=>{ colors=BUILT_IN_PALETTES[+e.target.value].colors.slice(); render(); };
    const done=v=>{ closeModal(); resolve(v); };
    mask.querySelector('#dlgOk').onclick=()=>done(colors);
    mask.querySelector('#dlgCancel').onclick=()=>done(null);
  });
}

/** 通用确认弹窗 */
export function confirmDialog(title, message){
  return new Promise(resolve=>{
    const mask=openModal(`
      <h3>${title}</h3>
      <p style="color:var(--muted);line-height:1.6">${message}</p>
      <div class="modal-actions"><button class="btn" id="dlgCancel">${t('cancel')}</button><button class="btn btn-primary" id="dlgOk">${t('confirm')}</button></div>
    `);
    const done=v=>{ closeModal(); resolve(v); };
    mask.querySelector('#dlgOk').onclick=()=>done(true);
    mask.querySelector('#dlgCancel').onclick=()=>done(false);
  });
}
