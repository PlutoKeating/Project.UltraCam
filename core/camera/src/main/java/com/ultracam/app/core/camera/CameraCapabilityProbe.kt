package com.ultracam.app.core.camera

import android.app.ActivityManager
import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import com.ultracam.app.core.model.CameraCapabilities
import com.ultracam.app.core.model.CameraSummary
import com.ultracam.app.core.model.ConcurrentPair
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LensRole
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

interface CameraCapabilityProbe {
    /** 幂等、可缓存；首次调用会触发相机枚举。失败结果不会永久缓存。 */
    suspend fun probe(): CameraCapabilities

    /** 清除缓存并重新探测；能力页的“重试”入口走这里。 */
    suspend fun refresh(): CameraCapabilities
}

/**
 * 基于 CameraX / Camera2 的能力探测。
 *
 * 并发前后摄是设备可选能力：只有 [ProcessCameraProvider.availableConcurrentCameraInfos]
 * 里真的存在「后置 + 前置」的组合，才认为本机支持同拍。
 *
 * 声明与验证严格分开：RAW/JPEG_R 的 HAL 声明只产生 DECLARED；只有 API 35+
 * 的精确会话查询或真实并发绑定才能把对应格式提升为 VERIFIED。
 */
@OptIn(ExperimentalCamera2Interop::class)
class CameraXCapabilityProbe(
    private val context: Context,
    private val session: CameraSession,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
    /** HEIF 导出真实可用性；由 app 注入 HEIF 编码器/解码器门控的结论。 */
    private val heifExportAvailable: () -> Boolean = ::platformHeifExportAvailable,
) : CameraCapabilityProbe {

    private val cameraManager: CameraManager? = context.getSystemService(CameraManager::class.java)
    private val concurrentFormatProbe = ConcurrentFormatProbe(context)
    private val cache = CapabilityCachePolicy()
    private val mutex = Mutex()

    override suspend fun probe(): CameraCapabilities {
        cache.cached()?.let { return publish(withRuntimeVerification(it)) }
        return mutex.withLock {
            cache.cached()?.let { return@withLock publish(withRuntimeVerification(it)) }
            withContext(ioDispatcher) {
                val result = try {
                    buildCapabilities(session.provider())
                } catch (throwable: Throwable) {
                    CameraCapabilities.EMPTY.copy(
                        probeError = throwable.message ?: throwable.javaClass.simpleName,
                    )
                }
                cache.record(result)
                publish(withRuntimeVerification(result))
            }
        }
    }

    override suspend fun refresh(): CameraCapabilities {
        cache.invalidate()
        return probe()
    }

    private fun publish(capabilities: CameraCapabilities): CameraCapabilities {
        val error = capabilities.probeError
        if (error == null) {
            CameraCapabilityState.publish(capabilities)
        } else {
            // 失败不覆盖上一份可用矩阵，避免瞬态失败把设置开关静默禁用。
            CameraCapabilityState.publishError(error)
        }
        return capabilities
    }

    private fun withRuntimeVerification(capabilities: CameraCapabilities): CameraCapabilities {
        val pair = capabilities.concurrentPair ?: return capabilities
        if (!ConcurrentVerificationRegistry.isVerified(pair)) return capabilities
        return CapabilityPolicy.promoteConcurrentVerified(capabilities)
    }

    private fun buildCapabilities(provider: ProcessCameraProvider): CameraCapabilities {
        val infos = provider.availableCameraInfos
        val summaries = infos.mapNotNull { info -> summaryOf(info) }
        val hasBack = infos.any { it.lensFacingOrNull() == CameraSelector.LENS_FACING_BACK }
        val hasFront = infos.any { it.lensFacingOrNull() == CameraSelector.LENS_FACING_FRONT }

        val pair = findConcurrentPair(provider, infos)
        val backInfo = infos.firstOrNull { it.lensFacingOrNull() == CameraSelector.LENS_FACING_BACK }
        val frontInfo = infos.firstOrNull { it.lensFacingOrNull() == CameraSelector.LENS_FACING_FRONT }
        val backCharacteristics = backInfo?.let { characteristicsOf(it) }
        val frontCharacteristics = frontInfo?.let { characteristicsOf(it) }
        val pairBackCharacteristics = pair?.let { characteristicsOfId(it.backId) }
        val pairFrontCharacteristics = pair?.let { characteristicsOfId(it.frontId) }

        // 单摄格式按默认后置相机判定（RawCapturer / HDR 单摄走这条路径）；
        // 并发格式要求前后两台都声明，缺一台只影响并发，不否定单摄。
        val rawDeclared = hasOutputSizes(backCharacteristics, ImageFormat.RAW_SENSOR)
        val concurrentRawDeclared = pair != null &&
            hasOutputSizes(pairBackCharacteristics, ImageFormat.RAW_SENSOR) &&
            hasOutputSizes(pairFrontCharacteristics, ImageFormat.RAW_SENSOR)
        val jpegRSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        val backJpegRDeclared = jpegRSupported &&
            hasOutputSizes(backCharacteristics, ImageFormat.JPEG_R)
        val frontJpegRDeclared = jpegRSupported &&
            hasOutputSizes(frontCharacteristics, ImageFormat.JPEG_R)
        val jpegRDeclared = backJpegRDeclared
        val concurrentJpegRDeclared = jpegRSupported &&
            pair != null &&
            hasOutputSizes(pairBackCharacteristics, ImageFormat.JPEG_R) &&
            hasOutputSizes(pairFrontCharacteristics, ImageFormat.JPEG_R)
        val heifExport = heifExportAvailable()

        val sessionQueryAvailable = pair != null && concurrentFormatProbe.queryAvailable(pair)
        val query = pair?.let { currentPair ->
            if (sessionQueryAvailable) {
                concurrentFormatProbe.query(
                    currentPair,
                    CapabilityPolicy.concurrentJpegSize(currentPair),
                )
            } else {
                ConcurrentQueryResult.UNAVAILABLE
            }
        } ?: ConcurrentQueryResult.UNAVAILABLE
        val evidence = CapabilityEvidence(
            sdkInt = Build.VERSION.SDK_INT,
            rawSizesDeclared = rawDeclared,
            jpegRSizesDeclared = jpegRDeclared,
            heifExportAvailable = heifExport,
            concurrentPairDeclared = pair != null,
            backMaxJpeg = pair?.backMaxJpeg,
            frontMaxJpeg = pair?.frontMaxJpeg,
            concurrentRawSizesDeclared = concurrentRawDeclared,
            concurrentJpegRSizesDeclared = concurrentJpegRDeclared,
            sessionQueryAvailable = sessionQueryAvailable,
            concurrentJpegAccepted = query.jpeg,
            concurrentRawAccepted = query.raw,
            concurrentUltraHdrAccepted = query.ultraHdr,
            concurrentBindSucceeded = pair != null && ConcurrentVerificationRegistry.isVerified(pair),
        )
        val matrix = CapabilityPolicy.evaluate(evidence)

        return CameraCapabilities(
            hasBack = hasBack,
            hasFront = hasFront,
            concurrentPair = pair,
            supportsRealtimeEffect = supportsRealtimeEffect(context),
            supportsUltraHdr = jpegRDeclared,
            supportsRaw = rawDeclared,
            supportsHeif = heifExport,
            cameras = summaries,
            formats = matrix.formats,
            concurrentJpegSize = matrix.concurrentJpegSize,
            concurrentVerified = matrix.concurrentVerified,
            ultraHdrRoles = buildSet {
                if (backJpegRDeclared) add(LensRole.BACK)
                if (frontJpegRDeclared) add(LensRole.FRONT)
            },
        )
    }

    private fun findConcurrentPair(
        provider: ProcessCameraProvider,
        infos: List<CameraInfo>,
    ): ConcurrentPair? {
        val combinations = provider.availableConcurrentCameraInfos
        if (combinations.isEmpty()) return null
        for (combination in combinations) {
            if (combination.size < 2) continue
            val back = combination.firstOrNull { it.lensFacingOrNull() == CameraSelector.LENS_FACING_BACK }
                ?: continue
            val front = combination.firstOrNull { it.lensFacingOrNull() == CameraSelector.LENS_FACING_FRONT }
                ?: continue
            if (!infos.contains(back) || !infos.contains(front)) continue
            val backId = try {
                Camera2CameraInfo.from(back).cameraId
            } catch (throwable: Throwable) {
                continue
            }
            val frontId = try {
                Camera2CameraInfo.from(front).cameraId
            } catch (throwable: Throwable) {
                continue
            }
            if (backId.isBlank() || frontId.isBlank() || backId == "unknown" || frontId == "unknown") continue
            if (backId == frontId) continue
            return ConcurrentPair(
                backId = backId,
                frontId = frontId,
                backMaxJpeg = maxJpegSize(characteristicsOf(back)),
                frontMaxJpeg = maxJpegSize(characteristicsOf(front)),
            )
        }
        return null
    }

    private fun summaryOf(info: CameraInfo): CameraSummary? {
        val characteristics = characteristicsOf(info) ?: return null
        val facing = info.lensFacingOrNull() ?: return null
        return CameraSummary(
            cameraId = cameraIdOf(info),
            lensFacing = facingLabel(facing),
            maxJpegSize = maxJpegSize(characteristics),
            focalLengthsMm = characteristics
                .get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                ?.toList()
                .orEmpty(),
            hardwareLevel = hardwareLevelLabel(
                characteristics.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL),
            ),
        )
    }

    private fun characteristicsOf(info: CameraInfo): CameraCharacteristics? = try {
        val id = Camera2CameraInfo.from(info).cameraId
        cameraManager?.getCameraCharacteristics(id)
    } catch (throwable: Throwable) {
        null
    }

    private fun characteristicsOfId(cameraId: String): CameraCharacteristics? = try {
        cameraManager?.getCameraCharacteristics(cameraId)
    } catch (throwable: Throwable) {
        null
    }

    private fun cameraIdOf(info: CameraInfo): String = try {
        Camera2CameraInfo.from(info).cameraId
    } catch (throwable: Throwable) {
        "unknown"
    }

    private fun maxJpegSize(characteristics: CameraCharacteristics?): ImageSize {
        val map = characteristics?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?: return ImageSize.UNKNOWN
        return largest(map, ImageFormat.JPEG)
    }

    private fun largest(map: StreamConfigurationMap, format: Int): ImageSize {
        val sizes = map.getOutputSizes(format) ?: return ImageSize.UNKNOWN
        val biggest = sizes.maxByOrNull { it.width.toLong() * it.height } ?: return ImageSize.UNKNOWN
        return ImageSize(biggest.width, biggest.height)
    }

    private fun hasOutputSizes(characteristics: CameraCharacteristics?, format: Int): Boolean {
        val map = characteristics?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return false
        return !map.getOutputSizes(format).isNullOrEmpty()
    }

    private fun supportsRealtimeEffect(context: Context): Boolean {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return false
        return activityManager.deviceConfigurationInfo.reqGlEsVersion >= 0x30000
    }

    private fun facingLabel(facing: Int): String = when (facing) {
        CameraSelector.LENS_FACING_BACK -> "BACK"
        CameraSelector.LENS_FACING_FRONT -> "FRONT"
        else -> "EXTERNAL"
    }

    private fun hardwareLevelLabel(level: Int?): String = when (level) {
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
        else -> "UNKNOWN"
    }

    private fun CameraInfo.lensFacingOrNull(): Int? = try {
        lensFacing
    } catch (throwable: Throwable) {
        null
    }
}

private const val HEIC_MIME = "image/heic"

/** 未注入 app 级门控时的独立检查：编码器与解码器缺一不可。 */
private fun platformHeifExportAvailable(): Boolean =
    hevcEncoderAvailable() && heicDecoderAvailable()

private fun hevcEncoderAvailable(): Boolean = try {
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
        info.isEncoder && info.supportedTypes.any {
            it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true)
        }
    }
} catch (throwable: Throwable) {
    false
}

private fun heicDecoderAvailable(): Boolean = try {
    ImageDecoder.isMimeTypeSupported(HEIC_MIME)
} catch (throwable: Throwable) {
    false
}
