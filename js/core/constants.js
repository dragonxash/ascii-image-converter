// 核心常量与颜色/位运算工具 — 与 Kotlin 端逐值对齐

export const MIN_CHAR_LINE_WIDTH = 16;
export const MAX_CHAR_LINE_WIDTH = 3000;
export const DEFAULT_CHAR_LINE_WIDTH = 128;
export const MAX_OUTPUT_WIDTH = 2160;
export const MAX_CELL_COUNT = 1_500_000;
export const DEFAULT_IMPORT_WIDTH = 1080;
export const MIN_IMPORT_WIDTH = 240;
export const MAX_OUTPUT_PIXELS = 8_000_000;
export const DEFAULT_TEXT_ASPECT_RATIO = 0.5;
export const MIN_TEXT_ASPECT_RATIO = 0.2;
export const MAX_TEXT_ASPECT_RATIO = 1.0;

/** 92 级字符表，从最暗（空格）到最亮（@）。 */
export const ASCII_CHARS = " `.-':_,^=;><+!rc*/z?sLTv)J7(|Fi{C}fI31tlu[neoZ5Yxjya]2ESwqkP6h9d4VpOGbUAKXHm8RD#$Bg0MNWQ%&@";

/** 每级字符对应的亮度阈值，与 ASCII_CHARS 一一对应。 */
export const ASCII_LEVELS = [
  0.0, 0.0751, 0.0829, 0.0848, 0.1227, 0.1403, 0.1559, 0.185, 0.2183, 0.2417, 0.2571, 0.2852,
  0.2902, 0.2919, 0.3099, 0.3192, 0.3232, 0.3294, 0.3384, 0.3609, 0.3619, 0.3667, 0.3737, 0.3747,
  0.3838, 0.3921, 0.396, 0.3984, 0.3993, 0.4075, 0.4091, 0.4101, 0.42, 0.423, 0.4247, 0.4274,
  0.4293, 0.4328, 0.4382, 0.4385, 0.442, 0.4473, 0.4477, 0.4503, 0.4562, 0.458, 0.461, 0.4638,
  0.4667, 0.4686, 0.4693, 0.4703, 0.4833, 0.4881, 0.4944, 0.4953, 0.4992, 0.5509, 0.5567, 0.5569,
  0.5591, 0.5602, 0.5602, 0.565, 0.5776, 0.5777, 0.5818, 0.587, 0.5972, 0.5999, 0.6043, 0.6049,
  0.6093, 0.6099, 0.6465, 0.6561, 0.6595, 0.6631, 0.6714, 0.6759, 0.6809, 0.6816, 0.6925, 0.7039,
  0.7086, 0.7235, 0.7302, 0.7332, 0.7602, 0.7834, 0.8037, 0.9999
];

// ---- ARGB / RGB 工具（整数均为 0xAARRGGBB，JS 用有符号 32 位存储） ----
export const OPAQUE = 0xFF000000 | 0;
export const RGB_MASK = 0x00FFFFFF;

export const red = (c) => (c >> 16) & 0xFF;
export const green = (c) => (c >> 8) & 0xFF;
export const blue = (c) => c & 0xFF;
export const alpha = (c) => (c >>> 24) & 0xFF;
export const rgb = (r, g, b) => (OPAQUE | ((clampByte(r) << 16) | (clampByte(g) << 8) | clampByte(b))) | 0;
export const argb = (a, r, g, b) => (((a & 255) << 24) | ((r & 255) << 16) | ((g & 255) << 8) | (b & 255)) | 0;
export function clampByte(v) {
  v = Math.round(v);
  return v < 0 ? 0 : v > 255 ? 255 : v;
}
export const clamp = (v, lo, hi) => (v < lo ? lo : v > hi ? hi : v);

