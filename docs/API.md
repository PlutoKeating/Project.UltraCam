# 模块接口契约（v2，与实现同步）

> 约束：这是**模块之间的公开契约**。实现变更不得悄悄改变这里的签名与语义；破坏性变更必须同时改本文件。
> 除界面层外，所有阻塞操作都必须在给定的调度器上执行，不允许在主线程做像素运算或磁盘 IO。

---

## core/model —— 纯数据与几何（无 Android 依赖，可在 JVM 单测）

```kotlin
data class ImageSize(val width: Int, val height: Int)          // aspect / isValid

enum class LayoutPreset { CORNER_PIP, TOP_BOTTOM, LEFT_RIGHT, FULL_BLEND }
enum class PipCorner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

data class CompositeLayout(
    val preset: LayoutPreset = CORNER_PIP,
    val secondaryScale: Float = 0.30f,      // 0.12..0.6，占画布宽度
    val corner: PipCorner = BOTTOM_RIGHT,
    val marginRatio: Float = 0.035f,        // 0..0.12，占画布宽度
    val cornerRadiusRatio: Float = 0.08f,   // 0..0.5，占小窗短边
    val borderWidthRatio: Float = 0.006f,   // 0..0.05，占小窗短边
    val borderColor: Int = 0xFFFFFFFF.toInt(),
    val primaryIsBack: Boolean = true,
    val blendOpacity: Float = 0.5f,
) {
    fun sanitized(): CompositeLayout
    companion object { val DEFAULT; val PRESET_ORDER: List<LayoutPreset> }
}
```

```kotlin
data class FloatRect(left, top, right, bottom)   // 归一化 0..1，左上原点
data class UvRect(u0, v0, u1, v1)
data class LayerPlan(dst: FloatRect, uv: UvRect, cornerRadiusPx: Float, borderWidthPx: Float, opacity: Float)
data class CompositePlan(canvas: ImageSize, primary: LayerPlan, secondary: LayerPlan?)

object CompositeGeometry {
    fun plan(layout: CompositeLayout, primarySize: ImageSize, secondarySize: ImageSize?): CompositePlan
    fun uvFor(dst: FloatRect, srcAspect: Float, canvas: ImageSize): UvRect
    fun coverUv(srcAspect: Float, dstAspect: Float): UvRect
    fun pipRectPx(layout: CompositeLayout, canvas: ImageSize, secondary: ImageSize): FloatRect
}
```

**语义**：画布永远等于主图尺寸；副图被安排进画幅内部；`uv` 采用 cover 裁切，不拉伸。

---

## core/camera

```kotlin
interface CameraCapabilityProbe { suspend fun probe(): CameraCapabilities }   // 幂等、结果缓存

data class CameraCapabilities(
    val hasBack: Boolean, val hasFront: Boolean,
    val concurrentPair: ConcurrentPair?,
    val supportsRealtimeEffect: Boolean,
    val supportsUltraHdr: Boolean, val supportsRaw: Boolean, val supportsHeif: Boolean,
    val cameras: List<CameraSummary>, val probeError: String? = null,
)
data class ConcurrentPair(backId, frontId, backMaxJpeg: ImageSize, frontMaxJpeg: ImageSize)

enum class CaptureMode { CONCURRENT, SEQUENTIAL, SINGLE_BACK }
enum class CaptureHint { DUAL_READY, SEQUENTIAL, SINGLE_ONLY, NO_CAMERA }
enum class LensRole { BACK, FRONT }
enum class FlashSetting { AUTO, ON, OFF }
enum class PreviewSlot { MAIN, PIP, COMPOSITE }

object CaptureModeNegotiator {
    fun negotiate(capabilities: CameraCapabilities, dualEnabled: Boolean): Negotiation
}
```

`CaptureModeNegotiator` 是降级阶梯的唯一裁决点：`CONCURRENT → SEQUENTIAL → SINGLE_BACK`。
`degradedFromConcurrent = true` 时界面**必须**说明原因。

