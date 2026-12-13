// 幻影坦克 — 移植自 Kotlin MirageTank（对应 TankFactory/Mirage_Colored）
// 注意 clampRound 等价于 JS Uint8ClampedArray 的 round-half-to-even 语义

export const DEFAULT_PARAMS = {
  isColored: true,
  scaleInner: 0.3,
  scaleCover: 0.2,
  desatInner: 0.0,
  desatCover: 0.0,
  weightInner: 0.7
};

/** round-half-to-even（银行家舍入），等价于 Java Math.rint / Uint8ClampedArray 写入语义。 */
function rint(v) {
  const f = Math.floor(v);
  const diff = v - f;
  if (diff > 0.5) return f + 1;
  if (diff < 0.5) return f;
  return (f % 2 === 0) ? f : f + 1; // 恰好 .5 时取偶数
}
function clampRound(v) {
  if (Number.isNaN(v)) return 0;
  const c = v < 0 ? 0 : v > 255 ? 255 : v;
  return rint(c)|0;
}
function zeroLike(n) { return n > 0 ? 255 : 0; }
function grayOf(r, g, b) { return clampRound(0.299*r + 0.587*g + 0.114*b); }

/**
 * 生成幻影坦克图。inner/cover 为 RGBA Uint8ClampedArray（ImageData.data）。
 * 返回新的 Uint8ClampedArray（RGBA）。
 */
export function generateTank(inner, cover, width, height, params = DEFAULT_PARAMS) {
  const count = width*height;
  const scaleC = 1.0 - params.scaleCover;
  const scaleI = params.scaleInner;
  const desatI = params.desatInner;
  const desatC = params.desatCover;
  const weightI = params.weightInner;

  const innerGray = new Int32Array(count);
  const coverGray = new Int32Array(count);
  for (let i=0;i<count;i++) {
    const p=i*4;
    innerGray[i]=grayOf(inner[p],inner[p+1],inner[p+2]);
    coverGray[i]=grayOf(cover[p],cover[p+1],cover[p+2]);
  }
  const out = new Uint8ClampedArray(count*4);

  if (params.isColored) {
    const innerCache = new Int32Array(count), coverCache = new Int32Array(count);
    for (let i=0;i<count;i++) {
      const p=i*4, r=inner[p],g=inner[p+1],b=inner[p+2];
      const rs=r*scaleI, gs=g*scaleI, bs=b*scaleI, ls=innerGray[i]*scaleI;
      innerCache[i] = (clampRound(rs+(ls-rs)*desatI)<<16)|(clampRound(gs+(ls-gs)*desatI)<<8)|clampRound(bs+(ls-bs)*desatI);
    }
    for (let i=0;i<count;i++) {
      const p=i*4, r=cover[p],g=cover[p+1],b=cover[p+2];
      const rs=255-(255-r)*scaleC, gs=255-(255-g)*scaleC, bs=255-(255-b)*scaleC, ls=255-(255-coverGray[i])*scaleC;
      coverCache[i]=(clampRound(rs+(ls-rs)*desatC)<<16)|(clampRound(gs+(ls-gs)*desatC)<<8)|clampRound(bs+(ls-bs)*desatC);
    }
    for (let i=0;i<count;i++) {
      const li=innerGray[i]*scaleI;
      const lc=255-(255-coverGray[i])*scaleC;
      let a=(255+li-lc)/255;
      if(a<0)a=0; if(a>1)a=1;
      const ai=255*a;
      const ic=innerCache[i], cc=coverCache[i];
      const ir=(ic>>16)&255, ig=(ic>>8)&255, ib=ic&255;
      const cr=(cc>>16)&255, cg=(cc>>8)&255, cb=cc&255;
      const r=a===0?zeroLike(ir-ai+255-cr):((ir-ai+255-cr)*weightI+ai-255+cr)/a;
      const g=a===0?zeroLike(ig-ai+255-cg):((ig-ai+255-cg)*weightI+ai-255+cg)/a;
      const b=a===0?zeroLike(ib-ai+255-cb):((ib-ai+255-cb)*weightI+ai-255+cb)/a;
      const al=clampRound(a*255);
      const p=i*4;
      out[p]=clampRound(r); out[p+1]=clampRound(g); out[p+2]=clampRound(b); out[p+3]=al;
    }
  } else {
    for (let i=0;i<count;i++) {
      const li=innerGray[i]*scaleI;
      const lc=255-(255-coverGray[i])*scaleC;
      const a=255+li-lc;
      const l=a===0?0:li*255/a;
      const lum=clampRound(l), al=clampRound(a);
      const p=i*4;
      out[p]=lum; out[p+1]=lum; out[p+2]=lum; out[p+3]=al;
    }
  }
  return out;
}

/** 把 RGBA 结果合成到纯色背景（黑底/白底预览）。bg = [r,g,b]。 */
export function compositeOver(data, bg) {
  const out = new Uint8ClampedArray(data.length);
  const [br,bgG,bb] = bg;
  for (let i=0;i<data.length;i+=4) {
    const a=data[i+3], inv=255-a;
    out[i]=Math.floor((data[i]*a+br*inv)/255);
    out[i+1]=Math.floor((data[i+1]*a+bgG*inv)/255);
    out[i+2]=Math.floor((data[i+2]*a+bb*inv)/255);
    out[i+3]=255;
  }
  return out;
}

/** 白底引导图：在画布正中画一行文字。 */
export function drawHintImage(width, height, text) {
  const canvas=document.createElement('canvas');
  canvas.width=width; canvas.height=height;
  const ctx=canvas.getContext('2d');
  ctx.fillStyle='#FFFFFF'; ctx.fillRect(0,0,width,height);
  const fontSize=Math.max(16, Math.round(height/12));
  ctx.font=`bold ${fontSize}px sans-serif`;
  ctx.fillStyle='#000000';
  ctx.textAlign='center'; ctx.textBaseline='middle';
  ctx.fillText(text, width/2, height/2);
  return canvas;
}
