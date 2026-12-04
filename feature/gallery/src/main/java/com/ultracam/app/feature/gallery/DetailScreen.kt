package com.ultracam.app.feature.gallery

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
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
import com.ultracam.app.core.ui.R
import com.ultracam.app.ui.components.CircleButton
import com.ultracam.app.ui.components.Glyph
import com.ultracam.app.ui.components.GlyphIcon
import com.ultracam.app.ui.components.Hairline
import com.ultracam.app.ui.components.Mono
import com.ultracam.app.ui.components.ModeSelector
import com.ultracam.app.ui.components.SkipFirstResumeEffect
import com.ultracam.app.ui.components.SliderRow
import com.ultracam.app.ui.components.StyleStrip
import com.ultracam.app.ui.components.minimumTouchTarget
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTypography
import com.ultracam.app.ui.usesChineseResources
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DetailUiState(
    val loading: Boolean = true,
    val preview: Bitmap? = null,
    val style: StyleParams = StyleParams(),
    val layout: CompositeLayout = CompositeLayout.DEFAULT,
    val canReEdit: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: String? = null,
    val errorRetryable: Boolean = true,
    val removed: Boolean = false,
    val deleting: Boolean = false,
    val shareUri: Uri? = null,
    val styleEntries: List<com.ultracam.app.core.model.StylePreset> = StylePresets.ALL,
    val selectedEntryId: String = StylePresets.NATURAL_ID,
)

