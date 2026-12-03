# UltraCam Minimal UI Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 用固定版本的 Quetzalcoatl 基础令牌重做 UltraCam 全部页面，让预览与照片成为主语，删除重复说明和诊断页面，同时保持现有拍摄、编辑、存储、权限与可访问性合同。

**Architecture:** 完整设计系统以不可变快照进入 `design/quetzalcoatl`；标准库脚本从允许列表生成 Android 基础令牌，`core:ui` 手写语义主题和有行为的原生组件。feature 只编排 typed state 与共享组件，不引入 CSS/Web runtime，不修改相机、渲染、存储状态机。

**Tech Stack:** Kotlin 2.4.21、Jetpack Compose / Material 3、AGP 9.5.3、Gradle 9.9.3、Python 3 标准库、Compose Preview Screenshot Testing。

**Spec:** `docs/superpowers/specs/2026-12-04-minimal-ui-redesign.md`

## Global Constraints

- Quetzalcoatl source commit 固定为 `ef1c139d0d7900e5d175c230d04873ce36234e89`，source tree 固定为 `e08476f2e00d3a63790d2c29d8abe52e56b11964`。
- 全应用固定深色；Morning、Dusk、horizon、grain、mask、blur、光谱字标不进入 Android。
- 不新增运行时依赖、Gradle 模块、Node 工具链、导航框架或后端重构。
- feature 不直接 import generated foundations；`core:ui` 持有语义主题与共享行为组件。
- 只改 presentation 与必要的 presentation state；相机、录像、渲染、存储、恢复语义不变。
- 所有交互目标至少 48dp；正文对比度至少 4.5:1，图标/状态至少 3:1；selected 不只靠颜色。
- 相机权限继续是整应用硬门槛；拒绝恢复逻辑保留，不新增权限旁路。
- 删除 `feature:capabilities` UI 模块，但保留 `core:camera` 能力探测、level、reason 和功能门控。
- 本轮不使用 Android 虚拟机。Android instrumentation 只编译；物理机只复查一次普通拍照主路径。
- 不移动、删除或重签现有 `v1.0.0` 标签与 Draft Release；本批 UI 验收使用 Debug candidate，后续发布版本另行决定。
- 一个任务一个逻辑提交；提交只署用户 Git 身份，不含 Agent 署名。

## Review Focus

- 320dp / fontScale 1.3 下，异常 rail、工具层和底部快门不能互相挤出安全区；Task 7 加完整页面截图。
- 精简 Permission 后，DENIED 与 PERMANENTLY_DENIED 仍能恢复；Task 3 保留状态/动作单测。
- 顺序双摄已保留第一帧或录像 active 时，Tools、Manual、Layout、RAW 必须继续服从现有门控；Task 7 加 ViewModel 回归。
- 只读 Detail 的语义树不得出现 Style、Slider、Layout、Swap、Save；Task 6 加语义断言。
- 最近照片查询慢、失败或返回迟到时不能阻塞快门、覆盖新缩略图或显示错误文案；Task 7 加 generation/取消测试。

---

### Task 1: Vendor the pinned design snapshot and generate foundations

**Files:**
- Replace: `design/quetzalcoatl/**`
- Modify: `design/quetzalcoatl/SNAPSHOT.md`
- Create: `tools/qz_compose_mapping.json`
- Create: `tools/generate_qz_compose.py`
- Create: `tools/test_generate_qz_compose.py`
- Create: `core/ui/src/main/java/com/ultracam/app/ui/theme/generated/GeneratedQzFoundations.kt`
- Modify: `.gitignore` only if the generator creates a local scratch path

**Interfaces:**
- Consumes: a clean source checkout supplied through `QZ_SOURCE_DIR`, verified at source commit/tree above.
- Produces: `python3 tools/generate_qz_compose.py [--check]`.
- Produces: `GeneratedQzFoundations` with mapped colors, radii, control minimum and motion durations; no semantic names.
- Produces: `SNAPSHOT.md` provenance containing commit, tree, normalized manifest/archive hash, source WOFF2 hashes, Android TTF hashes/licenses and mapping revision.

