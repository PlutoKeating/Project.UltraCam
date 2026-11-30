# UltraCam 相机与录像可靠性实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 修复双摄录像、会话降级、设置重协商、单路拍照失败丢片和录像生命周期，建立可验证的会话状态机与前台录像服务。

**Architecture:** `core:camera` 统一持有会话协调、录制状态与 CameraX 操作；`core:model` 存放纯状态与映射；`core:storage` 通过 `RecordingPersistence` 处理文件事务与 MediaStore 发布；`feature:capture` 只发送意图并渲染状态。照片继续走应用侧 CPU 合成，视频走 CameraX 并发合成。

**Tech Stack:** Kotlin、CameraX 1.7.0、LifecycleService、Coroutines/StateFlow、MediaStore、JUnit、Compose instrumentation tests。

**Spec:** `docs/superpowers/specs/2026-11-30-release-hardening-design.md`

## Global Constraints

- `applicationId = com.ultracam.app`、minSdk 33、targetSdk 36、compileSdk 37.1、JDK 17。
- 照片与视频使用不同管线；CameraX 并发拍照只承诺普通 JPEG，RAW/JPEG_R 的并发能力不得伪造。
- 所有 bind/unbind 串行化；录像 UseCase 的 LifecycleOwner 是 `CameraRecordingService`。
- 页面销毁只 detach Surface，不停止录像；录像中禁止会重绑会话的操作。
- 任何单路拍摄失败都必须保留成功画面；任何录制失败都不得留下永久 `IS_PENDING`。
- 进程死亡不自动续录；尝试抢救可播放 `.partial`，不可播放文件移入 `.corrupt` 供诊断。
- 不提交构建产物、缓存、密钥、密码或个人机器路径。
- 提交者固定为 `PlutoKeating <plutokeating@users.noreply.github.com>`，禁止 Agent 署名。

## Review Focus

- **同一相机 ID 被绑定两次**：`cameraIdsFor` 必须保证 back/front ID 不同，并在两种主次顺序下测试。
- **看门狗降级后仍重开并发**：降级必须更新有效会话状态，重开前停止旧 Watchdog。
- **录制中页面销毁**：detach/reattach 不中断，Service 持有 Finalize 工作。
- **单路拍照失败**：PrimaryOnly/SecondaryOnly/Failed 全组合有测试，成功帧必须落盘。
- **视频发布失败/进程死亡**：partial/ready/ledger 恢复测试覆盖重复发布与损坏文件。

---

## Task 1: 修正相机 ID、视频合成顺序与双摄开关语义

**Files:**
- Modify: `core/model/src/main/java/com/ultracam/app/core/model/CameraModels.kt`
- Modify: `core/camera/src/main/java/com/ultracam/app/core/camera/Capabilities.kt`
- Modify: `core/camera/src/main/java/com/ultracam/app/core/camera/CameraCapabilityProbe.kt`
- Modify: `core/camera/src/main/java/com/ultracam/app/core/camera/CameraController.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureViewModel.kt`
- Test: `core/camera/src/test/java/com/ultracam/app/core/camera/CameraMappingTest.kt`
- Test: `core/camera/src/test/java/com/ultracam/app/core/camera/CaptureModeNegotiatorTest.kt`

**Interfaces:**
- Produces: `data class CameraIds(val backId: String, val frontId: String)`。
- Produces: `fun cameraIdsFor(pair: ConcurrentPair): CameraIds`，保留设备探测出的真实 ID，并对空值、`"unknown"`、相同 ID 抛 `IllegalArgumentException`。
- Produces: `enum class VideoLayerRole { FULLSCREEN, OVERLAY }`。
- Produces: `fun videoLayerRoles(layout: CompositeLayout): Pair<VideoLayerRole, VideoLayerRole>`，返回顺序固定为 `[BACK config, FRONT config]`。
- Consumes: `ConcurrentPair`、`CompositeLayout`、`LensRole`。

- [ ] **Step 1: 写失败测试**

