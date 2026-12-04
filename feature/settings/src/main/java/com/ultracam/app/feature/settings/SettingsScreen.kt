package com.ultracam.app.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ultracam.app.core.ui.R
import com.ultracam.app.core.camera.CameraCapabilityState
import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CaptureFormat
import com.ultracam.app.core.model.SettingsSnapshot
import com.ultracam.app.core.style.LutEntry
import com.ultracam.app.ui.components.Hairline
import com.ultracam.app.ui.components.Mono
import com.ultracam.app.ui.components.ScreenHeader
import com.ultracam.app.ui.components.ToggleRow
import com.ultracam.app.ui.components.minimumTouchTarget
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTypography

internal enum class UserEditableSetting {
    GRID,
    DUAL_CAPTURE,
    MIRROR_FRONT,
    WATERMARK,
    KEEP_ORIGINALS,
    HEIF,
    ULTRA_HDR,
}

internal fun updateUserEditableSetting(
    settings: SettingsSnapshot,
    setting: UserEditableSetting,
    enabled: Boolean,
): SettingsSnapshot = when (setting) {
    UserEditableSetting.GRID -> settings.copy(gridEnabled = enabled)
    UserEditableSetting.DUAL_CAPTURE -> settings.copy(dualCaptureEnabled = enabled)
    UserEditableSetting.MIRROR_FRONT -> settings.copy(mirrorFront = enabled)
    UserEditableSetting.WATERMARK -> settings.copy(watermarkEnabled = enabled)
    UserEditableSetting.KEEP_ORIGINALS -> settings.copy(keepOriginals = enabled)
    UserEditableSetting.HEIF -> settings.copy(exportHeif = enabled)
    UserEditableSetting.ULTRA_HDR -> settings.copy(ultraHdrPreferred = enabled)
}

@Composable
fun SettingsScreen(
    settings: SettingsSnapshot,
    lutState: LutUiState,
    onChange: ((SettingsSnapshot) -> SettingsSnapshot) -> Unit,
    onImportLut: (android.net.Uri) -> Unit,
    onDeleteLut: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val versionName = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    val capabilities by CameraCapabilityState.capabilities.collectAsStateWithLifecycle()
    val heifSupported = capabilities
        ?.formatCapability(CaptureFormat.HEIF)
        ?.level != CapabilityLevel.UNSUPPORTED
    val ultraHdrSupported = capabilities
        ?.formatCapability(CaptureFormat.ULTRA_HDR)
        ?.level != CapabilityLevel.UNSUPPORTED
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) onImportLut(uri) }
    SettingsContent(
        settings = settings,
        lutState = lutState,
        heifSupported = heifSupported,
        ultraHdrSupported = ultraHdrSupported,
        versionName = versionName,
        onChange = onChange,
        onImportLutClick = { picker.launch(arrayOf("*/*")) },
        onDeleteLut = onDeleteLut,
        onBack = onBack,
    )
}

/**
 * 无状态设置页：所有平台查询（版本号、能力探测、文件选择器）都在 [SettingsScreen] 完成，
 * 这里只投影状态，便于截图预览与窄屏/字体缩放测试。
 */