- [ ] **Step 1: Write failing provenance and generator tests**

  `tools/test_generate_qz_compose.py` must assert exact source/tree constants, each mapping entry's `sourceFile + selector + variable + outputName + type`, missing/duplicate/unused mapping rejection, deterministic output and no timestamp/absolute path.

- [ ] **Step 2: Run RED**

  Run: `python3 -m unittest tools.test_generate_qz_compose`

  Expected: FAIL because mapping, snapshot manifest and generated file do not match the pinned source.

- [ ] **Step 3: Replace the snapshot from the pinned commit**

  Copy the complete design-system subtree from `QZ_SOURCE_DIR`; do not merge individual files. Record normalized hashes and both font-format families in `SNAPSHOT.md`.

- [ ] **Step 4: Implement the allowlisted generator**

  Parse only CSS custom-property declarations inside the configured selector in the configured file. Generate stable Kotlin; unknown syntax, missing selector/variable, duplicate declaration in that scope and unused mapping fail loudly.

- [ ] **Step 5: Run GREEN and determinism checks**

  Run:

  ```bash
  python3 -m unittest tools.test_generate_qz_compose
  python3 tools/generate_qz_compose.py --check
  git diff --check
  ```

- [ ] **Step 6: Commit**

  ```bash
  git add design/quetzalcoatl tools/qz_compose_mapping.json tools/generate_qz_compose.py \
    tools/test_generate_qz_compose.py core/ui/src/main/java/com/ultracam/app/ui/theme/generated
  git commit -m "design: pin Quetzalcoatl foundations for Compose"
  ```

### Task 2: Build the semantic theme and shared component floor

**Files:**
- Modify: `core/ui/build.gradle.kts`
- Modify: `core/ui/src/main/java/com/ultracam/app/ui/theme/Tokens.kt`
- Modify: `core/ui/src/main/java/com/ultracam/app/ui/theme/Theme.kt`
- Modify: `core/ui/src/main/java/com/ultracam/app/ui/theme/Type.kt`
- Modify: `core/ui/src/main/java/com/ultracam/app/ui/components/Atoms.kt`
- Modify: `core/ui/src/main/java/com/ultracam/app/ui/components/Controls.kt`
- Modify: `core/ui/src/main/java/com/ultracam/app/ui/components/ScreenHeader.kt`
- Create: `core/ui/src/test/java/com/ultracam/app/ui/theme/QzSemanticTokenTest.kt`
- Create: `core/ui/src/screenshotTest/kotlin/com/ultracam/app/ui/QzComponentPreviewTest.kt`
- Create: `core/ui/src/screenshotTestDefaultDebug/reference/**`

**Interfaces:**
- Consumes: `GeneratedQzFoundations`; only theme files import it.
- Produces: semantic roles `contentPrimary`, `contentSupporting`, `statusAutomatic`, `statusNeedsHuman`, `structuralHairline`, `mediaSurface`, `primaryActionShape` through `Qz` / `UltraCamTheme`.
- Produces: 48dp-aware `StatusSignal`, `CameraShutter`, `ModeSelector`, `StyleStrip`, `ScreenHeader`; no `QzBox/QzRow/QzButton` wrappers.
- Produces: `:core:ui:testDebugScreenshotTestDefaultTestSuite`.

- [ ] **Step 1: Write failing token and component tests**

  Assert updated type sizes (title 22sp, body/main row 17sp, control 16sp, mono 13–14sp), 8dp primary shape, 48dp minimum, semantic contrast, selected shape+color, fixed dark Material roles and absence of raw product literals.

- [ ] **Step 2: Run RED**

  Run: `./gradlew :core:ui:testDebugUnitTest`

  Expected: semantic token/component assertions fail against the current mapping.

- [ ] **Step 3: Implement semantic mapping and native components**

  Keep the generated layer primitive-only. Replace stale `InkQuiet`/`HairlineStrong` uses with accessible semantic roles rather than exposing upstream low-contrast primitives to body copy.

- [ ] **Step 4: Add component specimen screenshots**

  Cover dark theme, switches/sliders/dialog actions, disabled state, selected state, long Chinese/English text and 320dp / 1.3 font scale.

- [ ] **Step 5: Run GREEN**

  Run:

  ```bash
  ./gradlew :core:ui:testDebugUnitTest \
    :core:ui:testDebugScreenshotTestDefaultTestSuite \
    :core:ui:lintDebug :core:ui:assembleDebug
  ```

