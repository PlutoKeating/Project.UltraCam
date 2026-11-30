# UltraCam Data and Format Correctness Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 修复相册角色重排与再编辑设置丢失，按真实能力矩阵扩展 RAW、Ultra HDR、HEIF，并建立照片发布事务、崩溃恢复和孤儿清理。

**Architecture:** `core:model` 保存角色、格式和能力状态；`core:gallery` 负责 sidecar v2 兼容；`core:storage` 保存角色原图、发布事务与恢复账本；`core:camera` 只做精确能力探测和相机采集；`core:render` 负责 SDR 处理版；feature 只消费状态与发送意图。

**Tech Stack:** Kotlin、Camera2/CameraX 1.7.0、AndroidX HeifWriter、MediaStore、Coroutines、JUnit、AndroidX Test。

**Spec:** `docs/superpowers/specs/2026-11-30-release-hardening-design.md`

## Global Constraints

- `applicationId = com.ultracam.app`、minSdk 33、targetSdk 36、compileSdk 37.1、JDK 17；所有 `./gradlew` 命令执行前必须把 `JAVA_HOME` 指向 JDK 17。

**Prerequisite:** 先完成 `docs/superpowers/plans/2026-11-30-camera-recording-reliability.md` 的全部任务，尤其 `CapturePersistenceService` 与 `RecordingPersistence` 已存在；本计划在此之上扩展照片事务与恢复。
- RAW DNG 保持原始，不烧入风格或水印；每路一个 DNG，处理作用于伴随 JPEG/HEIF。
- Ultra HDR 保留 HDR 原片并输出 SDR 处理版；首版不承诺 gain-map HDR HEIF。
- 双 RAW/双 JPEG_R 的并发能力必须经过 Camera2 精确 session 门控；仅在 API 35+ 且设备报告 `INFO_SESSION_CONFIGURATION_QUERY_VERSION` 可用时可标为 VERIFIED，API 33/34 或查询不可用只能标为 UNVERIFIED 并禁用并发高阶格式，双 RAW 可走明确标注的顺序路径。
- 任何保存失败都回滚 staged 文件与 pending 媒体；取消协程继续抛出。
- 只清理 UltraCam 自己写入的媒体和私有文件；引用中的原图不得删除。
- 不提交构建产物、缓存、密钥、密码或个人机器路径；提交者为 `PlutoKeating <plutokeating@users.noreply.github.com>`，禁止 Agent 署名。

## Review Focus

- **换主次只改元数据**：RED BACK / BLUE FRONT 哨兵必须实际交换像素，双交换回到原图。
- **v1 sidecar 迁移误判角色**：`lensLabel=front` 的 legacy primary/secondary 要映射成 FRONT/BACK。
- **RAW 用错帧**：ImageProxy timestamp 必须精确匹配 `SENSOR_TIMESTAMP`，不能取“最新结果”。
- **HDR 原片被 SDR 管线重编码**：HDR 字节与 gain map 原样保留，SDR 是独立产物。
- **HEIF/MediaStore 假成功**：EOS、publish update 行数和资源释放都必须验证。

---

## Task 1: Shared Android Test Infrastructure

**Files:**
- Modify: `gradle/libs.versions.toml`
- Modify: `core/storage/build.gradle.kts`
- Modify: `core/camera/build.gradle.kts`
- Modify: `core/render/build.gradle.kts`
- Modify: `app/build.gradle.kts`
- Test: `app/src/androidTest/java/com/ultracam/app/TestInfrastructureSmokeTest.kt`

**Interfaces:**
- Produces: AndroidX test runner/ext-junit/core aliases and JUnit/coroutines-test dependencies for modules owning JVM or instrumented tests.
- Produces: `testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"` in `app`, `core:storage`, `core:camera`, `core:render`.
- Produces: a smoke instrumented test that passes on the API 34 emulator.

- [ ] **Step 1: write the failing smoke test**

Create an instrumented test asserting the app package and a trivial AndroidX assertion. It must fail to compile before dependencies and runner are configured.

- [ ] **Step 2: run the test to verify RED**

Run: `./gradlew :app:connectedDebugAndroidTest --tests '*TestInfrastructureSmokeTest'`
Expected: FAIL with missing AndroidX test symbols or no runner.

