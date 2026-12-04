package com.ultracam.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.ultracam.app.core.ui.R
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTypography

internal enum class PermissionAction {
    REQUEST_CAMERA,
    OPEN_SETTINGS,
}

internal data class PermissionPrimaryAction(
    val labelRes: Int,
    val action: PermissionAction,
    val enabled: Boolean,
)

internal data class PermissionPresentation(
    val titleRes: Int,
    val bodyRes: Int,
    val primaryAction: PermissionPrimaryAction,
)

internal fun permissionPresentation(state: PermissionUiState): PermissionPresentation? {
    val titleRes = R.string.permission_title
    return when (state) {
        PermissionUiState.EXPLAIN -> PermissionPresentation(
            titleRes = titleRes,
            bodyRes = R.string.permission_body,
            primaryAction = PermissionPrimaryAction(
                labelRes = R.string.permission_action,
                action = PermissionAction.REQUEST_CAMERA,
                enabled = true,
            ),
        )
        PermissionUiState.REQUESTING -> PermissionPresentation(
            titleRes = titleRes,
            bodyRes = R.string.permission_body,
            primaryAction = PermissionPrimaryAction(
                labelRes = R.string.permission_action,
                action = PermissionAction.REQUEST_CAMERA,
                enabled = false,
            ),
        )
        PermissionUiState.DENIED -> PermissionPresentation(
            titleRes = titleRes,
            bodyRes = R.string.permission_denied_body,
            primaryAction = PermissionPrimaryAction(
                labelRes = R.string.action_retry,
                action = PermissionAction.REQUEST_CAMERA,
                enabled = true,
            ),
        )
        PermissionUiState.PERMANENTLY_DENIED -> PermissionPresentation(
            titleRes = titleRes,
            bodyRes = R.string.permission_settings_hint,
            primaryAction = PermissionPrimaryAction(
                labelRes = R.string.permission_open_settings,
                action = PermissionAction.OPEN_SETTINGS,
                enabled = true,
            ),
        )
        PermissionUiState.GRANTED -> null
    }
}

/**
 * 权限闸门：没有相机权限时只有这一屏。
 * 首次进入只解释为什么需要权限，用户点主按钮后才请求系统弹窗。
 * 拒绝状态只替换同一位置的原因与恢复动作，不增加旁路。
 */
@Composable
fun PermissionScreen(
    state: PermissionUiState,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val presentation = permissionPresentation(state) ?: return
    val primaryAction = presentation.primaryAction
    val primaryLabel = stringResource(primaryAction.labelRes)
    val bodyColor = if (state == PermissionUiState.EXPLAIN || state == PermissionUiState.REQUESTING) {
        Qz.contentSupporting
    } else {
        Qz.statusNeedsHuman
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Qz.mediaSurface)
            .padding(horizontal = Qz.Space.xl),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(presentation.titleRes),
            color = Qz.contentPrimary,
            style = UltraCamTypography.headlineSmall,
            modifier = Modifier.testTag("permission_title"),
        )
        Spacer(Modifier.heightIn(min = Qz.Space.md))
        Text(
            text = stringResource(presentation.bodyRes),
            color = bodyColor,
            style = UltraCamTypography.bodyLarge,
            modifier = Modifier.testTag("permission_body"),
        )
        Spacer(Modifier.heightIn(min = Qz.Space.xl))
        Button(
            onClick = {
                when (primaryAction.action) {
                    PermissionAction.REQUEST_CAMERA -> onRequest()
                    PermissionAction.OPEN_SETTINGS -> onOpenSettings()
                }
            },
            enabled = primaryAction.enabled,
            shape = Qz.primaryActionShape,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Qz.controlMinimum)
                .testTag("permission_primary_action"),
        ) {
            Text(
                text = primaryLabel,
                style = UltraCamTypography.labelLarge,
            )
        }
    }
}
