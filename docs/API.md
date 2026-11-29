# 模块接口契约（v0 提案）

> 约束：这是**模块之间的公开契约**，实现变更不得改变这里的签名与语义；新增能力用新接口。
> 所有 public API 默认在主线程不可直接调用（除界面层），阻塞操作必须在给定 dispatcher 上。

---

## core/camera

### `CameraCapability`

```kotlin
data class ConcurrentPair(
    val primary: CameraInfo,     // 后置
    val secondary: CameraInfo,   // 前置
    val maxPrimarySize: Size,    // 期望 1920x1440
    val maxSecondarySize: Size,  // 可能仅 640x480
)

data class CameraCapabilities(
    val hasFront: Boolean,
    val hasBack: Boolean,
    val concurrentPair: ConcurrentPair?,   // null = 本机不支持前后并发
    val supportsRealtimeEffect: Boolean,   // GLES3 + CameraEffect 可用
    val supportsUltraHdr: Boolean,
    val supportsHeif: Boolean,
)

interface CameraCapabilityProbe {
    /** 幂等、可缓存；首次调用会触发相机枚举，禁止在主线程调用。 */
    suspend fun probe(): CameraCapabilities
}
```

### `DualCaptureController`

```kotlin
sealed interface CaptureMode {
    data object Concurrent : CaptureMode
    data object Sequential : CaptureMode
    data object SingleBack : CaptureMode
}

interface DualCaptureController {
    /** 绑定取景；返回实际生效的模式（可能低于请求级别）。 */
    suspend fun bind(owner: LifecycleOwner, host: PreviewHost, mode: CaptureMode): CaptureMode

    /** 拍照；返回两路原图 + 生效布局快照。失败抛 CaptureFailure，不返回半成品。 */
    suspend fun capture(layout: CompositeLayout, style: StyleParams): RawCapturePair

    /** 视频：开始/停止；期间通过 updateLayout 实时改构图。 */
    suspend fun startRecording(layout: CompositeLayout, style: StyleParams)
    suspend fun updateLayout(layout: CompositeLayout)
    suspend fun stopRecording(): RecordingResult

    suspend fun unbind()
}

data class RawCapturePair(
    val primaryJpeg: ByteArray,
    val secondaryJpeg: ByteArray?,
    val primarySize: Size,
    val secondarySize: Size?,
    val capturedAtMillis: Long,
)

class CaptureFailure(message: String, cause: Throwable?, val recoverable: Boolean) : Exception(message, cause)
```

**约束**：

- `bind()` 返回的模式与请求不一致时，调用方必须把差异呈现给用户（不允许静默降级）。
- `capture()` 在 `Sequential` 模式下会经历两次曝光，UI 由调用方负责引导。
- `RawCapturePair.secondaryJpeg == null` 只在 `SingleBack` 模式出现。

### `SessionWatchdog`

```kotlin
interface SessionWatchdog {
    fun start(onDegrade: (reason: DegradeReason) -> Unit)
    fun stop()
}

enum class DegradeReason { CAMERA_DEVICE_ERROR, PROVIDER_RESTART, FRAME_STALL, BIND_FAILED }
```

## core/imaging

### `CompositeRenderer`

```kotlin
interface CompositeRenderer {
    /** 合成两路原图为最终画面（GPU，输出 Bitmap 或直接编码）。 */
    suspend fun render(pair: RawCapturePair, layout: CompositeLayout, style: StyleParams): RenderedImage
}

data class CompositeLayout(
    val preset: LayoutPreset,            // CORNER_PIP / TOP_BOTTOM / LEFT_RIGHT / FULL_BLEND
    val secondaryScale: Float,           // 0.15..0.6
    val secondaryAnchor: Anchor,         // TL/TR/BL/BR + 归一化偏移
    val cornerRadiusRatio: Float,        // 0..0.5
    val borderWidthRatio: Float,         // 0..0.05
    val borderColor: Int,
    val primaryIsBack: Boolean,          // 主次互换
)
```

### `StyleEngine`

```kotlin
interface StyleEngine {
    fun apply(source: Bitmap, params: StyleParams, lut: StyleLut?): Bitmap
    /** 供预览管线复用的 GL 程序描述；参数变化不重建程序，只更新 uniform。 */
    fun glProgram(params: StyleParams): StyleProgram
}
```

## core/style

### `StyleRepository`

```kotlin
interface StyleRepository {
    fun presets(): List<StylePreset>
    fun lut(id: String): StyleLut?            // 内置 .cube
    suspend fun importCube(uri: Uri): StyleLut // 校验格式与尺寸（必须 33 或 65）
    fun encode(params: StyleParams): String    // sidecar JSON
    fun decode(json: String): StyleParams
}
```

## core/gallery

### `GalleryRepository`

```kotlin
interface GalleryRepository {
    /** 写入成品；sidecar 与原图一起入库，返回 MediaStore uri。 */
    suspend fun saveRendered(image: RenderedImage, params: StyleParams, layout: CompositeLayout): Uri

    /** 原图 + 参数分离入库，用于事后重排/再调色。 */
    suspend fun saveOriginals(pair: RawCapturePair, params: StyleParams, layout: CompositeLayout): Uri

    suspend fun reEdit(uri: Uri, params: StyleParams, layout: CompositeLayout): Uri
    suspend fun delete(uri: Uri)
}
```

## feature/*

- 只允许依赖上面的 core 接口，不得直接 import CameraX 类型。
- 每个 feature 一个 `ViewModel`，状态为不可变 `UiState`，副作用通过 `UiEvent` 单向下发。
