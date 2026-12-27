package com.dragonxash.asciiconverter.core

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.ContextCompat
import com.dragonxash.asciiconverter.R
import java.io.File
import java.util.Locale
import org.json.JSONArray

/**
 * 内嵌 Decimen Optical Transfer v0.5.3 的独立发送/接收页面（AGPL-3.0-or-later）。
 *
 * 关键设计：
 * - 用 `https://appassets.androidplatform.net/assets/decimen/` 这一 WebView 虚拟源
 *   提供 assets 里的页面。必须是 https 源，否则 receiver 的 getUserMedia 拿不到相机；
 *   同时不依赖任何网络，请求全部由 [shouldInterceptRequest] 本地应答。
 * - 只放行本虚拟源的导航，杜绝页面外跳，保证传输全程离线。
 * - 接收端原页面完成后只渲染 `<a download href="blob:...">` 保存链接（文本分支甚至
 *   只显示正文和复制按钮），不会自动导出；而方块模式隐藏了这些外围 UI。因此注入
 *   MutationObserver：一旦发现接收完成，自动触发锚点 click 或把文本交给原生桥。
 *   Android WebView 对 blob 下载不可靠，锚点 click 钩子把 blob 读成 base64 交给原生
 *   [Bridge.saveFile] 写入 Downloads/AsciiConverter，并回调给主界面自动导入。
 * - 发送端 `#cfg-file` 的 change 事件会立即启动喷泉码流，因此「发送当前结果」可以把
 *   当前结果作为 File 注入该 input，无需用户再手动去文件管理器里找。
 */
