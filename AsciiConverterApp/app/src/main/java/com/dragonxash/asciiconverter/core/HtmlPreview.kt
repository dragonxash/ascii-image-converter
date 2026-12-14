package com.dragonxash.asciiconverter.core

/**
 * 把字符网格渲染成"虚拟滚动"的 HTML 文档，供 WebView 预览。
 *
 * 为什么回到 HTML 文本（而不是 Canvas）：
 * - Canvas 画出来的字符不是 DOM 文本，用户无法长按选中/复制；这是硬需求。
 * - 但 9 万字符若一次性 innerHTML 写入 <span>，会产生数万个节点，WebView 卡死。
 *
 * 解决：字符画是规则网格（每行等高、每列等宽），做**按行虚拟滚动**：
 * - 一个滚动容器 + 一个高度 = 全部行高的 spacer 撑出滚动条；
 * - 内容层只放"可见行 ± 缓冲行"，滚动时用 scroll（rAF 节流）+ IntersectionObserver
 *   增量地加载/卸载行，任一时刻 DOM 里的行数都很小（几十行），节点数远低于 2000。
 * - 每行是真实 DOM 文本（<span style="color">），可选中、可复制。
 *
 * 加载架构（1.6.11 之后的优化）：
 * - [shellHtml] 是**纯静态壳**（CSS + viewer JS），整个进程只 loadDataWithBaseURL 一次；
 * - [dataScript] 把网格编码成一行 JS 调用，用 evaluateJavascript 增量注入；
 * - [bgScript] 只改 body 背景，切背景不再重建文档、不再重编码数据。
 *
 * A - 颜色游程编码（RLE）：每行颜色串首字符是格式标记，
 *   '0' = raw（每字符 6 位 hex），'1' = RLE（每游程 6 位色 + 3 位 hex 计数）。
 *   连续同色合并成一条游程；计数超 4095 会拆成多条。若 RLE 不比 raw 短则回退 raw，
 *   确保最坏情况（逐字符异色）只比旧格式多 1 字节标记、绝不膨胀。
 *   JS 侧 makeRow 直接按游程建 span，省掉旧版逐字符 substr 比较。
 *
 * 比例约定：网格按 [AsciiArtOptions.textAspectRatio] 把行数压到原图的 aspect 倍
 * （默认 0.5），所以每格高度 = 字宽 / aspect。CSS 里用等宽字体 + line-height
 * 精确还原，总高/宽 = 原图 H/W。
 *
 * 缩放：字号被钳制在安全区间（避免 WebView 最小字号崩溃）；当理想字号小于
 * 安全下限时，保持安全字号 + transform:scale(<1) 整体压缩到能看全图——
 * 既不触发最小字号导致的布局错乱，又能看全；放大看细节则调 scale。
 *
 * 这是纯函数，不依赖任何 Android View。
 */
object HtmlPreview {

    /** 初始字号下限（CSS px）。 */
    const val MIN_FONT_PX = 1

    /** 初始字号上限（CSS px）。 */
    const val MAX_FONT_PX = 14

    /** DOM 里实际渲染字号的安全下限：低于它就用 transform:scale 压缩，而不是继续缩字号。 */
    private const val SAFE_FONT_PX = 9

    /** 上下各预渲染几行缓冲，滚动时不会露出白边。 */
    private const val OVERSCAN_ROWS = 6

    /** 一条游程的最大重复次数（3 位 hex 上限 4095）。 */
    private const val MAX_RUN = 4095

    /** 十六进制字符表，手动拼色比 String.format 快（大图要拼几十万位）。 */
    private val HEX = "0123456789ABCDEF"

    /** 静态壳只生成一次：CSS/DOM/JS 全都不随数据变化。 */
    private val SHELL_HTML: String by lazy { buildShell() }

    /** ------------------------------------------------------------------ */
    /** 静态壳                                                              */
    /** ------------------------------------------------------------------ */

    /** 返回只含结构与逻辑、不含任何网格数据的 HTML 壳。调用方可缓存，只 load 一次。 */
    fun shellHtml(): String = SHELL_HTML

