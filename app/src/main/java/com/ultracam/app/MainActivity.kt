package com.ultracam.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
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
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        permissionState = permissionStateAfterResult(
            cameraGranted = hasCameraPermission(),
            requested = false,
            shouldShowRationale = false,
        )
        val graph = (application as UltraCamApplication).graph
        setContent {
            UltraCamTheme {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Qz.Void),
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
        cameraPermissionRequested = true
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
}

/**
 * 区分「还没请求」「拒绝但可再问」「永久拒绝」。
 *
 * `shouldShowRequestPermissionRationale` 在首次请求前也是 false，所以必须配合
 * 已请求标记；否则应用会把从未询问过的状态误判成永久拒绝。
 */
internal fun permissionStateAfterResult(
    cameraGranted: Boolean,
    requested: Boolean,
    shouldShowRationale: Boolean,
): PermissionUiState = when {
    cameraGranted -> PermissionUiState.GRANTED
    !requested -> PermissionUiState.EXPLAIN
    shouldShowRationale -> PermissionUiState.DENIED
    else -> PermissionUiState.PERMANENTLY_DENIED
}
