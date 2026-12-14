// 通用工具：加载图片、保存文件、toast

export function toast(message, ms=2200){
  const el=document.getElementById('toast');
  el.textContent=message;
  el.classList.add('show');
  clearTimeout(el._timer);
  el._timer=setTimeout(()=>el.classList.remove('show'),ms);
}

/** File → HTMLCanvasElement */
export function loadImageCanvas(file){
  return new Promise((resolve,reject)=>{
    const url=URL.createObjectURL(file);
    const img=new Image();
    img.onload=()=>{
      const c=document.createElement('canvas');
      c.width=img.naturalWidth; c.height=img.naturalHeight;
      c.getContext('2d').drawImage(img,0,0);
      URL.revokeObjectURL(url);
      resolve(c);
    };
    img.onerror=()=>{ URL.revokeObjectURL(url); reject(new Error('图片解码失败')); };
    img.src=url;
  });
}

/** ArrayBuffer/Uint8Array → 下载文件 */
export function saveBlob(data, mime, filename){
  const blob = data instanceof Blob ? data : new Blob([data],{type:mime});
  const url=URL.createObjectURL(blob);
  const a=document.createElement('a');
  a.href=url; a.download=filename;
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  setTimeout(()=>URL.revokeObjectURL(url),1000);
}

/** canvas → 指定格式的字节（PNG/JPG/WebP 走浏览器原生） */
export async function canvasToBytes(canvas, mime, quality=0.92){
  const blob=await new Promise((resolve,reject)=>{
    canvas.toBlob(b=>b?resolve(b):reject(new Error('编码失败')),mime,quality);
  });
  return new Uint8Array(await blob.arrayBuffer());
}

export const sleep=ms=>new Promise(r=>setTimeout(r,ms));

/** 本地偏好读写：隐私模式 / file:// 下 localStorage 可能不可用，静默降级。 */
export function storeGet(key, fallback){
  try{
    const v=localStorage.getItem(key);
    return v===null ? fallback : v;
  }catch(_){ return fallback; }
}
export function storeSet(key, value){
  try{ localStorage.setItem(key, String(value)); }catch(_){}
}
