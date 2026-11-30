package com.ultracam.app.core.gallery

import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.LayoutPreset
import com.ultracam.app.core.model.PipCorner
import com.ultracam.app.core.model.StyleParams
import com.ultracam.app.core.model.StylePresets
import com.ultracam.app.core.model.TextureChoice
import org.json.JSONException
import org.json.JSONObject

/**
 * 与原图放在一起的 sidecar。有了它，成片可以事后改风格、改版式，
 * 而不必把参数烘死在 JPEG 里。
 */
data class CaptureSidecar(
    val version: Int = CURRENT_VERSION,
    val capturedAtMillis: Long,
    val style: StyleParams,
    val layout: CompositeLayout,
    val width: Int,
    val height: Int,
    val hasSecondary: Boolean,
    val lensLabel: String,
    /** 拍摄时实际用于前置的镜像设置；v1 原图解码为 true。 */
    val mirrorFront: Boolean = true,
    /** 拍摄时实际烘焙的水印文案；v1 原图解码为 null。 */
    val watermarkText: String? = null,
) {
    companion object {
        const val CURRENT_VERSION = 2
        const val LEGACY_VERSION = 1
    }
}

class SidecarFormatException(message: String) : IllegalArgumentException(message)

object SidecarCodec {

    fun encode(sidecar: CaptureSidecar): String {
        val root = JSONObject()
        root.put("version", sidecar.version)
        root.put("capturedAtMillis", sidecar.capturedAtMillis)
        root.put("width", sidecar.width)
        root.put("height", sidecar.height)
        root.put("hasSecondary", sidecar.hasSecondary)
        root.put("lens", sidecar.lensLabel)
        root.put("mirrorFront", sidecar.mirrorFront)
        sidecar.watermarkText?.let { root.put("watermarkText", it) }
        root.put("style", encodeStyle(sidecar.style))
        root.put("layout", encodeLayout(sidecar.layout))
        return root.toString(2)
    }

    fun decode(text: String): CaptureSidecar {
        val root = try {
            JSONObject(text)
        } catch (error: JSONException) {
            throw SidecarFormatException("sidecar 不是合法 JSON：${error.message}")
        }
        val version = root.optInt("version", 0)
        if (version <= 0 || version > CaptureSidecar.CURRENT_VERSION) {
            throw SidecarFormatException("不支持的 sidecar 版本：$version")
        }
        // v1 没有这两个字段；即使文件里混入了同名键，也按当时的默认值解释。
        val hasMirrorFields = version > CaptureSidecar.LEGACY_VERSION
        val mirrorFront = if (hasMirrorFields) root.optBoolean("mirrorFront", true) else true
        val watermarkText = if (hasMirrorFields) {
            root.optString("watermarkText", "").ifEmpty { null }
        } else {
            null
        }
        return CaptureSidecar(
            version = version,
            capturedAtMillis = root.optLong("capturedAtMillis", 0L),
            width = root.optInt("width", 0),
            height = root.optInt("height", 0),
            hasSecondary = root.optBoolean("hasSecondary", false),
            lensLabel = root.optString("lens", "back"),
            mirrorFront = mirrorFront,
            watermarkText = watermarkText,
            style = decodeStyle(root.optJSONObject("style")),
            layout = decodeLayout(root.optJSONObject("layout")),
        )
    }

    fun encodeStyle(params: StyleParams): JSONObject = JSONObject().apply {
        put("presetId", params.presetId)
        put("intensity", params.intensity.toDouble())
        put("tone", params.tone.toDouble())
        put("warmth", params.warmth.toDouble())
        put("grain", params.grain.toDouble())
        put("texture", params.texture.name)
        params.lutId?.let { put("lutId", it) }
        put("lutStrength", params.lutStrength.toDouble())
    }

    fun decodeStyle(json: JSONObject?): StyleParams {
        if (json == null) return StyleParams()
        val presetId = json.optString("presetId", StylePresets.NATURAL_ID)
        val texture = runCatching { TextureChoice.valueOf(json.optString("texture", "FOLLOW_PRESET")) }
            .getOrDefault(TextureChoice.FOLLOW_PRESET)
        return StyleParams(
            presetId = if (StylePresets.isBuiltIn(presetId)) presetId else StylePresets.NATURAL_ID,
            intensity = json.optDouble("intensity", 0.85).toFloat(),
            tone = json.optDouble("tone", 0.0).toFloat(),
            warmth = json.optDouble("warmth", 0.0).toFloat(),
            grain = json.optDouble("grain", 0.0).toFloat(),
            texture = texture,
            lutId = json.optString("lutId", "").ifEmpty { null },
            lutStrength = json.optDouble("lutStrength", 1.0).toFloat(),
        ).sanitized()
    }

    fun encodeLayout(layout: CompositeLayout): JSONObject = JSONObject().apply {
        put("preset", layout.preset.name)
        put("secondaryScale", layout.secondaryScale.toDouble())
        put("corner", layout.corner.name)
        put("marginRatio", layout.marginRatio.toDouble())
        put("cornerRadiusRatio", layout.cornerRadiusRatio.toDouble())
        put("borderWidthRatio", layout.borderWidthRatio.toDouble())
        put("borderColor", layout.borderColor)
        put("primaryIsBack", layout.primaryIsBack)
        put("blendOpacity", layout.blendOpacity.toDouble())
    }

    fun decodeLayout(json: JSONObject?): CompositeLayout {
        if (json == null) return CompositeLayout.DEFAULT
        val preset = runCatching { LayoutPreset.valueOf(json.optString("preset", "CORNER_PIP")) }
            .getOrDefault(LayoutPreset.CORNER_PIP)
        val corner = runCatching { PipCorner.valueOf(json.optString("corner", "BOTTOM_RIGHT")) }
            .getOrDefault(PipCorner.BOTTOM_RIGHT)
        return CompositeLayout(
            preset = preset,
            secondaryScale = json.optDouble("secondaryScale", 0.30).toFloat(),
            corner = corner,
            marginRatio = json.optDouble("marginRatio", 0.035).toFloat(),
            cornerRadiusRatio = json.optDouble("cornerRadiusRatio", 0.08).toFloat(),
            borderWidthRatio = json.optDouble("borderWidthRatio", 0.006).toFloat(),
            borderColor = json.optInt("borderColor", 0xFFFFFFFF.toInt()),
            primaryIsBack = json.optBoolean("primaryIsBack", true),
            blendOpacity = json.optDouble("blendOpacity", 0.5).toFloat(),
        ).sanitized()
    }
}
