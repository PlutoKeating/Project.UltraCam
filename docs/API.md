# 模块接口契约（v3，与多模块实现同步）

> 约束：这是**模块之间的公开契约**。实现变更不得悄悄改变这里的签名与语义；破坏性变更必须同时改本文件。
> 除界面层外，所有阻塞操作都必须在给定的调度器上执行，不允许在主线程做像素运算或磁盘 IO。

## Gradle 模块与归属

| Gradle 模块 | Kotlin 包 / namespace | 公开边界 |
|---|---|---|
| `:app` | `com.ultracam.app` | `UltraCamApplication`、`MainActivity`、导航与 `AppGraph` 组装 |
| `:core:model` | `com.ultracam.app.core.model` | 跨模块 DTO、几何、风格参数、相机模型、设置快照 |
| `:core:style` | `com.ultracam.app.core.style` | 曲线/LUT/合成/渲染与 `StyleRepository` |
| `:core:gallery` | `com.ultracam.app.core.gallery` | `CaptureSidecar` 与 `SidecarCodec` |
| `:core:camera` | `com.ultracam.app.core.camera` | 能力探测、相机控制、RAW 与手动参数 |
| `:core:render` | `com.ultracam.app.core.render` | CPU 像素管线、JPEG、预览近似与水印 |
| `:core:storage` | `com.ultracam.app.core.storage` | 设置、原图、MediaStore、LUT 文件与 HEIF |
| `:core:ui` | `com.ultracam.app.core.ui`（R）/ `com.ultracam.app.ui.*`（组件） | 共享资源、主题、设计令牌与 Compose 组件 |
| `:feature:capture` | `com.ultracam.app.feature.capture` | 取景、拍摄、风格条、版式与录制 |
| `:feature:gallery` | `com.ultracam.app.feature.gallery` | 相册、详情、再编辑、分享与删除 |
| `:feature:settings` | `com.ultracam.app.feature.settings` | 设置开关与 `.cube` 导入 |
| `:feature:capabilities` | `com.ultracam.app.feature.capabilities` | 设备能力报告 |