@Composable
internal fun SettingsContent(
    settings: SettingsSnapshot,
    lutState: LutUiState,
    heifSupported: Boolean,
    ultraHdrSupported: Boolean,
    versionName: String,
    onChange: ((SettingsSnapshot) -> SettingsSnapshot) -> Unit,
    onImportLutClick: () -> Unit,
    onDeleteLut: (String) -> Unit,
    onBack: () -> Unit,
    initialScrollPosition: Int = 0,
) {
    var pendingRemoval by remember { mutableStateOf<LutEntry?>(null) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Qz.mediaSurface)
            .verticalScroll(rememberScrollState(initial = initialScrollPosition))
            .testTag("settings_scroll"),
    ) {
        ScreenHeader(title = stringResource(R.string.settings_title), onBack = onBack)
        Column(modifier = Modifier.padding(horizontal = Qz.Space.lg)) {
            Spacer(Modifier.height(Qz.Space.md))

            SectionTitle(stringResource(R.string.settings_section_capture))
            ToggleRow(
                label = stringResource(R.string.settings_grid),
                description = null,
                checked = settings.gridEnabled,
                onCheckedChange = { enabled ->
                    onChange { updateUserEditableSetting(it, UserEditableSetting.GRID, enabled) }
                },
            )
            Hairline()
            ToggleRow(
                label = stringResource(R.string.settings_dual),
                description = null,
                checked = settings.dualCaptureEnabled,
                onCheckedChange = { enabled ->
                    onChange { updateUserEditableSetting(it, UserEditableSetting.DUAL_CAPTURE, enabled) }
                },
                modifier = Modifier.testTag("settings_dual"),
            )
            Hairline()
            ToggleRow(
                label = stringResource(R.string.settings_mirror),
                description = null,
                checked = settings.mirrorFront,
                onCheckedChange = { enabled ->
                    onChange { updateUserEditableSetting(it, UserEditableSetting.MIRROR_FRONT, enabled) }
                },
            )
            Hairline()
            ToggleRow(
                label = stringResource(R.string.settings_watermark),
                description = null,
                checked = settings.watermarkEnabled,
                onCheckedChange = { enabled ->
                    onChange { updateUserEditableSetting(it, UserEditableSetting.WATERMARK, enabled) }
                },
            )
            Hairline()
            ToggleRow(
                label = stringResource(R.string.settings_keep_originals),
                description = if (settings.keepOriginals) null else {
                    stringResource(R.string.settings_keep_originals_off_reason)
                },
                checked = settings.keepOriginals,
                onCheckedChange = { enabled ->
                    onChange { updateUserEditableSetting(it, UserEditableSetting.KEEP_ORIGINALS, enabled) }
                },
                modifier = Modifier.testTag("settings_keep_originals"),
            )
            Hairline()

            Spacer(Modifier.height(Qz.Space.xl))
            SectionTitle(stringResource(R.string.settings_section_formats))
            ToggleRow(
                label = stringResource(R.string.settings_heif),
                description = if (heifSupported) null else {
                    stringResource(R.string.settings_heif_unsupported)
                },
                checked = settings.exportHeif,
                enabled = heifSupported,
                onCheckedChange = { enabled ->
                    onChange { updateUserEditableSetting(it, UserEditableSetting.HEIF, enabled) }
                },
                modifier = Modifier.testTag("settings_heif"),
            )
            Hairline()
            ToggleRow(
                label = stringResource(R.string.settings_ultra_hdr),
                description = if (ultraHdrSupported) null else {
                    stringResource(R.string.settings_ultra_hdr_unsupported)
                },
                checked = settings.ultraHdrPreferred,
                enabled = ultraHdrSupported,
                onCheckedChange = { enabled ->
                    onChange { updateUserEditableSetting(it, UserEditableSetting.ULTRA_HDR, enabled) }
                },
                modifier = Modifier.testTag("settings_ultra_hdr"),
            )
            Hairline()

            Spacer(Modifier.height(Qz.Space.xl))
            SectionTitle(stringResource(R.string.settings_section_looks))
            val lutImportLabel = stringResource(R.string.settings_lut_import)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumTouchTarget()
                    .clickable(
                        enabled = !lutState.importing,
                        role = Role.Button,
                    ) { onImportLutClick() }
                    .semantics {
                        contentDescription = lutImportLabel
                    }
                    .padding(vertical = Qz.Space.md)
                    .testTag("settings_lut_import"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (lutState.importing) {
                            stringResource(R.string.settings_lut_importing)
                        } else {
                            stringResource(R.string.settings_lut_import)
                        },
                        color = Qz.contentPrimary,
                        style = UltraCamTypography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.settings_lut_import_desc),
                        color = Qz.contentSecondary,
                        style = UltraCamTypography.bodyMedium,
                        modifier = Modifier.padding(top = Qz.Space.xxs),
                    )
                }
            }
            Hairline()
            for (entry in lutState.entries) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = Qz.Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.displayName,
                            color = Qz.contentSupporting,
                            style = UltraCamTypography.bodyMedium,
                        )
                        Mono(text = ".cube · ${entry.size}³", color = Qz.contentSecondary)
                    }
                    val removeLabel = stringResource(R.string.settings_lut_remove_desc, entry.displayName)
                    Mono(
                        text = stringResource(R.string.settings_lut_remove),
                        color = Qz.statusNeedsHuman,
                        modifier = Modifier
                            .minimumTouchTarget()
                            .clickable(role = Role.Button) { pendingRemoval = entry }
                            .semantics {
                                contentDescription = removeLabel
                            }
                            .testTag("settings_lut_remove_${entry.id}"),
                    )
                }
                Hairline()
            }
            if (lutState.message != null) {
                Mono(
                    text = lutState.message,
                    color = Qz.statusAutomatic,
                    maxLines = Int.MAX_VALUE,
                    modifier = Modifier
                        .padding(top = Qz.Space.xs)
                        .fillMaxWidth()
                        .testTag("settings_lut_message"),
                )
            }
            if (lutState.error != null) {
                Text(
                    text = lutState.error,
                    color = Qz.statusNeedsHuman,
                    style = UltraCamTypography.bodyMedium,
                )
            }

            Spacer(Modifier.height(Qz.Space.xl))
            SectionTitle(stringResource(R.string.settings_section_storage))
            Text(
                text = stringResource(R.string.settings_storage_photos),
                color = Qz.contentSupporting,
                style = UltraCamTypography.bodyLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = Qz.Space.sm)
                    .testTag("settings_storage_photos"),
            )
            Hairline()
            Text(
                text = stringResource(R.string.settings_storage_raw_video),
                color = Qz.contentSupporting,
                style = UltraCamTypography.bodyLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = Qz.Space.sm)
                    .testTag("settings_storage_raw_video"),
            )

            Spacer(Modifier.height(Qz.Space.xl))
            SectionTitle(stringResource(R.string.settings_section_about))
            Mono(
                text = "ULTRACAM $versionName · AGPL-3.0",
                color = Qz.contentSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = Qz.Space.sm)
                    .testTag("settings_about"),
            )
            Spacer(Modifier.height(Qz.Space.breath))
        }
    }

    val removal = pendingRemoval
    if (removal != null) {
        LutRemovalDialog(
            entry = removal,
            onDismiss = { pendingRemoval = null },
            onConfirm = {
                pendingRemoval = null
                onDeleteLut(removal.id)
            },
        )
    }
}

@Composable
private fun LutRemovalDialog(
    entry: LutEntry,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("settings_lut_remove_dialog"),
        containerColor = Qz.mediaSurface,
        titleContentColor = Qz.contentPrimary,
        textContentColor = Qz.contentSupporting,
        title = {
            Text(
                text = stringResource(R.string.settings_lut_remove_title),
                style = UltraCamTypography.titleLarge,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.settings_lut_remove_body, entry.displayName),
                style = UltraCamTypography.bodyMedium,
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("settings_lut_remove_confirm"),
            ) {
                Text(
                    text = stringResource(R.string.settings_lut_remove_confirm),
                    color = Qz.statusNeedsHuman,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("settings_lut_remove_cancel"),
            ) {
                Text(text = stringResource(R.string.action_cancel), color = Qz.contentSupporting)
            }
        },
    )
}

@Composable
private fun SectionTitle(text: String) {
    Mono(text = text.uppercase(), color = Qz.contentSecondary)
    Spacer(Modifier.height(Qz.Space.xs))
}
