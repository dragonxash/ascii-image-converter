// 核心转换器：图片 <-> 字符网格 — 移植自 Kotlin AsciiArtConverter
// 浏览器用 Canvas 原生缩放取像素、原生绘制，替代 Android 手写的 Bitmap/Canvas 流程
import {
  ASCII_CHARS, MIN_CHAR_LINE_WIDTH, MAX_CHAR_LINE_WIDTH, DEFAULT_TEXT_ASPECT_RATIO,
  MIN_TEXT_ASPECT_RATIO, MAX_TEXT_ASPECT_RATIO, MAX_CELL_COUNT, MAX_OUTPUT_WIDTH,
  MAX_OUTPUT_PIXELS, DEFAULT_IMPORT_WIDTH, MIN_IMPORT_WIDTH, RGB_MASK, OPAQUE,
  lumaOf, charIndexForLuma, tableIndexOf, spectrumColor, rgb, clamp
} from './constants.js';
import { quantize, applyDither, PALETTE_SIZE } from './quantizer.js';
import { decodeAnsi } from './ansitext.js';

/** 字符网格：每格 charIndex + RGB 色 + 亮度。 */
export class AsciiArtGrid {
  constructor(columns, rows, charIndices, cellColors, cellLumas, palette = null, charTable = ASCII_CHARS) {
    this.columns = columns; this.rows = rows;
    this.charIndices = charIndices; this.cellColors = cellColors; this.cellLumas = cellLumas;
    this.palette = palette; this.charTable = charTable;
    this.cellCount = charIndices.length;
  }
  charIndexAt(c, r) {
    const i = this.charIndices[r*this.columns + c];
    return i < 0 ? 0 : i >= this.charTable.length ? this.charTable.length-1 : i;
  }
  charAt(c, r) { return this.charTable[this.charIndexAt(c, r)]; }
  colorAt(c, r) { return this.cellColors[r*this.columns + c] & RGB_MASK; }
  lumaAt(c, r) { return this.cellLumas[r*this.columns + c]; }
  toText(trimTrailing = true) {
    const parts = [];
    for (let r = 0; r < this.rows; r++) {
      let end = this.columns;
      if (trimTrailing) while (end > 0 && this.charIndexAt(end-1, r) === 0) end--;
      let line = '';
      for (let c = 0; c < end; c++) line += this.charAt(c, r);
      parts.push(line);
    }
    return parts.join('\n');
  }
}

function clampOptions(o) {
  return {
    ...o,
    charLineWidth: clamp(o.charLineWidth, MIN_CHAR_LINE_WIDTH, MAX_CHAR_LINE_WIDTH),
    colorFillRate: clamp(o.colorFillRate, 0, 1),
    textAspectRatio: clamp(o.textAspectRatio, MIN_TEXT_ASPECT_RATIO, MAX_TEXT_ASPECT_RATIO)
  };
}

export function maxUsefulColumns(w, h) {
  if (w <= 0 || h <= 0) return MAX_CHAR_LINE_WIDTH;
  const byBudget = Math.floor(Math.sqrt(MAX_CELL_COUNT * w / h));
  return Math.max(MIN_CHAR_LINE_WIDTH, Math.min(Math.min(byBudget, w), MAX_CHAR_LINE_WIDTH));
}

function rowsOf(w, h, columns, options, forText) {
  const aspect = forText ? options.textAspectRatio : 1.0;
  return Math.max(1, Math.floor(columns * Math.max(1,h) / Math.max(1,w) * aspect));
}

/** 把源图缩放压平到 columns×rows，返回 ImageData。 */
function scaleToCells(sourceCanvas, bgColor, columns, rows) {
  const tmp = document.createElement('canvas');
  tmp.width = columns; tmp.height = rows;
  const ctx = tmp.getContext('2d', { willReadFrequently: true });
  // 先铺背景色（把透明像素压平）
  ctx.fillStyle = `rgb(${(bgColor>>16)&255},${(bgColor>>8)&255},${bgColor&255})`;
  ctx.fillRect(0, 0, columns, rows);
  ctx.imageSmoothingEnabled = true;
  ctx.imageSmoothingQuality = 'high';
  ctx.drawImage(sourceCanvas, 0, 0, columns, rows);
  return ctx.getImageData(0, 0, columns, rows).data;
}

