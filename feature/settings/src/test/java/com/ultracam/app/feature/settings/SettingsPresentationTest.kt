package com.ultracam.app.feature.settings

import com.ultracam.app.core.model.SettingsSnapshot
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPresentationTest {
    private val source = repoFile(
        "feature/settings/src/main/java/com/ultracam/app/feature/settings/SettingsScreen.kt",
    ).readText()
    private val chinese = repoFile("core/ui/src/main/res/values/strings.xml").readText()
    private val english = repoFile("core/ui/src/main/res/values-en/strings.xml").readText()
    private val previews = repoFile(
        "feature/settings/src/screenshotTest/kotlin/com/ultracam/app/feature/settings/" +
            "SettingsScreenPreviewTest.kt",
    ).readText()
    private val gallerySource = repoFile(
        "feature/gallery/src/main/java/com/ultracam/app/feature/gallery/GalleryScreen.kt",
    ).readText()

    @Test
    fun settingsExposeFiveActionableSections() {
        listOf("capture", "formats", "looks", "storage", "about").forEach { section ->
            assertTrue("Missing $section section", source.contains("settings_section_$section"))
        }
        assertFalse(source.contains("settings_section_export"))
        assertFalse(source.contains("settings_section_device"))
        assertFalse(source.contains("settings_open_capabilities"))
    }

    @Test
    fun sevenApprovedUserEditableConceptsHaveFullRowToggles() {
        val fields = listOf(
            "gridEnabled",
            "dualCaptureEnabled",
            "mirrorFront",
            "watermarkEnabled",
            "keepOriginals",
            "exportHeif",
            "ultraHdrPreferred",
        )
        assertEquals(7, fields.size)
        fields.forEach { field ->
            assertTrue("Missing editable control for $field", source.contains("copy($field = enabled)"))
        }
        UserEditableSetting.entries.forEach { setting ->
            assertTrue(source.contains("UserEditableSetting.${setting.name}"))
        }
        assertFalse(source.contains("copy(watermarkText ="))
        assertFalse(source.contains("copy(flashMode ="))
    }

    @Test
    fun everyApprovedControlTransformPreservesNonSettingsOwnedValues() {
        val original = SettingsSnapshot(
            watermarkText = "User watermark",
            flashMode = "AUTO",
        )

        UserEditableSetting.entries.forEach { setting ->
            listOf(false, true).forEach { enabled ->
                val updated = updateUserEditableSetting(original, setting, enabled)
                assertEquals("$setting changed watermarkText", original.watermarkText, updated.watermarkText)
                assertEquals("$setting changed flashMode", original.flashMode, updated.flashMode)
            }
        }
    }

    @Test
    fun normalRowsAreSingleLineAndOnlyConsequencesHaveReasons() {
        listOf("settings_grid", "settings_dual", "settings_mirror", "settings_watermark").forEach { label ->
            assertTrue("$label should be a single-line row", toggleBlock(label).contains("description = null"))
        }
        assertTrue(toggleBlock("settings_keep_originals").contains("if (settings.keepOriginals) null"))
        assertTrue(toggleBlock("settings_heif").contains("if (heifSupported) null"))
        assertTrue(toggleBlock("settings_heif").contains("settings_heif_unsupported"))
        assertTrue(toggleBlock("settings_ultra_hdr").contains("if (ultraHdrSupported) null"))
        assertTrue(toggleBlock("settings_ultra_hdr").contains("settings_ultra_hdr_unsupported"))
        assertFalse(source.contains("settings_formats_note"))
        assertFalse(source.contains("settings_probe_error"))
    }

    @Test
    fun storageOwnsMediaLocationsAndAboutContainsOnlyVersionAndLicense() {
        listOf(chinese, english).forEach { resources ->
            assertTrue(resources.contains("name=\"settings_storage_photos\""))
            assertTrue(resources.contains("name=\"settings_storage_raw_video\""))
            assertFalse(resources.contains("name=\"settings_about_body\""))
        }
        assertTrue(source.contains("settings_storage_photos"))
        assertTrue(source.contains("settings_storage_raw_video"))
        assertTrue(source.contains("ULTRACAM ${'$'}versionName · AGPL-3.0"))
        assertFalse(gallerySource.contains("gallery_system_note"))
        assertFalse(chinese.contains("name=\"gallery_system_note\""))
        assertFalse(english.contains("name=\"gallery_system_note\""))
    }

    @Test
    fun narrowScreenshotMatrixCoversConsequencesAndUnsupportedBottomContent() {
        assertTrue(previews.contains("settings320ZhFont130KeepOriginalsOffPreview"))
        assertTrue(previews.contains("settings320EnFont130KeepOriginalsOffPreview"))
        assertTrue(previews.contains("keepOriginals = false"))

        val unsupportedStart = previews.indexOf("fun settings320EnFont130Preview")
        check(unsupportedStart >= 0)
        val unsupported = previews.substring(unsupportedStart).substringBefore("@PreviewTest")
        assertTrue(unsupported.contains("heifSupported = false"))
        assertTrue(unsupported.contains("ultraHdrSupported = false"))
        assertTrue(unsupported.contains("showBottom = true"))
        assertTrue(previews.contains("initialScrollPosition = if (showBottom) Int.MAX_VALUE else 0"))
    }

    private fun toggleBlock(label: String): String {
        val start = source.indexOf("R.string.$label")
        check(start >= 0) { "Missing $label" }
        val end = source.indexOf("Hairline()", start)
        check(end >= 0) { "Missing row terminator for $label" }
        return source.substring(start, end)
    }

    private fun repoFile(path: String): File {
        var directory = File(checkNotNull(System.getProperty("user.dir"))).canonicalFile
        while (!File(directory, "settings.gradle.kts").isFile) {
            directory = directory.parentFile ?: error("Repository root not found")
        }
        return File(directory, path)
    }
}
