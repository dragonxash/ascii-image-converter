package com.dragonxash.asciiconverter.core

import android.content.Context
import org.json.JSONArray

/**
 * 全局设置的存取入口。
 *
 * 键名集中放这里，免得各处散着写字面量、改一个漏一个。
 */
object AppPrefs {

    /** 设置文件的唯一名字，[AppLanguage] 也用这个。 */
    const val FILE = "asciiconverter_settings"

    private const val KEY_TEXT_FORMAT = "text_format"

    private const val KEY_OUTPUT_FORMAT = "output_format"

    /** HTML 文本预览的背景（纯黑/深黑/白/透明棋盘格）。 */
    private const val KEY_PREVIEW_BG = "preview_background"

    /** 是否开启「启动时检测更新」。默认关——App 的定位是本地工具，不联网。 */
    // 键名带 _v2：旧版本存过 false，换键才能让新默认值（开）对老用户生效
    private const val KEY_CHECK_UPDATE = "check_update_on_start_v2"

    /** 当前选中的 mod：存 id（内置）或完整 json（导入）。空串 = 不启用。 */
    private const val KEY_MOD_ID = "mod_id"

    /** 用户导入过的 mod 列表，存 json 字符串数组。 */
    private const val KEY_IMPORTED_MODS = "imported_mods"

    /** 「常用宽度」两个快捷按钮的数值。长按可改，关掉程序也不丢。 */
    private const val KEY_QUICK_WIDTH_1 = "quick_width_1"
    private const val KEY_QUICK_WIDTH_2 = "quick_width_2"

    /** 预览缩放倍数。记住用户主动放大的倍数，下次进来/换图直接恢复。 */
    private const val KEY_PREVIEW_ZOOM = "preview_zoom"

    /** 常用宽度的出厂值：一个是终端风的 120，一个是 PC-98 风格的 320。 */
    const val DEFAULT_QUICK_WIDTH_1 = 120
    const val DEFAULT_QUICK_WIDTH_2 = 320

    /**
     * @param slot 1 或 2。
     * @return 该槽位保存的常用宽度。旧版本存的值可能超出当前范围，读的时候夹紧。
     */
    fun quickWidth(context: Context, slot: Int): Int {
        val key = if (slot == 2) KEY_QUICK_WIDTH_2 else KEY_QUICK_WIDTH_1
        val fallback = if (slot == 2) DEFAULT_QUICK_WIDTH_2 else DEFAULT_QUICK_WIDTH_1
        return prefs(context).getInt(key, fallback).coerceIn(
            AsciiArtConverter.MIN_CHAR_LINE_WIDTH,
            AsciiArtConverter.MAX_CHAR_LINE_WIDTH
        )
    }

    fun setQuickWidth(context: Context, slot: Int, width: Int) {
        val key = if (slot == 2) KEY_QUICK_WIDTH_2 else KEY_QUICK_WIDTH_1
        prefs(context).edit().putInt(
            key,
            width.coerceIn(
                AsciiArtConverter.MIN_CHAR_LINE_WIDTH,
                AsciiArtConverter.MAX_CHAR_LINE_WIDTH
            )
        ).apply()
    }

    /**
     * @return 记住的预览缩放倍数（1..16），默认 1×。
     *   范围与视图层 ZoomPaneLayout 的 MIN/MAX_SCALE 一致——那边是 UI 常量，
     *   这里不直接引用它（core 层不能依赖 UI 类），用同值夹紧即可。
     */
    fun previewZoom(context: Context): Float {
        val stored = prefs(context).getFloat(KEY_PREVIEW_ZOOM, 1f)
        return if (stored.isFinite()) stored.coerceIn(1f, 16f) else 1f
    }

    fun setPreviewZoom(context: Context, zoom: Float) {
        prefs(context).edit().putFloat(KEY_PREVIEW_ZOOM, zoom.coerceIn(1f, 16f)).apply()
    }

    /** @return 上次选的文本输出格式，默认纯字符。 */
    fun textFormat(context: Context): AnsiTextFormat {
        val stored = prefs(context).getString(KEY_TEXT_FORMAT, null)
        return AnsiTextFormat.entries.firstOrNull { it.name == stored } ?: AnsiTextFormat.Plain
    }

    fun setTextFormat(context: Context, format: AnsiTextFormat) {
        prefs(context).edit().putString(KEY_TEXT_FORMAT, format.name).apply()
    }