/** 解析 #RRGGBB / #AARRGGBB 为 Argba 整数。 */
export function parseColor(hex) {
  let s = hex.trim().replace(/^#/, '');
  if (s.length === 6) return rgb(parseInt(s.slice(0,2),16), parseInt(s.slice(2,4),16), parseInt(s.slice(4,6),16)) | 0;
  if (s.length === 8) return argb(parseInt(s.slice(0,2),16), parseInt(s.slice(2,4),16), parseInt(s.slice(4,6),16), parseInt(s.slice(6,8),16));
  return OPAQUE | 0;
}

/** Argba 整数转 CSS #RRGGBBAA。 */
export function toCss(c, withAlpha = false) {
  const h = (v) => v.toString(16).padStart(2, '0');
  return withAlpha
    ? `#${h(red(c))}${h(green(c))}${h(blue(c))}${h(alpha(c))}`
    : `#${h(red(c))}${h(green(c))}${h(blue(c))}`;
}

/** BT.601 亮度 0..255。 */
export function lumaOf(color) {
  return clamp(Math.round(0.299 * red(color) + 0.587 * green(color) + 0.114 * blue(color)), 0, 255);
}

// ---- 亮度 → 字符下标查表（与 Kotlin 端完全相同的算法） ----
function charIndexForLightLevel(t) {
  let pre = 0, next = -1;
  for (let i = 0; i < ASCII_LEVELS.length; i++) {
    if (ASCII_LEVELS[i] < t) pre = i;
    if (ASCII_LEVELS[i] > t) { next = i; break; }
  }
  if (next < 0) return ASCII_LEVELS.length - 1;
  return Math.abs(t - ASCII_LEVELS[pre]) > Math.abs(t - ASCII_LEVELS[next]) ? next : pre;
}
const CHAR_INDEX_TABLE = new Int8Array(256);
for (let i = 0; i < 256; i++) CHAR_INDEX_TABLE[i] = charIndexForLightLevel(i / 255);
const CHAR_INDEX_REV = new Int8Array(256);
for (let i = 0; i < 256; i++) CHAR_INDEX_REV[i] = CHAR_INDEX_TABLE[255 - i];

export function charIndexForLuma(luma, reverseChar) {
  const l = clamp(luma, 0, 255);
  return reverseChar ? CHAR_INDEX_REV[l] : CHAR_INDEX_TABLE[l];
}

// ---- 文字导入：字符 → 字符表下标 ----
const CHAR_TO_INDEX = new Int8Array(127).fill(-1);
ASCII_CHARS.split('').forEach((ch, i) => {
  const code = ch.charCodeAt(0);
  if (code < CHAR_TO_INDEX.length) CHAR_TO_INDEX[code] = i;
});
const CHAR_ALIAS = { '"': "'", '\\': '/', '~': '-' };
export function tableIndexOf(ch) {
  const code = ch.charCodeAt(0);
  if (code < CHAR_TO_INDEX.length && CHAR_TO_INDEX[code] >= 0) return CHAR_TO_INDEX[code];
  const alias = CHAR_ALIAS[ch];
  if (alias && CHAR_TO_INDEX[alias.charCodeAt(0)] >= 0) return CHAR_TO_INDEX[alias.charCodeAt(0)];
  return Math.max(CHAR_TO_INDEX['#'.charCodeAt(0)], 0);
}

// ---- 文字导入伪彩色光谱 ----
const SPECTRUM = [
  [0.00, [0x3B,0x1F,0x6E]],
  [0.25, [0x2D,0x6B,0xE0]],
  [0.50, [0x24,0xC9,0xA8]],
  [0.75, [0xF2,0xC2,0x30]],
  [1.00, [0xF2,0x44,0x4E]]
];
export function spectrumColor(luma) {
  const t = clamp(luma, 0, 255) / 255;
  let i = 0;
  while (i < SPECTRUM.length - 2 && t > SPECTRUM[i+1][0]) i++;
  const [p0, c0] = SPECTRUM[i], [p1, c1] = SPECTRUM[i+1];
  const span = p1 - p0;
  const k = span <= 0 ? 0 : clamp((t - p0) / span, 0, 1);
  return rgb(
    Math.round(c0[0] + (c1[0]-c0[0])*k),
    Math.round(c0[1] + (c1[1]-c0[1])*k),
    Math.round(c0[2] + (c1[2]-c0[2])*k)
  ) | 0;
}
