# UltraCam UI/UX and Localization Hardening Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 修复权限流、无障碍语义、安全区域、窄屏与字体缩放、交互状态和本地化，使拍摄页、相册、详情、设置和能力页达到可发布质量。

**Architecture:** `core:ui` 持有可测试的视觉原语、字符串与预览夹具；feature 模块只投影 ViewModel 状态并发送意图；`app` 掌握权限入口与 edge-to-edge 配置；Compose 语义和截图测试分别验证行为与视觉。

**Tech Stack:** Jetpack Compose、Material 3、Compose Testing、AGP test suites screenshot test、JUnit 4、AndroidX Test。

**Spec:** `docs/superpowers/specs/2026-11-30-release-hardening-design.md`

## Global Constraints

- 遵守 `docs/DESIGN.md`：黑画布、发丝线、冰蓝/琥珀语义、白色唯一实心、无卡片堆叠、无 emoji。
- `applicationId = com.ultracam.app`、minSdk 33、targetSdk 36、compileSdk 37.1、JDK 17；所有 `./gradlew` 命令前必须让 `JAVA_HOME` 指向 JDK 17。
- 所有用户可见文本来自 `core:ui` 字符串资源；中英文环境不混排。
- 交互控件至少 48dp；语义角色、状态描述和内容描述可被测试与 TalkBack 读取。
- 使用 `WindowInsets.safeDrawing` 或 Scaffold `innerPadding` 单一所有者，不双重 padding。
- 截图测试覆盖 320/360/412dp、字体 1.0/1.3、中英文；结果只作为本机视觉证据，不替代真机 eyeball。
- 本计划依赖 UI 测试基础设施（Compose ui-test-junit4、ui-test-manifest、ui-test-junit4-accessibility）在 Task 1 建立；后续任务只消费。
- 不提交构建产物、缓存、密钥或个人机器路径；提交者为 `PlutoKeating <plutokeating@users.noreply.github.com>`，禁止 Agent 署名。

## Review Focus

- **权限拒绝/永久拒绝**：首次请求前有说明；拒绝后不重复弹系统框；麦克风拒绝不阻止拍照。
- **英语环境中文风格名**：`chinese = true` 硬编码必须按 locale 决定。
- **TalkBack 无法识别图标按钮**：所有图标按钮有本地化 contentDescription 与 Role/stateDescription。
- **系统栏遮挡**：safeDrawing 只应用一次，目标 SDK 36 下顶部与底部控件不被遮挡。
- **状态抢回与误删**：缩略图版本化、删除/LUT 移除确认、只读详情禁用编辑。

---

## Task 1: Permission Explanation and Locale-Correct Strings

**Files:**
- Modify: `app/src/main/java/com/ultracam/app/MainActivity.kt`
- Modify: `core/ui/src/main/res/values/strings.xml`
- Modify: `core/ui/src/main/res/values-en/strings.xml`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt`
- Modify: `feature/capture/build.gradle.kts`
- Modify: `feature/gallery/build.gradle.kts`
- Modify: `feature/settings/build.gradle.kts`
- Modify: `app/build.gradle.kts`
- Modify: `gradle/libs.versions.toml`
- Create: `app/src/androidTest/java/com/ultracam/app/PermissionFlowTest.kt`
- Create: `feature/capture/src/androidTest/java/com/ultracam/app/feature/capture/LocalePresetNameTest.kt`

**Interfaces:**
- Produces: `enum class PermissionUiState { EXPLAIN, REQUESTING, DENIED, PERMANENTLY_DENIED, GRANTED }`，定义在 `core/ui/src/main/java/com/ultracam/app/ui/components/PermissionScreen.kt` 并由 `MainActivity` 消费。
- Consumes: `StylePreset.name(chinese: Boolean)` 已存在于 `core/model/.../StyleParams.kt:80`；UI 必须按当前 locale 传入。
- Consumes: `CAPABILITY` strings、`permission_*` strings、`style preset nameZh/nameEn`。
- 本任务为 `app`、`feature:capture`、`feature:gallery`、`feature/settings` 增加 Compose UI test 依赖与 runner，后续任务只消费；一次完成，避免每个任务重复搭基础设施。

- [ ] **Step 1: 写失败测试**

创建 Compose 权限流语义测试：首次进入显示说明与单一主按钮；点击后才请求系统权限；拒绝后显示可操作说明；永久拒绝显示「去系统设置开启」。创建 Compose locale 测试，分别设置 `Locale.ENGLISH` 与 `Locale.CHINESE`，断言风格条显示对应语言；当前 `chinese = true` 必须让英文用例失败。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :app:connectedDebugAndroidTest :feature:capture:connectedDebugAndroidTest`
Expected: FAIL；英文 locale 用例因 `chinese = true` 失败。