- [ ] **Step 6: Commit**

  ```bash
  git add core/ui
  git commit -m "design(ui): map Quetzalcoatl into native semantic components"
  ```

### Task 3: Distill the permission gate

**Files:**
- Modify: `core/ui/src/main/java/com/ultracam/app/ui/components/PermissionScreen.kt`
- Modify: `core/ui/src/main/res/values/strings.xml`
- Modify: `core/ui/src/main/res/values-en/strings.xml`
- Create: `core/ui/src/test/java/com/ultracam/app/ui/components/PermissionPresentationTest.kt`
- Modify: `core/ui/src/screenshotTest/kotlin/com/ultracam/app/ui/QzComponentPreviewTest.kt`
- Modify: `app/src/androidTest/java/com/ultracam/app/PermissionFlowTest.kt`
- Modify: `app/src/androidTest/java/com/ultracam/app/PermissionGateActivityTest.kt`

**Interfaces:**
- Preserves: `PermissionUiState.EXPLAIN / REQUESTING / DENIED / PERMANENTLY_DENIED / GRANTED` and existing callbacks.
- Produces: EXPLAIN = title + one local-processing rationale + one primary action; DENIED = Retry; PERMANENTLY_DENIED = Settings.

- [ ] **Step 1: Write failing presentation/state tests**

  Assert no kicker/privacy footnote duplicate, REQUESTING disabled, DENIED invokes request, PERMANENTLY_DENIED invokes settings and every state exposes one primary action.

- [ ] **Step 2: Run RED**

  Run: `./gradlew :core:ui:testDebugUnitTest :app:compileDebugAndroidTestKotlin`

- [ ] **Step 3: Implement the compact gate and screenshots**

  Add EXPLAIN, DENIED and PERMANENTLY_DENIED screenshots; preserve camera-first hard gate and defer microphone to recording.

- [ ] **Step 4: Run GREEN**

  Run:

  ```bash
  ./gradlew :core:ui:testDebugUnitTest \
    :core:ui:testDebugScreenshotTestDefaultTestSuite \
    :app:compileDebugAndroidTestKotlin
  ```

- [ ] **Step 5: Commit**

  ```bash
  git add core/ui app/src/androidTest
  git commit -m "design(permission): reduce the camera gate to one clear action"
  ```

### Task 4: Simplify settings and remove the capabilities UI module

**Files:**
- Delete: `feature/capabilities/**`
- Modify: `settings.gradle.kts`
- Modify: `app/build.gradle.kts`
- Modify: `app/src/main/java/com/ultracam/app/ui/nav/UltraCamNavHost.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt`
- Modify: `feature/settings/src/main/java/com/ultracam/app/feature/settings/SettingsScreen.kt`
- Modify: `feature/settings/src/screenshotTest/kotlin/com/ultracam/app/feature/settings/SettingsScreenPreviewTest.kt`
- Modify: `feature/settings/src/androidTest/java/com/ultracam/app/feature/settings/SettingsNarrowLayoutTest.kt`
- Modify: `core/ui/src/main/res/values/strings.xml`
- Modify: `core/ui/src/main/res/values-en/strings.xml`
- Test: `app/src/test/**` or `app/src/androidTest/**` navigation coverage

**Interfaces:**
- Deletes: `Routes.CAPABILITIES`, `onOpenCapabilities`, `CapabilityScreen`, capability feature dependency.
- Preserves: `AppGraph.probe`, `CameraCapabilityProbe`, `CameraCapabilities`, `CapabilityLevel`, reason codes and all feature gates.
- Produces: Settings sections `Capture`, `Formats`, `Looks`, `Storage`, `About`; Grid/Dual/Mirror/Watermark/Keep Originals remain editable.

- [ ] **Step 1: Write failing route and settings tests**

  Assert no capabilities destination/callback/UI dependency, all `SettingsSnapshot` fields still have controls, normal rows are one line, conditional HEIF/HDR/Keep Originals reasons remain and Storage is the only system-media explanation.

