# UltraCam 模块化实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在不改变产品行为的前提下，把当前单模块 app 拆成职责清晰、可独立编译和测试的 Gradle 模块，为后续修复建立稳定边界。

**Architecture:** 保持现有包名，以文件迁移和 Gradle 配置为主。`app` 只保留组装和导航；`core:*` 承载模型、相机、渲染、存储、风格和 UI；`feature:*` 承载页面。模块化完成后，后续修复按独立计划执行。

**Tech Stack:** Kotlin、Jetpack Compose、CameraX 1.7.0、AGP 9.5.3、Gradle 9.9.3、JDK 17、minSdk 33、compileSdk 37。

**Spec:** `docs/superpowers/specs/2026-11-30-release-hardening-design.md`

## Global Constraints

- 保持 `applicationId = com.ultracam.app`、`minSdk 33`、`targetSdk 36`、`compileSdk 37`、JDK 17。
- 保持现有包名，避免无关重命名和行为变化。
- 所有 core 模块使用 Android library；Compose 仅用于 `core:ui`、`feature:*`、`app`。
- 依赖方向无环；导航留在 `app`；资源集中到 `core:ui`。
- 每个任务结束后运行模块级 Gradle 编译、类型检查和 JVM 测试，并提交。
- 提交者固定为 `PlutoKeating <plutokeating@users.noreply.github.com>`，禁止 Agent 署名。
- 不提交构建产物、keystore、密码或本地 SDK 配置。

## Review Focus

- **R 资源迁移**：所有 `R.string`、`R.font`、`R.mipmap` 引用在 `core:ui.R` 下仍可解析，app 清单合并后图标/主题不丢。
- **跨模块 DTO**：`Shot`、`RawCapturePair`、`LensRole`、`SettingsSnapshot` 等只定义一次，render 不反向依赖 camera。
- **Gradle 依赖**：每个模块只声明直接依赖，`feature:capture` 可直接使用 `camera-view`，其他 feature 不被迫依赖相机。
- **测试脚本**：`tools/typecheck.py` 与 `tools/jvm_tests.sh` 覆盖全部模块，不以 app 目录为唯一来源。
- **构建可复现**：Gradle wrapper 校验和固定，干净环境能配置全部模块并构建 Debug APK。

---

## File Structure

```text
app/                             Application、AppGraph、MainActivity、ui/nav
core/model/                      ImageSize、几何、风格模型、相机/设置 DTO
core/style/                      ToneCurve、ColorMatrix、CubeLut、StyleRasterizer
core/gallery/                    CaptureSidecar、SidecarCodec
core/camera/                     CameraX/Camera2、能力探测、Controller、Watchdog、RAW、Manual
core/render/                     JpegIo、PixelCompositor、ImagePipeline、PreviewGrade、Watermark
core/storage/                    AppSettings、CaptureStorage、MediaStoreGallery、LUT 文件、HEIF
core/ui/                         Qz、主题、组件、全部 res
feature/capture/                 CaptureScreen、CaptureViewModel
feature/gallery/                 GalleryScreen、DetailScreen
feature/settings/                SettingsScreen、LutViewModel
feature/capabilities/             CapabilityScreen
```

每个模块包含：

```text
<module>/build.gradle.kts
<module>/src/main/java/...
<module>/src/test/java/...   # 对应测试随模块迁移
```

## Task 1: 固定构建工具链并建立模块骨架

**Files:**
- Modify: `settings.gradle.kts`
- Modify: `gradle/libs.versions.toml`
- Modify: `gradle/wrapper/gradle-wrapper.properties`
- Create: `core/model/build.gradle.kts`
- Create: `core/style/build.gradle.kts`
- Create: `core/gallery/build.gradle.kts`
- Create: `core/camera/build.gradle.kts`
- Create: `core/render/build.gradle.kts`
- Create: `core/storage/build.gradle.kts`
- Create: `core/ui/build.gradle.kts`
- Create: `feature/capture/build.gradle.kts`
- Create: `feature/gallery/build.gradle.kts`
- Create: `feature/settings/build.gradle.kts`
- Create: `feature/capabilities/build.gradle.kts`

**Interfaces:**
- Produces: Gradle projects `:app`、`:core:model`、`:core:style`、`:core:gallery`、`:core:camera`、`:core:render`、`:core:storage`、`:core:ui`、`:feature:capture`、`:feature:gallery`、`:feature:settings`、`:feature:capabilities`。
- Produces: version catalog plugin alias `android-library = com.android.library`。