```kotlin
class CameraController(context: Context, session: CameraSession) {
    val mode: CaptureMode; val primaryRole: LensRole; val activeCamera: Camera?
    suspend fun openPhoto(owner, host: CameraPreviewHost, mode: CaptureMode,
                          pair: ConcurrentPair?, layout: CompositeLayout, ultraHdr: Boolean = false): CaptureMode
    suspend fun bindLens(owner, host, role: LensRole)          // 顺序拍摄翻转镜头
    suspend fun captureBoth(flash: FlashSetting): RawCapturePair
    suspend fun captureOne(flash: FlashSetting): Shot
    suspend fun openVideo(owner, host, pair: ConcurrentPair?, layout: CompositeLayout): Boolean
    suspend fun startRecording(); suspend fun stopRecording(): Uri
    suspend fun updateComposition(layout: CompositeLayout)
    suspend fun release()
    fun setTorch(on: Boolean); fun setZoom(ratio: Float); fun focus(x: Float, y: Float)
}
```

**约束**

- 绑定/解绑只在主线程；`unbindAll()` 是进程级操作，只有 `CameraController` 与 `CameraSession` 调用。
- 并发绑定失败抛 `CaptureFailure(recoverable = true)`，调用方必须走降级，**不允许静默降级**。
- `captureBoth` 两路 `takePicture` 并行发起，单路超时 15 秒。
- `openVideo` 走 CameraX 合成模式：两个 `SingleCameraConfig` 共享同一个 `Preview` + `VideoCapture`，`CompositionSettings` 控制位置/缩放/圆角/描边。

```kotlin
class SessionWatchdog { fun watch(camera: Camera, onDegrade: (DegradeReason) -> Unit); fun stop() }
enum class DegradeReason { CAMERA_DEVICE_ERROR, PROVIDER_RESTART, FRAME_STALL, BIND_FAILED }

class RawCapturer { suspend fun captureDng(): ByteArray }   // Camera2Interop 抓 TotalCaptureResult → DngCreator

data class ManualRanges(isoMin, isoMax, shutterMinNanos, shutterMaxNanos, focusMaxDiopters, supported)
data class ManualSettings(enabled, iso, shutterNanos, focusDiopters)

class ManualController(context) {
    fun ranges(camera: Camera?): ManualRanges?                 // 从 CameraCharacteristics 读范围
    suspend fun apply(camera: Camera?, settings: ManualSettings)  // AE/AF 关闭，写 ISO/曝光/焦距
}
```

---

## core/style —— 风格模型与像素运算（无 Android 依赖）

```kotlin
data class StyleParams(presetId, intensity, tone, warmth, grain, texture, lutId, lutStrength) {
    fun sanitized(): StyleParams
    val preset: StylePreset
    val effectiveTexture: TextureMode
    val effectiveGrain: Float; val effectiveWarmth: Float
    companion object { val NEUTRAL }
}
enum class TextureMode { NONE, SOFT_SKIN, GLOW, FILM }
enum class TextureChoice { FOLLOW_PRESET, NONE, SOFT_SKIN, GLOW, FILM }
object StylePresets { val ALL: List<StylePreset>; fun byId(id: String): StylePreset; fun isBuiltIn(id: String): Boolean }
```

```kotlin
class StyleLook(presetId, curve: FloatArray(256), matrix: FloatArray(9),
                shadowTint, highlightTint, splitStrength, vignette, grain,
                texture, intensity, lut: CubeLut?, lutStrength)

object StyleComposer { fun compose(params: StyleParams, lut: CubeLut?): StyleLook }
object ToneCurve     { const val SIZE = 256; fun build(preset, params, size = SIZE): FloatArray }
object ColorMatrix   { fun build(preset, params): FloatArray; fun saturationMatrix(s: Float): FloatArray }
class CubeLut(size, data, id, title) { fun sample(r, g, b): FloatArray }        // 四面体插值
object CubeParser    { fun parse(text: String, id: String? = null): CubeLut }  // 仅 33³ / 65³
object StyleRasterizer { fun apply(source: IntArray, width: Int, height: Int, look: StyleLook): IntArray }
```

**渲染顺序**（GPU 与 CPU 一致，唯一的实现就是这一份）：分离色调 → 颜色矩阵 → 曲线 → 3D LUT → 质感 → 暗角 → 颗粒 → 按强度与原片混合。

```kotlin
interface StyleRepository {
    fun presets(): List<StylePreset>
    fun lut(id: String?): CubeLut?
    fun importedLuts(): List<LutEntry>
    suspend fun importCube(source: CubeSource): LutEntry
    fun deleteImported(id: String)
}
interface CubeSource { val displayName: String; suspend fun readText(): String }
```

---

## core/render