internal enum class DetailErrorStage { LOAD, RENDER, SAVE, DELETE }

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
    private val appContext: Context,
) : ViewModel() {

    private val mutableState = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = mutableState.asStateFlow()

    private var uri: Uri? = null
    private var captureId: String? = null
    private var originals: RoleOriginals? = null
    private var sidecar: CaptureSidecar? = null
    private var previewJob: Job? = null
    private var loadJob: Job? = null
    private var metadataJob: Job? = null
    private var errorStage: DetailErrorStage? = null
    private var styleEdited = false

    fun load(uri: Uri) {
        this.uri = uri
        styleEdited = false
        errorStage = null
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            mutableState.value = DetailUiState(loading = true)
            try {
                captureId = gallery.captureIdOf(uri)
                val loadedSidecar = captureId?.let { id ->
                    withContext(kotlinx.coroutines.Dispatchers.IO) { storage.loadSidecar(id) }
                }
                originals = captureId?.let { id ->
                    withContext(kotlinx.coroutines.Dispatchers.IO) { storage.loadOriginals(id) }
                }
                sidecar = loadedSidecar
                val style = loadedSidecar?.style ?: StyleParams()
                val layout = loadedSidecar?.layout ?: CompositeLayout.DEFAULT
                val styleEntries = StyleStripEntries.build(styleRepository)
                val selectedEntryId = StyleStripEntries.entryIdOf(style)
                val loadedOriginals = originals
                val bitmap = if (loadedOriginals != null) {
                    try {
                        renderPreview(loadedOriginals, style, layout)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        mutableState.value = DetailUiState(
                            loading = false,
                            style = style,
                            layout = layout,
                            canReEdit = true,
                            error = appContext.getString(R.string.detail_render_failed),
                            shareUri = uri,
                            styleEntries = styleEntries,
                            selectedEntryId = selectedEntryId,
                        )
                        errorStage = DetailErrorStage.RENDER
                        return@launch
                    }
                } else {
                    gallery.loadBitmap(uri, 1600)
                }
                mutableState.value = DetailUiState(
                    loading = false,
                    preview = bitmap,
                    style = style,
                    layout = layout,
                    canReEdit = originals != null,
                    shareUri = uri,
                    styleEntries = styleEntries,
                    selectedEntryId = selectedEntryId,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                mutableState.value = DetailUiState(
                    loading = false,
                    error = appContext.getString(R.string.detail_load_failed),
                    shareUri = uri,
                )
                errorStage = DetailErrorStage.LOAD
            }
        }
    }

    /** 从分享面板等外部界面返回时只刷新元数据，保留当前预览、选择与保存提示。 */
    fun onResume() {
        val current = mutableState.value
        val target = uri ?: return
        if (current.loading || current.saving || current.deleting || current.removed || styleEdited) return
        if (errorStage != null) return
        refreshMetadata(target)
    }

    private fun refreshMetadata(target: Uri) {
        metadataJob?.cancel()
        metadataJob = viewModelScope.launch {
            try {
                val refreshedCaptureId = gallery.captureIdOf(target)
                val refreshedSidecar = refreshedCaptureId?.let { id ->
                    withContext(kotlinx.coroutines.Dispatchers.IO) { storage.loadSidecar(id) }
                }
                val refreshedOriginals = refreshedCaptureId?.let { id ->
                    withContext(kotlinx.coroutines.Dispatchers.IO) { storage.loadOriginals(id) }
                }
                if (refreshedCaptureId != null) {
                    captureId = refreshedCaptureId
                    sidecar = refreshedSidecar
                    originals = refreshedOriginals
                }
                mutableState.value = mutableState.value.copy(
                    canReEdit = if (refreshedCaptureId != null) {
                        refreshedOriginals != null
                    } else {
                        mutableState.value.canReEdit
                    },
                    shareUri = target,
                    styleEntries = StyleStripEntries.build(styleRepository),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                // 元数据刷新失败不覆盖屏幕上已经可见的照片。
            }
        }
    }

    fun retry() {
        when (errorStage) {
            DetailErrorStage.RENDER -> retryRender()
            DetailErrorStage.SAVE -> saveAsNew()
            DetailErrorStage.DELETE -> clearError()
            DetailErrorStage.LOAD, null -> uri?.let(::load)
        }
    }

    private fun retryRender() {
        val current = mutableState.value
        if (originals == null) {
            uri?.let(::load)
            return
        }
        update(
            style = current.style,
            layout = current.layout,
            selectedEntryId = current.selectedEntryId,
            styleEntries = current.styleEntries,
        )
    }

    private fun setError(stage: DetailErrorStage, message: String) {
        errorStage = stage
        mutableState.value = mutableState.value.copy(
            error = message,
            errorRetryable = stage != DetailErrorStage.DELETE,
            saved = false,
        )
    }

    /** DELETE 阶段只允许关闭提示；删除必须重新经过确认对话框。 */
    fun dismissError() = clearError()

    private fun clearError() {
        errorStage = null
        mutableState.value = mutableState.value.copy(error = null, errorRetryable = true)
    }

    fun setPreset(entryId: String) {
        styleEdited = true
        val style = StyleStripEntries.paramsFor(entryId, mutableState.value.style)
        update(
            style = style,
            selectedEntryId = entryId,
            styleEntries = StyleStripEntries.build(styleRepository),
        )
    }

    fun setIntensity(value: Float) {
        styleEdited = true
        update(style = mutableState.value.style.copy(intensity = value))
    }

    fun setLayoutPreset(preset: LayoutPreset) {
        styleEdited = true
        update(layout = mutableState.value.layout.copy(preset = preset))
    }

    fun swapPrimary() {
        styleEdited = true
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
        errorStage = null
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
            try {
                val bitmap = renderPreview(originals, nextStyle, nextLayout)
                // 不回收上一张预览：Compose 可能仍在绘制它，交给 GC 更安全。
                mutableState.value = mutableState.value.copy(preview = bitmap)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                setError(DetailErrorStage.RENDER, appContext.getString(R.string.detail_render_failed))
            }
        }
    }

    private suspend fun renderPreview(
        originals: RoleOriginals,
        style: StyleParams,
        layout: CompositeLayout,
    ): Bitmap? {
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
        return JpegIo.decode(output.jpeg)
    }

    fun saveAsNew() {
        val originals = originals ?: return
        val sourceCaptureId = captureId ?: return
        if (mutableState.value.saving || mutableState.value.deleting) return
        errorStage = null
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
                withContext(kotlinx.coroutines.Dispatchers.IO) {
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
                mutableState.value = mutableState.value.copy(saving = false)
                setError(DetailErrorStage.SAVE, appContext.getString(R.string.detail_save_failed))
            }
        }
    }

    fun delete() {
        val uri = uri ?: return
        val current = mutableState.value
        if (current.saving || current.deleting || current.removed) return
        errorStage = null
        mutableState.value = current.copy(deleting = true, error = null)
        viewModelScope.launch {
            try {
                gallery.delete(uri)
                captureId?.let { id ->
                    withContext(kotlinx.coroutines.Dispatchers.IO) {
                        storage.deleteReference(id)
                    }
                }
                mutableState.value = mutableState.value.copy(removed = true, deleting = false)
            } catch (error: CancellationException) {
                mutableState.value = mutableState.value.copy(deleting = false)
                throw error
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(deleting = false)
                setError(DetailErrorStage.DELETE, appContext.getString(R.string.detail_delete_failed))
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

    SkipFirstResumeEffect(viewModel::onResume)
    LaunchedEffect(state.removed) {
        if (state.removed) onBack()
    }

    DetailContent(
        state = state,
        onBack = onBack,
        onShare = { viewModel.shareIntent()?.let { context.startActivity(it) } },
        onDelete = viewModel::delete,
        onRetry = viewModel::retry,
        onDismissError = viewModel::dismissError,
        onSelectStyle = { viewModel.setPreset(it.id) },
        onIntensity = viewModel::setIntensity,
        onLayoutPreset = viewModel::setLayoutPreset,
        onSwapPrimary = viewModel::swapPrimary,
        onSaveAsNew = viewModel::saveAsNew,
    )
}

/** 无状态详情内容：仪器测试直接驱动只读、错误与删除确认。 */
@Composable
internal fun DetailContent(
    state: DetailUiState,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
    onSelectStyle: (com.ultracam.app.core.model.StylePreset) -> Unit,
    onIntensity: (Float) -> Unit,
    onLayoutPreset: (LayoutPreset) -> Unit,
    onSwapPrimary: () -> Unit,
    onSaveAsNew: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    val canEdit = state.canReEdit
    val deleteEnabled = !state.saving && !state.deleting

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Qz.mediaSurface),
    ) {
        DetailToolbar(
            onBack = onBack,
            onShare = onShare,
            onDelete = { confirmDelete = true },
            deleteEnabled = deleteEnabled,
        )

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val dockMaxHeight = maxHeight * EDIT_DOCK_MAX_HEIGHT_FRACTION
            Column(modifier = Modifier.fillMaxSize()) {
                DetailPhotoViewport(
                    state = state,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("detail_photo_viewport"),
                )
                if (canEdit) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = dockMaxHeight)
                            .testTag("detail_editor_region"),
                    ) {
                        DetailFeedback(
                            state = state,
                            onRetry = onRetry,
                            onDismissError = onDismissError,
                        )
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .testTag("detail_edit_dock"),
                        ) {
                            DetailScrollableControls(
                                state = state,
                                firstSectionMinimumHeight = maxHeight,
                                onSelectStyle = onSelectStyle,
                                onIntensity = onIntensity,
                                onLayoutPreset = onLayoutPreset,
                                onSwapPrimary = onSwapPrimary,
                            )
                        }
                        DetailSaveAction(state = state, onSaveAsNew = onSaveAsNew)
                    }
                } else {
                    DetailFeedback(
                        state = state,
                        onRetry = onRetry,
                        onDismissError = onDismissError,
                    )
                    if (!state.loading && state.error == null) {
                        Hairline()
                        Text(
                            text = stringResource(R.string.detail_no_original),
                            color = Qz.contentSupporting,
                            style = UltraCamTypography.bodyMedium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Qz.Space.md, vertical = Qz.Space.lg)
                                .testTag("detail_read_only"),
                        )
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        DeletePhotoDialog(
            confirmEnabled = deleteEnabled,
            onDismiss = { confirmDelete = false },
            onConfirm = {
                if (deleteEnabled) {
                    confirmDelete = false
                    onDelete()
                }
            },
        )
    }
}

