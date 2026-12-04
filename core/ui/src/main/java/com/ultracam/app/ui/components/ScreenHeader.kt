package com.ultracam.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.ultracam.app.core.ui.R
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTypography

/** 二级页面统一的头部：返回箭头 + 标题 + 可选右侧动作，下方一条发丝线。 */
@Composable
fun ScreenHeader(
    title: String,
    onBack: () -> Unit,
    action: (@Composable () -> Unit)? = null,
) {
    val backLabel = stringResource(R.string.action_back)
    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(Qz.Space.md))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .sizeIn(
                        minWidth = SharedComponentContracts.screenHeader.minimumWidth,
                        minHeight = SharedComponentContracts.screenHeader.minimumHeight,
                    )
                    .clip(RoundedCornerShape(Qz.Radius.xs))
                    .clickable(role = Role.Button, onClick = onBack)
                    .semantics {
                        contentDescription = backLabel
                    }
                    .testTag("screen_header_back"),
                contentAlignment = Alignment.Center,
            ) {
                GlyphIcon(Glyph.BACK, color = Qz.contentBody)
            }
            Spacer(Modifier.width(Qz.Space.sm))
            Text(
                text = title,
                color = Qz.contentPrimary,
                style = UltraCamTypography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            action?.invoke()
        }
        Spacer(Modifier.height(Qz.Space.md))
        Hairline()
    }
}