- [ ] **Step 1: 下载并校验 Gradle 9.9.3**

使用 `aria2c` 多连接下载 wrapper distribution；SHA-256 必须为 `4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b`。把该值写入 `distributionSha256Sum`。

- [ ] **Step 2: 添加模块与 Android library 插件别名**

`settings.gradle.kts` include 全部模块；version catalog 添加 `android-library`。每个 library 模块使用 `namespace`、`compileSdk 37`、`minSdk 33`、JDK 17；Compose 模块额外应用 compose 插件。

- [ ] **Step 3: 验证模块可配置**

Run: `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew projects :core:model:assembleDebug :core:ui:assembleDebug`

Expected: 全部项目列出，两个代表模块构建成功。

- [ ] **Step 4: 提交**

```bash
git add settings.gradle.kts gradle/libs.versions.toml gradle/wrapper/gradle-wrapper.properties core/*/build.gradle.kts feature/*/build.gradle.kts
git commit -m "build: 建立 UltraCam 多模块骨架"
```

## Task 2: 提取 core:model 与跨模块 DTO

**Files:**
- Move: `app/src/main/java/com/ultracam/app/core/model/*` → `core/model/src/main/java/com/ultracam/app/core/model/`
- Move: `app/src/test/java/com/ultracam/app/core/model/*` → `core/model/src/test/java/com/ultracam/app/core/model/`
- Create: `core/model/src/main/java/com/ultracam/app/core/model/CameraModels.kt`
- Create: `core/model/src/main/java/com/ultracam/app/core/model/SettingsSnapshot.kt`
- Modify: `core/camera/Capabilities.kt`、`CameraController.kt`、`core/storage/AppSettings.kt`、所有引用 DTO 的模块

**Interfaces:**
- Produces: `enum class CaptureMode`、`CaptureHint`、`LensRole`、`DegradeReason`。
- Produces: `data class CameraSummary`、`ConcurrentPair`、`CameraCapabilities`、`Negotiation`、`Shot`、`RawCapturePair`、`SettingsSnapshot`。
- Consumes: 现有 `ImageSize`、`CompositeLayout`、`StyleParams`、`StylePreset`。

- [ ] **Step 1: 迁移现有 model 文件与测试**

保持包名不变；`core:model` 只依赖 JUnit/json 测试依赖，不依赖 Android 业务模块。

- [ ] **Step 2: 迁移跨模块 DTO**

从 `Capabilities.kt`、`CameraController.kt`、`AppSettings.kt` 抽出上述 data/enum，删除原定义并统一 import。

- [ ] **Step 3: 验证 model 独立测试**

Run: `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew :core:model:testDebugUnitTest`

Expected: 几何测试全部通过；其他模块暂时通过源码迁移后的编译检查。

- [ ] **Step 4: 提交**

```bash
git add core/model app/src/main/java/com/ultracam/app/core app/src/test/java/com/ultracam/app/core/model
git commit -m "refactor: 提取 core model 与跨模块数据契约"
```

## Task 3: 提取 core:style 与 core:gallery

**Files:**
- Move: `app/src/main/java/com/ultracam/app/core/style/*` → `core/style/src/main/java/com/ultracam/app/core/style/`
- Move: `app/src/test/java/com/ultracam/app/core/style/*` → `core/style/src/test/java/com/ultracam/app/core/style/`
- Move: `app/src/main/java/com/ultracam/app/core/gallery/*` → `core/gallery/src/main/java/com/ultracam/app/core/gallery/`
- Move: `app/src/test/java/com/ultracam/app/core/gallery/*` → `core/gallery/src/test/java/com/ultracam/app/core/gallery/`
- Modify: `core/style/build.gradle.kts`、`core/gallery/build.gradle.kts`

**Interfaces:**
- Consumes: `core:model`。
- Produces: 现有 `StyleRepository`、`StyleComposer`、`StyleRasterizer`、`CubeParser`、`CaptureSidecar`、`SidecarCodec` 接口不变。

- [ ] **Step 1: 配置依赖并迁移源码/测试**

`core:style -> core:model`；`core:gallery -> core:model` 和 `org.json`。

- [ ] **Step 2: 验证两个模块**

Run: `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew :core:style:testDebugUnitTest :core:gallery:testDebugUnitTest`

Expected: 风格、LUT、sidecar 测试全部通过。

