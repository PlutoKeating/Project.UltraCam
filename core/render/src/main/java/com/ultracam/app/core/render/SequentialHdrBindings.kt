package com.ultracam.app.core.render

import com.ultracam.app.core.model.LensRole

/**
 * 顺序拍摄每一路的 HDR 绑定状态。
 *
 * 主画面与副画面各自独立：副画面没有声明 JPEG_R 或相机拒绝它时，只把这一路降为
 * SDR，不影响已经按 HDR 拍下的主画面；主画面被拒绝时也不会连带关闭副画面。
 * [CaptureViewModel] 每次绑定镜头前用 [hdrFor] 取该角色的格式，失败后调用
 * [onFormatRejected]，恢复取景继续使用同一份状态。
 */
class SequentialHdrBindings(
    val primaryRole: LensRole,
    val secondaryRole: LensRole?,
    primaryHdr: Boolean,
    secondaryHdr: Boolean,
) {
    var primaryHdr: Boolean = primaryHdr
        private set

    var secondaryHdr: Boolean = secondaryHdr
        private set

    /** 当前角色是否应按 JPEG_R 绑定；未知角色一律 SDR。 */
    fun hdrFor(role: LensRole): Boolean = when (role) {
        primaryRole -> primaryHdr
        secondaryRole -> secondaryHdr
        else -> false
    }

    /** 相机拒绝该角色的 JPEG_R 时只降级该角色；返回是否发生了降级。 */
    fun onFormatRejected(role: LensRole): Boolean = when (role) {
        primaryRole -> primaryHdr.also { primaryHdr = false }
        secondaryRole -> secondaryHdr.also { secondaryHdr = false }
        else -> false
    }

    /** 整个会话降回 SDR（例如主画面重绑被相机拒绝）。 */
    fun disableAll() {
        primaryHdr = false
        secondaryHdr = false
    }
}
