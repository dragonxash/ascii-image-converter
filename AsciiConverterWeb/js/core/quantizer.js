// PC-98 量化 + 抖动 — 与 Kotlin Pc98Quantizer / DitherAlgorithms 逐算法对齐
import { red, green, blue, rgb, clamp } from './constants.js';

export const PALETTE_SIZE = 16;
export const CHANNEL_LEVELS = 16;
export const CHANNEL_STEP = 17;
const DISTINCT_PROBE_CAP = 8;

export const snapChannel = (v) => Math.floor((v * (CHANNEL_LEVELS - 1) + 127) / 255) * CHANNEL_STEP;
export function snapToPc98(color) {
  return rgb(snapChannel(red(color)), snapChannel(green(color)), snapChannel(blue(color))) | 0;
}
function channelValue(color, ch) { return ch === 0 ? red(color) : ch === 1 ? green(color) : blue(color); }

export function distanceOf(a, b) {
  const dr = red(a) - red(b), dg = green(a) - green(b), db = blue(a) - blue(b);
  return dr*dr*3 + dg*dg*6 + db*db;
}
export function nearestIn(palette, color) {
  let best = color, bestDist = Number.MAX_SAFE_INTEGER;
  for (const c of palette) {
    const d = distanceOf(c, color);
    if (d < bestDist) { bestDist = d; best = c; }
  }
  return best;
}
export const difference = (a, b) =>
  Math.abs(red(a)-red(b)) + Math.abs(green(a)-green(b)) + Math.abs(blue(a)-blue(b));

function snappedColorCount(bucket) {
  const seen = new Set();
  for (const color of bucket) {
    seen.add(snapToPc98(color));
    if (seen.size >= DISTINCT_PROBE_CAP) return DISTINCT_PROBE_CAP;
  }
  return seen.size;
}
function widestChannelRange(bucket) {
  let widestCh = 0, widest = -1;
  for (let ch = 0; ch < 3; ch++) {
    let mn = 255, mx = 0;
    for (const color of bucket) {
      const v = channelValue(color, ch);
      if (v < mn) mn = v;
      if (v > mx) mx = v;
    }
    const span = mx - mn;
    if (span > widest) { widest = span; widestCh = ch; }
  }
  return [widestCh, widest];
}
function averageOf(bucket) {
  let r = 0, g = 0, b = 0;
  for (const color of bucket) { r += red(color); g += green(color); b += blue(color); }
  const n = bucket.length;
  return snapToPc98(rgb(Math.floor(r/n), Math.floor(g/n), Math.floor(b/n))) | 0;
}

/** 中位切分：从 colors 里挑最多 maxColors 个代表色。 */
export function quantize(colors, maxColors = PALETTE_SIZE) {
  if (!colors.length || maxColors <= 0) return [];
  const buckets = [colors.slice()];
  const palette = [averageOf(buckets[0])];
  let guard = maxColors * 4;
  while (new Set(palette).size < maxColors && guard > 0) {
    guard--;
    let target = -1, bestDistinct = 1, bestSpan = 0;
    for (let i = 0; i < buckets.length; i++) {
      const bucket = buckets[i];
      if (bucket.length < 2) continue;
      const distinct = snappedColorCount(bucket);
      if (distinct < 2) continue;
      const span = widestChannelRange(bucket)[1];
      if (distinct > bestDistinct || (distinct === bestDistinct && span > bestSpan)) {
        bestDistinct = distinct; bestSpan = span; target = i;
      }
    }
    if (target < 0) break;
    const bucket = buckets[target];
    const ch = widestChannelRange(bucket)[0];
    const sorted = bucket.slice().sort((a, b) => channelValue(a, ch) - channelValue(b, ch));
    const mid = Math.floor(sorted.length / 2);
    const low = sorted.slice(0, mid), high = sorted.slice(mid);
    buckets[target] = low;
    buckets.push(high);
    palette[target] = averageOf(low);
    palette.push(averageOf(high));
  }
  return [...new Set(palette)];
}

