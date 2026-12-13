// GIF89a 编码器 — 移植自 Kotlin GifEncoder，LZW 口径经 Pillow 对拍验证
const MAX_PALETTES = 256;
const MAX_SAMPLES = 32768;

class ByteWriter {
  constructor() { this.buf = []; }
  byte(v) { this.buf.push(v & 0xFF); }
  le16(v) { this.byte(v); this.byte(v >> 8); }
  bytes(arr) { for (const b of arr) this.buf.push(b & 0xFF); }
  result() { return new Uint8Array(this.buf); }
}

function buildPalette(frames) {
  const total = frames[0].data.length / 4;
  const sampleTotal = total * frames.length;
  const step = sampleTotal <= MAX_SAMPLES ? 1 : Math.ceil(sampleTotal / MAX_SAMPLES);
  const samples = [];
  let counter = 0;
  for (const frame of frames) {
    for (let i = 0; i < total; i++) {
      if ((counter++ % step) !== 0) continue;
      const p = i*4;
      samples.push((frame.data[p]<<16) | (frame.data[p+1]<<8) | frame.data[p+2]);
    }
  }
  if (!samples.length) samples.push(0xFFFFFF);
  let boxes = [samples.slice()];
  while (boxes.length < MAX_PALETTES) {
    let bestBox = -1, bestChannel = -1, bestCount = 0;
    for (let bi = 0; bi < boxes.length; bi++) {
      const arr = boxes[bi];
      if (arr.length < 2) continue;
      let rMin=255,rMax=0,gMin=255,gMax=0,bMin=255,bMax=0;
      for (const s of arr) {
        const r=(s>>16)&255,g=(s>>8)&255,b=s&255;
        if(r<rMin)rMin=r; if(r>rMax)rMax=r;
        if(g<gMin)gMin=g; if(g>gMax)gMax=g;
        if(b<bMin)bMin=b; if(b>bMax)bMax=b;
      }
      let ch=-1, range=0;
      if (rMax-rMin>range){range=rMax-rMin;ch=0;}
      if (gMax-gMin>range){range=gMax-gMin;ch=1;}
      if (bMax-bMin>range){range=bMax-bMin;ch=2;}
      if (ch>=0 && arr.length>bestCount){bestBox=bi;bestChannel=ch;bestCount=arr.length;}
    }
    if (bestBox<0) break;
    const shift = bestChannel===0?16:bestChannel===1?8:0;
    const arr = boxes[bestBox].slice().sort((a,b)=>((a>>shift)&255)-((b>>shift)&255));
    const mid = Math.floor(arr.length/2);
    const next = [];
    for (let i=0;i<boxes.length;i++){ if(i<bestBox) next.push(boxes[i]); }
    next.push(arr.slice(0,mid));
    next.push(arr.slice(mid));
    for (let i=bestBox+1;i<boxes.length;i++) next.push(boxes[i]);
    boxes = next;
  }
  return boxes.map(arr => {
    let r=0,g=0,b=0;
    for (const s of arr){ r+=(s>>16)&255; g+=(s>>8)&255; b+=s&255; }
    const n=arr.length;
    return ((Math.floor(r/n)<<16)|(Math.floor(g/n)<<8)|Math.floor(b/n))|0;
  });
}

function nearestPalette(r,g,b,palette,cache) {
  const key = ((r>>3)<<10)|((g>>3)<<5)|(b>>3);
  const cached = cache[key];
  if (cached>=0) return cached;
  let best=0,bestDist=Number.MAX_VALUE;
  for (let i=0;i<palette.length;i++){
    const c=palette[i];
    const dr=r-((c>>16)&255),dg=g-((c>>8)&255),db=b-(c&255);
    const d=dr*dr+dg*dg+db*db;
    if(d<bestDist){bestDist=d;best=i;}
  }
  cache[key]=best;
  return best;
}

