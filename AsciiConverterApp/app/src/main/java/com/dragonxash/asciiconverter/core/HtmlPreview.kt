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

    /** 十六进制字符表，手动拼色比 String.format 快（大图要拼几十万位）。 */
    private val HEX = "0123456789ABCDEF"

    /**
     * @param grid 字符网格（图片源用 textGrid，文字导入源用解析出的 grid）。
     *   为 null 时退回纯文本 [text]，此时没有颜色、全部用 [foreground]。
     * @param text 没有网格时的纯文本兜底。
     * @param previewBackground 背景（纯黑/深黑/白/透明棋盘格）。
     * @param foreground 前景色（ARGB）。
     * @param aspectRatio 文本网格的行高比例（[AsciiArtOptions.textAspectRatio]）。
     * @param fontPx 理想字号（CSS px），由调用方按屏宽与列数算好。
     * @return 完整 HTML 文档字符串。
     */
    fun toHtml(
        grid: AsciiArtGrid?,
        text: String?,
        previewBackground: PreviewBackground,
        foreground: Int,
        aspectRatio: Float,
        fontPx: Int = MAX_FONT_PX
    ): String {
        val bg = previewBackground.cssBackground
        val fg = hex6(foreground)
        val idealFont = fontPx.coerceIn(MIN_FONT_PX, MAX_FONT_PX)
        val safeAspect = if (aspectRatio > 0f) aspectRatio else AsciiArtConverter.DEFAULT_TEXT_ASPECT_RATIO

        // 数据准备：网格编码成两条紧凑数组。每行字符 + 每字符 6 位 hex 颜色拼成的一行色串。
        // 网格颜色已被 RGB_MASK 抹掉 alpha（0 也可能是合法纯黑），直接取低 24 位即可。
        val lines = ArrayList<String>()
        val colors = ArrayList<String?>()
        var columns = 0
        when {
            grid != null -> {
                columns = grid.columns
                for (row in 0 until grid.rows) {
                    val end = trailingTrimEnd(grid, row)
                    val line = StringBuilder(end)
                    val tint = StringBuilder(end * 6)
                    for (column in 0 until end) {
                        line.append(grid.charAt(column, row))
                        appendHex6(tint, grid.colorAt(column, row))
                    }
                    lines.add(line.toString())
                    colors.add(tint.toString())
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
        // scale < 1 → 看全图；scale > 1（用户放大）→ 看细节。文本仍是 DOM，可选中。
        val domFont = idealFont.coerceAtLeast(SAFE_FONT_PX)
        val initialScale = if (idealFont < SAFE_FONT_PX) {
            idealFont.toFloat() / SAFE_FONT_PX
        } else {
            1f
        }

        val builder = StringBuilder(4096)
        builder.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
        builder.append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1.0,maximum-scale=10.0\">")
        builder.append("<style>")
        builder.append("*{box-sizing:border-box;}")
        builder.append("html,body{margin:0;padding:0;width:100%;height:100%;background:").append(bgOf(previewBackground))
        builder.append(";overflow:hidden;-webkit-text-size-adjust:100%;}")
        builder.append("#scroller{position:absolute;inset:0;overflow:auto;-webkit-overflow-scrolling:touch;}")
        // spacer 撑出完整滚动范围（JS 按 行数×行高×scale 设置），内容层绝对定位其上。
        builder.append("#spacer{position:relative;width:1px;height:1px;}")
        builder.append("#content{position:absolute;top:0;left:0;transform-origin:0 0;")
        builder.append("font-family:monospace,'Courier New',Consolas;color:").append(fg).append(";}")
        builder.append(".row{position:absolute;left:0;white-space:pre;word-break:normal;")
        builder.append("overflow-wrap:normal;font-size:").append(domFont).append("px;}")
        // 行高由 JS 按实测 cellW/aspect 逐行设置（见 makeRow），全角字符表也能对齐。
        // HUD：缩放按钮 + 实时字号/节点数，半透明不挡画面。
        builder.append("#hud{position:fixed;right:10px;top:10px;z-index:9;display:flex;")
        builder.append("align-items:center;gap:8px;background:rgba(0,0,0,.62);color:#fff;")
        builder.append("font:12px/1.4 sans-serif;padding:4px 10px;border-radius:16px;pointer-events:auto;}")
        builder.append("#hud button{width:26px;height:26px;border:0;border-radius:50%;")
        builder.append("background:#fff;color:#000;font-size:16px;line-height:26px;padding:0;cursor:pointer;}")
        builder.append("</style></head><body>")
        builder.append("<div id=\"scroller\"><div id=\"spacer\"><div id=\"content\"></div></div></div>")
        builder.append("<div id=\"hud\"><button id=\"zout\" type=\"button\">&#8722;</button>")
        builder.append("<span id=\"lbl\">&#8230;</span>")
        builder.append("<button id=\"zin\" type=\"button\">&#43;</button></div>")
        builder.append("<script>(function(){'use strict';")
        builder.append("var COLS=").append(columns).append(",ROWS=").append(lines.size)
        builder.append(",ASPECT=").append(safeAspect)
        builder.append(",DOMFONT=").append(domFont)
        builder.append(",S0=").append(formatFloat(initialScale)).append(";")
        // 测宽样本：全角字符表用全角空格+常见字，纯 ASCII 用 '0'。必须与网格里真实字符同宽。
        val sample = if (fullWidth) "\u3000\u4E2D\u56FD\u6587\u5B57\u96F7\u7535" else "0000000000"
        builder.append("var SAMPLE='").append(sample).append("';")
        builder.append("var OVER=").append(OVERSCAN_ROWS).append(";")
        builder.append("var LINES=")
        appendJsStringArray(builder, lines)
        builder.append(";var COLORS=")
        appendJsStringArray(builder, colors)
        builder.append(";")
        builder.append(VIEWER_JS)
        builder.append("})();</script></body></html>")
        return builder.toString()
    }

    /**
     * 虚拟滚动 + 分块渲染脚本。
     * - scroll 事件用 rAF 节流，IntersectionObserver 作为"内容进入视口"的补充钩子；
     * - 行节点按索引缓存，只在可见窗口内增删，节点数恒定在几十行级别；
     * - 行内连续同色字符合并成一个 span，进一步压低节点数。
     */
    private const val VIEWER_JS = """
var sc=document.getElementById('scroller');
var spacer=document.getElementById('spacer');
var content=document.getElementById('content');
var lbl=document.getElementById('lbl');
var scale=S0,cellW=1,rowH=1;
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
  var line=LINES[r]||'',tint=COLORS&&COLORS[r];
  if(!tint){el.textContent=line;return el;}
  var i=0,n=line.length;
  while(i<n){
    var hex=tint.substr(i*6,6);
    var j=i+1;
    while(j<n&&tint.substr(j*6,6)===hex)j++;
    var sp=document.createElement('span');
    sp.style.color='#'+hex;
    sp.textContent=line.substring(i,j);
    el.appendChild(sp);
    i=j;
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
window.addEventListener('resize',function(){layout();dropAll();syncWindow();});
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
window.releasePreviewData=function(){
  dropAll();LINES=null;COLORS=null;
};
measure();
// 首屏自适应：字号是按 0.6em 估的，全角字符表实际约 1em，内容会超出视口。
// 按实测 cellW/rowH 把初始 scale 压到能看全图（只压不放大，ASCII 时 scale 保持 1）。
var fitW=(sc.clientWidth-8)/(COLS*cellW);
var fitH=(sc.clientHeight-8)/(ROWS*rowH);
var fit=Math.min(fitW,fitH);
if(fit>0&&fit<scale)scale=fit;
layout();syncWindow();
if(window.IntersectionObserver){
  io=new IntersectionObserver(function(){syncWindow();},{root:sc,rootMargin:'200px'});
  io.observe(content);
}
"""

    /** 背景 CSS：直接复用 PreviewBackground 的 cssBackground（含棋盘格渐变）。 */
    private fun bgOf(background: PreviewBackground): String = background.cssBackground

    /** JS 数值：最多三位小数，去掉无意义的 .0。 */
    private fun formatFloat(value: Float): String {
        val rounded = (value * 1000f).toInt() / 1000f
        return if (rounded == rounded.toInt().toFloat()) {
            rounded.toInt().toString()
        } else {
            rounded.toString()
        }
    }

    /** 取 [row] 行去掉行尾空格后的长度，和 [AsciiArtGrid.toText] 一致。 */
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

    /** JS 单引号字符串数组；null 写成 null。转义 `< > & \ ' \n` 等，杜绝 </script> 注入。 */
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
                out.append('\'')
            }
        }
        out.append(']')
    }
}
