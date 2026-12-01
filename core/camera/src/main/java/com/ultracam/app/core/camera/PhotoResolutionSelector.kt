package com.ultracam.app.core.camera

import android.util.Size
import androidx.camera.core.AspectRatio
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import com.ultracam.app.core.model.CaptureAspect
import com.ultracam.app.core.model.ImageSize

/**
 * 照片绑定的 [ResolutionSelector]：目标尺寸与画幅来自同一份 [CaptureAspect]。
 *
 * 只设 [ResolutionStrategy] 时 CameraX 仍使用默认 4:3 画幅，16:9 目标会被过滤掉；
 * 因此尺寸与画幅必须成对设置，标签与真实绑定看到的也是同一份策略结果。
 */
fun photoResolutionSelector(target: ImageSize, aspect: CaptureAspect): ResolutionSelector =
    ResolutionSelector.Builder()
        .setAspectRatioStrategy(aspectRatioStrategyFor(aspect))
        .setResolutionStrategy(
            ResolutionStrategy(
                Size(target.width, target.height),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
            ),
        )
        .build()

internal fun aspectRatioStrategyFor(aspect: CaptureAspect): AspectRatioStrategy =
    AspectRatioStrategy(
        aspect.toCameraXAspectRatio(),
        AspectRatioStrategy.FALLBACK_RULE_AUTO,
    )

internal fun CaptureAspect.toCameraXAspectRatio(): Int = when (this) {
    CaptureAspect.RATIO_4_3 -> AspectRatio.RATIO_4_3
    CaptureAspect.RATIO_16_9 -> AspectRatio.RATIO_16_9
}
