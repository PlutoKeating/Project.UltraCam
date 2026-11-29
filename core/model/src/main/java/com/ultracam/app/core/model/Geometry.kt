package com.ultracam.app.core.model

/** 与平台无关的图像尺寸，便于在 JVM 单元测试中直接使用。 */
data class ImageSize(val width: Int, val height: Int) {
    val aspect: Float
        get() = if (height == 0) 1f else width.toFloat() / height.toFloat()

    val isValid: Boolean
        get() = width > 0 && height > 0

    companion object {
        val UNKNOWN = ImageSize(0, 0)
    }
}

/** 归一化矩形：原点左上，取值范围 0..1。 */
data class FloatRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val aspect: Float get() = if (height == 0f) 1f else width / height

    fun widthPx(canvas: ImageSize): Float = width * canvas.width
    fun heightPx(canvas: ImageSize): Float = height * canvas.height
    fun leftPx(canvas: ImageSize): Float = left * canvas.width
    fun topPx(canvas: ImageSize): Float = top * canvas.height

    val isFullCanvas: Boolean
        get() = left == 0f && top == 0f && right == 1f && bottom == 1f

    companion object {
        val FULL = FloatRect(0f, 0f, 1f, 1f)
    }
}

/** 源图 UV 子区域，用于 cover 裁切（保证不拉伸）。 */
data class UvRect(val u0: Float, val v0: Float, val u1: Float, val v1: Float) {
    companion object {
        val FULL = UvRect(0f, 0f, 1f, 1f)
    }
}

/** 单层绘制指令：目标矩形（归一化）+ 源裁切（UV）+ 像素级圆角与描边。 */
data class LayerPlan(
    val dst: FloatRect,
    val uv: UvRect,
    val cornerRadiusPx: Float,
    val borderWidthPx: Float,
    val opacity: Float,
)

/** 一次合成的完整几何计划，渲染器只消费它，不再做任何布局判断。 */
data class CompositePlan(
    val canvas: ImageSize,
    val primary: LayerPlan,
    val secondary: LayerPlan?,
)

object CompositeGeometry {

    /**
     * 把版式参数规划成可直接喂给 GPU 的绘制计划。
     *
     * 画布始终等于主图尺寸：主图永远是「画幅」，副图被安排进画幅内部。
     * 副图缺失时只返回主层，调用方据此走单图路径。
     */
    fun plan(
        layout: CompositeLayout,
        primarySize: ImageSize,
        secondarySize: ImageSize?,
    ): CompositePlan {
        require(primarySize.isValid) { "primarySize 无效: $primarySize" }
        val safe = layout.sanitized()
        val canvas = primarySize
        val primaryAspect = primarySize.aspect

        if (secondarySize == null || !secondarySize.isValid) {
            return CompositePlan(
                canvas = canvas,
                primary = layer(FloatRect.FULL, primaryAspect, canvas),
                secondary = null,
            )
        }

        val secondaryAspect = secondarySize.aspect
        return when (safe.preset) {
            LayoutPreset.CORNER_PIP -> cornerPip(safe, canvas, primaryAspect, secondaryAspect)
            LayoutPreset.TOP_BOTTOM -> split(safe, canvas, primaryAspect, secondaryAspect, vertical = true)
            LayoutPreset.LEFT_RIGHT -> split(safe, canvas, primaryAspect, secondaryAspect, vertical = false)
            LayoutPreset.FULL_BLEND -> CompositePlan(
                canvas = canvas,
                primary = layer(FloatRect.FULL, primaryAspect, canvas),
                secondary = LayerPlan(
                    dst = FloatRect.FULL,
                    uv = uvFor(FloatRect.FULL, secondaryAspect, canvas),
                    cornerRadiusPx = 0f,
                    borderWidthPx = 0f,
                    opacity = safe.blendOpacity,
                ),
            )
        }
    }

