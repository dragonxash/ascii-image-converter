// 三语界面文案
const ZH = {
  styleSettings:'样式设置', presetStyle:'预设风格', presetHint:'（点选，长按改参数）',
  commonWidth:'常用宽度', widthHint:'（长按改预设值）', originalSize:'原始大小',
  charWidth:'字符宽度', colorFill:'原图彩色填充', clickHint:'点数字可以直接输入', aspect:'文本行高比例',
  blocksOnly:'只保留色块', blocksOnlyHint:'整格填原图颜色，不画字符。块大小用「字符宽度」调',
  pc98:'PC-98 画风', pc98Hint:'压到 16 色（4096 色板，每通道 4 bit）',
  ditherMethod:'中间色处理', ditherHint:'16 色画不出的颜色，用点阵组合糊出来。长按芯片可换算法',
  auto:'自动', palette:'调色板 →', reverseChar:'字符反转', reverseCharHint:'亮暗对调，适合浅色底',
  reverseColor:'颜色反转', reverseColorHint:'把字符形状从色块里抠出来',
  keepColor:'保留原图颜色', keepColorHint:'关闭即强制单色', monospace:'等宽字体', monospaceHint:'更像终端',
  textFormat:'文本着色', outputFormat:'图片输出格式', previewBg:'预览背景',
  imagePreview:'图片预览', textPreview:'文本预览', noImage:'还没有图片',
  dropHint:'拖入图片，或点「打开图片」开始', exportImage:'导出图片',
  openImage:'打开图片', importText:'导入文字 / ASP', dragImageHere:'拖入图片或点击选择',
  columns:'列', zoom:'放大倍数', saved:'已保存', exported:'已导出',
  close:'关闭', cancel:'取消', confirm:'确定', reset:'重置', longPressEdit:'长按编辑',
  ptLoading:'准备中…', ptFit:'适应窗口', ptTip:'Ctrl + 滚轮缩放 · 普通滚轮滚动 · 拖动可选中复制文字',
  ptLoaded:'行已加载', ptRendering:'渲染中'
};
const EN = {
  styleSettings:'Style Settings', presetStyle:'Preset Style', presetHint:'(click to select, long-press to edit)',
  commonWidth:'Quick Width', widthHint:'(long-press to edit)', originalSize:'Original Size',
  charWidth:'Character Width', colorFill:'Color Fill', clickHint:'Click the number to type a value', aspect:'Text Aspect Ratio',
  blocksOnly:'Blocks Only', blocksOnlyHint:'Fill each cell with its color, no characters',
  pc98:'PC-98 Style', pc98Hint:'Reduce to 16 colors (4096-color palette, 4 bit/channel)',
  ditherMethod:'Intermediate Colors', ditherHint:'Approximate colors 16 colors cannot show. Long-press a chip to switch algorithm',
  auto:'Auto', palette:'Palette →', reverseChar:'Invert Luminance', reverseCharHint:'Swap light/dark, for light backgrounds',
  reverseColor:'Invert Color', reverseColorHint:'Cut the glyph shape out of the block',
  keepColor:'Keep Image Color', keepColorHint:'Off forces monochrome', monospace:'Monospace', monospaceHint:'More terminal-like',
  textFormat:'Text Coloring', outputFormat:'Image Output Format', previewBg:'Preview Background',
  imagePreview:'Image Preview', textPreview:'Text Preview', noImage:'No image yet',
  dropHint:'Drop an image here, or click "Open Image"', exportImage:'Export Image',
  openImage:'Open Image', importText:'Import Text / ASP', dragImageHere:'Drop an image or click to select',
  columns:'cols', zoom:'Zoom', saved:'Saved', exported:'Exported',
  close:'Close', cancel:'Cancel', confirm:'OK', reset:'Reset', longPressEdit:'Long-press to edit',
  ptLoading:'Preparing…', ptFit:'Fit window', ptTip:'Ctrl + wheel to zoom · wheel to scroll · drag to select & copy',
  ptLoaded:'lines loaded', ptRendering:'Rendering'
};
const JA = {
  styleSettings:'スタイル設定', presetStyle:'プリセット', presetHint:'（タップで選択、長押しで編集）',
  commonWidth:'よく使う幅', widthHint:'（長押しで編集）', originalSize:'元のサイズ',
  charWidth:'文字幅', colorFill:'元画像の塗りつぶし', clickHint:'数字をタップして直接入力', aspect:'テキスト行高比',
  blocksOnly:'色ブロックのみ', blocksOnlyHint:'各セルを色で塗りつぶし、文字を描かない',
  pc98:'PC-98 風', pc98Hint:'16 色に圧縮（4096 色パレット、チャンネル 4bit）',
  ditherMethod:'中間色処理', ditherHint:'16 色で表現できない色をディザで再現。長押しでアルゴリズム切替',
  auto:'自動', palette:'パレット →', reverseChar:'明暗反転', reverseCharHint:'明るさを入れ替える、明るい背景向け',
  reverseColor:'色反転', reverseColorHint:'ブロックから文字形を切り抜く',
  keepColor:'元画像の色を保持', keepColorHint:'オフで単色', monospace:'等幅フォント', monospaceHint:'端末らしく',
  textFormat:'テキストの色', outputFormat:'画像出力形式', previewBg:'プレビュー背景',
  imagePreview:'画像プレビュー', textPreview:'テキストプレビュー', noImage:'画像がありません',
  dropHint:'画像をドロップ、または「画像を開く」をクリック', exportImage:'画像を書き出す',
  openImage:'画像を開く', importText:'テキスト / ASP を読み込む', dragImageHere:'画像をドロップまたはクリック',
  columns:'列', zoom:'ズーム', saved:'保存しました', exported:'書き出しました',
  close:'閉じる', cancel:'キャンセル', confirm:'OK', reset:'リセット', longPressEdit:'長押しで編集',
  ptLoading:'準備中…', ptFit:'ウィンドウに合わせる', ptTip:'Ctrl + ホイールで拡大縮小 · ホイールでスクロール · ドラッグで選択・コピー',
  ptLoaded:'行読み込み済み', ptRendering:'描画中'
};
const DICTS = { zh:ZH, en:EN, ja:JA };
let current='zh';
export function setLang(l){ current=DICTS[l]?l:'zh'; applyI18n(); }
export function getLang(){ return current; }
export function t(key){ return (DICTS[current]||ZH)[key] ?? ZH[key] ?? key; }
export function applyI18n(){
  document.querySelectorAll('[data-i18n]').forEach(el=>{
    const k=el.getAttribute('data-i18n');
    const v=t(k);
    if(v) el.textContent=v;
  });
}