- [ ] **Step 3: add dependencies and runners**

Add JUnit and coroutines-test to `core:storage` JVM tests. Add AndroidX runner/ext-junit/core to `core:storage`, `core:camera`, `core:render`, and `app` androidTest. Set `testInstrumentationRunner` in those four modules. Do not add Compose test dependencies here; the UI plan owns them.

- [ ] **Step 4: run GREEN and build**

Run: `./gradlew :app:connectedDebugAndroidTest --tests '*TestInfrastructureSmokeTest' :core:storage:testDebugUnitTest :core:camera:assembleDebug :core:render:assembleDebug`
Expected: all pass.

- [ ] **Step 5: commit**

```bash
git add gradle/libs.versions.toml core/storage/build.gradle.kts core/camera/build.gradle.kts core/render/build.gradle.kts app/build.gradle.kts app/src/androidTest
git commit -m "test: establish shared Android test infrastructure"
```

---

## Task 2: Role-Keyed Originals, Sidecar v2 and Gallery Re-Edit

**Files:**
- Create: `core/model/src/main/java/com/ultracam/app/core/model/CaptureModels.kt`
- Create: `core/storage/src/main/java/com/ultracam/app/core/storage/RoleOriginalStore.kt`
- Modify: `core/gallery/src/main/java/com/ultracam/app/core/gallery/SidecarCodec.kt`
- Modify: `core/storage/src/main/java/com/ultracam/app/core/storage/CaptureStorage.kt`
- Modify: `core/render/src/main/java/com/ultracam/app/core/render/ImagePipeline.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureViewModel.kt`
- Modify: `feature/gallery/src/main/java/com/ultracam/app/feature/gallery/DetailScreen.kt`
- Modify: `core/storage/build.gradle.kts`
- Test: `core/model/src/test/java/com/ultracam/app/core/model/RoleOriginalsTest.kt`
- Test: `core/gallery/src/test/java/com/ultracam/app/core/gallery/SidecarCodecTest.kt`
- Test: `core/storage/src/test/java/com/ultracam/app/core/storage/RoleOriginalStoreTest.kt`

**Interfaces:**
- Produces: `data class RoleOriginals(val backJpeg: ByteArray, val frontJpeg: ByteArray?)`，提供 `ordered(primaryIsBack: Boolean): Pair<ByteArray, ByteArray?>`；替换现有 `CaptureOriginals(primaryJpeg, secondaryJpeg?)` 的所有生产与消费点，避免两份同义模型。
- Produces: `class RoleOriginalStore(root: File)`，新写入 `back.jpg` / `front.jpg`，读取时迁移 legacy `primary.jpg` / `secondary.jpg`。
- Produces: `CaptureSidecar` v2 字段 `mirrorFront: Boolean = true`、`watermarkText: String? = null`；v1 解码使用该默认值。
- Consumes: `RawCapturePair`、`CompositeLayout`、`StyleParams`。

- [ ] **Step 1: 写失败测试**

