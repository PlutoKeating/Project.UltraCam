package com.ultracam.app.core.model

/**
 * 按镜头角色保存的原图，不再按「主图/副图」的位置保存。
 *
 * 后置原图必须存在；前置原图可能缺失（单摄或一路失败）。版式只决定
 * 把哪一路当作画幅主图，不改变这两份字节本身的角色。
 */
data class RoleOriginals(
    val backJpeg: ByteArray,
    val frontJpeg: ByteArray?,
) {
    /**
     * 有效主图角色：前置原图缺失时，画幅主图只能是后置。
     * 输入顺序与镜像必须共用这一判断，否则单图会把后置当前置镜像。
     */
    fun effectivePrimaryIsBack(primaryIsBack: Boolean): Boolean = primaryIsBack || frontJpeg == null

    /**
     * 按当前版式给出渲染输入顺序 `(primary, secondary)`。
     * 前置缺失时唯一的后置原图仍然是主图，不会返回空的主图。
     */
    fun ordered(primaryIsBack: Boolean): Pair<ByteArray, ByteArray?> =
        if (effectivePrimaryIsBack(primaryIsBack)) {
            backJpeg to frontJpeg
        } else {
            frontJpeg!! to backJpeg
        }

    /** 与 [ordered] 共用有效主图角色，返回 `(primaryMirrored, secondaryMirrored)`。 */
    fun mirrorFlags(primaryIsBack: Boolean, mirrorFront: Boolean): Pair<Boolean, Boolean> =
        Companion.mirrorFlags(effectivePrimaryIsBack(primaryIsBack), mirrorFront)

    companion object {
        /**
         * 镜像策略的唯一裁决点：后置永不镜像，只有前置在 mirrorFront 时镜像。
         * 返回 `(primaryMirrored, secondaryMirrored)`。
         */
        fun mirrorFlags(primaryIsBack: Boolean, mirrorFront: Boolean): Pair<Boolean, Boolean> =
            if (primaryIsBack) false to mirrorFront else mirrorFront to false
    }
}