class DecimenTransfer(
    private val activity: Activity,
    private val requestCamera: () -> Unit,
    private val chooseFile: () -> Unit,
    private val onFileSaved: (Uri, String, String) -> Unit,
    private val onNotice: (String) -> Unit,
    private val onError: (Throwable) -> Unit,
    private val allowAnyFiles: () -> Boolean,
    private val onCameras: (List<Pair<String, String>>) -> Unit,
    private val onTextReceived: (String) -> Unit = {}
) {
    enum class Mode { Send, Receive }

    companion object {
        private const val HOST = "appassets.androidplatform.net"
        private const val ASSET_BASE = "https://$HOST/assets/decimen/"
        private const val BRIDGE_NAME = "AndroidDecimen"
        private const val CHUNK_CHARS = 60_000

        /** 页面就绪后确认关键控件存在；收文件页再自动点一次 Start camera。 */
        private val CHECK_SEND_JS = """
            (function () {
              if (!document.getElementById('cfg-file')) {
                window.AndroidDecimen.fail('发送页未正确加载');
                return;
              }
              window.__dmSlim();
            })();
        """.trimIndent()
        private val CHECK_RECEIVE_JS = """
            (function () {
              var b = document.getElementById('start');
              if (!b) {
                window.AndroidDecimen.fail('接收页未正确加载');
                return;
              }
              window.__dmSlim();
              // 捕获帧率从 60 降到 30：减少相机降级与发热，连续对焦更稳。
              var fps = document.getElementById('cfg-capfps');
              if (fps) fps.value = '30';
              // 捕获宽度 1280 → 1920：二维码在取景框里更清晰，识别更快。
              var w = document.getElementById('cfg-width');
              if (w) w.value = '1920';
              if (!b.disabled) b.click();
              // 摄像头就绪后主动申请连续对焦：不依赖页面对 getCapabilities() 的上报，
              // Android WebView 常不上报 focusMode，导致页面自带逻辑跳过对焦设置。
              var tries = 0;
              var timer = setInterval(function () {
                var v = document.getElementById('video');
                var track = v && v.srcObject && v.srcObject.getVideoTracks
                  ? v.srcObject.getVideoTracks()[0] : null;
                if (track) {
                  clearInterval(timer);
                  var caps = track.getCapabilities ? track.getCapabilities() : {};
                  var st = track.getSettings ? track.getSettings() : {};
                  window.AndroidDecimen.log('FOCUS caps.focusMode=' + JSON.stringify(caps.focusMode)
                    + ' caps.torch=' + caps.torch
                    + ' settings.focusMode=' + st.focusMode
                    + ' res=' + st.width + 'x' + st.height + '@' + st.frameRate);
                  try { track.applyConstraints({ advanced: [{ focusMode: 'continuous' }] }); } catch (e) {}
                  try { track.applyConstraints({ focusMode: 'continuous' }); } catch (e) {}
                  // 枚举摄像头，回传给原生「切换摄像头」下拉。
                  if (navigator.mediaDevices && navigator.mediaDevices.enumerateDevices) {
                    navigator.mediaDevices.enumerateDevices().then(function (devs) {
                      var cams = devs.filter(function (d) { return d.kind === 'videoinput'; })
                        .map(function (d, i) {
                          return { id: d.deviceId, label: d.label || ('Camera ' + (i + 1)) };
                        });
                      window.AndroidDecimen.cameras(JSON.stringify(cams));
                    }).catch(function () {});
                  }
                }
                if (++tries > 40) clearInterval(timer);
              }, 250);
            })();
        """.trimIndent()

        /**
         * 精简页面：只留方块里的二维码 / 摄像头，隐藏官网的页头、说明、设置、语言栏。
         * 作为独立 App 的内嵌视图，这些外围 UI 既占地方又容易让人误以为"没反应"。
         */
        private val SLIM_JS = """
            (function () {
              var style = document.createElement('style');
              style.textContent =
                'html,body{margin:0!important;padding:0!important;gap:0!important;' +
                'align-items:stretch!important;background:#0b1016;overflow:hidden!important}' +
                '.site-header,.site-footer,.footer-links,.tool-intro,#mode-picker,' +
                '#pane-snippet,#pane-demo,#footer-hint,#specs,details.settings,' +
                '#export-panel,#share-dialog,.receiver-heading,#stats,#diagnostics,' +
                '#result,.note-composer,.note-actions,.transfer-hud{display:none!important}' +
                'main.send-shell,main.receiver-shell{padding:0!important;margin:0!important;' +
                'width:100%!important;max-width:100%!important;align-items:stretch!important}' +
                '.stage,.preview-zone{width:100%!important;height:100%!important;' +
                'padding:0!important;margin:0!important;border-radius:0!important;' +
                'display:flex!important;align-items:center;justify-content:center}' +
                '#stage{background:#fff!important}' +
                // canvas 尺寸由页面按 cfg-size 计算并写成内联 px；这里只做溢出兜底，
                // 不能用 !important 的 width:auto 覆盖，否则「显示尺寸」设置会失效。
                '#qr{max-width:100%;max-height:100%}';
              document.head.appendChild(style);
              window.__dmSlim = function () {
                document.body.style.margin = '0';
                document.body.style.padding = '0';
                document.body.style.background = '#0b1016';
              };
            })();
        """.trimIndent()

        /** 接收完成后自动导出：拦截 blob: 下载改走原生保存桥，文本直接交给原生桥。 */
        private val BRIDGE_JS = """
            (function () {
              if (window.__decimenBridgeInstalled) return;
              window.__decimenBridgeInstalled = true;
              var orig = HTMLAnchorElement.prototype.click;
              HTMLAnchorElement.prototype.click = function () {
                if (this.download && this.href && this.href.indexOf('blob:') === 0) {
                  var name = this.download;
                  var mime = this.type || 'application/octet-stream';
                  fetch(this.href).then(function (r) { return r.blob(); }).then(function (blob) {
                    var reader = new FileReader();
                    reader.onload = function () {
                      var s = String(reader.result);
                      window.AndroidDecimen.saveFile(name, blob.type || mime, s.slice(s.indexOf(',') + 1));
                    };
                    reader.onerror = function () { window.AndroidDecimen.fail('读取收到的数据失败'); };
                    reader.readAsDataURL(blob);
                  }).catch(function (e) { window.AndroidDecimen.fail(String(e)); });
                  return;
                }
                return orig.apply(this, arguments);
              };
              var exported = false;
              function exportResult() {
                if (exported) return;
                var root = document.getElementById('result');
                if (!root) return;
                var link = root.querySelector('a.download[href^="blob:"]');
                if (link) { exported = true; link.click(); return; }
                if (root.querySelector('.done') && !root.querySelector('.failed')) {
                  var note = root.querySelector('.received-note');
                  if (note) {
                    exported = true;
                    window.AndroidDecimen.receiveText(note.textContent || '');
                  }
                }
              }
              function boot() {
                var root = document.getElementById('result');
                if (!root) return;
                new MutationObserver(exportResult)
                  .observe(root, { childList: true, subtree: true, characterData: true });
                exportResult();
              }
              if (document.readyState === 'loading') {
                document.addEventListener('DOMContentLoaded', boot);
              } else {
                boot();
              }
            })();
        """.trimIndent()
    }

    private var pendingPermission: PermissionRequest? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var currentMode = Mode.Send
    private var webView: WebView? = null
    /** 用户主动点「导出动画」时置位：放行 zip 导出并避免把导出文件当接收结果导入。 */
    @Volatile private var exporting = false

    fun attach(view: WebView) {
        webView = view
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_NO_CACHE
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
        view.addJavascriptInterface(Bridge(), BRIDGE_NAME)

        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                val url = request.url.toString()
                if (!url.startsWith(ASSET_BASE)) return null
                val path = url.removePrefix(ASSET_BASE).substringBefore('?')
                if (path.isEmpty() || path.contains("..") || path.contains('/')) return null
                return runCatching {
                    val mime = when (path.substringAfterLast('.', "").lowercase(Locale.US)) {
                        "html" -> "text/html"
                        "txt" -> "text/plain"
                        else -> "application/octet-stream"
                    }
                    WebResourceResponse(mime, "UTF-8", activity.assets.open("decimen/$path"))
                }.onFailure(onError).getOrNull()
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val uri = request.url
                val scheme = uri.scheme?.lowercase(Locale.US)
                return !(scheme == "blob" || scheme == "data" || uri.host == HOST)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                view.evaluateJavascript(BRIDGE_JS, null)
                view.evaluateJavascript(SLIM_JS, null)
                if (currentMode == Mode.Send) {
                    // 先写入保存的发送设置，再确认页面就绪；顺序不能反，否则首帧用的是默认值。
                    view.evaluateJavascript(sendSettingsJs(), null)
                    view.evaluateJavascript(exportSettingsJs(), null)
                    view.evaluateJavascript(CHECK_SEND_JS, null)
                } else {
                    view.evaluateJavascript(CHECK_RECEIVE_JS, null)
                }
                view.evaluateJavascript(anyFilesJs(allowAnyFiles()), null)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    activity.runOnUiThread {
                        onError(IllegalStateException("页面加载失败：${error.description}"))
                    }
                }
            }
        }

        view.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                val wantsCamera = request.resources?.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE) == true
                if (!wantsCamera) {
                    request.deny()
                    return
                }
                if (ContextCompat.checkSelfPermission(
                        activity, Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                } else {
                    pendingPermission = request
                    requestCamera()
                }
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                if (pendingPermission === request) pendingPermission = null
            }

            override fun onShowFileChooser(
                view: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                if (!allowAnyFiles()) {
                    filePathCallback?.onReceiveValue(null)
                    activity.runOnUiThread {
                        onNotice(activity.getString(R.string.qr_any_files_switch_off))
                    }
                    return true
                }
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback
                chooseFile()
                return true
            }
        }

        loadMode(Mode.Send)
    }

    fun loadMode(mode: Mode) {
        currentMode = mode
        exporting = false
        val view = webView ?: return
        val asset = if (mode == Mode.Send) "sender.html" else "receiver.html"
        val thread = Thread {
            val content = runCatching {
                activity.assets.open("decimen/$asset").bufferedReader().use { it.readText() }
            }
            activity.runOnUiThread {
                content.onSuccess { html ->
                    // standalone 页面零外部资源，直接注入完整 HTML 即可。baseUrl 只提供
                    // https 安全上下文（接收端相机必需），不依赖主文档请求拦截。
                    // loadDataWithBaseURL 与 loadData 不同：数据不需要 URL/base64 编码，
                    // 直接传原始 HTML。实测 Android 16 WebView 传 "base64" 会把码文本当正文渲染。
                    view.loadDataWithBaseURL(ASSET_BASE, html, "text/html", "UTF-8", null)
                }.onFailure(onError)
            }
        }
        thread.isDaemon = true
        thread.start()
    }

    /** 开关切换时即时刷新页面：关掉则隐藏文件选择器，只留「发送当前结果」。 */
    fun applyAnyFilesUi() {
        webView?.evaluateJavascript(anyFilesJs(allowAnyFiles()), null)
    }

    private fun anyFilesJs(allow: Boolean): String {
        val pos = if (allow) "static" else "fixed"
        val left = if (allow) "auto" else "-9999px"
        return """
        (function () {
          var pane = document.getElementById('pane-file');
          if (pane) {
            pane.style.display = 'block';
            pane.style.position = '$pos';
            pane.style.left = '$left';
            pane.style.top = '0';
          }
          var input = document.getElementById('cfg-file');
          if (input) { input.hidden = false; input.disabled = false; }
        })();
        """.trimIndent()
    }

    fun onCameraPermissionResult(granted: Boolean) {
        val request = pendingPermission ?: return
        pendingPermission = null
        if (granted) {
            request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
        } else {
            request.deny()
        }
    }

    fun onFileChosen(uri: Uri?) {
        val callback = fileCallback ?: return
        fileCallback = null
        callback.onReceiveValue(if (uri == null) null else arrayOf(uri))
    }

    /**
     * 把当前转换结果直接构造为 File 注入发送页的 `#cfg-file`，触发 change 让喷泉码流启动。
     * Android WebView 不接受 JS 触发文件选择器（必须有用户手势），所以走 DataTransfer 通道。
     */
    fun sendCurrentFile(file: File, mime: String) {
        if (currentMode != Mode.Send) return
        activity.runOnUiThread { onNotice(activity.getString(R.string.qr_encoding)) }
        val bytes = file.readBytes()
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val view = webView ?: return
        view.evaluateJavascript(
            "window.__dmName=${jsString(file.name)};window.__dmType=${jsString(mime)};window.__dmB64='';",
            null
        )
        for (i in b64.indices step CHUNK_CHARS) {
            val part = b64.substring(i, minOf(i + CHUNK_CHARS, b64.length))
            view.evaluateJavascript("window.__dmB64+='$part';", null)
        }
        view.evaluateJavascript(
            """
            (function () {
              try {
                var bin = atob(window.__dmB64), arr = new Uint8Array(bin.length);
                for (var i = 0; i < bin.length; i++) arr[i] = bin.charCodeAt(i);
                window.__dmB64 = '';
                var f = new File([arr], window.__dmName, { type: window.__dmType });
                var dt = new DataTransfer(); dt.items.add(f);
                var el = document.getElementById('cfg-file');
                el.files = dt.files;
                el.dispatchEvent(new Event('change', { bubbles: true }));
              } catch (e) {
                window.AndroidDecimen.fail(String(e));
              }
            })();
            """.trimIndent(),
            null
        )
    }

    /**
     * 把 AppPrefs 里保存的发送设置写入 decimen 页的控件，并派发 change 触发重算。
     * 页面脚本用 cfg-fps/bytes/ecc/grid/size 的 change 事件回调 Yr() 重算喷泉码流。
     */
    private fun sendSettingsJs(): String {
        val s = AppPrefs.decimenSendSettings(activity)
        return """
            (function () {
              function set(id, val) {
                var el = document.getElementById(id);
                if (!el || String(el.value) === String(val)) return;
                el.value = String(val);
                el.dispatchEvent(new Event('change', { bubbles: true }));
              }
              set('cfg-fps', ${s.fps});
              set('cfg-bytes', ${s.bytes});
              set('cfg-ecc', ${s.ecc.toJsLiteral()});
              set('cfg-grid', ${s.grid});
              set('cfg-size', ${s.size});
            })();
        """.trimIndent()
    }

    /** 用户在面板里改了设置后即时应用到已加载的发送页。 */
    fun applySendSettings() {
        if (currentMode != Mode.Send) return
        webView?.evaluateJavascript(sendSettingsJs(), null)
    }

    /** 导出动画设置：对齐 decimen 页的 cfg-export-format/fps/scale/cycles。 */
    private fun exportSettingsJs(): String {
        val s = AppPrefs.decimenExportSettings(activity)
        return """
            (function () {
              function set(id, val) {
                var el = document.getElementById(id);
                if (!el || String(el.value) === String(val)) return;
                el.value = String(val);
                el.dispatchEvent(new Event('change', { bubbles: true }));
              }
              set('cfg-export-format', ${s.format.toJsLiteral()});
              set('cfg-export-fps', ${s.fps});
              set('cfg-export-scale', ${s.scale});
              set('cfg-export-cycles', ${s.cycles});
            })();
        """.trimIndent()
    }

    fun applyExportSettings() {
        if (currentMode != Mode.Send) return
        webView?.evaluateJavascript(exportSettingsJs(), null)
    }

    /** 触发发送页的导出动画；导出结果由 blob 下载钩子交给原生保存。 */
    fun startExport() {
        if (currentMode != Mode.Send) return
        val view = webView ?: return
        view.evaluateJavascript(
            """
            (function () {
              var panel = document.getElementById('export-panel');
              var btn = document.getElementById('export-start');
              if (!panel || !btn) { window.AndroidDecimen.notice('not_ready'); return; }
              if (panel.hidden) { window.AndroidDecimen.notice('need_file'); return; }
              ${exportSettingsJs()}
              if (btn.disabled) { window.AndroidDecimen.notice('limit'); return; }
              window.AndroidDecimen.markExporting();
              window.AndroidDecimen.notice('start');
              var label = btn.textContent, tries = 0;
              var timer = setInterval(function () {
                if (btn.textContent !== label || ++tries > 600) {
                  clearInterval(timer);
                  if (btn.textContent === label) {
                    // 等 blob 落盘的回调先到，避免误报失败
                    setTimeout(function () { window.AndroidDecimen.exportFinished(); }, 1500);
                  }
                }
              }, 500);
              btn.click();
            })();
            """.trimIndent(),
            null
        )
    }

    /** 切换接收端摄像头：写入 cfg-camera（页面变量 k）并派发 change 触发 BB() 重启相机。 */
    fun switchCamera(deviceId: String) {
        if (currentMode != Mode.Receive) return
        val view = webView ?: return
        view.evaluateJavascript(
            "(function(){" +
                "var k=document.getElementById('cfg-camera');" +
                "if(!k)return;" +
                "k.value=" + deviceId.toJsLiteral() + ";" +
                "k.dispatchEvent(new Event('change',{bubbles:true}));" +
                "})();",
            null
        )
    }

    private fun String.toJsLiteral(): String =
        "'" + replace("\\", "\\\\").replace("'", "\\'") + "'"

    private fun jsString(s: String): String = s.toJsLiteral()

    fun destroy() {
        pendingPermission?.deny()
        pendingPermission = null
        fileCallback?.onReceiveValue(null)
        fileCallback = null
        webView?.removeJavascriptInterface(BRIDGE_NAME)
        webView?.destroy()
        webView = null
    }

    private inner class Bridge {
        @JavascriptInterface
        fun saveFile(name: String, mime: String, base64: String) {
            try {
                val safeMime = mime.ifEmpty { "application/octet-stream" }
                val isExport = exporting
                exporting = false
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                val safeName = File(name.substringAfterLast('/')).name
                    .replace(Regex("[^\\w.\\-\\u4e00-\\u9fff ]"), "_")
                    .ifEmpty { "decimen-received.bin" }
                val thread = Thread {
                    runCatching { saveToDownloads(safeName, safeMime, bytes) }
                        .onSuccess { uri ->
                            activity.runOnUiThread {
                                if (isExport) {
                                    onNotice(activity.getString(R.string.qr_export_saved, safeName))
                                } else {
                                    onFileSaved(uri, safeName, safeMime)
                                }
                            }
                        }
                        .onFailure { e -> activity.runOnUiThread { onError(e) } }
                }
                thread.isDaemon = true
                thread.start()
            } catch (e: Throwable) {
                exporting = false
                activity.runOnUiThread { onError(e) }
            }
        }

        /** 接收端把纯文本结果直接交给原生导入，不受「传其他文件」开关限制。 */
        @JavascriptInterface
        fun receiveText(text: String) {
            activity.runOnUiThread { onTextReceived(text) }
        }

        /** 用户主动导出动画时置位，放行 zip 并避免把导出文件当接收结果导入。 */
        @JavascriptInterface
        fun markExporting() {
            exporting = true
        }

        /** 导出流程的状态提示，按 code 取本 App 的三语言文案。 */
        @JavascriptInterface
        fun notice(code: String) {
            val res = when (code) {
                "start" -> R.string.qr_exporting
                "need_file" -> R.string.qr_export_need_file
                "limit" -> R.string.qr_export_limit
                "not_ready" -> R.string.qr_export_not_ready
                else -> return
            }
            activity.runOnUiThread { onNotice(activity.getString(res)) }
        }

        /** 导出按钮文案恢复后回调；若此时还没收到文件，说明页面侧导出失败。 */
        @JavascriptInterface
        fun exportFinished() {
            activity.runOnUiThread {
                if (exporting) {
                    exporting = false
                    onNotice(activity.getString(R.string.qr_export_failed))
                }
            }
        }

        @JavascriptInterface
        fun notify(message: String) {
            android.util.Log.d("Decimen", message)
            activity.runOnUiThread { onNotice(message) }
        }

        /** 仅写 logcat，不弹 toast——用于对焦等诊断。 */
        @JavascriptInterface
        fun log(message: String) {
            android.util.Log.d("Decimen", message)
        }

        /** 接收端枚举到的摄像头列表回传，供原生「切换摄像头」下拉填充。 */
        @JavascriptInterface
        fun cameras(json: String) {
            val list = runCatching {
                val arr = JSONArray(json)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    o.optString("id") to o.optString("label")
                }.filter { it.first.isNotEmpty() }
            }.getOrDefault(emptyList())
            activity.runOnUiThread { onCameras(list) }
        }

        @JavascriptInterface
        fun fail(message: String) {
            activity.runOnUiThread { onError(IllegalStateException(message)) }
        }
    }

    private fun saveToDownloads(name: String, mime: String, bytes: ByteArray): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AsciiConverter")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = activity.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore 插入失败")
            activity.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: error("无法写入下载目录")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            activity.contentResolver.update(uri, values, null, null)
            return uri
        }
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "AsciiConverter"
        )
        if (!dir.exists() && !dir.mkdirs()) error("无法创建下载目录")
        val target = File(dir, name)
        target.writeBytes(bytes)
        return Uri.fromFile(target)
    }

}