- [ ] **Step 2: Run RED**

  Run: `./gradlew :app:testDebugUnitTest :feature:settings:connectedDebugAndroidTest --dry-run`

  Expected: presentation assertions fail; the command only checks task wiring and must not start a device.

- [ ] **Step 3: Remove the UI module and implement Settings**

  Remove module include/dependency/route/resources/tests; do not remove core capability types or probe wiring.

- [ ] **Step 4: Update settings screenshots and run GREEN**

  Run:

  ```bash
  ./gradlew :feature:settings:testDebugScreenshotTestDefaultTestSuite \
    :feature:settings:compileDebugAndroidTestKotlin \
    :app:compileDebugKotlin :app:compileDebugAndroidTestKotlin \
    :core:camera:testDebugUnitTest
  ```

- [ ] **Step 5: Commit**

  ```bash
  git add -A feature/capabilities settings.gradle.kts app feature/capture feature/settings core/ui
  git commit -m "design(settings): remove diagnostics and keep only actionable settings"
  ```

### Task 5: Make the gallery a content-first hairline grid

**Files:**
- Modify: `feature/gallery/src/main/java/com/ultracam/app/feature/gallery/GalleryScreen.kt`
- Modify: `feature/gallery/src/androidTest/java/com/ultracam/app/feature/gallery/GalleryGridLayoutTest.kt`
- Modify: `feature/gallery/src/androidTest/java/com/ultracam/app/feature/gallery/GallerySafetyTest.kt`
- Modify: `feature/gallery/src/screenshotTest/kotlin/com/ultracam/app/feature/gallery/GalleryScreenPreviewTest.kt`
- Modify: `feature/gallery/src/screenshotTestDefaultDebug/reference/**`
- Modify: `core/ui/src/main/res/values/strings.xml`
- Modify: `core/ui/src/main/res/values-en/strings.xml`

**Interfaces:**
- Preserves: `GalleryUiState`, visible+prefetch, cancellation, LRU 24, retry and resume refresh.
- Produces: header + edge-to-edge 3-column grid; no persistent system-media note; empty state only “No photos”.

- [ ] **Step 1: Write failing layout/semantics tests**

  Assert grid begins immediately after header, 1dp separators, no card chrome/file text, each cell retains button label, empty state has one fact, retry remains for blocking errors and existing-grid refresh errors do not clear thumbnails.

- [ ] **Step 2: Run RED**

  Run: `./gradlew :feature:gallery:testDebugUnitTest :feature:gallery:compileDebugAndroidTestKotlin`

- [ ] **Step 3: Implement and update screenshots**

  Keep data/thumbnail ports untouched; change only composition/resources.

- [ ] **Step 4: Run GREEN**

  Run:

  ```bash
  ./gradlew :feature:gallery:testDebugUnitTest \
    :feature:gallery:testDebugScreenshotTestDefaultTestSuite \
    :feature:gallery:compileDebugAndroidTestKotlin \
    :feature:gallery:lintDebug
  ```

- [ ] **Step 5: Commit**

  ```bash
  git add feature/gallery core/ui/src/main/res
  git commit -m "design(gallery): let the photo grid fill the page"
  ```

### Task 6: Turn photo detail into image plus inline edit dock

**Files:**
- Modify: `feature/gallery/src/main/java/com/ultracam/app/feature/gallery/DetailScreen.kt`
- Modify: `feature/gallery/src/androidTest/java/com/ultracam/app/feature/gallery/GallerySafetyTest.kt`
- Modify: `feature/gallery/src/screenshotTest/kotlin/com/ultracam/app/feature/gallery/DetailScreenPreviewTest.kt`
- Modify: `feature/gallery/src/screenshotTestDefaultDebug/reference/**`
- Modify: `core/ui/src/main/res/values/strings.xml`
- Modify: `core/ui/src/main/res/values-en/strings.xml`

**Interfaces:**
- Preserves: `DetailUiState`, load/render/save/delete error stages, `onResume`, shared-original persistence and confirmations.
- Produces: image-first toolbar; editable-only `Style → Intensity → Layout/Primary → Save as new`; read-only composition has zero edit nodes.

- [ ] **Step 1: Write failing editable/read-only semantics tests**

  Assert no generic title, toolbar actions remain, editable order is stable, white primary action is unique, read-only tree contains none of Style/Slider/Layout/Swap/Save, error-stage actions and delete confirmation remain.

