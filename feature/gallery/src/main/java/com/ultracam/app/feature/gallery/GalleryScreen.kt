package com.ultracam.app.feature.gallery

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.ultracam.app.core.ui.R
import com.ultracam.app.core.storage.CaptureStorage
import com.ultracam.app.core.storage.GalleryItem
import com.ultracam.app.core.storage.MediaStoreGallery
import com.ultracam.app.ui.components.Mono
import com.ultracam.app.ui.components.ScreenHeader
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTypography
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class GalleryUiState(
    val loading: Boolean = true,
    val items: List<GalleryItem> = emptyList(),
    val thumbnails: Map<String, Bitmap> = emptyMap(),
    val error: String? = null,
)

class GalleryViewModel(
    private val gallery: MediaStoreGallery,
    private val storage: CaptureStorage,
) : ViewModel() {

    private val mutableState = MutableStateFlow(GalleryUiState())
    val state: StateFlow<GalleryUiState> = mutableState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(loading = true, error = null)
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
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(
                    loading = false,
                    error = error.message ?: "读取相册失败",
                )
                return@launch
            }
            val thumbnails = withContext(Dispatchers.IO) {
                items.take(MAX_THUMBNAILS).mapNotNull { item ->
                    val bitmap = gallery.loadThumbnail(item.uri)
                    if (bitmap == null) null else item.uri.toString() to bitmap
                }.toMap()
            }
            mutableState.value = GalleryUiState(
                loading = false,
                items = items,
                thumbnails = thumbnails,
            )
        }
    }

    fun delete(uri: android.net.Uri) {
        viewModelScope.launch {
            try {
                // 先解析 captureId：只删 MediaStore 行会让这张照片的私有原图变成孤儿。
                val captureId = withContext(Dispatchers.IO) { gallery.captureIdOf(uri) }
                gallery.delete(uri)
                if (captureId != null) {
                    withContext(Dispatchers.IO) { storage.deleteReference(captureId) }
                }
                refresh()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(
                    loading = false,
                    error = error.message ?: "删除失败",
                )
            }
        }
    }

    companion object {
        private const val MAX_THUMBNAILS = 90
    }
}

@Composable
fun GalleryScreen(
    viewModel: GalleryViewModel,
    onBack: () -> Unit,
    onOpen: (GalleryItem) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    GalleryContent(state = state, onBack = onBack, onOpen = onOpen)
}

/** 无状态相册内容：截图预览与仪器测试直接驱动 [GalleryUiState]。 */
@Composable
internal fun GalleryContent(
    state: GalleryUiState,
    onBack: () -> Unit,
    onOpen: (GalleryItem) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Qz.Void),
    ) {
        ScreenHeader(title = stringResource(R.string.gallery_title), onBack = onBack)
        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Mono(text = stringResource(R.string.gallery_loading), color = Qz.Ice)
            }

            state.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.gallery_empty_title),
                        color = Qz.InkSoft,
                        style = UltraCamTypography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.gallery_empty_body),
                        color = Qz.InkSecondary,
                        style = UltraCamTypography.bodyMedium,
                        modifier = Modifier.padding(top = Qz.Space.xs),
                    )
                }
            }

            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                items(state.items, key = { it.uri.toString() }) { item ->
                    val thumbnail = state.thumbnails[item.uri.toString()]
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .background(Qz.Well)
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
                        } else {
                            Mono(text = "—", color = Qz.InkQuiet)
                        }
                    }
                }
            }
        }
        val error = state.error
        if (error != null) {
            androidx.compose.foundation.layout.Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Qz.Space.md, vertical = Qz.Space.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Mono(
                    text = error,
                    color = Qz.Amber,
                    maxLines = Int.MAX_VALUE,
                )
            }
        }
    }
}
