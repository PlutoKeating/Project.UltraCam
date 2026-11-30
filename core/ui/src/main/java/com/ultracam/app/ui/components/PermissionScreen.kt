package com.ultracam.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ultracam.app.core.ui.R
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTypography

/**
 * 权限闸门：没有相机权限时只有这一屏。
 * 首次进入只解释为什么需要权限，用户点主按钮后才请求系统弹窗。
 * 文案用琥珀（需要人），操作按钮是全应用唯一允许的第二个白色实心。
 */
@Composable
fun PermissionScreen(
    state: PermissionUiState,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    if (state == PermissionUiState.GRANTED) return
    val permanentlyDenied = state == PermissionUiState.PERMANENTLY_DENIED
    val body = when (state) {
        PermissionUiState.EXPLAIN,
        PermissionUiState.REQUESTING,
        -> stringResource(R.string.permission_body)
        PermissionUiState.DENIED -> stringResource(R.string.permission_denied_body)
        PermissionUiState.PERMANENTLY_DENIED -> stringResource(R.string.permission_settings_hint)
        PermissionUiState.GRANTED -> return
    }
    val primaryLabel = when (state) {
        PermissionUiState.DENIED -> stringResource(R.string.action_retry)
        PermissionUiState.PERMANENTLY_DENIED -> stringResource(R.string.permission_open_settings)
        else -> stringResource(R.string.permission_action)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Qz.Void)
            .padding(horizontal = Qz.Space.xl),
        verticalArrangement = Arrangement.Center,
    ) {
        Mono(text = stringResource(R.string.permission_kicker), color = Qz.Amber)
        Spacer(Modifier.height(Qz.Space.md))
        Text(
            text = stringResource(R.string.permission_title),
            color = Qz.Ink,
            style = UltraCamTypography.displayLarge,
            modifier = Modifier.testTag("permission_title"),
        )
        Spacer(Modifier.height(Qz.Space.md))
        Text(
            text = body,
            color = Qz.InkSecondary,
            style = UltraCamTypography.bodyLarge,
            modifier = Modifier.testTag("permission_body"),
        )
        Spacer(Modifier.height(Qz.Space.xl))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .background(Qz.Ink, RoundedCornerShape(Qz.Radius.sm))
                .clickable(enabled = state != PermissionUiState.REQUESTING, role = Role.Button) {
                    if (permanentlyDenied) onOpenSettings() else onRequest()
                }
                .semantics {
                    role = Role.Button
                    contentDescription = primaryLabel
                }
                .testTag("permission_primary_action"),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = primaryLabel,
                color = Qz.Void,
                style = UltraCamTypography.labelLarge,
            )
        }
        if (state == PermissionUiState.DENIED) {
            Spacer(Modifier.height(Qz.Space.md))
            val openSettingsLabel = stringResource(R.string.permission_open_settings)
            Box(
                modifier = Modifier
                    .minimumTouchTarget()
                    .clickable(role = Role.Button) { onOpenSettings() }
                    .semantics {
                        role = Role.Button
                        contentDescription = openSettingsLabel
                    }
                    .testTag("permission_open_settings_action"),
                contentAlignment = Alignment.CenterStart,
            ) {
                Mono(
                    text = openSettingsLabel,
                    color = Qz.Ice,
                )
            }
        }
        Spacer(Modifier.height(Qz.Space.md))
        Mono(
            text = stringResource(R.string.permission_note),
            color = Qz.InkSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("permission_note"),
            maxLines = Int.MAX_VALUE,
        )
    }
}