- [ ] **Step 3: 实现权限解释状态**

删除 `MainActivity.kt:42-44` 的自动请求；先显示说明页，只有用户点击主按钮才请求系统权限；使用 `shouldShowRequestPermissionRationale` 与已请求标记区分拒绝/永久拒绝；相机权限是硬门槛，麦克风缺失只影响录像。

- [ ] **Step 4: 修复本地化**

`CaptureScreen` 用 Compose `LocalConfiguration.current.locales[0]` 选择风格名语言，不再传 `chinese = true`；所有 UI 文案走字符串资源；检查 `values-en` 与中文逐一对应。

- [ ] **Step 5: 运行测试与构建**

Run: `./gradlew :app:connectedDebugAndroidTest :feature:capture:connectedDebugAndroidTest :app:assembleDebug lintDebug`
Expected: 全部通过。

- [ ] **Step 6: 提交**

```bash
git add app core/ui feature/capture
git commit -m "fix(ui): 完善权限说明与本地化"
```

## Task 2: Accessibility Semantics and Touch Targets

**Files:**
- Modify: `core/ui/src/main/java/com/ultracam/app/ui/components/Atoms.kt`
- Modify: `core/ui/src/main/java/com/ultracam/app/ui/components/Controls.kt`
- Modify: `core/ui/src/main/java/com/ultracam/app/ui/components/ScreenHeader.kt`
- Modify: `core/ui/src/main/java/com/ultracam/app/ui/components/PermissionScreen.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt`
- Modify: `feature/gallery/src/main/java/com/ultracam/app/feature/gallery/GalleryScreen.kt`
- Modify: `feature/gallery/src/main/java/com/ultracam/app/feature/gallery/DetailScreen.kt`
- Modify: `feature/settings/src/main/java/com/ultracam/app/feature/settings/SettingsScreen.kt`
- Modify: `core/ui/src/main/res/values/strings.xml`
- Modify: `core/ui/src/main/res/values-en/strings.xml`
- Modify: `app/build.gradle.kts`
- Modify: `core/ui/build.gradle.kts`
- Modify: `gradle/libs.versions.toml`
- Create: `app/src/androidTest/java/com/ultracam/app/AccessibilitySemanticsTest.kt`
- Test: `core/ui/src/test/java/com/ultracam/app/ui/theme/ContrastTokenTest.kt`

**Interfaces:**
- Produces: `CircleButton(label: String, ...)`、`ShutterButton(label: String, ...)` 的本地化语义参数。
- Produces: `ToggleRow` 的 `Role.Switch`、`stateDescription` 与可点击行语义。
- Produces: `SegmentedRow` 的 `Role.Tab`、选中状态与合并语义。
- Consumes: Compose accessibility test APIs、`ui-test-junit4-accessibility`。
- Produces: `core:ui` JVM JUnit 依赖与 `ContrastTokenTest`，对黑底/冰蓝/琥珀/各 Ink token 计算 WCAG 对比度并断言正文 >= 4.5:1。

- [ ] **Step 1: 写失败测试**

