package com.ultracam.app.core.render

import kotlin.math.max

/**
 * JPEG 解码采样率的唯一计算点，保持纯 JVM 可测。
 *
 * `BitmapFactory` 只接受 2 的幂采样率，因此这里保证「解码后的长边 <= maxLongSide」：
 * 长边超过上限就继续减半，而不是等到「减半后仍不小于上限」才动手。
 */
internal object JpegSampling {

    fun sampleSizeFor(width: Int, height: Int, maxLongSide: Int): Int {
        if (maxLongSide <= 0 || width <= 0 || height <= 0) return 1
        var sample = 1
        var longSide = max(width, height)
        while (longSide > maxLongSide) {
            sample *= 2
            longSide /= 2
        }
        return sample
    }
}
