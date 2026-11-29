package com.ultracam.app.core.render

import com.ultracam.app.core.model.CompositePlan
import com.ultracam.app.core.model.FloatRect
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LayerPlan
import com.ultracam.app.core.model.UvRect
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * CPU 合成器：把两张已经调好色的图按 [CompositePlan] 叠成一张。
 *
 * 与 GPU 合成器使用同一份几何计划、同一套圆角与描边语义，
 * 因此显式降级（设备 EGL 初始化失败）时成片构图不会变。
 */
object PixelCompositor {

    fun render(
        primary: IntArray,
        primarySize: ImageSize,
        secondary: IntArray?,
        secondarySize: ImageSize?,
        plan: CompositePlan,
        borderColor: Int,
        backgroundColor: Int = 0xFF000000.toInt(),
    ): IntArray {
        require(primary.size == primarySize.width * primarySize.height) {
            "主图像素数量 ${primary.size} 与 $primarySize 不符"
        }
        val canvas = plan.canvas
        val layer = plan.secondary
        val hasSecondary = secondary != null && secondarySize != null && layer != null
        if (hasSecondary) {
            require(secondary!!.size == secondarySize!!.width * secondarySize!!.height) {
                "副图像素数量 ${secondary.size} 与 $secondarySize 不符"
            }
        }

        val out = IntArray(canvas.width * canvas.height)
        val primaryDst = plan.primary.dst
        val primaryUv = plan.primary.uv
        val primaryDirect = primaryDst.isFullCanvas && primaryUv == UvRect.FULL &&
            primarySize.width == canvas.width && primarySize.height == canvas.height

        if (primaryDirect) {
            primary.copyInto(out)
        }

        for (y in 0 until canvas.height) {
            for (x in 0 until canvas.width) {
                val index = y * canvas.width + x
                var color = if (primaryDirect) {
                    out[index]
                } else {
                    sampleAt(primary, primarySize, primaryDst, primaryUv, x, y, canvas) ?: backgroundColor
                }

                if (hasSecondary) {
                    val dst = layer!!.dst
                    val widthPx = dst.width * canvas.width
                    val heightPx = dst.height * canvas.height
                    val localX = x - dst.left * canvas.width
                    val localY = y - dst.top * canvas.height
                    if (localX >= 0f && localY >= 0f && localX < widthPx && localY < heightPx) {
                        val distance = roundedRectDistance(localX, localY, widthPx, heightPx, layer.cornerRadiusPx)
                        // 内部一律满覆盖；只有越过边界后 1px 内做抗锯齿。
                        // 否则铺满画布的图层会在每条边出现半透明缝。
                        val coverage = if (distance <= 0f) 1f else (1f - distance).coerceIn(0f, 1f)
                        if (coverage > 0f) {
                            val secondaryColor = sampleAt(
                                secondary!!,
                                secondarySize!!,
                                dst,
                                layer.uv,
                                x,
                                y,
                                canvas,
                            )
                            color = if (secondaryColor == null) {
                                color
                            } else if (layer.borderWidthPx > 0f && distance > -layer.borderWidthPx) {
                                blend(color, borderColor, coverage)
                            } else {
                                blend(color, secondaryColor, layer.opacity * coverage)
                            }
                        }
                    }
                }
                out[index] = color
            }
        }
        return out
    }

    private fun roundedRectDistance(
        localX: Float,
        localY: Float,
        width: Float,
        height: Float,
        cornerRadius: Float,
    ): Float {
        val radius = min(cornerRadius, min(width, height) / 2f)
        val halfWidth = width / 2f
        val halfHeight = height / 2f
        val qx = abs(localX - halfWidth) - (halfWidth - radius)
        val qy = abs(localY - halfHeight) - (halfHeight - radius)
        val outsideX = max(qx, 0f)
        val outsideY = max(qy, 0f)
        return sqrt(outsideX * outsideX + outsideY * outsideY) + min(max(qx, qy), 0f) - radius
    }

    private fun sampleAt(
        pixels: IntArray,
        size: ImageSize,
        dst: FloatRect,
        uv: UvRect,
        canvasX: Int,
        canvasY: Int,
        canvas: ImageSize,
    ): Int? {
        val widthPx = dst.width * canvas.width
        val heightPx = dst.height * canvas.height
        if (widthPx <= 0f || heightPx <= 0f) return null
        val localX = canvasX - dst.left * canvas.width
        val localY = canvasY - dst.top * canvas.height
        if (localX < 0f || localY < 0f || localX >= widthPx || localY >= heightPx) return null
        val u = uv.u0 + (uv.u1 - uv.u0) * (localX / widthPx)
        val v = uv.v0 + (uv.v1 - uv.v0) * (localY / heightPx)
        return bilinear(pixels, size, u, v)
    }

    private fun bilinear(pixels: IntArray, size: ImageSize, u: Float, v: Float): Int {
        val fx = (u * size.width - 0.5f).coerceIn(0f, (size.width - 1).toFloat())
        val fy = (v * size.height - 0.5f).coerceIn(0f, (size.height - 1).toFloat())
        val x0 = floor(fx).toInt()
        val y0 = floor(fy).toInt()
        val x1 = min(x0 + 1, size.width - 1)
        val y1 = min(y0 + 1, size.height - 1)
        val tx = fx - x0
        val ty = fy - y0
        val c00 = pixels[y0 * size.width + x0]
        val c10 = pixels[y0 * size.width + x1]
        val c01 = pixels[y1 * size.width + x0]
        val c11 = pixels[y1 * size.width + x1]
        val r = lerp(lerpChannel(c00, c10, tx, 16), lerpChannel(c01, c11, tx, 16), ty)
        val g = lerp(lerpChannel(c00, c10, tx, 8), lerpChannel(c01, c11, tx, 8), ty)
        val b = lerp(lerpChannel(c00, c10, tx, 0), lerpChannel(c01, c11, tx, 0), ty)
        val a = lerp(lerpChannel(c00, c10, tx, 24), lerpChannel(c01, c11, tx, 24), ty)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun lerpChannel(a: Int, b: Int, t: Float, shift: Int): Int {
        val ca = (a shr shift) and 0xFF
        val cb = (b shr shift) and 0xFF
        return (ca + (cb - ca) * t).toInt().coerceIn(0, 255)
    }

    private fun lerp(a: Int, b: Int, t: Float): Int = (a + (b - a) * t).toInt().coerceIn(0, 255)

    private fun blend(base: Int, top: Int, opacity: Float): Int {
        val alpha = ((top ushr 24) and 0xFF) / 255f * opacity.coerceIn(0f, 1f)
        if (alpha <= 0f) return base
        val r = lerp((base shr 16) and 0xFF, (top shr 16) and 0xFF, alpha)
        val g = lerp((base shr 8) and 0xFF, (top shr 8) and 0xFF, alpha)
        val b = lerp(base and 0xFF, top and 0xFF, alpha)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
