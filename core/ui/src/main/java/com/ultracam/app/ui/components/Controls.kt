package com.ultracam.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.ultracam.app.core.model.StylePreset
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTypography

/** 发丝线滑杆：白色 14% 轨道 + 白点，已选段用冰蓝。 */
@Composable
fun HairlineSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    activeColor: Color = Qz.Ice,
    enabled: Boolean = true,
) {
    var widthPx = 0f
    val gestures = if (enabled) {
        Modifier
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    if (widthPx > 0f) onValueChange((offset.x / widthPx).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    if (widthPx > 0f) onValueChange((change.position.x / widthPx).coerceIn(0f, 1f))
                }
            }
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = value.coerceIn(0f, 1f),
                    range = 0f..1f,
                )
                if (enabled) {
                    setProgress { target ->
                        onValueChange(target.coerceIn(0f, 1f))
                        true
                    }
                } else {
                    disabled()
                }
            }
            .then(gestures),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp),
        ) {
            widthPx = size.width
            val y = size.height / 2f
            val x = (size.width * value.coerceIn(0f, 1f))
                .coerceIn(6.dp.toPx(), size.width - 6.dp.toPx())
            drawLine(
                color = Qz.LineControl,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx(),
            )
            drawLine(
                color = if (enabled) activeColor else Qz.InkMuted,
                start = Offset(0f, y),
                end = Offset(x, y),
                strokeWidth = 1.dp.toPx(),
            )
            drawCircle(
                color = if (enabled) Qz.Ink else Qz.InkQuiet,
                radius = 3.dp.toPx(),
                center = Offset(x, y),
            )
        }
    }
}

/** 带数值的滑杆行。 */
@Composable
fun SliderRow(
    label: String,
    value: Float,
    formatted: String,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { if (!enabled) disabled() },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                color = if (enabled) Qz.InkSupport else Qz.InkQuiet,
                style = UltraCamTypography.bodyMedium,
            )
            Mono(
                text = formatted,
                color = if (enabled) Qz.Ice else Qz.InkQuiet,
                size = Qz.TypeScale.monoLarge,
            )
        }
        HairlineSlider(
            value = value,
            onValueChange = onValueChange,
            label = label,
            enabled = enabled,
        )
    }
}

/** 开关行：选中是冰蓝小圆点，未选是白色 18%，没有色块与阴影。 */
@Composable
fun ToggleRow(
    label: String,
    description: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val spoken = if (description != null) "$label. $description" else label
    Row(
        modifier = modifier
            .fillMaxWidth()
            .minimumTouchTarget()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .semantics {
                contentDescription = spoken
            }
            .padding(vertical = Qz.Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = if (enabled) Qz.Ink else Qz.InkQuiet,
                style = UltraCamTypography.bodyLarge,
            )
            if (description != null) {
                Text(
                    text = description,
                    color = Qz.InkSecondary,
                    style = UltraCamTypography.bodyMedium,
                    modifier = Modifier.padding(top = Qz.Space.xxs),
                )
            }
        }
        Box(
            modifier = Modifier.size(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Box(
                    Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Qz.Ice.copy(alpha = 0.16f)),
                )
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(Qz.Ice),
                )
            } else {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(Qz.Ink.copy(alpha = 0.18f)),
                )
            }
        }
    }
}

/** 分段选择：选中项下方一条冰蓝短线。窄屏或大字号时选项换行，不裁剪。 */
@Composable
fun SegmentedRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    FlowRow(
        modifier = modifier.semantics { if (!enabled) disabled() },
        horizontalArrangement = Arrangement.spacedBy(Qz.Space.lg),
        verticalArrangement = Arrangement.spacedBy(Qz.Space.xxs),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .minimumTouchTarget()
                    .selectable(
                        selected = selected,
                        enabled = enabled,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    )
                    .semantics {
                        contentDescription = label
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Mono(
                        text = label,
                        color = if (selected) Qz.Ink else Qz.InkQuiet,
                        size = Qz.TypeScale.monoLarge,
                        maxLines = Int.MAX_VALUE,
                    )
                    Box(
                        Modifier
                            .padding(top = Qz.Space.xs)
                            .width(14.dp)
                            .height(1.dp)
                            .background(if (selected) Qz.Ice else Color.Transparent),
                    )
                }
            }
        }
    }
}

/** 风格条：真实缩略图 + 圆环选中态。 */
@Composable
fun StyleStrip(
    presets: List<StylePreset>,
    selectedId: String,
    chinese: Boolean,
    onSelect: (StylePreset) -> Unit,
    modifier: Modifier = Modifier,
    thumbnails: Map<String, android.graphics.Bitmap> = emptyMap(),
    enabled: Boolean = true,
    onVisibleEntries: ((List<String>) -> Unit)? = null,
) {
    val listState = rememberLazyListState()
    if (onVisibleEntries != null) {
        LaunchedEffect(listState, onVisibleEntries) {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.key as String } }
                .collect(onVisibleEntries)
        }
    }
    LazyRow(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup()
            .semantics { if (!enabled) disabled() },
        horizontalArrangement = Arrangement.spacedBy(Qz.Space.md),
        contentPadding = PaddingValues(horizontal = Qz.Space.lg),
    ) {
        items(presets, key = { it.id }) { preset ->
            val selected = preset.id == selectedId
            val name = preset.name(chinese)
            Box(
                modifier = Modifier
                    .minimumTouchTarget()
                    .selectable(
                        selected = selected,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onSelect(preset) },
                    )
                    .semantics {
                        contentDescription = name
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                        val bitmap = thumbnails[preset.id]
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape),
                                contentScale = ContentScale.Crop,
                            )
                        } else {
                            Box(
                                Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(Qz.Ink.copy(alpha = if (selected) 0.9f else 0.22f)),
                            )
                        }
                        if (selected) {
                            Canvas(Modifier.size(32.dp)) {
                                drawCircle(
                                    color = Qz.Ice,
                                    radius = size.minDimension / 2f - 1f,
                                    style = Stroke(width = 1.dp.toPx()),
                                )
                            }
                        }
                    }
                    Mono(
                        text = name,
                        color = if (selected) Qz.Ice else Qz.InkQuiet,
                        size = Qz.TypeScale.mono,
                        modifier = Modifier.padding(top = Qz.Space.xxs),
                    )
                }
            }
        }
    }
}
