package com.ultracam.app.feature.gallery

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.ultracam.app.core.ui.R
import com.ultracam.app.core.gallery.CaptureSidecar
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.LayoutPreset
import com.ultracam.app.core.model.RoleOriginals
import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePresets
import com.ultracam.app.core.render.ImagePipeline
import com.ultracam.app.core.render.JpegIo
import com.ultracam.app.core.storage.CaptureStorage
import com.ultracam.app.core.storage.MediaStoreGallery
import com.ultracam.app.core.storage.PhotoPersistence
import com.ultracam.app.core.style.StyleRepository
import com.ultracam.app.core.style.StyleStripEntries
import com.ultracam.app.ui.components.CircleButton
import com.ultracam.app.ui.components.Glyph
import com.ultracam.app.ui.components.GlyphIcon
import com.ultracam.app.ui.components.Hairline
import com.ultracam.app.ui.components.Mono
import com.ultracam.app.ui.components.ScreenHeader
import com.ultracam.app.ui.components.SegmentedRow
import com.ultracam.app.ui.components.SliderRow
import com.ultracam.app.ui.components.StyleStrip
import com.ultracam.app.ui.components.minimumTouchTarget
import com.ultracam.app.ui.usesChineseResources
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTypography
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DetailUiState(
    val loading: Boolean = true,
    val preview: Bitmap? = null,
    val style: StyleParams = StyleParams(),
    val layout: CompositeLayout = CompositeLayout.DEFAULT,
    val canReEdit: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: String? = null,
    val removed: Boolean = false,
    val shareUri: Uri? = null,
    val styleEntries: List<com.ultracam.app.core.model.StylePreset> = StylePresets.ALL,
    val selectedEntryId: String = StylePresets.NATURAL_ID,
)

/**
 * 详情与再编辑。
 *
 * 只要原图还在（`filesDir/captures/<id>/` 或其共享原图集合），改风格/改版式就是
 * 重新渲染一次，不动原始文件；另存为会写成一张新照片并引用同一个原图集合，
 * 不复制原图，两张都能继续再编辑。
 */
