// ANSI 彩色文本：编码 / 解码 / 格式检测 / 风格标记 — 与 Kotlin AnsiText + StyleMarker 对齐
import { red, green, blue, rgb, OPAQUE } from './constants.js';
import { quantize, nearestIn, PALETTE_SIZE, CHANNEL_STEP } from './quantizer.js';

export const ESC = '\u001B';
export const NO_COLOR = 0;

export const TEXT_FORMATS = ['Plain', 'Palette16', 'TrueColor'];

// xterm 16 色
const ANSI_16 = [
  0x000000,0xCD0000,0x00CD00,0xCDCD00,0x0000EE,0xCD00CD,0x00CDCD,0xE5E5E5,
  0x7F7F7F,0xFF0000,0x00FF00,0xFFFF00,0x5C5CFF,0xFF00FF,0x00FFFF,0xFFFFFF
];
const CUBE_LEVELS = [0,95,135,175,215,255];
const RESET = `${ESC}[0m`;

function trimmedEnd(grid, row) {
  let end = grid.columns;
  while (end > 0 && grid.charAt(end-1, row) === ' ') end--;
  return end;
}

/** resolveColors: Palette16 时先量化再吸附。grid.cellColors 为 RGB（无 alpha）。 */
function resolveColors(grid, format) {
  const colors = new Int32Array(grid.cellCount);
  for (let i = 0; i < grid.cellCount; i++) colors[i] = grid.cellColors[i] | OPAQUE;
  if (format !== 'Palette16') return colors;
  const palette = quantize(colors, PALETTE_SIZE);
  for (let i = 0; i < colors.length; i++) colors[i] = nearestIn(palette, colors[i]);
  return colors;
}

function escapeColor(color) {
  return `${ESC}[38;2;${red(color)};${green(color)};${blue(color)}m`;
}

/** 把网格编码成 ANSI 文本。 */
export function encodeAnsi(grid, format) {
  if (format === 'Plain') return grid.toText();
  const colors = resolveColors(grid, format);
  const parts = [];
  let current = NO_COLOR;
  for (let row = 0; row < grid.rows; row++) {
    const end = trimmedEnd(grid, row);
    let rowHasColor = false;
    for (let col = 0; col < end; col++) {
      const color = colors[row*grid.columns + col];
      if (color !== current) {
        parts.push(escapeColor(color));
        current = color;
        rowHasColor = true;
      }
      parts.push(grid.charAt(col, row));
    }
    if (rowHasColor) { parts.push(RESET); current = NO_COLOR; }
    if (row !== grid.rows - 1) parts.push('\n');
  }
  return parts.join('');
}

/** 一行：{text, colors: Int32Array|null, hasColor} */
function makeLine(text, colors) {
  return { text, colors, hasColor: colors !== null && Array.from(colors).some(c => c !== NO_COLOR) };
}

function sgrParamsAt(raw, start) {
  if (start+1 >= raw.length || raw[start+1] !== '[') return null;
  let i = start+2;
  while (i < raw.length) {
    const ch = raw[i];
    if (ch === 'm') return raw.slice(start+2, i);
    if (!/[0-9;]/.test(ch)) return null;
    i++;
  }
  return null;
}
function colorOf256(entry) {
  const i = Math.max(0, Math.min(255, entry));
  if (i < 16) return ANSI_16[i] | OPAQUE;
  if (i < 232) {
    const o = i-16;
    return rgb(CUBE_LEVELS[Math.floor(o/36)], CUBE_LEVELS[Math.floor(o/6)%6], CUBE_LEVELS[o%6]) | OPAQUE;
  }
  const level = 8 + (i-232)*10;
  return rgb(level, level, level) | OPAQUE;
}
function applySgr(params, current) {
  if (!params) return NO_COLOR;
  const parts = params.split(';');
  let color = current;
  for (let i = 0; i < parts.length; i++) {
    const code = parseInt(parts[i], 10) || 0;
    if (code === 0 || code === 39) color = NO_COLOR;
    else if (code >= 30 && code <= 37) color = ANSI_16[code-30] | OPAQUE;
    else if (code >= 90 && code <= 97) color = ANSI_16[code-90+8] | OPAQUE;
    else if (code === 38 || code === 48) {
      const fg = code === 38;
      const mode = parseInt(parts[i+1], 10);
      if (mode === 5) {
        const entry = parseInt(parts[i+2], 10);
        if (fg) color = colorOf256(isNaN(entry) ? -1 : entry);
        i += 2;
      } else if (mode === 2) {
        const r = parseInt(parts[i+2], 10) || 0, g = parseInt(parts[i+3], 10) || 0, b = parseInt(parts[i+4], 10) || 0;
        if (fg) color = rgb(r, g, b) | OPAQUE;
        i += 4;
      }
    }
  }
  return color;
}

