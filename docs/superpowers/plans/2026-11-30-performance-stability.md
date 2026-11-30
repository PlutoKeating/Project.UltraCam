# UltraCam Resolution and Performance Stability Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 按模式选择真实分辨率策略，把 LUT 读取与拍照字节拷贝移出主线程，并验证稳定性；不设置耗时或内存硬门槛。

**Architecture:** `core:model` 保存纯分辨率策略；`core:camera` 按策略构造 UseCase 并在 IO dispatcher 拷贝拍照字节；`core:style` 提供 `sampleInto` 无返回分配采样；`core:storage` 在 IO dispatcher 预加载 LUT；feature 用 StateFlow 消费有界预加载结果。

**Tech Stack:** Kotlin、CameraX 1.7.0、Coroutines/StateFlow、JUnit、Compose instrumentation。

**Spec:** `docs/superpowers/specs/2026-11-30-release-hardening-design.md`

**Prerequisites:** 相机与录像可靠性计划全部完成；格式与持久化计划的共享 Android 测试基础设施完成；UI/UX 计划的 Compose UI 测试依赖完成；已连接 API34 模拟器用于 connectedDebugAndroidTest。执行前工作区干净；任务提交使用精确路径 `git add`，不批量纳入并行任务的未提交文件。

## Global Constraints

- `applicationId = com.ultracam.app`、minSdk 33、targetSdk 36、compileSdk 37.1、JDK 17；Gradle 前设置 JDK 17 `JAVA_HOME`。
- 真机性能只验稳定性：无崩溃、无 ANR、无丢片、无永久 pending；模拟器只做 smoke，不写耗时/内存硬门槛。
- 并发照片目标尺寸必须是 `min(1920×1440, verified concurrent pair size)`；顺序/单摄使用传感器上限，成片长边上限 2560。
- 不在 Composable `remember` 中同步读盘；不在主线程复制 JPEG 字节。
- 不提交构建产物、缓存、密钥或个人机器路径；提交者 `PlutoKeating <plutokeating@users.noreply.github.com>`，禁止 Agent 署名。

## Review Focus

- **顺序模式仍用 1920×1440**：策略测试覆盖单摄/顺序全分辨率与并发 `min()` 上限，并断言实际 `ResolutionSelector` 被使用。
- **风格预览同步读盘**：Compose 测试断言 `CaptureRoute` 首帧不调用 `StyleRepository.lut()`，预加载完成后 live preview `look` 更新。
- **3D LUT 每像素分配**：`sampleInto` 返回 Unit，测试断言与原 `sample()` 等价；不把“无分配”写成不可观测断言。
- **JPEG 主线程拷贝**：纯测试验证 `CaptureByteCopier.copy` 的真实字节；仪器测试验证 `CameraController` 注入的 dispatcher 记录 IO 执行。
- **稳定性优先**：测试只断言无 crash/ANR/丢片，不以毫秒数判定通过。

---

## Task 1: Mode-Aware Resolution Strategy and Real Binding Use

**Files:**
- Create: `core/model/src/main/java/com/ultracam/app/core/model/CaptureResolutionPolicy.kt`
- Modify: `core/camera/src/main/java/com/ultracam/app/core/camera/CameraController.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureViewModel.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt`
- Test: `core/model/src/test/java/com/ultracam/app/core/model/CaptureResolutionPolicyTest.kt`

**Interfaces:**
- Produces: `data class CaptureResolution(val back: ImageSize, val front: ImageSize?)`。
- Produces: `fun resolve(mode: CaptureMode, pair: ConcurrentPair?, cameras: List<CameraSummary>): CaptureResolution`；并发为 `min(1920×1440, pair.backMaxJpeg/frontMaxJpeg)`，单摄/顺序取对应 `CameraSummary.maxJpegSize`，无数据时回退到当前上限。
- Consumes: `openPhoto(..., capabilities: CameraCapabilities)` 将 capabilities 传入 `CameraController`，`bindSingle/bindConcurrent` 使用策略构造 `ResolutionSelector`。

- [ ] **Step 1: write failing tests**

覆盖并发 pair 上限小于/大于 1920×1440、单摄、顺序、缺 CameraSummary；断言并发绝不超过 pair 上限。

- [ ] **Step 2: run RED**

Run: `./gradlew :core:model:testDebugUnitTest --tests '*CaptureResolutionPolicyTest'`
Expected: FAIL。

- [ ] **Step 3: thread policy into binding**

`CaptureViewModel.openSession` 传入 capabilities；`CameraController.openPhoto` 接收 capabilities，并使用 `CaptureResolutionPolicy.resolve` 的尺寸构建 UseCase；`toggleMirrorPrimary` 仍不重绑已开启的视频会话。