@Composable
private fun DetailPhotoViewport(
    state: DetailUiState,
    modifier: Modifier,
) {
    Box(
        modifier = modifier.padding(horizontal = Qz.Space.xs, vertical = Qz.Space.xxs),
        contentAlignment = Alignment.Center,
    ) {
        val preview = state.preview
        when {
            state.loading -> Mono(
                text = stringResource(R.string.detail_loading),
                color = Qz.statusAutomatic,
            )
            preview != null -> Image(
                bitmap = preview.asImageBitmap(),
                contentDescription = stringResource(R.string.detail_title),
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
            state.error != null -> Spacer(Modifier.fillMaxSize())
            else -> Mono(
                text = stringResource(R.string.detail_missing),
                color = Qz.statusNeedsHuman,
                modifier = Modifier.testTag("detail_missing"),
            )
        }
    }
}

@Composable
private fun DetailToolbar(
    onBack: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    deleteEnabled: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Qz.Space.md, vertical = Qz.Space.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircleButton(
            onClick = onBack,
            label = stringResource(R.string.action_back),
            size = 36,
            modifier = Modifier.testTag("screen_header_back"),
        ) {
            GlyphIcon(Glyph.BACK, color = Qz.contentBody, size = 16.dp)
        }
        Row {
            CircleButton(
                onClick = onShare,
                label = stringResource(R.string.action_share),
                size = 36,
                modifier = Modifier.testTag("detail_share"),
            ) {
                GlyphIcon(Glyph.SHARE, color = Qz.contentBody, size = 16.dp)
            }
            Spacer(Modifier.width(Qz.Space.xs))
            CircleButton(
                onClick = onDelete,
                label = stringResource(R.string.action_delete),
                size = 36,
                modifier = Modifier.testTag("detail_delete"),
                enabled = deleteEnabled,
            ) {
                GlyphIcon(Glyph.TRASH, color = Qz.statusNeedsHuman, size = 16.dp)
            }
        }
    }
}

