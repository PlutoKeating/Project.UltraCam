package com.ultracam.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ultracam.app.ui.theme.Qz

/** 界面里用到的全部图形符号。全部用线画，不用彩色图标、不用 emoji。 */
enum class Glyph {
    FLASH,
    SETTINGS,
    GALLERY,
    SHARE,
    TRASH,
    BACK,
}

@Composable
fun GlyphIcon(
    glyph: Glyph,
    modifier: Modifier = Modifier,
    color: Color = Qz.contentPrimary,
    size: Dp = 18.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round)
        val cx = w / 2f
        val cy = h / 2f
        when (glyph) {
            Glyph.FLASH -> {
                val path = Path().apply {
                    moveTo(cx + w * 0.10f, h * 0.10f)
                    lineTo(w * 0.36f, cy)
                    lineTo(cx, cy)
                    lineTo(w * 0.40f, h * 0.90f)
                    lineTo(w * 0.64f, cy)
                    lineTo(w * 0.40f, cy)
                }
                drawPath(path, color, style = stroke)
            }

            Glyph.SETTINGS -> {
                for (index in 0..2) {
                    val y = h * (0.28f + index * 0.22f)
                    drawLine(color, Offset(w * 0.16f, y), Offset(w * 0.84f, y), strokeWidth = stroke.width)
                    val knobX = if (index == 1) w * 0.62f else w * 0.36f
                    drawCircle(color, radius = w * 0.07f, center = Offset(knobX, y), style = Stroke(width = stroke.width))
                }
            }

            Glyph.GALLERY -> {
                drawRect(
                    color = color,
                    topLeft = Offset(w * 0.16f, h * 0.16f),
                    size = androidx.compose.ui.geometry.Size(w * 0.68f, h * 0.68f),
                    style = stroke,
                )
                drawLine(color, Offset(w * 0.16f, h * 0.62f), Offset(w * 0.40f, h * 0.40f), strokeWidth = stroke.width)
                drawLine(color, Offset(w * 0.40f, h * 0.40f), Offset(w * 0.62f, h * 0.62f), strokeWidth = stroke.width)
            }

            Glyph.SHARE -> {
                drawLine(color, Offset(cx, h * 0.18f), Offset(cx, h * 0.62f), strokeWidth = stroke.width)
                drawLine(color, Offset(w * 0.34f, h * 0.36f), Offset(cx, h * 0.18f), strokeWidth = stroke.width)
                drawLine(color, Offset(w * 0.66f, h * 0.36f), Offset(cx, h * 0.18f), strokeWidth = stroke.width)
                drawLine(color, Offset(w * 0.24f, h * 0.62f), Offset(w * 0.24f, h * 0.84f), strokeWidth = stroke.width)
                drawLine(color, Offset(w * 0.24f, h * 0.84f), Offset(w * 0.76f, h * 0.84f), strokeWidth = stroke.width)
                drawLine(color, Offset(w * 0.76f, h * 0.84f), Offset(w * 0.76f, h * 0.62f), strokeWidth = stroke.width)
            }

            Glyph.TRASH -> {
                drawLine(color, Offset(w * 0.26f, h * 0.30f), Offset(w * 0.74f, h * 0.30f), strokeWidth = stroke.width)
                drawLine(color, Offset(w * 0.34f, h * 0.30f), Offset(w * 0.38f, h * 0.82f), strokeWidth = stroke.width)
                drawLine(color, Offset(w * 0.66f, h * 0.30f), Offset(w * 0.62f, h * 0.82f), strokeWidth = stroke.width)
                drawLine(color, Offset(w * 0.38f, h * 0.82f), Offset(w * 0.62f, h * 0.82f), strokeWidth = stroke.width)
                drawLine(color, Offset(w * 0.42f, h * 0.22f), Offset(w * 0.58f, h * 0.22f), strokeWidth = stroke.width)
            }

            Glyph.BACK -> {
                drawLine(color, Offset(w * 0.60f, h * 0.22f), Offset(w * 0.34f, h * 0.50f), strokeWidth = stroke.width)
                drawLine(color, Offset(w * 0.34f, h * 0.50f), Offset(w * 0.60f, h * 0.78f), strokeWidth = stroke.width)
            }
        }
    }
}