`CameraMappingTest` 使用动态 fixture `backId="2"`、`frontId="7"`：`cameraIdsFor` 原样返回两个 ID；空、`unknown`、相同 ID 均抛异常。`videoLayerRoles(DEFAULT)` 返回 `FULLSCREEN to OVERLAY`，`primaryIsBack=false` 返回 `OVERLAY to FULLSCREEN`，`FULL_BLEND` 返回 `FULLSCREEN to OVERLAY`。更新 negotiator 测试：`dualEnabled=false` 时必须返回 `SINGLE_BACK`。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :core:camera:testDebugUnitTest`
Expected: 新测试因类型/行为缺失失败。

- [ ] **Step 3: 实现纯映射并修正 Negotiator**

在 `core:model` 增加 `CameraIds`；在 camera 模块增加纯函数与 `VideoLayerRole`；`CaptureModeNegotiator` 在用户关闭双摄时直接返回 `SINGLE_BACK`。

- [ ] **Step 4: 修正视频绑定与动态合成顺序**

`CameraCapabilityProbe` 在两个真实 ID 无法转换或相同时不发布 `ConcurrentPair`，避免 `"unknown"` 进入绑定。`openVideo` 在并发模式固定使用 back/front 两个 config，主次只交换 `CompositionSettings`；在 `SINGLE_BACK` 模式只绑定后置 `Preview + VideoCapture`。`updateComposition` 按 `[BACK, FRONT]` 的 config 顺序把 `videoLayerRoles` 映射为 settings，不再固定 config[0] 全屏。`setLayout` 在双摄视频会话已开启时也更新 composition，不只录制中更新。

- [ ] **Step 5: 运行测试与构建**

Run: `./gradlew :core:camera:testDebugUnitTest :core:camera:assembleDebug :app:assembleDebug`
Expected: 全部通过。

- [ ] **Step 6: 提交**

```bash
git add core/model core/camera feature/capture
git commit -m "fix(camera): 修正双摄视频相机映射与主次合成"
```

## Task 2: 统一会话状态、Watchdog 与设置重协商

**Files:**
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/CaptureSessionState.kt`
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/CaptureSessionReducer.kt`
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/CameraSessionLease.kt`
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/WatchdogPolicy.kt`
- Modify: `core/camera/src/main/java/com/ultracam/app/core/camera/CameraSession.kt`
- Modify: `core/camera/src/main/java/com/ultracam/app/core/camera/SessionWatchdog.kt`
- Modify: `core/camera/src/main/java/com/ultracam/app/core/camera/CameraController.kt`
- Modify: `core/camera/src/main/java/com/ultracam/app/core/camera/RawCapturer.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureViewModel.kt`
- Test: `core/camera/src/test/java/com/ultracam/app/core/camera/CaptureSessionReducerTest.kt`
- Test: `core/camera/src/test/java/com/ultracam/app/core/camera/CameraSessionLeaseTest.kt`
- Test: `core/camera/src/test/java/com/ultracam/app/core/camera/WatchdogPolicyTest.kt`

**Interfaces:**
- Produces: `data class CaptureSessionState(val negotiation: Negotiation, val videoMode: Boolean = false, val runtimeDegraded: Boolean = false, val degradedReason: DegradeReason? = null)`；`mode`、`hint` 从 `negotiation` 投影，`dualVideoAllowed = mode == CONCURRENT && !runtimeDegraded`。
- Produces: `object CaptureSessionReducer { fun negotiate(state, capabilities, dualEnabled): CaptureSessionState; fun degrade(state, reason, capabilities): CaptureSessionState; fun setVideoMode(state, enabled, capabilities, dualEnabled): CaptureSessionState }`。
- Produces: `data class WatchdogCameraState(val closed: Boolean, val reason: DegradeReason?)` 与 `object WatchdogPolicy { fun reasonFor(states: List<WatchdogCameraState>): DegradeReason? }`；CameraState 错误码到 `DegradeReason` 的映射留在 Android 层，纯策略只判断是否有已关闭且带原因的物理相机。
- Produces: `internal class CameraSessionLease`，提供 `suspend fun <T> withLease(block: suspend () -> T): T`。
- Produces: `SessionWatchdog.watch(cameraInfos: List<CameraInfo>, onDegrade: (DegradeReason) -> Unit)`；CameraX 1.7 的 `ConcurrentCamera.cameras` 只有一个适配器 Camera，必须观察选中前后物理相机的 `CameraInfo.cameraState`。
- Produces: `CameraController.activeCameraInfos: List<CameraInfo>`，并发时按绑定的真实 camera ID 返回两个选中 `CameraInfo`，单摄时返回 `activeCamera.cameraInfo`。
- Produces: `CameraSession.withLease(block: suspend () -> T): T`；provider 初始化使用独立 Mutex，避免 lease 内调用 `provider()` 自锁。

- [ ] **Step 1: 写失败测试**

`CaptureSessionReducerTest` 覆盖：关闭双摄后 `SINGLE_BACK` 且 `dualVideoAllowed=false`；照片并发绑定失败降为 `SEQUENTIAL`；视频并发绑定失败降为 `SINGLE_BACK`；无前置时降为 `SINGLE_BACK`；看门狗降级后再次 negotiate 保持降级；`videoMode=true` 且 `dualVideoAllowed=false` 时仍允许单后置录像；切回照片时按 runtime degradation 恢复正确 fallback。`WatchdogPolicyTest` 覆盖多相机中任一 CLOSED 且 reason 非空才降级、全部正常时不降级、多个故障取首个原因。`CameraSessionLeaseTest` 用两个协程并发进入 lease，断言最大活跃数为 1。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :core:camera:testDebugUnitTest --tests '*CaptureSessionReducerTest' --tests '*WatchdogPolicyTest' --tests '*CameraSessionLeaseTest'`
Expected: FAIL。

