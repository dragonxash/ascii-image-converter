// ASP（ASCII Picture）高压缩容器 — 与 Kotlin AspFormat 完全一致的 16 字节头 + gzip UTF-8 正文
// 浏览器用 CompressionStream('gzip') / DecompressionStream('gzip') 实现 gzip

const MAGIC = [0x41,0x53,0x50,0x31]; // ASP1
const VERSION = 1;
const HEADER = 16;

function le32(v){ return [v&255,(v>>>8)&255,(v>>>16)&255,(v>>>24)&255]; }

async function gzip(data) {
  const cs = new CompressionStream('gzip');
  const stream = new Blob([data]).stream().pipeThrough(cs);
  return new Uint8Array(await new Response(stream).arrayBuffer());
}
async function gunzip(data) {
  const ds = new DecompressionStream('gzip');
  const stream = new Blob([data]).stream().pipeThrough(ds);
  return new Uint8Array(await new Response(stream).arrayBuffer());
}

export async function encodeAsp(text, columns) {
  const raw = new TextEncoder().encode(text);
  const rows = text.length === 0 ? 0 : (text.match(/\n/g)?.length || 0) + 1;
  const packed = await gzip(raw);
  const out = new Uint8Array(HEADER + packed.length);
  out.set(MAGIC, 0);
  out[4] = VERSION; out[5] = 0;
  out[6] = columns & 255; out[7] = (columns>>>8)&255;
  out.set(le32(rows), 8);
  out.set(le32(raw.length), 12);
  out.set(packed, HEADER);
  return out;
}

export async function decodeAsp(bytes) {
  if (bytes.length <= HEADER) return null;
  for (let i=0;i<4;i++) if (bytes[i]!==MAGIC[i]) return null;
  if (bytes[4]!==VERSION) return null;
  const columns = bytes[6] | (bytes[7]<<8);
  const rows = bytes[8]|(bytes[9]<<8)|(bytes[10]<<16)|(bytes[11]<<24);
  const expected = bytes[12]|(bytes[13]<<8)|(bytes[14]<<16)|(bytes[15]<<24);
  let text;
  try {
    const raw = await gunzip(bytes.slice(HEADER));
    text = new TextDecoder().decode(raw);
  } catch (e) { return null; }
  if (expected > 0 && new TextEncoder().encode(text).length !== expected) return null;
  return { text, columns, rows };
}