```kotlin
object PixelCompositor {
    fun render(primary: IntArray, primarySize: ImageSize,
               secondary: IntArray?, secondarySize: ImageSize?,
               plan: CompositePlan, borderColor: Int,
               backgroundColor: Int = 0xFF000000.toInt()): IntArray
}

class ImagePipeline(styleRepository: StyleRepository) {
    suspend fun render(primaryJpeg: ByteArray, secondaryJpeg: ByteArray?,
                       primaryIsBack: Boolean, layout: CompositeLayout, style: StyleParams,
                       capturedAtMillis: Long, mirrorFront: Boolean = true,
                       watermarkText: String? = null, maxLongSide: Int = MAX_LONG_SIDE): RenderOutput
    suspend fun render(pair: RawCapturePair, layout, style, mirrorFront, watermarkText): RenderOutput
    suspend fun renderSingle(jpeg, role, layout, style, capturedAtMillis, ...): RenderOutput
    companion object { const val MAX_LONG_SIDE = 2560 }
}
data class RenderOutput(jpeg: ByteArray, width: Int, height: Int, sidecar: CaptureSidecar)

object JpegIo           { fun decode(bytes, maxLongSide, mirrorHorizontally): Bitmap; fun encode(bitmap, quality): ByteArray }
object PreviewGrade     { fun colorMatrix(look: StyleLook): ColorMatrix? }   // 取景近似
object WatermarkPainter { fun paint(bitmap: Bitmap, text: String) }
```

**约束**：`ImagePipeline.render` 全部在 `Dispatchers.Default` 执行，不落中间文件；输出长边默认 2560（约 300 万像素），原图字节原样保留。

---

## core/gallery & core/storage

```kotlin
data class CaptureSidecar(version, capturedAtMillis, style, layout, width, height, hasSecondary, lensLabel)
object SidecarCodec { fun encode(sidecar): String; fun decode(text): CaptureSidecar }   // 版本不符/坏 JSON 抛 SidecarFormatException

class CaptureStorage(context) {
    fun newCaptureId(): String
    fun saveOriginals(captureId, primary: ByteArray, secondary: ByteArray?): File
    fun saveSidecar(captureId, sidecar); fun loadOriginals(captureId): CaptureOriginals?
    fun loadSidecar(captureId): CaptureSidecar?; fun delete(captureId); fun totalBytes(): Long
}

class MediaStoreGallery(context) {
    suspend fun savePhoto(jpeg, captureId, sidecar): Uri          // Pictures/UltraCam，IS_PENDING
    suspend fun saveRaw(dng, captureId): Uri                      // DCIM/UltraCam，image/x-adobe-dng
    suspend fun items(limit = 400): List<GalleryItem>
    suspend fun loadBitmap(uri, maxSize): Bitmap?; suspend fun loadThumbnail(uri, size): Bitmap?
    suspend fun captureIdOf(uri): String?                          // 读 EXIF UserComment
    suspend fun delete(uri)
}

class AppSettings(context) { val snapshot: StateFlow<SettingsSnapshot>; fun update(transform) }
class FileStyleRepository(context) : StyleRepository
object StyleStripEntries {                                   // 风格条 = 10 款内置 + 导入的 .cube
    fun build(repository: StyleRepository): List<StylePreset>
    fun paramsFor(entryId: String, current: StyleParams): StyleParams
    fun entryIdOf(params: StyleParams): String
}
class HeifExporter(context) { suspend fun export(bitmap: Bitmap): Uri }   // HEVC + MediaMuxer(HEIF)
```

**MediaStore 约定**：成片写 `Pictures/UltraCam/`，RAW 写 `DCIM/UltraCam/`；两者都用 `IS_PENDING` 占位，写完再置 0。只读写自己写入的媒体，因此不需要 `READ_MEDIA_IMAGES`。

---

## feature/*

| 模块 | 职责 | 关键状态 |
|---|---|---|
| `feature/capture` | 取景、快门、版式、风格条、翻转引导、录制、RAW | `CaptureUiState`（不可变快照）+ `SequentialStage` |
| `feature/gallery` | 相册栅格、详情、再编辑、分享、删除 | `GalleryUiState` / `DetailUiState` |
| `feature/capabilities` | 设备能力报告 | `CapabilityUiState` |
| `feature/settings` | 设置开关 | `SettingsSnapshot` |

界面层不得直接 import CameraX 类型，只能通过 `CameraPreviewHost`（返回 `PreviewView`）与 `CameraController` 交互。
