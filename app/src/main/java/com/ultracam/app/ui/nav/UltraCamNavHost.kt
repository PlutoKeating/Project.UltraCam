package com.ultracam.app.ui.nav

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.ultracam.app.AppGraph
import com.ultracam.app.UltraCamApplication
import com.ultracam.app.feature.capture.CaptureRoute
import com.ultracam.app.feature.capture.CaptureViewModel
import com.ultracam.app.feature.capabilities.CapabilityScreen
import com.ultracam.app.feature.capabilities.CapabilityViewModel
import com.ultracam.app.feature.gallery.DetailScreen
import com.ultracam.app.feature.gallery.DetailViewModel
import com.ultracam.app.feature.gallery.GalleryScreen
import com.ultracam.app.feature.gallery.GalleryViewModel
import com.ultracam.app.feature.gallery.MediaStoreGalleryDataSource
import com.ultracam.app.feature.gallery.WindowThumbnailSource
import com.ultracam.app.feature.settings.LutViewModel
import com.ultracam.app.feature.settings.SettingsScreen
import com.ultracam.app.core.storage.FileStyleRepository

object Routes {
    const val CAPTURE = "capture"
    const val GALLERY = "gallery"
    const val DETAIL = "detail"
    const val CAPABILITIES = "capabilities"
    const val SETTINGS = "settings"

    fun detail(uri: String): String = "$DETAIL?uri=${Uri.encode(uri)}"
}

@Composable
fun UltraCamNavHost(graph: AppGraph) {
    val navController = rememberNavController()
    val context = LocalContext.current

    NavHost(navController = navController, startDestination = Routes.CAPTURE) {
        composable(Routes.CAPTURE) {
            val viewModel: CaptureViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        CaptureViewModel(
                            probe = graph.probe,
                            controller = graph.controller,
                            watchdog = graph.watchdog,
                            pipeline = graph.pipeline,
                            styleRepository = graph.styleRepository,
                            gallery = graph.gallery,
                            persistence = graph.recordingPersistence,
                            storage = graph.captureStorage,
                            settings = graph.settings,
                            heifExporter = graph.heifExporter,
                            rawCapturer = graph.rawCapturer,
                            handoff = graph.cameraHandoff,
                            concurrentStill = graph.concurrentStill,
                            coordinator = graph.recordingCoordinator,
                            appContext = context.applicationContext,
                            savedStateHandle = createSavedStateHandle(),
                        )
                    }
                },
            )
            CaptureRoute(
                viewModel = viewModel,
                onOpenGallery = { navController.navigate(Routes.GALLERY) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenCapabilities = { navController.navigate(Routes.CAPABILITIES) },
            )
        }

        composable(Routes.GALLERY) {
            val viewModel: GalleryViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        GalleryViewModel(
                            gallery = MediaStoreGalleryDataSource(graph.gallery),
                            storage = graph.captureStorage,
                            thumbnailSource = WindowThumbnailSource(prefetch = 4) { key ->
                                graph.gallery.loadThumbnail(key.toUri())
                            },
                            appContext = context.applicationContext,
                        )
                    }
                },
            )
            GalleryScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                onOpen = { item -> navController.navigate(Routes.detail(item.uri.toString())) },
            )
        }

        composable(
            route = "${Routes.DETAIL}?uri={uri}",
            arguments = listOf(navArgument("uri") { type = NavType.StringType; defaultValue = "" }),
        ) { entry ->
            val uriString = entry.arguments?.getString("uri").orEmpty()
            val viewModel: DetailViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        DetailViewModel(
                            gallery = graph.gallery,
                            storage = graph.captureStorage,
                            persistence = graph.recordingPersistence,
                            pipeline = graph.pipeline,
                            styleRepository = graph.styleRepository,
                            appContext = context.applicationContext,
                        )
                    }
                },
            )
            androidx.compose.runtime.LaunchedEffect(uriString) {
                if (uriString.isNotEmpty()) {
                    viewModel.load(Uri.parse(uriString))
                }
            }
            DetailScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }

        composable(Routes.CAPABILITIES) {
            val viewModel: CapabilityViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { CapabilityViewModel(graph.probe) }
                },
            )
            CapabilityScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }

        composable(Routes.SETTINGS) {
            val settings by graph.settings.snapshot.collectAsStateWithLifecycle()
            val lutViewModel: LutViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        LutViewModel(
                            context.applicationContext,
                            graph.styleRepository as FileStyleRepository,
                        )
                    }
                },
            )
            val lutState by lutViewModel.state.collectAsStateWithLifecycle()
            SettingsScreen(
                settings = settings,
                lutState = lutState,
                onChange = { transform -> graph.settings.update(transform) },
                onImportLut = lutViewModel::import,
                onDeleteLut = lutViewModel::delete,
                onBack = { navController.popBackStack() },
                onOpenCapabilities = { navController.navigate(Routes.CAPABILITIES) },
            )
        }
    }
}
