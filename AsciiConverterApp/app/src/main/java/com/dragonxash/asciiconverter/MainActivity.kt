package com.dragonxash.asciiconverter

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.dragonxash.asciiconverter.core.AnsiText
import com.dragonxash.asciiconverter.core.AnsiTextFormat
import com.dragonxash.asciiconverter.core.AppLanguage
import com.dragonxash.asciiconverter.core.AppPrefs
import com.dragonxash.asciiconverter.core.AspFormat
import android.content.ContentValues
import android.os.Environment
import com.dragonxash.asciiconverter.core.AsciiMod
import com.dragonxash.asciiconverter.core.AsciiArtConverter
import com.dragonxash.asciiconverter.core.AsciiArtExporter
import com.dragonxash.asciiconverter.core.AsciiArtOptions
import com.dragonxash.asciiconverter.core.AsciiArtResult
import com.dragonxash.asciiconverter.core.ContentStreams
import com.dragonxash.asciiconverter.core.DecimenTransfer
import com.dragonxash.asciiconverter.core.Diagnostics
import com.dragonxash.asciiconverter.core.MediaReadPermission
import com.dragonxash.asciiconverter.core.DitherFamily
import com.dragonxash.asciiconverter.core.DitherMode
import com.dragonxash.asciiconverter.core.HtmlPreview
import com.dragonxash.asciiconverter.core.MirageTank
import com.dragonxash.asciiconverter.core.MirageTankImages
import com.dragonxash.asciiconverter.core.OutputFormat
import com.dragonxash.asciiconverter.core.StyleMarker
import com.dragonxash.asciiconverter.core.Pc98Quantizer
import com.dragonxash.asciiconverter.core.PictureDecoder
import com.dragonxash.asciiconverter.core.Preset
import com.dragonxash.asciiconverter.core.PreviewBackground
import com.dragonxash.asciiconverter.core.SourceCache
import com.dragonxash.asciiconverter.core.WebpDisguise
import com.dragonxash.asciiconverter.core.TextSource
import com.dragonxash.asciiconverter.core.UpdateChecker
import com.dragonxash.asciiconverter.databinding.ActivityMainBinding
import com.dragonxash.asciiconverter.databinding.DialogImportTextBinding
import com.dragonxash.asciiconverter.databinding.DialogPaletteBinding
import com.dragonxash.asciiconverter.databinding.DialogStyleBinding
import com.dragonxash.asciiconverter.databinding.DialogDecimenBinding
import com.dragonxash.asciiconverter.databinding.DialogTextOutputBinding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * 转换工作台：选图 → 预览 → 调样式 → 保存/复制/分享。
 */
class MainActivity : BaseActivity() {

    private lateinit var binding: ActivityMainBinding

    /** 当前样式参数。 */
    private var options: AsciiArtOptions = Preset.default.applyTo(AsciiArtOptions())

    /** 文本预览模式。 */
    private var textMode: Boolean = false

    /**
     * 当前图片源——**本地文件**，不是相册给的 Uri。
     *
     * 选图时由 [SourceCache] 把外部 Uri 读一次落成本地文件，之后所有转换都读它。
     * 这样改样式、拖滑杆导致的重转不会再去碰相册 provider，
     * 也就不会再出现"文件浏览器正常、系统相册 ENOENT"。
     */
    private var sourceFile: File? = null
    private var sourceName: String? = null
    private var sourceWidth: Int = 0
    private var sourceHeight: Int = 0

    /**
     * 源图顺时针旋转角度（0 / 90 / 180 / 270）。换图或导入文字时归零。
     * 旋转在 PictureDecoder 解码之后、转换之前应用，所以字符画内容与导出方向一致。
     */
    private var sourceRotation: Int = 0

    /**
     * 当前结果是不是由「导入文字」产生的。
     *
     * 图片源靠 [sourceFile] 重新转换，文字源靠 [importedText] 重新渲染，
     * 所以改样式、切语言之后得知道该走哪条路。
     */
    private var sourceIsText: Boolean = false

    /** 导入进来的原始文本，改参数后重新渲染要用。 */
    private var importedText: String? = null

    /**
     * 导入时用户给的原文（可能带风格标记行）。
     *
     * 只用于界面重建后回填：[importedText] 是剥掉标记的正文，写回缓存后标记就没了，
     * 重建时再 resolve 会推断错预设。留着原文回填才能把当初的标记一起还原。
     */
    private var importedRawText: String? = null

    /** 「文字导入」的输出宽度。 */
    private var importOutputWidth: Int = AsciiArtConverter.DEFAULT_IMPORT_WIDTH

    private var result: AsciiArtResult? = null
    private var convertJob: Job? = null

    /** 选完图后「把 Uri 落成本地文件」这个动作，连着选两张时要能被后一张掐掉。 */
    private var loadJob: Job? = null

    private var pendingCaptureFile: File? = null
    private var pendingPermissionAction: (() -> Unit)? = null

    private var styleSheetBinding: DialogStyleBinding? = null
    private val presetChips = mutableMapOf<Preset, Chip>()
    private var syncingChips = false
    private var syncingSheet = false

    /** 「中间色处理」的四个族按钮，切算法时要在它们之间同步选中状态。 */
    private val ditherChips = mutableMapOf<DitherFamily, Chip>()

    /** 每个族当前选中的算法（长按菜单改的就是它）。 */
    private val ditherChoice = mutableMapOf<DitherFamily, DitherMode>().apply {
        DitherFamily.entries.forEach { put(it, it.representative) }
    }

    /** 「输出图片格式」的三个标签，同上。 */
    private val outputFormatChips = mutableMapOf<OutputFormat, Chip>()

    /** 预览背景的四个标签（图片预览 + HTML 文本预览共用）。 */
    private val previewBgChips = mutableMapOf<PreviewBackground, Chip>()
    private var previewBackground: PreviewBackground = PreviewBackground.default

    // ---- HTML 文本预览：壳只加载一次，数据/背景走增量注入 ----
    /** 静态 HTML 壳是否已经 loadData 且 onPageFinished 完成。 */
    private var htmlShellReady = false

    /** 壳加载完成前暂存的数据脚本；就绪后在 onPageFinished 里一次性注入。 */
    private var pendingHtmlData: String? = null

    /** 壳加载完成前暂存的背景脚本，原因同上。 */
    private var pendingHtmlBg: String? = null

    /** 已注入到 WebView 的背景 CSS，用于切背景时去重（同一背景不重复注入）。 */
    private var appliedHtmlBgCss: String? = null

    /** 透明背景用的棋盘格 drawable，按需生成一次后复用。 */
    private var checkerboardDrawable: Drawable? = null

    /**
     * 调色板面板里正在编辑的 16 色。
     *
     * 面板一打开就把 [AsciiArtOptions.customPalette]（没设过就用画面自动取的那 16 色）
     * 拷进来，用户点「确定」才写回参数——中途反悔直接关掉面板不影响画面。
     */
    private var editingPalette: MutableList<Int> = mutableListOf()

    /** 调色板面板里被选中的那个色块下标。 */
    private var editingSwatch = 0

    /** 调色板面板的 16 个色块，改色之后要回头刷它们。 */
    private val swatchViews = mutableListOf<View>()

    /** 「导入文字」面板，开着的时候才不为 null（还没解析的文本在里面）。 */
    private var importSheetBinding: DialogImportTextBinding? = null

    /** 「图片伪装」面板里的两个文件名标签，面板开着时才不为 null（选图后回显用）。 */
    private var disguiseRealNameTv: TextView? = null
    private var disguiseMaskNameTv: TextView? = null

    /** 伪装面板的预览框：显示外显图，点一下切隐藏图，再点切回。 */
    private var disguisePreviewIv: ImageView? = null
    private var disguisePreviewLabelTv: TextView? = null
    private var disguiseShowingOuter = true

    /** 伪装功能选定的隐藏图（点开原图才显示的画面）。 */
    private var disguiseRealUri: Uri? = null

    /** 伪装功能选定的外显图（聊天预览显示的画面）。 */
    private var disguiseMaskUri: Uri? = null

    /** 选图时顺手解码好的 bitmap，预览和生成共用，避免重复解码大图。 */
    private var disguiseRealBitmap: Bitmap? = null
    private var disguiseMaskBitmap: Bitmap? = null

    /**
     * 外显图是否为长按按钮自动生成的白底引导页（没有对应 Uri，标签要特殊显示）。
     * 一旦重新通过选图器选图就复位。
     */
    private var disguiseMaskGenerated = false

    /** 伪装面板当前是否处于「幻影坦克」模式。 */
    private var disguiseModeTank = false

    /** 幻影坦克预览模式：0=输出图，1=白底合成，2=黑底合成。 */
    private var tankPreviewMode = 0

    /** 幻影坦克最近一次算出的结果像素（ARGB）与尺寸。 */
    private var tankResultPixels: IntArray? = null
    private var tankResultWidth = 0
    private var tankResultHeight = 0

    /** 幻影坦克参数（滑块驱动）。 */
    private var tankParams = MirageTank.Params()

    /** 幻影坦克重算任务：滑块连续拖动时用它做防抖，避免反复重算。 */
    private var tankJob: Job? = null

    /** 幻影坦克模式下的面板控件引用，关闭面板时清空。 */
    private var disguiseTankPreviewIv: ImageView? = null
    private var disguiseTankPreviewLabelTv: TextView? = null
    private var disguiseTankCoverNameTv: TextView? = null
    private var disguiseTankInnerNameTv: TextView? = null

    /** 文本输出格式（纯字符 / 16 色 / 真彩），跟着设置持久化。 */
    private var textFormat: AnsiTextFormat = AnsiTextFormat.Plain

    /** 「文字结果」面板里三种格式的标签，切格式时要在它们之间同步选中状态。 */
    private val formatChips = mutableMapOf<AnsiTextFormat, Chip>()

    /** 导入面板的网格信息刷新要防抖——粘一大段带颜色的文本时不必每个字符都解析一遍。 */
    private val uiHandler = Handler(Looper.getMainLooper())
    private var importInfoRefresh: Runnable? = null

