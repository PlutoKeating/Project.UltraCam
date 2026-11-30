package com.ultracam.app.core.storage

import android.content.Context
import android.graphics.ImageDecoder
import android.media.MediaCodecList
import android.media.MediaFormat

/**
 * HEIF 导出的能力结果。
 */
data class HeifEncoderStatus(val available: Boolean, val reason: String?)

/**
 * HEIF 导出前置门控。
 *
 * 导出写的是 `image/heic`，所以只检查“有 HEVC 编码器”不够：还必须确认系统能解码
 * 同一 MIME。两个条件任一失败都返回不可用及可展示原因，导出方据此明确失败，
 * 不会插入半成品行，也不会影响已经落盘的 JPEG。
 *
 * `context` 参数保留为探测入口的稳定构造签名；当前检查项都是系统级能力，不需要
 * 读取应用资源。
 */
open class HeifEncoderProbe(@Suppress("UNUSED_PARAMETER") context: Context) {

    open fun status(): HeifEncoderStatus {
        val hasHevcEncoder = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            info.isEncoder && info.supportedTypes.any { type ->
                type.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true)
            }
        }
        if (!hasHevcEncoder) {
            return HeifEncoderStatus(false, "设备没有可用的 HEVC 编码器")
        }
        if (!ImageDecoder.isMimeTypeSupported(HeifExporter.MIME_HEIF)) {
            return HeifEncoderStatus(false, "设备无法解码 ${HeifExporter.MIME_HEIF}")
        }
        return HeifEncoderStatus(true, null)
    }
}
