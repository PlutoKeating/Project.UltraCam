package com.ultracam.app.feature.settings

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultracam.app.core.storage.FileStyleRepository
import com.ultracam.app.core.style.CubeFormatException
import com.ultracam.app.core.style.LutEntry
import com.ultracam.app.core.ui.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LutUiState(
    val entries: List<LutEntry> = emptyList(),
    val importing: Boolean = false,
    val message: String? = null,
    val error: String? = null,
)

/** .cube 导入：解析、校验、落盘、刷新列表。任何一步失败都保留原列表。 */
class LutViewModel(
    private val context: Context,
    private val repository: FileStyleRepository,
) : ViewModel() {

    private val mutableState = MutableStateFlow(LutUiState(entries = repository.importedLuts()))
    val state: StateFlow<LutUiState> = mutableState.asStateFlow()

    fun import(uri: Uri) {
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(importing = true, error = null, message = null)
            try {
                val name = displayName(uri)
                val source = repository.cubeSourceOf(uri, name)
                val entry = repository.importCube(source)
                mutableState.value = LutUiState(
                    entries = repository.importedLuts(),
                    importing = false,
                    message = "${entry.displayName} · ${entry.size}³",
                )
            } catch (error: CubeFormatException) {
                mutableState.value = mutableState.value.copy(
                    importing = false,
                    error = context.getString(R.string.settings_lut_parse_failed),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(
                    importing = false,
                    error = context.getString(R.string.settings_lut_read_failed),
                )
            }
        }
    }

    fun delete(id: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { repository.deleteImported(id) }
                mutableState.value = mutableState.value.copy(
                    entries = repository.importedLuts(),
                    message = null,
                    error = null,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                mutableState.value = mutableState.value.copy(
                    error = context.getString(R.string.settings_lut_delete_failed),
                )
            }
        }
    }

    fun clearMessage() {
        mutableState.value = mutableState.value.copy(message = null, error = null)
    }

    private suspend fun displayName(uri: Uri): String = withContext(Dispatchers.IO) {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: uri.lastPathSegment ?: "imported.cube"
    }
}