- [ ] **Step 2: Run RED**

  Run: `./gradlew :feature:gallery:compileDebugAndroidTestKotlin`

- [ ] **Step 3: Implement dock and screenshots**

  Do not add a sheet, custom motion or ViewModel state. Reuse existing edit state and callbacks.

- [ ] **Step 4: Run GREEN**

  Run:

  ```bash
  ./gradlew :feature:gallery:testDebugScreenshotTestDefaultTestSuite \
    :feature:gallery:compileDebugAndroidTestKotlin \
    :feature:gallery:testDebugUnitTest :feature:gallery:lintDebug
  ```

- [ ] **Step 5: Commit**

  ```bash
  git add feature/gallery core/ui/src/main/res
  git commit -m "design(detail): place editing behind the photo"
  ```

### Task 7: Recompose Capture around preview, shutter and one tool layer

**Files:**
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureViewModel.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt`
- Create: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureToolPanel.kt`
- Modify: `feature/capture/src/test/java/com/ultracam/app/feature/capture/CaptureViewModelTest.kt`
- Modify: `feature/capture/src/androidTest/java/com/ultracam/app/feature/capture/CaptureInteractionTest.kt`
- Modify: `feature/capture/src/androidTest/java/com/ultracam/app/feature/capture/CaptureTopBarLayoutTest.kt`
- Modify: `feature/capture/src/screenshotTest/kotlin/com/ultracam/app/feature/capture/CaptureScreenPreviewTest.kt`
- Modify: `feature/capture/src/screenshotTestDefaultDebug/reference/**`
- Modify: `core/ui/src/main/res/values/strings.xml`
- Modify: `core/ui/src/main/res/values-en/strings.xml`

**Interfaces:**
- Produces: `enum class CaptureToolPanel { CLOSED, ROOT, MANUAL, LAYOUT }` in `CaptureUiState`.
- Produces: `toggleTools()`, `openManualTools()`, `openLayoutTools()`, `captureRawFromTools()`; busy/recording/sequential rebind gates close or reject tools through existing typed state.
- Produces: `latestGalleryThumbnail: Bitmap?`, `latestGalleryName: String?`, generation-guarded `refreshLatestGallery()` using existing `MediaStoreGallery.items(limit=1)` and `loadThumbnail`.
- Preserves: all capture/session/recording/raw/hdr/layout/manual actions and status types.

- [ ] **Step 1: Write failing ViewModel tests**

  Cover one open panel, Manual/Layout mutual exclusion, RAW action closes root and submits once, busy/recording/staged sequential rejection, latest query on attach/save, stale thumbnail suppression, decode failure fallback and shutter independence.

- [ ] **Step 2: Run RED**

  Run: `./gradlew :feature:capture:testDebugUnitTest`

- [ ] **Step 3: Implement state and bounded thumbnail refresh**

  Reuse the existing `MediaStoreGallery`; keep one thumbnail job and generation. Do not add a repository, observer or cache collection for one image.

- [ ] **Step 4: Recompose the screen**

  Top: Flash/Settings. Center: preview + conditional abnormal rail + StyleStrip. Bottom: latest thumbnail/Shutter/Tools with Photo/Video above. Tools root contains Manual/RAW/Layout; Manual/Layout replace root content, RAW executes and closes.

- [ ] **Step 5: Preserve exceptional states and accessibility**

  Keep sequential flip panel, recording phase/timer/silent, partial success, Retry/Dismiss, 48dp, live regions, PiP gestures, focus and layout alternatives. Normal resolution, DUAL_READY, top Gallery/capabilities and common RAW plan copy disappear.

- [ ] **Step 6: Update screenshots and run GREEN**

  Include normal, bright/dark placeholder, sequential flip, recording, partial success, latest thumbnail/fallback, 320dp Chinese/English 1.3.

  Run:

  ```bash
  ./gradlew :feature:capture:testDebugUnitTest \
    :feature:capture:testDebugScreenshotTestDefaultTestSuite \
    :feature:capture:compileDebugAndroidTestKotlin \
    :feature:capture:lintDebug :app:assembleDebug
  ```