`RoleOriginalsTest` 用 RED/BLUE 哨兵断言 back-primary 与 front-primary 的输入顺序、双交换 identity、BACK 永不镜像。`SidecarCodecTest` 增加 v2  round-trip、v1 默认 mirror=true/watermark=null、future-version 拒绝。`RoleOriginalStoreTest` 用临时目录覆盖新角色文件、legacy `lensLabel=front/back` 迁移、缺失副图与损坏 sidecar 不迁移。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :core:model:testDebugUnitTest :core:gallery:testDebugUnitTest :core:storage:testDebugUnitTest`
Expected: FAIL。

- [ ] **Step 3: 实现角色模型与 sidecar v2**

在 model 增加 `RoleOriginals`；sidecar 编码写入 mirror/watermark，v1 缺省安全值；`ImagePipeline` 生成 sidecar 时记录实际 `mirrorFront` 与 `watermarkText`。

- [ ] **Step 4: 实现角色原图存储与迁移**

`RoleOriginalStore` 以角色为键写入；`CaptureStorage` 保留公开构造与现有 load 方法，但内部返回角色数据。legacy 文件只在 sidecar 可判定角色时迁移，无法判定则保留原文件并返回 null。

- [ ] **Step 5: 接入拍摄与相册再编辑**

拍摄保存按 `Shot.role` 写角色原图。详情预览与 save-as-new 每次根据 `layout.primaryIsBack` 重排输入，并传 sidecar 的 mirror/watermark；不再使用固定 `lensLabel` 决定像素顺序。

- [ ] **Step 6: 运行测试与构建**

Run: `./gradlew :core:model:testDebugUnitTest :core:gallery:testDebugUnitTest :core:storage:testDebugUnitTest :feature:gallery:assembleDebug :app:assembleDebug`
Expected: 全部通过。

- [ ] **Step 7: 提交**

```bash
git add core/model core/gallery core/storage core/render feature/capture feature/gallery
git commit -m "fix(gallery): 按角色保存原图并升级 sidecar v2"
```

## Task 3: Verified Capability and Format Matrix

**Files:**
- Modify: `core/model/src/main/java/com/ultracam/app/core/model/CameraModels.kt`
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/CapabilityPolicy.kt`
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/ConcurrentFormatProbe.kt`
- Modify: `core/camera/src/main/java/com/ultracam/app/core/camera/CameraCapabilityProbe.kt`
- Modify: `core/camera/src/main/java/com/ultracam/app/core/camera/CameraController.kt`
- Modify: `feature/capabilities/src/main/java/com/ultracam/app/feature/capabilities/CapabilityScreen.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt`
- Modify: `feature/settings/src/main/java/com/ultracam/app/feature/settings/SettingsScreen.kt`
- Modify: `core/ui/src/main/res/values/strings.xml`
- Modify: `core/ui/src/main/res/values-en/strings.xml`
- Test: `core/camera/src/test/java/com/ultracam/app/core/camera/CapabilityPolicyTest.kt`
- Test: `core/camera/src/test/java/com/ultracam/app/core/camera/CapabilityCachePolicyTest.kt`
- Test: `core/camera/src/androidTest/java/com/ultracam/app/core/camera/ConcurrentFormatProbeTest.kt`

**Interfaces:**
- Produces: `enum class CaptureFormat { JPEG, RAW, ULTRA_HDR, HEIF }`。
- Produces: `enum class CapabilityLevel { DECLARED, VERIFIED, UNVERIFIED, UNSUPPORTED }` 与 `data class FormatCapability(val level: CapabilityLevel, val reason: String?)`。
- Produces: `CameraCapabilities.formats: Map<CaptureFormat, FormatCapability>`、`concurrentJpegSize: ImageSize?`、`concurrentVerified: Boolean`。
- Produces: `CameraCapabilityProbe.refresh(): CameraCapabilities`，失败不永久缓存；新增纯 `CapabilityCachePolicyTest` 断言 failed result 不进入 cache、refresh 后重新探测成功。
- Produces: `CameraController.onConcurrentVerified: (ConcurrentPair) -> Unit`，成功绑定后把 DECLARED 提升为 VERIFIED。

- [ ] **Step 1: 写失败测试**

`CapabilityPolicyTest` 用表驱动覆盖 API33/34 JPEG_R、RAW sizes 缺失、HEVC encoder 缺失、API35+ 查询版本可用/不可用、精确 session 接受/拒绝、并发组合未验证、绑定失败。`CapabilityCachePolicyTest` 断言失败结果不缓存。API34 仪器测试只验证声明 sizes 与 UNVERIFIED 门控；API35+ 精确查询由用户真机补充。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :core:camera:testDebugUnitTest --tests '*CapabilityPolicyTest' --tests '*CapabilityCachePolicyTest' :core:camera:connectedDebugAndroidTest`
Expected: FAIL。

- [ ] **Step 3: 实现能力策略与精确探测**

纯策略根据 declared/verified/unsupported 输入生成矩阵；Android probe 读取每相机 RAW/JPEG_R sizes 与 HEVC encoder。API 35+ 且 `INFO_SESSION_CONFIGURATION_QUERY_VERSION` 可用时，用 `CameraDeviceSetup.isSessionConfigurationSupported(SessionConfiguration)` 与 `OutputConfiguration(format, size)` 精确查询每个选中相机；API 33/34 或查询不可用时保持 UNVERIFIED。未 VERIFIED 的并发 RAW/JPEG_R UI 禁用。