- [ ] **Step 3: 实现纯状态 reducer**

`negotiate` 在 `runtimeDegraded=true` 时尊重既有降级：视频或无前置返回 `SINGLE_BACK`，照片且有前置返回 `SEQUENTIAL`，`degradedFromConcurrent=true`。`degrade` 接收 capabilities 并设置持久 runtime degradation。`setVideoMode` 保留 runtime degradation，不因切模式重试并发。`CaptureUiState` 的 `negotiation/mode/hint/dualVideoAllowed` 只通过同一个 `applySessionState` 投影更新，`degradeNote` 仍由 UI 持有。

- [ ] **Step 4: 收口 CameraSession 与 Watchdog**

`CameraSessionLease` 串行化全部 bind/unbind，实际 CameraX 调用限定在 `Dispatchers.Main`；`CameraSession.provider()` 使用独立 provider Mutex。Controller 的 `openPhoto/openVideo/bindLens/release` 与 `RawCapturer.captureDng` 在 lease 内执行，内部调用 `releaseLocked()`，禁止嵌套 `withLease`。`SessionWatchdog` 观察 `activeCameraInfos` 中的全部物理相机，用 `WatchdogPolicy` 统一处理非空 error；重开前先 `stop()`。

- [ ] **Step 5: 接入设置与视频门控**

`CaptureViewModel` 仅在 `dualCaptureEnabled` 变化时重新 negotiate；`ultraHdrPreferred` 变化且当前为单后置照片时重建照片会话；其他设置不重协商。`setDualEnabled` 只写设置，由 collector 统一处理。`openSession` 只在 `dualVideoAllowed=true` 时传 `concurrentPair`，否则传 `null` 绑定单后置。绑定失败先停 Watchdog，再 reducer 降级并只重开一次；fallback 再失败直接显示错误。看门狗注册改为 `controller.activeCameraInfos`；降级若正在录制，走停止/Finalize 路径且不中途重绑，未录制时才重开 fallback。

- [ ] **Step 6: 运行测试与构建**

Run: `./gradlew :core:camera:testDebugUnitTest :feature:capture:assembleDebug :app:assembleDebug`
Expected: 全部通过。

- [ ] **Step 7: 提交**

```bash
git add core/camera feature/capture
git commit -m "fix(camera): 统一会话降级与双摄视频门控"
```

## Task 3: 单路拍照失败回退与顺序拍摄保片

