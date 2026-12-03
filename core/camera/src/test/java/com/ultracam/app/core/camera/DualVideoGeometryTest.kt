package com.ultracam.app.core.camera

import com.ultracam.app.core.model.*
import org.junit.Assert.assertEquals
import org.junit.Test

class DualVideoGeometryTest {
    private val size = ImageSize(640, 360)

    @Test fun leftRightCropsSidesBeforeSamplingFixedLensSlots() {
        val layout = CompositeLayout(preset = LayoutPreset.LEFT_RIGHT)
        val back = dualVideoPlan(layout, size)
        val front = dualVideoPlan(layout.copy(primaryIsBack = false), size)
        assertEquals(UvRect(.125f, 0f, .375f, 1f), back.primary.uv)
        assertEquals(UvRect(.625f, 0f, .875f, 1f), back.secondary!!.uv)
        assertEquals(back.secondary!!.uv, front.primary.uv)
        assertEquals(back.primary.uv, front.secondary!!.uv)
        assertEquals(FloatRect(0f, 0f, .5f, 1f), front.primary.dst)
    }

    @Test fun topBottomCropsTopAndBottomAndPreservesDiameterInPixels() {
        val plan = dualVideoPlan(CompositeLayout(preset = LayoutPreset.TOP_BOTTOM), size)
        assertEquals(UvRect(0f, .25f, .5f, .75f), plan.primary.uv)
        assertEquals(UvRect(.5f, .25f, 1f, .75f), plan.secondary!!.uv)
        for (layer in listOf(plan.primary, plan.secondary!!)) {
            // A 40px source circle spans 20 atlas pixels horizontally and 40 vertically.
            val dx = 20f / ((layer.uv.u1 - layer.uv.u0) * 640) * layer.dst.widthPx(size)
            val dy = 40f / ((layer.uv.v1 - layer.uv.v0) * 360) * layer.dst.heightPx(size)
            assertEquals(40f, dx, .001f)
            assertEquals(dx, dy, .001f)
        }
    }
}