class DetailViewModel(
    private val gallery: MediaStoreGallery,
    private val storage: CaptureStorage,
    private val persistence: PhotoPersistence,
    private val pipeline: ImagePipeline,
    private val styleRepository: StyleRepository,
) : ViewModel() {

    private val mutableState = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = mutableState.asStateFlow()

    private var uri: Uri? = null
    private var captureId: String? = null
    private var originals: RoleOriginals? = null
    private var sidecar: CaptureSidecar? = null
    private var previewJob: Job? = null

    fun load(uri: Uri) {
        this.uri = uri
        viewModelScope.launch {
            mutableState.value = DetailUiState(loading = true)
            captureId = gallery.captureIdOf(uri)
            val loadedSidecar = captureId?.let { id ->
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { storage.loadSidecar(id) }
            }
            originals = captureId?.let { id ->
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { storage.loadOriginals(id) }
            }
            sidecar = loadedSidecar
            val style = loadedSidecar?.style ?: StyleParams()
            val layout = loadedSidecar?.layout ?: CompositeLayout.DEFAULT
            val bitmap = originals?.let { renderPreview(it, style, layout) }
                ?: gallery.loadBitmap(uri, 1600)
            mutableState.value = DetailUiState(
                loading = false,
                preview = bitmap,
                style = style,
                layout = layout,
                canReEdit = originals != null,
                error = if (originals == null) "这张照片没有留下原图，只能查看不能重改" else null,
                shareUri = uri,
                styleEntries = StyleStripEntries.build(styleRepository),
                selectedEntryId = StyleStripEntries.entryIdOf(style),
            )
        }
    }

    fun setPreset(entryId: String) {
        val style = StyleStripEntries.paramsFor(entryId, mutableState.value.style)
        update(
            style = style,
            selectedEntryId = entryId,
            styleEntries = StyleStripEntries.build(styleRepository),
        )
    }

    fun setIntensity(value: Float) {
        update(style = mutableState.value.style.copy(intensity = value))
    }

    fun setLayoutPreset(preset: LayoutPreset) {
        update(layout = mutableState.value.layout.copy(preset = preset))
    }

    fun swapPrimary() {
        update(layout = mutableState.value.layout.copy(primaryIsBack = !mutableState.value.layout.primaryIsBack))
    }

    private fun update(
        style: StyleParams? = null,
        layout: CompositeLayout? = null,
        selectedEntryId: String? = null,
        styleEntries: List<com.ultracam.app.core.model.StylePreset>? = null,
    ) {
        val nextStyle = (style ?: mutableState.value.style).sanitized()
        val nextLayout = layout ?: mutableState.value.layout
        mutableState.value = mutableState.value.copy(
            style = nextStyle,
            layout = nextLayout,
            error = null,
            selectedEntryId = selectedEntryId ?: StyleStripEntries.entryIdOf(nextStyle),
            styleEntries = styleEntries ?: mutableState.value.styleEntries,
        )
        val originals = originals ?: return
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            delay(220)
            val bitmap = renderPreview(originals, nextStyle, nextLayout)
            // 不回收上一张预览：Compose 可能仍在绘制它，交给 GC 更安全。
            mutableState.value = mutableState.value.copy(preview = bitmap)
        }
    }

    private suspend fun renderPreview(
        originals: RoleOriginals,
        style: StyleParams,
        layout: CompositeLayout,
    ): Bitmap? = try {
        val primaryIsBack = originals.effectivePrimaryIsBack(layout.primaryIsBack)
        val (primary, secondary) = originals.ordered(primaryIsBack)
        val output = pipeline.render(
            primaryJpeg = primary,
            secondaryJpeg = secondary,
            primaryIsBack = primaryIsBack,
            layout = layout,
            style = style,
            capturedAtMillis = sidecar?.capturedAtMillis ?: System.currentTimeMillis(),
            mirrorFront = sidecar?.mirrorFront ?: true,
            watermarkText = sidecar?.watermarkText,
            maxLongSide = PREVIEW_LONG_SIDE,
        )
        JpegIo.decode(output.jpeg)
    } catch (error: Throwable) {
        mutableState.value = mutableState.value.copy(error = error.message ?: "渲染失败")
        null
    }

    fun saveAsNew() {
        val originals = originals ?: return
        val sourceCaptureId = captureId ?: return
        if (mutableState.value.saving) return
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(saving = true, error = null)
            try {
                val primaryIsBack = originals.effectivePrimaryIsBack(mutableState.value.layout.primaryIsBack)
                val (primary, secondary) = originals.ordered(primaryIsBack)
                val output = pipeline.render(
                    primaryJpeg = primary,
                    secondaryJpeg = secondary,
                    primaryIsBack = primaryIsBack,
                    layout = mutableState.value.layout,
                    style = mutableState.value.style,
                    capturedAtMillis = System.currentTimeMillis(),
                    mirrorFront = sidecar?.mirrorFront ?: true,
                    watermarkText = sidecar?.watermarkText,
                )
                val newId = storage.newCaptureId()
                // 共享原图：新 capture 只引用同一原图集合并写自己的 sidecar，不复制文件。
                val originalSetId = storage.originalSetOf(sourceCaptureId) ?: sourceCaptureId
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    storage.saveAsNewReference(newId, originalSetId)
                }
                persistence.saveAsNew(
                    jpeg = output.jpeg,
                    captureId = newId,
                    sidecar = output.sidecar,
                    originalSetId = originalSetId,
                )
                mutableState.value = mutableState.value.copy(saving = false, saved = true)
            } catch (error: CancellationException) {
                mutableState.value = mutableState.value.copy(saving = false)
                throw error
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(
                    saving = false,
                    error = error.message ?: "保存失败",
                )
            }
        }
    }

    fun delete() {
        val uri = uri ?: return
        viewModelScope.launch {
            try {
                gallery.delete(uri)
                captureId?.let { id ->
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        storage.deleteReference(id)
                    }
                }
                mutableState.value = mutableState.value.copy(removed = true)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(error = error.message ?: "删除失败")
            }
        }
    }

    fun shareIntent(): Intent? {
        val uri = uri ?: return null
        return Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    companion object {
        private const val PREVIEW_LONG_SIDE = 900
    }
}