**Files:**
- Modify: `core/model/src/main/java/com/ultracam/app/core/model/CameraModels.kt`
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/CaptureResultAggregator.kt`
- Modify: `core/camera/src/main/java/com/ultracam/app/core/camera/CameraController.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureViewModel.kt`
- Test: `core/camera/src/test/java/com/ultracam/app/core/camera/CaptureResultAggregatorTest.kt`

**Interfaces:**
- Produces: `sealed interface CapturePairResult { data class Both(val primary: Shot, val secondary: Shot); data class PrimaryOnly(val primary: Shot); data class SecondaryOnly(val secondary: Shot); data object Failed }`。
- Produces: `suspend fun CameraController.captureBoth(flash: FlashSetting): CapturePairResult`。
- Produces: `object CaptureResultAggregator { fun aggregate(primary: Result<Shot>, secondary: Result<Shot>): CapturePairResult; fun singleOf(result: CapturePairResult): Shot? }`；`aggregate` 遇到 `CancellationException` 直接重抛。

- [ ] **Step 1: 写失败测试**

覆盖两路成功、主成功副失败、副成功主失败、两路失败；断言任何成功帧都能通过 `singleOf` 取出，Both 保留两张；`CancellationException` 不被转成 Failed。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :core:camera:testDebugUnitTest --tests '*CaptureResultAggregatorTest'`
Expected: FAIL。

- [ ] **Step 3: 实现并发结果汇总**

`captureBoth` 使用 `supervisorScope` 与两个独立 `async`，各路只捕获非取消异常，任一路失败不取消另一路；由 `CaptureResultAggregator.aggregate` 返回 `CapturePairResult`。

- [ ] **Step 4: 实现单路落盘**

`CaptureViewModel` 通过 `singleOf` 取出成功帧，调用 `renderSingle` 并保存；文案明确“副画面失败，已保存主画面”或反向提示。Both 仍走双图合成，Failed 显示错误。

- [ ] **Step 5: 顺序拍摄第二次失败保片**

第二张失败时把 `sequentialPrimary` 按单图保存；单图保存也失败时保留 `sequentialPrimary` 与 `AWAITING_FLIP` 状态并提供重试，不静默丢片。成功时仍走双图合成。

- [ ] **Step 6: 统一异常边界**

拍摄/渲染/MediaStore 异常转成 UI error；`CancellationException` 继续抛出，不吞取消。

- [ ] **Step 7: 运行测试与构建**

Run: `./gradlew :core:camera:testDebugUnitTest :feature:capture:assembleDebug :app:assembleDebug`
Expected: 全部通过。

- [ ] **Step 8: 提交**

```bash
git add core/model core/camera feature/capture
git commit -m "fix(capture): 单路失败保留成功画面"
```

## Task 4: 视频文件事务、幂等发布与崩溃恢复

**Files:**
- Create: `core/model/src/main/java/com/ultracam/app/core/model/RecordingModels.kt`
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/RecordingPersistence.kt`
- Create: `core/storage/src/main/java/com/ultracam/app/core/storage/CaptureFileStore.kt`
- Create: `core/storage/src/main/java/com/ultracam/app/core/storage/VideoRecoveryInspector.kt`
- Create: `core/storage/src/main/java/com/ultracam/app/core/storage/CapturePersistenceService.kt`
- Modify: `core/storage/src/main/java/com/ultracam/app/core/storage/MediaStoreGallery.kt`
- Modify: `core/storage/build.gradle.kts`（增加 `implementation(project(":core:camera"))` 以实现 consumer-owned port）
- Modify: `gradle/libs.versions.toml`
- Modify: `app/build.gradle.kts`
- Test: `core/storage/src/test/java/com/ultracam/app/core/storage/CaptureFileStoreTest.kt`
- Test: `core/storage/src/androidTest/java/com/ultracam/app/core/storage/MediaStorePublishTest.kt`

**Interfaces:**
- Produces: `data class RecordingMetadata(val captureId: String, val capturedAtMillis: Long, val width: Int, val height: Int, val hasAudio: Boolean)`。
- Produces: `data class PartialRecording(val captureId: String, val file: File)`。
- Produces: `data class RecordingRecovery(val captureId: String, val file: File?, val state: RecoveryState)`，`RecoveryState = PUBLISHED / READY / CORRUPT`；READY 表示已保留但发布重试失败。
- Produces: `interface RecordingPersistence { suspend fun newPartial(capturedAtMillis: Long, hasAudio: Boolean): PartialRecording; suspend fun finalizeReady(file: File): File; suspend fun publishReady(file: File, metadata: RecordingMetadata): Uri; suspend fun recover(): List<RecordingRecovery> }`。
- Produces: `data class VideoPlaybackInfo(val width: Int, val height: Int)` 与 `interface VideoPlaybackInspector { fun inspect(file: File): VideoPlaybackInfo? }`；Android 实现 `VideoRecoveryInspector` 用 `MediaMetadataRetriever`，不可播放返回 null。
- Produces: `class CaptureFileStore(root: File, inspector: VideoPlaybackInspector)`，负责 `.partial/.ready/.corrupt`、原子 rename、发布账本与恢复扫描；账本先记录 captureId/capturedAt/hasAudio，发布时补全尺寸与 URI。
- Produces: `class CapturePersistenceService(fileStore, gallery): RecordingPersistence`。
- Produces: `MediaStoreGallery.saveVideo(file: File, metadata: RecordingMetadata): Uri`，使用确定性文件名 `UltraCam_<captureId>.mp4` 并在插入前查询同路径旧条目，保证进程在“MediaStore 已发布、账本未更新”时重试仍不重复入库。

- [ ] **Step 1: 写失败测试**

覆盖 partial→ready 原子 rename、ready 发布成功后账本标记、发布失败保留 ready、重复 publish 不产生重复 MediaStore 行、损坏 partial 移入 corrupt、可播放 partial 抢救为 ready 并从 inspector 取得真实宽高；同步编写 `MediaStorePublishTest` 覆盖成功发布、失败清理与无永久 pending。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :core:storage:testDebugUnitTest --tests '*CaptureFileStoreTest' :core:storage:connectedDebugAndroidTest`
Expected: 单元测试与仪器测试均因实现缺失失败。