依赖方向与直接项目依赖见 [ARCHITECTURE.md §3](ARCHITECTURE.md#3-分层与模块)。feature 不依赖 `app`，`core/*` 不依赖 feature。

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
data class StylePreset(id, nameZh, nameEn, tagZh, tagEn, /* 固定观感参数 */)
object StylePresets { val ALL: List<StylePreset>; fun byId(id: String): StylePreset; fun isBuiltIn(id: String): Boolean }

data class SettingsSnapshot(
    dualCaptureEnabled: Boolean = true, mirrorFront: Boolean = true,
    gridEnabled: Boolean = false, watermarkEnabled: Boolean = false,
    watermarkText: String = "UltraCam", exportHeif: Boolean = false,
    ultraHdrPreferred: Boolean = false, keepOriginals: Boolean = true,
    flashMode: String = "OFF",
)
```

```kotlin
data class RoleOriginals(val backJpeg: ByteArray, val frontJpeg: ByteArray?) {
    fun effectivePrimaryIsBack(primaryIsBack: Boolean): Boolean   // 前置缺失时只能是后置
    fun ordered(primaryIsBack: Boolean): Pair<ByteArray, ByteArray?>
    fun mirrorFlags(primaryIsBack: Boolean, mirrorFront: Boolean): Pair<Boolean, Boolean>
}
```

**语义**：原图按 `BACK` / `FRONT` 角色保存，版式只决定输入顺序，不改变角色；后置永不镜像，前置仅在 `mirrorFront` 时镜像。单图（前置缺失）始终把后置当作主图。

```kotlin
enum class CaptureFormat { JPEG, RAW, ULTRA_HDR, HEIF }
enum class CapabilityLevel { DECLARED, VERIFIED, UNVERIFIED, UNSUPPORTED }
data class FormatCapability(val level: CapabilityLevel, val reason: String?)  // reason 为 CapabilityReason 名
```

相机 DTO 同样归属 `core:model`：`CameraCapabilities`、`CameraSummary`、`ConcurrentPair`、`CameraIds`、`Negotiation`、`CaptureMode`、`CaptureHint`、`LensRole`、`DegradeReason`、`Shot`、`CapturePairResult`、`RawCapturePair`、`RawCameraTarget`、`RawCaptureResult`。这样 `core:render` 无需反向依赖 `core:camera`。`CameraCapabilities.ultraHdrRoles` 记录默认后置/前置各自是否声明 JPEG_R；聚合的 `formats[ULTRA_HDR]` 不能代替它。

**格式能力矩阵**（`CameraCapabilities.formats` 的裁决语义）：

| 等级 | 含义 | 界面/门控 |
|---|---|---|
| `VERIFIED` | 对应格式通过整对 Camera2 配置查询；并发 JPEG 也可由实际并发照片绑定成功确认 | 仅允许已验证组合，不跨格式推广 |
| `DECLARED` | HAL 声明但尚未在本机验证 | 允许普通路径；并发高阶格式仍需精确查询 |
| `UNVERIFIED` | 声明存在，但整对查询被拒或无有效结果 | 不启用对应的并发高级格式 |
| `UNSUPPORTED` | 声明缺失或编码器不存在 | 禁用入口并给出原因码 |

- `ConcurrentFormatProbe` 使用 Camera2 整对查询（平台 API 30+，项目 minSdk 33），按真实相机 ID、同一格式和各自可用尺寸组合探测。RAW_SENSOR 与 JPEG_R 分别判定；JPEG_R 需 API 34+。
- 单摄与顺序拍摄按镜头角色声明门控；并发高级格式还要求该格式为 `VERIFIED`。未通过并发 JPEG_R 的设备使用普通 JPEG 并给出 HDR 原因。
- HEIF 同时要求系统存在 HEVC 编码器且 `ImageDecoder` 支持 `image/heic`；任一缺失即 `UNSUPPORTED`，设置页与能力报告共用同一结论。
- 模拟器或单台设备的探测结果不能升级为其他机型的 `VERIFIED`。
- 配置查询不验证成片内容；DNG 仍需匹配元数据，JPEG_R 仍需在实收字节中检查增益图。

```kotlin
data class RawCameraTarget(val cameraId: String, val role: LensRole)
data class RawCaptureResult(val dng: ByteArray, val cameraId: String, val role: LensRole,
                            val timestampNanos: Long, val size: ImageSize)
```

**语义**：`cameraId` 必须是能力探测得到的真实相机 ID；`timestampNanos` 是 ImageProxy 携带的 `SENSOR_TIMESTAMP`，DNG 只用该时间戳精确匹配的 `TotalCaptureResult` 封装。

录像 DTO 同样归属 `core:model`：

```kotlin
data class RecordingMetadata(val captureId: String, val capturedAtMillis: Long, val width: Int, val height: Int, val hasAudio: Boolean)
data class PartialRecording(val captureId: String, val file: File)
enum class RecoveryState { PUBLISHED, READY, CORRUPT }
data class RecordingRecovery(val captureId: String, val file: File?, val state: RecoveryState)
data class VideoPlaybackInfo(val width: Int, val height: Int)
interface VideoPlaybackInspector { fun inspect(file: File): VideoPlaybackInfo? }   // null = 不可播放
```

**语义**：`READY` 表示文件已保留但发布重试失败；`CORRUPT` 指向隔离后的 `.corrupt` 文件，不静默删除。

```kotlin
sealed interface CapturePairResult {
    data class Both(val primary: Shot, val secondary: Shot) : CapturePairResult
    data class PrimaryOnly(val primary: Shot) : CapturePairResult
    data class SecondaryOnly(val secondary: Shot) : CapturePairResult
    data object Failed : CapturePairResult
}
```

**语义**：单路失败时成功帧必须保留，由界面按单图落盘并说明原因；`Both` 保留两张，继续走合成。

```kotlin
enum class CaptureAspect { RATIO_4_3, RATIO_16_9 }   // CameraX 公开 API 只能表达这两档
data class CaptureResolution(val back: ImageSize, val front: ImageSize?) {
    fun forRole(role: LensRole): ImageSize            // 前置能力未知时回退到 FALLBACK
    fun aspectForRole(role: LensRole): CaptureAspect  // 与 forRole 同一尺寸推导
}
object CaptureResolutionPolicy {
    const val CONCURRENT_MAX_WIDTH = 1920
    const val CONCURRENT_MAX_HEIGHT = 1440
    val FALLBACK: ImageSize                     // 1920×1440
    fun resolve(mode: CaptureMode, pair: ConcurrentPair?, cameras: List<CameraSummary>,
                backId: String? = null, frontId: String? = null): CaptureResolution
    fun standardAspectFor(size: ImageSize): CaptureAspect
}
```

**语义**：并发每路按 `min(1920/w, 1440/h)` 等比例收进 1920×1440，绝不改变宽高比、也不超过任一边，
因此 16:9 的 pair 得到 1920×1080 而不是 1920×1440；单摄与顺序拍摄取对应
`CameraSummary.maxJpegSize`（顺序两路各自计算，成片长边由 `ImagePipeline.MAX_LONG_SIDE = 2560`
另行夹取）；`CameraSummary` 缺失或 `maxJpegSize` 无效时回退到 `FALLBACK`（1920×1440），不猜测传感器
能力。`backId`/`frontId` 是 CameraX 真正绑定的物理 camera ID：单摄/顺序据此在多后置机型上选对摘要，
只有缺失时才退回首台同 facing 相机；并发忽略这两个参数，始终以 pair 声明为上限。`front` 只在单摄模式
为 null；并发/顺序即使尺寸未知也返回 `FALLBACK`，保证前置流不会从标签里消失。绑定与取景页标签使用
同一份结果与同一套画幅推导。

`standardAspectFor` 按长边比取最近的 4:3 或 16:9（1:1、3:2 等落到更近的一档），
`core:camera` 的 `photoResolutionSelector(target, aspect)` 把它与目标尺寸成对写进
`ResolutionSelector`；只设 `ResolutionStrategy` 会沿用 CameraX 默认 4:3 而过滤掉 16:9 目标。

---

## core/camera

```kotlin
interface CameraCapabilityProbe { suspend fun probe(): CameraCapabilities }   // 幂等、结果缓存

enum class FlashSetting { AUTO, ON, OFF }
enum class PreviewSlot { MAIN, PIP, COMPOSITE }
data class CameraIds(val backId: String, val frontId: String)          // core:model
enum class VideoLayerRole { FULLSCREEN, OVERLAY }
fun cameraIdsFor(pair: ConcurrentPair): CameraIds                     // 拒绝空、unknown、相同 ID
fun videoLayerRoles(layout: CompositeLayout): Pair<VideoLayerRole, VideoLayerRole> // [BACK, FRONT]

object CaptureModeNegotiator {
    fun negotiate(capabilities: CameraCapabilities, dualEnabled: Boolean): Negotiation
}

object CaptureResultAggregator {
    fun aggregate(primary: Result<Shot>, secondary: Result<Shot>): CapturePairResult // CancellationException 直接重抛
    fun singleOf(result: CapturePairResult): Shot?                                   // 单路落盘用的那一帧
}

data class CaptureSessionState(
    val negotiation: Negotiation,
    val videoMode: Boolean = false,
    val runtimeDegraded: Boolean = false,
    val degradedReason: DegradeReason? = null,
) { // mode / hint 从 negotiation 投影；dualVideoAllowed = mode == CONCURRENT && !runtimeDegraded
    val mode: CaptureMode
    val hint: CaptureHint
    val dualVideoAllowed: Boolean
}

object CaptureSessionReducer {
    fun negotiate(state: CaptureSessionState, capabilities: CameraCapabilities, dualEnabled: Boolean): CaptureSessionState
    fun degrade(state: CaptureSessionState, reason: DegradeReason, capabilities: CameraCapabilities): CaptureSessionState
    fun setVideoMode(state: CaptureSessionState, enabled: Boolean, capabilities: CameraCapabilities, dualEnabled: Boolean): CaptureSessionState
}

data class WatchdogCameraState(val closed: Boolean, val reason: DegradeReason?)
object WatchdogPolicy { fun reasonFor(states: List<WatchdogCameraState>): DegradeReason? }
```

`CaptureModeNegotiator` 是静态降级阶梯的裁决点：`CONCURRENT → SEQUENTIAL → SINGLE_BACK`。
`CaptureSessionReducer` 是会话有效状态的唯一裁决点：运行时降级在整段会话内持久，
再次协商或切换照片/视频都不会重试并发；视频或没有前置时退到 `SINGLE_BACK`，
照片且有前置时退到 `SEQUENTIAL`。`degradedFromConcurrent = true` 时界面**必须**说明原因。
`dualVideoAllowed` 表示可尝试并发视频；是否绑定成功由 `openVideo` 裁决。关闭双摄或已降级时仍可录制单后置视频。

```kotlin
class CameraSession(context: Context) {
    suspend fun <T> withLease(block: suspend () -> T): T   // 串行租约 + Dispatchers.Main
    suspend fun provider(): ProcessCameraProvider          // 独立 Mutex，可在租约内调用
    fun unbindAll()
}

class CameraController(context: Context, session: CameraSession,
                       captureDispatcher: CoroutineDispatcher = Dispatchers.IO) {
    val mode: CaptureMode; val primaryRole: LensRole; val activeCamera: Camera?
    val activeCameraInfos: List<CameraInfo>   // 并发=选中的两个物理相机；单摄=activeCamera.cameraInfo
    suspend fun openPhoto(owner, host: CameraPreviewHost, mode: CaptureMode,
                          pair: ConcurrentPair?, layout: CompositeLayout,
                          capabilities: CameraCapabilities, ultraHdr: Boolean = false): CaptureMode
    suspend fun bindLens(owner, host, role: LensRole, capabilities: CameraCapabilities,
                         ultraHdr: Boolean = false)          // 顺序拍摄翻转镜头
    suspend fun captureBoth(flash: FlashSetting): CapturePairResult
    suspend fun captureOne(flash: FlashSetting): Shot
    suspend fun openVideo(owner: LifecycleOwner, pair: ConcurrentPair?, layout: CompositeLayout): Boolean
    fun startRecording(file: File, withAudio: Boolean): Flow<RecordingSignal>
    suspend fun stopRecording()
    suspend fun updateComposition(layout: CompositeLayout)
    suspend fun release()
    fun manualRanges(): ManualRanges?; suspend fun applyManual(settings: ManualSettings)
    fun setTorch(on: Boolean); fun setZoom(ratio: Float); fun focus(x: Float, y: Float)
}

fun photoResolutionSelector(target: ImageSize, aspect: CaptureAspect): ResolutionSelector
```

**约束**

- 绑定/解绑只在主线程且串行：`CameraSession.withLease { }` 用进程级租约互斥并把块限定在 `Dispatchers.Main`；`CameraSession.provider()` 使用独立 Mutex，租约内可以安全调用。租约内只能调用 `releaseLocked()`，禁止嵌套 `withLease`。`RawCapturer.captureDng` 同样在租约内执行。`unbindAll()` 是进程级操作，只有 `CameraController` 与 `CameraSession` 调用。
- 照片绑定尺寸由 `CaptureResolutionPolicy.resolve(mode, pair, capabilities.cameras, backId, frontId)` 决定：并发每路按比例收进 1920×1440，单摄/顺序按 `CameraSummary.maxJpegSize` 申请（成片长边仍由 `ImagePipeline` 夹到 2560）。`openPhoto` / `bindLens` 都接收 `CameraCapabilities`，单摄/顺序用 `CameraSelector.filter()` 找到真正会绑定的 camera ID 再选摘要；翻转后按新角色重算目标，不沿用上一路尺寸。
- 每路 `ImageCapture` 的 `ResolutionSelector` 同时设置 `ResolutionStrategy` 与匹配的 `AspectRatioStrategy`（`photoResolutionSelector(target, aspect)`）；缺少画幅会沿用默认 4:3，把 16:9 目标过滤掉。
- 并发绑定失败抛 `CaptureFailure(recoverable = true)`，调用方必须走降级，**不允许静默降级**。
- `captureBoth` 在 `supervisorScope` 内用两个独立 `async` 并行发起两路 `takePicture`，单路超时 15 秒；每路只捕获非取消异常，一路失败不取消另一路，由 `CaptureResultAggregator` 汇总。`CancellationException` 一律向上传递，不转成 `Failed`。
- 单路成功按单图渲染落盘：`PrimaryOnly` 提示「副画面失败，已保存主画面」，`SecondaryOnly` 提示「主画面失败，已保存副画面」；`Failed` 显示错误。顺序拍摄第二张失败时先保存第一张，保存也失败则保留第一张与 `AWAITING_FLIP` 供重试。
- 顺序拍摄 `bindLens` 翻转/恢复取景后必须停掉并重挂看门狗，否则新物理相机不在观察范围内。
- `takePicture` 的回调 executor 来自 `captureDispatcher`。在回调的 `ImageProxy.use` 内复制 JPEG 字节，取消后迟到的图像只关闭。生命周期绑定仍在主线程。
- `openVideo` 成功时返回是否绑定双路。双路使用真实 `[BACK, FRONT]` ID 和同一 `UseCaseGroup`（Preview、VideoCapture、DualVideoEffect）。两个输入固定分居中间纹理左右半区；共享的处理器按 `CompositeLayout` 独立取样、裁切并组成预览和编码画面。效果输入/输出 Surface 未就绪按绑定失败处理。
- `updateComposition` 更新处理器快照，不重绑、不改变物理槽位。预录允许四种版式及主次互换；录制活动期页面拒绝改动。仅 `dualVideoAllowed` 时传入 pair，否则绑定单后置，无布局处理。
- `startRecording` 只在显式检查 `RECORD_AUDIO == PERMISSION_GRANTED` 后启用音轨；拒绝麦克风权限仍可录制无声视频。
- Camera2Interop 调用点使用 `androidx.annotation.OptIn(ExperimentalCamera2Interop::class)`；`core:camera` 清单重复声明 `RECORD_AUDIO`。app 声明权限与依赖合并后的 APK 完整权限集是不同概念，后者见 [VERIFICATION.md §2](VERIFICATION.md#2-结果)。

```kotlin
class SessionWatchdog {
    fun watch(cameraInfos: List<CameraInfo>, onDegrade: (DegradeReason) -> Unit)  // 观察所有选中的物理相机
    fun stop()
}

class RawCapturer {
    internal var framePairObserver: ((imageTimestampNanos: Long, resultTimestampNanos: Long) -> Unit)?
    suspend fun captureDng(target: RawCameraTarget, captureId: String? = null): RawCaptureResult
    suspend fun captureDngs(targets: List<RawCameraTarget>,
                            onCaptured: (suspend (RawCaptureResult) -> Unit)? = null,
                            captureIdFor: (RawCameraTarget) -> String? = { null }): List<RawCaptureResult>
    suspend fun captureDngsLocked(targets: List<RawCameraTarget>, captureIds: Map<LensRole, String>,
                                 onCaptured: suspend (RawCaptureResult) -> Unit): List<RawCaptureResult>
}
class CaptureResultIndex<T : Any> {
    fun put(cameraId: String, timestampNanos: Long, result: T): CaptureResultAdmission
    suspend fun await(cameraId: String, timestampNanos: Long, timeoutMillis: Long): T
    fun pendingKeys(): List<CaptureFrameKey>; fun storedKeys(): List<CaptureFrameKey>; fun clear()
}
enum class CaptureResultAdmission { STORED, DUPLICATE, LATE }
object RawCapturePlanner { fun plan(capabilities, dualCaptureEnabled): RawCapturePlan? }
enum class RawCaptureMode { SINGLE_BACK, SEQUENTIAL_DUAL, CONCURRENT_DUAL }

enum class ConcurrentStillFormat { RAW, JPEG_R }
data class ConcurrentStillFrame(val role: LensRole, val cameraId: String,
                                val timestampNanos: Long, val size: ImageSize,
                                val bytes: ByteArray)
class ConcurrentStillFramesSnapshot internal constructor(
    submittedRoles: Set<LensRole>, frames: Map<LensRole, ConcurrentStillFrame>,
    failures: Map<LensRole, Exception>,
) {
    val submittedRoles: Set<LensRole>
    val frames: Map<LensRole, ConcurrentStillFrame>
    val failures: Map<LensRole, Exception>
}
fun interface ConcurrentStillFramesReady {
    fun onFramesReady(snapshot: ConcurrentStillFramesSnapshot)
    companion object { val IGNORE: ConcurrentStillFramesReady }
}
interface ConcurrentStillCapture {
    suspend fun capture(pair: ConcurrentPair, format: ConcurrentStillFormat,
                        captureIds: Map<LensRole, String> = emptyMap(),
                        onFramesReady: ConcurrentStillFramesReady = ConcurrentStillFramesReady.IGNORE,
    ): ConcurrentStillResult
}
data class ConcurrentStillResult(val submittedRoles: Set<LensRole>,
                                 val frames: Map<LensRole, ConcurrentStillFrame>,
                                 val failures: Map<LensRole, Exception> = emptyMap(),
                                 val closeConfirmed: Boolean = true) {
    val canFallback: Boolean   // submittedRoles.isEmpty() && closeConfirmed
}

class CameraHandoff(session: CameraSession, controller: CameraController) {
    fun attach(token: Any, invalidate: () -> Unit)
    fun detach(token: Any)
    fun current(token: Any?): Boolean
    suspend fun awaitReady()
    suspend fun releaseDetached(token: Any, stillDetached: () -> Boolean)
    suspend fun <T> take(token: Any, capture: suspend () -> T): T
}
```

**RAW 双后端**：单后置和顺序双路使用 `RawCapturer`，按真实 ID 绑定，按同路 `SENSOR_TIMESTAMP` 将 ImageProxy 与 `TotalCaptureResult` 配对；不匹配不生成 DNG。顺序采集/保存失败时 `RawCaptureBatchFailure` 保留已落库结果与失败角色。

并发使用 `ConcurrentStillCapturer`。`CameraHandoff.take` 在同一次租约中解绑并等待活动相机关闭，超时不抢占；页面 token 保证只有当前附着页面能接管相机和恢复取景。后端复核实际输出面配置，依次打开两台、配置两端、提交请求，再按角色等待结果。它不保证两台同时曝光。

`onFramesReady` 只在 `frames` 非空时同步调用，最多一次，并发生在设备关闭等待之前；快照已与相机回调解绑，消费方必须立即返回，并把持久化交给自己拥有的 job。`closeConfirmed` 是返回时的设备关闭状态；为 `false` 时关闭栅栏继续阻止下一次打开。只有 `canFallback == true`，即没有任何请求获准且设备已确认关闭，才允许 RAW 顺序或 HDR 普通 JPEG 回退。已有请求获准时按 `frames` 分别结算，不补拍失败路。操作结束仅由当前附着页面恢复预览。

```kotlin
data class ManualRanges(isoMin, isoMax, shutterMinNanos, shutterMaxNanos, focusMaxDiopters, supported)
data class ManualSettings(enabled, iso, shutterNanos, focusDiopters)

class ManualController(context) {
    fun ranges(camera: Camera?): ManualRanges?                 // 从 CameraCharacteristics 读范围
    suspend fun apply(camera: Camera?, settings: ManualSettings)  // AE/AF 关闭，写 ISO/曝光/焦距
}

// 录像落盘端口：消费方定义，core:storage 实现；core:camera 不反向依赖 core:storage
interface RecordingPersistence {
    suspend fun newPartial(capturedAtMillis: Long, hasAudio: Boolean): PartialRecording
    suspend fun finalizeReady(file: File): File
    suspend fun publishReady(file: File, metadata: RecordingMetadata): Uri
    suspend fun recover(): List<RecordingRecovery>
}
```

**录像事务**：状态链为 `.partial → .ready → MediaStore`。失败只保留 `READY` 文件与账本记录，不产生永久 `IS_PENDING`；`publishReady` 与 `recover` 都必须幂等。

**录像生命周期端口**（`RecordingPhase` / `RecordingState` 定义在 `core:model`，其余在 `core:camera`）：

```kotlin
enum class RecordingPhase { IDLE, STARTING, RECORDING, FINALIZING, SAVED, FAILED }
sealed interface RecordingFailure {                   // core:model；error 字符串只留日志
    data class Camera(val errorCode: Int)
    data object FinalizeTimeout
    data object Persistence
    data object Processing
}
data class RecordingState(val phase: RecordingPhase, val elapsedNanos: Long,
                          val outputFile: File?, val error: String?,
                          val failure: RecordingFailure? = null)
sealed interface RecordingSignal {
    data object Started
    data class Status(val elapsedNanos: Long)
    data object ProcessingFailed
    data class Finalized(val file: File, val errorCode: Int,
                         val processingFailed: Boolean = false)
}
sealed interface RecordingEvent {
    data object Start; data class PartialReady(val file: File); data class Signal(val signal: RecordingSignal)
    data object Stop; data class Persisted(val file: File); data class PersistenceFailed(val error: String)
    data object FinalizeTimedOut; data object PageDetached; data object PageAttached
}
data class RecordingMachine(val state: RecordingState, val partial: File?, val finalizeSeen: Boolean,
                            val processingFailureSeen: Boolean, val pageAttached: Boolean,
                            val bufferedFinalize: RecordingSignal.Finalized?)
object RecordingStateReducer {
    fun initial(): RecordingMachine
    fun isTerminal(phase: RecordingPhase): Boolean
    fun reduce(machine: RecordingMachine, event: RecordingEvent): RecordingMachine
}
class RecordingWakeLock(context: Context) { fun acquire(); fun release() }
interface RecordingNotificationFactory {
    val notificationId: Int
    fun create(state: RecordingState): Notification
    fun update(state: RecordingState); fun hide()
}
interface RecordingServiceLocator {
    val coordinator: RecordingSessionCoordinator
    val notifications: RecordingNotificationFactory
}
object RecordingServiceRegistry { val instance: RecordingServiceLocator?; fun install(locator); fun clear() }
class CameraRecordingService : LifecycleService   // startForeground 先于绑定；START_NOT_STICKY；null intent 不恢复录制
interface RecordingCameraPort {                          // core:camera，CameraController 实现
    suspend fun openVideo(owner: LifecycleOwner, pair: ConcurrentPair?, layout: CompositeLayout): Boolean
    fun startRecording(file: File, withAudio: Boolean): Flow<RecordingSignal>
    suspend fun stopRecording()
    suspend fun release()
}
interface RecordingWakeLockPort { fun acquire(); fun release() }

class RecordingSessionCoordinator(
    controller: RecordingCameraPort, persistence: RecordingPersistence,
    notifications: RecordingNotificationFactory, wakeLock: RecordingWakeLockPort,
    inspector: VideoPlaybackInspector? = null,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    val state: StateFlow<RecordingState>
    fun launch(context: Context, pair: ConcurrentPair?, layout: CompositeLayout, withAudio: Boolean)
    suspend fun start(owner: LifecycleOwner)
    suspend fun stop()
    suspend fun onPageAttached(); suspend fun onPageDetached()
}
```

**语义**：`RecordingState` 是进程内唯一的可观测录像状态；页面只读它，不另起计时器、不另存阶段。
`elapsedNanos` 来自 CameraX 统计，`PageAttached` / `PageDetached` 只改页面附着标记，不改阶段。
`start` / `stop` 由 coordinator 的 Mutex 串行化，Finalize 只消费一次；页面停止与通知停止共用 `stop()`。
`active` 与采集 job 在同一次加锁内赋值，STARTING 期间的 `stop()` 只置 request，不直接调 `stopRecording()`；
completion 在 coordinator 自己的 `scope` 中启动，调用方 job 被取消不打断收尾，清理走 `NonCancellable`。
自发 Finalize 先于停止请求时暂存并在 `Stop` 时重放；20 秒等待超时进入 `FAILED` 且保留 `.partial`。
双摄处理器失败先发 `ProcessingFailed` 并请求 CameraX 停止；只有真实 `Finalize` 才结束事件流。
Finalize 回调同步读取处理器当前失败并写入 `Finalized.processingFailed`，因此即使回调先于 failure watcher、
随后关闭事件流，错误码 0 仍以处理失败裁决为 `FAILED`，保留 `.partial` 且不发布到 MediaStore；
独立的 `ProcessingFailed` 继续覆盖先到路径。
所有终态（含 `SAVED`）先由 `finish()` 释放 wake lock / 通知 / 相机，再发布状态供页面用自己的 owner 重开预览。
ACTION_STOP 到达时若已是终态则 `stopSelf()`，不让 FGS 空转。`outputFile` 在 `FAILED` 时绝不为空。

---

## core/style —— 风格模型与像素运算（无 Android 依赖）

风格参数 DTO 与内置预设定义在 `core:model`；本模块消费它们完成纯 JVM 运算。

```kotlin
class StyleLook(presetId, curve: FloatArray(256), matrix: FloatArray(9),
                shadowTint, highlightTint, splitStrength, vignette, grain,
                texture, intensity, lut: CubeLut?, lutStrength)

object StyleComposer { fun compose(params: StyleParams, lut: CubeLut?): StyleLook }
object ToneCurve     { const val SIZE = 256; fun build(preset, params, size = SIZE): FloatArray }
object ColorMatrix   { fun build(preset, params): FloatArray; fun saturationMatrix(s: Float): FloatArray }
class CubeLut(size, data, id, title) {
    fun sample(r: Float, g: Float, b: Float): FloatArray
    fun sampleInto(r: Float, g: Float, b: Float, out: FloatArray) // 四面体插值；光栅化时复用 RGB 缓冲
}
object CubeParser    { fun parse(text: String, id: String? = null): CubeLut }  // 仅 33³ / 65³
object StyleRasterizer { fun apply(source: IntArray, width: Int, height: Int, look: StyleLook): IntArray }
```

**渲染顺序**（唯一 CPU 实现）：分离色调 → 颜色矩阵 → 曲线 → 3D LUT → 质感 → 暗角 → 颗粒 → 按强度与原片混合。取景预览只使用同一风格折算出的色彩矩阵近似。

```kotlin
interface StyleRepository {
    fun presets(): List<StylePreset>
    fun lut(id: String?): CubeLut?
    suspend fun preload(ids: Set<String>): Map<String, CubeLut>
    fun importedLuts(): List<LutEntry>
    suspend fun importCube(source: CubeSource): LutEntry
    fun deleteImported(id: String)
}
interface CubeSource { val displayName: String; suspend fun readText(): String }
```

`FileStyleRepository.preload` 在 IO 上读取并解析，跳过缺失、损坏或空 ID；已解析 LUT 的 LRU 上限为 4。拍摄页另外把选中、可见及其后一项组成最多 4 个 LUT 的窗口。窗口变化取消旧预取，Compose 仅从 `loadedLuts` 构造 look，不同步读盘。实时矩阵不采样 LUT；缩略图、处理照片和再编辑才执行完整 LUT 渲染。

---

## core/render

```kotlin
object PixelCompositor {
    fun render(primary: IntArray, primarySize: ImageSize,
               secondary: IntArray?, secondarySize: ImageSize?,
               plan: CompositePlan, borderColor: Int,
               backgroundColor: Int = 0xFF000000.toInt()): IntArray
}

class ImagePipeline(styleRepository: StyleRepository,
                    gainmapInspector: GainmapInspector = NoGainmapInspector) {
    suspend fun render(primaryJpeg: ByteArray, secondaryJpeg: ByteArray?,
                       primaryIsBack: Boolean, layout: CompositeLayout, style: StyleParams,
                       capturedAtMillis: Long, mirrorFront: Boolean = true,
                       watermarkText: String? = null, maxLongSide: Int = MAX_LONG_SIDE): RenderOutput
    suspend fun render(pair: RawCapturePair, layout, style, mirrorFront, watermarkText): RenderOutput
    suspend fun renderSingle(jpeg, role, layout, style, capturedAtMillis, ...): RenderOutput
    suspend fun renderHdr(original: ByteArray, layout: CompositeLayout, style: StyleParams,
                          mirrorFront: Boolean = true, watermarkText: String? = null,
                          primaryIsBack: Boolean = true,
                          capturedAtMillis: Long = System.currentTimeMillis()): HdrRenderOutput
    suspend fun inspect(bytes: ByteArray): HdrInspection
    companion object { const val MAX_LONG_SIDE = 2560 }
}
data class RenderOutput(jpeg: ByteArray, width: Int, height: Int, sidecar: CaptureSidecar)

data class HdrInspection(hasGainMap: Boolean, width: Int = 0, height: Int = 0,
                         gainMapWidth: Int = 0, gainMapHeight: Int = 0)
interface GainmapInspector { fun inspect(bytes: ByteArray): HdrInspection }  // 定义在 core:render
object NoGainmapInspector : GainmapInspector                                 // API 33 / JVM 默认
data class HdrRenderOutput(original: ByteArray, sdr: RenderOutput, inspection: HdrInspection)

enum class HdrOutputNote { GAIN_MAP_PRESERVED, NO_GAIN_MAP }
enum class HdrGateReason {
    PAIR_UNSUPPORTED, PRIMARY_ROLE_UNSUPPORTED, FORMAT_UNSUPPORTED,
}
sealed interface HdrGate { data object NotRequested; data object Allowed; data class Blocked(reason) }
data class HdrSessionPlan(gate: HdrGate, primaryRole: LensRole,
                          secondaryRole: LensRole?, secondaryHdr: Boolean)
data class HdrOutputPlan(keepHdrOriginal: Boolean, note: HdrOutputNote)
object HdrOutputPolicy {
    fun plan(inspection: HdrInspection): HdrOutputPlan
    fun session(mode: CaptureMode, hdrRequested: Boolean, capability: CapabilityLevel,
                primaryIsBack: Boolean, declaredRoles: Set<LensRole>): HdrSessionPlan
}

object JpegIo           { fun decode(bytes, maxLongSide, mirrorHorizontally): Bitmap; fun encode(bitmap, quality): ByteArray }
object PreviewGrade     { fun colorMatrix(look: StyleLook): ColorMatrix? }   // 取景近似
object WatermarkPainter { fun paint(bitmap: Bitmap, text: String) }
```

**约束**：`ImagePipeline.render` 全部在 `Dispatchers.Default` 执行，不落中间文件；输出长边默认 2560（约 300 万像素），原图字节原样保留。`JpegIo.decode` 的 `inSampleSize` 由 `JpegSampling.sampleSizeFor` 计算：长边超过 `maxLongSide` 就继续减半，**解码后的长边一定 <= 上限**（4032 在 2560 上限下按 2 采样，得 2016），所以单摄/顺序提升到传感器上限后，中间位图内存仍被 2560 约束。

**Ultra HDR 语义**：`GainmapInspector` 是 `core:render` 定义的只读端口，Android 实现
`AndroidGainmapInspector` 留在 `app` 并由 `AppGraph` 注入，避免 `core:render -> core:camera`。
API 34+ 使用 `Bitmap.hasGainmap()` / `getGainmap()`；API 33 直接返回无增益图。
`renderHdr` 永不重写 `original`（含增益图），只用 SDR 基础图生成 `sdr`；镜像、风格、水印只
烘焙进 SDR 处理版。没有增益图时 `HdrOutputPlan.keepHdrOriginal = false`，按普通 JPEG 处理并
以 `HdrOutputNote.NO_GAIN_MAP` 提示。

**HDR 原片先于 SDR 事务**：拍摄落盘顺序固定为「先发布 HDR 原片（`saveHdrOriginal`，
幂等、文件名由拍摄时间与角色确定），再执行 SDR 处理版的私有原图/媒体事务」。HDR 原片
是独立、可重试的产物：SDR 事务失败时它保留在 `Pictures/UltraCam`，重试复用同一 URI；
反过来，任何路径都不会为了回滚 SDR 去删除已经发布的 HDR 原片。

**HDR 会话准入**：`CameraCapabilities.ultraHdrRoles` 暴露默认后置/前置各自是否声明 JPEG_R，
`HdrOutputPolicy.session` 据此按实际镜头角色裁决。单摄固定后置，只要求后置声明；顺序拍摄只要求
主画面角色声明，副画面未声明时 `secondaryHdr=false`，仅该路使用 SDR，主画面仍保留 HDR
（`PRIMARY_ROLE_UNSUPPORTED` 只在主画面自身不支持时回退整段会话），并通过
`CaptureUiState.hdrNote` 说明原因。翻转与恢复取景必须按 `SequentialHdrBindings.hdrFor(role)`
把每一路自己的格式传给 `CameraController.bindLens`；主/副任一路被相机拒绝时只降级该路，另一路
不受影响，恢复取景也不能重新打开已降级的路。并发 HDR 保留普通 CameraX 取景，快门时将相机交给通过整对查询的 Camera2 JPEG_R 后端。按角色区分未返回、无增益图、保存失败；可解码的基础图参与 SDR 合成，只有一路就生成单图。单摄/顺序绑定实际拒绝格式时，会话边界捕获
`IllegalArgumentException` / `UnsupportedOperationException`，降回 SDR 重绑一次并提示，不崩溃。
首版不承诺 gain-map HDR HEIF。

---

## core/gallery & core/storage

`CaptureSidecar` / `SidecarCodec` 属于 `core:gallery`；设置、原图、MediaStore、风格资产文件与 HEIF 导出属于 `core:storage`。

```kotlin
data class CaptureSidecar(
    version: Int = 2, capturedAtMillis, style, layout, width, height, hasSecondary, lensLabel,
    mirrorFront: Boolean = true, watermarkText: String? = null,
)
object SidecarCodec { fun encode(sidecar): String; fun decode(text): CaptureSidecar }   // 版本不符/坏 JSON 抛 SidecarFormatException

class CaptureReferenceLedger(file: File) {                   // captures/references.json，原子替换
    fun references(): List<CaptureReference>
    fun reference(captureId: String): CaptureReference?
    fun referencesTo(originalSetId: String): List<CaptureReference>
    fun countFor(originalSetId: String): Int
    fun record(captureId, originalSetId: String?, mediaUri: String?, capturedAtMillis = 0): CaptureReference
    fun linkMedia(captureId, mediaUri): CaptureReference?
    fun remove(captureId): ReferenceRemoval                     // 引用 + 同一原图集合剩余数
    fun quarantineCorrupt(): File?                              // 损坏账本改名保留
}
data class CaptureReference(val captureId, val originalSetId: String?, val mediaUri: String?, val capturedAtMillis)
class CaptureLedgerException(message, cause) : IllegalStateException

class PhotoFileStore(root: File) {
    fun stage(captureId, originals: RoleOriginals, sidecar): File       // root/.staging/<captureId>
    fun stageMetadata(captureId, sidecar): File                        // 只暂存 sidecar（另存为）
    fun commit(staged: File)                                           // 原子 rename，提交后清理空暂存根
    fun rollback(staged: File?)                                        // 只删暂存，绝不碰已提交目录
    fun committedDirectories(): List<File>; fun stagingDirectories(): List<File>
    fun hasOriginals(directory: File): Boolean                         // back.jpg 非空，或可迁移 legacy 对
    fun sidecarCorruption(captureId): Boolean
    fun deleteCommitted(captureId); fun quarantineCommitted(dir): File // .corrupt/<captureId>
}

class CaptureStorage(context) {
    fun newCaptureId(): String                                         // 同毫秒冲突追加序号；快门路径不读账本
    fun originalSetOf(captureId): String?                              // 账本解析；无记录回退同名目录
    fun loadOriginals(captureId): RoleOriginals?                       // 跟随 originalSetId
    fun loadSidecar(captureId): CaptureSidecar?                        // 先自己，再原图集合
    suspend fun saveAsNewReference(newCaptureId, originalSetId)        // 只加引用，不复制；源集合无账本时先补登
    suspend fun deleteReference(captureId)                             // 计数归零才删原图
    val photoMutex: Mutex                                              // 与发布/恢复共用，串行化引用变更
    fun totalBytes(): Long
    val photoStore: PhotoFileStore; val references: CaptureReferenceLedger
}

interface PhotoPublisher {
    suspend fun publish(jpeg, captureId, sidecar, requireCaptureId: Boolean = true): Uri
}
interface PhotoPersistence {
    suspend fun savePhoto(jpeg, captureId, sidecar, originals: RoleOriginals?): Uri
    suspend fun saveAsNew(jpeg, captureId, sidecar, originalSetId: String): Uri
}

data class GalleryItem(uri, displayName, addedAtMillis, width, height, captureId: String? = null)
data class PublishedPhoto(val captureId: String, val uri: Uri)
class ExifLinkException(message, cause) : IllegalStateException

class MediaStoreGallery(context) : PhotoPublisher {
    suspend fun savePhoto(jpeg, captureId, sidecar, requireCaptureId = true): Uri
                                                                       // Pictures/UltraCam，IS_PENDING=0 必须正好 1 行
    suspend fun saveHdrOriginal(jpeg: ByteArray, capturedAtMillis: Long,
                                role: LensRole): Uri
                                                                 // Pictures/UltraCam，UltraCam_*_<ROLE>_HDR.jpg，幂等
    suspend fun saveRaw(dng: ByteArray, captureId: String, role: LensRole,
                        timestampNanos: Long): Uri               // DCIM/UltraCam，image/x-adobe-dng
    suspend fun saveVideo(file: File, metadata: RecordingMetadata): Uri  // DCIM/UltraCam，确定性文件名
    suspend fun items(limit = 400, knownCaptureIds: Map<String, String> = emptyMap()): List<GalleryItem>
    suspend fun publishedPhotos(knownCaptureIds: Map<String, String> = emptyMap()): List<PublishedPhoto>
    suspend fun pendingUltraCamImages(): List<Uri>                  // 仅 Pictures/UltraCam 与 DCIM/UltraCam 的直接子项
    suspend fun loadBitmap(uri, maxSize): Bitmap?; suspend fun loadThumbnail(uri, size): Bitmap?
    suspend fun captureIdOf(uri): String?                          // EXIF UserComment / DNG ImageDescription / DESCRIPTION
    suspend fun delete(uri): Int                                   // 返回实际删除行数
}

class CaptureFileStore(root: File, inspector: VideoPlaybackInspector) { /* 见录像事务 */ }
class VideoRecoveryInspector(context) : VideoPlaybackInspector    // MediaMetadataRetriever，可播放才给尺寸
class CapturePersistenceService(fileStore, gallery, photoStore, references, photoLock, publisher = gallery)
        : RecordingPersistence, PhotoPersistence {
    fun recover(): List<RecordingRecovery>
    suspend fun recoverCaptures(): CaptureRecoveryReport
}
enum class CaptureRecoveryAction { COMMITTED_STAGING, ROLLED_BACK_STAGING, DELETED_PENDING_MEDIA,
    REPAIRED_LEDGER, DROPPED_REFERENCE, DELETED_ORPHAN_ORIGINALS, QUARANTINED_ORIGINALS,
    CORRUPT_SIDECAR, CORRUPT_LEDGER, RECOVERY_FAILED }
data class CaptureRecovery(action, captureId, originalSetId, detail)
data class CaptureRecoveryReport(val entries: List<CaptureRecovery>, val ledgerCorrupt: Boolean) {
    val isEmpty: Boolean
    val hasMutations: Boolean          // 诊断-only 条目不算变更
}

class AppSettings(context) { val snapshot: StateFlow<SettingsSnapshot>; fun update(transform) }
class FileStyleRepository(context) : StyleRepository
object StyleStripEntries {                                   // core:style；10 款内置 + 导入的 .cube
    fun build(repository: StyleRepository): List<StylePreset>
    fun paramsFor(entryId: String, current: StyleParams): StyleParams
    fun entryIdOf(params: StyleParams): String
}
data class HeifEncoderStatus(val available: Boolean, val reason: String?)
open class HeifEncoderProbe(context) { fun status(): HeifEncoderStatus }
                                                             // HEVC encoder + image/heic decoder gate
class HeifExporter(context) { suspend fun export(bitmap: Bitmap): Uri }
                                                             // androidx HeifWriter → 私有临时文件 → MediaStore 原子发布
```

**Sidecar v2**：`mirrorFront` 与 `watermarkText` 是保存再编辑必需的拍摄设置；v1 文件解码时固定使用 `mirrorFront=true`、`watermarkText=null`，未来版本直接拒绝而不是猜测。

**照片发布事务**：`savePhoto` 的顺序固定为 `stage → publish（pending=0 正好 1 行）→ commit 原图/sidecar → 写引用账本`。需要原图时先写 `captures/.staging/<captureId>`，发布成功后原子 rename；任何一步失败都删除 pending/published 行与暂存目录。若 `commit` 因同名目录已存在而失败，只删除本次发布的行，**旧照片的原图必须原样保留**。发布与提交在 `NonCancellable` 中完成，取消仍在外层下一个挂起点继续传播。账本写入失败时，普通拍摄仍保留照片（同名原图目录可在下次启动补账本），另存为则回滚整笔事务。

**共享原图**：`saveAsNew` 不复制原图，只写新 captureId 的 `sidecar.json` 与引用账本；`loadOriginals(captureId)` 跟随 `originalSetId`，`loadSidecar` 先读自己的目录再回退原图集合。`saveAsNewReference` 发现源集合没有账本记录时（升级前数据或账本丢失），会先补登 `originalSetId → originalSetId`，因此删除新副本不会把仍在相册里的源照片原图当成零引用孤儿。`deleteReference` 与发布/恢复共用 `photoMutex`，删除照片时先解析 captureId；同一 `originalSetId` 的剩余引用为 0 才删除原图目录。`newCaptureId` 只用进程内计数、已发放集合与目录存在性判重，**快门路径不解析引用账本**；同毫秒冲突追加序号。

**HEIF 导出语义**：`HeifEncoderProbe.status()` 同时确认系统有 HEVC 编码器且
`ImageDecoder` 支持 `image/heic`；任一缺失时 `export` 在创建媒体行前明确失败。
app 的能力探测与设置页 HEIF 开关注入同一结论，因此“编码器可用但解码器缺失”的
设备也会显示为不支持。
导出先把成片编码到应用私有缓存临时文件，`HeifWriter.stop(STOP_TIMEOUT_MS)` 的
`STOP_TIMEOUT_MS = 10_000L` 按毫秒传参（Javadoc 写作 microsec，AOSP `ResultWaiter`
实际使用毫秒）。`ResultWaiter` 会吞掉中断，所以 10 秒是 EOS 等待的真实上限；外层
30 秒协作超时只兜底可中断的 start/addBitmap 等步骤，不是硬性总上限。
编码成功后复制到 `Pictures/UltraCam` 的 `IS_PENDING` 行，`IS_PENDING=0` 的 update
必须正好影响一行才视为发布成功；失败或取消都会删除临时文件与 pending 行，不影响
已经落盘的 JPEG。`HeifWriter.Builder` 显式接收一个进程级、后台优先级的
`HandlerThread`，避免每次导出泄漏库内部的 `HeifEncoderThread`。

**MediaStore 约定**：成片写 `Pictures/UltraCam/`，RAW 与录像写 `DCIM/UltraCam/`；两者都用 `IS_PENDING` 占位，写完再置 0，失败删除条目，不留永久 pending。只读写自己写入的媒体，因此不需要 `READ_MEDIA_IMAGES`。HDR 原片、RAW DNG 与 HEIF（以及 HDR/RAW/HEIF 的 pending 行创建）与照片发布、启动恢复共用 `photoMutex`，恢复不会删除正在写入的 pending 行。RAW 走 `MediaStore.Images` 集合（API 36 的 `Files` 集合拒绝直接写 DCIM），文件名固定为 `UltraCam_<ROLE>_<SENSOR_TIMESTAMP>.dng`；captureId 由 `DngCreator` 写进 EXIF `ImageDescription`（DNG 不支持 `ExifInterface.saveAttributes`），并同时写入 MediaStore `DESCRIPTION` 列。照片的 EXIF `UserComment` 是 captureId 的权威关联，写入失败抛 `ExifLinkException`（本地可操作文案）；不需要再编辑时该关联是 best-effort，只吞掉 EXIF/IO 失败。Ultra HDR 原片用 `saveHdrOriginal` 原样写 `UltraCam_<timestamp>_<ROLE>_HDR.jpg`，**不调用 EXIF 重写**（会丢增益图）也**不挂 captureId**；文件名由拍摄时间与角色确定，重复发布同一路会复用原 URI、不新增行。可再编辑的 captureId 与 sidecar 只属于独立的 SDR 处理版；由于 HDR 原片没有 captureId，删除 SDR 成片不会联动删除同拍的 HDR 原片，HDR 与 RAW DNG 一样由用户在系统相册中自行管理。

**相册与删除**：`items()` 的 `captureId` 由调用方传入的账本映射（`mediaUri → captureId`）填充，没有映射的旧照片在删除时由 `captureIdOf` 回退读 EXIF。删除只在详情页发生：先解析 captureId，删除 MediaStore 行后再 `deleteReference`，不会只删 MediaStore 行而遗留私有原图；相册栅格本身是只读列表。

**启动恢复契约**：`recoverCaptures()` 只触碰 `Pictures/UltraCam` / `DCIM/UltraCam` 的直接子项与 `captures/` 私有目录，逐条容错：
1. 删除崩溃残留的 pending 行；`delete` 返回 0 行按失败记录，不报告成功；
2. 已发布但只有 staged 原图的，补提交并补账本；
3. 没有媒体行的 staged 事务回滚；
4. **先**为已发布但缺账本的照片补引用（旧数据与 commit 后崩溃），**再**释放媒体已删的引用；顺序颠倒会把仍被副本引用、但自身未登记的源照片原图删除；
5. 媒体已删的引用释放，引用计数归零才删原图；
6. 损坏原图整体移入 `captures/.corrupt/<captureId>`，不静默删除；隔离失败时保留现场；损坏 sidecar 原图保留并报告；**v1 单摄只有 `primary.jpg` 时**：`lensLabel=="back"` 迁移为 `back.jpg`，前置/无法判定则保持只读且绝不隔离；
7. 单条动作抛异常时记录 `RECOVERY_FAILED` 并继续处理其他条目；`CancellationException` 继续向上抛出；
8. 幂等性以 `hasMutations == false` 与文件字节不变为准：损坏 sidecar 的诊断条目可能每次启动重复出现，不能用 `isEmpty` 断言幂等。损坏的账本改名保留，本轮不删除原图目录。

**HDR 原片顺序与严格行数**：HDR 原片先于 SDR 处理版发布，SDR 失败不会删除已发布的 HDR 原片；照片发布要求 `IS_PENDING=0` 的 update 正好影响 1 行，0 行或多行都按失败回滚。

**录像文件事务**：`CaptureFileStore` 在私有 root 下用 `partial/`、`ready/`、`corrupt/` 与 `ledger.json`（临时文件原子替换）记录 `captureId/file/capturedAt/hasAudio/publishedUri/publishState`，发布时补全尺寸与 URI。目录内 rename 是原子的；`saveVideo` 按 `UltraCam_<captureId>.mp4` 与 `DCIM/UltraCam` 查询既有行（含 pending），已发布复用原 URI、残留 pending 删除后重试，因此重复发布不产生重复行。`recover()` 对每条账本记录做 inspector 检查：可播放的 partial 提升为 ready 并重试发布，不可播放的移入 `.corrupt`，发布失败保留 `READY`。若账本路径因「rename 已落盘、账本未更新」的崩溃窗口而失效，先按规范的 `ready/<captureId>.mp4` / `corrupt/<captureId>.mp4` 目标补齐账本再继续，不把有效录像误报为 CORRUPT；发布时 `IS_PENDING=0` 更新影响 0 行按失败处理并删除条目。

---

## core/ui

```kotlin
object R                         // namespace = com.ultracam.app.core.ui
object Qz                        // 颜色、间距、字体、圆角令牌
@Composable fun UltraCamTheme(content: @Composable () -> Unit)

enum class PermissionUiState { EXPLAIN, REQUESTING, DENIED, PERMANENTLY_DENIED, GRANTED }
@Composable fun PermissionScreen(state: PermissionUiState, onRequest, onOpenSettings)
@Composable fun ScreenHeader(...); @Composable fun StyleStrip(...)

fun usesChineseResources(language: String): Boolean          // values/ 默认中文，values-en/ 英文
fun Modifier.minimumTouchTarget(): Modifier                  // sizeIn(min 48dp)，只扩大命中区域

@Composable fun Mono(..., maxLines: Int = 1, overflow: TextOverflow = TextOverflow.Clip)
@Composable fun CircleButton(onClick, label: String, ..., stateDescription: String? = null, enabled: Boolean = true, content)
@Composable fun ShutterButton(onClick, label: String, modifier, enabled, recording)
@Composable fun HairlineSlider(value, onValueChange, label: String, modifier, activeColor, enabled: Boolean = true)
@Composable fun SkipFirstResumeEffect(onResume: () -> Unit)       // 首次进入不触发，返回/恢复才刷新
```

`PermissionScreen` 首次进入只解释权限用途，用户点主按钮后才由 `app` 发起系统请求；拒绝与永久拒绝用
`shouldShowRequestPermissionRationale` 加已请求标记区分，永久拒绝的唯一主动作是打开系统设置。
相机权限是硬门槛，麦克风拒绝只影响录像音轨。`app` 只在 launcher 返回结果后记录「已请求」并写进
`savedInstanceState`；系统弹窗尚未回答时进程死亡，重建后回到 `EXPLAIN`，不会误判永久拒绝。纯映射函数
`permissionStateAfterResult` 由 `app/src/test` 的 JVM 测试覆盖。

**无障碍契约**：图标按钮（含 `ScreenHeader` 返回、`PermissionScreen` 主按钮与打开设置、相机页五枚
顶栏钮、快门、RAW、分享/删除）都有本地化 `contentDescription` 与 `Role.Button`；`CircleButton`
的 `enabled` 直接落在按钮语义节点上（不是外层 wrapper）。开关行使用 `toggleable(Role.Switch)`
的原生开关状态；分段行是 `selectable(Role.Tab)`，风格项是 `selectable(Role.RadioButton)`，选中状态
由原生 `selected` 语义朗读，不再额外叠加 `stateDescription`。`StyleStrip` 外层使用
`selectableGroup()`。所有可点击控件通过 `minimumTouchTarget()` 保证至少 48dp 命中区域，视觉直径/字号
不变；滑杆以 48dp 行高承载 34dp 视觉轨道，并暴露 `ProgressBarRangeInfo` 与 `setProgress`。
状态/错误文本使用 `liveRegion`。装饰性 `GlyphIcon` 与风格缩略图不再自行提供 `contentDescription`，
由外层控件统一朗读。

相机顶栏分两行：第一行是模式/分辨率信息（占满可用宽度；320dp + fontScale 1.3 下按需换行，不省略、
不截断），第二行是 Manual、闪光灯、设备能力、设置、相册五枚 48dp 控件；360dp 窄屏也能完整显示，
不压缩图标命中区。分辨率标签直接来自 `CaptureResolutionPolicy.resolve`，与真实绑定一致：并发显示
按比例收进 1920×1440 后的每路尺寸（16:9 为 1920×1080，不再显示并发传感器全尺寸）；单摄显示后置
传感器上限；顺序显示后置与前置两路尺寸，前置元数据缺失时显示 `FALLBACK`（1920×1440）而不是从标签里
消失。状态/错误提示同样允许换行，`maxLines` 只在确有语义边界时限制。
`SegmentedRow` 的选项在可用宽度不足时换行到下一行，保持每个选项至少 48dp，不压缩字形或裁剪标签。

`StyleStrip` 的风格名通过 `StylePreset.name(chinese)` 选择语言。语言裁决统一走
`usesChineseResources(language)`：资源默认值（`values/`）是中文，只有 `values-en/` 是英文，
所以非 `en` locale 都回落到中文，风格名与界面文案不会混排。

`app_name` 是不可翻译资源。共享 UI 通过 `api(project(":core:model"))` 公开组件签名中的模型类型；feature 只消费主题与组件，不反向依赖 `app`。

---

## app

`AppGraph` 创建 `AppSettings`、`CameraSession`、`CameraXCapabilityProbe`、`FileStyleRepository`、`CaptureStorage`、`MediaStoreGallery`、`ImagePipeline`、`HeifExporter`、`CameraController`、`CameraHandoff`、`ConcurrentStillCapturer`、`SessionWatchdog`、`RawCapturer`，以及录像链路的 `CaptureFileStore` / `CapturePersistenceService` / `VideoRecoveryInspector` / `AppRecordingNotificationFactory` / `RecordingSessionCoordinator` / `RecordingServiceLocatorImpl`。`CameraHandoff` 与 `CameraController` 共用进程级 `CameraSession`；`ConcurrentStillCapturer` 是 Camera2 并发 RAW/JPEG_R 后端。`CapturePersistenceService` 与 `CaptureStorage` 共用同一个 `CaptureReferenceLedger` 与同一个 `photoMutex`，发布、另存为、删除引用与启动恢复因此串行。`Application.onCreate` 安装 locator，并在两个独立的 IO scope 中执行录像恢复与照片恢复：结果分别放入 `recordingRecoveries: StateFlow<List<RecordingRecovery>>` 与 `captureRecovery: StateFlow<CaptureRecoveryReport>`；恢复失败只记录日志，不阻塞启动，`CancellationException` 继续向上抛出。导航留在 `app`，负责把这些进程级对象装配进 feature ViewModel。

`MainActivity` 是 edge-to-edge 与安全区域的唯一所有者：`enableEdgeToEdge` 使用透明系统栏与固定浅色图标，根 `Box` 只应用一次 `WindowInsets.safeDrawing`，feature 页面不得再自行加系统栏 padding。权限页与所有导航目标共享这同一份内缩，避免双重 padding。

---

## feature/*

| 模块 | 职责 | 关键状态 |
|---|---|---|
| `feature/capture` | 取景、快门、版式、风格条、翻转引导、录制、RAW | `CaptureUiState`（不可变快照）+ `SequentialStage`；录制状态只有一份 `recording: RecordingState`，`recordingActive` / `recordingPhase` / `recordingSeconds` 均为其投影 |
| `feature/gallery` | 相册栅格、详情、再编辑、分享、删除 | `GalleryUiState` / `DetailUiState` |
| `feature/capabilities` | 设备能力报告 | `CapabilityUiState` |
| `feature/settings` | 设置开关与 `.cube` 导入 | `SettingsSnapshot` / `LutUiState` |

界面 Composable 不直接调用 `CameraController`；`feature:capture` 的 `PreviewHost` 实现 `CameraPreviewHost` 并持有 `PreviewView`，ViewModel 通过 `CameraPreviewHost` 与 `CameraController` 交互。

`feature/gallery` 的 `DetailViewModel.saveAsNew` 使用 `PhotoPersistence.saveAsNew`：先 `saveAsNewReference` 把新 captureId 指向同一 `originalSetId`，再发布新的 SDR 处理版与 sidecar，不复制原图。只有 `DetailViewModel.delete` 提供删除：先解析 captureId，再删除 MediaStore 行并调用 `CaptureStorage.deleteReference`；相册栅格是只读列表，不持有删除入口。只删 MediaStore 行会让私有原图变成孤儿。

相册的数据与缩略图是两条可替换端口，界面只消费状态：

```kotlin
interface GalleryDataSource {
    suspend fun items(limit: Int = 400, knownCaptureIds: Map<String, String> = emptyMap()): List<GalleryItem>
    suspend fun captureIdOf(uri: Uri): String?
}
class MediaStoreGalleryDataSource(gallery: MediaStoreGallery) : GalleryDataSource

interface ThumbnailSource {
    fun visibleKeys(items: List<GalleryItem>, firstVisible: Int, count: Int): Set<String>
    suspend fun load(key: String): Bitmap?
}
class WindowThumbnailSource(prefetch: Int = 4, loader: suspend (String) -> Bitmap?) : ThumbnailSource

class GalleryViewModel(gallery: GalleryDataSource, storage: CaptureStorage,
                       thumbnailSource: ThumbnailSource, appContext: Context) : ViewModel() {
    fun refresh(); fun onResume(); fun onVisibleRange(firstVisible: Int, visibleCount: Int)
    companion object { const val THUMBNAIL_CACHE_LIMIT = 24 }
}
```

`GalleryContent` 只把 LazyGrid 实际布局出来的 `firstVisibleItemIndex` 与
`visibleItemsInfo.size` 交给 ViewModel；`WindowThumbnailSource` 在该区间上再加
`prefetch` 个后续项。ViewModel 只为这些 key 启动加载，离开窗口的 job 会被取消，
单张解码失败只留空位，不拖垮其他缩略图。已完成位图进入 `THUMBNAIL_CACHE_LIMIT` 的
LRU 缓存（约一屏 3×5 加预取），淘汰项同时从 `state.thumbnails` 移除；刷新时只保留仍在
列表中的 key。`GalleryViewModel.refresh` 在已有条目时保留列表（`loading` 只对空列表为真），
`onResume()` 是导航返回相册的显式刷新入口，首次加载失败后返回也会重试；
`GalleryScreen` 用共享的 `SkipFirstResumeEffect` 跳过首次 ON_RESUME，避免与构造时的
首轮加载重复。相册不提供删除；破坏性删除只经详情确认。
`GalleryDataSource`/`ThumbnailSource` 的生产实现分别包住 `MediaStoreGallery` 与
`loadThumbnail(Uri)`，仪器测试用内存实现验证刷新、重试、窗口加载与缓存上限。

`DetailViewModel` 同样提供 `onResume()` 与 `retry()`：`onResume()` 只刷新 captureId /
sidecar / 原图元数据，不进入 loading、不清空预览、选择或保存提示；解析不到 captureId 的
瞬时失败保留既有原图与可编辑状态，避免后续删除丢失私有原图。任何编辑过的风格/版式
不会被自动刷新覆盖。`retry()` 按失败阶段分流：载入失败重新 `load`，渲染失败用当前
风格/版式重新渲染（不回退 sidecar），保存失败重试保存；删除失败只提供
`action_dismiss` 关闭提示（不把“重试”伪装成清空错误），再次删除必须重新确认。
载入/渲染失败只显示错误与重试，不再同时显示「照片不可读」或「缺少原图」。详情页的删除、
设置页的 LUT 移除都必须先弹确认对话框，取消路径不调用 ViewModel；删除进行中禁用删除、
保存动作与对话框确认，重复调用被 ViewModel 挡住。只读详情把风格条、强度滑杆、版式分段、
主画面切换与另存为一起禁用（`SliderRow`/`HairlineSlider` 新增 `enabled`，禁用时不挂手势、
只保留 disabled 语义），查看、分享与删除仍然可用。相册与设置页共用
「RAW/视频在系统相册、HEIF/HDR 取决于设备能力」的中英文说明。

`CaptureUiState` 的录制投影与动作门控：

```kotlin
val recording: RecordingState                  // 唯一来源，由 coordinator.state 直接赋值
val recordingActive: Boolean                   // phase ∈ {STARTING, RECORDING, FINALIZING}
val recordingPhase: RecordingPhase get() = recording.phase
val recordingSeconds: Int get() = (recording.elapsedNanos / 1e9).toInt()
val busy: Boolean get() = busyReason != null           // busyReason: BusyReason?
val actionEnabled: Boolean get() = !busy && !recordingActive
val rebindEnabled: Boolean get() = actionEnabled && sequentialStage == SequentialStage.IDLE
val canShoot: Boolean get() = actionEnabled && hint != CaptureHint.NO_CAMERA
val composedVideo: Boolean get() = videoMode && dualVideoAllowed
val shutterEnabled: Boolean                    // 视频=canShoot || recordingActive；照片=非 pending/等待翻转
fun beginPhotoShutter(): CaptureUiState?       // 同步 pending 占位，重复点击返回 null
fun retryAfterError()                          // 能力探测失败时先重新 probe；否则清提示并用页面 owner 重开预览
```

快门只有一个同步入口：`beginPhotoShutter()` 先把 `shutterPending` 落到状态里，再启动拍摄
协程；同一帧内的第二次点击拿不到占位，因此不会重复拍照。`sequentialStage == AWAITING_FLIP`
时快门禁用；录制中仍可停止。忙碌或录制中，模式、RAW、版式、主次、风格、闪光灯、手动参数等
入口统一被 `actionEnabled` 挡住。顺序拍摄已有一帧在内存（`AWAITING_FLIP` / `AWAITING_SECOND_SHUTTER`）
时，模式、RAW、主次互换与双摄设置等会重绑/独占相机会话的入口改由 `rebindEnabled` 拒绝，页面回调
入口也各自复查；风格/闪光灯/手动参数不受影响，避免第一张原图随旧会话丢失。

```kotlin
enum class BusyReason { OPENING_CAMERA, CAPTURING, SWITCHING_LENS, CAPTURING_SECONDARY, COMPOSING, SAVING_PRIMARY, RAW }
enum class CaptureErrorKind { CAMERA_REJECTED_SESSION, CAMERA_UNAVAILABLE, CAPTURE_FAILED, BOTH_FRAMES_FAILED,
    SECONDARY_FRAME_FAILED, SAVE_PRIMARY_FRAME_FAILED, LENS_SWITCH_FAILED, RESTORE_PREVIEW_FAILED,
    HEIF_EXPORT_FAILED, RAW_UNAVAILABLE, RAW_PARTIAL_FAILED, RAW_FAILED, RECORDING_FAILED,
    RECORDING_START_FAILED, CAPABILITY_PROBE_FAILED, ORIGINALS_INCOMPLETE, PROCESSED_SAVE_FAILED }
data class CaptureError(val kind: CaptureErrorKind, val rawSavedCount: Int = 0,
                        val rawRole: LensRole? = null, val recordingFailure: RecordingFailure? = null,
                        val originalIssues: Map<LensRole, OriginalIssue> = emptyMap())
enum class OriginalIssue { MISSING, NO_GAIN_MAP, SAVE_FAILED }
enum class HdrNotice { FORMAT_UNSUPPORTED, PAIR_UNSUPPORTED, PRIMARY_ROLE_UNSUPPORTED,
                       SECONDARY_ROLE_UNSUPPORTED, CAMERA_REJECTED }
enum class SavedNoteKind { RAW_SEQUENTIAL_FALLBACK, HDR_ORIGINAL_KEPT, HDR_BOTH_KEPT, HDR_NO_GAIN_MAP, PRIMARY_ONLY, SECONDARY_ONLY }
data class SavedNote(val kinds: List<SavedNoteKind>, val originalsMissing: Boolean,
                     val width: Int?, val height: Int?, val rawFiles: Int, val rawTotalKb: Long)
fun CaptureUiState.applySessionState(session: CaptureSessionState): CaptureUiState

data class ThumbnailUpdate(val generation: Int, val thumbnails: Map<String, Bitmap>)
fun CaptureUiState.applyThumbnailUpdate(update: ThumbnailUpdate, activeGeneration: Int): CaptureUiState
fun CaptureUiState.withCommittedLayout(layout: CompositeLayout): CaptureUiState?
fun CaptureUiState.commitLayout(layout: CompositeLayout, recordComposition: (CompositeLayout) -> Unit): CaptureUiState?

interface CompositionSettingsRecorder { suspend fun record(layout: CompositeLayout) }
class CameraCompositionSettingsRecorder(controller: CameraController) : CompositionSettingsRecorder
```

- 缩略图任务带 generation；旧任务返回只允许写入与当前 generation 匹配的缩略图，且永远不写
  `selectedEntryId`。刷新入口先取消上一轮渲染再启动新任务，拖动滑杆不会无界排队；
  `styleEntries` 在 IO 上刷新，缩略图使用当前条目快照，用户新选的风格保持不变。
- 照片并发会话的四种版式都直接排布两路真实 `PreviewView`：小窗可拖动/缩放，上下与左右
  分屏各占一半，叠化按 `blendOpacity` 显示副画面；手势只在松手时提交一次版式。
- 视频取景与 MP4 使用同一处理器布局。四种版式均可在开录前提交；小窗拖动/缩放在松手时提交。双摄的 `CompositionSettingsRecorder.record()` 委托 `CameraController.updateComposition`；单后置不提交 recorder。`withCommittedLayout` 在忙碌或 STARTING / RECORDING / FINALIZING 时返回 null。
- 界面的忙碌、错误、降级、HDR 与保存提示全部是类型化状态：`BusyReason`、`CaptureError`、
  `DegradeReason`、`HdrNotice`、`SavedNote`。ViewModel 不持有任何用户可见字符串，原始
  `CaptureFailure`/`RecordingStateReducer` 文本只进日志；Compose 在 `core:ui` 资源里按类型与
  locale 中立的数值（RAW 已保存路数、录像 `errorCode`、尺寸/计数）生成中英文文案。
  失败时界面读取 `CaptureUiState.error`，不再从 phase 重新派生，所以 Dismiss 能真正清除、
  Retry 会清提示并重开预览。保存成功用 `recordingSaved` 标记、由界面本地化。

`CaptureContent` 是无状态外壳（公开供 Compose 仪器测试用可控状态驱动）；模式切换、RAW、主次互换与双摄设置由 `rebindEnabled` 门控，其余会话入口由 `actionEnabled` 门控，录制中快门仍可停止。手动面板的 `SliderRow` 把 `enabled` 传入滑杆本体，门控时语义树不再暴露 `SetProgress`。页面 detach 只摘 Surface，不 unbind、不停止 Service。`app` 的 `androidTest` 依赖 Compose `ui-test-junit4` / `ui-test-manifest` 与 AndroidX test runner/core/ext，运行器为 `androidx.test.runner.AndroidJUnitRunner`。

`feature:capture` 的 `src/test` 用 MockK 构造真实 `CaptureViewModel`，检查双击快门、视频版式提交、SAVED/FAILED 投影与失败提示 Dismiss/Retry；执行 `:feature:capture:testDebugUnitTest` 不需要设备。