- [ ] **Step 7: Commit**

  ```bash
  git add feature/capture core/ui/src/main/res
  git commit -m "design(capture): make preview and shutter the primary interface"
  ```

### Task 8: Remove dead presentation assets and close the host gate

**Files:**
- Modify: `.github/workflows/android.yml`
- Modify: `docs/ci/android.yml`
- Modify: `README.md`
- Modify: `AGENTS.md`
- Modify: `docs/ARCHITECTURE.md`
- Modify: `docs/API.md`
- Modify: `docs/QUICK_START.md`
- Modify: `docs/VERIFICATION.md`
- Modify: `tools/typecheck.py`
- Modify: `tools/jvm_tests.sh` only if deleted-module discovery requires it
- Create: `tools/test_ui_contract.py`
- Delete: unreferenced strings/icons/preview helpers proven dead by search and build
- Update: `.opencode/ultracode/FEATURE_LIST.json` through task-graph evidence

**Interfaces:**
- Produces: four screenshot suites in CI: `core:ui`, `feature:capture`, `feature:gallery`, `feature:settings`.
- Produces: static checks for no capabilities route/module, no raw feature colors, no generated-foundation imports outside theme and clean generator output.

- [ ] **Step 1: Write failing static/document checks**

  In `tools/test_ui_contract.py`, assert workflow mirror equality, four screenshot tasks, three feature modules in project docs, no `feature:capabilities`/`Routes.CAPABILITIES`/`onOpenCapabilities`, generator `--check`, no absolute source path and no stale UI claims. Run it before cleanup and confirm those assertions fail.

- [ ] **Step 2: Remove dead assets and synchronize documentation**

  Use `rg` references before every deletion. Keep historical research/plans; update only current facts and commands.

- [ ] **Step 3: Run the clean host gate**

  From `git archive HEAD` plus current task commit in an isolated writable directory, run:

  ```bash
  python3 tools/generate_qz_compose.py --check
  python3 -m unittest tools.test_generate_qz_compose
  ./gradlew testDebugUnitTest lintDebug assembleDebug \
    :core:ui:testDebugScreenshotTestDefaultTestSuite \
    :feature:capture:testDebugScreenshotTestDefaultTestSuite \
    :feature:gallery:testDebugScreenshotTestDefaultTestSuite \
    :feature:settings:testDebugScreenshotTestDefaultTestSuite \
    :app:compileDebugAndroidTestKotlin \
    :feature:capture:compileDebugAndroidTestKotlin \
    :feature:gallery:compileDebugAndroidTestKotlin \
    :feature:settings:compileDebugAndroidTestKotlin
  DSH_OUTPUT_DIR=/dev/shm/ultracam-ui-final python3 tools/typecheck.py
  DSH_OUTPUT_DIR=/dev/shm/ultracam-ui-final bash tools/jvm_tests.sh
  git diff --check
  ```

- [ ] **Step 4: Perform independent code and visual reviews**

  Review against the approved spec, inspect every changed reference PNG, and record host-only evidence. Do not claim TalkBack, touch ergonomics, camera overlay contrast or hardware media output without a physical-device check.

- [ ] **Step 5: Recheck one physical photo path**

  On the already authorized physical device, install the new Debug candidate, take one normal photo and read back the new MediaStore JPEG. Do not change the existing `v1.0.0` tag/draft and do not run the excluded video/RAW/HDR/error/stress matrix unless the user changes scope.

- [ ] **Step 6: Commit evidence and push after authorization rules are satisfied**

  ```bash
  git add -A
  git commit -m "docs(ui): record the minimal interface verification evidence"
  ```

## Self-Review

- Spec coverage: all eight approved product decisions, six original pages, capabilities deletion, snapshot provenance, generation architecture and recent-thumbnail expansion map to a task.
- Type consistency: Task 7 owns `CaptureToolPanel` and latest thumbnail state; other tasks only consume existing feature contracts.
- Review Focus: narrow layout, permission recovery, capture gates, read-only semantics and thumbnail races each have an owning test step.
- Proportion: code bodies remain with implementers; the plan fixes interfaces, files, behaviors and commands.
- Device boundary: host evidence is comprehensive; only one ordinary physical photo is in scope, matching the user's explicit restriction.