/** 构建字符网格。sourceCanvas 为已解码的图片画布。 */
export function buildGrid(sourceCanvas, options, forText = false) {
  const fixed = clampOptions(options);
  const w = sourceCanvas.width, h = sourceCanvas.height;
  const requestedColumns = fixed.charLineWidth;
  const bitmapRows = rowsOf(w, h, requestedColumns, fixed, false);
  let columns = requestedColumns;
  let rows = rowsOf(w, h, requestedColumns, fixed, forText);
  const cells = columns * rows;
  if (cells > MAX_CELL_COUNT) {
    const scale = Math.sqrt(MAX_CELL_COUNT / cells);
    columns = Math.max(1, Math.floor(columns*scale));
    rows = Math.max(1, Math.floor(rows*scale));
  }
  const cellCount = columns*rows;
  const pixels = scaleToCells(sourceCanvas, fixed.backgroundColor, columns, rows);
  const charIndices = new Int32Array(cellCount);
  const cellColors = new Int32Array(cellCount);
  const cellLumas = new Int32Array(cellCount);
  for (let i = 0; i < cellCount; i++) {
    const p = i*4;
    const color = rgb(pixels[p], pixels[p+1], pixels[p+2]) | 0;
    const luma = lumaOf(color);
    charIndices[i] = charIndexForLuma(luma, fixed.reverseChar);
    cellColors[i] = color & RGB_MASK;
    cellLumas[i] = luma;
  }
  let usedPalette = null;
  let finalColors = cellColors;
  if (fixed.pc98Palette) {
    const palette = (fixed.customPalette && fixed.customPalette.length >= 2)
      ? fixed.customPalette.slice() : quantize(cellColors, PALETTE_SIZE);
    usedPalette = palette;
    finalColors = applyDither(cellColors, columns, rows, palette, fixed.dither);
    for (let i = 0; i < finalColors.length; i++) finalColors[i] &= RGB_MASK;
  }
  return new AsciiArtGrid(columns, rows, charIndices, finalColors, cellLumas, usedPalette);
}

/** 把网格渲染成画布（正方形格子）。blocksOnly / reverseColor / 彩色填充都在此处理。 */
export function renderGridToCanvas(grid, options, targetWidthIn, rowHeightIn, centerGlyphVertically) {
  let targetWidth = Math.max(targetWidthIn, grid.columns);
  let targetHeight = Math.max(1, Math.round(rowHeightIn * grid.rows));
  const pixels = targetWidth * targetHeight;
  if (pixels > MAX_OUTPUT_PIXELS) {
    const scale = Math.sqrt(MAX_OUTPUT_PIXELS / pixels);
    targetWidth = Math.max(grid.columns, Math.floor(targetWidth*scale));
    targetHeight = Math.max(1, Math.floor(targetHeight*scale));
  }
  const cellW = targetWidth / grid.columns;
  const cellH = targetHeight / grid.rows;
  const out = document.createElement('canvas');
  out.width = targetWidth; out.height = targetHeight;
  const ctx = out.getContext('2d');
  ctx.fillStyle = `rgb(${(options.backgroundColor>>16)&255},${(options.backgroundColor>>8)&255},${options.backgroundColor&255})`;
  ctx.fillRect(0, 0, targetWidth, targetHeight);

  if (options.blocksOnly) {
    for (let r = 0; r < grid.rows; r++) for (let c = 0; c < grid.columns; c++) {
      const color = grid.colorAt(c, r);
      ctx.fillStyle = `rgb(${(color>>16)&255},${(color>>8)&255},${color&255})`;
      // +1 消除格子缝隙（与 Kotlin Rect 右/下 +1 一致）
      ctx.fillRect(Math.floor(c*cellW), Math.floor(r*cellH), Math.ceil(cellW)+1, Math.ceil(cellH)+1);
    }
    return out;
  }

  const fontSize = cellW * 1.1;
  ctx.font = `${options.useMonospaceFont ? 'monospace' : 'sans-serif'} ${fontSize}px`;
  ctx.textBaseline = 'alphabetic';
  ctx.textAlign = 'left';
  const m = ctx.measureText('@');
  const fontHeight = (m.actualBoundingBoxDescent || fontSize*0.8) + (m.actualBoundingBoxAscent || fontSize*0.8);
  const baselineRatio = fontHeight <= 0 ? 0.8 : (m.actualBoundingBoxAscent || fontSize*0.8) / fontHeight;

  for (let r = 0; r < grid.rows; r++) {
    const cellTop = r*cellH;
    const baseline = centerGlyphVertically
      ? cellTop + (cellH - fontHeight)/2 + (m.actualBoundingBoxAscent || fontSize*0.8)
      : cellTop + baselineRatio * cellH;
    for (let c = 0; c < grid.columns; c++) {
      const ch = grid.charAt(c, r);
      const cellLeft = c*cellW;
      if (ch === ' ' && !options.reverseColor) continue;
      const luma = grid.lumaAt(c, r);
      const useImageColor = options.keepImageColor && options.colorFillRate > luma/255;
      const charColor = useImageColor ? (grid.colorAt(c,r) | OPAQUE) : options.foregroundColor;
      const css = `rgb(${(charColor>>16)&255},${(charColor>>8)&255},${charColor&255})`;
      if (options.reverseColor) {
        ctx.fillStyle = css;
        ctx.fillRect(Math.floor(cellLeft), Math.floor(cellTop), Math.ceil(cellW)+1, Math.ceil(cellH)+1);
        ctx.fillStyle = `rgb(${(options.backgroundColor>>16)&255},${(options.backgroundColor>>8)&255},${options.backgroundColor&255})`;
      } else {
        ctx.fillStyle = css;
      }
      const tw = ctx.measureText(ch).width;
      const x = cellLeft + Math.max((cellW - tw)/2, 0);
      ctx.fillText(ch, x, baseline);
    }
  }
  return out;
}

