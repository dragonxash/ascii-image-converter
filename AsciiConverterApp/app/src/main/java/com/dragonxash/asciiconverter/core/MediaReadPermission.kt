package com.dragonxash.asciiconverter.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * 相册选图的「读媒体权限」。
 *
 * ## 为什么 Photo Picker 免权限，却还要申请
 *
 * `PickVisualMedia`（系统相册）本身确实是免权限的，绝大多数图拿到的
 * `content://media/picker/...` Uri 能直接读。但部分机型 / 云端占位图上，
 * picker 这一层转不出数据，所有 `open*` 都报 `ENOENT`。此时 [ContentStreams]
 * 的最后一条兜底是拿 Uri 末段的 id 拼 `content://media/external/images/media/<id>`
 * 去问 MediaStore——**那条路必须有读媒体权限**，否则只会吃 `SecurityException`
 * （真实崩溃诊断里正是这个现象）。
 *
 * 所以策略是：打开系统相册**之前**先把权限拿到手，让兜底真正可用。权限只是加成，
 * 用户拒绝也不阻断选图——picker 自己就能读大部分图，绝不能因为多要了个权限
 * 反而把原本能用的相册通道堵死。
 */
object MediaReadPermission {

    /**
     * 按系统版本返回要申请的读媒体权限。
     *
     * - Android 14+：完整读权限 + 「选择照片」的部分访问权一起申请，
     *   系统据此弹出「允许全部 / 选择照片 / 拒绝」对话框；用户选部分访问也够兜底用。
     * - Android 13：细分到图片权限。
     * - Android 12 及以下：仍是 READ_EXTERNAL_STORAGE。
     */
    fun permissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )

        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES
        )

        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /**
     * @return 是否已有「可用」的读媒体权限。
     *
     * 用 any 而不是 all：Android 14 上用户可能只授予了「选择照片」（部分访问），
     * 这时 READ_MEDIA_IMAGES 没给、但 READ_MEDIA_VISUAL_USER_SELECTED 给了，
     * 覆盖的恰好是用户刚选中的那批图，足够 [ContentStreams] 的兜底使用。
     */
    fun isGranted(context: Context): Boolean = permissions().any {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
}
