package com.ultracam.app.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MediaStoreGalleryQueryTest {

    @Test
    fun latestItemsMatchOnlyTheExactUltraCamDirectory() {
        val spec = galleryItemsQuerySpec("Pictures/UltraCam")

        assertEquals("relative_path = ? AND is_pending = 0", spec.selection)
        assertEquals(listOf("Pictures/UltraCam/"), spec.selectionArgs)
        assertNotEquals("Pictures/UltraCam/Private/", spec.selectionArgs.single())
    }

    @Test
    fun latestItemsBreakSameSecondTiesByDescendingId() {
        val spec = galleryItemsQuerySpec("Pictures/UltraCam")

        assertEquals("date_added DESC, _id DESC", spec.sortOrder)
    }
}
