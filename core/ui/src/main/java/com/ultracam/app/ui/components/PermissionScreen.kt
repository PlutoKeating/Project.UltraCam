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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ultracam.app.core.ui.R
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTypography

/**
 * 权限闸门：没有相机权限时只有这一屏。
 * 文案用琥珀（需要人），操作按钮是全应用唯一允许的第二个白色实心。
 */
@Composable
fun PermissionScreen(
    permanentlyDenied: Boolean,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Qz.Void)
            .padding(horizontal = Qz.Space.xl),
        verticalArrangement = Arrangement.Center,
    ) {
        Mono(text = "CAMERA · PERMISSION", color = Qz.Amber)
        Spacer(Modifier.height(Qz.Space.md))
        Text(
            text = stringResource(R.string.permission_title),
            color = Qz.Ink,
            style = UltraCamTypography.displayLarge,
        )
        Spacer(Modifier.height(Qz.Space.md))
        Text(
            text = stringResource(R.string.permission_body),
            color = Qz.InkSecondary,
            style = UltraCamTypography.bodyLarge,
        )
        Spacer(Modifier.height(Qz.Space.xl))
        if (permanentlyDenied) {
            Text(
                text = stringResource(R.string.permission_settings_hint),
                color = Qz.Amber,
                style = UltraCamTypography.bodyMedium,
            )
            Spacer(Modifier.height(Qz.Space.md))
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .background(Qz.Ink, RoundedCornerShape(Qz.Radius.sm))
                .clickable { if (permanentlyDenied) onOpenSettings() else onRequest() },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (permanentlyDenied) {
                    stringResource(R.string.permission_open_settings)
                } else {
                    stringResource(R.string.permission_action)
                },
                color = Qz.Void,
                style = UltraCamTypography.labelLarge,
            )
        }
        Spacer(Modifier.height(Qz.Space.md))
        Mono(
            text = stringResource(R.string.permission_note),
            color = Qz.InkQuiet,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