    /** 「文件传递」面板（喷泉二维码）。按需创建，关掉后保留实例以便复用。 */

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            loadImage(uri, null)
        }
    }

    /**
     * 选图前申请读媒体权限，让 ContentStreams 的 MediaStore 兜底真正可用。
     *
     * Photo Picker 免权限，绝大多数图用不到它；但部分机型/云端图上 picker 那条 Uri
     * 读成 ENOENT，只能靠 MediaStore id 兜底，而那条路必须有读权限。
     * 这里无论授予与否都照常打开 picker——权限只是加成，不能堵死原本能用的相册通道。
     */
    private var pendingMediaReadAction: (() -> Unit)? = null
    private val mediaReadLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val action = pendingMediaReadAction
        pendingMediaReadAction = null
        action?.invoke()
    }

    /** 打开系统相册前先要读媒体权限；已授权则直接打开，不重复弹框。 */
    private fun openGalleryWithMediaRead(open: () -> Unit) {
        if (MediaReadPermission.isGranted(this)) {
            open()
            return
        }
        pendingMediaReadAction = open
        mediaReadLauncher.launch(MediaReadPermission.permissions())
    }

    /**
     * 文件选择器。
     *
     * 相册（照片选择器）给的是 `content://media/picker/...`，某些机型/某些图（比如只在云端的）
     * 会读不出来；换成文档选择器拿到的 Uri 兼容性更好，作为兜底入口。
     *
     * 用 [PersistableOpenDocument] 而不是默认的 OpenDocument，是为了拿到**可持久化**的读权限，
     * 这样进程重启、切换语言重建界面之后，之前选的文件还读得到。
     */
    private val pickFileLauncher = registerForActivityResult(
        PersistableOpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            loadImage(uri, null)
        }
    }

    /** OpenDocument 的加强版：额外申请可持久化的读权限。 */
    private class PersistableOpenDocument : ActivityResultContracts.OpenDocument() {
        override fun createIntent(context: Context, input: Array<String>): Intent =
            super.createIntent(context, input).addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
    }

    // region 文件传递（内嵌 Decimen Optical Transfer v0.5.3）的入口

    private var decimenSheet: BottomSheetDialog? = null
    private var decimenTransfer: DecimenTransfer? = null
    private var decimenFullscreen = false

    /** 发送端文件选择器：把选中的 Uri 交回 WebView。 */
    private val decimenFileLauncher = registerForActivityResult(
        PersistableOpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        decimenTransfer?.onFileChosen(uri)
    }

    /** 接收端相机权限：结果转交 DecimenTransfer 的 PermissionRequest。 */
    private val decimenCameraLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) toast(getString(R.string.qr_camera_denied))
        decimenTransfer?.onCameraPermissionResult(granted)
    }

    // endregion

    /** 图片伪装：选隐藏图。 */
    private val disguiseRealLauncher = registerForActivityResult(
        PersistableOpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            disguiseRealUri = uri
            updateDisguiseLabels()
            preloadDisguiseBitmap(uri, isOuter = false)
        }
    }

    /** 图片伪装：选外显图。 */
    private val disguiseMaskLauncher = registerForActivityResult(
        PersistableOpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            disguiseMaskUri = uri
            disguiseMaskGenerated = false
            updateDisguiseLabels()
            preloadDisguiseBitmap(uri, isOuter = true)
        }
    }

    /** 选完图立刻解码并缓存，同时刷新预览框（不会重复解码）。 */
    private fun preloadDisguiseBitmap(uri: Uri, isOuter: Boolean) {
        lifecycleScope.launch {
            val bitmap = try {
                withContext(Dispatchers.IO) { decodeDisguiseBitmap(uri) }
            } catch (e: Throwable) {
                toast(getString(R.string.toast_disguise_failed) +
                    "：" + (e.message ?: e.javaClass.simpleName))
                return@launch
            }
            if (isOuter) disguiseMaskBitmap = bitmap else disguiseRealBitmap = bitmap
            refreshDisguisePreview()
            if (disguiseModeTank) {
                updateTankLabels()
                recomputeTank()
            }
        }
    }

    /** 打开 .txt 文件当字符画输入。 */
    private val openTxtLauncher = registerForActivityResult(
        PersistableOpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            loadTxtIntoImportSheet(uri)
        }
    }

    /** 导入 .json mod。解析成功即加入列表并选中。 */
    private val openModLauncher = registerForActivityResult(
        PersistableOpenDocument()
    ) { uri ->
        if (uri != null) {
            importModFromUri(uri)
        }
    }

    /**
     * 拍照结果。
     *
     * 用 [ActivityResultContracts.StartActivityForResult] 而不是 `TakePicture`，理由有三条：
     *
     * 1. **`TakePicture` 不给相机写权限。** 它的 `createIntent` 只做
     *    `putExtra(EXTRA_OUTPUT, uri)`，**一次 `addFlags` 都没有**（反汇编 androidx.activity
     *    1.11.0 的 `ActivityResultContracts$TakePicture.class` 确认过）。
     *    而相机的 Uri 写权限就是靠 grant flag 授的——不给，相机写不进去，
     *    拍完回来我们那个文件还是 0 字节。原来对此**一声不吭**，界面照旧停在「还没有图片」。
     *    （FileProvider 的 `grantUriPermissions="true"` 只是"允许你授权"，不是"已经授权了"。）
     * 2. **拿得到回传的 Intent。** 少数相机、以及把 `IMAGE_CAPTURE` 接成图库的应用，
     *    根本不写 `EXTRA_OUTPUT`，而是把图塞在 `data` 里（`intent.data` 的 Uri，
     *    或者 `extras["data"]` 的缩略图 Bitmap）。`TakePicture` 只回一个 Boolean，这些全丢。
     * 3. **没拿到图的时候要说话**，不能静默。
     */
    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val file = pendingCaptureFile
        pendingCaptureFile = null
        if (result.resultCode != Activity.RESULT_OK) {
            // 用户在相机里按了返回 / 取消，什么也不该弹
            return@registerForActivityResult
        }
        val picked = resolveCaptureResult(result.data, file)
        if (picked == null) {
            showCaptureEmptyDialog()
            return@registerForActivityResult
        }
        loadImage(picked.first, picked.second)
    }

    /**
     * 拍照什么都没拿回来时的提示。
     *
     * 不用 `Toast`：这东西一闪就没了，而用户这会儿正盯着"预览区怎么还是空的"，
     * 很容易错过。更重要的是**要给一条能走通的路**——照 1.4.1/1.4.2 立下的规矩，
     * 与其让人对着一个错误框发呆，不如把出口直接摆在按钮上。
     * 这里复用 [showSourceChooser]：相册和文件选择器两条通道都给他。
     */
    private fun showCaptureEmptyDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.capture_empty_title)
            .setMessage(R.string.capture_empty_message)
            .setPositiveButton(R.string.capture_empty_use_pick) { _, _ -> showSourceChooser() }
            .setNegativeButton(R.string.about_ok, null)
            .show()
    }

    /**
     * 从拍照结果里把图找出来，按可靠程度依次试三条路。
     *
     * @return `(Uri, 文件名)`；三条路都没拿到东西时返回 `null`，由调用方提示用户。
     */
    private fun resolveCaptureResult(data: Intent?, file: File?): Pair<Uri, String?>? {
        // 1. 正常情况：相机按 EXTRA_OUTPUT 把照片写进了我们给的那个文件
        if (file != null && file.length() > 0L) {
            return Uri.fromFile(file) to file.name
        }
        // 2. 有的应用不认 EXTRA_OUTPUT，改用 data 回传一个 Uri
        data?.data?.let { return it to null }
        // 3. 再退一步：老式写法回传缩略图 Bitmap，自己落盘
        //
        // 取值要分版本：无类型的 `Bundle.get(String)` / `getParcelable(String)` 在 API 33 起
        // 已废弃，直接用会破掉"代码级编译警告 0 条"这条规矩；而 minSdk 是 26，低版本那条路
        // 又必须留着，所以低版本分支上加 @Suppress，并说明为什么免不了。
        val thumb: Bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            data?.extras?.getParcelable(EXTRA_CAPTURE_BITMAP, Bitmap::class.java)
        } else {
            @Suppress("DEPRECATION")
            data?.extras?.getParcelable(EXTRA_CAPTURE_BITMAP)
        } ?: return null
        val saved = runCatching {
            val out = AsciiArtExporter.newCaptureFile(this)
            FileOutputStream(out).use { thumb.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            out
        }.getOrNull() ?: return null
        if (saved.length() <= 0L) {
            return null
        }
        return Uri.fromFile(saved) to saved.name
    }

    private val batchLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { /* 批量页自己处理结果，这里不需要做别的 */ }

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingPermissionAction
        pendingPermissionAction = null
        if (granted) {
            action?.invoke()
        } else {
            toast(getString(R.string.toast_permission_denied))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        textFormat = AppPrefs.textFormat(this)
        previewBackground = AppPrefs.previewBackground(this)
        options = options.copy(mod = AppPrefs.selectedMod(this))
        bindViews()
        // 切换语言会让界面重建，重建时把之前选的图和参数接回来
        if (savedInstanceState != null) {
            restoreState(savedInstanceState)
        } else {
            handleIntent(intent)
        }
        // 用户开了「启动检测」才联网；切语言重建时不重复检查
        if (savedInstanceState == null && AppPrefs.checkUpdateOnStart(this)) {
            performUpdateCheck(showResult = false)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        saveState(outState)
    }

    override fun onDestroy() {
        super.onDestroy()
        result = null
    }

    /** 把当前状态写进 [outState]，切语言重建界面时不至于白屏。 */
    private fun saveState(outState: Bundle) {
        // 存的是本地中转文件的路径，不是相册 Uri——
        // 相册 Uri 的临时授权活不过进程重建，拿它去读只会白等一轮重试再报错。
        outState.putString(KEY_FILE, sourceFile?.absolutePath)
        outState.putString(KEY_NAME, sourceName)
        outState.putBoolean(KEY_IS_TEXT, sourceIsText)
        outState.putInt(KEY_IMPORT_WIDTH, importOutputWidth)
        outState.putBoolean(KEY_TEXT_MODE, textMode)
        outState.putInt(KEY_CHAR_WIDTH, options.charLineWidth)
        outState.putBoolean(KEY_REVERSE_CHAR, options.reverseChar)
        outState.putBoolean(KEY_REVERSE_COLOR, options.reverseColor)
        outState.putFloat(KEY_COLOR_FILL, options.colorFillRate)
        outState.putInt(KEY_FG_COLOR, options.foregroundColor)
        outState.putInt(KEY_BG_COLOR, options.backgroundColor)
        outState.putBoolean(KEY_KEEP_COLOR, options.keepImageColor)
        outState.putBoolean(KEY_MONO_FONT, options.useMonospaceFont)
        outState.putBoolean(KEY_BLOCKS_ONLY, options.blocksOnly)
        outState.putBoolean(KEY_PC98, options.pc98Palette)
        outState.putString(KEY_DITHER, options.dither.name)
        options.customPalette?.let { outState.putIntArray(KEY_PALETTE, it.toIntArray()) }
        outState.putFloat(KEY_TEXT_ASPECT, options.textAspectRatio)
        outState.putInt(KEY_SRC_WIDTH, sourceWidth)
        outState.putInt(KEY_SRC_HEIGHT, sourceHeight)
        // 拍照的"待回填文件"也必须存：相机是个重 Activity，我们的界面在后台很可能被
        // 系统回收重建。重建后 `pendingCaptureFile` 会变回 null，拍照结果回来时就
        // 找不到文件、**一声不吭地什么都不做**——界面停在「还没有图片」。
        outState.putString(KEY_CAPTURE, pendingCaptureFile?.absolutePath)
        // 导入的文本可能很大，塞 Bundle 有 TransactionTooLarge 的风险，落一份到 cache
        if (sourceIsText) {
            // 存原文（带标记）：重建时 applyImportedText 才能读到标记、还原同一个预设
            (importedRawText ?: importedText)?.let { text ->
                runCatching { File(cacheDir, IMPORT_STASH_FILE).writeText(text) }
            }
        }
    }

    /** [saveState] 的逆操作。 */
    private fun restoreState(state: Bundle) {
        options = options.copy(
            charLineWidth = state.getInt(KEY_CHAR_WIDTH, options.charLineWidth),
            reverseChar = state.getBoolean(KEY_REVERSE_CHAR, options.reverseChar),
            reverseColor = state.getBoolean(KEY_REVERSE_COLOR, options.reverseColor),
            colorFillRate = state.getFloat(KEY_COLOR_FILL, options.colorFillRate),
            foregroundColor = state.getInt(KEY_FG_COLOR, options.foregroundColor),
            backgroundColor = state.getInt(KEY_BG_COLOR, options.backgroundColor),
            keepImageColor = state.getBoolean(KEY_KEEP_COLOR, options.keepImageColor),
            useMonospaceFont = state.getBoolean(KEY_MONO_FONT, options.useMonospaceFont),
            blocksOnly = state.getBoolean(KEY_BLOCKS_ONLY, options.blocksOnly),
            pc98Palette = state.getBoolean(KEY_PC98, options.pc98Palette),
            dither = state.getString(KEY_DITHER)
                ?.let { DitherMode.fromStoredName(it) }
                ?: options.dither,
            customPalette = state.getIntArray(KEY_PALETTE)?.toList(),
            textAspectRatio = state.getFloat(KEY_TEXT_ASPECT, options.textAspectRatio)
        )
        textMode = state.getBoolean(KEY_TEXT_MODE, false)
        sourceWidth = state.getInt(KEY_SRC_WIDTH, 0)
        sourceHeight = state.getInt(KEY_SRC_HEIGHT, 0)
        importOutputWidth = state.getInt(KEY_IMPORT_WIDTH, importOutputWidth)
        // 界面被相机挤掉过再重建时，把待回填的拍照文件接回来（见 saveState 里的说明）
        pendingCaptureFile = state.getString(KEY_CAPTURE)?.let(::File)

        if (state.getBoolean(KEY_IS_TEXT, false)) {
            val stashed = runCatching { File(cacheDir, IMPORT_STASH_FILE).readText() }.getOrNull()
            if (!stashed.isNullOrEmpty()) {
                applyImportedText(stashed)
                return
            }
        }

        // 中转文件还在就直接接回来；被系统清掉了就当没选过图，不出错框
        val restored = SourceCache.existing(state.getString(KEY_FILE))
        if (restored != null) {
            sourceFile = restored
            sourceName = state.getString(KEY_NAME)
            sourceIsText = false
            binding.emptyGroup.visibility = View.GONE
            scheduleConvert(0L)
        }
    }

    // region 入口与操作

    private fun bindViews() {
        // app:menu 静态加载完就能拿到菜单，设置「检测更新」的初始勾选态
        syncCheckUpdateMenuItem(binding.toolBar.menu)
        syncTransferAnyMenuItem(binding.toolBar.menu)
        binding.toolBar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_transfer -> {
                    showTransferSheet()
                    true
                }

                R.id.action_style -> {
                    showStyleSheet()
                    true
                }

                R.id.action_disguise -> {
                    showDisguiseSheet()
                    true
                }

                R.id.action_text_output -> {
                    showTextOutputSheet()
                    true
                }

                R.id.action_import -> {
                    showImportSheet()
                    true
                }

                R.id.action_mod -> {
                    showModDialog()
                    true
                }

                R.id.action_language -> {
                    showLanguageDialog()
                    true
                }

                R.id.action_last_error -> {
                    showLastError()
                    true
                }

                R.id.action_about -> {
                    showAbout()
                    true
                }

                R.id.action_check_update -> {
                    toggleCheckUpdate(item)
                    true
                }

                R.id.action_transfer_any -> {
                    toggleTransferAny(item)
                    true
                }

                else -> false
            }
        }

        // clicks 内部已经统一兜异常并弹出完整堆栈，这里不用再各自 try/catch
        binding.pickBtn.clicks { showSourceChooser() }
        binding.captureBtn.clicks { launchCamera() }
        binding.importBtn.clicks { showImportSheet() }
        binding.batchBtn.clicks { batchLauncher.launch(BatchActivity.createIntent(this, options)) }
        binding.saveBtn.clicks { saveImageFile() }
        binding.shareBtn.clicks { shareResult() }

        // 虚拟滚动 HTML 文本预览：本地生成的文档，需要 JS 执行虚拟滚动脚本。
        // 文本是可选中/复制的 DOM 文本；双指缩放保留，HUD 的 +/− 调整压缩比例。
        binding.asciiHtmlWv.settings.apply {
            javaScriptEnabled = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            loadWithOverviewMode = false
            useWideViewPort = false
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        binding.asciiHtmlWv.setBackgroundColor(
            ContextCompat.getColor(this, R.color.bg_deep)
        )

        // HTML 壳（CSS+viewer JS）只在启动时 load 一次，之后数据/背景走 evaluateJavascript 增量注入。
        // onPageFinished 是屏障：壳里的 window.__setData/__setBg 只有在文档就绪后才存在，
        // 加载完成前到达的注入请求先暂存，就绪后按「背景→数据」顺序补发。
        binding.asciiHtmlWv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                htmlShellReady = true
                pendingHtmlBg?.let { view?.evaluateJavascript(it, null) }
                pendingHtmlBg = null
                pendingHtmlData?.let { view?.evaluateJavascript(it, null) }
                pendingHtmlData = null
            }
        }
        binding.asciiHtmlWv.loadDataWithBaseURL(
            null, HtmlPreview.shellHtml(), "text/html", "UTF-8", null
        )

        // 预览区双指缩放：放大后才显示倍数角标，点角标回 1×。
        // 每次缩放都记住倍数（复位时写入 1×，等于清除记忆）。
        binding.previewPane.onScaleChanged = {
            updateZoomChip(it)
            AppPrefs.setPreviewZoom(this, it)
        }
        binding.zoomResetTv.clicks { binding.previewPane.resetZoom() }
    }

    // region 预览缩放

    /**
     * 放大之后在右下角挂一个「1.8× 复位」的小角标。
     *
     * 没做双击复位：双击在文本预览里是选词，抢过来会把「可长按复制」这个功能弄坏。
     * 角标 + 「往里捏到底就回到 1×」这两条路都留着。
     */
    private fun updateZoomChip(zoom: Float) {
        if (zoom <= 1.01f) {
            binding.zoomResetTv.visibility = View.GONE
        } else {
            binding.zoomResetTv.visibility = View.VISIBLE
            binding.zoomResetTv.text =
                getString(R.string.preview_zoom_reset, String.format(Locale.US, "%.1f", zoom))
        }
    }

    /**
     * 换了一批内容（换图、换导入的文字）后恢复上次记住的倍数，不再强制回 1×。
     *
     * 调样式（拖滑杆、切开关）本来就不走这里，不会复位——用户往往是先放大看清细节、
     * 再微调参数。想真正回到 1× 用复位角标，那会把 1× 写回记忆。
     */
    private fun resetPreviewZoom() {
        val remembered = AppPrefs.previewZoom(this)
        binding.previewPane.restoreZoom(remembered)
        updateZoomChip(remembered)
    }

    /** 顺时针旋转 90°（四次回到原位），无源图时忽略。旋转作用在源图上、会重新转换。 */
    private fun rotateSource() {
        if (sourceFile == null || sourceIsText) {
            toast(getString(R.string.toast_no_image))
            return
        }
        sourceRotation = (sourceRotation + 90) % 360
        toast(getString(R.string.menu_rotate_toast, sourceRotation))
        styleSheetBinding?.let { syncRotationUi(it) }
        scheduleConvert(0L)
    }

    /** 旋转复位到 0°。 */
    private fun resetSourceRotation() {
        if (sourceRotation == 0) return
        sourceRotation = 0
        toast(getString(R.string.menu_rotate_reset_toast))
        styleSheetBinding?.let { syncRotationUi(it) }
        scheduleConvert(0L)
    }

    /** 样式面板里的旋转区：角度与复位按钮状态跟着 sourceRotation 走。 */
    private fun syncRotationUi(sheetBinding: DialogStyleBinding) {
        sheetBinding.styleRotateValueTv.text =
            getString(R.string.settings_rotate_value, sourceRotation)
        sheetBinding.styleRotateResetBtn.isEnabled = sourceRotation != 0
    }

    // endregion
    /** 选图入口：让用户在「系统相册」和「文件选择器」之间挑。 */
    private fun showSourceChooser() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.source_title)
            .setItems(
                arrayOf(
                    getString(R.string.source_gallery),
                    getString(R.string.source_file)
                )
            ) { _, which ->
                when (which) {
                    0 -> openGalleryWithMediaRead { pickImageLauncher.launch(imageOnlyRequest()) }
                    else -> pickFileLauncher.launch(arrayOf("image/*"))
                }
            }
            .show()
    }

    /** 界面语言。默认简体中文，不受系统语言影响。 */
    private fun showLanguageDialog() {
        val languages = AppLanguage.selectable
        val labels = languages.map { getString(it.labelRes) }.toTypedArray()
        val current = languages.indexOf(AppLanguage.load(this))
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.lang_title)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                val picked = languages[which]
                dialog.dismiss()
                // 这里不能拿「存储值」比对来短路：
                // 存储值本来就是中文、界面却还是英文（系统 per-app language 静默失败），
                // 那时候点「中文」会被判成"没变化"，什么都不做——本次要修的就是这个。
                AppLanguage.save(this, picked)
                // 语言切换要到界面重建后才生效：此刻 this 的 resources 还是旧语言，
                // 直接 getString 会弹出「上一档语言」的提示（中→日显示中文）。
                // 用目标语言包一层 Context 取文案，Toast 与重建后的界面一致。
                toast(AppLanguage.wrap(this, picked).getString(R.string.lang_changed))
                ensureLanguageApplied()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    /**
     * Mod 选择面板：内置 + 用户导入的 mod，单选；另可从文件导入 .json。
     *
     * 选一项就立刻持久化并重新转换。mod 是正交参数，切换预设不会丢。
     */
    private fun showModDialog() {
        val imported = AppPrefs.importedMods(this)
        // first = null 表示「关闭」，后面依次是内置、已导入
        val mods: List<AsciiMod?> = listOf(null) + AsciiMod.builtIn + imported
        val labels = mods.map { mod ->
            when (mod) {
                null -> getString(R.string.mod_off)
                else -> mod.labelRes?.let(::getString) ?: mod.name
            }
        }.toTypedArray()
        val current = AppPrefs.selectedMod(this)?.let { sel ->
            mods.indexOfFirst { it?.id == sel.id }
        }?.coerceAtLeast(0) ?: 0

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.mod_title)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                val picked = mods[which]
                applyMod(picked)
                dialog.dismiss()
            }
            .setPositiveButton(R.string.mod_import) { _, _ ->
                openModLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
            }
            .setNegativeButton(R.string.action_cancel, null)
            .setNeutralButton(R.string.mod_manage) { _, _ ->
                showModManageDialog(imported)
            }
            .show()
    }

    /** 管理已导入的 mod：可删除。 */
    private fun showModManageDialog(imported: List<AsciiMod>) {
        if (imported.isEmpty()) {
            toast(getString(R.string.mod_manage_empty))
            return
        }
        val labels = imported.map { it.labelRes?.let(::getString) ?: it.name }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.mod_manage_title)
            .setItems(labels) { _, which ->
                val removed = imported[which]
                val remain = imported.filter { it.id != removed.id }
                AppPrefs.setImportedMods(this, remain)
                // 删掉的正是当前选中项 → 回到「关闭」
                if (AppPrefs.selectedMod(this)?.id == removed.id) {
                    applyMod(null)
                }
                toast(getString(R.string.mod_removed, removed.labelRes?.let(::getString) ?: removed.name))
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    /** 应用（或关闭）一个 mod：持久化 + 注入 options + 重转。 */
    private fun applyMod(mod: AsciiMod?) {
        AppPrefs.setSelectedMod(this, mod)
        updateOptions { it.copy(mod = mod) }
        toast(
            if (mod == null) {
                getString(R.string.mod_off_toast)
            } else {
                getString(R.string.mod_on_toast, mod.labelRes?.let(::getString) ?: mod.name)
            }
        )
    }

    /** 从 .json 读取并导入一个 mod；坏文件给出可读错误，不崩。 */
    private fun importModFromUri(uri: Uri) {
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { TextSource.readTextFile(applicationContext, uri) }.getOrNull()
            }
            if (text == null) {
                toast(getString(R.string.mod_import_fail, getString(R.string.mod_err_read)))
                return@launch
            }
            val mod = runCatching { AsciiMod.fromJson(text) }
                .onFailure { reportError(it, getString(R.string.mod_title)) }
                .getOrNull()
            if (mod == null) {
                toast(getString(R.string.mod_import_fail, getString(R.string.mod_err_format)))
                return@launch
            }
            val imported = AppPrefs.importedMods(this@MainActivity).toMutableList()
            // 同 id 覆盖，避免重复导入累积
            imported.removeAll { it.id == mod.id }
            imported.add(mod)
            AppPrefs.setImportedMods(this@MainActivity, imported)
            applyMod(mod)
        }
    }

    /** 外部传入文件的种类。 */
    private enum class ExternalKind { IMAGE, TEXT, ASP }

    /**
     * 从「打开方式 / 分享到」进来的文件按内容分流：图片、文本、.asp。
     *
     * 文件管理器经常把 .asp 和 .txt 一律标成 octet-stream，光看 MIME 会认错，
     * 所以先读前 4 字节认 ASP1 魔数（最可靠），再退回文件名后缀和 MIME。
     */
    private suspend fun classifyExternalUri(uri: Uri, mimeHint: String?): ExternalKind =
        withContext(Dispatchers.IO) {
            val head = runCatching { ContentStreams.readBytes(applicationContext, uri, 4) }.getOrNull()
            if (head != null && head.size >= 4 &&
                head[0] == 'A'.code.toByte() && head[1] == 'S'.code.toByte() &&
                head[2] == 'P'.code.toByte() && head[3] == '1'.code.toByte()
            ) {
                return@withContext ExternalKind.ASP
            }
            val name = runCatching { PictureDecoder.queryDisplayName(applicationContext, uri) }.getOrNull()
                ?: uri.lastPathSegment.orEmpty()
            val mime = mimeHint?.takeIf { it.isNotBlank() }
                ?: runCatching { contentResolver.getType(uri) }.getOrNull().orEmpty()
            when {
                name.endsWith(".asp", ignoreCase = true) || mime == AspFormat.MIME_TYPE ->
                    ExternalKind.ASP
                name.endsWith(".txt", ignoreCase = true) ||
                    name.endsWith(".text", ignoreCase = true) ||
                    mime.startsWith("text/") -> ExternalKind.TEXT
                else -> ExternalKind.IMAGE
            }
        }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) {
            return
        }
        // 外部调起拿到的是别的应用给的 Uri，读图失败很正常，别让它把界面掀了。
        // 解析 Uri 本身出错走 reportError；真正的读取失败在各 load* 内部处理。
        val uri = runCatching { extractInputUri(intent) }
            .onFailure { reportError(it, "读取外部传入的文件") }
            .getOrNull()
        if (uri == null) {
            // 别的 App 把纯文本直接分享过来（没有文件 Uri）：当字符画导入
            if (intent.action == Intent.ACTION_SEND) {
                val shared = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (!shared.isNullOrBlank()) {
                    val mark = applyImportedText(shared)
                    toast(styleNotice(mark))
                }
            }
            return
        }
        lifecycleScope.launch {
            when (classifyExternalUri(uri, intent.type)) {
                ExternalKind.ASP -> loadAspIntoImportSheet(uri)
                ExternalKind.TEXT -> loadTxtIntoImportSheet(uri)
                ExternalKind.IMAGE -> loadImage(uri, null)
            }
        }
    }

    private fun extractInputUri(intent: Intent?): Uri? {
        if (intent == null) {
            return null
        }
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { return it }
            Intent.ACTION_SEND -> {
                val stream = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (stream != null) {
                    return stream
                }
            }
        }
        // ClipData 里的 item 允许没有 uri（只有文本之类），取之前必须判空
        val clip = intent.clipData ?: return null
        return if (clip.itemCount > 0) clip.getItemAt(0).uri else null
    }

    private fun imageOnlyRequest() =
        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)

    // endregion

    // region 转换

    /**
     * 选定一张新图：**先把外部 Uri 落成本地文件，再开始转换**。
     *
     * 落盘放在转换之前是有意的——相册（照片选择器）给的临时权限只在
     * "刚选完"这段时间里最靠谱，能早就别晚。之后这个 Uri 就再也不碰了。
     */
    private fun loadImage(uri: Uri, name: String?) {
        sourceName = name
        // 换成图片源了，之前导入的文字作废
        sourceIsText = false
        importedText = null
        importedRawText = null
        sourceFile = null
        sourceRotation = 0 // 新图从原始方向开始
        binding.emptyGroup.visibility = View.GONE
        // 换图了，预览恢复上次记住的倍数（复位角标才回 1×）
        resetPreviewZoom()

        loadJob?.cancel()
        convertJob?.cancel()
        loadJob = lifecycleScope.launch {
            showLoading(true)
            val local = try {
                withContext(Dispatchers.IO) { SourceCache.materialize(applicationContext, uri) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showLoading(false)
                reportSourceError(e, uri)
                return@launch
            }
            if (!isActive) {
                return@launch
            }
            showLoading(false)
            // 只留最近两张，避免中转目录无限长大
            SourceCache.keepOnly(applicationContext, local)
            sourceFile = local
            if (name == null) {
                // 文件名用来当导出文件的默认名，异步补上就行
                val queried = withContext(Dispatchers.IO) {
                    runCatching { PictureDecoder.queryDisplayName(applicationContext, uri) }.getOrNull()
                }
                if (isActive && sourceFile === local && !queried.isNullOrBlank()) {
                    sourceName = queried
                }
            }
            scheduleConvert(0L)
        }
    }

    /** 参数变化时重新转换，[delayMs] 用来防抖，避免拖滑杆时疯狂转换。 */
    private fun scheduleConvert(delayMs: Long) {
        if (sourceFile == null) {
            return
        }
        convertJob?.cancel()
        convertJob = lifecycleScope.launch {
            if (delayMs > 0) {
                delay(delayMs)
            }
            doConvert()
        }
    }

    /**
     * 预览背景对所有预览统一生效（含导出，所见即所得）。
     * 渲染时用它覆盖 options 的背景色；透明模式用全透明像素，
     * 预览容器再垫棋盘格 drawable 表示"这里是透明的"。
     */
    private fun optionsForPreview(): AsciiArtOptions =
        options.copy(backgroundColor = previewBackground.solidArgb ?: Color.TRANSPARENT)

    private suspend fun doConvert() {
        val file = sourceFile ?: return
        showLoading(true)
        try {
            val snapshotOptions = optionsForPreview()
            val rotation = sourceRotation // 主线程快照，避免后台线程读可变字段
            val converted = withContext(Dispatchers.Default) {
                // 只读本地文件——不再回头去开相册给的 Uri
                val decoded = PictureDecoder.decode(file)
                // 手动旋转叠加在 EXIF 自动转正之上；0° 时直接用解码结果，不多建一张 Bitmap
                val bitmap = if (rotation == 0) {
                    decoded
                } else {
                    val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                    val rotated = Bitmap.createBitmap(
                        decoded, 0, 0, decoded.width, decoded.height, matrix, true
                    )
                    decoded.recycle()
                    rotated
                }
                try {
                    AsciiArtConverter.convert(bitmap, snapshotOptions, needText = true) to
                        (bitmap.width to bitmap.height)
                } finally {
                    bitmap.recycle()
                }
            }
            if (isFinishing || isDestroyed) {
                converted.first.bitmap.recycle()
                return
            }
            val newResult = converted.first
            val oldResult = result
            sourceWidth = converted.second.first
            sourceHeight = converted.second.second
            result = newResult
            renderResult(newResult)
            // 换完图再回收旧的，避免 ImageView 还指着已经被回收的 bitmap
            oldResult?.bitmap?.recycle()
        } catch (e: CancellationException) {
            // 拖滑杆时会连续取消上一个转换，这不是错误，别弹框
            throw e
        } catch (e: Throwable) {
            // 光弹 e.message 经常看不出问题，这里同时写日志、落盘，并给出完整堆栈对话框
            reportError(e, "转换图片")
        } finally {
            showLoading(false)
        }
    }

    private fun renderResult(converted: AsciiArtResult) {
        binding.infoTv.visibility = View.VISIBLE
        // 文字导入没有源图尺寸，换成另一套文案
        binding.infoTv.text = if (sourceIsText) {
            getString(
                R.string.main_info_imported,
                converted.columns,
                converted.rows,
                converted.charCount
            )
        } else {
            getString(
                R.string.main_info,
                sourceWidth,
                sourceHeight,
                converted.columns,
                converted.rows,
                converted.charCount
            )
        }

        if (textMode) {
            // HTML 预览：字号按屏宽自适应，默认能看全图；想看细节再双指放大。
            // 用 grid 里的真实颜色上色；没有 grid 时退回纯文本、用前景色。
            binding.previewPane.visibility = View.GONE
            binding.asciiHtmlWv.visibility = View.VISIBLE
            binding.zoomResetTv.visibility = View.GONE
            // 壳已常驻，只注入数据（RLE 压缩后的行/色字符串）+ 背景，不再重建文档。
            val script = HtmlPreview.dataScript(
                grid = converted.grid,
                text = converted.text,
                foreground = options.foregroundColor,
                aspectRatio = options.textAspectRatio,
                fontPx = htmlFontPx(converted.columns)
            )
            pushHtmlBg()
            pushHtmlData(script)
        } else {
            // 切回图片预览：主动释放虚拟滚动侧的字符/颜色数组，避免大图常驻内存。
            // 下次切回文本模式会重新生成文档，数据不会丢。
            binding.asciiHtmlWv.evaluateJavascript(
                "if(window.releasePreviewData)window.releasePreviewData();", null
            )
            binding.asciiHtmlWv.visibility = View.GONE
            binding.asciiTextTv.visibility = View.GONE
            binding.previewPane.visibility = View.VISIBLE
            // 图片预览背景跟随全局设置：透明模式用棋盘格，其余用实色。
            // bitmap 本身已按 previewBackground 渲染（见 optionsForPreview），
            // 这里再给容器垫一层，覆盖字符间隙/留白处。
            applyContainerBackground(binding.previewPane)
            applyContainerBackground(binding.asciiArtIv)
            binding.asciiArtIv.visibility = View.VISIBLE
            binding.asciiArtIv.setImageBitmap(converted.bitmap)
        }
    }

    /**
     * 增量注入背景。CSS 相同就跳过——切风格/拖滑杆时背景没变，不必让 WebView 多跑一次样式重算。
     * 壳未就绪时暂存，等 onPageFinished 补发。
     */
    private fun pushHtmlBg() {
        val css = HtmlPreview.bgCss(previewBackground)
        if (css == appliedHtmlBgCss) return
        appliedHtmlBgCss = css
        val script = HtmlPreview.bgScript(previewBackground)
        if (htmlShellReady) {
            binding.asciiHtmlWv.evaluateJavascript(script, null)
        } else {
            pendingHtmlBg = script
        }
    }

    /**
     * 增量注入行数据。壳未就绪时暂存；就绪后直接注入，无需重建文档。
     */
    private fun pushHtmlData(script: String) {
        if (htmlShellReady) {
            binding.asciiHtmlWv.evaluateJavascript(script, null)
        } else {
            pendingHtmlData = script
        }
    }

    /**
     * HTML 默认能看全图：按可用屏宽和列数反推字号（等宽字符宽约 0.6em），
     * 再夹到 [HtmlPreview.MIN_FONT_PX, HtmlPreview.MAX_FONT_PX]。
     * 字号再小也只影响初始视图，用户仍可双指放大看单个字符。
     */
    private fun htmlFontPx(columns: Int): Int {
        val metrics = resources.displayMetrics
        val available = (metrics.widthPixels - 8 * metrics.density).coerceAtLeast(64f)
        val usable = (available - 12 * metrics.density).coerceAtLeast(32f)
        val raw = usable / (columns.coerceAtLeast(1) * 0.6f)
        return raw.toInt().coerceIn(HtmlPreview.MIN_FONT_PX, HtmlPreview.MAX_FONT_PX)
    }

    /** 给图片预览的容器垫背景：纯色直给，透明用棋盘格 drawable 平铺。 */
    private fun applyContainerBackground(view: View) {
        val solid = previewBackground.solidArgb
        if (solid != null) {
            view.setBackgroundColor(solid)
        } else {
            if (checkerboardDrawable == null) {
                checkerboardDrawable = buildCheckerboardDrawable()
            }
            view.background = checkerboardDrawable
        }
    }

    /** 16×16 灰白棋盘格，ARGB_8888 + REPEAT 平铺。 */
    private fun buildCheckerboardDrawable(): Drawable {
        val cell = 16
        val bmp = Bitmap.createBitmap(cell * 2, cell * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint()
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#4A4A4A")
        canvas.drawRect(0f, 0f, cell.toFloat(), cell.toFloat(), paint)
        canvas.drawRect(cell.toFloat(), cell.toFloat(), (cell * 2).toFloat(), (cell * 2).toFloat(), paint)
        paint.color = Color.parseColor("#D8D8D8")
        canvas.drawRect(cell.toFloat(), 0f, (cell * 2).toFloat(), cell.toFloat(), paint)
        canvas.drawRect(0f, cell.toFloat(), cell.toFloat(), (cell * 2).toFloat(), paint)
        return BitmapDrawable(resources, bmp).apply {
            setTileModeX(Shader.TileMode.REPEAT)
            setTileModeY(Shader.TileMode.REPEAT)
        }
    }

    /** @return 让 [columns] 列字符刚好铺满可用宽度的字号（像素）。 */
    private fun previewTextSizePx(columns: Int, horizontalPadding: Int): Float {
        val metrics = resources.displayMetrics
        val available = (metrics.widthPixels - 8 * metrics.density).coerceAtLeast(64f)
        val usable = (available - horizontalPadding).coerceAtLeast(32f)
        // 等宽字符宽度约为字号 * 0.6
        val textSizePx = usable / (columns.coerceAtLeast(1) * 0.6f)
        return textSizePx.coerceIn(3f * metrics.density, 40f * metrics.density)
    }

    private fun showLoading(loading: Boolean) {
        binding.loadingPb.visibility = if (loading) View.VISIBLE else View.GONE
        binding.convertingTv.visibility = if (loading) View.VISIBLE else View.GONE
    }

    // endregion

    // region 文字导入（文字 → 图片）

    /**
     * 把 [text] 设成当前源并渲染，样式面板再改参数会走 [reschedule] 重新渲染。
     *
     * 先过一遍 [StyleMarker]：读出导出时埋的视觉风格标记（读不到就按 ANSI 特征推断），
     * 把界面切到对应预设，再把标记行剥掉——否则那行注释会被当成一行字符画渲染出来。
     * 预设改的 charLineWidth 不影响这里：导入渲染的宽度由导入面板的 importOutputWidth 单独控制。
     *
     * @return 实际生效的风格，调用方拿它拼提示语。
     */
    private fun applyImportedText(text: String): StyleMarker.Mark {
        val (mark, cleanText) = StyleMarker.resolve(text)
        // Custom 的 applyTo 原样返回，套上去等于没动，无需特判
        options = mark.preset.applyTo(options)
        styleSheetBinding?.let { syncStyleSheet(it) }

        importedText = cleanText
        importedRawText = text
        sourceIsText = true
        sourceFile = null
        sourceName = null
        sourceRotation = 0 // 文字源没有旋转概念
        sourceWidth = 0
        sourceHeight = 0
        // 导入的目的就是看图，别停在文本预览模式
        textMode = false
        binding.emptyGroup.visibility = View.GONE
        // 换了内容，预览恢复上次记住的倍数
        resetPreviewZoom()
        scheduleImportRender(0L)
        return mark
    }

    /** @return 导入时自动套用视觉风格的提示语。 */
    private fun styleNotice(mark: StyleMarker.Mark): String = getString(
        R.string.toast_auto_style,
        getString(mark.format.titleRes),
        getString(mark.preset.titleRes)
    )

    private fun scheduleImportRender(delayMs: Long) {
        val text = importedText ?: return
        convertJob?.cancel()
        convertJob = lifecycleScope.launch {
            if (delayMs > 0) {
                delay(delayMs)
            }
            doImportRender(text)
        }
    }

    private suspend fun doImportRender(text: String) {
        showLoading(true)
        try {
            val width = importOutputWidth
            val snapshot = optionsForPreview()
            val rendered = withContext(Dispatchers.Default) {
                AsciiArtConverter.importText(text, snapshot, width)
            }
            if (isFinishing || isDestroyed) {
                rendered.bitmap.recycle()
                return
            }
            val oldResult = result
            result = rendered
            // 导入结果也带上原文，复制 / 存 TXT 直接用
            renderResult(rendered)
            oldResult?.bitmap?.recycle()
        } catch (e: Throwable) {
            reportError(e, "文字导入")
        } finally {
            showLoading(false)
        }
    }

    // endregion

    // region 面板：导入文字 / 文字结果

    /** 选 .asp 文件导回字符画。 */
    private val openAspLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            loadAspIntoImportSheet(uri)
        }
    }

    /** 读 .asp → 解压 → 填进导入面板，并把列宽一起还原。 */
    private fun loadAspIntoImportSheet(uri: Uri) {
        lifecycleScope.launch {
            val decoded = withContext(Dispatchers.IO) {
                runCatching {
                    AspFormat.decode(ContentStreams.readBytes(applicationContext, uri))
                }.getOrNull()
            }
            if (decoded == null) {
                toast(getString(R.string.toast_asp_invalid))
                return@launch
            }
            if (decoded.columns > 0) {
                importOutputWidth = decoded.columns.coerceIn(
                    AsciiArtConverter.MIN_CHAR_LINE_WIDTH,
                    AsciiArtConverter.MAX_CHAR_LINE_WIDTH
                )
            }
            val sheet = importSheetBinding
            // 大文本塞进 EditText 会让界面卡死（556 KB 级别实测会卡），直接走渲染
            if (sheet == null || decoded.text.length > 60000) {
                val mark = applyImportedText(decoded.text)
                toast(getString(R.string.toast_asp_imported) + "\n" + styleNotice(mark))
                return@launch
            } else {
                sheet.importEt.setText(decoded.text)
                sheet.importEt.setSelection(sheet.importEt.text?.length ?: 0)
                sheet.importWidthSb.progress = widthToPercent(importOutputWidth)
                sheet.importWidthValueTv.text =
                    getString(R.string.import_width_value, importOutputWidth)
            }
            toast(getString(R.string.toast_asp_imported))
        }
    }

    /** 把当前文本按 .asp 导出到「下载」目录。 */
    private fun exportAsp(text: String, columns: Int) {
        if (text.isBlank()) {
            toast(getString(R.string.toast_import_empty))
            return
        }
        // 先给一个即时反馈：这样点下去没反应时能立刻区分"没点到"和"导到一半失败"
        toast(getString(R.string.toast_asp_exporting))
        lifecycleScope.launch {
            try {
                val encoded = withContext(Dispatchers.Default) { AspFormat.encode(text, columns) }
                val name = "ascii_${System.currentTimeMillis()}${AspFormat.EXTENSION}"
                val where = withContext(Dispatchers.IO) {
                    runCatching {
                        val values = ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                            put(MediaStore.MediaColumns.MIME_TYPE, AspFormat.MIME_TYPE)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                put(
                                    MediaStore.MediaColumns.RELATIVE_PATH,
                                    Environment.DIRECTORY_DOWNLOADS
                                )
                            }
                        }
                        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI
                        } else {
                            MediaStore.Files.getContentUri("external")
                        }
                        val url = contentResolver.insert(collection, values)
                            ?: error("系统没给出文件位置")
                        contentResolver.openOutputStream(url)?.use { it.write(encoded.bytes) }
                            ?: error("打不开输出流")
                        "Download/$name"
                    }.getOrElse {
                        // 兜底：系统 Downloads 写不进去（部分机型/权限策略）时落到 App 专属目录
                        val dir = getExternalFilesDir(null) ?: filesDir
                        val file = File(dir, name)
                        file.writeBytes(encoded.bytes)
                        file.absolutePath
                    }
                }
                toast(
                    getString(R.string.toast_asp_exported, encoded.bytes.size / 1024) +
                        "\n" + where
                )
            } catch (e: Throwable) {
                toast(getString(R.string.toast_asp_invalid) + "：" + (e.message ?: ""))
            }
        }
    }

    // region 图片伪装

    private fun showDisguiseSheet() {
        // 不走 viewBinding 生成的 DialogDisguiseBinding——这个布局的绑定类在本工程
        // 的 Kotlin 编译里始终解析不到（生成正常、其他 binding 正常，唯独它不行），
        // 手动 findViewById 稳定且无依赖。
        val content = layoutInflater.inflate(R.layout.dialog_disguise, null)
        val realNameTv = content.findViewById<TextView>(R.id.disguise_real_name_tv)
        val maskNameTv = content.findViewById<TextView>(R.id.disguise_mask_name_tv)
        val dur1Et = content.findViewById<EditText>(R.id.disguise_dur1_et)
        val dur2Et = content.findViewById<EditText>(R.id.disguise_dur2_et)
        val pickRealBtn = content.findViewById<MaterialButton>(R.id.disguise_pick_real_btn)
        val pickMaskBtn = content.findViewById<MaterialButton>(R.id.disguise_pick_mask_btn)
        val generateBtn = content.findViewById<MaterialButton>(R.id.disguise_generate_btn)
        val previewFrame = content.findViewById<View>(R.id.disguise_preview_frame)
        val previewIv = content.findViewById<ImageView>(R.id.disguise_preview_iv)
        val previewLabel = content.findViewById<TextView>(R.id.disguise_preview_label_tv)

        // 幻影坦克模式的控件
        val modeGroup = content.findViewById<MaterialButtonToggleGroup>(R.id.disguise_mode_group)
        val animPanel = content.findViewById<View>(R.id.disguise_anim_panel)
        val tankPanel = content.findViewById<View>(R.id.disguise_tank_panel)
        val tankPickCoverBtn = content.findViewById<MaterialButton>(R.id.disguise_tank_pick_cover_btn)
        val tankPickInnerBtn = content.findViewById<MaterialButton>(R.id.disguise_tank_pick_inner_btn)
        val tankSwapBtn = content.findViewById<MaterialButton>(R.id.disguise_tank_swap_btn)
        val tankColoredSw = content.findViewById<MaterialSwitch>(R.id.disguise_tank_colored_sw)
        val tankWeightSb = content.findViewById<SeekBar>(R.id.disguise_tank_weight_sb)
        val tankWeightTv = content.findViewById<TextView>(R.id.disguise_tank_weight_tv)
        val tankScaleInnerSb = content.findViewById<SeekBar>(R.id.disguise_tank_scale_inner_sb)
        val tankScaleInnerTv = content.findViewById<TextView>(R.id.disguise_tank_scale_inner_tv)
        val tankDesatInnerSb = content.findViewById<SeekBar>(R.id.disguise_tank_desat_inner_sb)
        val tankDesatInnerTv = content.findViewById<TextView>(R.id.disguise_tank_desat_inner_tv)
        val tankScaleCoverSb = content.findViewById<SeekBar>(R.id.disguise_tank_scale_cover_sb)
        val tankScaleCoverTv = content.findViewById<TextView>(R.id.disguise_tank_scale_cover_tv)
        val tankDesatCoverSb = content.findViewById<SeekBar>(R.id.disguise_tank_desat_cover_sb)
        val tankDesatCoverTv = content.findViewById<TextView>(R.id.disguise_tank_desat_cover_tv)
        val tankSaveBtn = content.findViewById<MaterialButton>(R.id.disguise_tank_save_btn)
        val tankPreviewFrame = content.findViewById<View>(R.id.disguise_tank_preview_frame)
        val tankPreviewIv = content.findViewById<ImageView>(R.id.disguise_tank_preview_iv)
        val tankPreviewLabel = content.findViewById<TextView>(R.id.disguise_tank_preview_label_tv)
        val tankCoverNameTv = content.findViewById<TextView>(R.id.disguise_tank_cover_name_tv)
        val tankInnerNameTv = content.findViewById<TextView>(R.id.disguise_tank_inner_name_tv)

        disguiseRealNameTv = realNameTv
        disguiseMaskNameTv = maskNameTv
        disguisePreviewIv = previewIv
        disguisePreviewLabelTv = previewLabel
        disguiseTankPreviewIv = tankPreviewIv
        disguiseTankPreviewLabelTv = tankPreviewLabel
        disguiseTankCoverNameTv = tankCoverNameTv
        disguiseTankInnerNameTv = tankInnerNameTv
        disguiseShowingOuter = true

        val dialog = BottomSheetDialog(this)
        dialog.setContentView(content)
        dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            ?.setBackgroundColor(ContextCompat.getColor(this, R.color.bg_surface_high))
        // 图标本身也演示一次伪装：面板打开（哭脸）→ 换成笑脸，关掉再换回来
        binding.toolBar.menu.findItem(R.id.action_disguise)
            ?.setIcon(R.drawable.ic_action_mask_happy)
        dialog.setOnDismissListener {
            disguiseRealNameTv = null
            disguiseMaskNameTv = null
            disguisePreviewIv = null
            disguisePreviewLabelTv = null
            disguiseTankPreviewIv = null
            disguiseTankPreviewLabelTv = null
            disguiseTankCoverNameTv = null
            disguiseTankInnerNameTv = null
            tankJob?.cancel()
            binding.toolBar.menu.findItem(R.id.action_disguise)
                ?.setIcon(R.drawable.ic_action_mask_sad)
        }

        dur1Et.setText("500")
        dur2Et.setText("8000")
        updateDisguiseLabels()
        refreshDisguisePreview()

        pickRealBtn.clicks { disguiseRealLauncher.launch(arrayOf("image/*")) }
        pickMaskBtn.clicks { disguiseMaskLauncher.launch(arrayOf("image/*")) }
        // 长按「选择外显图」：按隐藏图比例自动生成白底引导页（正中一行"点开看原图"）
        pickMaskBtn.setOnLongClickListener { generateWhiteOuter(); true }
        previewFrame.clicks {
            disguiseShowingOuter = !disguiseShowingOuter
            refreshDisguisePreview()
        }
        generateBtn.clicks { generateDisguise(dur1Et, dur2Et) }

        // ---------- 幻影坦克模式 ----------
        modeGroup.check(R.id.disguise_mode_anim_btn)
        modeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val tank = checkedId == R.id.disguise_mode_tank_btn
            disguiseModeTank = tank
            animPanel.visibility = if (tank) View.GONE else View.VISIBLE
            tankPanel.visibility = if (tank) View.VISIBLE else View.GONE
            if (tank) {
                updateTankLabels()
                recomputeTank()
            }
        }

        tankPickCoverBtn.clicks { disguiseMaskLauncher.launch(arrayOf("image/*")) }
        tankPickInnerBtn.clicks { disguiseRealLauncher.launch(arrayOf("image/*")) }
        // 长按「选择表图」同样能自动生成白底引导页当表图
        tankPickCoverBtn.setOnLongClickListener { generateWhiteOuter(); true }
        tankSwapBtn.clicks { swapTankImages() }
        tankSaveBtn.clicks { saveTankResult() }
        tankPreviewFrame.clicks {
            tankPreviewMode = (tankPreviewMode + 1) % 3
            updateTankPreview()
        }

        tankColoredSw.isChecked = tankParams.isColored
        tankColoredSw.setOnCheckedChangeListener { _, checked ->
            tankParams = tankParams.copy(isColored = checked)
            recomputeTank()
        }

        tankWeightSb.progress = (tankParams.weightInner * 100).toInt()
        tankScaleInnerSb.progress = (tankParams.scaleInner * 100).toInt()
        tankDesatInnerSb.progress = (tankParams.desatInner * 100).toInt()
        tankScaleCoverSb.progress = (tankParams.scaleCover * 100).toInt()
        tankDesatCoverSb.progress = (tankParams.desatCover * 100).toInt()

        val paramListener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                tankParams = tankParams.copy(
                    weightInner = progress / 100.0,
                    scaleInner = tankScaleInnerSb.progress / 100.0,
                    desatInner = tankDesatInnerSb.progress / 100.0,
                    scaleCover = tankScaleCoverSb.progress / 100.0,
                    desatCover = tankDesatCoverSb.progress / 100.0
                )
                updateTankParamLabels(
                    tankWeightTv, tankScaleInnerTv, tankDesatInnerTv,
                    tankScaleCoverTv, tankDesatCoverTv
                )
                if (fromUser) recomputeTank()
            }

            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) {
                recomputeTank()
            }
        }
        listOf(
            tankWeightSb, tankScaleInnerSb, tankDesatInnerSb,
            tankScaleCoverSb, tankDesatCoverSb
        ).forEach { it.setOnSeekBarChangeListener(paramListener) }
        updateTankParamLabels(
            tankWeightTv, tankScaleInnerTv, tankDesatInnerTv,
            tankScaleCoverTv, tankDesatCoverTv
        )

        dialog.show()
    }

    /** 幻影坦克：表图/里图互换（换的是图本身，参数不变）。 */
    private fun swapTankImages() {
        val bitmapTmp = disguiseMaskBitmap
        disguiseMaskBitmap = disguiseRealBitmap
        disguiseRealBitmap = bitmapTmp
        val uriTmp = disguiseMaskUri
        disguiseMaskUri = disguiseRealUri
        disguiseRealUri = uriTmp
        disguiseMaskGenerated = false
        updateDisguiseLabels()
        updateTankLabels()
        refreshDisguisePreview()
        recomputeTank()
    }

    /** 幻影坦克：刷新表图/里图的文件名标签。 */
    private fun updateTankLabels() {
        val coverTv = disguiseTankCoverNameTv ?: return
        val innerTv = disguiseTankInnerNameTv ?: return
        lifecycleScope.launch {
            val coverName = disguiseMaskUri?.let { queryDisguiseDisplayName(it) } ?: ""
            val innerName = disguiseRealUri?.let { queryDisguiseDisplayName(it) } ?: ""
            coverTv.text = when {
                disguiseMaskGenerated -> getString(R.string.disguise_mask_generated)
                else -> coverName.ifBlank { getString(R.string.disguise_tank_cover_none) }
            }
            innerTv.text = innerName.ifBlank { getString(R.string.disguise_tank_inner_none) }
        }
    }

    /** 幻影坦克：参数数值显示。 */
    private fun updateTankParamLabels(
        weightTv: TextView?,
        scaleInnerTv: TextView?,
        desatInnerTv: TextView?,
        scaleCoverTv: TextView?,
        desatCoverTv: TextView?
    ) {
        weightTv?.text = String.format("%.2f", tankParams.weightInner)
        scaleInnerTv?.text = String.format("%.2f", tankParams.scaleInner)
        desatInnerTv?.text = String.format("%.2f", tankParams.desatInner)
        scaleCoverTv?.text = String.format("%.2f", tankParams.scaleCover)
        desatCoverTv?.text = String.format("%.2f", tankParams.desatCover)
    }

    /**
     * 幻影坦克重算：里图定画布尺寸，表图居中裁切对齐，然后跑算法。
     * 拖滑块时靠 [tankJob] 防抖——1200×1200 的运算不轻，每帧都算会拖。
     */
    private fun recomputeTank() {
        val cover = disguiseMaskBitmap ?: return
        val inner = disguiseRealBitmap ?: return
        tankJob?.cancel()
        tankJob = lifecycleScope.launch {
            delay(120)
            val params = tankParams
            val result = withContext(Dispatchers.Default) {
                val scaledInner = MirageTankImages.scaleInner(inner)
                val w = scaledInner.width
                val h = scaledInner.height
                val croppedCover = MirageTankImages.coverCrop(cover, w, h)
                val pixels = MirageTank.generate(
                    MirageTankImages.toArgb(scaledInner),
                    MirageTankImages.toArgb(croppedCover),
                    w, h, params
                )
                Triple(pixels, w, h)
            }
            tankResultPixels = result.first
            tankResultWidth = result.second
            tankResultHeight = result.third
            updateTankPreview()
        }
    }

    /** 幻影坦克预览：输出图 / 白底合成 / 黑底合成 三选一。 */
    private fun updateTankPreview() {
        val iv = disguiseTankPreviewIv ?: return
        val label = disguiseTankPreviewLabelTv ?: return
        val pixels = tankResultPixels ?: return
        val shown = when (tankPreviewMode) {
            1 -> MirageTank.compositeOver(0xFFFFFFFF.toInt(), pixels)
            2 -> MirageTank.compositeOver(0xFF000000.toInt(), pixels)
            else -> pixels
        }
        val bitmap = MirageTankImages.fromArgb(shown, tankResultWidth, tankResultHeight)
        iv.setImageBitmap(bitmap)
        label.text = getString(
            when (tankPreviewMode) {
                1 -> R.string.disguise_tank_preview_white
                2 -> R.string.disguise_tank_preview_black
                else -> R.string.disguise_tank_preview_output
            }
        )
    }

    /** 幻影坦克：保存结果（PNG，带 alpha 通道——alpha 里就是表图）。 */
    private fun saveTankResult() {
        val pixels = tankResultPixels ?: run {
            toast(getString(R.string.toast_tank_need_images))
            return
        }
        val w = tankResultWidth
        val h = tankResultHeight
        toast(getString(R.string.disguise_tank_saving))
        lifecycleScope.launch {
            try {
                val bitmap = withContext(Dispatchers.Default) {
                    MirageTankImages.fromArgb(pixels, w, h)
                }
                val bytes = withContext(Dispatchers.IO) {
                    val out = java.io.ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.toByteArray()
                }
                val name = "mirage_${System.currentTimeMillis()}.png"
                val where = withContext(Dispatchers.IO) {
                    saveToDownloads(name, bytes, "image/png")
                }
                toast(
                    getString(R.string.toast_tank_done, bytes.size / 1024) + "\n" + where
                )
            } catch (e: Throwable) {
                toast(
                    getString(R.string.toast_disguise_failed) +
                        "：" + (e.message ?: e.javaClass.simpleName)
                )
            }
        }
    }

    /** 刷新预览框：按当前切换状态显示外显图或隐藏图。 */
    private fun refreshDisguisePreview() {
        val iv = disguisePreviewIv ?: return
        val label = disguisePreviewLabelTv ?: return
        val showingOuter = disguiseShowingOuter
        val bitmap = if (showingOuter) disguiseMaskBitmap else disguiseRealBitmap
        if (bitmap != null) {
            iv.setImageBitmap(bitmap)
        } else {
            iv.setImageResource(R.drawable.ic_action_mask_sad)
        }
        label.text = getString(
            if (showingOuter) R.string.disguise_preview_outer
            else R.string.disguise_preview_hidden
        )
    }

    /**
     * 长按「选择外显图」触发的自动生成：按隐藏图的长宽比造一张白底图，
     * 正中一行「点开看原图」——即钓鱼 WebP 第 1 帧那种引导页，免得每次手动选。
     * 尺寸直接取隐藏图的解码尺寸（maxSize=1440 内），比例天然一致。
     */
    private fun generateWhiteOuter() {
        val hidden = disguiseRealBitmap ?: run {
            toast(getString(R.string.toast_disguise_no_real))
            return
        }
        val w = hidden.width
        val h = hidden.height
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF444444.toInt()
            textAlign = Paint.Align.CENTER
            textSize = (minOf(w, h) * 0.09f).coerceIn(28f, 120f)
        }
        val text = getString(R.string.disguise_guide_text)
        val baseline = h / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(text, w / 2f, baseline, paint)

        disguiseMaskBitmap = bmp
        disguiseMaskGenerated = true
        disguiseMaskUri = null
        updateDisguiseLabels()
        refreshDisguisePreview()
        if (disguiseModeTank) {
            updateTankLabels()
            recomputeTank()
        }
        toast(getString(R.string.disguise_mask_generated))
    }

    /** 选图后把文件名显示到面板上（面板没开着就不刷）。 */
    private fun updateDisguiseLabels() {
        val realTv = disguiseRealNameTv ?: return
        val maskTv = disguiseMaskNameTv ?: return
        lifecycleScope.launch {
            val realName = disguiseRealUri?.let { queryDisguiseDisplayName(it) } ?: ""
            val maskName = disguiseMaskUri?.let { queryDisguiseDisplayName(it) } ?: ""
            realTv.text = realName.ifBlank { getString(R.string.disguise_real_none) }
            maskTv.text = when {
                disguiseMaskGenerated -> getString(R.string.disguise_mask_generated)
                else -> maskName.ifBlank { getString(R.string.disguise_mask_default) }
            }
        }
    }

    private suspend fun queryDisguiseDisplayName(uri: Uri): String =
        withContext(Dispatchers.IO) {
            PictureDecoder.queryDisplayName(applicationContext, uri) ?: uri.lastPathSegment ?: ""
        }

    private fun generateDisguise(dur1Et: EditText, dur2Et: EditText) {
        val hidden = disguiseRealBitmap ?: run {
            toast(getString(R.string.toast_disguise_no_real))
            return
        }
        val outer = disguiseMaskBitmap ?: run {
            toast(getString(R.string.toast_disguise_no_mask))
            return
        }
        val firstDurationMs = dur1Et.text.toString().trim().toIntOrNull()
        val secondDurationMs = dur2Et.text.toString().trim().toIntOrNull()
        if (firstDurationMs == null || secondDurationMs == null) {
            toast(getString(R.string.toast_disguise_bad_dur))
            return
        }
        toast(getString(R.string.disguise_generating))
        lifecycleScope.launch {
            try {
                // 输出动画 WebP，和最初那张钓鱼样本的格式/帧结构完全一致。
                // 两帧都是真图片：外显图当第 1 帧（预览看到，同时定分辨率），
                // 隐藏图当第 2 帧（点开后看到），强制缩放到外显图尺寸。
                // 注意：QQ 走「图片」方式发送会把动画 WebP 压成静态图（只剩第 1 帧），
                // 要用「文件」方式发送才能保住两帧。
                val webp = withContext(Dispatchers.Default) {
                    WebpDisguise.encode(outer, hidden, firstDurationMs, secondDurationMs)
                }
                val name = "disguise_${System.currentTimeMillis()}${WebpDisguise.EXTENSION}"
                val where = withContext(Dispatchers.IO) {
                    saveToDownloads(name, webp, WebpDisguise.MIME_TYPE)
                }
                val frames = WebpDisguise.countFrames(webp)
                toast(
                    getString(R.string.toast_disguise_done, webp.size / 1024) +
                        " · ${frames}帧\n" + where
                )
            } catch (e: Throwable) {
                toast(
                    getString(R.string.toast_disguise_failed) +
                        "：" + (e.message ?: e.javaClass.simpleName)
                )
            }
        }
    }

    /**
     * 伪装图的解码上限比主图（2400）小：动画 WebP 两帧都要塞进包里，
     * 太大体积会爆，1440 对聊天场景绰绰有余。
     */
    private suspend fun decodeDisguiseBitmap(uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        val local = SourceCache.materialize(applicationContext, uri)
        PictureDecoder.decode(local, maxSize = 1440)
    }

    /** 照 exportAsp 的模式写系统 Downloads，写不进去时落 App 专属目录。 */
    private suspend fun saveToDownloads(name: String, bytes: ByteArray, mime: String): String =
        withContext(Dispatchers.IO) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                }
                val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI
                } else {
                    MediaStore.Files.getContentUri("external")
                }
                val url = contentResolver.insert(collection, values)
                    ?: error("系统没给出文件位置")
                contentResolver.openOutputStream(url)?.use { it.write(bytes) }
                    ?: error("打不开输出流")
                "Download/$name"
            }.getOrElse {
                val dir = getExternalFilesDir(null) ?: filesDir
                val file = File(dir, name)
                file.writeBytes(bytes)
                file.absolutePath
            }
        }

    // endregion

    /** 「导入文字」面板：粘贴或打开 txt，生成图片。 */
    private fun showImportSheet() {
        val sheetBinding = DialogImportTextBinding.inflate(layoutInflater)
        importSheetBinding = sheetBinding

        val dialog = BottomSheetDialog(this)
        dialog.setContentView(sheetBinding.root)
        dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            ?.setBackgroundColor(ContextCompat.getColor(this, R.color.bg_surface_high))
        dialog.setOnDismissListener {
            importSheetBinding = null
            importInfoRefresh?.let { uiHandler.removeCallbacks(it) }
            importInfoRefresh = null
        }

        sheetBinding.importWidthSb.progress = widthToPercent(importOutputWidth)
        sheetBinding.importWidthValueTv.text =
            getString(R.string.import_width_value, importOutputWidth)
        refreshImportInfo(sheetBinding)

        sheetBinding.importEt.doAfterTextChanged { scheduleImportInfo(sheetBinding) }

        sheetBinding.importWidthSb.setOnSeekBarChangeListener(
            object : SimpleSeekBarListener() {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) {
                        return
                    }
                    importOutputWidth = percentToWidth(progress)
                    sheetBinding.importWidthValueTv.text =
                        getString(R.string.import_width_value, importOutputWidth)
                }
            }
        )

        sheetBinding.pasteBtn.clicks {
            val text = TextSource.clipboardText(this)
            if (text.isNullOrBlank()) {
                toast(getString(R.string.toast_clipboard_empty))
            } else {
                sheetBinding.importEt.setText(text)
                sheetBinding.importEt.setSelection(sheetBinding.importEt.text?.length ?: 0)
            }
        }

        sheetBinding.openTxtBtn.clicks {
            // 有的文件管理器不给 .txt 打 text/plain，所以再放宽一层
            openTxtLauncher.launch(arrayOf("text/*", "application/octet-stream"))
        }

        sheetBinding.importClearBtn.clicks {
            sheetBinding.importEt.setText("")
            dialog.dismiss()
        }

        sheetBinding.importImportAspBtn.clicks {
            // 有的文件管理器不给 .asp 认 MIME，放宽到任意类型再靠魔数校验
            openAspLauncher.launch(arrayOf(AspFormat.MIME_TYPE, "application/octet-stream", "*/*"))
        }

        sheetBinding.importRenderBtn.clicks {
            val text = sheetBinding.importEt.text?.toString().orEmpty()
            if (text.isBlank()) {
                toast(getString(R.string.toast_import_empty))
                return@clicks
            }
            dialog.dismiss()
            val mark = applyImportedText(text)
            toast(styleNotice(mark))
        }

        dialog.show()
    }

    /** 把打开的 txt 内容填进导入面板。 */
    private fun loadTxtIntoImportSheet(uri: Uri) {
        lifecycleScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    TextSource.readTextFile(applicationContext, uri)
                }
                val colors = ansiColorCount(text)
                val sheetBinding = importSheetBinding
                if (sheetBinding == null) {
                    // 面板被关掉了也别白读，直接拿去渲染
                    val mark = applyImportedText(text)
                    toast(noticeFor(text, colors) + "\n" + styleNotice(mark))
                    return@launch
                }
                sheetBinding.importEt.setText(text)
                sheetBinding.importEt.setSelection(sheetBinding.importEt.text?.length ?: 0)
                // 带颜色的文件先说一声，用户才知道颜色能还原
                toast(
                    if (colors > 0) {
                        getString(R.string.toast_ansi_detected, colors)
                    } else {
                        getString(R.string.toast_txt_loaded, uri.lastPathSegment ?: "")
                    }
                )
            } catch (e: Throwable) {
                reportError(e, "读取 TXT 文件")
            }
        }
    }

    private fun noticeFor(text: String, colors: Int): String = if (colors > 0) {
        getString(R.string.toast_ansi_detected, colors)
    } else {
        getString(R.string.toast_render_done)
    }

    /** 更新导入面板里的「网格 96×48 · 4608 字符」。 */
    private fun refreshImportInfo(sheetBinding: DialogImportTextBinding) {
        val text = sheetBinding.importEt.text?.toString().orEmpty()
        // 带 ANSI 真彩的字符画能有几百 KB，这种就别边输边解析了
        if (text.length > MAX_LIVE_PARSE_LENGTH) {
            sheetBinding.importInfoTv.text = getString(R.string.import_info_large, text.length)
            return
        }
        sheetBinding.importInfoTv.text = runCatching {
            // 剥掉风格标记行再统计，免得那行注释被当成字符画多算一行/多算宽度
            val grid = AsciiArtConverter.parseAsciiText(StyleMarker.strip(text))
            getString(R.string.import_info, grid.columns, grid.rows, grid.cellCount)
        }.getOrDefault("")
    }

    /** 输入变化后稍等一会儿再统计，避免每敲一个字符都全量解析一遍。 */
    private fun scheduleImportInfo(sheetBinding: DialogImportTextBinding) {
        importInfoRefresh?.let { uiHandler.removeCallbacks(it) }
        val task = Runnable {
            if (importSheetBinding === sheetBinding) {
                refreshImportInfo(sheetBinding)
            }
        }
        importInfoRefresh = task
        uiHandler.postDelayed(task, LIVE_PARSE_DEBOUNCE_MS)
    }

    /** @return 文本里带的 ANSI 颜色数；0 表示没有颜色码（纯字符文本）。 */
    private fun ansiColorCount(text: String): Int =
        runCatching { AnsiText.distinctColorCount(text) }.getOrDefault(0)

    /** 「文字结果」面板：看字符画正文、选文本格式，复制 / 存 TXT / 分享。 */
    private fun showTextOutputSheet() {
        val converted = result
        if (converted?.text.isNullOrEmpty()) {
            toast(getString(R.string.toast_text_empty))
            return
        }
        val sheetBinding = DialogTextOutputBinding.inflate(layoutInflater)

        // 文本预览的字号跟主界面一样，按列数缩到刚好铺满，作为 1× 基准
        val baseTextSizePx = previewTextSizePx(
            converted.columns,
            sheetBinding.textOutputTv.paddingLeft + sheetBinding.textOutputTv.paddingRight
        )
        // 弹窗内的字号倍数：每次打开从 1× 开始，只在本次弹窗生命周期内有效
        var textZoom = 1f
        fun applyTextZoom() {
            sheetBinding.textOutputTv.setTextSize(
                TypedValue.COMPLEX_UNIT_PX,
                (baseTextSizePx * textZoom).coerceAtLeast(1f)
            )
            sheetBinding.textZoomValueTv.text = "${Math.round(textZoom * 100)}%"
        }
        applyTextZoom()

        sheetBinding.textZoomInBtn.clicks {
            textZoom = (textZoom * 1.25f).coerceAtMost(8f)
            applyTextZoom()
        }
        sheetBinding.textZoomOutBtn.clicks {
            textZoom = (textZoom / 1.25f).coerceAtLeast(0.25f)
            applyTextZoom()
        }
        sheetBinding.textZoomResetBtn.clicks {
            textZoom = 1f
            applyTextZoom()
        }

        buildFormatChips(sheetBinding)
        refreshTextOutput(sheetBinding)

        val dialog = BottomSheetDialog(this)
        dialog.setContentView(sheetBinding.root)
        dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            ?.setBackgroundColor(ContextCompat.getColor(this, R.color.bg_surface_high))

        sheetBinding.textCopyBtn.clicks { copyTextOutput() }
        sheetBinding.textSaveBtn.clicks { textForExport()?.let { saveTextFile(it) } }
        sheetBinding.textExportAspBtn.clicks {
            val text = textForExport()
            if (text.isNullOrBlank()) {
                // 没有渲染结果时明确提示，别让按钮看起来"点了没反应"
                toast(getString(R.string.toast_import_empty))
            } else {
                exportAsp(text, options.charLineWidth)
            }
        }
        sheetBinding.textShareBtn.clicks { textForExport()?.let { shareTextFile(it) } }
        sheetBinding.textShareAspBtn.clicks {
            val text = textForExport()
            if (text.isNullOrBlank()) {
                toast(getString(R.string.toast_import_empty))
            } else {
                shareAsp(text, options.charLineWidth)
            }
        }

        dialog.show()
    }

    /** 建三种文本格式的标签。 */
    private fun buildFormatChips(sheetBinding: DialogTextOutputBinding) {
        sheetBinding.textFormatGroup.removeAllViews()
        formatChips.clear()
        // 批量页的结果没留网格，换格式无从下手，只能给纯字符
        val switchable = result?.grid != null
        AnsiTextFormat.entries.forEach { format ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = getString(format.titleRes)
                isCheckable = true
                isClickable = true
                isEnabled = switchable
                setOnClickListener {
                    if (textFormat != format) {
                        textFormat = format
                        AppPrefs.setTextFormat(this@MainActivity, format)
                        refreshTextOutput(sheetBinding)
                    }
                }
            }
            formatChips[format] = chip
            sheetBinding.textFormatGroup.addView(chip)
        }
        formatChips[textFormat]?.isChecked = true
    }

    /** @return 当前结果按当前格式编码出来的文本；没有网格时退回纯字符。 */
    private fun textForFormat(): String? {
        val converted = result ?: return null
        val grid = converted.grid ?: return converted.text
        return AnsiText.encode(grid, textFormat)
    }

    /**
     * @return 用于保存 / 分享 / 复制的文本，正文前埋一行视觉风格标记。
     *
     * 只有真正流出去的文本才带标记；屏幕预览走 [textForFormat]，免得那行注释出现在预览里。
     * 标记里的预设取当前界面实际生效的 [Preset.detect]，格式取 [textFormat]。
     */
    private fun textForExport(): String? {
        val raw = textForFormat() ?: return null
        return StyleMarker.embed(raw, Preset.detect(options), textFormat)
    }

    /** 刷新预览正文、格式说明和体积统计。 */
    private fun refreshTextOutput(sheetBinding: DialogTextOutputBinding) {
        val converted = result ?: return
        // 大图（几十万字符）不要全量编码/着色：那等于把每个格子重新走一遍 ANSI 编码，
        // 主线程会明显卡顿。预览只用前 MAX_PREVIEW_CHARS 个字符，复制/保存/分享仍拿完整文本。
        val plainText = converted.text.orEmpty()
        val totalChars = plainText.length
        val truncated = totalChars > MAX_PREVIEW_CHARS
        val raw = if (truncated) {
            plainText.substring(0, MAX_PREVIEW_CHARS)
        } else {
            textForFormat().orEmpty()
        }
        val preview = if (truncated) {
            // 截断时直接用纯字符预览，避免为半截文本再生成大量 span
            raw
        } else {
            AnsiText.toColorSpans(raw, MAX_PREVIEW_CHARS) ?: raw
        }
        sheetBinding.textOutputTv.text = preview
        sheetBinding.textFormatHintTv.text = getString(hintOf(textFormat))
        // 输出全是 ASCII，字符数就当字节数用
        val size = formatByteSize(totalChars)
        val stats = if (truncated || textFormat == AnsiTextFormat.Plain) {
            getString(R.string.text_format_stats_plain, size)
        } else {
            getString(R.string.text_format_stats, AnsiText.distinctColorCount(raw), size)
        }
        val notice = if (truncated) " · " + getString(R.string.text_output_truncated) else ""
        sheetBinding.textOutputInfoTv.text = getString(
            R.string.text_output_info,
            converted.columns,
            converted.rows,
            converted.charCount
        ) + " · " + stats + notice
    }

    private fun hintOf(format: AnsiTextFormat): Int = when (format) {
        AnsiTextFormat.Plain -> R.string.text_format_hint_plain
        AnsiTextFormat.Palette16 -> R.string.text_format_hint_16
        AnsiTextFormat.TrueColor -> R.string.text_format_hint_true
    }

    private fun formatByteSize(bytes: Int): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    }

    private fun copyTextOutput() {
        val text = textForExport()
        if (text.isNullOrEmpty()) {
            toast(getString(R.string.toast_text_empty))
            return
        }
        if (TextSource.copyToClipboard(this, text, getString(R.string.app_name))) {
            toast(getString(R.string.toast_text_copied))
        } else {
            toast(getString(R.string.toast_copy_failed, "clipboard unavailable"))
        }
    }

    // endregion

    // region 样式面板

    private fun showStyleSheet() {
        val sheetBinding = DialogStyleBinding.inflate(layoutInflater)
        styleSheetBinding = sheetBinding
        buildPresetChips(sheetBinding)
        buildDitherChips(sheetBinding)
        buildOutputFormatChips(sheetBinding)
        buildPreviewBgChips(sheetBinding)

        val dialog = BottomSheetDialog(this)
        dialog.setContentView(sheetBinding.root)
        dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            ?.setBackgroundColor(ContextCompat.getColor(this, R.color.bg_surface_high))
        dialog.setOnDismissListener { styleSheetBinding = null }

        syncStyleSheet(sheetBinding)
        wireStyleSheet(sheetBinding, dialog)
        dialog.show()
    }

    /** 建预设标签，预设列表变了也不用改这里。 */
    private fun buildPresetChips(sheetBinding: DialogStyleBinding) {
        sheetBinding.presetGroup.removeAllViews()
        presetChips.clear()
        Preset.selectablePresets.forEach { preset ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = getString(preset.titleRes)
                isCheckable = true
                isClickable = true
                setOnClickListener { if (!syncingChips) applyPreset(preset) }
            }
            presetChips[preset] = chip
            sheetBinding.presetGroup.addView(chip)
        }
    }

    /**
     * 建「中间色处理」的四个族按钮。
     *
     * 遍历 [DitherFamily] 枚举——以后加一族不用改这里。
     * 短按 = 选该族代表算法；长按 = 弹出该族算法菜单。
     */
    private fun buildDitherChips(sheetBinding: DialogStyleBinding) {
        sheetBinding.ditherGroup.removeAllViews()
        ditherChips.clear()
        DitherFamily.entries.forEach { family ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                isCheckable = true
                isClickable = true
                setOnClickListener {
                    if (!syncingChips) {
                        val algo = ditherChoice[family] ?: family.representative
                        updateOptions { it.copy(dither = algo) }
                    }
                }
                setOnLongClickListener {
                    if (!syncingChips) {
                        showDitherMenu(this, family)
                    }
                    // 消费掉：长按不该再触发短按
                    true
                }
            }
            ditherChips[family] = chip
            sheetBinding.ditherGroup.addView(chip)
        }
    }

    /** 长按族按钮：弹出该族算法列表，单选切换。 */
    private fun showDitherMenu(anchor: Chip, family: DitherFamily) {
        val algorithms = family.algorithms
        if (algorithms.size <= 1) {
            // 「不抖动」只有一个算法，没得选
            toast(getString(R.string.dither_none))
            return
        }
        val popup = PopupMenu(this, anchor)
        // 用一个不可点击的菜单项当标题（setHeaderTitle 在当前 Menu 接口上不可用）
        popup.menu.add(android.view.Menu.NONE, -1, 0, getString(R.string.dither_pick_algo)).isEnabled = false
        algorithms.forEachIndexed { index, algo ->
            popup.menu.add(
                android.view.Menu.NONE,
                index,
                android.view.Menu.NONE,
                getString(algo.titleRes)
            ).isChecked = algo == (ditherChoice[family] ?: family.representative)
        }
        popup.menu.setGroupCheckable(android.view.Menu.NONE, true, true)
        popup.setOnMenuItemClickListener { item ->
            val algo = algorithms.getOrNull(item.itemId)
            if (algo != null && !syncingChips) {
                ditherChoice[family] = algo
                updateOptions { it.copy(dither = algo) }
            }
            true
        }
        popup.show()
    }

    /**
     * 建「输出图片格式」标签。
     *
     * 直接遍历 [OutputFormat] 的枚举项，以后加一种格式不用回来改这里。
     *
     * 注意它**不改渲染参数**——格式只影响导出时的编码方式，
     * 所以选中之后**不需要重新转换**，直接存进 [AppPrefs] 即可。
     */
    private fun buildOutputFormatChips(sheetBinding: DialogStyleBinding) {
        sheetBinding.outputFormatGroup.removeAllViews()
        outputFormatChips.clear()
        OutputFormat.entries.forEach { format ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = getString(format.titleRes)
                isCheckable = true
                isClickable = true
                setOnClickListener {
                    if (!syncingChips) {
                        AppPrefs.setOutputFormat(this@MainActivity, format)
                    }
                }
            }
            outputFormatChips[format] = chip
            sheetBinding.outputFormatGroup.addView(chip)
        }
    }

    /** 建 HTML 文本预览背景的四个标签。点一下即存偏好并刷新预览。 */
    private fun buildPreviewBgChips(sheetBinding: DialogStyleBinding) {
        sheetBinding.previewBgGroup.removeAllViews()
        previewBgChips.clear()
        PreviewBackground.entries.forEach { background ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = getString(background.titleRes)
                isCheckable = true
                isClickable = true
                setOnClickListener {
                    if (!syncingChips) {
                        setPreviewBackground(background)
                        if (textMode) {
                            // 文本预览的颜色来自已生成的 grid，与背景无关；
                            // 只注入一条 CSS，不重转、不重编码那份大数组。
                            pushHtmlBg()
                        } else {
                            // 图片模式的 bitmap 按背景渲染，必须重转一次。
                            reschedule(0L)
                            result?.let { renderResult(it) }
                        }
                    }
                }
            }
            previewBgChips[background] = chip
            sheetBinding.previewBgGroup.addView(chip)
        }
    }

    /** 把面板上的操作接回参数，改完立刻重新转换。 */
    private fun wireStyleSheet(sheetBinding: DialogStyleBinding, dialog: BottomSheetDialog) {
        sheetBinding.charWidthSb.setOnSeekBarChangeListener(
            object : SimpleSeekBarListener() {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) {
                        return
                    }
                    val width = AsciiArtOptions.percentToCharLineWidth(progress)
                    sheetBinding.charWidthValueTv.text =
                        getString(R.string.settings_char_width_value, width)
                    updateOptions { it.copy(charLineWidth = width) }
                }

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    // 拖到超过「最大可用列数」时提个醒：格子会不足 1 像素，
                    // 或者被内存预算等比缩小——不说清楚用户只会觉得"图被压扁了"。
                    val limit = maxUsefulColumnsNow()
                    if (limit > 0 && options.charLineWidth > limit) {
                        toast(getString(R.string.toast_width_over_limit, limit))
                    }
                }
            }
        )

        sheetBinding.colorFillSb.setOnSeekBarChangeListener(
            object : SimpleSeekBarListener() {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) {
                        return
                    }
                    sheetBinding.colorFillValueTv.text =
                        getString(R.string.settings_color_fill_value, progress)
                    updateOptions { it.copy(colorFillRate = progress / 100.0f) }
                }
            }
        )

        sheetBinding.blocksOnlySw.setOnCheckedChangeListener { _, checked ->
            if (!syncingSheet) {
                updateOptions { it.copy(blocksOnly = checked) }
                // 色块模式下有一批开关不再参与运算，当场置灰，免得用户点了没反应
                syncBlocksOnlyUi(sheetBinding)
            }
        }
        sheetBinding.pc98Sw.setOnCheckedChangeListener { _, checked ->
            if (!syncingSheet) {
                updateOptions { it.copy(pc98Palette = checked) }
                // 中间色处理、调色板都只在 16 色模式下才有意义，跟着开关走
                syncPc98Ui(sheetBinding)
            }
        }
        sheetBinding.paletteBtn.clicks { showPaletteDialog() }

        // 图像旋转：从工具栏移进样式面板，单击 +90°、复位回 0°，都作用在源图上
        sheetBinding.styleRotateBtn.clicks { rotateSource() }
        sheetBinding.styleRotateResetBtn.clicks { resetSourceRotation() }

        // 数字点一下就能直接敲——拖滑杆很难精确停在某个值上
        sheetBinding.charWidthValueTv.clicks { showCharWidthInput() }

        // 常用宽度：短按套用，长按改值；值写进偏好，重启不丢
        refreshQuickWidthButtons(sheetBinding)
        sheetBinding.widthQuick1.clicks { applyQuickWidth(1) }
        sheetBinding.widthQuick2.clicks { applyQuickWidth(2) }
        sheetBinding.widthQuick1.setOnLongClickListener {
            showQuickWidthInput(1)
            true
        }
        sheetBinding.widthQuick2.setOnLongClickListener {
            showQuickWidthInput(2)
            true
        }
        sheetBinding.colorFillValueTv.clicks { showColorFillInput() }
        sheetBinding.charReverseSw.setOnCheckedChangeListener { _, checked ->
            if (!syncingSheet) updateOptions { it.copy(reverseChar = checked) }
        }
        sheetBinding.colorReverseSw.setOnCheckedChangeListener { _, checked ->
            if (!syncingSheet) updateOptions { it.copy(reverseColor = checked) }
        }
        sheetBinding.keepColorSw.setOnCheckedChangeListener { _, checked ->
            if (!syncingSheet) updateOptions { it.copy(keepImageColor = checked) }
        }
        sheetBinding.monospaceSw.setOnCheckedChangeListener { _, checked ->
            if (!syncingSheet) updateOptions { it.copy(useMonospaceFont = checked) }
        }
        sheetBinding.textModeSw.setOnCheckedChangeListener { _, checked ->
            if (!syncingSheet) {
                textMode = checked
                result?.let { renderResult(it) }
            }
        }

        sheetBinding.resetBtn.setOnClickListener {
            // 「恢复默认」= 回到出厂状态，模式开关也一起复位
            updateOptions { Preset.default.applyTo(it).copy(blocksOnly = false) }
            // 输出格式也复位（它就摆在这个面板里，不复位会让人以为没生效）
            AppPrefs.setOutputFormat(this, OutputFormat.default)
            styleSheetBinding?.let { syncStyleSheet(it) }
        }
        sheetBinding.doneBtn.setOnClickListener { dialog.dismiss() }
    }

    /** 改参数 → 同步面板高亮 → 防抖重转。 */
    private fun updateOptions(update: (AsciiArtOptions) -> AsciiArtOptions) {
        options = update(options)
        styleSheetBinding?.let { sheet ->
            val current = Preset.detect(options)
            syncPresetChips(sheet, current)
        }
        reschedule(CONVERT_DEBOUNCE_MS)
    }

    private fun applyPreset(preset: Preset) {
        options = preset.applyTo(options)
        // 背景跟随预设联动：报纸→白，其余→纯黑（用户仍可在 chip 组手动覆盖）
        setPreviewBackground(PreviewBackground.recommendedFor(preset))
        styleSheetBinding?.let { syncStyleSheet(it) }
        reschedule(0L)
    }

    /** 统一入口：改预览背景内存值 + 偏好，并同步面板高亮。 */
    private fun setPreviewBackground(background: PreviewBackground) {
        if (previewBackground == background) return
        previewBackground = background
        AppPrefs.setPreviewBackground(this, background)
        styleSheetBinding?.let { syncPreviewBgChips(it, background) }
    }

    /**
     * 参数变了要重出一遍结果。
     *
     * 图片源重新解码转换，文字源直接拿原文重新渲染 —— 走错路的话，
     * 导入文字之后改样式会毫无反应。
     */
    private fun reschedule(delayMs: Long) {
        if (sourceIsText) {
            scheduleImportRender(delayMs)
        } else {
            scheduleConvert(delayMs)
        }
    }

    /** 把当前参数刷到面板控件上。 */
    private fun syncStyleSheet(sheetBinding: DialogStyleBinding) {
        syncingSheet = true
        try {
            syncPresetChips(sheetBinding, Preset.detect(options))

            sheetBinding.charWidthSb.progress = options.charLineWidthInPercent()
            sheetBinding.charWidthValueTv.text =
                getString(R.string.settings_char_width_value, options.charLineWidth)

            sheetBinding.colorFillSb.progress = options.colorFillRateInPercent()
            sheetBinding.colorFillValueTv.text =
                getString(R.string.settings_color_fill_value, options.colorFillRateInPercent())

            sheetBinding.charReverseSw.isChecked = options.reverseChar
            sheetBinding.colorReverseSw.isChecked = options.reverseColor
            sheetBinding.keepColorSw.isChecked = options.keepImageColor
            sheetBinding.monospaceSw.isChecked = options.useMonospaceFont
            sheetBinding.blocksOnlySw.isChecked = options.blocksOnly
            sheetBinding.pc98Sw.isChecked = options.pc98Palette
            sheetBinding.textModeSw.isChecked = textMode
            syncDitherChips(sheetBinding, options.dither)
            syncOutputFormatChips(sheetBinding, AppPrefs.outputFormat(this))
            syncPreviewBgChips(sheetBinding, previewBackground)
            syncPc98Ui(sheetBinding)
            syncBlocksOnlyUi(sheetBinding)
            syncRotationUi(sheetBinding)
        } finally {
            syncingSheet = false
        }
    }

    private fun syncDitherChips(sheetBinding: DialogStyleBinding, current: DitherMode) {
        syncingChips = true
        try {
            // 记住当前算法，长按菜单下次打开时才知道该勾哪一个
            ditherChoice[current.family] = current
            // 更新每个族按钮的标签：族名 · 该族当前算法。
            // 只有一个算法的族（不抖动）不显示"· 算法"后缀，免得成了"不抖动 · 不抖动"。
            ditherChips.forEach { (family, chip) ->
                chip.text = if (family.algorithms.size == 1) {
                    getString(family.titleRes)
                } else {
                    val algo = ditherChoice[family] ?: family.representative
                    getString(
                        R.string.dither_chip_label,
                        getString(family.titleRes),
                        getString(algo.titleRes)
                    )
                }
            }
            val chip = ditherChips[current.family]
            if (chip != null) {
                sheetBinding.ditherGroup.check(chip.id)
            } else {
                sheetBinding.ditherGroup.clearCheck()
            }
        } finally {
            syncingChips = false
        }
    }

    /** 把「输出图片格式」的选中态刷到标签上。 */
    private fun syncOutputFormatChips(sheetBinding: DialogStyleBinding, current: OutputFormat) {
        syncingChips = true
        try {
            val chip = outputFormatChips[current]
            if (chip != null) {
                sheetBinding.outputFormatGroup.check(chip.id)
            } else {
                sheetBinding.outputFormatGroup.clearCheck()
            }
        } finally {
            syncingChips = false
        }
    }

    private fun syncPreviewBgChips(
        sheetBinding: DialogStyleBinding,
        current: PreviewBackground
    ) {
        syncingChips = true
        try {
            val chip = previewBgChips[current]
            if (chip != null) {
                sheetBinding.previewBgGroup.check(chip.id)
            } else {
                sheetBinding.previewBgGroup.clearCheck()
            }
        } finally {
            syncingChips = false
        }
    }

    /**
     * 16 色模式没开时，「中间色处理」和「调色板」都无从谈起，一起置灰。
     *
     * 注意别和 [syncBlocksOnlyUi] 打架：两边动的控件不重叠——
     * 色块模式管字符相关的开关，这里管调色板相关的，PC-98 预设两个都开，正好互不干扰。
     */
    private fun syncPc98Ui(sheetBinding: DialogStyleBinding) {
        val enabled = options.pc98Palette
        val alpha = if (enabled) 1.0f else DISABLED_ALPHA
        // ChipGroup 的 isEnabled 管不到里面的 Chip——必须逐个关，
        // 不然置灰了照样能点，点了还看不出效果（因为算的时候压根没用上）
        ditherChips.values.forEach { it.isEnabled = enabled }
        sheetBinding.ditherGroup.alpha = alpha
        sheetBinding.paletteBtn.isEnabled = enabled
        sheetBinding.paletteBtn.alpha = alpha
        sheetBinding.paletteSummaryTv.alpha = alpha
        sheetBinding.paletteSummaryTv.text = paletteSummary()
    }

    /** @return 调色板当前是自动取色还是自己调的，和调了几个色。 */
    private fun paletteSummary(): String {
        val custom = options.customPalette
        return if (custom == null || custom.size < 2) {
            getString(R.string.palette_summary_auto)
        } else {
            getString(R.string.palette_summary_custom, custom.size)
        }
    }

    /**
     * 色块模式下有一批参数不参与运算（没有字符可画，配色也不该被"单色"掐掉），
     * 把它们置灰——用户点了没反应比按钮不可用更让人困惑。
     */
    private fun syncBlocksOnlyUi(sheetBinding: DialogStyleBinding) {
        val enabled = !options.blocksOnly
        val alpha = if (enabled) 1.0f else DISABLED_ALPHA
        listOf(
            sheetBinding.charReverseSw,
            sheetBinding.colorReverseSw,
            sheetBinding.keepColorSw,
            sheetBinding.monospaceSw
        ).forEach { switch ->
            switch.isEnabled = enabled
            (switch.parent as? View)?.alpha = alpha
        }
        sheetBinding.colorFillSb.isEnabled = enabled
        sheetBinding.colorFillSb.alpha = alpha
        // 这个数字现在是可点的，置灰了还留着能点就说不通了
        sheetBinding.colorFillValueTv.isEnabled = enabled
        sheetBinding.colorFillValueTv.alpha = alpha
    }

    private fun syncPresetChips(sheetBinding: DialogStyleBinding, current: Preset) {
        syncingChips = true
        try {
            val chip = presetChips[current]
            if (chip != null) {
                sheetBinding.presetGroup.check(chip.id)
            } else {
                sheetBinding.presetGroup.clearCheck()
            }
        } finally {
            syncingChips = false
        }
    }

    /** 只关心进度变化的 SeekBar 监听器，省得写一堆空方法。 */
    private abstract class SimpleSeekBarListener : SeekBar.OnSeekBarChangeListener {
        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
        override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
    }

    /**
     * 当前这张图能用的最大列数；没有图就返回 0（表示"不限制"）。
     *
     * = min(原图像素宽, 内存预算允许的列数)，见 [AsciiArtConverter.maxUsefulColumns]。
     */
    private fun maxUsefulColumnsNow(): Int {
        if (sourceWidth <= 0 || sourceHeight <= 0) return 0
        return AsciiArtConverter.maxUsefulColumns(sourceWidth, sourceHeight)
    }

    // endregion

    // region 数字直输

    /**
     * 点数字直接敲，比拖滑杆精确。
     *
     * 输入不合法（空、非数字、超范围）就弹一句提示、**不动**当前值——
     * 用户边删边打的过程中必然是空字符串，不能因为一个中间态就把已经调好的参数清掉。
     *
     * [hintText] 收的是拼好的文本而不是资源 id：带参和不带参的提示混在一个函数里，
     * 很容易写出"没有占位符的串却传了两个实参"这种没意义还埋雷的调用。
     *
     * 参数名刻意不叫 `hint`：`apply` 块里 EditText 自己就有个 `hint` 属性，
     * 同名的话 `this.hint = hint` 会变成自我赋值，提示文字根本显示不出来。
     */
    private fun showNumberInput(
        @StringRes titleRes: Int,
        hintText: String,
        min: Int,
        max: Int,
        current: Int,
        onAccept: (Int) -> Unit
    ) = showNumberInputText(getString(titleRes), hintText, min, max, current, onAccept)

    private fun showNumberInputText(
        title: String,
        hintText: String,
        min: Int,
        max: Int,
        current: Int,
        onAccept: (Int) -> Unit
    ) {
        val density = resources.displayMetrics.density
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(current.toString())
            hint = hintText
            setPadding(
                (density * 4).toInt(),
                (density * 12).toInt(),
                (density * 4).toInt(),
                (density * 12).toInt()
            )
            selectAll()
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((density * 20).toInt(), (density * 4).toInt(), (density * 20).toInt(), 0)
            addView(
                input,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.settings_done) { _, _ ->
                val value = input.text.toString().trim().toIntOrNull()
                if (value == null || value < min || value > max) {
                    toast(getString(R.string.input_out_of_range, min, max))
                } else {
                    onAccept(value)
                }
            }
            .show()
    }

    private fun showCharWidthInput() {
        showNumberInput(
            titleRes = R.string.input_title_char_width,
            hintText = getString(
                R.string.input_hint_char_width,
                AsciiArtConverter.MIN_CHAR_LINE_WIDTH,
                AsciiArtConverter.MAX_CHAR_LINE_WIDTH
            ),
            min = AsciiArtConverter.MIN_CHAR_LINE_WIDTH,
            max = AsciiArtConverter.MAX_CHAR_LINE_WIDTH,
            current = options.charLineWidth
        ) { width ->
            updateOptions { it.copy(charLineWidth = width) }
            // 滑杆和数字都拉齐——只改一处的话，关掉面板再打开会看到滑杆在别的位置
            styleSheetBinding?.let { sheet ->
                sheet.charWidthSb.progress = options.charLineWidthInPercent()
                sheet.charWidthValueTv.text =
                    getString(R.string.settings_char_width_value, options.charLineWidth)
            }
        }
    }

    /** 把「常用宽度」两个按钮的文字同步成当前保存的数值。 */
    private fun refreshQuickWidthButtons(sheet: DialogStyleBinding) {
        sheet.widthQuick1.text =
            getString(R.string.settings_quick_width_value, AppPrefs.quickWidth(this, 1))
        sheet.widthQuick2.text =
            getString(R.string.settings_quick_width_value, AppPrefs.quickWidth(this, 2))
        // 「原始大小」：字符宽度取这张图的**最大可用列数**
        //   = min(原图像素宽, 内存预算允许的列数)
        // 超过原图像素宽每格不足 1 像素（画面会糊），超过预算则会被等比缩小——
        // 两个约束都算进去，才是真正能用的最大值。
        sheet.widthOriginal.setOnClickListener {
            if (sourceWidth <= 0) {
                toast(getString(R.string.toast_no_image))
                return@setOnClickListener
            }
            val target = AsciiArtConverter.maxUsefulColumns(sourceWidth, sourceHeight)
            updateOptions { it.copy(charLineWidth = target) }
            sheet.charWidthSb.progress = options.charLineWidthInPercent()
            sheet.charWidthValueTv.text =
                getString(R.string.settings_char_width_value, options.charLineWidth)
            if (target < sourceWidth) {
                // 原图太长/太高，预算把列数压下来了，说清楚免得以为按钮失灵
                toast(getString(R.string.toast_width_limited, target))
            }
        }
    }

    /** 短按常用宽度：直接套用。 */
    private fun applyQuickWidth(slot: Int) {
        val width = AppPrefs.quickWidth(this, slot)
        updateOptions { it.copy(charLineWidth = width) }
        styleSheetBinding?.let { sheet ->
            sheet.charWidthSb.progress = options.charLineWidthInPercent()
            sheet.charWidthValueTv.text =
                getString(R.string.settings_char_width_value, options.charLineWidth)
        }
    }

    /**
     * 长按常用宽度：改这个按钮自己的值。
     *
     * 改完立刻落盘（[AppPrefs.setQuickWidth]），所以关掉程序再进来还是这个数；
     * 同时直接套用一次，省得用户还要再点一下。
     */
    private fun showQuickWidthInput(slot: Int) {
        showNumberInputText(
            title = getString(R.string.input_title_quick_width, slot),
            hintText = getString(
                R.string.input_hint_char_width,
                AsciiArtConverter.MIN_CHAR_LINE_WIDTH,
                AsciiArtConverter.MAX_CHAR_LINE_WIDTH
            ),
            min = AsciiArtConverter.MIN_CHAR_LINE_WIDTH,
            max = AsciiArtConverter.MAX_CHAR_LINE_WIDTH,
            current = AppPrefs.quickWidth(this, slot)
        ) { width ->
            AppPrefs.setQuickWidth(this, slot, width)
            styleSheetBinding?.let { refreshQuickWidthButtons(it) }
            applyQuickWidth(slot)
        }
    }

    private fun showColorFillInput() {
        showNumberInput(
            titleRes = R.string.input_title_color_fill,
            hintText = getString(R.string.input_hint_color_fill),
            min = 0,
            max = 100,
            current = options.colorFillRateInPercent()
        ) { percent ->
            updateOptions { it.copy(colorFillRate = percent / 100.0f) }
            styleSheetBinding?.let { sheet ->
                sheet.colorFillSb.progress = options.colorFillRateInPercent()
                sheet.colorFillValueTv.text =
                    getString(R.string.settings_color_fill_value, options.colorFillRateInPercent())
            }
        }
    }

    // endregion

    // region 调色板面板

    /**
     * 调色板面板：16 个色块 + 每通道一根滑杆（0..15 级）。
     *
     * 起始色优先用用户自己调过的那套；没调过就拿画面**自动取出来的那 16 色**当起点——
     * 让用户以"眼前实际用的颜色"为基准微调，比从一套不相干的预设开始靠谱得多。
     * 全部改动先在本地副本上做，点「确定」才写回参数，中途退出一律不生效。
     */
    private fun showPaletteDialog() {
        val sheetBinding = DialogPaletteBinding.inflate(layoutInflater)
        val dialog = BottomSheetDialog(this)
        dialog.setContentView(sheetBinding.root)
        dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            ?.setBackgroundColor(ContextCompat.getColor(this, R.color.bg_surface_high))
        dialog.setOnDismissListener { swatchViews.clear() }

        editingPalette = seedPalette().toMutableList()
        editingSwatch = 0
        sheetBinding.paletteHintTv.text = getString(R.string.palette_hint, editingPalette.size)

        buildPaletteSwatches(sheetBinding)
        buildBuiltinChips(sheetBinding)
        wirePaletteEditor(sheetBinding, dialog)
        dialog.show()
    }

    /** @return 面板打开时的 16 个起始色。 */
    private fun seedPalette(): List<Int> {
        options.customPalette?.takeIf { it.size >= 2 }?.let { custom ->
            return fillTo16(custom)
        }
        result?.grid?.palette?.takeIf { it.size >= 2 }?.let { auto ->
            return fillTo16(auto.toList())
        }
        // 还没转过图：退回内置第一套，好歹有个能看能改的起点
        return Pc98Quantizer.BUILT_IN.first().second.toList()
    }

    /** 把不足 16 个的调色板补齐到 16（末色重复填），面板固定摆 16 个格子。 */
    private fun fillTo16(colors: List<Int>): List<Int> =
        List(Pc98Quantizer.PALETTE_SIZE) { index -> colors.getOrElse(index) { colors.last() } }

    /** 铺 16 个色块（4 列 × 4 行），点一下选中。 */
    private fun buildPaletteSwatches(sheetBinding: DialogPaletteBinding) {
        sheetBinding.swatchGrid.removeAllViews()
        swatchViews.clear()
        val density = resources.displayMetrics.density
        val size = (density * 34).toInt()
        val margin = (density * 4).toInt()
        for (index in editingPalette.indices) {
            val swatch = View(this).apply { clicks { selectSwatch(sheetBinding, index) } }
            val params = GridLayout.LayoutParams().apply {
                width = size
                height = size
                setMargins(margin, margin, margin, margin)
                columnSpec = GridLayout.spec(index % PALETTE_COLUMNS)
                rowSpec = GridLayout.spec(index / PALETTE_COLUMNS)
            }
            swatchViews.add(swatch)
            sheetBinding.swatchGrid.addView(swatch, params)
        }
        refreshSwatches()
    }

    /**
     * 重画色块的底色和描边。
     *
     * 选中态必须画一圈描边——黑块和深色背景糊在一起的时候，
     * 光看色块本身分不出哪个被选中了。
     */
    private fun refreshSwatches() {
        val density = resources.displayMetrics.density
        val accent = ContextCompat.getColor(this, R.color.accent)
        val divider = ContextCompat.getColor(this, R.color.divider)
        swatchViews.forEachIndexed { index, view ->
            val selected = index == editingSwatch
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = density * 6f
                setColor(editingPalette.getOrElse(index) { Color.BLACK })
                setStroke((density * (if (selected) 3f else 1f)).toInt(), if (selected) accent else divider)
            }
        }
    }

    /** 内置的那几套 16 色，点一下整盘换掉，换完还能接着用滑杆微调。 */
    private fun buildBuiltinChips(sheetBinding: DialogPaletteBinding) {
        sheetBinding.builtinGroup.removeAllViews()
        Pc98Quantizer.BUILT_IN.forEach { (name, palette) ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = name
                isCheckable = true
                isClickable = true
                setOnClickListener {
                    editingPalette = palette.toMutableList()
                    editingSwatch = 0
                    buildPaletteSwatches(sheetBinding)
                    syncChannelSliders(sheetBinding)
                }
            }
            sheetBinding.builtinGroup.addView(chip)
        }
    }

    private fun wirePaletteEditor(sheetBinding: DialogPaletteBinding, dialog: BottomSheetDialog) {
        listOf(sheetBinding.rSb to 0, sheetBinding.gSb to 1, sheetBinding.bSb to 2)
            .forEach { (slider, channel) ->
                slider.setOnSeekBarChangeListener(object : SimpleSeekBarListener() {
                    override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (!fromUser) {
                            return
                        }
                        setPaletteChannel(channel, progress)
                        refreshSwatches()
                        syncChannelSliders(sheetBinding)
                    }
                })
            }

        sheetBinding.paletteAutoBtn.clicks {
            // 「自动取色」= 清掉自定义，回到按画面中位切分
            updateOptions { it.copy(customPalette = null) }
            styleSheetBinding?.let { syncStyleSheet(it) }
            dialog.dismiss()
        }
        sheetBinding.paletteDoneBtn.clicks {
            updateOptions { it.copy(customPalette = editingPalette.toList()) }
            styleSheetBinding?.let { syncStyleSheet(it) }
            dialog.dismiss()
        }

        selectSwatch(sheetBinding, 0)
    }

    private fun selectSwatch(sheetBinding: DialogPaletteBinding, index: Int) {
        if (editingPalette.isEmpty()) {
            return
        }
        editingSwatch = index.coerceIn(0, editingPalette.lastIndex)
        refreshSwatches()
        syncChannelSliders(sheetBinding)
    }

    /** 改当前选中色的某一个通道（[channel] 0/1/2 = 红/绿/蓝）。 */
    private fun setPaletteChannel(channel: Int, level: Int) {
        if (editingSwatch !in editingPalette.indices) {
            return
        }
        val value = level.coerceIn(0, Pc98Quantizer.CHANNEL_LEVELS - 1) * Pc98Quantizer.CHANNEL_STEP
        val current = editingPalette[editingSwatch]
        editingPalette[editingSwatch] = when (channel) {
            0 -> Color.rgb(value, Color.green(current), Color.blue(current))
            1 -> Color.rgb(Color.red(current), value, Color.blue(current))
            else -> Color.rgb(Color.red(current), Color.green(current), value)
        }
    }

    /** 把当前选中色的三个通道刷到滑杆和数值文案上。 */
    private fun syncChannelSliders(sheetBinding: DialogPaletteBinding) {
        val color = editingPalette.getOrElse(editingSwatch) { Color.BLACK }
        // 量化后的值必是 17 的倍数，除掉就是 0..15 的级数
        val red = Color.red(color) / Pc98Quantizer.CHANNEL_STEP
        val green = Color.green(color) / Pc98Quantizer.CHANNEL_STEP
        val blue = Color.blue(color) / Pc98Quantizer.CHANNEL_STEP
        // 先设进度（fromUser=false 不会回调），再刷文案
        sheetBinding.rSb.progress = red
        sheetBinding.gSb.progress = green
        sheetBinding.bSb.progress = blue
        sheetBinding.rValueTv.text = getString(R.string.palette_channel, "R", red, Color.red(color))
        sheetBinding.gValueTv.text = getString(R.string.palette_channel, "G", green, Color.green(color))
        sheetBinding.bValueTv.text = getString(R.string.palette_channel, "B", blue, Color.blue(color))
    }

    // endregion

    // region 保存 / 复制 / 分享

    private fun baseName(): String = sourceName ?: "ascii"

    /**
     * 存图。
     *
     * 编码格式取设置面板里选的那一个——**存图、分享、批量保存共用同一份设置**，
     * 所以批量页不需要另设一项。
     */
    private fun saveImageFile() {
        val converted = result
        if (converted == null) {
            toast(getString(R.string.toast_no_image))
            return
        }
        val format = AppPrefs.outputFormat(this)
        withStoragePermission {
            lifecycleScope.launch {
                try {
                    val saved = withContext(Dispatchers.IO) {
                        AsciiArtExporter.saveImage(
                            applicationContext,
                            converted.bitmap,
                            baseName(),
                            format
                        )
                    }
                    toast(getString(R.string.toast_saved, saved.readablePath))
                } catch (e: Throwable) {
                    toast(getString(R.string.toast_save_failed, e.message ?: e.javaClass.simpleName))
                }
            }
        }
    }

    private fun saveTextFile(text: String) {
        withStoragePermission {
            lifecycleScope.launch {
                try {
                    val saved = withContext(Dispatchers.IO) {
                        AsciiArtExporter.saveText(applicationContext, text, baseName())
                    }
                    toast(getString(R.string.toast_text_saved, saved.readablePath))
                } catch (e: Throwable) {
                    reportError(e, "保存 TXT")
                }
            }
        }
    }

    /** 把字符画当 .txt 分享出去，走 cache + FileProvider，不需要权限。 */
    private fun shareTextFile(text: String) {
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    AsciiArtExporter.writeTextToCache(applicationContext, text, baseName())
                }
                val intent = AsciiArtExporter.createShareIntent(
                    this@MainActivity,
                    file,
                    AsciiArtExporter.TEXT_MIME_TYPE
                )
                startActivity(Intent.createChooser(intent, getString(R.string.text_share)))
            } catch (e: Throwable) {
                reportError(e, "分享 TXT")
            }
        }
    }

    /**
     * 把字符画编码成 .asp 当文件分享出去，走 cache + FileProvider，不需要权限。
     * 接收方如果是本 App，会凭 intent-filter 自动解压导入（见 [handleIntent]）。
     */
    private fun shareAsp(text: String, columns: Int) {
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val encoded = AspFormat.encode(text, columns)
                    val out = File(
                        AsciiArtExporter.exportCacheDir(applicationContext),
                        "ascii_${System.currentTimeMillis()}${AspFormat.EXTENSION}"
                    )
                    out.writeBytes(encoded.bytes)
                    out
                }
                val intent = AsciiArtExporter.createShareIntent(
                    this@MainActivity,
                    file,
                    AspFormat.MIME_TYPE
                )
                startActivity(Intent.createChooser(intent, getString(R.string.text_share_asp)))
            } catch (e: Throwable) {
                reportError(e, "分享 ASP")
            }
        }
    }

    private fun shareResult() {
        val converted = result
        if (converted == null) {
            toast(getString(R.string.toast_no_result))
            return
        }
        // 分享走 cache 目录 + FileProvider，不需要任何权限
        // 格式同样跟设置走——分享出去的和存进相册的是同一个格式
        val format = AppPrefs.outputFormat(this)
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    AsciiArtExporter.writeImageToCache(
                        applicationContext,
                        converted.bitmap,
                        baseName(),
                        format
                    )
                }
                val intent = AsciiArtExporter.createShareIntent(
                    this@MainActivity,
                    file,
                    format.mimeType
                )
                startActivity(
                    Intent.createChooser(intent, getString(R.string.main_share))
                )
            } catch (e: Throwable) {
                toast(getString(R.string.toast_save_failed, e.message ?: e.javaClass.simpleName))
            }
        }
    }

    private fun showAbout() {
        val version = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "1.0.0"
        // 把"存的语言"和"界面实际用的语言"都列出来，
        // 以后再出现"选了中文还是英文"，看这行就知道是哪一段没生效
        val setting = AppLanguage.load(this)
        val actual = resources.configuration.locales[0].toLanguageTag()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.about_title)
            .setMessage(
                getString(R.string.about_message, version) + "\n\n" +
                    getString(
                        R.string.about_language,
                        getString(setting.labelRes),
                        actual
                    ) + "\n\n" +
                    getString(R.string.about_source, UpdateChecker.SOURCE_URL) + "\n\n" +
                    getString(R.string.about_asp_format) + "\n\n" +
                    getString(R.string.qr_about_third_party)
            )
            .setPositiveButton(R.string.about_ok, null)
            .setNeutralButton(R.string.about_open_source) { _, _ ->
                openUrl(UpdateChecker.SOURCE_URL)
            }
            .show()
    }

    /** 用浏览器打开外部链接；没有浏览器时给个提示而不是崩。 */
    private fun openUrl(url: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            toast(url)
        }
    }

    /**
     * 点「检测更新」菜单项：切换开关状态并持久化。
     * 开启时立即检测一次并展示结果；关闭时只给个提示，不再联网。
     */
    private fun toggleCheckUpdate(item: android.view.MenuItem) {
        val enabling = !AppPrefs.checkUpdateOnStart(this)
        AppPrefs.setCheckUpdateOnStart(this, enabling)
        item.isChecked = enabling
        // 标题要跟着变，否则点了看不到任何反馈
        item.title = getString(
            if (enabling) R.string.menu_check_update_on else R.string.menu_check_update_off
        )
        toast(getString(if (enabling) R.string.update_switch_on else R.string.update_switch_off))
        if (enabling) {
            performUpdateCheck(showResult = true)
        }
    }

    /** 初始化菜单里「检测更新」的勾选态与标题（标题直接显示开/关）。 */
    private fun syncCheckUpdateMenuItem(menu: android.view.Menu) {
        val enabled = AppPrefs.checkUpdateOnStart(this)
        menu.findItem(R.id.action_check_update)?.apply {
            isChecked = enabled
            title = getString(
                if (enabled) R.string.menu_check_update_on else R.string.menu_check_update_off
            )
        }
    }

    /** 点「二维码传其他文件」菜单项：切换并持久化，默认关时只收发当前显示的图。 */
    private fun toggleTransferAny(item: android.view.MenuItem) {
        val enabling = !AppPrefs.decimenAnyFiles(this)
        AppPrefs.setDecimenAnyFiles(this, enabling)
        item.isChecked = enabling
        item.title = getString(
            if (enabling) R.string.qr_any_files_on else R.string.qr_any_files_off
        )
        toast(
            getString(
                if (enabling) R.string.qr_any_files_switch_on else R.string.qr_any_files_switch_off
            )
        )
        decimenTransfer?.applyAnyFilesUi()
    }

    /** 初始化菜单里「二维码传其他文件」的勾选态与标题。 */
    private fun syncTransferAnyMenuItem(menu: android.view.Menu) {
        val enabled = AppPrefs.decimenAnyFiles(this)
        menu.findItem(R.id.action_transfer_any)?.apply {
            isChecked = enabled
            title = getString(
                if (enabled) R.string.qr_any_files_on else R.string.qr_any_files_off
            )
        }
    }

    /**
     * 真正执行检测。
     *
     * @param showResult true = 无论结果都弹窗（手动开启时）；false = 仅发现有新版本才提示（启动自动检测）
     */
    private fun performUpdateCheck(showResult: Boolean) {
        toast(getString(R.string.update_checking))
        val current = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "1.0.0"
        UpdateChecker.check(this, current) { result ->
            if (result == null) {
                if (showResult) {
                    toast(getString(R.string.update_failed))
                }
                return@check
            }
            when {
                result.hasUpdate -> {
                    val notes = result.notes.trim()
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.update_available_title)
                        .setMessage(
                            getString(
                                R.string.update_available_message,
                                current,
                                result.version ?: "?",
                                notes
                            )
                        )
                        .setPositiveButton(R.string.update_open) { _, _ ->
                            openUrl(UpdateChecker.RELEASES_URL)
                        }
                        .setNegativeButton(R.string.action_cancel, null)
                        .show()
                }
                showResult -> toast(
                    getString(R.string.update_none, result.version ?: current)
                )
            }
        }
    }

    /**
     * 调起拍照。
     *
     * 关键在 [grantCaptureUri]：**必须在启动之前把 Uri 权限显式授出去**，
     * 否则相机拿到 `content://…fileprovider/…` 却没有写权限，拍完什么都不写。
     */
    private fun launchCamera() {
        try {
            val file = AsciiArtExporter.newCaptureFile(this)
            val uri = AsciiArtExporter.uriForFile(this, file)
            val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                .putExtra(MediaStore.EXTRA_OUTPUT, uri)
                .addFlags(CAPTURE_GRANT_FLAGS)
            if (intent.resolveActivity(packageManager) == null) {
                throw ActivityNotFoundException("没有应用能处理 ACTION_IMAGE_CAPTURE")
            }
            grantCaptureUri(uri)
            pendingCaptureFile = file
            captureLauncher.launch(intent)
        } catch (e: Throwable) {
            pendingCaptureFile = null
            toast(getString(R.string.toast_capture_failed, e.message ?: e.javaClass.simpleName))
        }
    }

    /**
     * 把我们这个 FileProvider Uri 的读写权限**按包名**授给每一个能响应拍照的应用。
     *
     * 只在 intent 上加 `FLAG_GRANT_WRITE_URI_PERMISSION` 不够用：有些 ROM 的相机是"转发"的
     * （自己再起一个 Activity 去拍），转发时 flag 会丢。`grantUriPermission` 是直接按包授权，
     * 不经过 intent，转发也还在。
     *
     * 授权范围只覆盖刚创建的那**一个**拍照文件，不会放宽别的目录。
     * 收尾由系统管：这个 Activity 一销毁，非持久化的授权就会失效。
     */
    private fun grantCaptureUri(uri: Uri) {
        val probe = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        packageManager.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)
            .forEach { info ->
                runCatching {
                    grantUriPermission(info.activityInfo.packageName, uri, CAPTURE_GRANT_FLAGS)
                }
            }
    }

    private fun withStoragePermission(action: () -> Unit) {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
        if (!AsciiArtExporter.needsWritePermission() || granted) {
            action()
            return
        }
        pendingPermissionAction = action
        storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    // endregion

    // region 文件传递（内嵌 Decimen Optical Transfer v0.5.3）

    private fun showTransferSheet() {
        decimenSheet?.let {
            it.show()
            return
        }
        val sheetBinding = DialogDecimenBinding.inflate(layoutInflater)
        val dialog = BottomSheetDialog(this)
        dialog.setContentView(sheetBinding.root)
        dialog.behavior.isFitToContents = true
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.setOnDismissListener {
            // 关掉面板即释放 WebView，避免占用相机与内存；下次打开重建
            decimenFullscreen = false
            decimenTransfer?.destroy()
            decimenTransfer = null
            decimenSheet = null
        }

        val transfer = DecimenTransfer(
            activity = this,
            requestCamera = { decimenCameraLauncher.launch(Manifest.permission.CAMERA) },
            chooseFile = { decimenFileLauncher.launch(arrayOf("*/*")) },
            onFileSaved = { uri, name, mime -> onDecimenFileSaved(uri, name, mime) },
            onNotice = { toast(it) },
            onError = { reportError(it, "二维码传文件") },
            allowAnyFiles = { AppPrefs.decimenAnyFiles(this@MainActivity) },
            onCameras = { cams -> fillDecimenCameras(sheetBinding, cams) },
            onTextReceived = { text -> onDecimenTextReceived(text) }
        )
        decimenTransfer = transfer
        transfer.attach(sheetBinding.decimenWv)
        wireDecimenSettings(sheetBinding, transfer)
        sheetBinding.decimenViewTap.clicks { toggleDecimenFullscreen(sheetBinding, dialog) }
        sheetBinding.decimenFullscreenExit.clicks { toggleDecimenFullscreen(sheetBinding, dialog) }

        sheetBinding.decimenModeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val isSend = checkedId == R.id.decimen_send_btn
            transfer.loadMode(
                if (isSend) DecimenTransfer.Mode.Send else DecimenTransfer.Mode.Receive
            )
            sheetBinding.decimenCurrentBtn.visibility = if (isSend) View.VISIBLE else View.GONE
            // 发送设置/导出动画/接收设置互斥显示
            val settingsVisible = if (isSend) View.VISIBLE else View.GONE
            sheetBinding.decimenSettingsToggle.visibility = settingsVisible
            sheetBinding.decimenExportToggle.visibility = settingsVisible
            if (!isSend) {
                sheetBinding.decimenSettingsBox.visibility = View.GONE
                sheetBinding.decimenExportBox.visibility = View.GONE
            }
            sheetBinding.decimenCameraBox.visibility = if (isSend) View.GONE else View.VISIBLE
            if (isSend) {
                // 切回发送时清空摄像头下拉，避免下次接收沿用旧列表
                sheetBinding.decimenCameraSp.adapter = null
            }
            sheetBinding.decimenViewLabelTv.text =
                getString(if (isSend) R.string.qr_view_send_label else R.string.qr_view_receive_label)
        }
        sheetBinding.decimenCurrentBtn.clicks { sendCurrentViaDecimen() }

        decimenSheet = dialog
        dialog.show()
    }

    /**
     * 方块全屏放大：BottomSheet 自身撑满屏幕，WebView 留在原窗口，相机与码流不中断。
     * 全屏时隐藏方块以外的内容，方块高度铺满；退出时恢复。
     */
    private fun toggleDecimenFullscreen(b: DialogDecimenBinding, dialog: BottomSheetDialog) {
        val root = b.decimenContentRoot
        val frame = b.decimenViewFrame
        val enter = !decimenFullscreen
        decimenFullscreen = enter

        if (enter) {
            b.decimenScroll.isNestedScrollingEnabled = false
            root.setPadding(0, 0, 0, 0)
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i)
                if (child !== frame) child.visibility = View.GONE
            }
            frame.layoutParams = frame.layoutParams.apply {
                height = ViewGroup.LayoutParams.MATCH_PARENT
            }
            dialog.window?.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            b.decimenFullscreenExit.visibility = View.VISIBLE
        } else {
            b.decimenScroll.isNestedScrollingEnabled = true
            val pad = (20 * resources.displayMetrics.density).toInt()
            root.setPadding(pad, (16 * resources.displayMetrics.density).toInt(), pad,
                (16 * resources.displayMetrics.density).toInt())
            // 恢复所有子 View 的可见性（按当前模式决定）
            val isSend = b.decimenModeGroup.checkedButtonId == R.id.decimen_send_btn
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i)
                child.visibility = when (child.id) {
                    R.id.decimen_settings_toggle, R.id.decimen_settings_box,
                    R.id.decimen_export_toggle, R.id.decimen_export_box ->
                        if (isSend) View.VISIBLE else View.GONE
                    R.id.decimen_camera_box -> if (isSend) View.GONE else View.VISIBLE
                    else -> View.VISIBLE
                }
            }
            if (!isSend) {
                b.decimenSettingsBox.visibility = View.GONE
                b.decimenExportBox.visibility = View.GONE
            }
            frame.layoutParams = frame.layoutParams.apply {
                height = (440 * resources.displayMetrics.density).toInt()
            }
            dialog.window?.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            b.decimenFullscreenExit.visibility = View.GONE
        }
    }

    /** 绑定喷泉码发送设置：改值即写入偏好并即时应用到已加载的发送页。 */
    private fun wireDecimenSettings(b: DialogDecimenBinding, transfer: DecimenTransfer) {
        val cur = AppPrefs.decimenSendSettings(this)

        // grid 的文案要跟随语言，单独用 ArrayAdapter；数值/字母选项用 xml 数组。
        val gridLabels = arrayOf(
            getString(R.string.qr_layout_1),
            getString(R.string.qr_layout_2),
            getString(R.string.qr_layout_4),
            getString(R.string.qr_layout_6)
        )
        b.decimenGridSp.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, gridLabels
        )

        fun save() {
            val s = AppPrefs.DecimenSendSettings(
                fps = AppPrefs.DM_FPS_CHOICES[b.decimenFpsSp.selectedItemPosition]
                    .takeIf { it in AppPrefs.DM_FPS_CHOICES } ?: AppPrefs.DM_DEFAULT_FPS,
                bytes = AppPrefs.DM_BYTES_CHOICES[b.decimenBytesSp.selectedItemPosition]
                    .takeIf { it in AppPrefs.DM_BYTES_CHOICES } ?: AppPrefs.DM_DEFAULT_BYTES,
                ecc = AppPrefs.DM_ECC_CHOICES.getOrElse(b.decimenEccSp.selectedItemPosition) {
                    AppPrefs.DM_DEFAULT_ECC
                },
                grid = AppPrefs.DM_GRID_CHOICES.getOrElse(b.decimenGridSp.selectedItemPosition) {
                    AppPrefs.DM_DEFAULT_GRID
                },
                size = 300 + b.decimenSizeSb.progress * 50
            )
            AppPrefs.setDecimenSendSettings(this, s)
            b.decimenSizeLabel.text =
                getString(R.string.qr_setting_size) + "  " + getString(R.string.qr_setting_size_value, s.size)
            transfer.applySendSettings()
        }

        b.decimenFpsSp.setSelection(AppPrefs.DM_FPS_CHOICES.indexOf(cur.fps).coerceAtLeast(0))
        b.decimenBytesSp.setSelection(AppPrefs.DM_BYTES_CHOICES.indexOf(cur.bytes).coerceAtLeast(0))
        b.decimenEccSp.setSelection(AppPrefs.DM_ECC_CHOICES.indexOf(cur.ecc).coerceAtLeast(0))
        b.decimenGridSp.setSelection(AppPrefs.DM_GRID_CHOICES.indexOf(cur.grid).coerceAtLeast(0))
        b.decimenSizeSb.progress = (cur.size - 300) / 50
        b.decimenSizeSb.max = (1200 - 300) / 50
        b.decimenSizeLabel.text =
            getString(R.string.qr_setting_size) + "  " + getString(R.string.qr_setting_size_value, cur.size)

        val onPick = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                save()
            }
        }
        b.decimenFpsSp.onItemSelectedListener = onPick
        b.decimenBytesSp.onItemSelectedListener = onPick
        b.decimenEccSp.onItemSelectedListener = onPick
        b.decimenGridSp.onItemSelectedListener = onPick
        b.decimenSizeSb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) save()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        b.decimenSettingsToggle.clicks {
            val open = b.decimenSettingsBox.visibility != View.VISIBLE
            b.decimenSettingsBox.visibility = if (open) View.VISIBLE else View.GONE
        }

        // 导出动画设置：格式 / 帧率 / 模块缩放 / 循环次数
        val expCur = AppPrefs.decimenExportSettings(this)
        val formatLabels = arrayOf(
            getString(R.string.qr_export_format_apng),
            getString(R.string.qr_export_format_zip)
        )
        b.decimenExpFormatSp.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, formatLabels
        )
        fun saveExport() {
            val s = AppPrefs.DecimenExportSettings(
                format = AppPrefs.DM_EXP_FORMATS.getOrElse(b.decimenExpFormatSp.selectedItemPosition) {
                    AppPrefs.DM_DEFAULT_EXP_FORMAT
                },
                fps = AppPrefs.DM_EXP_FPS_CHOICES.getOrElse(b.decimenExpFpsSp.selectedItemPosition) {
                    AppPrefs.DM_DEFAULT_EXP_FPS
                },
                scale = AppPrefs.DM_EXP_SCALE_CHOICES.getOrElse(b.decimenExpScaleSp.selectedItemPosition) {
                    AppPrefs.DM_DEFAULT_EXP_SCALE
                },
                cycles = AppPrefs.DM_EXP_CYCLES_CHOICES.getOrElse(b.decimenExpCyclesSp.selectedItemPosition) {
                    AppPrefs.DM_DEFAULT_EXP_CYCLES
                }
            )
            AppPrefs.setDecimenExportSettings(this, s)
            transfer.applyExportSettings()
        }
        b.decimenExpFormatSp.setSelection(
            AppPrefs.DM_EXP_FORMATS.indexOf(expCur.format).coerceAtLeast(0)
        )
        b.decimenExpFpsSp.setSelection(
            AppPrefs.DM_EXP_FPS_CHOICES.indexOf(expCur.fps).coerceAtLeast(0)
        )
        b.decimenExpScaleSp.setSelection(
            AppPrefs.DM_EXP_SCALE_CHOICES.indexOf(expCur.scale).coerceAtLeast(0)
        )
        b.decimenExpCyclesSp.setSelection(
            AppPrefs.DM_EXP_CYCLES_CHOICES.indexOf(expCur.cycles).coerceAtLeast(0)
        )
        val onExpPick = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                saveExport()
            }
        }
        b.decimenExpFormatSp.onItemSelectedListener = onExpPick
        b.decimenExpFpsSp.onItemSelectedListener = onExpPick
        b.decimenExpScaleSp.onItemSelectedListener = onExpPick
        b.decimenExpCyclesSp.onItemSelectedListener = onExpPick
        b.decimenExportToggle.clicks {
            val open = b.decimenExportBox.visibility != View.VISIBLE
            b.decimenExportBox.visibility = if (open) View.VISIBLE else View.GONE
        }
        b.decimenExportBtn.clicks { transfer.startExport() }

        // 摄像头下拉：保存当前设备 id 到 tag，选中时切到对应摄像头
        b.decimenCameraSp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                val ids = b.decimenCameraSp.tag as? List<*> ?: return
                val deviceId = ids.getOrNull(pos) as? String ?: return
                if (deviceId.isEmpty()) return  // 第一项是「自动」
                transfer.switchCamera(deviceId)
            }
        }
    }

    /** 接收端枚举到摄像头后填充下拉：第一项「自动」，其余为具体设备。 */
    private fun fillDecimenCameras(b: DialogDecimenBinding, cams: List<Pair<String, String>>) {
        val labels = mutableListOf(getString(R.string.qr_camera_auto))
        val ids = mutableListOf("")  // 空 = 页面默认（facingMode environment）
        cams.forEach { (id, label) ->
            labels.add(label)
            ids.add(id)
        }
        val adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, labels
        )
        b.decimenCameraSp.adapter = adapter
        b.decimenCameraSp.tag = ids
    }

    /** 把当前转换结果直接交给内嵌发送页，省去「先保存再找文件」这一步。 */
    private fun sendCurrentViaDecimen() {
        val converted = result
        if (converted == null) {
            toast(getString(R.string.toast_no_result))
            return
        }
        val format = AppPrefs.outputFormat(this)
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    AsciiArtExporter.writeImageToCache(
                        applicationContext,
                        converted.bitmap,
                        baseName(),
                        format
                    )
                }
                decimenTransfer?.sendCurrentFile(file, format.mimeType)
            } catch (e: Throwable) {
                reportError(e, "载入当前结果到二维码")
            }
        }
    }

    /**
     * 收到后一律落盘到下载目录；图片和 txt/asp 自动导入转换器，
     * 其余文件格式只保存、不导入，避免把 zip/pdf 之类当文本塞进 ASCII 编辑器。
     */
    private fun onDecimenFileSaved(uri: Uri, name: String, mime: String) {
        decimenSheet?.dismiss()
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        when {
            mime.startsWith("image/") -> loadImage(uri, name)
            ext == "txt" || ext == "asp" -> importReceivedText(uri, name)
            else -> toast(getString(R.string.qr_saved, name))
        }
    }

    /** 收到纯文本后自动导入转换器。 */
    private fun onDecimenTextReceived(text: String) {
        decimenSheet?.dismiss()
        importReceivedTextContent(text, getString(R.string.qr_text_name))
    }

    /** 收到的非图片文件，按文字结果导入。 */
    internal fun importReceivedText(uri: Uri, name: String) {
        lifecycleScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    ContentStreams.readText(applicationContext, uri)
                }
                importReceivedTextContent(text, name)
            } catch (e: Throwable) {
                reportError(e, "导入收到的文字")
            }
        }
    }

    private fun importReceivedTextContent(text: String, name: String) {
        val colors = ansiColorCount(text)
        val sheetBinding = importSheetBinding
        if (sheetBinding == null) {
            val mark = applyImportedText(text)
            toast(noticeFor(text, colors) + "\n" + styleNotice(mark))
            return
        }
        sheetBinding.importEt.setText(text)
        sheetBinding.importEt.setSelection(sheetBinding.importEt.text?.length ?: 0)
        toast(
            if (colors > 0) {
                getString(R.string.toast_ansi_detected, colors)
            } else {
                getString(R.string.toast_txt_loaded, name)
            }
        )
    }

    // endregion

    internal fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    /**
     * 出错统一入口：写 Logcat、落盘，再弹一个能看全、能复制的详情框。
     *
     * 只弹 `e.message` 太容易抓瞎——很多异常 message 是 null 或只有半句，
     * 所以这里给完整堆栈，方便直接把内容发出来定位。
     */
    private fun reportError(throwable: Throwable, scene: String) {
        val detail = Diagnostics.record(applicationContext, throwable, scene)
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.error_title, scene))
            .setMessage(detail)
            .setPositiveButton(R.string.error_copy) { _, _ ->
                copyPlainText(detail)
                toast(getString(R.string.toast_error_copied))
            }
            .setNegativeButton(R.string.about_ok, null)
            .show()
    }

    /**
     * 选中的图读不出来时的专属提示。
     *
     * 和 [reportError] 的区别是多给一个出口：**换文件选择器重选**。
     * 相册（照片选择器）给的是临时授权、还可能连的是云端图，读不到并不稀奇；
     * 而文件选择器走的是文档通道，拿到的是可持久化权限，同一张图基本都读得动。
     * 与其让用户对着错误框发呆，不如直接把能走通的那条路摆在按钮上。
     */
    private fun reportSourceError(throwable: Throwable, uri: Uri) {
        val detail = Diagnostics.record(applicationContext, throwable, SOURCE_SCENE)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.source_read_failed)
            .setMessage(detail)
            .setPositiveButton(R.string.error_copy) { _, _ ->
                copyPlainText(detail)
                toast(getString(R.string.toast_error_copied))
            }
            .setNeutralButton(R.string.source_retry_with_file) { _, _ ->
                pickFileLauncher.launch(arrayOf("image/*"))
            }
            .setNegativeButton(R.string.about_ok, null)
            .show()
    }

    /** 展示上一次记录下来的错误（含未捕获崩溃）。 */
    private fun showLastError() {
        val detail = Diagnostics.lastError(this)
        if (detail.isNullOrBlank()) {
            toast(getString(R.string.error_none))
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.error_last_title)
            .setMessage(detail)
            .setPositiveButton(R.string.error_copy) { _, _ ->
                copyPlainText(detail)
                toast(getString(R.string.toast_error_copied))
            }
            .setNeutralButton(R.string.error_clear) { _, _ ->
                Diagnostics.clearLastError(this)
                toast(getString(R.string.error_cleared))
            }
            .setNegativeButton(R.string.about_ok, null)
            .show()
    }

    private fun copyPlainText(text: String) {
        runCatching {
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
        }
    }

    private fun View.clicks(action: () -> Unit) {
        setOnClickListener {
            runCatching { action() }.onFailure { reportError(it, "按钮点击") }
        }
    }

    /** 只关心"改完了"的文本监听，省得写一堆空方法。 */
    private fun EditText.doAfterTextChanged(action: (String) -> Unit) {
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(s: Editable?) {
                action(s?.toString().orEmpty())
            }
        })
    }

    /** 输出宽度（像素）→ 滑杆进度（0..100）。 */
    private fun widthToPercent(width: Int): Int {
        val range = AsciiArtConverter.MAX_OUTPUT_WIDTH - AsciiArtConverter.MIN_IMPORT_WIDTH
        val fixed = width.coerceIn(
            AsciiArtConverter.MIN_IMPORT_WIDTH,
            AsciiArtConverter.MAX_OUTPUT_WIDTH
        )
        return ((fixed - AsciiArtConverter.MIN_IMPORT_WIDTH).toFloat() / range * 100.0f + 0.5f).toInt()
    }

    /** 滑杆进度（0..100）→ 输出宽度（像素）。 */
    private fun percentToWidth(percent: Int): Int {
        val range = AsciiArtConverter.MAX_OUTPUT_WIDTH - AsciiArtConverter.MIN_IMPORT_WIDTH
        return (percent.coerceIn(0, 100) / 100.0f * range + AsciiArtConverter.MIN_IMPORT_WIDTH + 0.5f).toInt()
    }

    private companion object {
        /** 拖滑杆时的防抖时间，等用户停一下再转，免得卡。 */
        private const val CONVERT_DEBOUNCE_MS = 220L

        /** 导入的文本落在 cache 里的文件名，切语言重建时用它把内容接回来。 */
        private const val IMPORT_STASH_FILE = "import-source.txt"

        /**
         * 授给相机的那**一个**拍照文件的权限。读也一起给——
         * 有的相机写完要回读做预览，只给写会失败。
         *
         * 用 `val` 而非 `const`：`Intent.FLAG_*` 是 Java 常量，但 Kotlin 里 `or`
         * 是 infix 函数，不保证能当编译期常量求值。
         */
        private val CAPTURE_GRANT_FLAGS =
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION

        /** 老式相机把缩略图塞在 extras 里用的键，就是字面量 `"data"`。 */
        private const val EXTRA_CAPTURE_BITMAP = "data"

        /** 导入面板边输边解析的上限，超过就不实时统计了。 */
        private const val MAX_LIVE_PARSE_LENGTH = 120_000
        private const val LIVE_PARSE_DEBOUNCE_MS = 250L

        /** 色块模式下被置灰的控件透明度。 */
        private const val DISABLED_ALPHA = 0.35f

        /** 调色板面板的色块列数（16 个色 → 4 × 4）。 */
        private const val PALETTE_COLUMNS = 4

        /**
         * 「文字结果」预览最多着色多少个字符。
         *
         * 真彩格式每个字符一个 span，格子多的时候能到上百万个，不截必 OOM。
         * 复制 / 保存 / 分享走的是完整文本，不受这个上限影响。
         */
        private const val MAX_PREVIEW_CHARS = 200_000

        private const val KEY_FILE = "state_file"
        private const val KEY_NAME = "state_name"
        private const val KEY_IS_TEXT = "state_is_text"
        private const val KEY_IMPORT_WIDTH = "state_import_width"
        private const val KEY_TEXT_MODE = "state_text_mode"
        private const val KEY_CHAR_WIDTH = "state_char_width"
        private const val KEY_REVERSE_CHAR = "state_reverse_char"
        private const val KEY_REVERSE_COLOR = "state_reverse_color"
        private const val KEY_COLOR_FILL = "state_color_fill"
        private const val KEY_FG_COLOR = "state_fg_color"
        private const val KEY_BG_COLOR = "state_bg_color"
        private const val KEY_KEEP_COLOR = "state_keep_color"
        private const val KEY_MONO_FONT = "state_mono_font"
        private const val KEY_BLOCKS_ONLY = "state_blocks_only"
        private const val KEY_PC98 = "state_pc98"
        private const val KEY_DITHER = "state_dither"
        private const val KEY_PALETTE = "state_palette"
        private const val KEY_TEXT_ASPECT = "state_text_aspect"
        private const val KEY_SRC_WIDTH = "state_src_width"
        private const val KEY_SRC_HEIGHT = "state_src_height"
        /** 待回填的拍照文件路径。界面被相机挤掉重建后靠它接回来。 */
        private const val KEY_CAPTURE = "state_capture"

        /** 选图读取失败的诊断场景名，和 [Diagnostics] 落盘里的那行一致，方便对照。 */
        private const val SOURCE_SCENE = "读取图片"
    }
}
