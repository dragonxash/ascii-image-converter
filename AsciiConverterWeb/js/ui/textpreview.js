// 高性能 HTML 文本预览
//  - 原图比例锁定：等宽字体 + 实测字符宽，line-height = 字符宽（正方形字符格）
//    网格用 aspect=1 的行数，于是 内容高/宽 = 图片高/宽 → 严格 1:1，无纵向拉伸
//  - 虚拟滚动：只建视口内的行（+ 上下缓冲），滚动/缩放时增量增删行节点；
//    sizer 撑开完整滚动范围，content 用 transform:scale 缩放，行按逻辑坐标绝对定位。
//    大图不再让几十万 span 常驻 DOM，首屏与滚动都只处理可见行。
//  - DOM 优化：同一行内连续同色字符合并进一个 <span>
//  - 纯 DOM 文本，可见部分可选中、可复制（不使用 Canvas）
//  - PC 滚轮缩放：Ctrl + 滚轮平滑缩放（transform + 缓动），普通滚轮保留滚动

const BASE_FONT_PX = 14;        // 基准字号（配合缩放实现极小字号压缩）
const PAD_X = 12, PAD_Y = 8;    // content 内边距（与 naturalW/H 计算一致）
const BUFFER_ROWS = 6;          // 视口上下各多渲染的行数，滚动时不露白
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
    this._scrollRAF = 0;

    // 虚拟滚动状态：全量行数据 + 已建 DOM 的行 map + 当前窗口
    this.lines = [];
    this.fallback = '#D0D0D0';
    this.rows = new Map();       // rowIndex -> HTMLElement
    this._start = -1;
    this._end = -1;

    this._bindWheel();
    this._bindScroll();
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
   * 启动一次渲染（只建视口内的行）
   * @param {Array}  lines   [{segments:[{text,color|null}]}, ...]
   * @param {Object} meta    {columns, aspect, fgCss}
   */
  render(lines, meta) {
    this.cancel();
    this.lines = lines;
    this.fallback = meta.fgCss || '#D0D0D0';
    const total = lines.length;
    const columns = Math.max(1, meta.columns || 1);

    // 正方形字符格：line-height = 字符宽。网格用 aspect=1 的行数，
    // 于是 内容高/宽 = 图片高/宽，纵向不拉伸。
    this.lineH = this.cellW;
    this.naturalW = Math.ceil(columns * this.cellW) + PAD_X * 2;
    this.naturalH = Math.ceil(total * this.lineH) + PAD_Y * 2;

    // 清空旧行，重置窗口
    this.content.innerHTML = '';
    this.rows.clear();
    this._start = -1;
    this._end = -1;
    this.content.style.fontSize = `${BASE_FONT_PX}px`;
    this.content.style.lineHeight = `${this.lineH}px`;
    this.content.style.width = `${this.naturalW}px`;
    this.content.style.padding = '0';
    this.scroll.scrollTop = 0;         // 换内容回到顶部（同步生效）
    this._applyZoom();                 // 更新 sizer 尺寸 + 缩放，并建首屏可见行
    this.progress.textContent = `${total.toLocaleString()} ${this.strings.loaded}`;
  }

  /**
   * 按当前滚动位置 / 缩放计算可见行区间，增量增删行节点。
   * content 被 transform:scale(zoom)，故视觉坐标 = 逻辑坐标 × zoom；
   * 反推：逻辑行号 = 视觉像素 / zoom / lineH。
   */
  _updateWindow() {
    const total = this.lines.length;
    if (!total) return;
    const z = this.zoom || 1;
    const top = this.scroll.scrollTop;
    const viewH = this.scroll.clientHeight || 1;
    // 可见行（减去 PAD_Y*zoom 的内边距偏移，buffer 覆盖取整误差）
    const first = Math.floor((top - PAD_Y * z) / (this.lineH * z)) - BUFFER_ROWS;
    const last  = Math.ceil((top + viewH - PAD_Y * z) / (this.lineH * z)) + BUFFER_ROWS;
    const start = Math.max(0, first);
    const end = Math.min(total, last);
    if (start === this._start && end === this._end) return; // 窗口没变，不碰 DOM

    // 移除离开窗口的行
    for (const [idx, el] of this.rows) {
      if (idx < start || idx >= end) {
        el.remove();
        this.rows.delete(idx);
      }
    }
    // 补进新进入窗口的行
    const frag = document.createDocumentFragment();
    for (let r = start; r < end; r++) {
      if (this.rows.has(r)) continue;
      const row = this._buildLine(this.lines[r], this.fallback);
      row.style.position = 'absolute';
      row.style.left = `${PAD_X}px`;
      row.style.top = `${PAD_Y + r * this.lineH}px`; // 逻辑坐标，scale 后对齐 sizer
      this.rows.set(r, row);
      frag.appendChild(row);
    }
    this.content.appendChild(frag);
    this._start = start;
    this._end = end;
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
    this.zoomTarget = this.zoom; // 取消进行中的缩放缓动，避免旧动画覆盖新内容
    if (this._zoomRAF) cancelAnimationFrame(this._zoomRAF);
    if (this._scrollRAF) cancelAnimationFrame(this._scrollRAF);
    this._zoomRAF = 0;
    this._scrollRAF = 0;
  }

  _bindScroll() {
    this.scroll.addEventListener('scroll', () => {
      if (this._scrollRAF) return; // rAF 节流：一帧最多更新一次窗口
      this._scrollRAF = requestAnimationFrame(() => {
        this._scrollRAF = 0;
        this._updateWindow();
      });
    }, { passive: true });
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
    if (!animate) {
      this.zoom = this.zoomTarget;
      this._applyZoom();
      return;
    }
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
    // 缩放会改变可见行区间（同样 scrollTop 下看到的行数变了），必须重算窗口
    this._updateWindow();
  }
}