// ---- 抖动 ----
export const DITHER_FAMILY = { NONE: 0, ORDERED: 1, DIFFUSE: 2, NOISE: 3 };
export const DITHER_MODES = {
  None:        { family: DITHER_FAMILY.NONE },
  Bayer2:      { family: DITHER_FAMILY.ORDERED },
  Bayer4:      { family: DITHER_FAMILY.ORDERED },
  Ordered:     { family: DITHER_FAMILY.ORDERED }, // Bayer 8×8（旧名）
  Bayer16:     { family: DITHER_FAMILY.ORDERED },
  Clustered:   { family: DITHER_FAMILY.ORDERED },
  Diffuse:     { family: DITHER_FAMILY.DIFFUSE }, // Floyd–Steinberg（旧名）
  Atkinson:    { family: DITHER_FAMILY.DIFFUSE },
  Stucki:      { family: DITHER_FAMILY.DIFFUSE },
  Burkes:      { family: DITHER_FAMILY.DIFFUSE },
  SierraLite:  { family: DITHER_FAMILY.DIFFUSE },
  Jjn:         { family: DITHER_FAMILY.DIFFUSE },
  BlueNoise:   { family: DITHER_FAMILY.NOISE },
  WhiteNoise:  { family: DITHER_FAMILY.NOISE }
};

const CLUSTERED_8 = [
  24,16,8,0,8,16,24,32, 16,8,0,8,16,24,32,40, 8,0,8,16,24,32,40,48, 0,8,16,24,32,40,48,56,
  8,16,24,32,40,48,56,48, 16,24,32,40,48,56,48,40, 24,32,40,48,56,48,40,32, 32,40,48,56,48,40,32,24
];
function bayerMatrix(size) {
  let m = [0], n = 1;
  while (n < size) {
    const w = n*2, next = new Array(w*w).fill(0);
    for (let y = 0; y < n; y++) for (let x = 0; x < n; x++) {
      const base = m[y*n+x]*4;
      next[y*2*w + x*2] = base;
      next[y*2*w + x*2 + 1] = base + 2;
      next[(y*2+1)*w + x*2] = base + 3;
      next[(y*2+1)*w + x*2 + 1] = base + 1;
    }
    m = next; n = w;
  }
  return m;
}
function matrixFor(mode) {
  switch (mode) {
    case 'Bayer2': return bayerMatrix(2);
    case 'Bayer4': return bayerMatrix(4);
    case 'Ordered': return bayerMatrix(8);
    case 'Bayer16': return bayerMatrix(16);
    case 'Clustered': return CLUSTERED_8;
    default: return bayerMatrix(8);
  }
}
function neighbourSpacing(palette) {
  if (palette.length < 2) return 0;
  let total = 0;
  for (const a of palette) {
    let best = Number.MAX_VALUE;
    for (const b of palette) {
      if (a === b) continue;
      const dr = red(a)-red(b), dg = green(a)-green(b), db = blue(a)-blue(b);
      const d = Math.sqrt(dr*dr + dg*dg + db*db) / Math.sqrt(3);
      if (d < best) best = d;
    }
    total += best;
  }
  return total / palette.length * 0.5;
}
function shiftedNearest(palette, color, shift) {
  return nearestIn(palette, rgb(clamp(red(color)+shift,0,255), clamp(green(color)+shift,0,255), clamp(blue(color)+shift,0,255)) | 0);
}
function orderedDither(colors, columns, rows, palette, matrix) {
  const size = Math.round(Math.sqrt(matrix.length));
  const max = Math.max(...matrix) + 1;
  const amp = neighbourSpacing(palette);
  const out = new Int32Array(colors.length);
  for (let row = 0; row < rows; row++) for (let col = 0; col < columns; col++) {
    const i = row*columns + col;
    const threshold = (matrix[(row%size)*size + (col%size)] + 0.5)/max - 0.5;
    out[i] = shiftedNearest(palette, colors[i], threshold*amp);
  }
  return out;
}
function frac(v) { return v - Math.floor(v); }
function interleavedGradientNoise(x, y) { return 52.9829189 * frac(0.06711056*x + 0.00583715*y); }
function whiteNoise(x, y) {
  let h = Math.imul(x|0, 374761393) + Math.imul(y|0, 668265263) + 0x9E3779B9;
  h = Math.imul(h ^ (h >>> 13), 1274126177);
  h = h ^ (h >>> 16);
  return (h & 0x7FFFFFFF) / 0x7FFFFFFF;
}
function noiseDither(colors, columns, rows, palette, mode) {
  const amp = neighbourSpacing(palette);
  const out = new Int32Array(colors.length);
  for (let row = 0; row < rows; row++) for (let col = 0; col < columns; col++) {
    const i = row*columns + col;
    const t = mode === 'BlueNoise' ? interleavedGradientNoise(col,row)
            : mode === 'WhiteNoise' ? whiteNoise(col,row) : 0.5;
    out[i] = shiftedNearest(palette, colors[i], (t-0.5)*amp);
  }
  return out;
}
function kernelFor(mode) {
  switch (mode) {
    case 'Diffuse': return [[1,0,7/16],[-1,1,3/16],[0,1,5/16],[1,1,1/16]];
    case 'Atkinson': return [[1,0,1/8],[2,0,1/8],[-1,1,1/8],[0,1,1/8],[1,1,1/8],[0,2,1/8]];
    case 'Stucki': return [[1,0,8/32],[2,0,4/32],[-2,1,2/32],[-1,1,4/32],[0,1,8/32],[1,1,4/32],[2,1,2/32],[-2,2,1/32],[-1,2,2/32],[0,2,4/32],[1,2,2/32],[2,2,1/32]];
    case 'Burkes': return [[1,0,8/32],[2,0,4/32],[-2,1,2/32],[-1,1,4/32],[0,1,8/32],[1,1,4/32],[2,1,2/32]];
    case 'SierraLite': return [[1,0,2/4],[-1,1,1/4],[0,1,1/4]];
    case 'Jjn': return [[1,0,7/48],[2,0,5/48],[-2,1,3/48],[-1,1,5/48],[0,1,7/48],[1,1,5/48],[2,1,3/48],[-2,2,1/48],[-1,2,3/48],[0,2,5/48],[1,2,3/48],[2,2,1/48]];
    default: return kernelFor('Diffuse');
  }
}
function diffuseDither(colors, columns, rows, palette, kernel) {
  const out = new Int32Array(colors.length);
  const buf = new Float32Array(colors.length*3);
  for (let i = 0; i < colors.length; i++) {
    buf[i*3] = red(colors[i]); buf[i*3+1] = green(colors[i]); buf[i*3+2] = blue(colors[i]);
  }
  const spread = (col, row, er, eg, eb, w) => {
    if (col < 0 || col >= columns || row < 0 || row >= rows) return;
    const b = (row*columns+col)*3;
    buf[b] += er*w; buf[b+1] += eg*w; buf[b+2] += eb*w;
  };
  for (let row = 0; row < rows; row++) for (let col = 0; col < columns; col++) {
    const i = row*columns+col, b = i*3;
    const want = rgb(clamp(buf[b],0,255), clamp(buf[b+1],0,255), clamp(buf[b+2],0,255)) | 0;
    const got = nearestIn(palette, want);
    out[i] = got;
    const er = red(want)-red(got), eg = green(want)-green(got), eb = blue(want)-blue(got);
    for (const [dx,dy,w] of kernel) spread(col+dx, row+dy, er, eg, eb, w);
  }
  return out;
}