    private fun cornerPip(
        layout: CompositeLayout,
        canvas: ImageSize,
        primaryAspect: Float,
        secondaryAspect: Float,
    ): CompositePlan {
        val pipWidthPx = (layout.secondaryScale * canvas.width).toInt().coerceAtLeast(1)
        var pipHeightPx = (pipWidthPx / secondaryAspect).toInt().coerceAtLeast(1)
        val marginPx = (layout.marginRatio * canvas.width).toInt()
        val maxHeight = canvas.height - 2 * marginPx
        if (pipHeightPx > maxHeight) {
            pipHeightPx = maxHeight.coerceAtLeast(1)
        }
        val left = when (layout.corner) {
            PipCorner.TOP_LEFT, PipCorner.BOTTOM_LEFT -> marginPx
            PipCorner.TOP_RIGHT, PipCorner.BOTTOM_RIGHT -> canvas.width - marginPx - pipWidthPx
        }
        val top = when (layout.corner) {
            PipCorner.TOP_LEFT, PipCorner.TOP_RIGHT -> marginPx
            PipCorner.BOTTOM_LEFT, PipCorner.BOTTOM_RIGHT -> canvas.height - marginPx - pipHeightPx
        }
        val dst = FloatRect(
            left = left.toFloat() / canvas.width,
            top = top.toFloat() / canvas.height,
            right = (left + pipWidthPx).toFloat() / canvas.width,
            bottom = (top + pipHeightPx).toFloat() / canvas.height,
        )
        val minSidePx = minOf(pipWidthPx, pipHeightPx).toFloat()
        val borderPx = if (layout.borderWidthRatio == 0f) {
            0f
        } else {
            (layout.borderWidthRatio * minSidePx).coerceAtLeast(1f)
        }
        return CompositePlan(
            canvas = canvas,
            primary = layer(FloatRect.FULL, primaryAspect, canvas),
            secondary = LayerPlan(
                dst = dst,
                uv = uvFor(dst, secondaryAspect, canvas),
                cornerRadiusPx = layout.cornerRadiusRatio * minSidePx,
                borderWidthPx = borderPx,
                opacity = 1f,
            ),
        )
    }

    private fun split(
        layout: CompositeLayout,
        canvas: ImageSize,
        primaryAspect: Float,
        secondaryAspect: Float,
        vertical: Boolean,
    ): CompositePlan {
        val primaryRect: FloatRect
        val secondaryRect: FloatRect
        if (vertical) {
            primaryRect = FloatRect(0f, 0f, 1f, 0.5f)
            secondaryRect = FloatRect(0f, 0.5f, 1f, 1f)
        } else {
            primaryRect = FloatRect(0f, 0f, 0.5f, 1f)
            secondaryRect = FloatRect(0.5f, 0f, 1f, 1f)
        }
        return CompositePlan(
            canvas = canvas,
            primary = layer(primaryRect, primaryAspect, canvas),
            secondary = LayerPlan(
                dst = secondaryRect,
                uv = uvFor(secondaryRect, secondaryAspect, canvas),
                cornerRadiusPx = 0f,
                borderWidthPx = 0f,
                opacity = 1f,
            ),
        )
    }

    private fun layer(
        dst: FloatRect,
        srcAspect: Float,
        canvas: ImageSize,
    ): LayerPlan = LayerPlan(
        dst = dst,
        uv = uvFor(dst, srcAspect, canvas),
        cornerRadiusPx = 0f,
        borderWidthPx = 0f,
        opacity = 1f,
    )

    /** 计算把 srcAspect 的图铺满 dst 区域所需的 UV 裁切（cover 语义，不拉伸）。 */
    fun uvFor(dst: FloatRect, srcAspect: Float, canvas: ImageSize): UvRect {
        val dstAspect = dst.widthPx(canvas) / dst.heightPx(canvas).coerceAtLeast(1f)
        return coverUv(srcAspect, dstAspect)
    }

    fun coverUv(srcAspect: Float, dstAspect: Float): UvRect {
        if (srcAspect <= 0f || dstAspect <= 0f) return UvRect.FULL
        return if (srcAspect > dstAspect) {
            val keep = dstAspect / srcAspect
            val trim = (1f - keep) / 2f
            UvRect(trim, 0f, 1f - trim, 1f)
        } else {
            val keep = srcAspect / dstAspect
            val trim = (1f - keep) / 2f
            UvRect(0f, trim, 1f, 1f - trim)
        }
    }

    /** 副图在画布上的像素矩形，供手势命中测试使用。 */
    fun pipRectPx(layout: CompositeLayout, canvas: ImageSize, secondary: ImageSize): FloatRect {
        val plan = plan(layout, canvas, secondary)
        val sec = plan.secondary ?: return FloatRect(0f, 0f, 0f, 0f)
        return FloatRect(
            sec.dst.left * canvas.width,
            sec.dst.top * canvas.height,
            sec.dst.right * canvas.width,
            sec.dst.bottom * canvas.height,
        )
    }
}