用 Compose 测试断言：每个图标按钮（含 ScreenHeader 返回与 PermissionScreen 主按钮）存在 contentDescription；Photo/Video、版式、设置开关和风格项有 role/stateDescription；触发 `tryPerformAccessibilityChecks()` 无标签与触摸目标错误；遍历顺序与视觉一致。`ContrastTokenTest` 对 Qz token 计算 WCAG 对比度并断言正文 >= 4.5:1。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :app:connectedDebugAndroidTest :core:ui:testDebugUnitTest --tests '*ContrastTokenTest'`
Expected: FAIL。

- [ ] **Step 3: 实现语义**

`CircleButton`/`ShutterButton` 接收 label；toggle/segmented/style row 设置 role、stateDescription、contentDescription；ScreenHeader 与 PermissionScreen 的自定义可点击元素补语义；装饰图标 `contentDescription=null`；状态行与错误提示可被 TalkBack 读出。

- [ ] **Step 4: 保证触控目标**

所有可点击控件使用 `minimumInteractiveComponentSize()` 或 48dp 边框；保持视觉直径与 Quetzalcoatl 原语不变，扩大命中区域不改变外观。

- [ ] **Step 5: 运行测试与构建**

Run: `./gradlew :app:connectedDebugAndroidTest :core:ui:testDebugUnitTest --tests '*ContrastTokenTest' lintDebug assembleDebug`
Expected: 全部通过；TalkBack 手动走查记录在 VERIFICATION。

- [ ] **Step 6: 提交**

```bash
git add core/ui feature app
git commit -m "fix(ui): 补齐无障碍语义与触控目标"
```

## Task 3: Insets, Narrow Screens and Font Scaling

**Files:**
- Modify: `app/src/main/java/com/ultracam/app/MainActivity.kt`
- Modify: `core/ui/src/main/java/com/ultracam/app/ui/components/Atoms.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt`
- Modify: `feature/gallery/src/main/java/com/ultracam/app/feature/gallery/GalleryScreen.kt`
- Modify: `feature/gallery/src/main/java/com/ultracam/app/feature/gallery/DetailScreen.kt`
- Modify: `feature/settings/src/main/java/com/ultracam/app/feature/settings/SettingsScreen.kt`
- Modify: `feature/capabilities/src/main/java/com/ultracam/app/feature/capabilities/CapabilityScreen.kt`
- Create: `feature/capture/src/screenshotTest/kotlin/com/ultracam/app/feature/capture/CaptureScreenPreviewTest.kt`
- Create: `feature/gallery/src/screenshotTest/kotlin/com/ultracam/app/feature/gallery/GalleryScreenPreviewTest.kt`
- Create: `feature/settings/src/screenshotTest/kotlin/com/ultracam/app/feature/settings/SettingsScreenPreviewTest.kt`
- Modify: `feature/capture/build.gradle.kts`、`feature/gallery/build.gradle.kts`、`feature/settings/build.gradle.kts`
- Modify: `build.gradle.kts`、`gradle.properties`、`gradle/libs.versions.toml`
- Modify: `core/ui/src/main/java/com/ultracam/app/ui/components/Atoms.kt`
- Modify: `docs/VERIFICATION.md`

**Interfaces:**
- Consumes: AGP screenshot test suite with Compose engine 0.0.1-alpha16；任务名由 AGP 在启用后通过 `./gradlew tasks --all` 发现，不硬编码。
- Produces: 三个 feature 模块各自的截图测试 task 与 reference 目录。
- Produces: 320/360/412dp、fontScale 1.0/1.3、locale zh/en 的截图参考图。

- [ ] **Step 1: 建立可执行截图测试骨架**

先在根 `gradle.properties` 明确写入 `android.experimental.enableScreenshotTest=true` 与 `android.experimental.testSuiteSupport=true`，并在三个 feature 模块配置 screenshot test suite；运行 `./gradlew tasks --all | grep -i screenshot` 确认实际 task 名。创建 preview test；首次验证因缺参考图失败。

- [ ] **Step 2: 建立截图测试基线**

用发现的 update task 生成参考图；人工 eyeball 后提交参考图。截图工具版本与 AGP 记录到 VERIFICATION。断言拍摄页顶栏在窄屏不溢出、设置页可滚动且不被系统栏遮挡、相册栅格保持 3 列。

- [ ] **Step 3: 实现 inset 与自适应**

`MainActivity` 使用 ComponentActivity edge-to-edge 或明确 `WindowCompat.enableEdgeToEdge` + 单一 safeDrawing owner；头栏窄屏自适应，拍摄底栏保持拇指区；`Mono` 增加 `maxLines` 参数，状态类文本在 fontScale 1.3 下允许换行/滚动而不裁剪。

- [ ] **Step 4: 重跑截图与测试**

Run: `./gradlew <discovered screenshot verify tasks> :app:connectedDebugAndroidTest lintDebug assembleDebug`
Expected: 全部通过；必要时按 eyeball 结果更新参考图。

- [ ] **Step 5: 提交**

```bash
git add build.gradle.kts gradle.properties gradle/libs.versions.toml feature docs/VERIFICATION.md
git commit -m "test(ui): 增加多尺寸多语言截图基线"
```

## Task 4: Capture Interactions and State Feedback

**Files:**
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureViewModel.kt`
- Modify: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt`
- Create: `feature/capture/src/main/java/com/ultracam/app/feature/capture/CompositionSettingsRecorder.kt`
- Modify: `feature/capture/build.gradle.kts`
- Create: `feature/capture/src/androidTest/java/com/ultracam/app/feature/capture/CaptureInteractionTest.kt`
- Modify: `core/ui/src/main/res/values/strings.xml`
- Modify: `core/ui/src/main/res/values-en/strings.xml`

**Interfaces:**
- Consumes: `CaptureUiState`、`SequentialStage`、`RecordingState`、`CaptureSessionState`。
- Produces: `interface CompositionSettingsRecorder { suspend fun record(layout: CompositeLayout) }`，定义在 `feature:capture`，生产实现委托挂起的 `CameraController.updateComposition`，测试用 fake 断言拖动/缩放与版式切换已提交。
- Produces: 待生效手势标记、版本化缩略图、统一录制状态文案、忙碌/错误恢复动作。

- [ ] **Step 1: 写失败 Compose 交互测试**

覆盖：快门提交后重复点击不重复拍照；顺序阶段 AWAITING_FLIP 时快门禁用；缩略图旧任务返回不覆盖新选中态；录制中冲突入口禁用；错误有明确恢复动作。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :feature:capture:connectedDebugAndroidTest`
Expected: FAIL。