/** 转换：返回 {canvas, grid, text, columns, rows, charCount}。 */
export function convert(sourceCanvas, options) {
  const fixed = clampOptions(options);
  const grid = buildGrid(sourceCanvas, fixed, false);
  const targetWidth = Math.max(grid.columns, Math.min(sourceCanvas.width, MAX_OUTPUT_WIDTH));
  const canvas = renderGridToCanvas(grid, fixed, targetWidth, targetWidth/grid.columns, false);
  const textGrid = buildGrid(sourceCanvas, fixed, true);
  return {
    canvas, grid, text: textGrid.toText(), columns: grid.columns, rows: grid.rows,
    charCount: grid.cellCount, textGrid
  };
}

// ---- 文字导入（文字 → 图片） ----
function normalizeLines(text) {
  const unified = text.replace(/\r\n/g, '\n').replace(/\r/g, '\n').replace(/\t/g, '    ');
  const lines = unified.split('\n');
  let start = 0, end = lines.length;
  while (start < end && lines[start].trim() === '') start++;
  while (end > start && lines[end-1].trim() === '') end--;
  return lines.slice(start, end);
}

export function parseAsciiText(text) {
  const decoded = decodeAnsi(text);
  let lines;
  if (decoded) {
    const trimmed = decoded.filter(l => l.text.trim() !== '');
    lines = trimmed.map(l => ({ text: l.text, colorAt: (c) => (l.colors && c < l.colors.length) ? l.colors[c] : 0 }));
  } else {
    lines = normalizeLines(text).map(t => ({ text: t, colorAt: () => 0 }));
  }
  if (!lines.length) throw new Error('文本里没有可用的字符');
  const columns = Math.max(...lines.map(l => l.text.length));
  if (columns <= 0) throw new Error('文本里没有可用的字符');
  const rows = lines.length;
  const cellCount = columns*rows;
  const charIndices = new Int32Array(cellCount), cellColors = new Int32Array(cellCount), cellLumas = new Int32Array(cellCount);
  for (let r = 0; r < rows; r++) {
    for (let c = 0; c < columns; c++) {
      const i = r*columns+c;
      const ch = c < lines[r].text.length ? lines[r].text[c] : ' ';
      const idx = tableIndexOf(ch);
      charIndices[i] = idx;
      const luma = clamp(Math.round(ASCII_CHARS_SAFE(idx)*255), 0, 255);
      cellLumas[i] = luma;
      const carried = lines[r].colorAt(c);
      cellColors[i] = carried !== 0 ? (carried & RGB_MASK) : (spectrumColor(luma) & RGB_MASK);
    }
  }
  return new AsciiArtGrid(columns, rows, charIndices, cellColors, cellLumas);
}
// 从 constants 动态取对应亮度（避免重复定义阈值表）
import { ASCII_LEVELS } from './constants.js';
function ASCII_CHARS_SAFE(idx) { return ASCII_LEVELS[idx] ?? 0; }

export function importText(text, options, outputWidth = DEFAULT_IMPORT_WIDTH) {
  const fixed = clampOptions(options);
  const grid = parseAsciiText(text);
  const width = clamp(outputWidth, MIN_IMPORT_WIDTH, MAX_OUTPUT_WIDTH);
  const rowHeight = width / grid.columns / fixed.textAspectRatio;
  const canvas = renderGridToCanvas(grid, fixed, width, rowHeight, true);
  return {
    canvas, grid, text: text.replace(/\r\n/g,'\n').replace(/\r/g,'\n'),
    columns: grid.columns, rows: grid.rows, charCount: grid.cellCount
  };
}
