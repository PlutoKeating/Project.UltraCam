package com.ultracam.app.feature.capabilities

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.ultracam.app.core.ui.R
import com.ultracam.app.core.camera.CameraCapabilityProbe
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CameraSummary
import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CapabilityReason
import com.ultracam.app.core.model.CaptureFormat
import com.ultracam.app.core.model.FormatCapability
import com.ultracam.app.ui.components.Hairline
import com.ultracam.app.ui.components.Index
import com.ultracam.app.ui.components.ScreenHeader
import com.ultracam.app.ui.components.Led
import com.ultracam.app.ui.components.Mono
import com.ultracam.app.ui.components.minimumTouchTarget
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
            mutableState.value = CapabilityUiState(loading = false, capabilities = probe.refresh())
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
        val refreshLabel = stringResource(R.string.capability_refresh)
        Mono(
            text = refreshLabel,
            color = Qz.Ice,
            modifier = Modifier
                .padding(top = Qz.Space.xs)
                .minimumTouchTarget()
                .clickable(role = Role.Button) { viewModel.refresh() }
                .semantics {
                    contentDescription = refreshLabel
                }
                .padding(horizontal = Qz.Space.xs)
                .testTag("capability_refresh"),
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
            label = stringResource(R.string.capability_concurrent_verified),
            value = when {
                capabilities.concurrentPair == null -> "—"
                capabilities.concurrentVerified -> stringResource(R.string.capability_level_verified)
                else -> stringResource(R.string.capability_level_declared)
            },
            accent = capabilities.concurrentVerified,
        )
        Hairline()
        FactRow(
            label = stringResource(R.string.capability_concurrent_size),
            value = capabilities.concurrentJpegSize?.let { "${it.width}×${it.height}" } ?: "—",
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

        Spacer(Modifier.height(Qz.Space.xl))
        SectionLabel(stringResource(R.string.capability_format_matrix))
        for (format in CaptureFormat.entries) {
            FormatRow(format = format, capability = capabilities.formatCapability(format))
            Hairline()
        }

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
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Qz.Space.md),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(Qz.Space.xxs),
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
            maxLines = Int.MAX_VALUE,
        )
    }
}

@Composable
internal fun FormatRow(format: CaptureFormat, capability: FormatCapability) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Qz.Space.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = formatLabel(format),
                color = Qz.Ink,
                style = UltraCamTypography.bodyLarge,
            )
            val reason = reasonLabel(capability.reason)
            if (reason != null) {
                Mono(
                    text = reason,
                    color = Qz.InkQuiet,
                    maxLines = Int.MAX_VALUE,
                    modifier = Modifier
                        .padding(top = Qz.Space.xxs)
                        .fillMaxWidth()
                        .testTag("capability_format_reason_${format.name}"),
                )
            }
        }
        Spacer(Modifier.width(Qz.Space.sm))
        Mono(
            text = levelLabel(capability.level),
            color = when (capability.level) {
                CapabilityLevel.VERIFIED -> Qz.Ice
                CapabilityLevel.DECLARED -> Qz.InkSupport
                CapabilityLevel.UNVERIFIED -> Qz.Amber
                CapabilityLevel.UNSUPPORTED -> Qz.InkQuiet
            },
            size = Qz.TypeScale.mono,
        )
    }
}

@Composable
private fun levelLabel(level: CapabilityLevel): String = stringResource(
    when (level) {
        CapabilityLevel.DECLARED -> R.string.capability_level_declared
        CapabilityLevel.VERIFIED -> R.string.capability_level_verified
        CapabilityLevel.UNVERIFIED -> R.string.capability_level_unverified
        CapabilityLevel.UNSUPPORTED -> R.string.capability_level_unsupported
    },
)

@Composable
private fun reasonLabel(code: String?): String? {
    if (code == null) return null
    val reason = CapabilityReason.entries.firstOrNull { it.name == code } ?: return code
    return stringResource(
        when (reason) {
            CapabilityReason.NOT_PROBED -> R.string.capability_reason_not_probed
            CapabilityReason.JPEG_NO_CONCURRENT_PAIR -> R.string.capability_reason_jpeg_no_pair
            CapabilityReason.JPEG_BIND_VERIFIED -> R.string.capability_reason_jpeg_bind_verified
            CapabilityReason.JPEG_QUERY_REJECTED -> R.string.capability_reason_jpeg_query_rejected
            CapabilityReason.JPEG_QUERY_PENDING -> R.string.capability_reason_jpeg_query_pending
            CapabilityReason.JPEG_DECLARED -> R.string.capability_reason_jpeg_declared
            CapabilityReason.RAW_SIZES_MISSING -> R.string.capability_reason_raw_missing
            CapabilityReason.RAW_SINGLE_NO_PAIR -> R.string.capability_reason_raw_single_no_pair
            CapabilityReason.RAW_SINGLE_FRONT_MISSING -> R.string.capability_reason_raw_front_missing
            CapabilityReason.RAW_QUERY_REJECTED -> R.string.capability_reason_raw_query_rejected
            CapabilityReason.ULTRA_HDR_REQUIRES_ANDROID_14 -> R.string.capability_reason_hdr_requires_android_14
            CapabilityReason.ULTRA_HDR_SIZES_MISSING -> R.string.capability_reason_hdr_missing
            CapabilityReason.ULTRA_HDR_SINGLE_NO_PAIR -> R.string.capability_reason_hdr_single_no_pair
            CapabilityReason.ULTRA_HDR_SINGLE_FRONT_MISSING -> R.string.capability_reason_hdr_front_missing
            CapabilityReason.ULTRA_HDR_QUERY_REJECTED -> R.string.capability_reason_hdr_query_rejected
            CapabilityReason.QUERY_VERIFIED -> R.string.capability_reason_query_verified
            CapabilityReason.QUERY_NEEDS_API_35 -> R.string.capability_reason_query_needs_api_35
            CapabilityReason.QUERY_VERSION_UNAVAILABLE -> R.string.capability_reason_query_unavailable
            CapabilityReason.HEIF_ENCODER_AVAILABLE -> R.string.capability_reason_heif_available
            CapabilityReason.HEIF_ENCODER_MISSING -> R.string.capability_reason_heif_missing
        },
    )
}

@Composable
private fun formatLabel(format: CaptureFormat): String = stringResource(
    when (format) {
        CaptureFormat.JPEG -> R.string.capability_format_jpeg
        CaptureFormat.RAW -> R.string.capability_format_raw
        CaptureFormat.ULTRA_HDR -> R.string.capability_format_ultra_hdr
        CaptureFormat.HEIF -> R.string.capability_format_heif
    },
)

@Composable
private fun CameraRow(index: Int, camera: CameraSummary) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Qz.Space.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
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
                    maxLines = Int.MAX_VALUE,
                )
            }
        }
        Mono(
            text = camera.focalLengthsMm.joinToString(" / ") { "%.1f".format(it) } + "mm",
            color = Qz.InkSecondary,
            maxLines = Int.MAX_VALUE,
            modifier = Modifier.padding(start = Qz.Space.xxl, top = Qz.Space.xxs),
        )
    }
}