- [ ] **Step 3: 实现状态与手势**

为快门增加 pending 标记；缩略图任务带 generation；Layout 拖动只在松手后提交一次；录制状态用统一 model；忙碌时禁止会重绑会话的操作。

- [ ] **Step 4: 实现四种版式预览**

普通拍照四种版式有真实预览；视频 PiP/分屏拖动与缩放按 CameraX 支持范围在开录前同步到 `CompositionSettings`，测试中通过注入的 composition recorder 断言设置已提交；不支持的版式给出文字说明，不用 silently fallback。

- [ ] **Step 5: 运行测试与构建**

Run: `./gradlew :feature:capture:connectedDebugAndroidTest :feature:capture:assembleDebug lintDebug`
Expected: 全部通过。

- [ ] **Step 6: 提交**

```bash
git add feature/capture core/ui
git commit -m "fix(capture): 统一交互状态与版式反馈"
```

## Task 5: Gallery and Settings Safety

**Files:**
- Modify: `feature/gallery/src/main/java/com/ultracam/app/feature/gallery/GalleryScreen.kt`
- Modify: `feature/gallery/src/main/java/com/ultracam/app/feature/gallery/DetailScreen.kt`
- Modify: `feature/settings/src/main/java/com/ultracam/app/feature/settings/SettingsScreen.kt`
- Modify: `core/ui/src/main/res/values/strings.xml`
- Modify: `core/ui/src/main/res/values-en/strings.xml`
- Modify: `feature/gallery/build.gradle.kts`
- Modify: `feature/settings/build.gradle.kts`
- Create: `app/src/androidTest/java/com/ultracam/app/GallerySettingsFlowTest.kt`

**Interfaces:**
- Produces: 删除确认、LUT 移除确认、只读编辑区禁用、返回刷新、错误重试、可见项缩略图加载。
- Produces: `interface ThumbnailSource { fun visibleKeys(items: List<GalleryItem>, firstVisible: Int, count: Int): Set<String>; suspend fun load(key: String): Bitmap? }`，由 ViewModel 注入以测试可见项加载。
- Produces: `GalleryViewModel.onResume()` 与 `DetailViewModel.onResume()` 显式 refresh 入口，供导航返回调用。
- Consumes: `GalleryUiState`、`DetailUiState`、`LutUiState`；Task 1 已提供 Compose test 依赖。

- [ ] **Step 1: 写失败测试**

Compose 测试断言：删除与 LUT 移除必须二次确认；只读详情所有编辑控件 disabled；返回相册自动刷新；加载失败显示重试；列表只加载可见项缩略图。

- [ ] **Step 2: 运行测试确认失败**

Run: `./gradlew :app:connectedDebugAndroidTest`
Expected: FAIL。

- [ ] **Step 3: 实现安全交互**

增加确认对话框与取消路径；只读时统一 disabled；导航返回调用 ViewModel 的 `onResume()` refresh；错误态提供 retry；`ThumbnailSource.visibleKeys()` 只返回 LazyGrid 当前可见区间与预取窗口内的 key，ViewModel 取消离开窗口的加载并复用缓存。

- [ ] **Step 4: 增加产品说明**

设置/相册文案说明 RAW 与视频位于系统相册，HEIF/HDR 依赖设备能力；所有文案中英双语。

- [ ] **Step 5: 运行测试与构建**

Run: `./gradlew :app:connectedDebugAndroidTest lintDebug assembleDebug`
Expected: 全部通过。

- [ ] **Step 6: 提交**

```bash
git add feature/gallery feature/settings core/ui app
git commit -m "fix(ui): 完善相册与设置的安全交互"
```

## Self-Review

- 权限、语义、insets、截图、交互和破坏性操作确认都有可观察测试。
- 视觉语言保持 Quetzalcoatl 不变；修复的是状态与可达性，不替换设计世界。
- 模拟器测试与截图只证明界面行为；真实屏幕 eyeball 仍留在真机门控。