@Composable
private fun DetailFeedback(
    state: DetailUiState,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
) {
    if (state.error == null && state.saved) {
        Text(
            text = stringResource(R.string.detail_saved),
            color = Qz.statusAutomatic,
            style = UltraCamTypography.bodyMedium,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Qz.Space.md, vertical = Qz.Space.xs)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    val error = state.error ?: return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Qz.Space.md, vertical = Qz.Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = error,
            color = Qz.statusNeedsHuman,
            style = UltraCamTypography.bodyMedium,
            modifier = Modifier
                .weight(1f)
                .semantics { liveRegion = LiveRegionMode.Polite }
                .testTag("detail_error"),
        )
        if (state.errorRetryable) {
            DetailRetryAction(onRetry = onRetry)
        } else {
            DetailDismissAction(onDismiss = onDismissError)
        }
    }
}

@Composable
private fun DetailScrollableControls(
    state: DetailUiState,
    firstSectionMinimumHeight: androidx.compose.ui.unit.Dp,
    onSelectStyle: (com.ultracam.app.core.model.StylePreset) -> Unit,
    onIntensity: (Float) -> Unit,
    onLayoutPreset: (LayoutPreset) -> Unit,
    onSwapPrimary: () -> Unit,
) {
    val fitsStyleAndIntensity = firstSectionMinimumHeight >= Qz.controlMinimum * 4
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = firstSectionMinimumHeight),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                DetailStyleStrip(state = state, onSelect = onSelectStyle)
                if (fitsStyleAndIntensity) {
                    DetailIntensity(state = state, onIntensity = onIntensity)
                }
            }
            Hairline()
        }

        if (!fitsStyleAndIntensity) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = firstSectionMinimumHeight),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                DetailIntensity(state = state, onIntensity = onIntensity)
                Hairline()
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Qz.Space.md, vertical = Qz.Space.xs),
            verticalArrangement = Arrangement.spacedBy(Qz.Space.xs),
        ) {
            ModeSelector(
                options = listOf(
                    stringResource(R.string.layout_pip),
                    stringResource(R.string.layout_top_bottom),
                    stringResource(R.string.layout_left_right),
                    stringResource(R.string.layout_blend),
                ),
                selectedIndex = CompositeLayout.PRESET_ORDER.indexOf(state.layout.preset),
                onSelect = { onLayoutPreset(CompositeLayout.PRESET_ORDER[it]) },
                modifier = Modifier.testTag("detail_layout"),
            )
            val swapLabel = stringResource(R.string.action_swap_primary)
            val currentPrimary = if (state.layout.primaryIsBack) {
                stringResource(R.string.swap_back)
            } else {
                stringResource(R.string.swap_front)
            }
            Mono(
                text = currentPrimary,
                color = Qz.contentSecondary,
                modifier = Modifier
                    .align(Alignment.End)
                    .minimumTouchTarget()
                    .clickable(role = Role.Button, onClick = onSwapPrimary)
                    .semantics { contentDescription = "$swapLabel · $currentPrimary" }
                    .testTag("detail_swap"),
            )
        }
    }
}

