// 批量转换对话框：多图 → 统一转换 → 逐个下载
import { t } from './i18n.js';
import { closeModal } from './dialogs.js';
import { toast, loadImageCanvas, saveBlob, sleep } from '../utils.js';
import { convert } from '../core/converter.js';
import { canvasToBytes } from '../utils.js';

const MIME = { PNG:'image/png', JPG:'image/jpeg', BMP:'image/bmp', WEBP:'image/webp' };
const EXT  = { PNG:'png', JPG:'jpg', BMP:'bmp', WEBP:'webp' };

export function openBatchDialog(getOptions, currentFormat){
  const items=[]; // {canvas, name, status, result}
  const mask=document.createElement('div');
  mask.className='modal-mask';
  mask.innerHTML=`
    <div class="modal wide">
      <h3>批量转换</h3>
      <p class="hint">选择多张图片，用当前的样式参数逐个转换并下载。GIF/TXT/ASP 请在主界面单独导出。</p>
      <div class="drag-zone" id="batchDrop">点击选择多张图片（或拖入）</div>
      <input type="file" id="batchFiles" accept="image/*" multiple hidden>
      <div class="batch-list" id="batchList"></div>
      <div class="modal-actions">
        <span class="info" id="batchProgress"></span>
        <button class="btn" id="btnCancel">${t('close')}</button>
        <button class="btn btn-primary" id="btnRun">开始批量转换</button>
      </div>
    </div>`;
  mask.addEventListener('mousedown',e=>{ if(e.target===mask) closeModal(); });
  document.getElementById('modalRoot').appendChild(mask);
  const $=s=>mask.querySelector(s);
  let fmt=currentFormat;

  const render=()=>{
    const list=$('#batchList'); list.innerHTML='';
    items.forEach((it,i)=>{
      const row=document.createElement('div'); row.className='batch-item';
      const thumb=document.createElement('canvas');thumb.width=48;thumb.height=48;
      thumb.getContext('2d').drawImage(it.canvas,0,0,48,48);
      row.appendChild(thumb);
      const name=document.createElement('span');name.className='name';name.textContent=it.name;
      row.appendChild(name);
      const st=document.createElement('span');st.className='state';st.textContent=it.status;
      row.appendChild(st);
      list.appendChild(row);
    });
    $('#batchProgress').textContent=`共 ${items.length} 张`;
  };

  async function addFiles(files){
    for(const f of files){
      try{
        const c=await loadImageCanvas(f);
        items.push({canvas:c,name:f.name,status:'待转换',result:null});
      }catch(e){ toast(`${f.name} 读取失败`); }
    }
    render();
  }
  $('#batchDrop').onclick=()=>$('#batchFiles').click();
  $('#batchFiles').onchange=e=>{ addFiles([...e.target.files]); e.target.value=''; };
  $('#batchDrop').ondragover=e=>e.preventDefault();
  $('#batchDrop').ondrop=e=>{ e.preventDefault(); addFiles([...e.dataTransfer.files]); };

  $('#btnRun').onclick=async()=>{
    if(!items.length){ toast('请先选择图片'); return; }
    const opts=getOptions();
    if(!MIME[fmt]) fmt='PNG';
    for(let i=0;i<items.length;i++){
      const it=items[i];
      try{
        it.status='转换中…'; render(); await sleep(0);
        const result=convert(it.canvas,opts);
        const bytes=await canvasToBytes(result.canvas,MIME[fmt]);
        const base=it.name.replace(/\.[^.]+$/,'');
        saveBlob(bytes,MIME[fmt],`${base}_ascii.${EXT[fmt]}`);
        it.status='✓ 已导出';
      }catch(e){ it.status='失败'; }
      render();
      await sleep(120); // 给浏览器喘息，避免连点下载被拦
    }
    toast('批量转换完成');
  };
  $('#btnCancel').onclick=closeModal;
}