@Composable
fun DetailScreen(
    viewModel: DetailViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    androidx.compose.runtime.LaunchedEffect(state.removed) {
        if (state.removed) onBack()
    }
    androidx.compose.runtime.LaunchedEffect(state.saved) {
        if (state.saved) {
            kotlinx.coroutines.delay(1_800)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Qz.Void),
    ) {
        ScreenHeader(
            title = stringResource(R.string.detail_title),
            onBack = onBack,
            action = {
                Row {
                    CircleButton(
                        onClick = { viewModel.shareIntent()?.let { context.startActivity(it) } },
                        label = stringResource(R.string.action_share),
                        size = 36,
                    ) {
                        GlyphIcon(Glyph.SHARE, color = Qz.InkSoft, size = 16.dp)
                    }
                    Spacer(Modifier.width(Qz.Space.xs))
                    CircleButton(
                        onClick = viewModel::delete,
                        label = stringResource(R.string.action_delete),
                        size = 36,
                    ) {
                        GlyphIcon(Glyph.TRASH, color = Qz.Amber, size = 16.dp)
                    }
                }
            },
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(Qz.Space.md),
            contentAlignment = Alignment.Center,
        ) {
            val preview = state.preview
            when {
                state.loading -> Mono(text = stringResource(R.string.detail_loading), color = Qz.Ice)
                preview == null -> Mono(text = stringResource(R.string.detail_missing), color = Qz.Amber)
                else -> Image(
                    bitmap = preview.asImageBitmap(),
                    contentDescription = stringResource(R.string.detail_title),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            }
        }

        Hairline()
        DetailStyleStrip(
            state = state,
            onSelect = { viewModel.setPreset(it.id) },
        )
        Column(modifier = Modifier.padding(horizontal = Qz.Space.md)) {
            SliderRow(
                label = stringResource(R.string.style_intensity),
                value = state.style.intensity,
                formatted = "${(state.style.intensity * 100).toInt()}%",
                onValueChange = viewModel::setIntensity,
            )
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = Qz.Space.xs),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(Qz.Space.xs),
            ) {
                SegmentedRow(
                    options = listOf(
                        stringResource(R.string.layout_pip),
                        stringResource(R.string.layout_top_bottom),
                        stringResource(R.string.layout_left_right),
                        stringResource(R.string.layout_blend),
                    ),
                    selectedIndex = CompositeLayout.PRESET_ORDER.indexOf(state.layout.preset),
                    onSelect = { viewModel.setLayoutPreset(CompositeLayout.PRESET_ORDER[it]) },
                )
                val swapLabel = stringResource(R.string.action_swap_primary)
                val currentPrimary = if (state.layout.primaryIsBack) {
                    stringResource(R.string.swap_back)
                } else {
                    stringResource(R.string.swap_front)
                }
                Mono(
                    text = currentPrimary,
                    color = Qz.InkSecondary,
                    modifier = Modifier
                        .minimumTouchTarget()
                        .clickable(role = Role.Button) {
                            viewModel.swapPrimary()
                        }
                        .semantics {
                            contentDescription = "$swapLabel · $currentPrimary"
                        },
                )
            }
            if (!state.canReEdit) {
                Text(
                    text = stringResource(R.string.detail_no_original),
                    color = Qz.InkSecondary,
                    style = UltraCamTypography.bodyMedium,
                )
            }
            if (state.saved) {
                Text(
                    text = stringResource(R.string.detail_saved),
                    color = Qz.Ice,
                    style = UltraCamTypography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            if (state.error != null) {
                Text(
                    text = state.error!!,
                    color = Qz.Amber,
                    style = UltraCamTypography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            Spacer(Modifier.height(Qz.Space.xs))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(
                        if (state.canReEdit) Qz.Ink else Qz.Ink.copy(alpha = 0.10f),
                        RoundedCornerShape(Qz.Radius.sm),
                    )
                    .clickable(
                        enabled = state.canReEdit && !state.saving,
                        role = Role.Button,
                    ) { viewModel.saveAsNew() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (state.saving) {
                        stringResource(R.string.detail_saving)
                    } else {
                        stringResource(R.string.detail_save_as_new)
                    },
                    color = if (state.canReEdit) Qz.Void else Qz.InkQuiet,
                    style = UltraCamTypography.labelLarge,
                )
            }
            Spacer(Modifier.height(Qz.Space.lg))
        }
    }
}

/**
 * 详情页风格条：语言与界面文案共用同一套回退规则，避免中文界面配英文风格名。
 * 独立成内部 Composable，便于仪器测试直接覆盖 gallery 侧的 locale 选择。
 */
@Composable
internal fun DetailStyleStrip(
    state: DetailUiState,
    onSelect: (com.ultracam.app.core.model.StylePreset) -> Unit,
) {
    val chinese = usesChineseResources(LocalConfiguration.current.locales[0].language)
    StyleStrip(
        presets = state.styleEntries,
        selectedId = state.selectedEntryId,
        chinese = chinese,
        onSelect = onSelect,
        modifier = Modifier.padding(vertical = Qz.Space.xs),
    )
}
