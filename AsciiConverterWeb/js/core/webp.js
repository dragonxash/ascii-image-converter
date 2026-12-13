// 静态 WebP（浏览器原生） + 两帧动画 WebP 容器拼装 — 与 Kotlin WebpDisguise 等价

/** canvas → 静态 WebP 的 ArrayBuffer（浏览器原生编码器，产出 VP8/VP8L 流）。 */
export async function encodeStaticWebp(canvas, quality = 90) {
  const blob = await new Promise((resolve, reject) => {
    canvas.toBlob(b => b ? resolve(b) : reject(new Error('WebP 编码失败')), 'image/webp', quality/100);
  });
  return new Uint8Array(await blob.arrayBuffer());
}

function asciiAt(bytes, start, len) {
  let s = '';
  for (let i = 0; i < len; i++) s += String.fromCharCode(bytes[start+i]);
  return s;
}
function le32At(bytes, off) {
  return (bytes[off]&255)|((bytes[off+1]&255)<<8)|((bytes[off+2]&255)<<16)|((bytes[off+3]&255)<<24);
}

/** 从静态 WebP 的 RIFF 流里取第一个 VP8/VP8L 块（含 FourCC+size+payload+pad）。 */
export function extractBitstreamChunk(webp) {
  if (webp.length < 12 || asciiAt(webp,0,4)!=='RIFF' || asciiAt(webp,8,4)!=='WEBP')
    throw new Error('不是合法 WebP');
  let i = 12;
  while (i+8 <= webp.length) {
    const fourcc = asciiAt(webp, i, 4);
    const size = le32At(webp, i+4);
    if (fourcc === 'VP8 ' || fourcc === 'VP8L') {
      if (size<=0 || i+8+size>webp.length) throw new Error('VP8 块尺寸异常');
      const total = 8+size+(size&1);
      return webp.slice(i, i+total);
    }
    i += 8+size+(size&1);
  }
  throw new Error('静态 WebP 里找不到 VP8/VP8L 块');
}

/** 拼装 RIFF/VP8X/ANIM/ANMF 两帧动画 WebP。 */
export function buildAnimatedWebp(frames, w, h) {
  // frames: [{ chunk: Uint8Array, durationMs }]
  const chunks = [];
  const pushAscii = (s) => { for (let i=0;i<s.length;i++) chunks.push(s.charCodeAt(i)&255); };
  const le32 = (v) => chunks.push(v&255,(v>>>8)&255,(v>>>16)&255,(v>>>24)&255);
  const u24 = (v) => chunks.push(v&255,(v>>>8)&255,(v>>>16)&255);

  pushAscii('RIFF'); le32(0); pushAscii('WEBP');
  pushAscii('VP8X'); le32(10); chunks.push(0x02,0,0,0); u24(w-1); u24(h-1);
  pushAscii('ANIM'); le32(6); chunks.push(0xFF,0xFF,0xFF,0xFF,0x01,0x00);
  for (const { chunk, durationMs } of frames) {
    pushAscii('ANMF');
    le32(16+chunk.length);
    u24(0); u24(0); u24(w-1); u24(h-1); u24(durationMs); chunks.push(0x02);
    for (let i=0;i<chunk.length;i++) chunks.push(chunk[i]);
  }
  const all = new Uint8Array(chunks);
  const riffSize = all.length-8;
  all[4]=riffSize&255; all[5]=(riffSize>>>8)&255; all[6]=(riffSize>>>16)&255; all[7]=(riffSize>>>24)&255;
  return all;
}

/** 两帧动画 WebP：第1帧外显、第2帧隐藏。 */
export async function encodeDisguiseWebp(outerCanvas, hiddenCanvas, firstMs, secondMs, quality=90) {
  const w = outerCanvas.width, h = outerCanvas.height;
  // 隐藏图按外显尺寸缩放
  let hidden = hiddenCanvas;
  if (hidden.width !== w || hidden.height !== h) {
    hidden = document.createElement('canvas');
    hidden.width = w; hidden.height = h;
    const ctx = hidden.getContext('2d');
    ctx.imageSmoothingEnabled = true; ctx.imageSmoothingQuality = 'high';
    ctx.drawImage(hiddenCanvas, 0, 0, w, h);
  }
  const c1 = extractBitstreamChunk(await encodeStaticWebp(outerCanvas, quality));
  const c2 = extractBitstreamChunk(await encodeStaticWebp(hidden, quality));
  return buildAnimatedWebp(
    [{ chunk: c1, durationMs: firstMs }, { chunk: c2, durationMs: secondMs }], w, h
  );
}

/** 数 ANMF 帧数（自检用）。 */
export function countFrames(webp) {
  let i=12, count=0;
  while (i+8<=webp.length) {
    const fourcc = asciiAt(webp,i,4);
    const size = le32At(webp,i+4);
    if (size<0 || i+8+size>webp.length) break;
    if (fourcc==='ANMF') count++;
    i += 8+size+(size&1);
  }
  return count;
}