- [ ] **Step 4: 接入运行时验证与重试**

`CameraController` 并发绑定成功回调更新 verified 状态；`refresh()` 清除失败缓存并重新探测。能力页显示 DECLARED/VERIFIED/UNVERIFIED/UNSUPPORTED 与原因；RAW 按钮和 HDR/HEIF 设置按当前矩阵门控。

- [ ] **Step 5: 运行测试与构建**

Run: `./gradlew :core:camera:testDebugUnitTest :core:camera:connectedDebugAndroidTest :feature:capabilities:assembleDebug :feature:capture:assembleDebug :app:assembleDebug`
Expected: 全部通过。

- [ ] **Step 6: 提交**

```bash
git add core/model core/camera core/ui feature/capabilities feature/capture feature/settings
git commit -m "fix(camera): 区分声明能力与经验证的格式矩阵"
```

## Task 4: RAW Camera Identity, Timestamp Pairing and Role-Tagged DNG

**Files:**
- Modify: `core/model/src/main/java/com/ultracam/app/core/model/CameraModels.kt`
- Create: `core/camera/src/main/java/com/ultracam/app/core/camera/CaptureResultIndex.kt`
- Modify: `core/camera/src/main/java/com/ultracam/app/core/camera/RawCapturer.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureViewModel.kt`
- Modify: `core/storage/src/main/java/com/ultracam/app/core/storage/MediaStoreGallery.kt`
- Test: `core/camera/src/test/java/com/ultracam/app/core/camera/CaptureResultIndexTest.kt`
- Test: `core/camera/src/androidTest/java/com/ultracam/app/core/camera/RawCapturerTest.kt`

**Interfaces:**
- Produces: `data class RawCameraTarget(val cameraId: String, val role: LensRole)`。
- Produces: `data class RawCaptureResult(val dng: ByteArray, val cameraId: String, val role: LensRole, val timestampNanos: Long, val size: ImageSize)`。
- Produces: `class CaptureResultIndex`，按 `SENSOR_TIMESTAMP` 保存/查询 `TotalCaptureResult`，重复与迟到结果可诊断。
- Produces: `RawCapturer.captureDng(target: RawCameraTarget): RawCaptureResult`、`captureDngs(targets: List<RawCameraTarget>): List<RawCaptureResult>`。

- [ ] **Step 1: 写失败测试**

