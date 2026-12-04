package com.ultracam.app.feature.gallery

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.ultracam.app.core.storage.CaptureStorage
import com.ultracam.app.core.storage.GalleryItem
import com.ultracam.app.core.storage.MediaStoreGallery
import com.ultracam.app.core.ui.R
import com.ultracam.app.ui.components.Mono
import com.ultracam.app.ui.components.ScreenHeader
import com.ultracam.app.ui.components.SkipFirstResumeEffect
import com.ultracam.app.ui.components.minimumTouchTarget
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTypography
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val GALLERY_COLUMNS = 3

data class GalleryUiState(
    val loading: Boolean = true,
    val items: List<GalleryItem> = emptyList(),
    val thumbnails: Map<String, Bitmap> = emptyMap(),
    val error: String? = null,
)

/**
 * 相册只依赖列表查询与 captureId 解析。生产实现是 [MediaStoreGalleryDataSource]，
 * 测试可以注入内存实现来验证刷新、重试与可见项缩略图。
 */
interface GalleryDataSource {
    suspend fun items(
        limit: Int = 400,
        knownCaptureIds: Map<String, String> = emptyMap(),
    ): List<GalleryItem>

    suspend fun captureIdOf(uri: Uri): String?
}

class MediaStoreGalleryDataSource(
    private val gallery: MediaStoreGallery,
) : GalleryDataSource {
    override suspend fun items(
        limit: Int,
        knownCaptureIds: Map<String, String>,
    ): List<GalleryItem> = gallery.items(limit, knownCaptureIds)

    override suspend fun captureIdOf(uri: Uri): String? = gallery.captureIdOf(uri)
}

/**
 * 缩略图加载策略。`visibleKeys` 决定当前窗口（含预取）应该有哪些 key，
 * ViewModel 只加载这些 key，并取消离开窗口的加载。
 */
interface ThumbnailSource {
    fun visibleKeys(items: List<GalleryItem>, firstVisible: Int, count: Int): Set<String>
    suspend fun load(key: String): Bitmap?
}

/**
 * 生产默认策略：可见区间 + [prefetch] 个后续项；图片解码由调用方提供。
 */
class WindowThumbnailSource(
    private val prefetch: Int = 4,
    private val loader: suspend (String) -> Bitmap?,
) : ThumbnailSource {

    override fun visibleKeys(
        items: List<GalleryItem>,
        firstVisible: Int,
        count: Int,
    ): Set<String> {
        if (items.isEmpty() || count <= 0) return emptySet()
        val first = firstVisible.coerceIn(0, items.lastIndex)
        val end = (first + count + prefetch).coerceAtMost(items.size)
        return items.subList(first, end).mapTo(LinkedHashSet()) { it.uri.toString() }
    }

    override suspend fun load(key: String): Bitmap? = loader(key)
}

class GalleryViewModel(
    private val gallery: GalleryDataSource,
    private val storage: CaptureStorage,
    private val thumbnailSource: ThumbnailSource,
    private val appContext: Context,
) : ViewModel() {

    private val mutableState = MutableStateFlow(GalleryUiState())
    val state: StateFlow<GalleryUiState> = mutableState.asStateFlow()

    private var refreshJob: Job? = null
    private val thumbnailJobs = mutableMapOf<String, Job>()
    private val thumbnailCache = object :
        LinkedHashMap<String, Bitmap>(THUMBNAIL_CACHE_LIMIT, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, Bitmap>,
        ): Boolean = size > THUMBNAIL_CACHE_LIMIT
    }
    private var firstVisible = 0
    private var visibleCount = 0

    init {
        refresh()
    }

    /** 导航返回相册时的显式刷新入口；首次加载失败后返回也会重新尝试。 */
    fun onResume() {
        refresh()
    }

    fun refresh() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            val current = mutableState.value
            mutableState.value = current.copy(loading = current.items.isEmpty(), error = null)
            val knownCaptureIds = runCatching {
                withContext(Dispatchers.IO) {
                    storage.references.references()
                        .mapNotNull { reference ->
                            reference.mediaUri?.let { it to reference.captureId }
                        }
                        .toMap()
                }
            }.getOrDefault(emptyMap())
            val items = try {
                gallery.items(knownCaptureIds = knownCaptureIds)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(
                    loading = false,
                    error = appContext.getString(R.string.gallery_load_failed),
                )
                return@launch
            }
            val validKeys = items.mapTo(HashSet()) { it.uri.toString() }
            thumbnailCache.keys.retainAll(validKeys)
            val staleJobs = thumbnailJobs.filterKeys { it !in validKeys }
            staleJobs.values.forEach { it.cancel() }
            thumbnailJobs.keys.removeAll(staleJobs.keys)
            mutableState.value = GalleryUiState(
                loading = false,
                items = items,
                thumbnails = LinkedHashMap(thumbnailCache),
            )
            loadVisibleThumbnails()
        }
    }

    /** 相册栅格只上报真正布局出来的区间；预取窗口由 [ThumbnailSource] 决定。 */
    fun onVisibleRange(firstVisible: Int, count: Int) {
        this.firstVisible = firstVisible.coerceAtLeast(0)
        this.visibleCount = count.coerceAtLeast(0)
        loadVisibleThumbnails()
    }

    private fun loadVisibleThumbnails() {
        val items = mutableState.value.items
        if (items.isEmpty() || visibleCount <= 0) return
        val keys = thumbnailSource.visibleKeys(items, firstVisible, visibleCount)
        val leaving = thumbnailJobs.keys.filter { it !in keys }
        leaving.forEach { thumbnailJobs.remove(it)?.cancel() }
        for (key in keys) {
            if (thumbnailCache[key] != null) continue
            if (thumbnailJobs[key]?.isActive == true) continue
            val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
                try {
                    val bitmap = try {
                        thumbnailSource.load(key)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        // 单张缩略图解码失败只留空位，不能拖垮整个相册。
                        null
                    }
                    if (bitmap != null && isActive && key in visibleKeysNow()) {
                        thumbnailCache[key] = bitmap
                        mutableState.value = mutableState.value.copy(
                            thumbnails = LinkedHashMap(thumbnailCache),
                        )
                    }
                } finally {
                    val current = coroutineContext[Job]
                    if (thumbnailJobs[key] === current) thumbnailJobs.remove(key)
                }
            }
            thumbnailJobs[key] = job
            job.start()
        }
    }

    private fun visibleKeysNow(): Set<String> {
        val items = mutableState.value.items
        if (items.isEmpty() || visibleCount <= 0) return emptySet()
        return thumbnailSource.visibleKeys(items, firstVisible, visibleCount)
    }

    companion object {
        /** 约等于一屏 3 列 × 5 行再加预取窗口；LRU 淘汰其余位图。 */
        const val THUMBNAIL_CACHE_LIMIT = 24
    }
}