- [ ] **Step 3: 实现文件事务与账本**

`CaptureFileStore` 使用同目录 rename；账本记录 captureId/file/capturedAt/hasAudio/publishedUri/publishState，写入采用临时文件原子替换；恢复扫描幂等。`VideoRecoveryInspector` 用 `MediaMetadataRetriever` 读取 partial 的真实宽高，可播放才提升为 ready，否则移入 corrupt。

- [ ] **Step 4: 实现 MediaStore 视频发布**

`saveVideo` 先按确定性文件名与 `DCIM/UltraCam` 查询已有条目：已发布直接返回原 URI，残留 pending 删除后重试；新条目插入 `IS_PENDING=1`、复制文件、更新 0。失败删除 URI 并保留 ready 文件。

- [ ] **Step 5: 运行仪器测试**

在 version catalog 增加 AndroidX test runner/ext-junit/core 依赖，app 与 core:storage 设置 `testInstrumentationRunner`，core:storage 声明 androidTest 与 JUnit 依赖；在 API 34 模拟器验证成功发布、失败清理、无永久 pending；无设备时保留测试代码并在报告中标记未执行。

- [ ] **Step 6: 完成恢复扫描契约**

`CapturePersistenceService.recover()` 对每条记录完成 inspector 检查、ready 提升与发布重试，返回 PUBLISHED/READY/CORRUPT 列表；Task 5 将其接入 AppGraph、coordinator 与 Application 启动恢复。

- [ ] **Step 7: 运行测试与构建**

Run: `./gradlew :core:storage:testDebugUnitTest :core:camera:assembleDebug :app:assembleDebug lintDebug`
Expected: 全部通过。

- [ ] **Step 8: 提交**

```bash
git add core/model core/camera core/storage gradle/libs.versions.toml app/build.gradle.kts
git commit -m "fix(storage): 录像文件事务与崩溃恢复"
```


## Task 5: 前台录像服务与稳定 Surface 生命周期

**Files:**
- Create: `core/model/src/main/java/com/ultracam/app/core/model/RecordingState.kt`
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/RecordingSignal.kt`
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/RecordingStateReducer.kt`
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/RecordingWakeLock.kt`
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/RecordingSessionCoordinator.kt`
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/CameraRecordingService.kt`
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/RecordingNotificationFactory.kt`
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/RecordingServiceLocator.kt`
- Create: `app/src/main/java/com/ultracam/app/RecordingServiceLocatorImpl.kt`
- Create: `app/src/main/java/com/ultracam/app/AppRecordingNotificationFactory.kt`
- Modify: `app/src/main/java/com/ultracam/app/AppGraph.kt`
- Modify: `app/src/main/java/com/ultracam/app/UltraCamApplication.kt`
- Modify: `app/src/main/java/com/ultracam/app/ui/nav/UltraCamNavHost.kt`
- Modify: `core/camera/build.gradle.kts`
- Modify: `core/camera/src/main/java/com/ultracam/app/core/camera/CameraController.kt`
- Modify: `core/camera/src/main/AndroidManifest.xml`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `core/ui/src/main/res/values/strings.xml`
- Modify: `core/ui/src/main/res/values-en/strings.xml`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureViewModel.kt`
- Modify: `gradle/libs.versions.toml`
- Test: `core/camera/src/test/java/com/ultracam/app/core/camera/RecordingStateMachineTest.kt`