    /**
     * @return 上次选的**输出图片格式**，默认 PNG。
     *
     * 这份设置是**全局**的：主界面存图、分享、批量页「全部保存」读的都是它，
     * 所以批量页不需要另设一项——改一次，三处一起变。
     */
    fun outputFormat(context: Context): OutputFormat {
        val stored = prefs(context).getString(KEY_OUTPUT_FORMAT, null)
        return OutputFormat.entries.firstOrNull { it.name == stored } ?: OutputFormat.default
    }

    fun setOutputFormat(context: Context, format: OutputFormat) {
        prefs(context).edit().putString(KEY_OUTPUT_FORMAT, format.name).apply()
    }

    /** @return 上次选的 HTML 文本预览背景，默认深黑。 */
    fun previewBackground(context: Context): PreviewBackground {
        val stored = prefs(context).getString(KEY_PREVIEW_BG, null)
        return PreviewBackground.fromStored(stored)
    }

    fun setPreviewBackground(context: Context, background: PreviewBackground) {
        prefs(context).edit().putString(KEY_PREVIEW_BG, background.name).apply()
    }

    /** @return 是否在启动时检测更新，默认关闭。 */
    fun checkUpdateOnStart(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CHECK_UPDATE, true)

    fun setCheckUpdateOnStart(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CHECK_UPDATE, enabled).apply()
    }

    /** 二维码传输是否允许收发任意文件；默认关闭，只收发当前显示的图片。 */
    private const val KEY_DECIMEN_ANY_FILES = "decimen_any_files"

    fun decimenAnyFiles(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DECIMEN_ANY_FILES, false)

    fun setDecimenAnyFiles(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DECIMEN_ANY_FILES, enabled).apply()
    }

    // ---- 喷泉二维码发送设置（对齐 decimen 页的 cfg-fps/bytes/ecc/grid/size）----
    private const val KEY_DM_FPS = "decimen_fps"
    private const val KEY_DM_BYTES = "decimen_bytes"
    private const val KEY_DM_ECC = "decimen_ecc"
    private const val KEY_DM_GRID = "decimen_grid"
    private const val KEY_DM_SIZE = "decimen_size"

    /** decimen 发送页的出厂值，与 standalone HTML 的 selected 一致。 */
    const val DM_DEFAULT_FPS = 60
    const val DM_DEFAULT_BYTES = 2953
    const val DM_DEFAULT_ECC = "L"
    const val DM_DEFAULT_GRID = 1
    const val DM_DEFAULT_SIZE = 900

    val DM_FPS_CHOICES = intArrayOf(10, 15, 20, 24, 30, 55, 60)
    val DM_BYTES_CHOICES = intArrayOf(500, 1000, 1465, 1850, 2331, 2953)
    val DM_ECC_CHOICES = arrayOf("L", "M", "Q", "H")
    val DM_GRID_CHOICES = intArrayOf(1, 2, 4, 6)

    data class DecimenSendSettings(
        val fps: Int = DM_DEFAULT_FPS,
        val bytes: Int = DM_DEFAULT_BYTES,
        val ecc: String = DM_DEFAULT_ECC,
        val grid: Int = DM_DEFAULT_GRID,
        val size: Int = DM_DEFAULT_SIZE
    )

    fun decimenSendSettings(context: Context): DecimenSendSettings {
        val p = prefs(context)
        val fps = p.getInt(KEY_DM_FPS, DM_DEFAULT_FPS)
            .takeIf { it in DM_FPS_CHOICES } ?: DM_DEFAULT_FPS
        val bytes = p.getInt(KEY_DM_BYTES, DM_DEFAULT_BYTES)
            .takeIf { it in DM_BYTES_CHOICES } ?: DM_DEFAULT_BYTES
        val ecc = p.getString(KEY_DM_ECC, DM_DEFAULT_ECC)
            .takeIf { it in DM_ECC_CHOICES } ?: DM_DEFAULT_ECC
        val grid = p.getInt(KEY_DM_GRID, DM_DEFAULT_GRID)
            .takeIf { it in DM_GRID_CHOICES } ?: DM_DEFAULT_GRID
        val size = p.getInt(KEY_DM_SIZE, DM_DEFAULT_SIZE).coerceIn(300, 1200)
        return DecimenSendSettings(fps, bytes, ecc, grid, size)
    }

    fun setDecimenSendSettings(context: Context, s: DecimenSendSettings) {
        prefs(context).edit()
            .putInt(KEY_DM_FPS, s.fps)
            .putInt(KEY_DM_BYTES, s.bytes)
            .putString(KEY_DM_ECC, s.ecc)
            .putInt(KEY_DM_GRID, s.grid)
            .putInt(KEY_DM_SIZE, s.size)
            .apply()
    }

    // ---- 导出动画设置（对齐 decimen 页的 cfg-export-format/fps/scale/cycles）----
    private const val KEY_DM_EXP_FORMAT = "decimen_exp_format"
    private const val KEY_DM_EXP_FPS = "decimen_exp_fps"
    private const val KEY_DM_EXP_SCALE = "decimen_exp_scale"
    private const val KEY_DM_EXP_CYCLES = "decimen_exp_cycles"

    const val DM_DEFAULT_EXP_FORMAT = "apng"
    const val DM_DEFAULT_EXP_FPS = 10
    const val DM_DEFAULT_EXP_SCALE = 4
    const val DM_DEFAULT_EXP_CYCLES = 2

    val DM_EXP_FORMATS = arrayOf("apng", "zip")
    val DM_EXP_FPS_CHOICES = intArrayOf(5, 10, 15, 30, 60)
    val DM_EXP_SCALE_CHOICES = intArrayOf(1, 2, 4, 8)
    val DM_EXP_CYCLES_CHOICES = intArrayOf(1, 2, 3, 4, 5)

    data class DecimenExportSettings(
        val format: String = DM_DEFAULT_EXP_FORMAT,
        val fps: Int = DM_DEFAULT_EXP_FPS,
        val scale: Int = DM_DEFAULT_EXP_SCALE,
        val cycles: Int = DM_DEFAULT_EXP_CYCLES
    )

    fun decimenExportSettings(context: Context): DecimenExportSettings {
        val p = prefs(context)
        return DecimenExportSettings(
            format = p.getString(KEY_DM_EXP_FORMAT, DM_DEFAULT_EXP_FORMAT)
                .takeIf { it in DM_EXP_FORMATS } ?: DM_DEFAULT_EXP_FORMAT,
            fps = p.getInt(KEY_DM_EXP_FPS, DM_DEFAULT_EXP_FPS)
                .takeIf { it in DM_EXP_FPS_CHOICES } ?: DM_DEFAULT_EXP_FPS,
            scale = p.getInt(KEY_DM_EXP_SCALE, DM_DEFAULT_EXP_SCALE)
                .takeIf { it in DM_EXP_SCALE_CHOICES } ?: DM_DEFAULT_EXP_SCALE,
            cycles = p.getInt(KEY_DM_EXP_CYCLES, DM_DEFAULT_EXP_CYCLES)
                .takeIf { it in DM_EXP_CYCLES_CHOICES } ?: DM_DEFAULT_EXP_CYCLES
        )
    }

    fun setDecimenExportSettings(context: Context, s: DecimenExportSettings) {
        prefs(context).edit()
            .putString(KEY_DM_EXP_FORMAT, s.format)
            .putInt(KEY_DM_EXP_FPS, s.fps)
            .putInt(KEY_DM_EXP_SCALE, s.scale)
            .putInt(KEY_DM_EXP_CYCLES, s.cycles)
            .apply()
    }

    /**
     * @return 当前选中的 mod：内置的直接按 id 找回，导入的从 json 还原。
     *   找不到 / 解析失败一律当"没启用"，不让一段坏数据把整个 App 带崩。
     */
    fun selectedMod(context: Context): AsciiMod? {
        val stored = prefs(context).getString(KEY_MOD_ID, "").orEmpty()
        if (stored.isEmpty() || stored == AsciiMod.NONE_ID) {
            return null
        }
        AsciiMod.builtIn.firstOrNull { it.id == stored }?.let { return it }
        return runCatching { AsciiMod.fromJson(stored) }.getOrNull()
    }

    fun setSelectedMod(context: Context, mod: AsciiMod?) {
        val stored = when {
            mod == null -> AsciiMod.NONE_ID
            AsciiMod.builtIn.any { it.id == mod.id } -> mod.id
            else -> mod.toJson()
        }
        prefs(context).edit().putString(KEY_MOD_ID, stored).apply()
    }

    /** @return 用户导入过的 mod 列表。坏的条目跳过，不让单个坏文件毁掉整个列表。 */
    fun importedMods(context: Context): List<AsciiMod> {
        val stored = prefs(context).getString(KEY_IMPORTED_MODS, "[]").orEmpty()
        val array = runCatching { JSONArray(stored) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                runCatching { AsciiMod.fromJson(array.getString(i)) }.getOrNull()?.let(::add)
            }
        }
    }

    fun setImportedMods(context: Context, mods: List<AsciiMod>) {
        val array = JSONArray()
        mods.forEach { array.put(it.toJson()) }
        prefs(context).edit().putString(KEY_IMPORTED_MODS, array.toString()).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
