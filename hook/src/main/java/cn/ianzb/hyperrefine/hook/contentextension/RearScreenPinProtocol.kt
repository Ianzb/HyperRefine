/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cn.ianzb.hyperrefine.hook.contentextension

/** 传送门识屏卡片与超级小爱之间「贴背屏」请求的协议常量。 */
object RearScreenPinProtocol {

    const val ACTION = "cn.ianzb.hyperrefine.action.PIN_TO_REAR_SCREEN"
    const val EXTRA_TYPE = "type"
    const val EXTRA_TEXT = "text"
    const val EXTRA_IMAGE_URI = "image_uri"
    const val TYPE_TEXT = "text"
    const val TYPE_IMAGE = "image"
    const val MAX_TEXT_LENGTH = 8192

    const val VOICE_SERVICE_PACKAGE = "com.miui.voiceassist"
    const val VOICE_SERVICE_CLASS = "com.xiaomi.voiceassistant.VoiceService"

    const val IMAGE_MEDIA_AUTHORITY = "media"
    const val IMAGE_MEDIA_PATH_PREFIX = "/external/images/media/"
    const val IMAGE_RELATIVE_PATH = "Pictures/HyperRefine"
    const val IMAGE_FILE_PREFIX = "taplus_rear_screen_"
    const val IMAGE_FILE_SUFFIX = ".png"
    const val IMAGE_MIME_TYPE = "image/png"
    const val MAX_IMAGE_BYTES = 20L * 1024L * 1024L

    /** 发送端延迟清理兜底（接收端未及时清理时自动删除）。 */
    const val SENDER_CLEANUP_DELAY_MS = 30_000L

    /** 接收端（超级小爱）在贴图调用返回后的兜底清理延迟。 */
    const val RECEIVER_CLEANUP_DELAY_MS = 45_000L

    /** 发送端清理历史残留时保留的最小文件年龄。 */
    const val LEFTOVER_AGE_MS = 5L * 60L * 1000L
}

/** 贴背屏文本与图片临时文件的纯策略校验（不依赖 Android 运行时，供 Hook 与单测共用）。 */
object RearScreenPinPolicy {

    private val MEDIA_ID_REGEX = Regex("^[0-9]{1,19}$")

    fun tempImageFileName(timestampMs: Long): String =
        "${RearScreenPinProtocol.IMAGE_FILE_PREFIX}${timestampMs}${RearScreenPinProtocol.IMAGE_FILE_SUFFIX}"

    fun isValidText(text: String?): Boolean =
        text != null && text.isNotBlank() && text.length <= RearScreenPinProtocol.MAX_TEXT_LENGTH

    fun isOwnImageFileName(name: String?): Boolean {
        if (name.isNullOrEmpty() || name.length > 128) return false
        if (name.contains('/') || name.contains('\\')) return false
        return name.startsWith(RearScreenPinProtocol.IMAGE_FILE_PREFIX) &&
            name.endsWith(RearScreenPinProtocol.IMAGE_FILE_SUFFIX)
    }

    /** 仅接受 MediaStore 外部图片集中属于指定媒体条目的 content URI。 */
    fun isAllowedImageUri(scheme: String?, authority: String?, path: String?): Boolean {
        if (!"content".equals(scheme, ignoreCase = true)) return false
        if (authority != RearScreenPinProtocol.IMAGE_MEDIA_AUTHORITY) return false
        val value = path ?: return false
        if (!value.startsWith(RearScreenPinProtocol.IMAGE_MEDIA_PATH_PREFIX)) return false
        val id = value.removePrefix(RearScreenPinProtocol.IMAGE_MEDIA_PATH_PREFIX)
        return MEDIA_ID_REGEX.matches(id)
    }

    fun isValidImageSize(size: Long?): Boolean =
        size != null && size in 1L..RearScreenPinProtocol.MAX_IMAGE_BYTES

    fun isValidImageMetadata(name: String?, size: Long?): Boolean =
        isOwnImageFileName(name) && isValidImageSize(size)

    /** 仅当修改时间有效、不晚于当前时间且超过阈值时判定为历史残留。 */
    fun isStale(
        nowMs: Long,
        modifiedSec: Long,
        ageMs: Long = RearScreenPinProtocol.LEFTOVER_AGE_MS,
    ): Boolean {
        if (nowMs <= 0L || modifiedSec <= 0L || ageMs <= 0L) return false
        val modifiedMs = modifiedSec * 1000L
        if (modifiedMs > nowMs) return false
        return nowMs - modifiedMs >= ageMs
    }
}
