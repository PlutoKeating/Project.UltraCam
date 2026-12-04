package com.ultracam.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ultracam.app.core.model.StylePreset
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTypography

internal object StyleStripVisualContract {
    val fallbackDotSize = Qz.led
    val selectedRingSize = 32.dp
    val selectedFallbackColor = Qz.statusAutomatic
    val unselectedFallbackColor = Qz.contentPrimary.copy(alpha = 0.22f)
}

/** 发丝线滑杆：白色 14% 轨道 + 白点，已选段用冰蓝。 */
@Composable
fun HairlineSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    activeColor: Color = Qz.statusAutomatic,
    enabled: Boolean = true,
) {
    val state = rememberSliderState(value = value.coerceIn(0f, 1f))
    LaunchedEffect(value) {
        state.value = value.coerceIn(0f, 1f)
    }
    Slider(
        state = state,
        onValueChange = onValueChange,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Qz.controlMinimum)
            .semantics { contentDescription = label },
        colors = SliderDefaults.colors(
            thumbColor = Qz.contentPrimary,
            activeTrackColor = activeColor,
            inactiveTrackColor = Qz.structuralControl,
            disabledThumbColor = Qz.contentDisabled,
            disabledActiveTrackColor = Qz.contentDisabled,
            disabledInactiveTrackColor = Qz.structuralHairline,
        ),
        thumb = {
            Box(
                Modifier
                    .size(Qz.led)
                    .clip(CircleShape)
                    .background(if (enabled) Qz.contentPrimary else Qz.contentDisabled),
            )
        },
        track = { sliderState ->
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(16.dp),
            ) {
                val fraction = sliderState.coercedValueAsFraction.coerceIn(0f, 1f)
                val y = size.height / 2f
                drawLine(
                    color = if (enabled) Qz.structuralControl else Qz.structuralHairline,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = Qz.Stroke.hair.toPx(),
                )
                drawLine(
                    color = if (enabled) activeColor else Qz.contentDisabled,
                    start = Offset(0f, y),
                    end = Offset(size.width * fraction, y),
                    strokeWidth = Qz.Stroke.hair.toPx(),
                )
            }
        },
    )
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
                color = if (enabled) Qz.contentSupporting else Qz.contentDisabled,
                style = UltraCamTypography.bodyMedium,
            )
            Mono(
                text = formatted,
                color = if (enabled) Qz.statusAutomatic else Qz.contentDisabled,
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

/** 整行可点的 Material 开关；文字与控件共享一份 switch 语义。 */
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
                color = if (enabled) Qz.contentPrimary else Qz.contentDisabled,
                style = UltraCamTypography.bodyLarge,
            )
            if (description != null) {
                Text(
                    text = description,
                    color = Qz.contentSecondary,
                    style = UltraCamTypography.bodyMedium,
                    modifier = Modifier.padding(top = Qz.Space.xxs),
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            modifier = Modifier.clearAndSetSemantics { },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Qz.mediaSurface,
                checkedTrackColor = Qz.statusAutomatic,
                checkedBorderColor = Qz.statusAutomatic,
                uncheckedThumbColor = Qz.contentSupporting,
                uncheckedTrackColor = Qz.mediaSurface,
                uncheckedBorderColor = Qz.structuralStrong,
                disabledCheckedThumbColor = Qz.contentDisabled,
                disabledCheckedTrackColor = Qz.structuralControl,
                disabledUncheckedThumbColor = Qz.contentDisabled,
                disabledUncheckedTrackColor = Qz.mediaSurface,
                disabledUncheckedBorderColor = Qz.structuralControl,
            ),
        )
    }
}

/** 分段选择：选中项同时使用轮廓、方形刻度与文字语义。 */
@Composable
fun ModeSelector(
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
            val contract = SharedComponentContracts.modeSelector
            val selectionColor = if (enabled) contract.selectedColor else Qz.contentDisabled
            val selectionShape = contract.selectedShape
            val selectedDecoration = if (selected) {
                Modifier
                    .clip(selectionShape)
                    .background(selectionColor.copy(alpha = 0.10f))
                    .border(Qz.Stroke.hair, selectionColor, selectionShape)
            } else {
                Modifier
            }
            Box(
                modifier = selectedDecoration
                    .sizeIn(
                        minWidth = contract.minimumWidth,
                        minHeight = contract.minimumHeight,
                    )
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
                Row(
                    modifier = Modifier.padding(horizontal = Qz.Space.xs),
                    horizontalArrangement = Arrangement.spacedBy(Qz.Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selected) {
                        Box(
                            Modifier
                                .size(5.dp)
                                .background(selectionColor),
                        )
                    }
                    Mono(
                        text = label,
                        color = when {
                            !enabled -> Qz.contentDisabled
                            selected -> Qz.contentPrimary
                            else -> Qz.contentSecondary
                        },
                        size = Qz.TypeScale.monoLarge,
                        maxLines = Int.MAX_VALUE,
                    )
                }
            }
        }
    }
}

/** Compatibility entry point for feature screens migrating to [ModeSelector]. */
@Composable
fun SegmentedRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) = ModeSelector(
    options = options,
    selectedIndex = selectedIndex,
    onSelect = onSelect,
    modifier = modifier,
    enabled = enabled,
)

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
            val contract = SharedComponentContracts.styleStrip
            val selectionColor = if (enabled) contract.selectedColor else Qz.contentDisabled
            Box(
                modifier = Modifier
                    .sizeIn(
                        minWidth = contract.minimumWidth,
                        minHeight = contract.minimumHeight,
                    )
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
                                    .clip(contract.selectedShape)
                                    .testTag("style_thumbnail_${preset.id}"),
                                contentScale = ContentScale.Crop,
                            )
                        } else {
                            Box(
                                Modifier
                                    .size(StyleStripVisualContract.fallbackDotSize)
                                    .clip(contract.selectedShape)
                                    .background(
                                        when {
                                            !enabled -> Qz.contentDisabled
                                            selected -> StyleStripVisualContract.selectedFallbackColor
                                            else -> StyleStripVisualContract.unselectedFallbackColor
                                        },
                                    )
                                    .testTag("style_fallback_${preset.id}"),
                            )
                        }
                        if (selected) {
                            Box(
                                Modifier
                                    .size(StyleStripVisualContract.selectedRingSize)
                                    .border(Qz.Stroke.hair, selectionColor, contract.selectedShape)
                                    .testTag("style_selected_ring_${preset.id}"),
                            )
                        }
                    }
                    Mono(
                        text = name,
                        color = when {
                            !enabled -> Qz.contentDisabled
                            selected -> Qz.selectedControlColor
                            else -> Qz.contentSecondary
                        },
                        size = Qz.TypeScale.mono,
                        modifier = Modifier
                            .padding(top = Qz.Space.xxs)
                            .widthIn(max = 96.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