`CaptureResultIndexTest` 覆盖 timestamp 101 与 102 乱序、重复、错误 cameraId、超时、取消。仪器测试在真实设备且能力矩阵允许 RAW 时运行，否则 `Assume` 跳过并记录；验证真实 cameraId 绑定、ImageProxy timestamp 与 TotalCaptureResult 配对、DNG 可读取。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :core:camera:testDebugUnitTest --tests '*CaptureResultIndexTest' :core:camera:connectedDebugAndroidTest`
Expected: FAIL。

- [ ] **Step 3: 实现真实 ID 绑定与帧索引**

`RawCapturer` 使用 `Camera2Interop.getCameraSelectorFromCameraId(target.cameraId)`；回调按 sensor timestamp 入索引；ImageProxy 成功后用自身 timestamp 等待精确结果，超时不生成 DNG。

- [ ] **Step 4: 实现角色 DNG 与顺序双 RAW**

单次返回带 role/cameraId/timestamp 的 DNG；`captureDngs` 按目标顺序采集，任一失败保留已成功结果并返回明确部分失败。并发双 RAW 仅在 Task 2 精确门控为 VERIFIED 时开放，否则走顺序双 RAW 或禁用。

- [ ] **Step 5: 接入 UI 与存储**

RAW 入口显示当前模式（单后置/顺序双 RAW）；每路 DNG 写入 `DCIM/UltraCam`，文件名带 role 与 timestamp，MediaStore 写 captureId EXIF；不烧入风格/水印。

- [ ] **Step 6: 运行测试与构建**

Run: `./gradlew :core:camera:testDebugUnitTest :core:camera:connectedDebugAndroidTest :feature:capture:assembleDebug :app:assembleDebug`
Expected: 全部通过。

- [ ] **Step 7: 提交**

```bash
git add core/model core/camera core/storage feature/capture
git commit -m "fix(raw): 使用真实相机 ID 与时间戳配对 DNG"
```

## Task 5: Gain-Map-Aware Ultra HDR Output

**Files:**
- Create: `core/render/src/main/java/com/ultracam/app/core/render/GainmapInspector.kt`
- Create: `core/render/src/main/java/com/ultracam/app/core/render/HdrOutputPolicy.kt`
- Modify: `core/render/src/main/java/com/ultracam/app/core/render/ImagePipeline.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureViewModel.kt`
- Modify: `core/storage/src/main/java/com/ultracam/app/core/storage/MediaStoreGallery.kt`
- Create: `app/src/main/java/com/ultracam/app/AndroidGainmapInspector.kt`
- Modify: `app/src/main/java/com/ultracam/app/AppGraph.kt`
- Test: `core/render/src/test/java/com/ultracam/app/core/render/HdrOutputPolicyTest.kt`
- Test: `core/render/src/androidTest/java/com/ultracam/app/core/render/GainmapPreservationTest.kt`

**Interfaces:**
- Consumes: Task 3 的 `CaptureFormat`；`Shot.format` 默认 `JPEG`。
- Produces: `interface GainmapInspector { fun inspect(bytes: ByteArray): HdrInspection }`，接口定义在 `core:render`，Android 实现 `AndroidGainmapInspector` 放在 `app` 并由 `AppGraph` 注入 `ImagePipeline`，避免 `core:render -> core:camera` 的反向依赖；实现使用 `BitmapFactory` + `Bitmap.hasGainmap()` / `Bitmap.getGainmap()`（API 34+），API 33 直接返回无 gain map。
- Produces: `data class HdrRenderOutput(val original: ByteArray, val sdr: RenderOutput, val inspection: HdrInspection)`。
- Produces: `ImagePipeline.renderHdr(original: ByteArray, layout, style, mirrorFront, watermarkText): HdrRenderOutput`。

- [ ] **Step 1: 写失败测试**

策略测试覆盖有/无 gain map、mirror、style、watermark、RAW+HDR 互斥、并发未验证。仪器测试仅当设备真实支持 JPEG_R 时运行；否则使用 `Assume` 跳过并在报告记录。支持设备断言原 gain map 可读、SDR 产物应用风格/水印/镜像、原片字节未被 SDR 管线替换。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :core:render:testDebugUnitTest --tests '*HdrOutputPolicyTest' :core:render:connectedDebugAndroidTest`
Expected: FAIL。

- [ ] **Step 3: 实现 gain map 检查与双产物策略**

Android inspector 读取 JPEG_R gain map；`renderHdr` 保留 original 字节，只用 SDR 解码生成处理版。无 gain map 时按普通 JPEG 处理并明确提示；不安全的水印/风格组合不破坏 HDR 原片。

- [ ] **Step 4: 接入拍摄与发布**

单摄/顺序 JPEG_R 保存 HDR 原片与 SDR 处理版两条 MediaStore 记录；sidecar 关联 SDR 处理版。并发 JPEG_R 仅 VERIFIED 开放；RAW 与 HDR 同快门互斥。

- [ ] **Step 5: 运行测试与构建**

Run: `./gradlew :core:render:testDebugUnitTest :core:render:connectedDebugAndroidTest :feature:capture:assembleDebug :app:assembleDebug`
Expected: 全部通过。

- [ ] **Step 6: 提交**

```bash
git add core/render core/storage feature/capture app
git commit -m "fix(hdr): 保留增益图原片并输出 SDR 处理版"
```

## Task 6: HEIF Exporter Hardening

**Files:**
- Modify: `core/storage/build.gradle.kts`
- Modify: `gradle/libs.versions.toml`
- Create: `core/storage/src/main/java/com/ultracam/app/core/storage/HeifEncoderProbe.kt`
- Modify: `core/storage/src/main/java/com/ultracam/app/core/storage/HeifExporter.kt`
- Test: `core/storage/src/androidTest/java/com/ultracam/app/core/storage/HeifExporterTest.kt`