@Composable
fun GalleryScreen(
    viewModel: GalleryViewModel,
    onBack: () -> Unit,
    onOpen: (GalleryItem) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SkipFirstResumeEffect(viewModel::onResume)
    GalleryContent(
        state = state,
        onBack = onBack,
        onOpen = onOpen,
        onRetry = viewModel::refresh,
        onVisibleRange = viewModel::onVisibleRange,
    )
}

/** 无状态相册内容：截图预览与仪器测试直接驱动 [GalleryUiState]。 */
@Composable
internal fun GalleryContent(
    state: GalleryUiState,
    onBack: () -> Unit,
    onOpen: (GalleryItem) -> Unit,
    onRetry: () -> Unit = {},
    onVisibleRange: (firstVisible: Int, visibleCount: Int) -> Unit = { _, _ -> },
) {
    val gridState = rememberLazyGridState()
    LaunchedEffect(gridState, state.items) {
        snapshotFlow {
            gridState.firstVisibleItemIndex to gridState.layoutInfo.visibleItemsInfo.size
        }
            .distinctUntilChanged()
            .collect { (first, count) ->
                if (count > 0) onVisibleRange(first, count)
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Qz.mediaSurface),
    ) {
        ScreenHeader(title = stringResource(R.string.gallery_title), onBack = onBack)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                state.loading && state.items.isEmpty() -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Mono(
                        text = stringResource(R.string.gallery_loading),
                        color = Qz.statusAutomatic,
                    )
                }

                state.error != null && state.items.isEmpty() -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = state.error,
                            color = Qz.statusNeedsHuman,
                            style = UltraCamTypography.bodyMedium,
                            modifier = Modifier.testTag("gallery_error"),
                        )
                        RetryAction(onRetry = onRetry)
                    }
                }

                state.items.isEmpty() -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.gallery_empty_title),
                        color = Qz.contentBody,
                        style = UltraCamTypography.bodyLarge,
                        modifier = Modifier.testTag("gallery_empty_fact"),
                    )
                }

                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(GALLERY_COLUMNS),
                    state = gridState,
                    modifier = Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val separator = Qz.Stroke.hair.toPx()
                            val separatorOffset = separator / 2f
                            gridState.layoutInfo.visibleItemsInfo.forEach { item ->
                                if ((item.index + 1) % GALLERY_COLUMNS != 0) {
                                    val x = item.offset.x + item.size.width + separatorOffset
                                    drawLine(
                                        color = Qz.structuralHairline,
                                        start = Offset(x, item.offset.y.toFloat()),
                                        end = Offset(x, (item.offset.y + item.size.height).toFloat()),
                                        strokeWidth = separator,
                                    )
                                }
                                if (item.index + GALLERY_COLUMNS < state.items.size) {
                                    val y = item.offset.y + item.size.height + separatorOffset
                                    drawLine(
                                        color = Qz.structuralHairline,
                                        start = Offset(item.offset.x.toFloat(), y),
                                        end = Offset((item.offset.x + item.size.width).toFloat(), y),
                                        strokeWidth = separator,
                                    )
                                }
                            }
                        }
                        .testTag("gallery_grid"),
                    horizontalArrangement = Arrangement.spacedBy(Qz.Stroke.hair),
                    verticalArrangement = Arrangement.spacedBy(Qz.Stroke.hair),
                ) {
                    items(state.items, key = { it.uri.toString() }) { item ->
                        val thumbnail = state.thumbnails[item.uri.toString()]
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .background(Qz.mediaWell)
                                .clickable(role = Role.Button) { onOpen(item) }
                                .semantics {
                                    contentDescription = item.displayName
                                }
                                .testTag("gallery_item_${item.uri}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (thumbnail != null) {
                                androidx.compose.foundation.Image(
                                    bitmap = thumbnail.asImageBitmap(),
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (state.error != null && state.items.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Qz.Space.md, vertical = Qz.Space.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Mono(
                    text = state.error,
                    color = Qz.statusNeedsHuman,
                    maxLines = Int.MAX_VALUE,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("gallery_error"),
                )
                RetryAction(onRetry = onRetry)
            }
        }
    }
}

@Composable
private fun RetryAction(onRetry: () -> Unit) {
    val label = stringResource(R.string.action_retry)
    Mono(
        text = label,
        color = Qz.statusAutomatic,
        modifier = Modifier
            .minimumTouchTarget()
            .clickable(role = Role.Button, onClick = onRetry)
            .semantics { contentDescription = label }
            .padding(horizontal = Qz.Space.sm)
            .testTag("gallery_retry"),
    )
}
