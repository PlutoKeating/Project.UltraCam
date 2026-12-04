package com.ultracam.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTypography
import com.ultracam.app.ui.theme.monoTextStyle

internal data class SharedComponentContract(
    val minimumWidth: Dp,
    val minimumHeight: Dp,
)

internal data class SelectedComponentContract(
    val minimumWidth: Dp,
    val minimumHeight: Dp,
    val selectedShape: Shape,
    val selectedColor: Color,
)

internal object SharedComponentContracts {
    val statusSignal = SharedComponentContract(Qz.controlMinimum, Qz.controlMinimum)
    val cameraShutter = SharedComponentContract(Qz.shutterSize, Qz.shutterSize)
    val modeSelector = SelectedComponentContract(
        Qz.controlMinimum,
        Qz.controlMinimum,
        selectedShape = Qz.selectedControlShape,
        selectedColor = Qz.selectedControlColor,
    )
    val styleStrip = SelectedComponentContract(
        Qz.controlMinimum,
        Qz.controlMinimum,
        selectedShape = CircleShape,
        selectedColor = Qz.selectedControlColor,
    )
    val screenHeader = SharedComponentContract(Qz.controlMinimum, Qz.controlMinimum)
}

enum class StatusTone {
    AUTOMATIC,
    NEEDS_HUMAN,
    NEUTRAL,
}

/**
 * 48dp 最小命中区域：只扩大可点击范围，不改变内部视觉直径/字号。
 * 用显式 `sizeIn` 而不是依赖 Material 的交互尺寸 local，行为在测试与真机上一致。
 */
fun Modifier.minimumTouchTarget(): Modifier =
    sizeIn(minWidth = Qz.controlMinimum, minHeight = Qz.controlMinimum)

/** 1px 发丝线。所有分组靠它，而不是卡片。 */
@Composable
fun Hairline(
    modifier: Modifier = Modifier,
    color: Color = Qz.structuralHairline,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(color),
    )
}

/** 等宽元信息：状态、参数、编号。 */
@Composable
fun Mono(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Qz.contentSecondary,
    size: TextUnit = Qz.TypeScale.mono,
    weight: FontWeight = FontWeight.Normal,
    letterSpacing: TextUnit = 0.04.em,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Clip,
    textAlign: TextAlign? = null,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
        textAlign = textAlign,
        style = monoTextStyle(size = size, weight = weight, letterSpacing = letterSpacing),
    )
}

/** 编号：两位数等宽，用于步骤与列表序号。 */
@Composable
fun Index(text: String, color: Color = Qz.contentSecondary) {
    Mono(
        text = text,
        color = color,
        size = Qz.TypeScale.index,
        weight = FontWeight.Medium,
        letterSpacing = 0.08.em,
    )
}

/** 6dp LED：全应用唯一会发光的东西。 */
@Composable
fun Led(
    modifier: Modifier = Modifier,
    color: Color = Qz.statusAutomatic,
) {
    Box(contentAlignment = Alignment.Center, modifier = modifier.size(Qz.led * 3)) {
        Box(
            Modifier
                .size(Qz.led * 2.4f)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.10f)),
        )
        Box(
            Modifier
                .size(Qz.led)
                .clip(CircleShape)
                .background(color),
        )
    }
}

/** Compact status with a geometric signal and readable text; colour is never the only cue. */
@Composable
fun StatusSignal(
    label: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
) {
    val color = when (tone) {
        StatusTone.AUTOMATIC -> Qz.statusAutomatic
        StatusTone.NEEDS_HUMAN -> Qz.statusNeedsHuman
        StatusTone.NEUTRAL -> Qz.contentSupporting
    }
    Row(
        modifier = modifier.sizeIn(
            minWidth = SharedComponentContracts.statusSignal.minimumWidth,
            minHeight = SharedComponentContracts.statusSignal.minimumHeight,
        ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Qz.Space.xs),
    ) {
        Led(color = color)
        Mono(text = label, color = color, weight = FontWeight.Medium)
    }
}

/** 十字准星：构图参考线交点的几何原语。 */
@Composable
fun Crosshair(color: Color = Qz.contentPrimary.copy(alpha = 0.35f), size: Int = 12) {
    Box(Modifier.size(size.dp)) {
        Box(
            Modifier
                .width(1.dp)
                .height(size.dp)
                .background(color),
        )
        Box(
            Modifier
                .width(size.dp)
                .height(1.dp)
                .background(color),
        )
    }
}

/**
 * 描边圆钮：不填充，保证一屏只有一个白色实心。
 *
 * 视觉直径由 [size] 保持原样；外圈用 [minimumTouchTarget] 把命中区域
 * 扩到至少 48dp，[label] 是 TalkBack 读到的本地化动作名。
 */
@Composable
fun CircleButton(
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    size: Int = 42,
    borderColor: Color = Qz.structuralControl,
    stateDescription: String? = null,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .minimumTouchTarget()
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = label
                if (stateDescription != null) this.stateDescription = stateDescription
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(size.dp)
                .clip(CircleShape)
                .background(Qz.mediaSurface.copy(alpha = 0.42f))
                .border(1.dp, borderColor, CircleShape),
            contentAlignment = Alignment.Center,
            content = content,
        )
    }
}

/** 白底黑字的唯一主按钮。 */
@Composable
fun CameraShutter(
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    recording: Boolean = false,
) {
    Box(
        modifier = modifier
            .minimumTouchTarget()
            .size(
                width = SharedComponentContracts.cameraShutter.minimumWidth,
                height = SharedComponentContracts.cameraShutter.minimumHeight,
            )
            .clip(CircleShape)
            .background(if (enabled) Qz.contentPrimary else Qz.contentDisabled)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = label
            },
        contentAlignment = Alignment.Center,
    ) {
        if (recording) {
            Box(
                Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Qz.mediaSurface),
            )
        }
    }
}

/** Compatibility entry point for feature screens migrating to [CameraShutter]. */
@Composable
fun ShutterButton(
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    recording: Boolean = false,
) = CameraShutter(
    onClick = onClick,
    label = label,
    modifier = modifier,
    enabled = enabled,
    recording = recording,
)

/** 圆角描边的画中画取景框：与成片同一套圆角/描边比例。 */
@Composable
fun PipFrame(
    modifier: Modifier = Modifier,
    cornerRadius: Int = 10,
    borderColor: Color = Qz.contentPrimary.copy(alpha = 0.55f),
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius.dp))
            .background(Qz.mediaWell),
    ) {
        content()
        Box(
            Modifier
                .matchParentSize()
                .border(1.5.dp, borderColor, RoundedCornerShape(cornerRadius.dp)),
        )
    }
}

/** 一行「标签 + 值」，靠发丝线分隔。 */
@Composable
fun LabelValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = Qz.contentBody,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = Qz.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, color = Qz.contentSupporting, style = UltraCamTypography.bodyMedium)
        Mono(text = value, color = valueColor, size = Qz.TypeScale.monoLarge)
    }
}