- [ ] **Step 4: update truthful UI label**

`CaptureScreen.resolutionLabel` 使用策略结果，不再显示并发传感器全尺寸。

- [ ] **Step 5: run GREEN**

Run: `./gradlew :core:model:testDebugUnitTest :core:camera:assembleDebug :feature:capture:assembleDebug :app:assembleDebug`
Expected: pass。

- [ ] **Step 6: commit**

```bash
git add core/model/src/main/java/com/ultracam/app/core/model/CaptureResolutionPolicy.kt core/model/src/test/java/com/ultracam/app/core/model/CaptureResolutionPolicyTest.kt core/camera/src/main/java/com/ultracam/app/core/camera/CameraController.kt feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureViewModel.kt feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt
git commit -m "perf(camera): 按模式选择真实分辨率策略"
```

## Task 2: Suspend-Based LUT Preload and Bound State

**Files:**
- Modify: `core/style/src/main/java/com/ultracam/app/core/style/StyleRepository.kt`
- Modify: `core/storage/src/main/java/com/ultracam/app/core/storage/FileStyleRepository.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureViewModel.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt`
- Modify: `feature/capture/build.gradle.kts`（无条件确保 Compose test 依赖）
- Test: `core/storage/src/test/java/com/ultracam/app/core/storage/FileStyleRepositoryTest.kt`
- Test: `feature/capture/src/androidTest/java/com/ultracam/app/feature/capture/LutPreloadTest.kt`

**Interfaces:**
- Produces: `suspend fun StyleRepository.preload(ids: Set<String>): Map<String, CubeLut>`。
- Produces: `FileStyleRepository(root: File, ioDispatcher: CoroutineDispatcher = Dispatchers.IO)` 内部构造，公开 Android 构造委托给它。
- Produces: `CaptureUiState.loadedLuts: Map<String, CubeLut>`，只包含当前可见/预取窗口内的最多 4 项。
- Consumes: 格式与持久化计划 Task 1 的测试基础设施；UI 计划 Task 1 的 Compose 测试依赖。

- [ ] **Step 1: write failing tests**

JVM 测试用临时目录与注入 dispatcher，断言 `preload` 在 IO 读取并填充 LRU，且超过 4 个 id 时 `loadedLuts` 只保留当前可见/预取窗口（ViewModel 纯函数单测）；Compose 测试断言 `CaptureRoute` 首帧不调用 `lut()`，且 live preview `look` 随预加载结果更新，不把缩略图当作唯一目标。

- [ ] **Step 2: run RED**

Run: `./gradlew :core:storage:testDebugUnitTest --tests '*FileStyleRepositoryTest' :feature:capture:connectedDebugAndroidTest --tests '*LutPreloadTest'`
Expected: FAIL。

- [ ] **Step 3: implement preload and consumption**

`FileStyleRepository.preload` 用注入 dispatcher 读取解析；ViewModel 在风格条目变化时只预加载当前可见窗口；`CaptureScreen` 从 `state.loadedLuts` 读取 live preview LUT，不在 `remember` 读盘。

- [ ] **Step 4: run GREEN**

Run: `./gradlew :core:storage:testDebugUnitTest :feature:capture:connectedDebugAndroidTest :feature:capture:assembleDebug`
Expected: pass。

- [ ] **Step 5: commit**

```bash
git add core/style/src/main/java/com/ultracam/app/core/style/StyleRepository.kt core/storage/src/main/java/com/ultracam/app/core/storage/FileStyleRepository.kt core/storage/src/test/java/com/ultracam/app/core/storage/FileStyleRepositoryTest.kt feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureViewModel.kt feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt feature/capture/build.gradle.kts feature/capture/src/androidTest/java/com/ultracam/app/feature/capture/LutPreloadTest.kt
git commit -m "perf(style): LUT 后台预加载并移除组合期读盘"
```

## Task 3: Bounded LUT Sampling and Texture Buffer Scope

**Files:**
- Modify: `core/style/src/main/java/com/ultracam/app/core/style/CubeLut.kt`
- Modify: `core/style/src/main/java/com/ultracam/app/core/style/StyleRasterizer.kt`
- Test: `core/style/src/test/java/com/ultracam/app/core/style/CubeLutSamplingTest.kt`

**Interfaces:**
- Produces: `fun sampleInto(r: Float, g: Float, b: Float, out: FloatArray): Unit`；`sample()` 保留并委托 `sampleInto`。
- Produces: per-invocation `val sampleBuffer = FloatArray(3)`，不做 object 级共享。

