package com.ultracam.app.core.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import kotlin.math.max

/**
 * 水印：左下角两行等宽小字 + 一条 1px 发丝线，与设计系统一致（不用色块、不用阴影）。
 * 直接画在成片位图上，导出即带水印。
 */
object WatermarkPainter {

    fun paint(bitmap: Bitmap, text: String) {
        if (!bitmap.isMutable) return
        val canvas = Canvas(bitmap)
        val unit = max(bitmap.width, bitmap.height) / 1000f
        val margin = 26f * unit
        val lineHeight = 30f * unit

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            alpha = 235
            textSize = 21f * unit
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            letterSpacing = 0.06f
        }
        val hairline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            alpha = 46
            strokeWidth = max(1f, 1f * unit)
        }

        val lines = text.trim().lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return
        var baseline = bitmap.height - margin - (lines.size - 1) * lineHeight
        for (line in lines) {
            canvas.drawText(line, margin, baseline, textPaint)
            baseline += lineHeight
        }
        val lineY = bitmap.height - margin - (lines.size - 1) * lineHeight - 26f * unit
        canvas.drawLine(margin, lineY, margin + 84f * unit, lineY, hairline)
    }
}