- [ ] **Step 3: 提交**

```bash
git add core/style core/gallery app/src/main/java/com/ultracam/app/core app/src/test/java/com/ultracam/app/core
git commit -m "refactor: 提取风格与相册数据模块"
```

## Task 4: 提取 core:camera

**Files:**
- Move: `app/src/main/java/com/ultracam/app/core/camera/*` → `core/camera/src/main/java/com/ultracam/app/core/camera/`
- Move: `app/src/test/java/com/ultracam/app/core/camera/*` → `core/camera/src/test/java/com/ultracam/app/core/camera/`
- Modify: `core/camera/build.gradle.kts`

**Interfaces:**
- Consumes: `core:model`、CameraX core/camera2/lifecycle/view/video/effects、coroutines、lifecycle。
- Produces: 现有 `CameraCapabilityProbe`、`CameraController`、`CameraSession`、`SessionWatchdog`、`RawCapturer`、`ManualController` 接口不变。

- [ ] **Step 1: 配置依赖并迁移源码/测试**

保持 `CameraPreviewHost` 返回 `PreviewView`；`feature:capture` 后续直接依赖 camera-view。

- [ ] **Step 2: 验证 camera 模块**

Run: `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew :core:camera:testDebugUnitTest :core:camera:assembleDebug`

Expected: 降级裁决测试通过，模块编译成功。

- [ ] **Step 3: 提交**

```bash
git add core/camera app/src/main/java/com/ultracam/app/core/camera app/src/test/java/com/ultracam/app/core/camera
git commit -m "refactor: 提取相机模块"
```

## Task 5: 提取 core:render 与 core:storage

**Files:**
- Move: `app/src/main/java/com/ultracam/app/core/render/*` → `core/render/src/main/java/com/ultracam/app/core/render/`
- Move: `app/src/test/java/com/ultracam/app/core/render/*` → `core/render/src/test/java/com/ultracam/app/core/render/`
- Move: `app/src/main/java/com/ultracam/app/core/storage/*` → `core/storage/src/main/java/com/ultracam/app/core/storage/`
- Modify: `core/render/build.gradle.kts`、`core/storage/build.gradle.kts`

**Interfaces:**
- `core:render -> core:model, core:style, core:gallery`，不依赖 camera。
- `core:storage -> core:model, core:style, core:gallery`。
- Produces: 现有 `ImagePipeline`、`JpegIo`、`PixelCompositor`、`MediaStoreGallery`、`CaptureStorage`、`AppSettings`、`FileStyleRepository`、`HeifExporter` 接口不变。

- [ ] **Step 1: 配置依赖并迁移源码/测试**

从 render 删除对 camera DTO 的 import，改用 core:model。

- [ ] **Step 2: 验证 render/storage**

Run: `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew :core:render:testDebugUnitTest :core:render:assembleDebug :core:storage:assembleDebug`

Expected: PixelCompositor 测试通过，两个模块编译成功。

- [ ] **Step 3: 提交**

```bash
git add core/render core/storage app/src/main/java/com/ultracam/app/core app/src/test/java/com/ultracam/app/core/render
git commit -m "refactor: 提取渲染与存储模块"
```

## Task 6: 提取 core:ui 与全部资源

**Files:**
- Move: `app/src/main/java/com/ultracam/app/ui/components/*` → `core/ui/src/main/java/com/ultracam/app/ui/components/`
- Move: `app/src/main/java/com/ultracam/app/ui/theme/*` → `core/ui/src/main/java/com/ultracam/app/ui/theme/`
- Move: `app/src/main/res/*` → `core/ui/src/main/res/*`
- Modify: `core/ui/build.gradle.kts`、`tools/gen_rstub.py`
- Modify: 所有 `import com.ultracam.app.R` → `import com.ultracam.app.core.ui.R`

**Interfaces:**
- Consumes: `core:model`、Compose、Material3、camera-view 仅在需要预览组件的模块中声明。
- Produces: `Qz`、`UltraCamTheme`、`UltraCamTypography`、全部组件与 `com.ultracam.app.core.ui.R`。

- [ ] **Step 1: 配置 core:ui 并迁移源码/资源**

`core:ui` 应用 compose 插件，依赖 Compose BOM、Material3、core:model。

- [ ] **Step 2: 更新 R 引用与 R 桩生成器**

`gen_rstub.py` 按模块 namespace 生成 R；当前至少生成 `com.ultracam.app.core.ui.R`，app 如需空 R 也生成。

