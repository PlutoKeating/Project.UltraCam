package com.ultracam.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/**
 * 导航目标首次进入时不触发，之后每次 ON_RESUME 才调用 [onResume]。
 *
 * Navigation Compose 会在返回时重新组合目标页面；`rememberSaveable` 让“已进入过”
 * 跨这次重组保留，从而区分首次加载与返回刷新。
 */
@Composable
fun SkipFirstResumeEffect(onResume: () -> Unit) {
    var hasEntered by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (hasEntered) onResume() else hasEntered = true
    }
}