**Interfaces:**
- Consumes: `RecordingPersistence`、`PartialRecording`、`RecordingMetadata`、`RecordingRecovery`。
- Produces: `enum class RecordingPhase { IDLE, STARTING, RECORDING, FINALIZING, SAVED, FAILED }`。
- Produces: `data class RecordingState(val phase: RecordingPhase, val elapsedNanos: Long, val outputFile: File?, val error: String?)`。
- Produces: `sealed interface RecordingSignal { data object Started; data class Status(val elapsedNanos: Long); data class Finalized(val file: File, val errorCode: Int) }` 与纯 `RecordingStateReducer`。
- Produces: `interface RecordingNotificationFactory { val notificationId: Int; fun create(state: RecordingState): Notification; fun update(state: RecordingState); fun hide() }`。
- Produces: `interface RecordingServiceLocator { val coordinator: RecordingSessionCoordinator; val notifications: RecordingNotificationFactory }` 与进程级注册表。
- Produces: `CameraController.openVideo(owner, pair, layout)`（不再要求页面 host）、`attachPreviewSurface(slot: PreviewSlot, view: PreviewView)`、`detachPreviewSurface(slot)`、`startRecording(file: File, withAudio: Boolean): Flow<RecordingSignal>`、`suspend fun stopRecording()`。
- Produces: `RecordingSessionCoordinator.state: StateFlow<RecordingState>`、`fun launch(context: Context, pair: ConcurrentPair?, layout: CompositeLayout, withAudio: Boolean)`、`suspend fun start(owner: LifecycleOwner)`、`suspend fun stop()`；`launch` 保存进程内 pending request 并从可见页面启动 Service，Service 消费 request，避免把非 Parcelable DTO 塞进 Intent。
- Produces: `RecordingWakeLock.acquire()/release()`，录制开始到 Finalize 与持久化完成之间持有 `PARTIAL_WAKE_LOCK`。
- Produces: `CameraRecordingService` 作为录像 LifecycleOwner，通过 `RecordingServiceLocator` 获取进程级依赖；`START_NOT_STICKY`，null intent 不恢复录制。

- [ ] **Step 1: 写失败测试**

覆盖 IDLE→STARTING→RECORDING→FINALIZING→SAVED、重复 start/stop、停止超时、Finalize 错误、乱序/重复 Signal、页面 detach 不改变 RECORDING、通知停止与页面停止共用终态；断言 FAILED 时 outputFile 仍指向可恢复 `.partial`。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :core:camera:testDebugUnitTest --tests '*RecordingStateMachineTest'`
Expected: FAIL。

- [ ] **Step 3: 实现稳定 Preview 与文件输出**

`CameraController` 保留稳定 `Preview`；新增 Surface attach/detach；`startRecording` 使用 `FileOutputOptions` 写 `.partial`，把 CameraX 事件映射为 `RecordingSignal` Flow；收到 `VideoRecordEvent.Start` 后才进入 RECORDING，计时使用 `recordingStats.recordedDurationNanos`。`Recording` 强引用保持到 Finalize，`stopRecording()` 只发停止请求，不提前清空引用。

- [ ] **Step 4: 实现 RecordingSessionCoordinator**

Mutex 串行化 start/stop；`RecordingStateReducer` 保证 Finalize 只处理一次；成功后 `persistence.finalizeReady()` 再 `publishReady()`，失败保留 `.partial` 并进入 FAILED。收到停止请求先进入 FINALIZING，只有 Finalize 与持久化都结束后才释放 wake lock、通知和 Service；Finalize 等待超时 20 秒后按 FAILED 保留 partial，不再等待迟到的 Finalize。终态后 `controller.release()` 释放相机，页面若仍附着则重开普通预览会话。

- [ ] **Step 5: 实现前台 Service、通知与 app 组装**

`AppGraph` 创建 `CaptureFileStore`、`CapturePersistenceService`、`RecordingSessionCoordinator` 与通知工厂；`UltraCamApplication` 注册 `RecordingServiceLocator` 并在 IO scope 执行启动恢复，将 PUBLISHED/READY/CORRUPT 结果存入 `AppGraph.recordingRecoveries: StateFlow`。`CameraRecordingService` 使用 `LifecycleService`，通过 locator 获取依赖；`onStartCommand` 先 `ServiceCompat.startForeground()` 再绑定。声明 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_CAMERA`、`FOREGROUND_SERVICE_MICROPHONE`、`POST_NOTIFICATIONS`、`WAKE_LOCK`；Service 声明 `camera|microphone`，运行时按实际权限只传使用的 type。首次录像前请求通知权限，拒绝时仍允许录像并接受仅 Task Manager 可见。新增 `androidx.lifecycle:lifecycle-service` 依赖。