- [ ] **Step 3: 验证 UI 模块编译**

Run: `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew :core:ui:assembleDebug`

Expected: 字体、字符串、主题、组件资源全部解析。

- [ ] **Step 4: 提交**

```bash
git add core/ui app/src/main/res app/src/main/java/com/ultracam/app/ui tools/gen_rstub.py app/src/main/java
git commit -m "refactor: 提取设计系统与共享资源"
```

## Task 7: 提取 feature 模块

**Files:**
- Move: `app/src/main/java/com/ultracam/app/feature/capture/*` → `feature/capture/src/main/java/com/ultracam/app/feature/capture/`
- Move: `app/src/main/java/com/ultracam/app/feature/gallery/*` → `feature/gallery/src/main/java/com/ultracam/app/feature/gallery/`
- Move: `app/src/main/java/com/ultracam/app/feature/settings/*` → `feature/settings/src/main/java/com/ultracam/app/feature/settings/`
- Move: `app/src/main/java/com/ultracam/app/feature/capabilities/*` → `feature/capabilities/src/main/java/com/ultracam/app/feature/capabilities/`
- Modify: `feature/*/build.gradle.kts`

**Interfaces:**
- `feature:capture -> core:camera, core:render, core:storage, core:style, core:model, core:ui, camera-view`。
- `feature:gallery -> core:render, core:storage, core:style, core:model, core:ui`。
- `feature:settings -> core:storage, core:style, core:model, core:ui`。
- `feature:capabilities -> core:camera, core:model, core:ui`。
- Produces: 现有 Screen/ViewModel 公开接口不变。

- [ ] **Step 1: 配置依赖并迁移源码**

保持包名和导航调用签名不变。

- [ ] **Step 2: 验证 feature 模块**

Run: `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew :feature:capture:assembleDebug :feature:gallery:assembleDebug :feature:settings:assembleDebug :feature:capabilities:assembleDebug`

Expected: 四个 feature 模块全部编译成功。

- [ ] **Step 3: 提交**

```bash
git add feature app/src/main/java/com/ultracam/app/feature
git commit -m "refactor: 提取四个功能模块"
```

## Task 8: 收口 app、工具链与文档

**Files:**
- Modify: `app/build.gradle.kts`
- Modify: `app/src/main/java/com/ultracam/app/AppGraph.kt`
- Modify: `tools/typecheck.py`
- Modify: `tools/jvm_tests.sh`
- Modify: `docs/ci/android.yml`
- Modify: `README.md`
- Modify: `docs/ARCHITECTURE.md`
- Modify: `docs/API.md`
- Modify: `docs/QUICK_START.md`
- Modify: `docs/VERIFICATION.md`

**Interfaces:**
- Consumes: 全部 feature 与 core 模块。
- Produces: 可安装 Debug APK；多模块类型检查和 JVM 测试入口；更新后的模块架构文档。

- [ ] **Step 1: 更新 app 依赖**

app 依赖全部 feature，以及 AppGraph 直接使用的 core 模块；删除 app 中已迁移的源码目录。

- [ ] **Step 2: 更新扫描脚本**

`typecheck.py` 扫描所有 `*/src/main/java`；`jvm_tests.sh` 扫描所有模块的纯 JVM 源文件和测试；R 桩使用 core:ui namespace。

- [ ] **Step 3: 更新 CI 与文档**

CI 使用根任务 `testDebugUnitTest`、`lintDebug`、`assembleDebug`；README/ARCHITECTURE/API/QUICK_START/VERIFICATION 改为真实模块树和命令。

- [ ] **Step 4: 运行完整验证**

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew testDebugUnitTest lintDebug assembleDebug
python3 tools/typecheck.py
bash tools/jvm_tests.sh
```

Expected: 全部通过；Debug APK 生成；工作区无未提交文件。

- [ ] **Step 5: 提交**

```bash
git add app tools docs README.md
git commit -m "refactor: 完成多模块迁移并更新开发工具链"
```

## Self-Review

- 模块化任务不改变相机、渲染、存储或 UI 行为；行为修复由后续计划承担。
- 每个任务都有独立编译或测试门控，失败时停止，不叠加后续迁移。
- DTO、R 资源、导航和测试脚本的跨模块边界均有明确归属。
- 本计划只覆盖设计 §4 与批次 0；批次 1–4 在模块化稳定后分别形成详细计划。