export function applyDither(colors, columns, rows, palette, mode) {
  if (!palette.length) return colors;
  const family = (DITHER_MODES[mode] || DITHER_MODES.None).family;
  if (family === DITHER_FAMILY.NONE) {
    const out = new Int32Array(colors.length);
    for (let i = 0; i < colors.length; i++) out[i] = nearestIn(palette, colors[i]);
    return out;
  }
  if (family === DITHER_FAMILY.ORDERED) return orderedDither(colors, columns, rows, palette, matrixFor(mode));
  if (family === DITHER_FAMILY.DIFFUSE) return diffuseDither(colors, columns, rows, palette, kernelFor(mode));
  return noiseDither(colors, columns, rows, palette, mode);
}

/** 内置 16 色方案（吸到 12 位）。 */
export const BUILT_IN_PALETTES = [
  { name: 'PC-98 标准 16 色', colors: [0x000000,0x0000AA,0xAA0000,0xAA00AA,0x00AA00,0x00AAAA,0xAAAA00,0xAAAAAA,0x555555,0x5555FF,0xFF5555,0xFF55FF,0x55FF55,0x55FFFF,0xFFFF55,0xFFFFFF].map(snapToPc98) },
  { name: '怀旧暖色 16 色', colors: [0x000000,0x221111,0x442211,0x663311,0x884422,0xAA5533,0xCC7744,0xEE9966,0x000022,0x222244,0x444466,0x666688,0x8888AA,0xAAAACC,0xCCCCEE,0xFFFFFF].map(snapToPc98) },
  { name: '冷调夜色 16 色', colors: [0x000000,0x001122,0x002244,0x003366,0x004488,0x1155AA,0x2277CC,0x3399EE,0x001111,0x003333,0x115555,0x227777,0x339999,0x55BBBB,0x88DDDD,0xFFFFFF].map(snapToPc98) },
  { name: '16 级灰阶', colors: [0x000000,0x111111,0x222222,0x333333,0x444444,0x555555,0x666666,0x777777,0x888888,0x999999,0xAAAAAA,0xBBBBBB,0xCCCCCC,0xDDDDDD,0xEEEEEE,0xFFFFFF].map(snapToPc98) }
];