**Interfaces:**
- Produces: `data class HeifEncoderStatus(val available: Boolean, val reason: String?)`。
- Produces: `class HeifEncoderProbe(context)`。
- Preserves: `suspend fun HeifExporter.export(bitmap: Bitmap): Uri`。

- [ ] **Step 1: 写失败仪器测试**

覆盖有效 HEIC 可解码、EOS 前不成功、总超时、configure/write 失败、缺失 encoder、pending 行清理与 JPEG 不受影响。先运行确认现有实现至少在 EOS/超时用例失败。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :core:storage:connectedDebugAndroidTest`
Expected: FAIL。

- [ ] **Step 3: 实现 encoder gate 与公开 HeifWriter**

`HeifEncoderProbe` 检查 HEVC encoder 与 `ImageDecoder.isMimeTypeSupported("image/heic")`（输出 MIME 与导出一致）；`HeifExporter` 增加 `androidx.heifwriter:heifwriter:1.2.0`，使用 `HeifWriter.Builder(... INPUT_MODE_BITMAP).addBitmap(...).stop(STOP_TIMEOUT_MS).close()` 写私有临时文件。`STOP_TIMEOUT_MS = 10_000L`：虽然 API Javadoc 写成 microsec，但 AOSP `ResultWaiter` 实际用 `System.currentTimeMillis()` 与 `Object.wait(ms)`，所以按毫秒传参并记录该文档差异。成功后原子发布 MediaStore；若编码器或设备不支持则明确失败。

- [ ] **Step 4: 保证异常安全与发布检查**

codec/writer/file/pending URI 在 try/finally 中释放；publish update 必须影响一行；失败删除临时文件与 pending 行，取消继续抛出。

- [ ] **Step 5: 运行测试与构建**

Run: `./gradlew :core:storage:connectedDebugAndroidTest :app:assembleDebug lintDebug`
Expected: 全部通过。

- [ ] **Step 6: 提交**

```bash
git add core/storage gradle/libs.versions.toml
git commit -m "fix(heif): 增加编码器门控与公开 HeifWriter 资源释放"
```

## Task 7: Photo Publication Transaction and Rollback

**Files:**
- Create: `core/storage/src/main/java/com/ultracam/app/core/storage/PhotoFileStore.kt`
- Create: `core/storage/src/main/java/com/ultracam/app/core/storage/CapturePhotoPublisher.kt`
- Modify: `core/storage/src/main/java/com/ultracam/app/core/storage/MediaStoreGallery.kt`
- Modify: `core/storage/src/main/java/com/ultracam/app/core/storage/CapturePersistenceService.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureViewModel.kt`
- Modify: `feature/gallery/src/main/java/com/ultracam/app/feature/gallery/DetailScreen.kt`
- Test: `core/storage/src/test/java/com/ultracam/app/core/storage/PhotoFileStoreTest.kt`
- Test: `core/storage/src/androidTest/java/com/ultracam/app/core/storage/PhotoPublicationTest.kt`

**Interfaces:**
- Produces: `class PhotoFileStore(root: File)`，提供 stage/commit/rollback。
- Produces: `interface PhotoPublisher { suspend fun publish(jpeg: ByteArray, captureId: String, sidecar: CaptureSidecar): Uri }`。
- Produces: `CapturePersistenceService.savePhoto(jpeg, captureId, sidecar, originals: RoleOriginals?): Uri`。

- [ ] **Step 1: 写失败测试**

纯测试覆盖 stage→commit、rollback、重复 commit、取消不删已提交数据；仪器测试注入 insert/write/EXIF/publish 失败，断言无 staged 私有目录、无 pending 行，publish update 0 行视为失败。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :core:storage:testDebugUnitTest :core:storage:connectedDebugAndroidTest`
Expected: FAIL。

- [ ] **Step 3: 实现事务与严格发布**

原图/sidecar 先写 `.staging`；MediaStore 发布成功后 commit 私有目录；任一步失败删除 staged 与 pending URI。EXIF captureId 在需要再编辑时必须成功，否则不入库。

- [ ] **Step 4: 接入拍摄与再编辑**

`CaptureViewModel.persist/persistDirect` 与 `DetailViewModel.saveAsNew` 统一调用 persistence service；取消异常重抛，UI 显示明确错误。

- [ ] **Step 5: 运行测试与构建**