@Composable
private fun DetailIntensity(
    state: DetailUiState,
    onIntensity: (Float) -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = Qz.Space.md)) {
        SliderRow(
            label = stringResource(R.string.style_intensity),
            value = state.style.intensity,
            formatted = "${(state.style.intensity * 100).toInt()}%",
            onValueChange = onIntensity,
            modifier = Modifier.testTag("detail_intensity"),
        )
    }
}

@Composable
private fun DetailSaveAction(
    state: DetailUiState,
    onSaveAsNew: () -> Unit,
) {
    val saveEnabled = !state.saving && !state.deleting
    Hairline()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Qz.Space.md, vertical = Qz.Space.xs)
            .height(Qz.controlMinimum)
            .background(
                color = if (saveEnabled) Qz.contentPrimary else Qz.mediaElevated,
                shape = Qz.primaryActionShape,
            )
            .clickable(
                enabled = saveEnabled,
                role = Role.Button,
                onClick = onSaveAsNew,
            )
            .testTag("detail_save"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (state.saving) {
                stringResource(R.string.detail_saving)
            } else {
                stringResource(R.string.detail_save_as_new)
            },
            color = if (saveEnabled) Qz.mediaSurface else Qz.contentDisabled,
            style = UltraCamTypography.labelLarge,
        )
    }
}

@Composable
private fun DetailRetryAction(onRetry: () -> Unit) {
    val label = stringResource(R.string.action_retry)
    Mono(
        text = label,
        color = Qz.statusAutomatic,
        modifier = Modifier
            .minimumTouchTarget()
            .clickable(role = Role.Button, onClick = onRetry)
            .semantics { contentDescription = label }
            .padding(horizontal = Qz.Space.sm)
            .testTag("detail_retry"),
    )
}

@Composable
private fun DetailDismissAction(onDismiss: () -> Unit) {
    val label = stringResource(R.string.action_dismiss)
    Mono(
        text = label,
        color = Qz.statusAutomatic,
        modifier = Modifier
            .minimumTouchTarget()
            .clickable(role = Role.Button, onClick = onDismiss)
            .semantics { contentDescription = label }
            .padding(horizontal = Qz.Space.sm)
            .testTag("detail_dismiss"),
    )
}

@Composable
internal fun DeletePhotoDialog(
    confirmEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("detail_delete_dialog"),
        containerColor = Qz.mediaElevated,
        titleContentColor = Qz.contentPrimary,
        textContentColor = Qz.contentSupporting,
        title = {
            Text(
                text = stringResource(R.string.detail_delete_title),
                style = UltraCamTypography.titleLarge,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.detail_delete_body),
                style = UltraCamTypography.bodyMedium,
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = confirmEnabled,
                modifier = Modifier.testTag("detail_delete_confirm"),
            ) {
                Text(text = stringResource(R.string.detail_delete_confirm), color = Qz.statusNeedsHuman)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("detail_delete_cancel"),
            ) {
                Text(text = stringResource(R.string.action_cancel), color = Qz.contentBody)
            }
        },
    )
}

/**
 * 详情页风格条：语言与界面文案共用同一套回退规则，避免中文界面配英文风格名。
 * 独立成内部 Composable，便于仪器测试直接覆盖 gallery 侧的 locale 选择。
 */
@Composable
internal fun DetailStyleStrip(
    state: DetailUiState,
    onSelect: (com.ultracam.app.core.model.StylePreset) -> Unit,
    enabled: Boolean = true,
) {
    val chinese = usesChineseResources(LocalConfiguration.current.locales[0].language)
    StyleStrip(
        presets = state.styleEntries,
        selectedId = state.selectedEntryId,
        chinese = chinese,
        onSelect = onSelect,
        modifier = Modifier
            .padding(vertical = Qz.Space.xs)
            .testTag("detail_style_strip"),
        enabled = enabled,
    )
}

private const val EDIT_DOCK_MAX_HEIGHT_FRACTION = 0.46f
