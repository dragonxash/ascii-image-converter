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

/**
 * 顺时针旋转 canvas 90° 的整数倍，像素精确、无插值。
 * 90/270 时宽高互换；用 translate+rotate 把源图落到正确象限。
 */
export function rotateCanvas(src, degrees){
  const deg=((degrees%360)+360)%360;
  if(deg===0) return src;
  const out=document.createElement('canvas');
  const swap=deg!==180;
  out.width=swap?src.height:src.width;
  out.height=swap?src.width:src.height;
  const g=out.getContext('2d');
  if(deg===90){ g.translate(out.width,0); g.rotate(Math.PI/2); }
  else if(deg===180){ g.translate(out.width,out.height); g.rotate(Math.PI); }
  else if(deg===270){ g.translate(0,out.height); g.rotate(3*Math.PI/2); }
  g.drawImage(src,0,0);
  return out;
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
