package com.ultracam.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.ultracam.app.ui.components.PermissionScreen
import com.ultracam.app.ui.components.PermissionUiState
import com.ultracam.app.ui.nav.UltraCamNavHost
import com.ultracam.app.ui.theme.Qz
import com.ultracam.app.ui.theme.UltraCamTheme

class MainActivity : ComponentActivity() {

    private var permissionState by mutableStateOf(PermissionUiState.EXPLAIN)
    private var cameraPermissionRequested = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        cameraPermissionRequested = true
        val cameraGranted = granted[Manifest.permission.CAMERA] ?: hasCameraPermission()
        permissionState = permissionStateAfterResult(
            cameraGranted = cameraGranted,
            requested = true,
            shouldShowRationale = shouldShowCameraRationale(),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraPermissionRequested =
            savedInstanceState?.getBoolean(KEY_CAMERA_PERMISSION_REQUESTED) ?: false
        // 全应用唯一的 edge-to-edge 配置：系统栏透明，图标固定浅色（画布永远是黑色）。
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // 用已请求标记重建状态：进程死亡后重新创建时不能把「已拒绝」退回「首次说明」。
        permissionState = permissionStateAfterResult(
            cameraGranted = hasCameraPermission(),
            requested = cameraPermissionRequested,
            shouldShowRationale = shouldShowCameraRationale(),
        )
        val graph = (application as UltraCamApplication).graph
        setContent {
            UltraCamTheme {
                // 唯一的 safeDrawing 所有者：内容一次性内缩到系统栏、刘海与 IME 之外。
                // 各 feature 页面不再自行加 inset，避免双重 padding。
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Qz.Void)
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                ) {
                    if (permissionState == PermissionUiState.GRANTED) {
                        UltraCamNavHost(graph)
                    } else {
                        PermissionScreen(
                            state = permissionState,
                            onRequest = ::requestCameraPermission,
                            onOpenSettings = ::openAppSettings,
                        )
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(KEY_CAMERA_PERMISSION_REQUESTED, cameraPermissionRequested)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        permissionState = when {
            hasCameraPermission() -> PermissionUiState.GRANTED
            cameraPermissionRequested -> permissionStateAfterResult(
                cameraGranted = false,
                requested = true,
                shouldShowRationale = shouldShowCameraRationale(),
            )
            else -> permissionState
        }
    }

    private fun requestCameraPermission() {
        // 只在 launcher 返回结果后记录「已请求」：进程若在系统弹窗未回答时死亡，
        // 重建后应回到 EXPLAIN，而不是把一个未回答的请求误判成永久拒绝。
        permissionState = PermissionUiState.REQUESTING
        permissionLauncher.launch(
            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO),
        )
    }

    private fun openAppSettings() {
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null),
            ),
        )
    }

    private fun shouldShowCameraRationale(): Boolean =
        shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private companion object {
        const val KEY_CAMERA_PERMISSION_REQUESTED = "camera_permission_requested"
    }
}
