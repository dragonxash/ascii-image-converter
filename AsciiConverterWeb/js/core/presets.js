// 视觉预设 — 与 Kotlin Preset.kt 逐值对齐
import { parseColor, DEFAULT_TEXT_ASPECT_RATIO, OPAQUE } from './constants.js';

export const WHITE = OPAQUE | 0xFFFFFF;
export const BLACK = OPAQUE | 0;

export const PRESETS = {
  Terminal:   { label: '终端',   charLineWidth: 120, reverseChar: false, reverseColor: false, colorFillRate: 0.0,  foregroundColor: parseColor('#4CE38B'), backgroundColor: parseColor('#0B1017'), keepImageColor: false, useMonospaceFont: true,  blocksOnly: false, pc98Palette: false, dither: 'Bayer2' },
  Newspaper:  { label: '报纸',   charLineWidth: 170, reverseChar: true,  reverseColor: false, colorFillRate: 0.0,  foregroundColor: parseColor('#1B1B1B'), backgroundColor: parseColor('#F2EDE3'), keepImageColor: false, useMonospaceFont: false, blocksOnly: false, pc98Palette: false, dither: 'Bayer2' },
  FullColor:  { label: '全彩色块', charLineWidth: 320, reverseChar: false, reverseColor: false, colorFillRate: 1.0, foregroundColor: WHITE, backgroundColor: BLACK, keepImageColor: true, useMonospaceFont: true, blocksOnly: true, pc98Palette: false, dither: 'None' },
  Minimal:    { label: '极简',   charLineWidth: 64,  reverseChar: false, reverseColor: false, colorFillRate: 0.0,  foregroundColor: parseColor('#E6EDF3'), backgroundColor: BLACK, keepImageColor: false, useMonospaceFont: true, blocksOnly: false, pc98Palette: false, dither: 'Bayer2' },
  DeepSea:    { label: '深海',   charLineWidth: 150, reverseChar: false, reverseColor: false, colorFillRate: 0.0,  foregroundColor: parseColor('#35C9E8'), backgroundColor: parseColor('#06131F'), keepImageColor: false, useMonospaceFont: true, blocksOnly: false, pc98Palette: false, dither: 'Bayer2' },
  Pc98:       { label: 'PC-98',  charLineWidth: 320, reverseChar: false, reverseColor: false, colorFillRate: 1.0, foregroundColor: WHITE, backgroundColor: BLACK, keepImageColor: true, useMonospaceFont: true, blocksOnly: true, pc98Palette: true, dither: 'Bayer2' },
  Colorful:   { label: '彩色',   charLineWidth: 140, reverseChar: false, reverseColor: false, colorFillRate: 0.65, foregroundColor: WHITE, backgroundColor: BLACK, keepImageColor: true, useMonospaceFont: true, blocksOnly: false, pc98Palette: false, dither: 'Bayer2' }
};
export const PRESET_NAMES = Object.keys(PRESETS);

/** 默认选项。 */
export function defaultOptions() {
  return {
    charLineWidth: 128,
    reverseChar: false,
    reverseColor: false,
    colorFillRate: 0.0,
    foregroundColor: WHITE,
    backgroundColor: BLACK,
    keepImageColor: true,
    useMonospaceFont: true,
    blocksOnly: false,
    pc98Palette: false,
    dither: 'Bayer2',
    customPalette: null,
    textAspectRatio: DEFAULT_TEXT_ASPECT_RATIO
  };
}

/** 把预设套到当前选项上（不改 customPalette）。 */
export function applyPreset(options, name) {
  const p = PRESETS[name];
  if (!p) return options;
  return {
    ...options,
    charLineWidth: p.charLineWidth,
    reverseChar: p.reverseChar,
    reverseColor: p.reverseColor,
    colorFillRate: p.colorFillRate,
    foregroundColor: p.foregroundColor,
    backgroundColor: p.backgroundColor,
    keepImageColor: p.keepImageColor,
    useMonospaceFont: p.useMonospaceFont,
    blocksOnly: p.blocksOnly,
    pc98Palette: p.pc98Palette,
    dither: p.dither
  };
}

/** 检测当前选项对应哪个预设；都不匹配返回 'Custom'。 */
export function detectPreset(options) {
  for (const name of PRESET_NAMES) {
    const p = PRESETS[name];
    if (options.charLineWidth === p.charLineWidth &&
        options.reverseChar === p.reverseChar &&
        options.reverseColor === p.reverseColor &&
        Math.abs(options.colorFillRate - p.colorFillRate) < 1e-6 &&
        options.foregroundColor === p.foregroundColor &&
        options.backgroundColor === p.backgroundColor &&
        options.keepImageColor === p.keepImageColor &&
        options.useMonospaceFont === p.useMonospaceFont &&
        options.pc98Palette === p.pc98Palette &&
        options.dither === p.dither) return name;
  }
  return 'Custom';
}

export function recommendedBackground(preset) {
  return preset === 'Newspaper' ? 'White' : 'PureBlack';
}