function ditherToPalette(frame,width,height,palette,cache) {
  const indices=new Uint8Array(width*height);
  let cur=new Float32Array(width*3), next=new Float32Array(width*3);
  for(let y=0;y<height;y++){
    const isLast=y===height-1;
    for(let x=0;x<width;x++){
      const base=x*3, p=(y*width+x)*4;
      const r=Math.max(0,Math.min(255,frame.data[p]+cur[base]))|0;
      const g=Math.max(0,Math.min(255,frame.data[p+1]+cur[base+1]))|0;
      const b=Math.max(0,Math.min(255,frame.data[p+2]+cur[base+2]))|0;
      const pi=nearestPalette(r,g,b,palette,cache);
      indices[y*width+x]=pi;
      const c=palette[pi];
      const er=r-((c>>16)&255),eg=g-((c>>8)&255),eb=b-(c&255);
      if(x+1<width){cur[base+3]+=er*7/16;cur[base+4]+=eg*7/16;cur[base+5]+=eb*7/16;}
      if(!isLast){
        if(x>0){next[base-3]+=er*3/16;next[base-2]+=eg*3/16;next[base-1]+=eb*3/16;}
        next[base]+=er*5/16;next[base+1]+=eg*5/16;next[base+2]+=eb*5/16;
        if(x+1<width){next[base+3]+=er/16;next[base+4]+=eg/16;next[base+5]+=eb/16;}
      }
    }
    const t=cur;cur=next;next=t;next.fill(0);
  }
  return indices;
}

/** GIF LZW：emit → 分配 → next==(1<<bits)+1 时增长，与 Kotlin 一致。 */
function lzwCompress(indices){
  const out=[];
  let bits=9, next=258;
  let dict=new Map();
  const emit=(code)=>{
    for(let i=0;i<bits;i++) out.push((code>>i)&1);
  };
  emit(256); // clear
  if(indices.length===0){emit(257);return packBits(out);}
  let prefix=indices[0];
  for(let i=1;i<indices.length;i++){
    const k=indices[i];
    const key=(prefix<<8)|k;
    if(dict.has(key)){prefix=dict.get(key);continue;}
    emit(prefix);
    if(next<4096){
      dict.set(key,next);
      next++;
      if(next===(1<<bits)+1 && bits<12) bits++;
    }else{
      emit(256);
      dict=new Map(); next=258; bits=9;
    }
    prefix=k;
  }
  emit(prefix);
  emit(257);
  return packBits(out);
}
function packBits(bits){
  const out=[];
  for(let i=0;i<bits.length;i+=8){
    let b=0;
    for(let j=0;j<8;j++) if(bits[i+j]) b|=(1<<j);
    out.push(b);
  }
  return out;
}

/** 编码 GIF。frames: [{ data: Uint8ClampedArray(RGBA), delayCs }] */
export function encodeGif(width,height,frames,loop=0){
  const w=new ByteWriter();
  w.bytes([0x47,0x49,0x46,0x38,0x39,0x61]); // GIF89a
  w.le16(width); w.le16(height);
  w.byte(0xF7); w.byte(0); w.byte(0);
  const palette=buildPalette(frames);
  const cache=new Int32Array(1<<15).fill(-1);
  for(let i=0;i<MAX_PALETTES;i++){
    const c=i<palette.length?palette[i]:0;
    w.byte((c>>16)&255); w.byte((c>>8)&255); w.byte(c&255);
  }
  // NETSCAPE2.0
  w.bytes([0x21,0xFF,0x0B]);
  w.bytes([0x4E,0x45,0x54,0x53,0x43,0x41,0x50,0x45,0x32,0x2E,0x30]);
  w.bytes([0x03,0x01]); w.le16(loop&0xFFFF); w.byte(0);
  for(const frame of frames){
    const indices=ditherToPalette(frame,width,height,palette,cache);
    w.bytes([0x21,0xF9,0x04,0x04]);
    w.le16(Math.max(0,Math.min(65535,frame.delayCs)));
    w.byte(0); w.byte(0);
    w.bytes([0x2C]); w.le16(0); w.le16(0); w.le16(width); w.le16(height); w.byte(0);
    w.byte(8);
    const data=lzwCompress(indices);
    for(let i=0;i<data.length;){
      const chunk=Math.min(255,data.length-i);
      w.byte(chunk);
      for(let j=0;j<chunk;j++) w.byte(data[i+j]);
      i+=chunk;
    }
    w.byte(0);
  }
  w.byte(0x3B);
  return w.result();
}

/** 从 canvas 取 RGBA 数据。 */
export function canvasFrame(canvas, delayCs=10){
  const ctx=canvas.getContext('2d');
  return { data: ctx.getImageData(0,0,canvas.width,canvas.height).data, delayCs };
}
