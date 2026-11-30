package com.ultracam.app.feature.capabilities

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.ultracam.app.core.ui.R
import com.ultracam.app.core.camera.CameraCapabilityProbe
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CameraSummary
import com.ultracam.app.ui.components.Hairline
import com.ultracam.app.ui.components.Index
import com.ultracam.app.ui.components.ScreenHeader
import com.ultracam.app.ui.components.Led
import com.ultracam.app.ui.components.Mono
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTypography
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class CapabilityUiState(
    val loading: Boolean = true,
    val capabilities: CameraCapabilities? = null,
)

class CapabilityViewModel(private val probe: CameraCapabilityProbe) : ViewModel() {

    private val mutableState = MutableStateFlow(CapabilityUiState())
    val state: StateFlow<CapabilityUiState> = mutableState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            mutableState.value = CapabilityUiState(loading = true)
            mutableState.value = CapabilityUiState(loading = false, capabilities = probe.probe())
        }
    }
}

@Composable
fun CapabilityScreen(viewModel: CapabilityViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Qz.Void)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Qz.Space.lg),
    ) {
        ScreenHeader(title = stringResource(R.string.capability_title), onBack = onBack)
        Spacer(Modifier.height(Qz.Space.md))

        if (state.loading) {
            Mono(text = stringResource(R.string.capability_probing), color = Qz.Ice)
            return@Column
        }
        val capabilities = state.capabilities ?: return@Column

        Mono(
            text = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · SDK ${android.os.Build.VERSION.SDK_INT}",
            color = Qz.InkQuiet,
            size = Qz.TypeScale.monoLarge,
        )
        Spacer(Modifier.height(Qz.Space.lg))

        FactRow(
            label = stringResource(R.string.capability_concurrent),
            value = if (capabilities.concurrentPair != null) {
                stringResource(R.string.capability_supported)
            } else {
                stringResource(R.string.capability_unsupported)
            },
            accent = capabilities.concurrentPair != null,
            highlighted = true,
        )
        Hairline()
        FactRow(
            label = stringResource(R.string.capability_pair),
            value = capabilities.concurrentPair?.let {
                "${it.backId}+${it.frontId} · ${it.backMaxJpeg.width}×${it.backMaxJpeg.height} / ${it.frontMaxJpeg.width}×${it.frontMaxJpeg.height}"
            } ?: "—",
        )
        Hairline()
        FactRow(
            label = stringResource(R.string.capability_realtime_style),
            value = if (capabilities.supportsRealtimeEffect) {
                stringResource(R.string.capability_supported)
            } else {
                stringResource(R.string.capability_unsupported)
            },
            accent = capabilities.supportsRealtimeEffect,
        )
        Hairline()
        FactRow(
            label = stringResource(R.string.capability_ultra_hdr),
            value = if (capabilities.supportsUltraHdr) {
                stringResource(R.string.capability_supported)
            } else {
                stringResource(R.string.capability_unsupported)
            },
        )
        Hairline()
        FactRow(
            label = stringResource(R.string.capability_raw),
            value = if (capabilities.supportsRaw) {
                stringResource(R.string.capability_supported)
            } else {
                stringResource(R.string.capability_unsupported)
            },
        )
        Hairline()
        FactRow(
            label = stringResource(R.string.capability_heif),
            value = if (capabilities.supportsHeif) {
                stringResource(R.string.capability_supported)
            } else {
                stringResource(R.string.capability_unsupported)
            },
        )
        Hairline()

        if (capabilities.probeError != null) {
            Spacer(Modifier.height(Qz.Space.md))
            Text(
                text = stringResource(R.string.capability_probe_failed) + " · " + capabilities.probeError,
                color = Qz.Amber,
                style = UltraCamTypography.bodyMedium,
            )
        }

        Spacer(Modifier.height(Qz.Space.xl))
        SectionLabel(stringResource(R.string.capability_cameras))
        capabilities.cameras.forEachIndexed { index, camera ->
            CameraRow(index = index, camera = camera)
            Hairline()
        }

        Spacer(Modifier.height(Qz.Space.xl))
        Text(
            text = stringResource(R.string.capability_platform_note),
            color = Qz.InkQuiet,
            style = UltraCamTypography.bodyMedium,
        )
        Spacer(Modifier.height(Qz.Space.breath))
    }
}

@Composable
private fun SectionLabel(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Mono(text = text.uppercase(), color = Qz.InkQuiet, size = Qz.TypeScale.mono)
        Spacer(Modifier.width(Qz.Space.sm))
        Hairline(modifier = Modifier.weight(1f))
    }
    Spacer(Modifier.height(Qz.Space.xs))
}

@Composable
private fun FactRow(
    label: String,
    value: String,
    accent: Boolean = false,
    highlighted: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Qz.Space.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (highlighted) {
                Led(color = if (accent) Qz.Ice else Qz.Amber)
                Spacer(Modifier.width(Qz.Space.xs))
            }
            Text(text = label, color = Qz.Ink, style = UltraCamTypography.bodyLarge)
        }
        Mono(
            text = value,
            color = when {
                !accent && highlighted -> Qz.Amber
                accent -> Qz.Ice
                else -> Qz.InkSupport
            },
            size = Qz.TypeScale.mono,
        )
    }
}

@Composable
private fun CameraRow(index: Int, camera: CameraSummary) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Qz.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Index(text = (index + 1).toString().padStart(2, '0'))
        Spacer(Modifier.width(Qz.Space.sm))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = camera.lensFacing + " · " + camera.cameraId,
                color = Qz.InkSoft,
                style = UltraCamTypography.bodyMedium,
            )
            Mono(
                text = "${camera.maxJpegSize.width}×${camera.maxJpegSize.height} · ${camera.hardwareLevel}",
                color = Qz.InkQuiet,
            )
        }
        Mono(
            text = camera.focalLengthsMm.joinToString(" / ") { "%.1f".format(it) } + "mm",
            color = Qz.InkSecondary,
        )
    }
}
