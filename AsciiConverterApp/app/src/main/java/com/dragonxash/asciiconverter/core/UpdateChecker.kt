package com.dragonxash.asciiconverter.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * 检测 GitHub 上的最新版本。
 *
 * 这是本 App **唯一的联网点**，且默认关闭——用户不主动开「检测更新」就不会发请求。
 * 请求的是公开的 Releases API，不需要 token，也不上传任何本机信息。
 *
 * 版本号从 release 的 `tag_name`（形如 `v1.6.1`）里解析，和本机的 versionName
 * 按数字段逐段比较，避免字符串比较把 `1.6.10` 判成比 `1.6.9` 旧。
 */
object UpdateChecker {

    /** 最新版的 API 地址。 */
    private const val API = "https://api.github.com/repos/dragonxash/ascii-image-converter/releases/latest"

    /** 项目主页 / 手动下载页。 */
    const val RELEASES_URL = "https://github.com/dragonxash/ascii-image-converter/releases/latest"

    /** 项目源码地址。 */
    const val SOURCE_URL = "https://github.com/dragonxash/ascii-image-converter"

    private const val TIMEOUT_MS = 8_000
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 检测结果。 */
    data class Result(
        /** 远端版本号，如 1.6.1；解析失败时为 null。 */
        val version: String?,
        /** 是否有新版本。 */
        val hasUpdate: Boolean,
        /** 该版本的发布说明（可能为空）。 */
        val notes: String
    )

    /**
     * 异步检测，结果回调到主线程。任何失败都回调 null，不抛异常——
     * 网络不通是常态（用户可能在飞机上），不该因为检测更新把 App 弄崩。
     */
    fun check(context: Context, currentVersion: String, onResult: (Result?) -> Unit) {
        executor.execute {
            val result = runCatching { fetch(currentVersion) }.getOrNull()
            mainHandler.post { onResult(result) }
        }
    }

    private fun fetch(currentVersion: String): Result {
        val connection = URL(API).openConnection() as HttpURLConnection
        connection.apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "ASCII-Image-Converter-UpdateCheck")
        }
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                return Result(null, false, "")
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name", "")
            val version = tag.removePrefix("v").ifEmpty { null }
            val notes = json.optString("body", "")
            val hasUpdate = version?.let { isNewer(it, currentVersion) } ?: false
            return Result(version, hasUpdate, notes)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * @return [candidate] 是否比 [current] 新。按点号分段、逐段数字比较，
     * 段数不同时缺的段按 0 处理（`1.6` 与 `1.6.0` 相等）。
     */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = parse(candidate) ?: return false
        val b = parse(current) ?: return true
        val length = maxOf(a.size, b.size)
        for (i in 0 until length) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) {
                return av > bv
            }
        }
        return false
    }

    /** @return 版本号里的数字段；带非数字后缀（如 `1.6.1-beta`）也能取到前段。 */
    private fun parse(version: String): List<Int>? {
        val numbers = Regex("\\d+").findAll(version).map { it.value.toIntOrNull() ?: 0 }.toList()
        return numbers.ifEmpty { null }
    }
}