/** 解析 ANSI 文本；没有 ESC 返回 null。 */
export function decodeAnsi(raw) {
  if (!raw.includes(ESC)) return null;
  const lines = [];
  let text = [];
  let colors = new Int32Array(64);
  let len = 0, current = NO_COLOR, sawEscape = false;
  const finish = () => {
    lines.push(makeLine(text.join(''), sawEscape ? colors.slice(0, len) : null));
    text = []; len = 0;
  };
  let i = 0;
  while (i < raw.length) {
    const ch = raw[i];
    if (ch === ESC) {
      const params = sgrParamsAt(raw, i);
      if (params !== null) {
        current = applySgr(params, current);
        sawEscape = true;
        i += params.length + 3;
        continue;
      }
      i++; continue;
    }
    if (ch === '\n') { finish(); i++; continue; }
    if (ch === '\r') { i++; continue; }
    text.push(ch);
    if (len === colors.length) { const bigger = new Int32Array(colors.length*2); bigger.set(colors); colors = bigger; }
    colors[len] = current; len++; i++;
  }
  finish();
  return lines;
}

function isPc98Color(color) {
  return red(color) % CHANNEL_STEP === 0 && green(color) % CHANNEL_STEP === 0 && blue(color) % CHANNEL_STEP === 0;
}

/** 从文本推断格式：Plain / Palette16 / TrueColor。 */
export function detectFormat(raw) {
  const lines = decodeAnsi(raw);
  if (!lines) return 'Plain';
  const seen = new Set();
  let hasColor = false, allSnapped = true;
  for (const line of lines) {
    if (!line.colors) continue;
    for (const color of line.colors) {
      if (color === NO_COLOR) continue;
      hasColor = true;
      seen.add(color);
      if (allSnapped && !isPc98Color(color)) allSnapped = false;
    }
  }
  if (!hasColor) return 'Plain';
  return allSnapped && seen.size <= PALETTE_SIZE ? 'Palette16' : 'TrueColor';
}

export function stripAnsi(raw) {
  if (!raw.includes(ESC)) return raw;
  const out = [];
  let i = 0;
  while (i < raw.length) {
    const ch = raw[i];
    if (ch === ESC) {
      const params = sgrParamsAt(raw, i);
      if (params !== null) { i += params.length + 3; continue; }
    }
    out.push(ch); i++;
  }
  return out.join('');
}

export function distinctColorCount(raw) {
  const lines = decodeAnsi(raw);
  if (!lines) return 0;
  const seen = new Set();
  for (const line of lines) if (line.colors) for (const c of line.colors) if (c !== NO_COLOR) seen.add(c);
  return seen.size;
}

// ---- 风格标记 ----
const PREFIX = '<!--ASCII_STYLE ';
const SUFFIX = '-->';
export const PRESET_FOR_FORMAT = { TrueColor: 'FullColor', Palette16: 'Pc98', Plain: 'Terminal' };

export function styleRead(text) {
  const nl = text.indexOf('\n');
  const first = (nl < 0 ? text : text.slice(0, nl)).trim();
  if (!first.startsWith(PREFIX) || !first.endsWith(SUFFIX)) return null;
  const body = first.slice(PREFIX.length, first.length - SUFFIX.length);
  let preset = null, format = null;
  for (const pair of body.split(';')) {
    const eq = pair.indexOf('=');
    if (eq <= 0) continue;
    const key = pair.slice(0, eq).trim(), value = pair.slice(eq+1).trim();
    if (key === 'preset') preset = value;
    if (key === 'format') format = value;
  }
  if (!preset || !format) return null;
  if (!Object.prototype.hasOwnProperty.call(PRESETS_FOR_MARK, preset)) return null;
  if (!TEXT_FORMATS.includes(format)) return null;
  return { preset, format };
}
// 延迟注入预设名表，避免与 presets.js 循环依赖时出错
let PRESETS_FOR_MARK = {
  Terminal:1, Newspaper:1, FullColor:1, Minimal:1, DeepSea:1, Pc98:1, Colorful:1, Custom:1
};

export function styleStrip(text) {
  if (!styleRead(text)) return text;
  const nl = text.indexOf('\n');
  return nl < 0 ? '' : text.slice(nl+1);
}
export function styleEmbed(text, preset, format) {
  const clean = styleStrip(text);
  const line = `${PREFIX}preset=${preset};format=${format}${SUFFIX}`;
  return clean ? line + '\n' + clean : line;
}
/** 解析导入文本：优先标记，其次按内容推断。返回 {mark, clean}。 */
export function styleResolve(text) {
  const mark = styleRead(text);
  const clean = mark ? styleStrip(text) : text;
  const resolved = mark || (() => {
    const format = detectFormat(clean);
    return { preset: PRESET_FOR_FORMAT[format], format };
  })();
  return { mark: resolved, clean };
}
