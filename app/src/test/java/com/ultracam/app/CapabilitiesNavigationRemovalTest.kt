package com.ultracam.app

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilitiesNavigationRemovalTest {
    @Test
    fun consumerCapabilitiesSurfaceIsCompletelyRemoved() {
        val settings = repoFile("settings.gradle.kts").readText()
        val appBuild = repoFile("app/build.gradle.kts").readText()
        val navigation = repoFile(
            "app/src/main/java/com/ultracam/app/ui/nav/UltraCamNavHost.kt",
        ).readText()
        val capture = repoFile(
            "feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt",
        ).readText()

        assertFalse(settings.contains(":feature:capabilities"))
        assertFalse(appBuild.contains(":feature:capabilities"))
        listOf("Routes.CAPABILITIES", "CapabilityScreen", "CapabilityViewModel", "onOpenCapabilities").forEach {
            assertFalse("Navigation still contains $it", navigation.contains(it))
        }
        assertFalse(capture.contains("onOpenCapabilities"))
        assertFalse(capture.contains("capture_capabilities"))
        assertFalse(repoFile("feature/capabilities").exists())
    }

    @Test
    fun coreCapabilityProbeRemainsWiredForFeatureGates() {
        val appGraph = repoFile("app/src/main/java/com/ultracam/app/AppGraph.kt").readText()
        assertTrue(appGraph.contains("CameraCapabilityProbe"))
        assertTrue(appGraph.contains("val probe"))
        assertTrue(repoFile("core/camera").isDirectory)
    }

    private fun repoFile(path: String): File {
        var directory = File(checkNotNull(System.getProperty("user.dir"))).canonicalFile
        while (!File(directory, "settings.gradle.kts").isFile) {
            directory = directory.parentFile ?: error("Repository root not found")
        }
        return File(directory, path)
    }
}