    private fun buildShell(): String = buildString(2048) {
        append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
        append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1.0,maximum-scale=10.0\">")
        append("<style>")
        append("*{box-sizing:border-box;}")
        // 背景由 __setBg 注入，这里给个中性默认，避免壳加载瞬间闪白。
        append("html,body{margin:0;padding:0;width:100%;height:100%;background:#000;")
        append("overflow:hidden;-webkit-text-size-adjust:100%;}")
        append("#scroller{position:absolute;inset:0;overflow:auto;-webkit-overflow-scrolling:touch;}")
        // spacer 撑出完整滚动范围（JS 按 行数×行高×scale 设置），内容层绝对定位其上。
        append("#spacer{position:relative;width:1px;height:1px;}")
        append("#content{position:absolute;top:0;left:0;transform-origin:0 0;")
        append("font-family:monospace,'Courier New',Consolas;}")
        append(".row{position:absolute;left:0;white-space:pre;word-break:normal;")
        append("overflow-wrap:normal;}")
        // 行高由 JS 按实测 cellW/aspect 逐行设置（见 makeRow），全角字符表也能对齐。
        // 字号由 __setData 设到 #content（数据注入时才知道 domFont），.row/span 继承它；
        // 必须与测宽探针同一个字号，否则真实字宽≠cellW、整图变扁。
        // HUD：缩放按钮 + 实时字号/节点数，半透明不挡画面。
        append("#hud{position:fixed;right:10px;top:10px;z-index:9;display:flex;")
        append("align-items:center;gap:8px;background:rgba(0,0,0,.62);color:#fff;")
        append("font:12px/1.4 sans-serif;padding:4px 10px;border-radius:16px;pointer-events:auto;}")
        append("#hud button{width:26px;height:26px;border:0;border-radius:50%;")
        append("background:#fff;color:#000;font-size:16px;line-height:26px;padding:0;cursor:pointer;}")
        append("</style></head><body>")
        append("<div id=\"scroller\"><div id=\"spacer\"><div id=\"content\"></div></div></div>")
        append("<div id=\"hud\"><button id=\"zout\" type=\"button\">&#8722;</button>")
        append("<span id=\"lbl\">&#8230;</span>")
        append("<button id=\"zin\" type=\"button\">&#43;</button></div>")
        append("<script>").append(VIEWER_JS).append("</script></body></html>")
    }

    /** ------------------------------------------------------------------ */
    /** 数据注入脚本                                                        */
    /** ------------------------------------------------------------------ */

    /**
     * 生成一条 `window.__setData({...})` JS 调用，用 evaluateJavascript 注入到已加载的壳。
     * 数据编码成紧凑字符串（颜色走 [A] 的 RLE），整条脚本经 JNI 单次传入。
     *
     * @param grid 字符网格（图片源用 textGrid，文字导入源用解析出的 grid）。
     *   null 时退回纯文本 [text]，此时没有颜色、全部用 [foreground]。
     * @param text 没有网格时的纯文本兜底。
     * @param foreground 前景色（ARGB）。
     * @param aspectRatio 文本网格的行高比例（AsciiArtOptions.textAspectRatio）。
     * @param fontPx 理想字号（CSS px），由调用方按屏宽与列数算好。
     */
    fun dataScript(
        grid: AsciiArtGrid?,
        text: String?,
        foreground: Int,
        aspectRatio: Float,
        fontPx: Int
    ): String {
        val lines = ArrayList<String>()
        val colors = ArrayList<String?>()
        var columns = 0
        when {
            grid != null -> {
                columns = grid.columns
                for (row in 0 until grid.rows) {
                    val end = trailingTrimEnd(grid, row)
                    val line = StringBuilder(end)
                    for (column in 0 until end) line.append(grid.charAt(column, row))
                    lines.add(line.toString())
                    colors.add(encodeTint(grid, row, end))
                }
            }

            !text.isNullOrEmpty() -> {
                val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
                normalized.split('\n').forEach {
                    lines.add(it)
                    colors.add(null)
                    if (it.length > columns) columns = it.length
                }
            }
        }

        // 全角字符表（如内置中文 mod）：汉字是全角(≈1em)，而留白位用的是半角空格(≈0.6em)。
        // 两者混排时每行宽度随汉字数量浮动，网格会错位。统一把行内空格换成全角空格，
        // 让所有字符等宽；探针也用真实全角字符测宽，保证 cellW 与整图比例正确。
        // 纯 ASCII 字符表不含 > 0x7F 的字符，保持原样，行为不变。
        var fullWidth = false
        outer@ for (line in lines) {
            for (ch in line) if (ch.code > 0x7F) { fullWidth = true; break@outer }
        }
        if (fullWidth) {
            for (i in lines.indices) lines[i] = lines[i].replace(' ', '\u3000')
        }

        // 字号策略：DOM 里用安全字号渲染，理想字号小于安全值时用 scale 压缩。
        val idealFont = fontPx.coerceIn(MIN_FONT_PX, MAX_FONT_PX)
        val safeAspect = if (aspectRatio > 0f) aspectRatio else AsciiArtConverter.DEFAULT_TEXT_ASPECT_RATIO
        val domFont = idealFont.coerceAtLeast(SAFE_FONT_PX)
        val initialScale = if (idealFont < SAFE_FONT_PX) {
            idealFont.toFloat() / SAFE_FONT_PX
        } else 1f

        // 测宽样本：全角字符表用全角空格+常见字，纯 ASCII 用 '0'。必须与网格里真实字符同宽。
        val sample = if (fullWidth) "\u3000\u4E2D\u56FD\u6587\u5B57\u96F7\u7535" else "0000000000"
        val fg = hex6(foreground)

        val out = StringBuilder(4096)
        out.append("window.__setData({cols:").append(columns)
        out.append(",rows:").append(lines.size)
        out.append(",aspect:").append(formatFloat(safeAspect))
        out.append(",domFont:").append(domFont)
        out.append(",s0:").append(formatFloat(initialScale))
        out.append(",fg:'").append(fg).append('\'')
        out.append(",sample:'"); appendJsBody(out, sample); out.append('\'')
        out.append(",over:").append(OVERSCAN_ROWS)
        out.append(",lines:"); appendJsStringArray(out, lines)
        out.append(",colors:"); appendJsStringArray(out, colors)
        out.append("})")
        return out.toString()
    }

    /** 只改背景的注入脚本。切背景走这条，不碰行数据、不重建文档。 */
    fun bgScript(background: PreviewBackground): String = buildString(64) {
        append("window.__setBg('")
        appendJsBody(this, background.cssBackground)
        append("')")
    }

    /** 背景 CSS，供外层做去重比较。 */
    fun bgCss(background: PreviewBackground): String = background.cssBackground

    /** ------------------------------------------------------------------ */
    /** A - 颜色游程编码                                                     */
    /** ------------------------------------------------------------------ */

    /**
     * 把一行颜色编码成紧凑串：
     * - 首字符 '0'：raw，后续每字符 6 位 hex（旧格式）。
     * - 首字符 '1'：RLE，后续每游程 = 6 位 hex 颜色 + 3 位 hex 重复次数。
     * 连续同色合并一条游程；次数 > 4095 拆多条。RLE 不比 raw 短就回退 raw。
     * 网格颜色已被 RGB_MASK 抹掉 alpha（0 也可能是合法纯黑），直接取低 24 位。
     */
    private fun encodeTint(grid: AsciiArtGrid, row: Int, end: Int): String {
        val raw = StringBuilder(1 + end * 6).append('0')
        val rle = StringBuilder(4 + end)
        var runColor = -1
        var runLen = 0
        for (column in 0 until end) {
            val color = 0xFFFFFF and grid.colorAt(column, row)
            appendHex6(raw, color)
            if (color == runColor) {
                runLen++
            } else {
                if (runLen > 0) appendRun(rle, runColor, runLen)
                runColor = color
                runLen = 1
            }
        }
        if (runLen > 0) appendRun(rle, runColor, runLen)
        return if (rle.length + 1 < raw.length) {
            rle.insert(0, '1').toString()
        } else {
            raw.toString()
        }
    }

    /** 追加一条游程，次数超 [MAX_RUN] 拆成多条同色游程。 */
    private fun appendRun(out: StringBuilder, color: Int, len: Int) {
        var remaining = len
        while (remaining > 0) {
            val chunk = if (remaining > MAX_RUN) MAX_RUN else remaining
            appendHex6(out, color)
            out.append(HEX[(chunk shr 8) and 0xF])
            out.append(HEX[(chunk shr 4) and 0xF])
            out.append(HEX[chunk and 0xF])
            remaining -= chunk
        }
    }

    /** ------------------------------------------------------------------ */
    /** viewer JS：壳里只定义一次，数据经 __setData 注入                       */
    /** ------------------------------------------------------------------ */

    private const val VIEWER_JS = """
(function(){
'use strict';
var sc=document.getElementById('scroller');
var spacer=document.getElementById('spacer');
var content=document.getElementById('content');
var lbl=document.getElementById('lbl');
// 初始占位；真实值由 __setData 注入。
var COLS=1,ROWS=0,ASPECT=0.5,DOMFONT=9,SAMPLE='0000000000',OVER=6,S0=1;
var LINES=[],COLORS=null;
var scale=1,cellW=1,rowH=1;
var rendered={};
var io=null;
function measure(){
  var probe=document.createElement('span');
  probe.style.cssText='position:absolute;left:-9999px;top:0;visibility:hidden;white-space:pre;font-family:monospace,"Courier New",Consolas;font-size:'+DOMFONT+'px';
  probe.textContent=SAMPLE;
  document.body.appendChild(probe);
  cellW=probe.getBoundingClientRect().width/SAMPLE.length||DOMFONT*0.6;
  document.body.removeChild(probe);
  rowH=cellW/ASPECT;
}
function layout(){
  var w=COLS*cellW*scale,h=ROWS*rowH*scale;
  spacer.style.width=w+'px';
  spacer.style.height=h+'px';
  content.style.transform='scale('+scale+')';
  content.style.width=(COLS*cellW)+'px';
  content.style.height=(ROWS*rowH)+'px';
}
function makeRow(r){
  var el=document.createElement('div');
  el.className='row';
  el.style.top=(r*rowH)+'px';
  el.style.height=rowH+'px';
  el.style.lineHeight=rowH+'px';
  var line=LINES[r]||'',enc=COLORS&&COLORS[r];
  if(!enc){el.textContent=line;return el;}
  var mode=enc.charAt(0),s=enc.substring(1),i=0,p=0,n=line.length,hex,cnt;
  if(mode==='1'){
    // RLE：每游程 6 位色 + 3 位计数，已经是合并好的 span，直接建。
    while(p<n&&i+9<=s.length){
      hex=s.substr(i,6);cnt=parseInt(s.substr(i+6,3),16);i+=9;
      var sp=document.createElement('span');
      sp.style.color='#'+hex;
      sp.textContent=line.substr(p,cnt);
      el.appendChild(sp);p+=cnt;
    }
  }else{
    // raw：兼容 fallback，仍按字符合并同色（旧逻辑）。
    while(p<n&&i+6<=s.length){
      hex=s.substr(i,6);cnt=1;i+=6;
      while(i+6<=s.length&&s.substr(i,6)===hex){cnt++;i+=6;}
      var sp2=document.createElement('span');
      sp2.style.color='#'+hex;
      sp2.textContent=line.substr(p,cnt);
      el.appendChild(sp2);p+=cnt;
    }
  }
  return el;
}
function windowRange(){
  var top=sc.scrollTop/scale;
  var bottom=(sc.scrollTop+sc.clientHeight)/scale;
  var a=Math.max(0,Math.floor(top/rowH)-OVER);
  var b=Math.min(ROWS-1,Math.ceil(bottom/rowH)+OVER);
  return [a,b];
}
function dropAll(){
  for(var k in rendered){var e=rendered[k];if(e.parentNode)e.parentNode.removeChild(e);delete rendered[k];}
}
function syncWindow(){
  if(ROWS<=0)return;
  var range=windowRange(),a=range[0],b=range[1];
  var el,key,r;
  for(key in rendered){
    r=+key;
    if(r<a||r>b){el=rendered[key];if(el.parentNode)el.parentNode.removeChild(el);delete rendered[key];}
  }
  for(r=a;r<=b;r++){
    if(!rendered[r]){el=makeRow(r);rendered[r]=el;content.appendChild(el);}
  }
  var nodes=content.getElementsByTagName('*').length;
  lbl.textContent=(DOMFONT*scale).toFixed(1)+'px / '+nodes+'节点';
}
var scheduled=false;
function onScroll(){
  if(scheduled)return;
  scheduled=true;
  requestAnimationFrame(function(){scheduled=false;syncWindow();});
}
sc.addEventListener('scroll',onScroll,{passive:true});
window.addEventListener('resize',function(){if(ROWS<=0)return;layout();dropAll();syncWindow();});
function zoomBy(factor){
  var next=scale*factor;
  if(next<0.05)next=0.05;
  if(next>12)next=12;
  if(Math.abs(next-scale)<0.001)return;
  scale=next;
  layout();
  dropAll();
  syncWindow();
}
document.getElementById('zin').addEventListener('click',function(){zoomBy(1.5);});
document.getElementById('zout').addEventListener('click',function(){zoomBy(1/1.5);});
// ---- 注入接口：壳加载后由 native 调用 ----
window.__setBg=function(css){document.body.style.background=css;document.documentElement.style.background=css;};
window.__setData=function(d){
  COLS=d.cols;ROWS=d.rows;ASPECT=d.aspect;DOMFONT=d.domFont;SAMPLE=d.sample;
  OVER=d.over;S0=d.s0;LINES=d.lines||[];COLORS=d.colors||null;
  content.style.color=d.fg;
  // 关键：行文字的实际字号必须与测宽探针的 DOMFONT 一致，否则真实字宽≠cellW，整图变扁/错位。
  // 设到 #content 上，由 .row 和 span 继承，探针在 measure() 里也用同一个 DOMFONT。
  content.style.fontSize=d.domFont+'px';
  scale=d.s0;
  measure();
  // 首屏自适应：字号是按 0.6em 估的，全角字符表实际约 1em，内容会超出视口。
  // 按实测 cellW/rowH 把初始 scale 压到能看全图（只压不放大，ASCII 时 scale 保持 1）。
  var fitW=(sc.clientWidth-8)/(COLS*cellW);
  var fitH=(sc.clientHeight-8)/(ROWS*rowH);
  var fit=Math.min(fitW,fitH);
  if(fit>0&&fit<scale)scale=fit;
  dropAll();layout();syncWindow();
};
window.releasePreviewData=function(){dropAll();LINES=null;COLORS=null;ROWS=0;};
if(window.IntersectionObserver){
  io=new IntersectionObserver(function(){syncWindow();},{root:sc,rootMargin:'200px'});
  io.observe(content);
}
})();
"""

    /** ------------------------------------------------------------------ */
    /** 小工具                                                              */
    /** ------------------------------------------------------------------ */

    /** JS 数值：最多三位小数，去掉无意义的 .0。 */
    private fun formatFloat(value: Float): String {
        val rounded = (value * 1000f).toInt() / 1000f
        return if (rounded == rounded.toInt().toFloat()) {
            rounded.toInt().toString()
        } else {
            rounded.toString()
        }
    }

    /** 取 [row] 行去掉行尾空格后的长度，和 AsciiArtGrid.toText 一致。 */
    private fun trailingTrimEnd(grid: AsciiArtGrid, row: Int): Int {
        var end = grid.columns
        while (end > 0 && grid.charAt(end - 1, row) == ' ') {
            end--
        }
        return end
    }

    /** 追加 6 位十六进制颜色（RGB）。 */
    private fun appendHex6(out: StringBuilder, color: Int) {
        val value = 0xFFFFFF and color
        out.append(HEX[(value shr 20) and 0xF])
        out.append(HEX[(value shr 16) and 0xF])
        out.append(HEX[(value shr 12) and 0xF])
        out.append(HEX[(value shr 8) and 0xF])
        out.append(HEX[(value shr 4) and 0xF])
        out.append(HEX[value and 0xF])
    }

    private fun hex6(color: Int): String = buildString(6) { appendHex6(this, color) }

    /** JS 单引号字符串数组；null 写成 null。 */
    private fun appendJsStringArray(out: StringBuilder, values: List<String?>) {
        out.append('[')
        var first = true
        for (value in values) {
            if (!first) out.append(',')
            first = false
            if (value == null) {
                out.append("null")
            } else {
                out.append('\'')
                appendJsBody(out, value)
                out.append('\'')
            }
        }
        out.append(']')
    }

    /** 转义单引号字符串体：杜绝 </script> 注入与控制字符破坏 JS。 */
    private fun appendJsBody(out: StringBuilder, value: String) {
        for (ch in value) {
            when {
                ch == '\\' -> out.append("\\\\")
                ch == '\'' -> out.append("\\'")
                ch == '\n' -> out.append("\\n")
                ch == '\r' -> out.append("\\r")
                ch == '\t' -> out.append("\\t")
                ch.code < 0x20 -> {
                    val code = ch.code
                    out.append("\\u")
                    repeat(4 - code.toString(16).length) { out.append('0') }
                    out.append(code.toString(16))
                }
                ch == '<' -> out.append("\\u003C")
                ch == '>' -> out.append("\\u003E")
                ch == '&' -> out.append("\\u0026")
                ch == '\u2028' -> out.append("\\u2028")
                ch == '\u2029' -> out.append("\\u2029")
                else -> out.append(ch)
            }
        }
    }
}
