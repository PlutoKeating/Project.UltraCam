package com.ultracam.app.core.camera

import com.ultracam.app.core.model.CompositeGeometry
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.CompositePlan
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LayerPlan

/** CameraX packs full-aspect back/front frames into the left/right halves of one SDR buffer. */
internal fun dualVideoPlan(layout: CompositeLayout, canvas: ImageSize): CompositePlan {
    val plan = CompositeGeometry.plan(layout, canvas, canvas)
    fun LayerPlan.inSlot(back: Boolean): LayerPlan {
        val start = if (back) 0f else .5f
        return copy(uv = uv.copy(u0 = start + .5f * uv.u0, u1 = start + .5f * uv.u1))
    }
    return plan.copy(primary = plan.primary.inSlot(layout.primaryIsBack),
        secondary = plan.secondary!!.inSlot(!layout.primaryIsBack))
}
