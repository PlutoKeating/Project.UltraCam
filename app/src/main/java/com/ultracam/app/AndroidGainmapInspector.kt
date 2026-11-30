package com.ultracam.app

import android.graphics.BitmapFactory
import android.os.Build
import androidx.annotation.RequiresApi
import com.ultracam.app.core.render.GainmapInspector
import com.ultracam.app.core.render.HdrInspection

/**
 * 用平台 API 读取 JPEG_R / Ultra HDR 的增益图。
 *
 * - API 34+：`BitmapFactory` 解出基础图后，用 `Bitmap.hasGainmap()` /
 *   `Bitmap.getGainmap()` 判断并读出增益图尺寸；
 * - API 33：平台没有增益图 API，直接返回「没有增益图」，绝不调用不存在的方法。
 *
 * 实现只读字节，解码出的基础位图会立即回收；`Gainmap` 的内容位图由基础位图持有，
 * 不能单独 recycle。
 */
class AndroidGainmapInspector : GainmapInspector {

    override fun inspect(bytes: ByteArray): HdrInspection {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return HdrInspection(hasGainMap = false)
        }
        return inspectGainmap(bytes)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun inspectGainmap(bytes: ByteArray): HdrInspection {
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: return HdrInspection(hasGainMap = false)
        return try {
            if (!bitmap.hasGainmap()) {
                HdrInspection(hasGainMap = false, width = bitmap.width, height = bitmap.height)
            } else {
                val contents = bitmap.gainmap?.gainmapContents
                HdrInspection(
                    hasGainMap = true,
                    width = bitmap.width,
                    height = bitmap.height,
                    gainMapWidth = contents?.width ?: 0,
                    gainMapHeight = contents?.height ?: 0,
                )
            }
        } finally {
            bitmap.recycle()
        }
    }
}
