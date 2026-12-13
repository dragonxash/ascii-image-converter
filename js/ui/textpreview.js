// 高性能 HTML 文本预览
//  - 原图比例锁定：等宽字体 + 实测字符宽，line-height = 字符宽（正方形字符格）
//    等宽字符宽约为字号 0.6 → line-height ≈ 0.6em（用户要求的 0.6~0.7）
//    用 aspect=1 的字符网格：行数 = 列数 × (图高/图宽)，且每格宽=高=字符宽
//    内容高/内容宽 = (行数×字符宽)/(列数×字符宽) = 行/列 = 图高/图宽 → 严格 1:1，无纵向拉伸
//  - 分片异步渲染：requestAnimationFrame 按时间预算写入，主线程不卡死
//  - DOM 优化：同一行内连续同色字符合并进一个 <span>
//  - 纯 DOM 文本，可选中、可复制（不使用 Canvas）
//  - PC 滚轮缩放：Ctrl + 滚轮平滑缩放（transform + 缓动），普通滚轮保留滚动

const BASE_FONT_PX = 14;        // 基准字号（配合缩放实现极小字号压缩）
const FRAME_BUDGET_MS = 10;     // 每帧写入预算，留足时间维持主线程响应
const ZOOM_MIN = 0.2, ZOOM_MAX = 16;
const ZOOM_STEP = 1.12;         // 每次滚轮的缩放步长

export class TextPreview {
  constructor(scrollEl, sizerEl, contentEl, progressEl, labelEl, strings = {}) {
    this.scroll = scrollEl;
    this.sizer = sizerEl;
    this.content = contentEl;
    this.progress = progressEl;
    this.label = labelEl;
    this.strings = Object.assign({ rendering: '渲染中', loaded: '行已加载' }, strings);

    this.cellW = this._measureCellWidth(); // 基准字号下的实测字符宽
    this.lineH = this.cellW;               // 正方形字符格：行高 = 字符宽 ≈ 0.6em
    this.naturalW = 0;
    this.naturalH = 0;

    this.zoom = 1;
    this.zoomTarget = 1;
    this._zoomRAF = 0;
    this._renderRAF = 0;
    this._renderId = 0;

    this._bindWheel();
  }

  // 实测等宽字体字符宽度，避免凭经验猜测导致比例偏差
  _measureCellWidth() {
    const probe = document.createElement('span');
    probe.textContent = 'M'.repeat(100);
    probe.style.cssText = `position:absolute;visibility:hidden;white-space:pre;
      font-family:var(--mono);font-size:${BASE_FONT_PX}px;font-variant-ligatures:none`;
    document.body.appendChild(probe);
    const w = probe.getBoundingClientRect().width / 100;
    probe.remove();
    return (w > 0) ? w : BASE_FONT_PX * 0.6; // 兜底：等宽字宽约为字号 0.6
  }

  /**
   * 启动一次渲染
   * @param {Array}  lines   [{segments:[{text,color|null}]}, ...]
   * @param {Object} meta    {columns, aspect, fgCss}
   */
  render(lines, meta) {
    this.cancel();
    const myId = this._renderId;
    const total = lines.length;
    const columns = Math.max(1, meta.columns || 1);
    const fallback = meta.fgCss || '#D0D0D0';

    // 正方形字符格：line-height = 字符宽 ≈ 0.6em。网格用 aspect=1 的行数，
    // 于是 内容高/宽 = 图片高/宽，纵向不拉伸。
    this.lineH = this.cellW;
    this.naturalW = Math.ceil(columns * this.cellW) + 24;
    this.naturalH = Math.ceil(total * this.lineH) + 16;

    this.content.innerHTML = '';
    this.content.style.fontSize = `${BASE_FONT_PX}px`;
    this.content.style.lineHeight = `${this.lineH}px`;
    this.sizer.style.width = `${this.naturalW * this.zoom}px`;
    this.sizer.style.height = `${this.naturalH * this.zoom}px`;
    this.label.textContent = `${Math.round(this.zoom * 100)}%`;
    this.progress.textContent = `${this.strings.rendering} 0 / ${total}`;

    let pointer = 0;
    const pump = () => {
      if (myId !== this._renderId) return; // 已被新渲染取消
      const start = performance.now();
      const frag = document.createDocumentFragment();
      while (pointer < total) {
        frag.appendChild(this._buildLine(lines[pointer], fallback));
        pointer++;
        if (performance.now() - start >= FRAME_BUDGET_MS) break;
      }
      this.content.appendChild(frag);
      this.progress.textContent = `${this.strings.rendering} ${pointer} / ${total}`;
      if (pointer < total) this._renderRAF = requestAnimationFrame(pump);
      else this.progress.textContent = `${total.toLocaleString()} ${this.strings.loaded}`;
    };
    this._renderRAF = requestAnimationFrame(pump);
  }

  // 每行构建 DOM：同行内连续同色字符合并为一个 span
  _buildLine(segments, fallbackColor) {
    const row = document.createElement('div');
    row.className = 'pt-line';
    row.style.height = `${this.lineH}px`;
    row.style.lineHeight = `${this.lineH}px`;
    row.style.color = fallbackColor;
    for (const seg of segments) {
      if (!seg.text) continue;
      const span = document.createElement('span');
      span.textContent = seg.text;
      if (seg.color != null) span.style.color = seg.color;
      row.appendChild(span);
    }
    return row;
  }

  cancel() {
    this._renderId++;
    if (this._renderRAF) cancelAnimationFrame(this._renderRAF);
    if (this._zoomRAF) cancelAnimationFrame(this._zoomRAF);
    this._renderRAF = 0;
    this._zoomRAF = 0;
  }

  _bindWheel() {
    this.scroll.addEventListener('wheel', (e) => {
      if (!(e.ctrlKey || e.metaKey)) return; // 普通滚轮交给浏览器滚动
      e.preventDefault();
      this.setZoom(this.zoomTarget * (e.deltaY < 0 ? ZOOM_STEP : 1 / ZOOM_STEP), true);
    }, { passive: false });
  }

  setZoom(value, animate = false) {
    this.zoomTarget = Math.min(ZOOM_MAX, Math.max(ZOOM_MIN, value));
    if (!animate) { this.zoom = this.zoomTarget; this._applyZoom(); return; }
    if (this._zoomRAF) cancelAnimationFrame(this._zoomRAF);
    const tick = () => {
      // 缓动：每帧向目标靠近 28%，连续平滑无跳变
      this.zoom += (this.zoomTarget - this.zoom) * 0.28;
      if (Math.abs(this.zoomTarget - this.zoom) < 0.001) this.zoom = this.zoomTarget;
      this._applyZoom();
      if (this.zoom !== this.zoomTarget) this._zoomRAF = requestAnimationFrame(tick);
      else this._zoomRAF = 0;
    };
    this._zoomRAF = requestAnimationFrame(tick);
  }

  getZoom() { return this.zoomTarget; }

  fit() {
    if (!this.naturalW || !this.naturalH) return;
    const z = Math.min(
      (this.scroll.clientWidth - 24) / this.naturalW,
      (this.scroll.clientHeight - 24) / this.naturalH,
      ZOOM_MAX
    );
    this.setZoom(Math.max(ZOOM_MIN, z), true);
  }

  _applyZoom() {
    this.content.style.transform = `scale(${this.zoom})`;
    this.sizer.style.width = `${this.naturalW * this.zoom}px`;
    this.sizer.style.height = `${this.naturalH * this.zoom}px`;
    this.label.textContent = `${Math.round(this.zoom * 100)}%`;
  }
}