Run: `./gradlew :core:storage:testDebugUnitTest :core:storage:connectedDebugAndroidTest :feature:capture:assembleDebug :feature:gallery:assembleDebug :app:assembleDebug`
Expected: 全部通过。

- [ ] **Step 6: 提交**

```bash
git add core/storage feature/capture feature/gallery
git commit -m "fix(storage): 照片发布事务与失败回滚"`
```

## Task 8: Crash Recovery, Orphan Cleanup and Shared Originals

**Files:**
- Create: `core/storage/src/main/java/com/ultracam/app/core/storage/CaptureReferenceLedger.kt`
- Modify: `core/storage/src/main/java/com/ultracam/app/core/storage/CapturePersistenceService.kt`
- Modify: `core/storage/src/main/java/com/ultracam/app/core/storage/CaptureStorage.kt`
- Modify: `core/storage/src/main/java/com/ultracam/app/core/storage/MediaStoreGallery.kt`
- Modify: `app/src/main/java/com/ultracam/app/AppGraph.kt`
- Modify: `app/src/main/java/com/ultracam/app/UltraCamApplication.kt`
- Modify: `feature/gallery/src/main/java/com/ultracam/app/feature/gallery/DetailScreen.kt`
- Modify: `feature/gallery/src/main/java/com/ultracam/app/feature/gallery/GalleryScreen.kt`
- Test: `core/storage/src/test/java/com/ultracam/app/core/storage/CaptureReferenceLedgerTest.kt`
- Test: `core/storage/src/androidTest/java/com/ultracam/app/core/storage/CaptureRecoveryTest.kt`

**Interfaces:**
- Produces: `class CaptureReferenceLedger(file: File)`，记录 captureId→originalSetId 与 media URI，原子写入。
- Produces: `CapturePersistenceService.recoverCaptures(): CaptureRecoveryReport`。
- Produces: `CaptureStorage.saveAsNewReference(newCaptureId, originalSetId)` 与 `deleteReference(captureId)`；`GalleryItem` 增加 captureId 查询，`GalleryViewModel.delete` 与详情删除都调用 `deleteReference`，避免只删 MediaStore 行导致原图泄漏。

- [ ] **Step 1: 写失败测试**

覆盖 staging/pending/published/ledger 各阶段崩溃恢复、重复恢复幂等、共享原图引用计数、删除一张不破坏另一张、无引用原图清理、pending 媒体只删 UltraCam 所属行。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :core:storage:testDebugUnitTest :core:storage:connectedDebugAndroidTest`
Expected: FAIL。

- [ ] **Step 3: 实现账本与恢复**

启动恢复扫描 staging、pending 与账本：已发布补账本，未发布重试或回滚，损坏私有文件移入 `.corrupt`；只操作 `Pictures/UltraCam`/`DCIM/UltraCam` 的 UltraCam 条目。

- [ ] **Step 4: 实现共享原图**

save-as-new 增加新 captureId 到同一 originalSetId 的引用，不复制文件；`MediaStoreGallery.items()` 与 EXIF 查询为 `GalleryItem` 提供 captureId，相册列表删除与详情删除都先解析 captureId 再减少引用，计数为 0 才删除原图。

- [ ] **Step 5: 接入 Application 与文档**

`UltraCamApplication` 启动时执行恢复并把报告存入 AppGraph；更新 API、ARCHITECTURE、VERIFICATION 的角色原图、sidecar v2、格式矩阵与恢复契约。

- [ ] **Step 6: 运行测试与完整门控**

Run: `./gradlew testDebugUnitTest lintDebug assembleDebug :core:storage:connectedDebugAndroidTest`
Expected: 全部通过。

- [ ] **Step 7: 提交**

```bash
git add core/storage app feature/gallery docs/API.md docs/ARCHITECTURE.md docs/VERIFICATION.md
git commit -m "fix(storage): 崩溃恢复与原图引用清理"`
```

## Self-Review

- 每个任务独立可测；角色、能力、帧配对、HDR、HEIF、事务、恢复都有明确回归测试。
- 并发高阶格式不伪造能力，模拟器结果不替代真机 HAL。
- v1 数据可迁移，v2 保存再编辑必需设置；失败不丢用户数据。