- [ ] **Step 6: 接入页面生命周期**

`CaptureScreen` detach 只移除 SurfaceProvider；返回时重新 attach；录制中禁用模式切换、RAW、换主次、手动参数和会重绑会话的设置。通知停止与页面停止走同一 coordinator。开始录像由 `CaptureViewModel` 从可见页面启动 Service；Service 绑定后页面通过 `RecordingPhase.STARTING` 重新 attach Composite Surface，不持有 Service 的 LifecycleOwner。

- [ ] **Step 7: 运行测试与构建**

Run: `./gradlew :core:camera:testDebugUnitTest :feature:capture:assembleDebug :app:assembleDebug lintDebug`
Expected: 全部通过。

- [ ] **Step 8: 提交**

```bash
git add core/model core/camera core/ui feature/capture app gradle/libs.versions.toml
git commit -m "feat(recording): 增加前台录像服务与稳定预览生命周期"
```

## Task 6: 录像交互、仪器测试与真机门控

**Files:**
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureViewModel.kt`
- Modify: `app/build.gradle.kts`（增加 Compose UI test 与 AndroidX test 依赖、`testInstrumentationRunner`）
- Create: `app/src/androidTest/java/com/ultracam/app/RecordingLifecycleTest.kt`
- Modify: `docs/API.md`
- Modify: `docs/ARCHITECTURE.md`
- Modify: `docs/VERIFICATION.md`

**Interfaces:**
- Consumes: `RecordingState`、`RecordingSessionCoordinator`、`CaptureSessionState`。
- Produces: 可见录制状态、停止动作、后台返回恢复、冲突操作禁用与错误提示。

- [ ] **Step 1: 写仪器测试**

覆盖开始→后台→返回不中断、锁屏后 elapsed 继续增长、通知停止、录制中模式切换被禁用、无音频权限无声录制；Finalize 失败由状态机单测覆盖，并在模拟器手动注入停止超时验证错误提示。

- [ ] **Step 2: 运行仪器测试确认失败**

Run: `./gradlew :app:connectedDebugAndroidTest`
Expected: 当前实现至少在后台中断或冲突操作禁用用例上失败。

- [ ] **Step 3: 修正 UI 状态与控件**

录制状态使用统一 `RecordingState`；移除页面独立计时；忙碌/录制中禁用冲突入口；错误提供明确恢复动作。

- [ ] **Step 4: 重跑仪器测试**

Run: `./gradlew :app:connectedDebugAndroidTest`
Expected: API 34 模拟器上通过；硬件并发用例在真机补充。

- [ ] **Step 5: 更新验收文档**

记录模拟器结果、真机未覆盖项、双摄录像前后画面 identity 验证、后台/锁屏/来电/低存储场景。

- [ ] **Step 6: 完整门控**

Run: `./gradlew testDebugUnitTest lintDebug assembleDebug`
Expected: 全部通过。

- [ ] **Step 7: 提交**

```bash
git add app feature/capture docs/API.md docs/ARCHITECTURE.md docs/VERIFICATION.md
git commit -m "test(recording): 补齐录像生命周期验收"
```

## Self-Review

- 每个任务都能独立编译和测试；Task 4/5 的接口先定义再接实现。
- 相机 ID、降级、单路失败、Surface 重挂、文件恢复都有明确回归测试。
- 真机硬件验收保持独立门控，不用模拟器结果替代 HAL 结论。
- 本计划只覆盖设计批次 1；格式、UI/UX 与发布工程使用后续独立计划。