- [ ] **Step 1: write failing equivalence test**

随机点、边界点和 identity LUT 断言 `sampleInto` 与 `sample()` 数值一致；测试只断言 API 返回 Unit 与数值等价，不伪造“无分配”观测。

- [ ] **Step 2: run RED**

Run: `./gradlew :core:style:testDebugUnitTest --tests '*CubeLutSamplingTest'`
Expected: FAIL。

- [ ] **Step 3: implement bounded sampling**

`sampleInto` 写传入数组；`StyleRasterizer.apply` 内部创建局部 `FloatArray(3)` 并复用；把 `blurred` 初始化改成仅 `SOFT_SKIN`/`GLOW` 计算（含 `FILM` 在内其余模式为 null），同时把 `when (look.texture)` 移到 `blurred != null` 判断之外，仅在 `SOFT_SKIN`/`GLOW` 分支读取 `blurred[index]`，确保 `FILM` 的色偏逻辑仍执行且不计算模糊。

- [ ] **Step 4: run GREEN**

Run: `./gradlew :core:style:testDebugUnitTest :core:render:testDebugUnitTest :app:assembleDebug`
Expected: pass。

- [ ] **Step 5: commit**

```bash
git add core/style/src/main/java/com/ultracam/app/core/style/CubeLut.kt core/style/src/main/java/com/ultracam/app/core/style/StyleRasterizer.kt core/style/src/test/java/com/ultracam/app/core/style/CubeLutSamplingTest.kt
git commit -m "perf(style): 有界 LUT 采样与纹理缓冲"
```

## Task 4: Background Capture Byte Copy and Smoke Verification

**Files:**
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/CaptureByteCopier.kt`
- Modify: `core/camera/src/main/java/com/ultracam/app/core/camera/CameraController.kt`
- Test: `core/camera/src/test/java/com/ultracam/app/core/camera/CaptureByteCopierTest.kt`
- Test: `core/camera/src/androidTest/java/com/ultracam/app/core/camera/CaptureByteCopyTest.kt`
- Modify: `docs/VERIFICATION.md`

**Interfaces:**
- Produces: `object CaptureByteCopier { fun copy(buffer: ByteBuffer): ByteArray }`。
- Produces: `CameraController(..., captureDispatcher: CoroutineDispatcher = Dispatchers.IO)`；拍照回调只保留 `ImageProxy` 引用，字节复制与 `image.close()` 在 `captureDispatcher` 上完成。
- Produces: 仪器测试用注入 dispatcher 记录执行线程，断言不等于 Main。

- [ ] **Step 1: write failing tests**

纯测试断言真实 ByteBuffer 字节完整复制；仪器测试在 API34 模拟器执行单摄拍照并断言 dispatcher 记录 IO 执行。测试不设耗时阈值。

- [ ] **Step 2: run RED**

Run: `./gradlew :core:camera:testDebugUnitTest --tests '*CaptureByteCopierTest' :core:camera:connectedDebugAndroidTest --tests '*CaptureByteCopyTest'`
Expected: FAIL。

- [ ] **Step 3: move copy off Main**

`take()` 在 `onCaptureSuccess` 中不直接复制；`withContext(captureDispatcher)` 中调用 `CaptureByteCopier.copy` 并关闭 ImageProxy；`CancellationException` 继续抛出。

- [ ] **Step 4: smoke verification**

在 API34 模拟器执行启动、权限、单摄拍照、顺序降级、风格切换、相册再编辑、录像停止的 smoke，并记录“未观察崩溃/ANR/丢片/永久 pending”；真机稳定性仍留给用户门控。

- [ ] **Step 5: run GREEN and commit**

Run: `./gradlew :core:camera:testDebugUnitTest :core:camera:connectedDebugAndroidTest testDebugUnitTest lintDebug assembleDebug`
Expected: pass。

```bash
git add core/camera/src/main/java/com/ultracam/app/core/camera/CaptureByteCopier.kt core/camera/src/main/java/com/ultracam/app/core/camera/CameraController.kt core/camera/src/test/java/com/ultracam/app/core/camera/CaptureByteCopierTest.kt core/camera/src/androidTest/java/com/ultracam/app/core/camera/CaptureByteCopyTest.kt docs/VERIFICATION.md
git commit -m "perf(camera): 拍照字节后台复制并记录模拟器 smoke"
```

## Self-Review

- 分辨率策略有真实绑定消费点，UI 标签显示真实尺寸。
- LUT IO、采样边界、JPEG 拷贝都有对应实现文件和可执行 RED。
- 模拟器结果只作为 smoke；真机稳定性保持用户门控，不设置硬性能门槛。
