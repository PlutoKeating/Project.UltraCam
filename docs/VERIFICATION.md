# 验证记录

> 本文保留各批次原始证据。普通拍照物理验收见第 22 节；当前极简界面与 11 模块宿主门控见第 23 节。

## 1. 环境与方法

本机环境：Ubuntu 26.04 LTS / x86_64，OpenJDK 17.0.21.1（通过 `JAVA_HOME` 指向 JDK 17 安装目录），Android SDK Platform 37.1，Build Tools 36.0.0。**第 1–4、6–8 节保留 Task 8 多模块收口快照，第 5 节已更新为当前极简界面真机清单**。后续批次证据按时间追加；当前宿主门控见第 23 节。

| 层 | 手段 | 覆盖内容 |
|---|---|---|
| A Gradle 门控 | Gradle 9.9.3 + AGP 9.5.3 根任务 `testDebugUnitTest lintDebug assembleDebug` | 全部 12 个模块的 Debug 单测、lint、编译与 APK 打包 |
| B 离线类型检查 | kotlinc 2.4.21 + Compose 编译器插件 + 真实依赖类库 + Android API 37 类库 | `app`、`core/*`、`feature/*` 主源码、API 签名、`core:ui` R 与 app BuildConfig 桩 |
| C 纯 JVM 测试 | JUnit 4 + 动态发现的纯 JVM 源文件和测试 | 几何、曲线、矩阵、LUT、合成、sidecar、降级裁决 |
| D 真机验收 | 安装 APK 后按第 5 节执行 | 相机 HAL、双摄、录制、RAW/HDR/HEIF、取景与性能 |

## 2. 结果

| 项 | 命令 | 结果 |
|---|---|---|
| 根单元测试 | `./gradlew testDebugUnitTest` | **55 项全通过**，0 failure / 0 error / 0 skipped |
| 全模块 lint | `./gradlew lintDebug` | **0 error**；11 warnings + 1 hint（hint 为 `AutoboxingStateCreation`） |
| Debug APK | `./gradlew assembleDebug` | **通过**，`app/build/outputs/apk/debug/app-debug.apk`（约 61 MB） |
| 离线类型检查 | `python3 tools/typecheck.py` | **0 error**，编译 53 个 Kotlin 文件（51 个主源码 + R/BuildConfig 桩） |
| 纯 JVM 测试 | `bash tools/jvm_tests.sh` | **55 项全通过**；17 个纯 JVM 源文件、8 个测试文件 |
| 资源引用 | `tools/gen_rstub.py` 从 `core/ui/src/main/res` 生成 R 桩 | 100 个资源条目；不存在的资源引用会直接编译失败 |
| APK 标识 | `aapt dump badging` | package `com.ultracam.app`，versionName `1.0.0`，minSdk 33 / targetSdk 36 |
| app 声明权限 | `app/src/main/AndroidManifest.xml` | `android.permission.CAMERA`、`android.permission.RECORD_AUDIO` |
| APK 合并后完整权限集 | `aapt dump badging app/build/outputs/apk/debug/app-debug.apk` | app 声明的两项，加依赖合并的 `com.ultracam.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`、`android.permission.ACCESS_NETWORK_STATE` |

完整 Gradle 命令输出 `BUILD SUCCESSFUL`。依赖解析到的关键版本与 `gradle/libs.versions.toml` 一致：CameraX 1.7.0、Compose BOM 2026.11.01、Kotlin 2.4.21、coroutines 1.11.0、exifinterface 1.4.2、heifwriter 1.2.0。所有模块的 `compileSdk` DSL 均为 API 37 minor 1。

代码规模：51 个主 Kotlin 文件 / 7617 行；8 个测试文件 / 792 行；`core:ui` 有 14 个资源文件，对应 100 个 R 资源条目（88 条字符串、5 个字体、2 个 mipmap、1 个 drawable、2 个 xml、1 个 style、1 个 color）。

离线类型检查解析到 187 个依赖，仍有 10 个既有传递依赖包未取到；Kotlin 编译退出码为 0，实际 Gradle 编译、测试与打包均通过。JVM 工具链会输出 JDK 对 `System.load` / `Unsafe.invokeCleaner` 的警告，不影响测试结果。

### 2.1 风格渲染的视觉证据

下图由**出货代码本身**（`StyleRasterizer` + `StyleComposer`，与成片同一套像素运算）在一张合成测试图上生成，
十款风格各自独立渲染，不是示意图也不是调色板占位：

![十款风格在同一画面上的渲染结果](assets/verification/styles.jpg)

结论：十款风格两两可区分——暖负片整体偏暖、冷负片偏青、高调整体提亮、低调压暗四角、褪色抬黑位、
石墨去色、天际线暗部青亮部橙、柔肤磨平纹理、光晕在亮部散开。真实照片上的观感仍需在手机上确认。

## 3. 本次收口验证

1. **动态模块发现**：临时夹具加入新的 `core/dynamic`、`feature/dynamic` 与 `core/ui` 源/测试根。旧脚本的 JVM 检查因目录不存在而失败，类型检查遗漏新 core 源文件；更新后两个脚本都发现新根，JVM 夹具 2 项测试通过，类型检查编译 5 个 Kotlin 文件（3 个夹具源码 + R/BuildConfig 桩）。正式仓库仍为 55 项测试。
2. **app 依赖边界**：`app` 保留四个 feature 与组装直接使用的 `core:camera`、`core:render`、`core:storage`、`core:style`、`core:ui`；移除已迁移源码对应的重复外部依赖。Gradle 编译和 APK 打包通过。
3. **lint 机械修复**：录音权限检查改为显式 `ContextCompat.checkSelfPermission(...) == PERMISSION_GRANTED`；Camera2Interop 使用 `androidx.annotation.OptIn`；`app_name` 标记 `translatable="false"`。`core:camera` 清单重复声明 `RECORD_AUDIO`，不改变 app 声明权限；依赖合并后的 APK 完整权限集见第 2 节。
4. **CI 与文档**：CI 模板使用三个根任务并收集全部模块报告；README、ARCHITECTURE、API、QUICK_START 与本文件同步真实模块树、compileSdk 37.1、根命令和当前环境。

## 4. 本机未验证的部分

| 项 | 为什么没执行 | 怎么补 |
|---|---|---|
| 安装与启动 | `adb devices -l` 没有设备 | `adb install -r app/build/outputs/apk/debug/app-debug.apk` |
| 双摄并发真机行为 | 依赖具体 HAL | 见下方验收清单第 2、3、8 项 |
| Ultra HDR / RAW / HEIF | 依赖设备编码器与相机能力 | 见验收清单第 7 项 |
| 取景观感、性能、耗电 | 需要真实屏幕与传感器 | 见验收清单第 1、4 项 |

## 5. 真机验收清单

按顺序做，每项都写明「预期」和「不符合时看哪里」。

### 1. 启动、权限与普通拍照（当前主路径）
1. 首次打开只显示相机权限说明；点「允许相机访问」后才弹系统 `CAMERA` 授权。
2. 授予 `CAMERA` 后进入取景。顶部只有 Flash / Settings，底部为最近照片 / 白色快门 / Tools，Photo/Video 位于快门上方。
3. 普通拍照无需打开 Tools；需要调整时只展开 Manual 或 Layout 一层，再收起回到取景。
4. 点普通快门。并发可用时一次完成；顺序模式按提示完成后置快门、翻转确认与前置快门。
5. 保存提示出现后打开系统相册，读回 `Pictures/UltraCam` 新增 JPEG，确认可解码、宽高和字节数非零、`IS_PENDING=0`。
- 预期：预览、普通快门、保存提示和系统相册读回形成一条连续路径；没有消费者诊断页面作为前置条件。
- 不符合：`MainActivity` 权限流 / `CaptureScreen` / `CaptureViewModel.shutter` / `CapturePersistenceService`。

### 2. 当前界面与物理无障碍
1. Flash / Settings / 最近照片 / 快门 / Tools 均至少 48dp；Tools 报告收起、展开与当前 Manual/Layout 选择，Flash 区分 Auto/On/Off。
2. 在亮、暗取景上检查图标与异常状态 rail 的可读性；用 TalkBack 走查顺序和状态朗读。
3. 320dp 与大字号下打开 Tools，确认 Manual / RAW / Layout、Photo/Video、最近照片与快门仍可到达。
- 预期：颜色不是唯一状态信号，系统栏不遮挡控件；这些结论必须来自物理设备观察。

### 3. 双摄照片（M3）
1. 支持并发：取景中同时看到主画面与右下角小窗，不依赖常驻 ready 文案判断。
2. 直接按普通快门 → 正在拍摄 → 已保存。
3. 需要版式时从 Tools 打开 Layout；小窗模式可拖动/双指缩放，松手后停在新位置/新尺寸。
- 预期：相册里出现一张成片，小窗内容来自前置。
- 不支持并发：直接出现「请翻转手机」，按引导拍第二张后合成。
- 不符合：`CameraController.captureBoth` / `PixelCompositor`。

### 4. 风格（M4）
1. 风格条里每一格都是**你当前画面**的真实渲染缩略图（不是静态色块）。
2. 选「暖负片」→ 取景画面整体偏暖（近似），缩略图与成片是完整效果。
3. 调强度到 0 → 成片等于原片。
- 预期：同一风格在缩略图与成片里观感一致。
- 已知差异：取景只用色彩矩阵近似，缺少颗粒/暗角/质感；这是 ARCHITECTURE 2.1 的取舍。

### 5. 相册与再编辑（M5）
1. 相册按三列栅格排列，无卡片。
2. 打开任一张 → 换风格、换版式、调强度 → 画面重新渲染。
3. 「保存为新照片」→ 相册多一张；原照片仍在。
- 预期：新照片可以继续再编辑；两张照片共享同一组私有原图（不复制），删除其中一张不会破坏另一张。
- 若提示「缺少原图」：说明拍摄时关掉了「保留原图」。

### 6. 录制（M6）
> 扩展验收；普通拍照复查不要求执行。以下步骤已按当前 Tools 路径更新。

1. 切到 Video；从 Tools 打开 Layout，开录前依次选择角落画中画、上下分屏、左右分屏、全幅叠化，并检查取景中的前后角色、主次与裁切。
2. 每种版式各录一条短片。开录前调整版式、主次与小窗位置/大小；STARTING、RECORDING、FINALIZING 期间确认版式与主次入口锁定，停止并完成收尾后才可再次修改。
3. 从系统相册打开或导出每条 MP4，用解码器检查首帧、中间帧和末帧；四种版式、前后角色、主次、方向及裁切必须与开录前取景一致，分屏中的两路圆形参照物不能被拉伸成椭圆。
4. 另录单后置视频：界面不提供双路版式操作，输出始终为单画面。
- 预期：四条双摄 MP4 与一条单后置 MP4 都可播放；授予麦克风时音轨存在，拒绝麦克风时仍可录制无声视频。开始录制后的手势或版式点击不能改变当前文件。
- 不符合：`DualVideoEffect` / `DualVideoProcessor` / `CameraController.updateComposition` / `RecordingSessionCoordinator`；当前证据状态见[第 20 节](#20-当前验证状态)。

### 7. 进阶（M7）
> 扩展验收；普通拍照复查不要求执行。RAW 已移入 Tools。

1. 打开 Tools 点 RAW → 工具层关闭并开始高级拍摄；DCIM/UltraCam 下出现 `.dng`，可用 Lightroom/Snapseed 打开。
2. 设置里开「HDR 优先」→ 回到取景按普通快门。各模式按真实代码分别核对：
   - **并发**：`CaptureViewModel.settleConcurrentHdr` 委托 `settleHdr` 逐角色检查；有增益图的角色经 `MediaStoreGallery.saveHdrOriginal` 发布不改写的 HDR 原片，无增益图的返回帧按该角色报告 `OriginalIssue.NO_GAIN_MAP`。一次快门产生 **0–2 份 HDR 原片**，并另有**最多一份 SDR composite/single 处理照片**。
   - **顺序混合 HDR/SDR**：`completeSequentialCapture` 只保证保留实含增益图的 HDR 原片，并按保留数量汇总提示；当前实现不按角色声称哪一路是 no-gain-map。
   - **单张**：`saveHdrSingle` 遇到 HDR 尝试实际返回普通无增益图 JPEG 时，沿用 `HdrOutputNote.NO_GAIN_MAP` 提示并保存 SDR 处理照片。
   风格、水印、镜像只应用到 SDR 处理照片，HDR 原片保留相机原始字节。
3. 设置里开「同时导出 HEIF」→ 拍一张 → 相册出现 `.heic`。若失败会给出提示且不影响 JPEG；HEIC 必须能被系统解码器打开。
4. 设置里开「方形水印」→ 成片左下角出现等宽小字 + 一条发丝线。
- 不符合：`RawCapturer` / `HeifExporter` / `MediaStoreGallery.saveHdrOriginal` / `CaptureViewModel.saveHdrSingle` 与并发 HDR 持久化路径。

### 8. 降级与稳定性（贯穿）
1. 打开系统相机 App 占用相机，再回到 UltraCam → 应提示「相机被占用，已切换到顺序拍摄」而不是崩溃。
2. 设置里关掉「前后同拍」→ 返回取景后按当前模式与提示完成单后置或顺序拍摄，不显示并发 ready 文案。
- 预期：任何一级失败都有明确文案，绝不出现「显示成功但相册没东西」。

## 6. 复现命令

```bash
# 1. 完整 Gradle 门控（先将 JAVA_HOME 指向 JDK 17 安装目录）
./gradlew testDebugUnitTest lintDebug assembleDebug

# 2. 离线类型检查（动态扫描 app、core/*、feature/*）
python3 tools/typecheck.py

# 3. 纯 JVM 单元测试（动态扫描所有模块源文件与测试）
bash tools/jvm_tests.sh

# 4. 安装真机验收
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

两个离线脚本使用 `/tmp/kt` 下的工具链；`typecheck.py` 会在缺依赖时自动下载。它们不打包 APK，APK 由 Gradle `assembleDebug` 生成。

## 7. 已知风险与观测点

| 风险 | 观测方法 | 兜底 |
|---|---|---|
| 某些机型并发绑定抛 `IllegalArgumentException` | `UltraCam` / `CameraX` 日志 + 取景页降级提示 | 自动切顺序拍摄，文案说明原因 |
| 并发时 HAL 报 `ERROR_CAMERA_DEVICE` | 看门狗监听 `CameraState` | 同上，并记录原因 |
| HEIF 编码器缺失、HEIC 解码不支持或编码超时 | 提示「HEIF 导出失败」及原因 | 编码前门控；失败删除临时文件与 pending 行，JPEG 已落盘，功能不受影响 |
| CPU 成片耗时（300 万像素约 1–2 秒） | 快门到「已保存」的间隔 | 期间有「正在合成」遮罩；后续可改多线程分块 |
| 取景色彩近似与成片有差距 | 对比风格缩略图与成片 | 缩略图是完整渲染，用户拍前就能看到准确结果 |
| 离线依赖解析有 10 个包缺失 | `python3 tools/typecheck.py` 的 `missing` 列表 | Gradle 真实依赖解析与完整构建作为最终门控 |

## 8. 对应提交

见 `git log --oneline`。本次提交信息：`refactor: 完成多模块迁移并更新开发工具链`。录像可靠性的前置提交见 `git log --oneline -- core/camera core/storage`；Task 6 提交信息见下一节。

---

## 9. 录像交互与仪器测试（Task 6）

### 9.1 环境、证据分级与结果

- API 34 模拟器：`emulator-5556`（AVD `PixoTapTest`，`sdk_gphone64_x86_64`，Android 14）在本机可用。
- 命令：`JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ANDROID_SERIAL=emulator-5556 ./gradlew :app:connectedDebugAndroidTest`
- 结果：`com.ultracam.app.RecordingLifecycleTest` **9 项全部通过**，0 failure / 0 skipped，最终一次 9.178s。运行器 `androidx.test.runner.AndroidJUnitRunner`；`app` 增加 `androidx.test:{runner,core,ext:junit}`、`ui-test-junit4` 与 debug `ui-test-manifest`（版本经 `libs.versions.toml` 别名管理）。
- 这些结果是**模拟器 smoke**：只证明界面契约、统一状态投影与状态机终态收敛。**不证明**相机 HAL、双摄并发、MP4 格式/音轨、真实锁屏、通知栏点击、来电或长时间稳定性；这些留给第 9.3 节的真机门控。
- 物理机 `e3832d36`（Android 36，型号 `2201123G`）在线，但本任务没有在它上面执行验收，也没有把它的结果写进任何通过结论。

### 9.2 仪器测试覆盖矩阵

| 用例 | 模拟器实际验证 | 不在模拟器范围内 |
|---|---|---|
| `timerFollowsUnifiedRecordingStateAcrossBackgroundAndLockScreen` | 计时文本只跟随 `RecordingState.elapsedNanos`（00:05 → 00:09），阶段不变；页面没有独立计时器 | 真实锁屏断电、真实后台进程优先级 |
| `conflictingActionsDisabledWhileRecording` | 模式/RAW/版式/主次/风格/手动入口被标记 disabled；内层 RAW 按钮即使被点击，回调计数仍为 0 | 真机触摸冲突与相机重绑后的 HAL 行为 |
| `conflictingActionsEnabledWhenIdleAndDisabledWhenBusy` | 空闲可用、忙碌禁用；RAW 回调从 0 变 1 后再被忙碌挡住 | — |
| `errorShowsExplicitRecoveryAction` | 错误文案可见，`capture_error_action` 可点击并触发恢复回调 | 真实 Finalize 失败后的文件恢复扫描结果 |
| `silentRecordingIsLabelledWhenAudioDisabled` | `recordingWithAudio=false` 时显示「无声录制」，true 时不显示 | 系统拒绝 `RECORD_AUDIO` 后实际 MP4 是否无音轨 |
| `finalizeTimeoutFeedsErrorPromptAndRecoveryAction` | 用真实 reducer 注入 `FinalizeTimedOut`，得到 `FAILED` + `.partial` 保留 + 精确错误文案，界面显示并提供恢复动作 | 真实 CameraX 20 秒停止超时（非注入） |
| `terminalStatesStopPresentationForBothStopEntries` | `SAVED` 与 `FAILED` 都收敛为「不在录制」的界面，快门重新可用 | 通知栏按钮的真实点击路径 |
| `pageDetachAndAttachKeepRecordingPhase` | `PageDetached` / `PageAttached` 不改变阶段与 elapsed | 真实 Activity 生命周期与前台 Service 绑定 |
| `pageStopAndNotificationStopShareOneTerminalState` | 两次 `Stop` 幂等，终态与页面停止一致 | 真实通知 PendingIntent 投递 |

TDD 记录：先写测试并运行，`:app:compileDebugAndroidTestKotlin` 因 `CaptureContent` 为 private、`CaptureUiState.recording` 仍是 `Boolean`、缺少 `onRetry` / `recordingWithAudio` 而报 `INVISIBLE_REFERENCE` / 类型不匹配 / `UNRESOLVED_REFERENCE`（RED）；实现统一 `RecordingState`、门控与恢复动作后，同一命令 GREEN，9/9 通过。

### 9.3 真机门控（未执行，不能由模拟器结果替代）

按第 5 节清单完成后，额外确认以下录像与可靠性场景：

1. **四种双摄版式与前后画面 identity**：分别选择角落画中画、上下分屏、左右分屏、全幅叠化。每次只在开录前调整版式、主次及小窗位置/大小；STARTING、RECORDING、FINALIZING 期间确认这些入口锁定，停止收尾后恢复。逐条解码 MP4 的首帧、中间帧和末帧，比对前后角色、主次、方向、裁切与开录前取景一致；上下/左右分屏分别居中裁切，不拉伸画面。
2. **后台 / 锁屏**：开始录制后按 Home 键、再按电源键锁屏，等待 30 秒以上，确认 elapsed 继续增长且录制不中断；点亮回到页面后仍在录制，停止后相册出现一条可播放 MP4。
3. **来电 / 音频焦点**：录制中接听来电，确认录制按预期停止或保留 `.partial`，错误提示与恢复动作符合第 5 节，且不出现「显示成功但相册没有文件」。
4. **低存储**：将设备存储填满后开始并停止录制，确认自发 Finalize 保留 `.partial`、进入 `FAILED`、提示明确，重启后恢复扫描不误删有效片段。
5. **通知栏停止**：下拉前台通知点击停止，确认终态与页面快门停止一致（只产生一次 Finalize、不重复发布 MediaStore 行）。
6. **无音频权限**：系统设置里拒绝 `RECORD_AUDIO` 后录制，确认视频可播放且无音轨；授予时音轨存在。
7. **通知权限拒绝**：拒绝 `POST_NOTIFICATIONS` 后仍能开始录制并在前台服务存活。
8. **格式与稳定性**：四种版式的 MP4 分辨率、时长、音轨与解码画面均正确；连续多次录制、反复前后台切换、HAL 报错降级后不崩溃、不留永久 `IS_PENDING`。

### 9.4 复现命令

```bash
# 完整 Gradle 门控（先将 JAVA_HOME 指向 JDK 17）
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew testDebugUnitTest lintDebug assembleDebug

# 录像 UI / 状态机仪器测试（API 34 模拟器）
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ANDROID_SERIAL=emulator-5556 \
  ./gradlew :app:connectedDebugAndroidTest

# 离线检查
python3 tools/typecheck.py
bash tools/jvm_tests.sh
git diff --check
```

Task 6 的根门控、离线检查与提交证据在 `.superpowers/sdd/2026-11-30-camera-recording-reliability/task-6-report.md`。本任务没有提交 APK、缓存、凭据或个人机器路径。

---

## 10. 数据与格式正确性（Task 1–8，2026-12-01）

### 10.1 环境与结果

- 模拟器：`emulator-5556`（`PixoTapTest`，`sdk_gphone64_x86_64`，Android 14 / API 34）。
- 物理机：`e3832d36`（`2201123G`，Android 16 / API 36）。
- 根门控：`JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew testDebugUnitTest lintDebug assembleDebug :core:storage:connectedDebugAndroidTest` → `BUILD SUCCESSFUL`。

| 层 | 结果 |
|---|---|
| Gradle 单元测试（12 模块中 6 个含 JVM 测试） | **204 项全通过**，0 failure / 0 error / 0 skipped |
| `core:storage` 仪器测试（API 34 模拟器） | **50 项，49 通过 / 0 failure / 1 skipped**（`RawPublishTest` 的既有模拟器 RAW 跳过）；API 36 物理机 50/50 |
| `CaptureRecoveryTest` | **20/20**，API 34 模拟器与 API 36 物理机各一次 |
| `PhotoPublicationTest` | **13/13**，API 34 模拟器与 API 36 物理机各一次 |
| Lint | **0 error**；11 warnings、1 hint |
| Debug APK | `./gradlew assembleDebug` 通过 |
| 离线类型检查 | `python3 tools/typecheck.py` exit 0，编译 **88** 个 Kotlin 文件；仍是既有的 10 个传递依赖包缺失 |
| 纯 JVM 测试 | `bash tools/jvm_tests.sh` → **OK (187 tests)** |
| app 仪器测试编译 | `:app:compileDebugAndroidTestKotlin` 通过（录像 UI 测试未在本任务重跑） |

### 10.2 照片事务、共享原图与恢复覆盖

`PhotoFileStoreTest`（18 项 JVM）覆盖：staging 只写 `.staging`、sidecar/角色文件、提交原子 rename、重复提交幂等、拒绝覆盖已提交目录、失败只回滚暂存、提交后清理空暂存根、共享 capture 只写 sidecar、扫描/删除/隔离目录。

`CaptureReferenceLedgerTest`（11 项 JVM）覆盖：记录/重载、upsert、共享引用计数、删除最后一条归零、`linkMedia` 保留原图集合、无原图引用、原子替换无临时文件、损坏账本抛 `CaptureLedgerException` 且保留原文件、未来版本拒绝、批量写入后重载一致。

`PhotoPublicationTest`（13 项仪器）覆盖：insert / write / EXIF / publisher / 取消失败都回滚暂存并删除 pending 行；`IS_PENDING=0` 影响 0 行按失败；成功提交角色原图与 sidecar；无原图路径走注入的 `PhotoPublisher`；**commit 失败只删除新发布行并保留旧照片原图**；真实 MediaStore 的 captureId 关联与真实 EXIF 失败清理；错误文案为本地可操作提示。

`CaptureRecoveryTest`（20 项仪器）覆盖：

| 用例 | 断言 |
|---|---|
| `publishedPhotoWithStagedOriginalsIsCommittedAndLedgerRepaired` | 已发布 + staged → 补提交、补账本；第二次恢复空报告 |
| `stagedTransactionWithoutPublishedPhotoIsRolledBack` | 无媒体行的 staged → 回滚，暂存根消失 |
| `pendingUltraCamRowsAreDeletedButForeignDirectoriesAreUntouched` | 只删 `Pictures/UltraCam` 与 `DCIM/UltraCam` pending，`Pictures/OtherUltraCamTest` 保留 |
| `publishedPhotoWithoutLedgerIsRepaired` | 已发布 + 已提交原图但缺账本 → 补引用 |
| `sharedOriginalsSurviveUntilTheLastReferenceIsDeleted` | 删一张共享照片不破坏另一张；最后一条引用删除才清理原图 |
| `recoveryDropsReferencesWhoseMediaIsGoneAndReclaimsOriginals` | 媒体已删 → 引用释放；计数归零删原图；恢复幂等 |
| `corruptOriginalsAreQuarantinedNotDeleted` | 空 `back.jpg` 整体移入 `.corrupt` 并保留字节 |
| `saveAsNewSharesOriginalsAndKeepsItsOwnSidecar` | 另存为不复制原图；新 capture 有自己的 sidecar；删除后源原图保留 |
| `galleryItemsAndPublishedScanExposeCaptureId` | 相册列表与恢复扫描都能解析 captureId；EXIF 关联可读 |
| `newCaptureIdNeverRepeatsWithinTheSameMillisecond` | 同毫秒连续生成 8 个 captureId 互不重复 |
| `saveAsNewFromUnledgeredSourceSurvivesDeletingTheCopy` | 源照片无账本记录时，另存为先补登源引用；删除副本不破坏源原图 |
| `recoveryRegistersPublishedSourceBeforeDroppingCopyReference` | 旧账本只有副本引用时，恢复先补登已发布源照片，再释放副本引用 |
| `concurrentCopyDeleteAndRecoveryKeepTheSourceOriginals` | 删除副本与恢复并发时共享锁保证源原图保留 |
| `corruptLedgerIsQuarantinedWithoutDeletingPrivateDirectories` | 损坏账本改名保留；本轮不删私有目录；常规引用重建 |
| `corruptSidecarIsReportedAndOriginalsSurviveRepeatedRecovery` | 损坏 sidecar 保留原图并报告；重复恢复 `hasMutations=false` |
| `recoveryRecordsPerEntryFailureAndContinues` | 单条隔离失败记录 `RECOVERY_FAILED`，其他恢复动作继续 |
| `saveAsNewMissingOriginalSetDropsPreRegisteredReference` | 发布前的空引用在检查失败时被清掉 |
| `v1 primary only back original is migrated and never quarantined` | v1 单摄 `primary.jpg`（label=back）迁移为可再编辑 `back.jpg`，不移动 `.corrupt` |
| `indeterminate primary only legacy stays read only without quarantine` | 前置/无法判定的 v1 单摄保持只读与原文件，不隔离、不猜角色 |
| `newCaptureId never parses the ledger on the shutter path` | 账本损坏时快门 id 生成仍可用且不读取/改写账本 |

### 10.3 TDD 记录（RED → GREEN）

1. `CaptureReferenceLedgerTest` 先写并运行 `:core:storage:testDebugUnitTest`，编译器报 `Unresolved reference 'CaptureReferenceLedger'`（RED）；实现账本后同命令 11/11 通过。
2. `PhotoFileStoreTest` 增加暂存根清理、共享 sidecar、目录扫描/删除/隔离用例；运行后报 `Unresolved reference 'stageMetadata' / 'CORRUPT_DIR' / 'committedDirectories'` 等（RED）；实现后 17/17 通过。
3. `PhotoPublicationTest` 新增 commit 失败用例首次运行真实失败：第二次同 captureId 事务失败后，旧 `back.jpg` 被删除（`FileNotFoundException`）。修复为「commit 失败只删本次发布行、不删已存在原图」后 13/13 通过。
4. `CaptureRecoveryTest` 在 API 34 模拟器与 API 36 物理机均 20/20 通过。

### 10.4 仍未由本批次证明的部分

- 真机 HAL 的双摄并发、双 RAW、并发 JPEG_R、gain-map HDR 行为仍按第 5 / 9.3 节真机门控验收；模拟器与单台物理机不能替代其他机型。
- 本批次没有在物理机上重跑录像 UI 仪器测试；只验证了 app 仪器测试可编译。
- 启动恢复的并发窗口按「同一 `CapturePersistenceService` 实例的互斥锁」设计；跨进程同时写入不在本应用模型内。

### 10.5 Fix round 1（共享源原图、恢复容错与边界修正）

审查发现：`saveAsNewReference` 只登记副本引用，而源照片可能没有账本记录；删除副本或恢复释放引用时会把仍在相册里的源照片原图当孤儿删除。测试之所以漏掉，是因为旧用例预先登记了源引用。

修复与验证：

1. `saveAsNewReference` 在源集合没有账本记录时先补登 `originalSetId → originalSetId`，再登记副本；解析共享源时跟随到真正的原图集合。
2. `recoverCaptures()` 把「已发布但缺账本 → 补引用」移到「媒体已删 → 释放引用」之前，旧账本只剩副本引用时也不会删除源原图。
3. `CaptureStorage.saveAsNewReference` / `deleteReference` 改为挂起函数，并与 `CapturePersistenceService` 共用 `photoMutex`；发布、另存为、删除引用与启动恢复串行化。
4. 恢复改为逐条容错：pending 删除检查实际影响行数（`delete` 返回行数），单条异常记录 `RECOVERY_FAILED` 后继续；`CancellationException` 继续抛出；隔离失败的原图目录被保护，后续账本清理不删除。
5. pending 扫描使用 `RELATIVE_PATH LIKE 'Pictures/UltraCam/%'` / `'DCIM/UltraCam/%'`，不再误删 `Pictures/UltraCamSibling` 等兄弟目录。
6. `saveAsNew` 的原图集合检查移入清理 `try`，失败时移除发布前登记的空引用。
7. `CaptureRecoveryReport` 增加 `hasMutations`；KDoc 明确损坏 sidecar 是诊断条目、可能重复报告，幂等以「无状态变更 + 文件字节不变」判断。
8. `UltraCamApplication` 的恢复 `runCatching` 改为显式 `try/catch`，`CancellationException` 重新抛出。
9. `DetailViewModel` KDoc 改为共享原图语义。

TDD 记录：新增 7 项仪器测试后先运行，17 项中 6 项失败（源原图被删、并发删除被删、pending 兄弟目录被删、恢复首条异常中断、发布前引用残留），随后实现上述修复，同一命令 17/17 通过。聚焦结果：

```text
CaptureRecoveryTest (API 34 模拟器)   17/17
CaptureRecoveryTest (API 36 物理机)   17/17
core:storage connected               47 项，46 通过 / 1 skipped
根 JVM 测试                          202 项全通过
lint                                 0 error；11 warnings、1 hint
python3 tools/typecheck.py           exit 0，88 个 Kotlin 文件
bash tools/jvm_tests.sh              OK (186 tests)
```

### 10.6 Final-review fix（v1 单摄原图与快门路径 IO）

最终审查发现两处数据/性能问题：

1. **v1 单摄原图被误判损坏**：旧代码只写 `primary.jpg`；迁移要求 `primary.jpg` 与 `secondary.jpg` 同时存在，`hasOriginals` 也只认真实双文件，导致恢复把单摄 legacy 目录移入 `.corrupt` 并丢掉引用。
2. **`newCaptureId()` 在快门路径读盘**：每次拍摄都通过 `referenced()` 读取并解析整份 `references.json`，且调用点都在 ViewModel 的拍摄路径。

修复：

- `RoleOriginalStore.migrateLegacy` 接受单摄 `primary.jpg`：`lensLabel=="back"` 时迁移成 `back.jpg`（front=null）；前置/无法判定时返回 null 但保留原文件只读，绝不猜测角色或隔离。v1 sidecar 仍按原默认值解码。
- `PhotoFileStore.hasOriginals` 把非空的 `primary.jpg` / `secondary.jpg` 视为可保留原图集合；只有真正缺字节或纯 sidecar 目录才会进入隔离/清理流程。
- `CaptureStorage.newCaptureId` 移除引用账本读取，改用进程内计数器、已发放 ID 集合与已提交目录存在性判重；同毫秒冲突继续追加序号。
- 恢复契约和 KDoc 同步：单摄 legacy 可再编辑（back）或至少只读保留，不再 `.corrupt`。

验证：

```text
RoleOriginalStoreTest            12/12（新增 primary-only 迁移/只读用例）
PhotoFileStoreTest               18/18（新增 primary-only 视为原图集合）
CaptureRecoveryTest              20/20（API 34 模拟器与 API 36 物理机）
  - v1 primary-only back：loadOriginals 返回 back，目录不移动 `.corrupt`
  - 前置/无法判定 primary-only：保持只读，不隔离
  - 账本损坏时 newCaptureId 仍返回唯一 ID，且账本文件字节不变
根 JVM 测试                       204 项全通过
core:storage connected            50 项（49 通过 / 1 既有 RAW skip），API 36 物理机 50/50
lint                              0 error；11 warnings、1 hint
typecheck                         exit 0，88 个 Kotlin 文件
jvm_tests                         OK (187 tests)
```

同轮其它最终审查项：

- `captureRawSequentially` 的 `onCaptured` 保存失败现在包成 `RawCaptureBatchFailure(saved, target, cause)`，`captured` 只包含已成功落库的帧；新增「第二路保存失败报告第一路」JVM 测试。
- `retryAfterError` 在 capabilities 为空或带 `probeError` 时重新探测，再重开预览。
- `HdrOutputPlan` 删除未被消费的 `produceSdr` / `sdrMirrorFront` / `sdrStyle` / `sdrWatermark`，只保留 `keepHdrOriginal` 与提示；SDR 渲染参数继续由调用方直接持有。
- `CapturePersistenceService` 的 `references` 与 `photoLock` 改为必填，不再有重复默认账本；AppGraph、摄影/相册测试都显式注入同一实例。
- HDR/RAW/HEIF 的 pending 行创建接入共享 `photoMutex`，与启动恢复串行。
- `RoleOriginalsTest` 用逐字节内容断言替代数组身份比较。
- 文档明确：HDR 原片不挂 captureId，删除 SDR 成片不会联动删除 HDR 原片，HDR 与 RAW DNG 一样由用户管理；`VERIFIED` 只证明 per-camera session 查询/单摄绑定，不证明前后摄同时出流。

---

## 11. 无障碍语义与触控目标（UI Task 2，2026-12-01）

### 11.1 环境与范围

- API 34 模拟器 `emulator-5556`（AVD `PixoTapTest`，Android 14，1080×2400 @ 2.625x）。
- 覆盖：`core:ui` 共享组件（`CircleButton`、`ShutterButton`、`ToggleRow`、`SegmentedRow`、`StyleStrip`、
  `HairlineSlider`、`ScreenHeader`、`PermissionScreen`）与 captive 页/相册/详情/设置的实际调用点。
- 本任务新增 `ContrastTokenTest`（JVM）、`PermissionStateTest`（JVM）与 `AccessibilitySemanticsTest`（仪器）。

### 11.2 RED / GREEN

RED（临时把语义与 48dp 命中区回退后运行 `AccessibilitySemanticsTest`，随后恢复）：

```text
BUILD FAILED
tests="7" failures="6"
  screenHeaderBackIsLabelledAndHasTouchTarget  ContentDescription = [Back] 不匹配
  iconButtonsAreLabelledWithButtonRoleAndTouchTargets  ContentDescription = [Flash] 不匹配
  toggleRowExposesSwitchRoleAndOnOffState      ContentDescription contains 'Grid' 不匹配
  segmentedRowExposesTabRoleAndSelection       Role = 'Tab' 不匹配
  styleStripItemsExposeLocalizedNameRoleAndSelection  Role = 'RadioButton' 不匹配
  permissionScreenActionsAreLabelledAndTouchable  Actual height 14.48dp < 48dp
```

> 初次提交的遍历用例只比较了几何 bounds，已在修复轮替换为真实语义树顺序断言，见第 12 节。

GREEN（最终门控，`JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64`）：

```bash
ANDROID_SERIAL=emulator-5556 ./gradlew \
  :app:connectedDebugAndroidTest :feature:capture:connectedDebugAndroidTest \
  :core:ui:testDebugUnitTest --tests '*ContrastTokenTest' lintDebug assembleDebug
```

结果：

| 项 | 结果 |
|---|---|
| `:app:connectedDebugAndroidTest` | 22/22（初次提交；修复轮为 24/24，见第 12 节） |
| `:feature:capture:connectedDebugAndroidTest` | 2/2（初次提交；修复轮为 6/6，见第 12 节） |
| `ContrastTokenTest` | 4/4（初次提交；修复轮改为 2/2，全部正常文本 token ≥4.5:1，见第 12 节） |
| `PermissionStateTest` | **5/5**：8 种 `permissionStateAfterResult` 组合 |
| `./gradlew testDebugUnitTest` | **213 项全通过**（初次提交；修复轮为 211，见 12.3），0 failure / 0 error / 0 skipped |
| `lintDebug` | **0 error**；`ModifierParameter` 新增 0 条；既有 `ObsoleteSdkInt`/`UseKtx` 等 warning 不变 |
| `assembleDebug` | 通过 |
| `python3 tools/typecheck.py` | exit 0，编译 91 个 Kotlin 文件 |
| `bash tools/jvm_tests.sh` | **OK (192 tests)**，含 `PermissionStateTest` |

### 11.3 模拟器上的语义树与尺寸核对

没有安装 TalkBack APK（`pm list packages` 无 `com.google.android.marvin.talkback`），因此本轮用
`adb shell uiautomator dump` 读取实际无障碍树，配合 Compose accessibility checks 验证；**真实 TalkBack
朗读仍需真机**。实测（密度 2.625，48dp=126px）：

- 拍摄页顶栏：Manual 48×48、Flash 48×48、设备能力 48×48、设置 48×48、相册 48×48；
  `content-desc` 分别为 `Manual controls`、`Flash`、`Device capability report`、`Settings`、`Gallery`。
- 快门 `Shutter` 68×68；底部相册 48×48；RAW `Capture RAW` 48×48。
- 版式分段：`Corner`/`Stacked`/`Blend` 48×48（`Side by side` 93×48）；主次切换
  `Swap main frame · Back` 48×48，class=`android.widget.Button`。
- 风格项：`Natural` 48.8×52.6，其余项高度 52.6；仅部分滚出屏幕的项被裁切，属 LazyRow 正常行为。
- 权限页：主按钮 52dp 高；`permission_note` 在 412dp 宽度下换成两行（`maxLines=Int.MAX_VALUE`），
  不再被 Mono 单行裁切。

已知且不在本任务范围：

1. 拍摄页顶栏仍被系统状态栏覆盖（点击 y≈95px 被系统拦截）——目标 SDK 36 的 edge-to-edge inset
   已在 Task 3 修复，见第 13 节。
2. 320dp 窄屏下的顶栏已在修复轮改为两行布局；360/412dp 由 `CaptureTopBarLayoutTest` 断言
   信息不裁剪、五枚控件均 ≥48dp。320dp + fontScale 1.3 的截图与布局断言已在 Task 3 补齐，见第 13 节。
3. `feature:capabilities` 的「重新探测」文字按钮不在本任务文件清单内，仍是裸 `clickable`；
   已在 Task 3 补 48dp 命中区、Button role 与本地化描述，见第 13 节。

---

## 12. Task 2 修复轮 1（2026-12-01）

### 12.1 RED

| 用例 | 回退方式 | 结果 |
|---|---|---|
| `ContrastTokenTest` | 把 `InkQuiet` 的期望提高到 4.5:1（未改 token） | 失败：`InkQuiet on Void is 3.66:1, expected >= 4.5:1` |
| `CaptureTopBarLayoutTest` | 用修复前的单行顶栏实现运行新的 360/412dp 用例 | `tests=4 failures=4`：`capture_mode_label` / `capture_resolution_label` 不存在，旧布局无法证明信息完整 |
| `DetailLocalePresetNameTest` | 把 `DetailStyleStrip` 临时改回 `chinese = true` | `tests=2 failures=1`：英文环境找不到 `Natural` |

随后恢复实现并跑最终门控。

### 12.2 修复内容

1. **正文对比度**：`InkQuiet` 从 `#666666` 提到 `#7B7B7B`（Void/Well/Elevated 均 ≥4.5:1）；
   ToggleRow 描述、设置 LUT 导入说明、相册空态正文、详情“缺少原图”提示、手动参数 unsupported/hint
   改为 `InkSecondary`。相册占位符从 `InkMuted` 改为 `InkQuiet`，`InkMuted` 只保留给未激活快门填充。
   `ContrastTokenTest` 现在对 Ink/InkSoft/InkSupport/InkSubtle/InkSecondary/InkQuiet 全部断言 4.5:1，
   并删除无依据的 InkMuted 文本下限。
2. **顶栏两行布局**：第一行模式+分辨率占满宽度；第二行 Manual/Flash/能力/设置/相册五枚 48dp 控件
   `SpaceBetween` 排布。新增 `CaptureTopBarLayoutTest`：360dp 与 412dp 下分别验证 Sequential/Concurrent
   两种最长文案未被裁剪，五枚控件 ≥48dp 且右边界不超出容器。
3. **遍历断言**：删除几何 bounds 比较，改为 `onAllNodes(hasClickAction()).fetchSemanticsNodes()`
   断言语义树顺序 `Back → Grid → Photo → Video`。
4. **禁用状态**：`CircleButton` 增加 `enabled`，闪光灯与 RAW 的实际按钮语义节点直接为 disabled；
   `SegmentedRow` / `StyleStrip` 增加 `enabled`，禁用落在每个可选项上。
5. **语义去重**：ToggleRow 依赖 `toggleable` 的原生开关状态；Segmented/Style 依赖
   `selectable` 的原生 selected；移除重复的 `role`/`stateDescription`。`StyleStrip` 增加 `selectableGroup()`。
6. **相册 locale**：抽出 `DetailStyleStrip`，新增 `DetailLocalePresetNameTest` 覆盖英文/中文。
7. **进程死亡边界**：`requestCameraPermission` 不再在弹窗未回答前持久化“已请求”标记；只有 launcher
   返回结果后才置位。重建时未回答的首次请求回到 `EXPLAIN`。
8. **滑杆**：`AccessibilitySemanticsTest` 新增 `ProgressBarRangeInfo` / `SetProgress` / 48dp 高度断言。

### 12.3 GREEN（最终门控）

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ANDROID_SERIAL=emulator-5556 ./gradlew \
  :app:connectedDebugAndroidTest :feature:capture:connectedDebugAndroidTest \
  :feature:gallery:connectedDebugAndroidTest \
  :core:ui:testDebugUnitTest --tests '*ContrastTokenTest' testDebugUnitTest \
  lintDebug assembleDebug
python3 tools/typecheck.py
bash tools/jvm_tests.sh
git diff --check
```

| 项 | 结果 |
|---|---|
| `:app:connectedDebugAndroidTest` | **24/24**：AccessibilitySemantics 9、PermissionFlow 4、RecordingLifecycle 10、Smoke 1 |
| `:feature:capture:connectedDebugAndroidTest` | **6/6**：LocalePresetName 2、CaptureTopBarLayout 4 |
| `:feature:gallery:connectedDebugAndroidTest` | **2/2**：DetailLocalePresetName 英文/中文 |
| `ContrastTokenTest` | **2/2**：所有正常文本 token（含 InkQuiet）在三个画布上 ≥4.5:1；Ice/Amber ≥4.5:1 |
| `PermissionStateTest` | 5/5 |
| 根 `testDebugUnitTest` | 全通过（0 failure / 0 error / 0 skipped） |
| `lintDebug` / `assembleDebug` | 0 error / 通过 |
| `typecheck.py` / `jvm_tests.sh` / `git diff --check` | exit 0 / OK / 干净 |

### 12.4 仍保留的风险

- 拍摄页顶栏在 Task 3 已移入 `safeDrawing`，不再被状态栏覆盖（见第 13 节）。
- `InkQuiet` 的提亮会略微改变分组标签/元信息的视觉层级；这是满足 4.5:1 的必要代价。
- `feature:capabilities` 的“重新探测”文字按钮已在 Task 3 补齐 48dp 与 role（见第 13 节）。
- TalkBack 真实朗读仍需要装了 TalkBack 的真机；模拟器只验证语义树、角色/状态与命中尺寸。

---

## 13. 安全区域、窄屏与字体缩放（UI Task 3，2026-12-01）

### 13.1 环境与截图测试配置

- API 34 模拟器 `emulator-5556`（AVD `PixoTapTest`，1080×2400，128px 状态栏、63px 手势导航栏，2.625×）。
- JDK 17（`JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64`），AGP 9.5.3，Gradle 9.9.3。
- Compose 截图测试采用 **AGP 9.5 test suites**，引擎 `com.android.tools.screenshot` **0.0.1-alpha16**；
  `gradle.properties` 同时打开：

  ```properties
  android.experimental.enableScreenshotTest=true
  android.experimental.testSuiteSupport=true
  ```

- 三个 feature 模块各自声明 `testOptions.screenshotTests.create("screenshotTest")`，
  `targetVariants.add("debug")`。任务名由 `./gradlew tasks --all` 发现并记录如下；suite 本身只按 DSL
  配置，不依赖这些名字选择测试目标。唯一的任务名依赖是下文 R.jar 规避对
  `processDebugScreenshotTestResources` 的排序，属于已知工具缺陷的临时补丁：
  - `:feature:capture:updateDebugScreenshotTestDefaultTestSuite` / `:feature:capture:testDebugScreenshotTestDefaultTestSuite`
  - `:feature:gallery:updateDebugScreenshotTestDefaultTestSuite` / `:feature:gallery:testDebugScreenshotTestDefaultTestSuite`
  - `:feature:settings:updateDebugScreenshotTestDefaultTestSuite` / `:feature:settings:testDebugScreenshotTestDefaultTestSuite`
- 参考图目录：`feature/*/src/screenshotTestDefaultDebug/reference/<包名>/<测试类>/`。
- **已知工具缺陷与规避**：AGP 9.5.3 的 screenshot suite 不把截图变体的 linked `R.jar` 放进
  layoutlib 运行时，`ComposeViewAdapter` 会因 `androidx.customview.poolingcontainer.R$id` /
  `androidx.lifecycle.runtime.R$id` 缺失而无法初始化。三个模块的 suite 因此以 `runtimeOnly`
  加入 `intermediates/compile_and_runtime_r_class_jar/debugScreenshotTest/processDebugScreenshotTestResources/R.jar`，
  并让 screenshot test task `dependsOn("processDebugScreenshotTestResources")`，保证干净构建时先生成该文件。
  这是构建期规避，不进入 APK；AGP 修复后可删除。

### 13.2 RED

| 用例 | 回退方式 | 结果 |
|---|---|---|
| `WindowInsetsTest` | 在加入 `enableEdgeToEdge` + `safeDrawing` 前运行 | 失败：`capture top bar starts at 115.0px, status bar is 128px` |
| `CaptureTopBarLayoutTest` | 把状态提示恢复为 `maxLines=1`、`SegmentedRow` 恢复为单行 `Row` | `tests=9 failures=6`：`capture_hint` 在 320/360dp（1.0 与 1.3）均 `overflowHeight=true`；`Blend` 不可见；版式标签实际宽度 24dp < 48dp |
| 三个 screenshot suite | 先生成参考图前运行 validate 任务 | `ScreenshotImageNotFoundException: Reference image file does not exist (.../reference/...png)` |

### 13.3 GREEN

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ANDROID_SERIAL=emulator-5556 ./gradlew \
  :feature:capture:testDebugScreenshotTestDefaultTestSuite \
  :feature:gallery:testDebugScreenshotTestDefaultTestSuite \
  :feature:settings:testDebugScreenshotTestDefaultTestSuite \
  :app:connectedDebugAndroidTest \
  :feature:capture:connectedDebugAndroidTest \
  :feature:gallery:connectedDebugAndroidTest \
  :feature:settings:connectedDebugAndroidTest \
  testDebugUnitTest lintDebug assembleDebug
```

| 项 | 结果 |
|---|---|
| screenshot suite（capture/gallery/settings） | 各 **6/6**：320/360/412dp × fontScale 1.0/1.3 × zh/en 的 6 种对角组合（见 13.4） |
| `:app:connectedDebugAndroidTest` | **26/26**（含 `WindowInsetsTest` 2：拍摄页与设置页各 1） |
| `:feature:capture:connectedDebugAndroidTest` | **11/11**（`CaptureTopBarLayoutTest` 9、`LocalePresetNameTest` 2） |
| `:feature:gallery:connectedDebugAndroidTest` | **3/3**（新增 `GalleryGridLayoutTest`） |
| `:feature:settings:connectedDebugAndroidTest` | **2/2**（`SettingsNarrowLayoutTest`：滚动 + 长 LUT 状态） |
| `:feature:capabilities:connectedDebugAndroidTest` | **1/1**（`CapabilityNarrowTextTest` 长格式原因） |
| 根 `testDebugUnitTest` / `lintDebug` / `assembleDebug` | 211/211 / 0 error、11 warnings + 1 hint / 通过 |
| `python3 tools/typecheck.py` / `bash tools/jvm_tests.sh` | exit 0 / `OK (192 tests)` |

### 13.4 截图结论（本机 layoutlib，非真机）

每个页面只生成 6 种组合，不是 3×2×2 全交叉：

| # | 宽度 | fontScale | locale |
|---|---|---|---|
| 1 | 320dp | 1.0 | zh |
| 2 | 320dp | 1.3 | en |
| 3 | 360dp | 1.0 | en |
| 4 | 360dp | 1.3 | zh |
| 5 | 412dp | 1.0 | zh |
| 6 | 412dp | 1.3 | en |

最坏情况由 320dp/1.3（en，最长英文文案）与 360dp/1.3（zh）承担；412dp 只做常规宽度回归。
未覆盖「320dp + 1.3 + zh」「412dp + 1.3 + zh/en」等其余组合，不能据此声称全交叉通过。

- 拍摄页：320dp + fontScale 1.3（en）顶栏模式与分辨率完整显示；四个版式选项自动换到第二行，
  `Side by side` 不再被裁掉；主次切换单独占一行并右对齐；底栏、风格条、快门仍在 320dp 宽度内。
- 相册：320dp + fontScale 1.3 仍为 **3 列**，前三格同行，第四格换行（`GalleryGridLayoutTest` 同时断言）。
- 设置页：320dp + fontScale 1.3 内容纵向滚动，开关行 ≥48dp；`SettingsNarrowLayoutTest` 滚动到底部
  的 `settings_about` 并断言其文本无裁剪；长 LUT 导入状态同样换行。
- 能力页：`CapabilityNarrowTextTest` 用真实长原因 `QUERY_VERSION_UNAVAILABLE` 在 320dp/1.3 断言
  格式原因的 `TextLayoutResult` 无高度溢出、无省略号、行宽不超过约束。
- 参考图以黑色画布、中文/英文字符串与真实 `Qz` 令牌渲染；它们是本机视觉证据，不替代真机字体与
  TalkBack 走查。

### 13.5 模拟器实际界面核对

把 Debug APK 安装到 `emulator-5556`，授予相机/麦克风后启动拍摄页，`uiautomator dump` 与
`dumpsys window` 实测（屏幕 1080×2400；状态栏 0–128px；导航栏 2337–2400px）：

| 元素 | 实测 bounds |
|---|---|
| 模式文字 | `[72,146][579,187]`，在状态栏 128px 之下 |
| Manual / Flash / 能力 / 设置 / 相册 | `[45,243][171,369]` 等，均为 126×126px（48dp） |
| 快门 | `[451,2100][630,2279]`，底边在导航栏 2337px 之上 |
| 版式选项 | `Corner [45,1767][171,1893]`、`Side by side [430,1767][674,1893]`，均 ≥48dp |

系统栏为透明样式，页面背景仍是纯黑 `Qz.Void`；预览内容、状态提示与底栏全部落在安全区域内。

### 13.6 Fix round 1（2026-12-01）

| 用例 | 回退方式 | RED 结果 |
|---|---|---|
| `SettingsNarrowLayoutTest.longLutImportMessageWrapsAt320DpFontScale1_3` | 去掉 `settings_lut_message` 的 `maxLines=Int.MAX_VALUE` | `settings_lut_message is clipped (lines=1, widestLine=704.3999, maxWidth=724, ellipsized=false, overflowHeight=true)` |
| `CapabilityNarrowTextTest.longFormatReasonWrapsAt320DpFontScale1_3` | 去掉格式原因的 `maxLines=Int.MAX_VALUE` | `capability_format_reason_RAW is clipped (lines=1, widestLine=610.48004, maxWidth=619, ellipsized=false, overflowHeight=true)` |

修复后：

- 设置页 LUT 导入状态 `Mono` 允许无限行，并新增 `settings_lut_message` 标签与 320dp/1.3 长文件名断言。
- 能力页 `FormatRow` 改为 `internal` 可测组件；格式原因 `Mono` 允许换行并带
  `capability_format_reason_<FORMAT>` 标签。`feature:capabilities` 增加仪器测试依赖与 runner。
- `WindowInsetsTest` 新增 `settingsRouteStaysInsideSafeDrawing`：从拍摄页点设置，等待
  `settings_scroll`，断言其 top 不高于状态栏、bottom 不越过导航栏。当前 app 仪器测试 26/26。
- 拍摄页与详情页的版式选择改为「标签行 + 独立的主次切换行」；320dp/1.3 下两者不再争抢同一行。
- 删除生产 `CaptureContent(host: PreviewHost?)` 的 null 分支：生产签名恢复为非空 `PreviewHost`；
  截图预览改走 `internal CaptureContentFrame(previewContent = …)`，测试占位不再污染生产入口。
- 截图参考图仅重新生成受版式行影响的 6 张 capture 图，并逐张 eyeball；gallery/settings 参考图未变。
- 文档中的「320/360/412 × 1.0/1.3 × zh/en」已改为实际 6 种对角组合，并注明未覆盖的交叉项。
- `lintDebug` 为 **0 error / 11 warnings + 1 hint**；hint 是 `AutoboxingStateCreation`，warning 中含预期的 `GradleDependency`：
  `screenshot-validation-api` 0.0.1-alpha16 有 alpha17 可用。其余 11 条为既有 warning
  （AutoboxingStateCreation、DiscouragedApi、EmptySuperCall、LockedOrientationActivity、
  ModifierParameter、NewerVersionAvailable、ObsoleteSdkInt、OldTargetApi、StaticFieldLeak、UseKtx ×2）。
- 任务名说明修正：suite 只按 DSL 创建；文档列出的 task 名来自 `tasks --all` 的实际发现结果，
  唯一硬编码的任务依赖是 R.jar 规避的 `processDebugScreenshotTestResources` 排序。

---

## 14. 拍摄交互与状态反馈（UI Task 4，2026-12-01）

> **历史记录**：本节保留 2026-12-01 改动前的 RED/GREEN 与限制说明，其中“录像分屏不支持、选择时拒绝开录”等结论已失效。当前实现与验收口径以[第 5 节录制清单](#6-录制m6)、[第 9.3 节](#93-真机门控未执行不能由模拟器结果替代)和[第 20 节](#20-当前验证状态)为准。

### 14.1 环境与范围

- API 34 模拟器 `emulator-5556`（AVD `PixoTapTest`，1080×2400，2.625×），JDK 17，AGP 9.5.3，Gradle 9.9.3。
- 覆盖：快门 pending、顺序阶段禁用、缩略图 generation、录制/忙碌门控、错误恢复动作、
  四种拍照版式预览、视频手势与版式提交、不支持版式的明确文案、录制状态统一文案。
- 新增 `feature/capture/src/androidTest/.../CaptureInteractionTest.kt` 8 项，仍由
  `:feature:capture:connectedDebugAndroidTest` 运行，不依赖 `app` 的测试任务。

### 14.2 RED

| 阶段 | 用例/动作 | 结果 |
|---|---|---|
| 初始化 RED | 先写 `CaptureInteractionTest` 并运行 `:feature:capture:connectedDebugAndroidTest` | `compileDebugAndroidTestKotlin` 报 `Unresolved reference 'beginPhotoShutter' / 'applyThumbnailUpdate' / 'ThumbnailUpdate' / 'withCommittedLayout'`、`recordingSaved` 参数不存在（编译失败） |
| 行为 RED 1 | `beginPhotoShutter()` 不写 `shutterPending` | `repeatedShutterTapsSubmitOnlyOnce`：`Failed to assert the following: (is not enabled)` |
| 行为 RED 2 | `applyThumbnailUpdate` 忽略 generation | `staleThumbnailTaskKeepsNewSelection`：`expected:<[new-selection]> but was:<[old]>` |
| 行为 RED 3 | `videoLayoutSupported` 恒为 true | `videoGestureAndSupportedLayoutCommitCompositionOnce`：`unsupported layout must not be committed expected:<2> but was:<3>` |

行为 RED 的三处临时回退在最终门控前已恢复，最终提交只包含预期实现。

### 14.3 GREEN（最终门控）

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ANDROID_SERIAL=emulator-5556 ./gradlew \
  :feature:capture:testDebugScreenshotTestDefaultTestSuite \
  :feature:gallery:testDebugScreenshotTestDefaultTestSuite \
  :feature:settings:testDebugScreenshotTestDefaultTestSuite \
  :app:connectedDebugAndroidTest \
  :feature:capture:connectedDebugAndroidTest \
  :feature:gallery:connectedDebugAndroidTest \
  :feature:settings:connectedDebugAndroidTest \
  :feature:capabilities:connectedDebugAndroidTest \
  :core:ui:testDebugUnitTest testDebugUnitTest lintDebug assembleDebug
python3 tools/typecheck.py
bash tools/jvm_tests.sh
git diff --check
```

| 项 | 结果 |
|---|---|
| `:feature:capture:connectedDebugAndroidTest` | **19/19**（新增 `CaptureInteractionTest` 8、`CaptureTopBarLayoutTest` 9、`LocalePresetNameTest` 2） |
| `:app:connectedDebugAndroidTest` | **26/26** |
| `:feature:gallery` / `:feature:settings` / `:feature:capabilities` | **3/3 / 2/2 / 1/1** |
| 截图 suite（capture/gallery/settings） | 各 **6/6**，参考图未变 |
| 根 `testDebugUnitTest` | **211/211**，0 failure / 0 error / 0 skipped |
| `lintDebug` | **0 errors / 11 warnings + 1 hint**（hint 为 `AutoboxingStateCreation`；warning 为既有 OldTargetApi、GradleDependency、LockedOrientationActivity、NewerVersionAvailable、DiscouragedApi、UseKtx ×2、StaticFieldLeak、EmptySuperCall、ModifierParameter、ObsoleteSdkInt） |
| `assembleDebug` | 通过 |
| `python3 tools/typecheck.py` | exit 0，编译 92 个 Kotlin 文件 |
| `bash tools/jvm_tests.sh` | `OK (192 tests)` |
| `git diff --check` | clean |

### 14.4 模拟器界面核对

安装 `app-debug.apk` 到 `emulator-5556` 并授予相机/麦克风/通知权限后，`uiautomator dump` 读到：

- 拍摄页正常渲染，模式行、五个顶栏控件、四个版式选项、照片/视频模式与快门均在安全区域内；
- 点按 `Video` 后再点 `Stacked`，界面显示
  `Composited video supports corner and blend only; use stacked or side-by-side in photo mode.`
  （中文环境为对应中文文案），且版式没有被悄悄按小窗提交；
- 该模拟器没有可用相机（`No camera available`），因此无法在模拟器上验证双摄四种版式的实时画面、
  真实录像或 CompositionSettings 与 MP4 的一致性；这些仍属真机门控。

### 14.5 仍未由本批次证明的部分

- 视频只有单条合成输出；**上下/左右分屏在 CameraX 合成模式里无法真实表达**，本任务选择明确文案而不是
  伪造分屏。真机若需要分屏录像，必须在 `core:camera` 用非等比 scale/offset 另行实现并重新验证。
- 模拟器没有前后并发相机，四种拍照版式的双路真实画面只由 Compose 仪器测试验证了挂载与排布，
  未做真机像素级比对。
- 缩略图 generation 由纯状态函数测试覆盖；真实 PreviewView 位图返回顺序与主线程重排仍需真机目测。
- 手势提交只证明调用 `CompositionSettingsRecorder` 一次；CameraX 端 `setCompositionSettings` 的
  实际画面变化与录像 content 一致性仍需第 9.3 节真机门控。

### 14.6 Fix round 1（2026-12-01）

#### 修复内容

1. **录像失败提示可关闭、可重试**
   - `CaptureViewModel` 在 `RecordingState` 进入 `FAILED` 时写入类型化的
     `CaptureError(RECORDING_FAILED / RECORDING_START_FAILED, recordingFailure)`；raw 错误文本只留日志，
     界面在 `core:ui` 资源里按 kind 与错误码本地化（final-review 修正了这一处早期实现）。
   - `StatusLine` 不再从 `recording.phase` 重新派生失败文案；Dismiss 走 `clearError()` 后提示真正消失，
     Retry 仍有入口并清除提示、重开预览。Dismiss 增加 `capture_error_dismiss` 标签。
2. **真实 ViewModel JVM 测试**
   - 新增 `feature/capture/src/test/.../CaptureViewModelTest.kt`，用 MockK mock 端口、fake
     `CompositionSettingsRecorder`、`Dispatchers.setMain(UnconfinedTestDispatcher())` 构造真实
     `CaptureViewModel`，不再在测试 lambda 里重写决策。
   - 覆盖：双击快门只调用一次 `captureBoth`；视频 `setLayout` 只提交一次；不支持版式 0 次提交；
     不支持版式拒绝开录；`SAVED` 投影 `recordingSaved`；`FAILED` 兜底文案、Dismiss、Retry。
   - `feature/capture` 新增 `testImplementation(libs.mockk)` 与 `kotlinx-coroutines-test`；
     `mockk` 版本 `1.14.12`（lint 无过期依赖告警）。
3. **不支持版式拒绝开录**
   - `videoLayoutSupported()` 仍只允许 `CORNER_PIP` / `FULL_BLEND`。
   - `shutterEnabled` 在视频模式要求当前版式可合成；`toggleRecording()` 与
     `startRecordingInternal()` 都在提交 composition 前复查，不支持时只设置
     `LayoutNotice.VIDEO_UNSUPPORTED`，不调用 recorder、不启动 coordinator。
   - 测试断言 `coordinator.launch` 0 次、recorder 0 次，切回 `FULL_BLEND` 后快门恢复可用。
4. **缩略图取消/合并**
   - `refreshThumbnails()` 先 `thumbnailJob?.cancel()` 再启动新任务，保留 generation 检查；
     滑杆高频刷新不再无界排队。
5. **顺序拍摄 pending 兜底**
   - `completeSequentialCapture()` 在主图缺失时同步清 `shutterPending` 并回到 `IDLE`，
     不会永久卡在 pending；`shutter()` 删除了不可达的 `AWAITING_FLIP` 分支。
6. **版式提示去重**
   - 删除 `StatusLine` 里由 `videoMode + layout.preset` 再派生一次的 notice；只读
     `state.layoutNotice`。Dismiss/切到支持版式都会真正清除，切回视频时重新设置。
   - `capture_recording_failed` 现在由 ViewModel 兜底使用，不再是被 UI 孤立引用的死资源。
7. **文件归属与工具**
   - `CameraCompositionSettingsRecorder` 移回 `CompositionSettingsRecorder.kt`。
   - `tools/jvm_tests.sh` 的纯 JVM 过滤新增 `CameraController`，跳过这个 Android-bound 转发文件；
     纯 JVM 套件仍为 192 项。

#### Fix-round RED

| 类别 | 临时回退 | 结果 |
|---|---|---|
| 失败提示 | VM 不写兜底 error + StatusLine 重新按 FAILED 派生 | unit 6/6 失败；`recordingFailureCanBeDismissed` 报 `Failed: assertDoesNotExist` |
| 双击快门 | `beginPhotoShutter()` 不写 pending | `repeatedShutterTapsSubmitOnlyOnce`: `Failed to assert ... (is not enabled)`；VM `doubleShutterSubmitsOneCapture` 失败 |
| 版式提交 | `commitLayout()` 不调用 recorder | `videoLayoutCommitRecordsExactlyOnce`: `expected:<1> but was:<0>`；`videoGesture...`: `expected:<1> but was:<0>` |
| 不支持版式 | `videoLayoutSupported()` 恒 true | VM 与 UI 的 unsupported 用例失败：`expected:<CORNER_PIP> but was:<TOP_BOTTOM>`、`expected:<2> but was:<3>`、shutter `is not enabled` 失败 |
| SAVED 投影 | observer 不置 `recordingSaved` | `recordingSavedAndFailedProjectIntoState` 失败 |

恢复所有临时回退后，同一批测试 GREEN。

#### Fix-round GREEN

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ANDROID_SERIAL=emulator-5556 ./gradlew \
  :feature:capture:testDebugScreenshotTestDefaultTestSuite \
  :feature:gallery:testDebugScreenshotTestDefaultTestSuite \
  :feature:settings:testDebugScreenshotTestDefaultTestSuite \
  :app:connectedDebugAndroidTest \
  :feature:capture:connectedDebugAndroidTest \
  :feature:gallery:connectedDebugAndroidTest \
  :feature:settings:connectedDebugAndroidTest \
  :feature:capabilities:connectedDebugAndroidTest \
  :core:ui:testDebugUnitTest testDebugUnitTest lintDebug assembleDebug
python3 tools/typecheck.py
bash tools/jvm_tests.sh
git diff --check
```

| 项 | 结果 |
|---|---|
| `:feature:capture:testDebugUnitTest` | **6/6**（`CaptureViewModelTest`） |
| `:feature:capture:connectedDebugAndroidTest` | **21/21**（`CaptureInteractionTest` 10） |
| 根 `testDebugUnitTest` | **217/217**，0 failure / 0 error / 0 skipped |
| `:app:connectedDebugAndroidTest` | **26/26** |
| gallery / settings / capabilities connected | **3/3 / 2/2 / 1/1** |
| 截图 suite（capture/gallery/settings） | 各 **6/6** |
| `lintDebug` | **0 errors / 11 warnings + 1 hint**（hint 为 `AutoboxingStateCreation`；warning 与修复前同一组既有规则） |
| `assembleDebug` | 通过 |
| `python3 tools/typecheck.py` | exit 0，92 个 Kotlin 文件 |
| `bash tools/jvm_tests.sh` | `OK (192 tests)` |
| `git diff --check` | clean |

#### 仍保留的风险

- 视频分屏在选择层仍被拒绝，且进入视频时若沿用拍照的分屏版式，快门会禁用并提示；预览仍由 CameraX
  合成为小窗，用户必须先切到小窗/叠化才能开录。这是“拒绝开录”策略，不是把分屏录成小窗。
- MockK 只用于 `feature:capture` 的 JVM 测试；真实 CameraX 行为仍由真机门控覆盖。
- 缩略图取消逻辑没有独立的并发时序测试；generation 语义有测试，取消由实现保证。

### 14.7 Fix round 2（2026-12-01）

#### 修复内容

1. **单摄视频不再被合成版式阻塞**
   - 新增 `CaptureUiState.composedVideo = videoMode && dualVideoAllowed` 与
     `videoLayoutReady = !composedVideo || videoLayoutSupported(preset)`。
   - `shutterEnabled`、`toggleRecording()`、`startRecordingInternal()`、`setVideoMode()` 与
     `withCommittedLayout()/commitLayout()` 全部只在 `composedVideo` 时要求小窗/叠化。
   - 单后置视频（`concurrentPair=null` 或关闭双摄）没有 `pair`，`openVideo` 不绑定 composition：
     分屏可以保留、快门可用、不设置 `VIDEO_UNSUPPORTED`、不提交 composition recorder。
   - `startRecordingInternal()` 只在 `dualVideoAllowed` 时提交 recorder，单摄录像直接启动 coordinator。
   - `feature:capture` 的 `testOptions.unitTests.isReturnDefaultValues` 打开，避免 VM JVM 测试里的
     `ContextCompat.checkSelfPermission` 触发未 mock 的 Android 方法。
2. **Dismiss 不再清除版式说明**
   - `clearDegradeNote()` 只清 `degradeNote`/`hdrNote`，不再清 `layoutNotice`；
     修复 round 1 删除派生提示后可能出现的「快门禁用但无原因」。
3. **JVM 工具精确排除**
   - `CameraCompositionSettingsRecorder.kt` 独立成文件；纯 `CompositionSettingsRecorder.kt`
     （interface + `videoLayoutSupported`）继续被 `tools/jvm_tests.sh` 编译。
   - 脚本用 `grep --exclude='CameraCompositionSettingsRecorder.kt'` 只排除该 Android-bound 文件，
     移除了会静默跳过未来纯文件的 `CameraController` 宽匹配。
4. **防御分支保留**
   - `toggleRecording()` / `startRecordingInternal()` 的不支持版式分支仍然保留。它们可达
     （双摄合成视频从拍照分屏进入视频，或授权期间版式变化），保留为双保险，不删除。

#### Fix-round RED

| 临时回退 | 结果 |
|---|---|
| `composedVideo = videoMode`（把单摄也当成有 composition） | unit 8/8 中 2 失败：`singleCameraVideoAllowsSplitAndStartsRecording` 失败；`dismissingDegradeNoteKeepsLayoutNotice` 失败（`expected:<VIDEO_UNSUPPORTED> but was:<null>`）；connected `singleCameraVideoSplitKeepsShutterEnabledAndNoNotice`：`Failed to assert ... (is enabled)` |

恢复后同一批测试 GREEN。

#### Fix-round GREEN

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ANDROID_SERIAL=emulator-5556 ./gradlew \
  :feature:capture:testDebugScreenshotTestDefaultTestSuite \
  :feature:gallery:testDebugScreenshotTestDefaultTestSuite \
  :feature:settings:testDebugScreenshotTestDefaultTestSuite \
  :app:connectedDebugAndroidTest \
  :feature:capture:connectedDebugAndroidTest \
  :feature:gallery:connectedDebugAndroidTest \
  :feature:settings:connectedDebugAndroidTest \
  :feature:capabilities:connectedDebugAndroidTest \
  :core:ui:testDebugUnitTest testDebugUnitTest lintDebug assembleDebug
python3 tools/typecheck.py
bash tools/jvm_tests.sh
git diff --check
```

| 项 | 结果 |
|---|---|
| `:feature:capture:testDebugUnitTest` | **8/8**（新增单摄分屏录像 + dismiss 保留 notice） |
| `:feature:capture:connectedDebugAndroidTest` | **22/22**（新增单摄分屏 UI 用例） |
| 根 `testDebugUnitTest` | **219/219**，0 failure / 0 error / 0 skipped |
| `:app:connectedDebugAndroidTest` | **26/26** |
| gallery / settings / capabilities connected | **3/3 / 2/2 / 1/1** |
| 截图 suite（capture/gallery/settings） | 各 **6/6** |
| `lintDebug` | **0 errors / 11 warnings + 1 hint**（hint 为 `AutoboxingStateCreation`；warning 为既有规则组，无新增） |
| `assembleDebug` | 通过 |
| `python3 tools/typecheck.py` | exit 0，93 个 Kotlin 文件 |
| `bash tools/jvm_tests.sh` | `OK (192 tests)` |
| `git diff --check` | clean |

#### 仍保留的风险

- 单摄视频的分屏只影响照片版式与界面选择，不会进入 MP4；这是 CameraX 没有 composition 的客观结果。
- 双摄合成视频的分屏仍被拒绝（快门禁用 + 说明），真机 MP4/PiP identity 仍按第 9.3 节验收。

## 15. 相册与设置安全交互（UI Task 5，2026-12-01）

### 15.1 环境与范围

- API 34 模拟器（AVD `PixoTapTest`，`ro.build.version.sdk=34`），OpenJDK 17。
- 新增/调整：相册列表与详情删除确认、LUT 移除确认、只读详情整块编辑区禁用、
  相册返回刷新、加载失败重试、可见项缩略图窗口加载、相册/设置的格式说明。
- 文件：`feature/gallery/.../GalleryScreen.kt`、`DetailScreen.kt`、
  `feature/settings/.../SettingsScreen.kt`、`LutViewModel.kt`、
  `core/ui/.../Controls.kt`（`SliderRow`/`HairlineSlider` 增加 `enabled`）、
  双语 `strings.xml`、`app/.../UltraCamNavHost.kt`，以及新增
  `feature/gallery/src/androidTest/.../GallerySafetyTest.kt` 与
  `app/src/androidTest/.../GallerySettingsFlowTest.kt`。

### 15.2 行为

1. 详情删除与设置 LUT 移除都先弹确认；取消只关闭对话框，不调用删除回调。
2. 没有原图的详情把风格条、强度、版式、主画面切换、另存为统一禁用；分享/删除仍可用。
3. `GalleryViewModel.onResume()` 在导航返回时刷新；`GalleryScreen` 用共享的
   `SkipFirstResumeEffect` 跳过首次 ON_RESUME，避免与构造时的首轮加载重复。
4. 相册读取失败显示错误与「重试」；详情载入/渲染/删除失败同样给重试入口。
5. `ThumbnailSource.visibleKeys()` 只返回 LazyGrid 实际可见区间加预取窗口；
   ViewModel 取消离开窗口的 job、只允许当前窗口写回，并复用已完成缓存。
6. 相册与设置都说明 RAW/视频位于系统相册的 `DCIM/UltraCam`，HEIF/HDR 依赖设备能力；
   中英文资源同步。设置页 About 文案从低对比 `InkQuiet` 提升到 `InkSecondary`。

### 15.3 RED

首次运行 `:feature:gallery:connectedDebugAndroidTest` / `:app:connectedDebugAndroidTest`
在编译期失败：`Unresolved reference 'DetailContent'`、`GalleryDataSource`、`ThumbnailSource`、
`WindowThumbnailSource`、`onVisibleRange`、`settings_formats_note`、`gallery_system_note`
以及 `GalleryViewModel` 构造参数。

行为回退证据：

| 临时回退 | 失败用例 | 观察 |
|---|---|---|
| 删除按钮直接调用 `onDelete` | `deleteRequiresConfirmationAndCancelKeepsPhoto` | `assertExists` 找不到 `detail_delete_dialog` |
| `canEdit = true`（忽略 `canReEdit`） | `readOnlyDetailDisablesEveryEditControl` | `detail_style_strip` 的 `is not enabled` 断言失败 |
| `GalleryViewModel.onResume()` 不调用 `refresh()` | `galleryRefreshesWhenResumedAfterDetail` | 5 秒内条目读取次数不增加 |
| `visibleKeys()` 返回全部条目 | `visibleWindowLoadsOnlyVisibleThumbnailsAndCancelsLeavingJobs` | 离开窗口的 key 完成后仍写回缩略图，`assertFalse` 失败 |
| 错误态移除 `RetryAction` | `galleryLoadFailureOffersRetry` | 找不到 `gallery_retry` 节点 |

全部回退在最终门控前恢复，只提交最终状态。

### 15.4 GREEN（最终门控）

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ANDROID_SERIAL=emulator-5556 ./gradlew \
  :feature:capture:testDebugScreenshotTestDefaultTestSuite \
  :feature:gallery:testDebugScreenshotTestDefaultTestSuite \
  :feature:settings:testDebugScreenshotTestDefaultTestSuite \
  :app:connectedDebugAndroidTest \
  :feature:capture:connectedDebugAndroidTest \
  :feature:gallery:connectedDebugAndroidTest \
  :feature:settings:connectedDebugAndroidTest \
  :feature:capabilities:connectedDebugAndroidTest \
  :core:ui:testDebugUnitTest testDebugUnitTest lintDebug assembleDebug
python3 tools/typecheck.py
bash tools/jvm_tests.sh
git diff --check
```

| 项 | 结果 |
|---|---|
| `:app:connectedDebugAndroidTest` | **33/33**（新增 `GallerySettingsFlowTest` 7 项） |
| `:feature:gallery:connectedDebugAndroidTest` | **8/8**（新增 `GallerySafetyTest` 5 项） |
| `:feature:settings:connectedDebugAndroidTest` | **2/2** |
| `:feature:capture:connectedDebugAndroidTest` | **22/22** |
| `:feature:capabilities:connectedDebugAndroidTest` | **1/1** |
| 截图 suite（capture/gallery/settings） | 各 **6/6**（gallery 6 张与 settings 1 张基线随文案更新） |
| 根 `testDebugUnitTest` | **219/219**，0 failure / 0 error / 0 skipped |
| `lintDebug` | **0 errors / 11 warnings + 1 hint**（hint 为 `AutoboxingStateCreation`；warning 为既有规则组，无新增） |
| `assembleDebug` | 通过 |
| `python3 tools/typecheck.py` | exit 0，93 个 Kotlin 文件，183 个资源 |
| `bash tools/jvm_tests.sh` | `OK (192 tests)` |
| `git diff --check` | clean |

### 15.5 模拟器界面核对

- 在 API 34 模拟器安装 Debug APK，授予相机/麦克风权限后：
  - 设置页可见 `RAW (DNG) and videos are written to DCIM/UltraCam ... HEIF and HDR depend on ...`
    的完整说明，未被底部裁切。
  - 用一个仅含 index 的 LUT 条目打开设置页，点「Remove」出现
    `Remove this LUT?` 对话框、完整说明与 `Remove`/`Cancel` 两个动作；取消后条目仍在。
  - 相册空态可见 `RAW (DNG) and videos are saved to DCIM/UltraCam ...` 说明。
- 模拟器没有可用相机，无法生成真实成片；详情删除确认由无状态 Compose 测试
  （真实删除回调计数）与未改动的 `DetailViewModel.delete` 路径共同覆盖，真机相册删除仍需
  按第 5.5 节走查。

### 15.6 仍保留的风险

- 相册列表没有新增删除手势，删除仍只在详情页；这是本任务的有意边界。
- 缩略图取消/缓存由内存 `ThumbnailSource` 验证；真实 MediaStore `loadThumbnail` 的耗时与
  Bitmap 内存峰值仍需真机观测。
- `DetailViewModel.onResume()` 只刷新 captureId/sidecar/原图元数据：预览、风格选择与保存提示保持不变，
  文件未变化时不会重新渲染。媒体行短暂解析不到（`captureIdOf` 返回 null）时保留已加载的
  captureId/originals 与 `canReEdit`，不会误把当前详情切成只读；只有刷新成功解析到 captureId 时才
  按新元数据更新可编辑能力。

### 15.7 Fix round 1（2026-12-01）

修复 review 指出的问题：缩略图缓存无上限、详情失败态三种矛盾文案、返回详情清空预览、
缩略图异常未捕获、重试丢弃未保存风格、缩略图 job 晚赋值、首次失败后返回不刷新、
删除无 single-flight、LUT 导入错误硬编码中文，以及重复的跳过首次 resume 逻辑。

#### RED

| 临时回退 | 失败用例 | 观察 |
|---|---|---|
| 缓存上限改成 `Int.MAX_VALUE` | `thumbnailCacheIsBoundedAndEvictedKeysLeaveState` | 5 秒内等不到缓存/状态收缩到 24 |
| 错误态继续显示 `detail_missing`/只读说明 | `loadFailureOffersRetry` | `detail_missing` 仍存在，`assertDoesNotExist` 失败 |
| `onResume()` 改回 `load(uri)` | `onResumeKeepsVisiblePreviewAndDoesNotRerender` | 渲染调用 1→2，预览被重建 |
| `retry()` 改回总是 `load(uri)` | `retryRerendersCurrentStyleInsteadOfReloadingSidecar` | 强度被 sidecar 覆盖：`expected:<0.5> but was:<0.85>` |
| `onResume()` 不调用 `refresh()` | `galleryResumeRetriesAfterFailedInitialLoad` | 初始失败后返回不再请求，5 秒超时 |
| 去掉详情删除的 in-flight 守卫 | 详情删除用例 | 删除进行中重复确认会再次调用删除 |
| 缩略图任务不捕获 `load()` 异常 | `thumbnailLoadFailureDoesNotBreakOtherThumbnails` | `IllegalStateException: decode failed` 直接抛出 |

全部回退在最终门控前恢复。

#### GREEN

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ANDROID_SERIAL=emulator-5556 ./gradlew \
  :feature:capture:testDebugScreenshotTestDefaultTestSuite \
  :feature:gallery:testDebugScreenshotTestDefaultTestSuite \
  :feature:settings:testDebugScreenshotTestDefaultTestSuite \
  :app:connectedDebugAndroidTest \
  :feature:capture:connectedDebugAndroidTest \
  :feature:gallery:connectedDebugAndroidTest \
  :feature:settings:connectedDebugAndroidTest \
  :feature:capabilities:connectedDebugAndroidTest \
  :core:ui:testDebugUnitTest testDebugUnitTest lintDebug assembleDebug
python3 tools/typecheck.py
bash tools/jvm_tests.sh
git diff --check
```

| 项 | 结果 |
|---|---|
| `:app:connectedDebugAndroidTest` | **39/39**（新增 `GallerySettingsFlowTest` 4 项、`DetailViewModelResumeTest` 2 项） |
| `:feature:gallery:connectedDebugAndroidTest` | **9/9**（新增 deleting 禁用用例） |
| `:feature:settings:connectedDebugAndroidTest` | **2/2** |
| `:feature:capture:connectedDebugAndroidTest` | **22/22** |
| `:feature:capabilities:connectedDebugAndroidTest` | **1/1** |
| 截图 suite（capture/gallery/settings） | 各 **6/6** |
| 根 `testDebugUnitTest` | **219/219** |
| `lintDebug` | **0 errors / 11 warnings + 1 hint**（hint 为 `AutoboxingStateCreation`） |
| `assembleDebug` | 通过 |
| `python3 tools/typecheck.py` | exit 0，94 个 Kotlin 文件，185 个资源 |
| `bash tools/jvm_tests.sh` | `OK (192 tests)` |
| `git diff --check` | clean |

#### 修复内容

1. `thumbnailCache` 改为上限 24 的 access-order `LinkedHashMap`；淘汰项不再出现在
   `state.thumbnails`，可见 key 的访问会更新 LRU 顺序。
2. 详情预览区在错误态不再显示 `detail_missing`；只读说明只在无错误时出现；错误/重试独占。
3. `DetailViewModel.onResume()` 改为只刷新 captureId/sidecar/originals 元数据，不设置
   loading、不清空 preview/style/selection/shareUri。
4. 缩略图加载捕获非取消异常；单张失败只留占位。
5. `retry()` 按 `DetailErrorStage` 分流；渲染失败用当前 style/layout 重新渲染，保存失败重试保存，
   删除失败只清提示（不绕过确认），载入失败才重新 `load`。
6. 缩略图任务用 `CoroutineStart.LAZY` 先登记再启动，`finally` 只在仍是当前 job 时移除。
7. `GalleryViewModel` 用 `hasAttempted` 而不是 `hasLoaded` 决定返回刷新，首次失败后也会重试。
8. `DetailViewModel.delete` 加 single-flight；详情删除按钮和
   对话框确认在 `deleting` 时禁用。
9. `LutViewModel` 的导入/删除错误全部走本地化资源，删掉硬编码中文兜底。
10. 新增共享 `SkipFirstResumeEffect`，相册与详情共用同一套首次/返回生命周期规则。

#### 仍保留的风险

- 24 张 360px 缩略图约 10–15MB 常驻内存；这是有界缓存的上限，不是零成本。
- `onResume()` 的元数据刷新只更新能否再编辑与风格条目，不主动替换 sidecar 里的风格/版式；
  避免共享面板返回时覆盖正在编辑的画面。
- `DetailViewModelResumeTest` 使用真实 MediaStore + 真实最小 JPEG 验证状态保留，但仍在 API 34
  模拟器上运行；真机 MediaStore 删除与分享返回仍需按第 15.5 节走查。

### 15.8 Fix round 2（hygiene closure，2026-12-01）

关闭 8f5dcce 复审的非阻断项；不改变已批准的行为方向。

1. §15.6 的旧描述已改写：`DetailViewModel.onResume()` 只刷新元数据，保留预览/选择/保存提示，
   文件未变化时不重新渲染；解析不到 captureId 的瞬时失败保留既有原图与 `canReEdit`。
2. 删除 `GalleryViewModel.hasAttempted`。它在 `init { refresh() }` 里同步置真，守卫永远不会命中；
   现在 `onResume()` 总是调用 `refresh()`，首次由 `SkipFirstResumeEffect` 跳过，
   `galleryResumeRetriesAfterFailedInitialLoad` 继续通过。
3. DELETE 阶段的详情错误改为 `action_dismiss`（`detail_dismiss`）关闭提示，不再显示
   会误导的“Try again”；LOAD/RENDER/SAVE 仍走 `detail_retry`。
4. `refreshMetadata()` 仅在解析到非空 captureId 时覆盖 captureId/sidecar/originals 与
   `canReEdit`；瞬时解析失败保留已加载状态，后续删除不会丢私有原图。
5. `CubeFormatException` 的原始 message 不追加到本地化文案：解析器错误可能中英混杂且不可控，
   继续使用统一的 `settings_lut_parse_failed`，避免中文串进入英文界面。
6. LRU 上限 24 与 3 列 × 5 行（15）+ 预取 4 相比留 5 个余量；行数会随字号/insets 变化，
   而 `ThumbnailSource` 不暴露 prefetch，动态推导不划算，保留常量并在文档注明。
7. 另存为按钮的视觉/可点击状态改为 `canEdit && !saving && !deleting`，与 `saveAsNew()`
   的 early-return 一致。

#### RED

| 临时回退 | 失败用例 | 观察 |
|---|---|---|
| `saveEnabled` 去掉 `!deleting` | `deleteIsDisabledWhileDeleteIsInFlight` | `detail_save` 仍 enabled |
| 错误行始终显示 retry | `deleteFailureOffersDismissInsteadOfRetry` | 找不到 `detail_dismiss` |
| 元数据刷新无条件写 `canReEdit = refreshedOriginals != null` | `onResumeKeepsCaptureWhenMetadataLookupFails` | 媒体行消失后可编辑状态被清零 |

全部回退在最终门控前恢复。

#### GREEN

| 项 | 结果 |
|---|---|
| `:app:connectedDebugAndroidTest` | **40/40**（新增瞬时元数据失败用例） |
| `:feature:gallery:connectedDebugAndroidTest` | **10/10**（新增 dismiss 用例） |
| `:feature:settings:connectedDebugAndroidTest` | **2/2** |
| `:feature:capture:connectedDebugAndroidTest` | **22/22** |
| `:feature:capabilities:connectedDebugAndroidTest` | **1/1** |
| 截图 suite（capture/gallery/settings） | 各 **6/6** |
| 根 `testDebugUnitTest` | **219/219** |
| `lintDebug` | **0 errors / 11 warnings + 1 hint**（hint 为 `AutoboxingStateCreation`） |
| `assembleDebug` | 通过 |
| `python3 tools/typecheck.py` | exit 0，94 个 Kotlin 文件，185 个资源 |
| `bash tools/jvm_tests.sh` | `OK (192 tests)` |
| `git diff --check` | clean |

## 16. UI/UX 批次终审修复（2026-12-01）

### 16.1 范围

本轮的阻塞项与跨任务修补：

- **B1 本地化**：拍摄页不再显示 `CaptureViewModel` / core 的中文运行文案。忙碌、错误、降级、HDR
  与会后提示改为类型化状态（`BusyReason`、`CaptureError`、`DegradeReason`、`HdrNotice`、`SavedNote`），
  由 Compose 在 `core/ui` 资源里按 locale 生成中英文；core 的 `CaptureFailure` / `RecordingState`
  原文只留日志。`RecordingState` 增加类型化 `failure`，界面按错误码/失败类型取文案。
- **B1 回归**：新增 `CaptureEnglishCopyTest`，英文 `Configuration` 下逐状态渲染 `CaptureContent`
  并扫描整棵语义树的 Text/ContentDescription，断言 busy/error/degrade/hdr/saved/layout/recording
  七类界面均无 CJK。
- **B2 文档**：权限拒绝流、合成视频拒绝分屏、MP4 与 `CompositionSettingsRecorder` 边界、
  共享原图、`SkipFirstResumeEffect`、lint 计数与能力按钮位置全部改为与出货行为一致。
- **B3 权限回归**：新增 `PermissionGateActivityTest`：撤销 CAMERA 后启动真实 `MainActivity`，
  断言说明页可见、组合期间没有系统授权窗口、点击主按钮后系统授权窗口确实出现；结束时恢复权限。
- **跨任务**：`layoutNotice` 在 `applySessionState` / `reconcileLayoutNotice` 中按 `composedVideo`
  与版式重算；手动 `SliderRow` 把 `enabled` 传入滑杆本体；删除无人调用的
  `GalleryDataSource.delete` / `GalleryViewModel.delete`；feature 模块移除未使用的
  `ui-test-junit4-accessibility`；顺序拍摄暂存一帧时以 `rebindEnabled` 拒绝重绑入口并给
  `openSession()` 加同一不变量；新增详情页截图预览。

### 16.2 RED → GREEN

| 临时回退 / 初始状态 | 失败观察 |
|---|---|
| `RecordingState` 无 `failure` | `:core:camera:testDebugUnitTest --tests '*RecordingStateMachineTest'` 编译失败：`Unresolved reference 'RecordingFailure'` |
| 手动滑杆只由外层 disabled 包裹 | 新用例断言门控时语义树无 `SetProgress`，初始实现仍暴露 3 个 `SetProgress` |
| 合成视频版式不重算 `layoutNotice` | `layoutNoticeTracksComposedVideoProjection` / `settingsChangeReconcilesLayoutNotice` 失败 |
| 顺序拍摄暂存帧不拦重绑入口 | `stagedSequentialFrameBlocksRebindingEntries` 会改变 `videoMode` / 版式 |
| 英文拍摄页保留中文运行文案 | `CaptureEnglishCopyTest` 在 CJK 扫描中断言失败 |

全部回退在最终门控前恢复，只提交最终状态。

### 16.3 GREEN（最终门控）

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ANDROID_SERIAL=emulator-5556 ./gradlew \
  :feature:capture:testDebugScreenshotTestDefaultTestSuite \
  :feature:gallery:testDebugScreenshotTestDefaultTestSuite \
  :feature:settings:testDebugScreenshotTestDefaultTestSuite \
  :app:connectedDebugAndroidTest \
  :feature:capture:connectedDebugAndroidTest \
  :feature:gallery:connectedDebugAndroidTest \
  :feature:settings:connectedDebugAndroidTest \
  :feature:capabilities:connectedDebugAndroidTest \
  testDebugUnitTest lintDebug assembleDebug
python3 tools/typecheck.py
bash tools/jvm_tests.sh
git diff --check
```

| 项 | 结果 |
|---|---|
| `:feature:capture:testDebugUnitTest` | **12/12**（新增 layoutNotice 重算、设置变化、顺序暂存重绑守卫、录像启动失败类型） |
| 根 `testDebugUnitTest` | **223/223**，0 failure / 0 error / 0 skipped |
| `:app:connectedDebugAndroidTest` | **40/40**（新增 `PermissionGateActivityTest`） |
| `:feature:capture:connectedDebugAndroidTest` | **24/24**（新增英文 CJK 扫描、门控滑杆语义） |
| `:feature:gallery:connectedDebugAndroidTest` | **10/10** |
| `:feature:settings:connectedDebugAndroidTest` | **2/2** |
| `:feature:capabilities:connectedDebugAndroidTest` | **1/1** |
| 截图 suite | capture **6/6**、gallery **9/9**（新增详情 3 张基线）、settings **6/6** |
| `lintDebug` | **0 errors / 11 warnings + 1 hint**（hint 为 `AutoboxingStateCreation`） |
| `assembleDebug` | 通过 |
| `python3 tools/typecheck.py` | exit 0，94 个 Kotlin 文件，232 个资源（新增 `plurals` 支持） |
| `bash tools/jvm_tests.sh` | `OK (192 tests)` |
| `git diff --check` | clean |

### 16.4 截图 eyeball

新增的详情基线与既有 capture/gallery/settings 基线都逐张查看：412dp 中文可编辑详情、
320dp 英文 1.3 只读详情、360dp 英文错误态。只读详情的编辑控件显示为禁用色，错误态只保留
错误与重试，不出现卡片或裁切；风格条仍按设计横向滚动。真机 TalkBack 与真实照片观感仍按
第 5 节走查。

### 16.5 仍未由本轮证明

- 真实 MediaStore 删除路径与详情大图渲染仍由第 15 节的真机门控覆盖；本轮只删除了无人调用的
  相册 ViewModel 删除旁路。
- 英文 CJK 扫描只覆盖拍摄页；其他页面已由各自资源与既有测试约束，仍建议真机切换语言走查。
- 权限测试通过系统授权窗口包名确认请求已启动，不替代人工确认系统文案。

---

## 17. 模式感知分辨率策略（性能 Task 1，2026-12-01）

### 17.1 范围

- 新增 `core:model` 的 `CaptureResolution` / `CaptureResolutionPolicy`：并发每路按
  `min(1920/w, 1440/h)` 等比例收进 1920×1440（16:9 保持 16:9）；单摄与顺序拍摄取对应
  `CameraSummary.maxJpegSize`，成片解码长边由 `ImagePipeline` 的 2560 上限约束；
  `CameraSummary` 缺失或 `maxJpegSize` 无效时回退 1920×1440。
- `CameraController.openPhoto` / `bindLens` 接收 `CameraCapabilities`，用策略结果构造每路
  `ResolutionSelector`；顺序拍摄翻转后按新角色重算，不沿用上一路尺寸。
- `CaptureScreen.resolutionLabel` 与绑定共用同一策略：并发标签从传感器全尺寸改为
  `1920×1440 / 1920×1080`（本机 fixture），单摄/顺序标签保持真实绑定尺寸。
- 对应截图基线已按新标签重新生成；`CaptureTopBarLayoutTest` 的并发期望文案同步更新。

> 17.2/17.3 记录初次提交（`8a858c8..10f2e53`）的门控结果；其中的按轴 `min` 与
> 232/201 计数已被第 18 节的修复轮取代。

### 17.2 RED → GREEN

| 初始状态 | 观察 |
|---|---|
| 只写 `CaptureResolutionPolicyTest`、未写策略 | `:core:model:testDebugUnitTest --tests '*CaptureResolutionPolicyTest'` 编译失败：`Unresolved reference 'CaptureResolution'`（9 个用例全部未执行） |
| 实现策略后 | 同上命令通过，`tests=9 failures=0`；覆盖 pair 小于/大于 1920×1440、每路不超过自己的 pair 上限、单摄/顺序全分辨率、缺摘要、无效摘要、并发缺 pair |

### 17.3 GREEN（最终门控）

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew \
  :core:model:testDebugUnitTest :core:camera:assembleDebug \
  :feature:capture:assembleDebug :app:assembleDebug
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew testDebugUnitTest lintDebug assembleDebug
python3 tools/typecheck.py
bash tools/jvm_tests.sh
```

| 项 | 结果 |
|---|---|
| 根 `testDebugUnitTest` | **232/232**，0 failure / 0 error / 0 skipped（新增 9 项策略测试） |
| `lintDebug` | **0 errors / 11 warnings** |
| `assembleDebug` | 通过 |
| `python3 tools/typecheck.py` | exit 0，95 个 Kotlin 文件 |
| `bash tools/jvm_tests.sh` | `OK (201 tests)` |
| `:feature:capture:updateDebugScreenshotTestDefaultTestSuite` | 3 张并发基线重新生成；确认标签为 `1920×1440 / 1920×1080`，顺序基线未变（`4032×3024`） |
| `:feature:capture:connectedDebugAndroidTest`（emulator-5556，API 34） | **24/24**，含 `CaptureTopBarLayoutTest` 的并发标签与 320/360/412dp 换行断言 |

### 17.4 仍未由本轮证明

- 真机 HAL 是否接受并返回策略目标尺寸（尤其是 `min(1920×1440, pair)` 与实际前置 640×480）
  仍需按第 5 节真机走查；本轮只证明选择器目标与标签使用的是同一份策略。
- 顺序拍摄两路各自的输出尺寸只在策略层断言；`bindLens` 的真实物理切换仍需真机验证。

---

## 18. 性能 Task 1 修复轮 1（2026-12-01）

审查驳回 `8a858c8..10f2e53` 后的 7 项修复。

### 18.1 修复内容

| # | 问题 | 修复 |
|---|---|---|
| 1 | 并发按轴夹取改变画幅，16:9 目标被默认 4:3 过滤，标签不真实 | 并发改为等比例 `min(1920/w, 1440/h)` 收进 1920×1440（16:9 → 1920×1080）；`photoResolutionSelector` 同时设置 `ResolutionStrategy` 与匹配的 `AspectRatioStrategy`；标签与绑定共用同一份 `CaptureResolution` |
| 2 | 2560 成片长边上限对 4032 无效（`longSide / 2 >= max`） | 抽出纯 `JpegSampling.sampleSizeFor`，改为 `while (longSide > maxLongSide)` 继续减半；`JpegIo.decode` 使用它，4032 在 2560 上限下按 2 采样 |
| 3 | 前置元数据缺失时标签只剩后置 | `front` 只在单摄模式为 null；并发/顺序即使尺寸未知也返回 `FALLBACK`（1920×1440） |
| 4 | 没有验证真实 selector 目标 | `core:camera` 新增仪器测试，直接断言 `ResolutionSelector` 的 `boundSize`、`fallbackRule` 与 `preferredAspectRatio` |
| 5 | 顺序两路标签无测试 | `CaptureTopBarLayoutTest` 新增带前置摘要的顺序态（320dp、412dp font 1.3） |
| 6 | capabilities 为空时翻转/恢复静默不动 | `requestFlip` → `LENS_SWITCH_FAILED`，`restoreSequentialLens` → `RESTORE_PREVIEW_FAILED` |
| 7 | 多后置按 facing 取错摘要 | `resolve` 新增 `backId`/`frontId`；`CameraController` 用 `CameraSelector.filter()` 取真实绑定 ID，策略新增双后置测试 |

### 18.2 RED → GREEN

| 初始状态 | 观察 |
|---|---|
| 只写新策略/采样/selector 测试 | `:core:model:testDebugUnitTest --tests '*CaptureResolutionPolicyTest'` 编译失败：`Unresolved reference 'CaptureAspect'`、`aspectForRole`、`standardAspectFor`、`Too many arguments for 'resolve'`；`:core:render:testDebugUnitTest` 失败：`Unresolved reference 'JpegSampling'`；`:core:camera:compileDebugAndroidTestKotlin` 失败：`Unresolved reference 'photoResolutionSelector'` / `boundSize` / `preferredAspectRatio` |
| 首次实现运行 | `并发 4比3 pair 按 1920x1440 申请` 失败：能完整落进框内的 1600×1200 被误期望为 1440×1080；修正测试期望后 14/14 |

### 18.3 GREEN（最终门控）

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew \
  :core:model:testDebugUnitTest :core:render:testDebugUnitTest \
  :core:camera:assembleDebug :feature:capture:assembleDebug :app:assembleDebug
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew testDebugUnitTest lintDebug assembleDebug
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ANDROID_SERIAL=emulator-5556 \
  ./gradlew :core:camera:connectedDebugAndroidTest :feature:capture:connectedDebugAndroidTest
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew \
  :feature:capture:updateDebugScreenshotTestDefaultTestSuite
python3 tools/typecheck.py
bash tools/jvm_tests.sh
```

| 项 | 结果 |
|---|---|
| `CaptureResolutionPolicyTest` | 14/14（16:9、混合画幅、每路不超过 pair、双后置 ID、画幅映射、前置回退） |
| `JpegSamplingTest` | 7/7（4032/5000/2560/小图/更小上限/解码长边 <= 上限） |
| 根 `testDebugUnitTest` | **244/244**，0 failure / 0 error / 0 skipped |
| `:core:camera:connectedDebugAndroidTest` | 9/9（`PhotoResolutionSelectorTest` 4/4，其余 2 skipped 为既有 API 35 假设） |
| `:feature:capture:connectedDebugAndroidTest` | **26/26**（新增顺序两路标签 2 项） |
| `lintDebug` | **0 errors / 11 warnings** |
| `assembleDebug` | 通过 |
| `python3 tools/typecheck.py` | exit 0，97 个 Kotlin 文件 |
| `bash tools/jvm_tests.sh` | `OK (213 tests)` |
| 截图基线 | 3 张顺序基线更新为 `4032×3024 / 1920×1440`；逐张确认 320dp 中文 1.0、320dp 英文 1.3 与 360dp 组合不裁剪 |

### 18.4 仍未由本轮证明

- 真机 HAL 是否按 16:9 目标返回 1920×1080（而回退到 4:3）仍需真机确认；仪器测试只证明选择器携带了正确的 `AspectRatioStrategy`。
- `cameraIdFor` 使用 `CameraSelector.filter()` 预测绑定 ID，与 CameraX 实际选择一致；真实多后置设备上的物理切换仍需真机走查。
- 1:1/3:2 传感器比例只能落到最近的标准画幅（CameraX 公开 API 仅支持 4:3/16:9），标签显示等比例缩放后的尺寸，实际出图可能由 HAL 选择同画幅的相邻分辨率。

## 19. 首版收尾基线（2026-12-03，API 34 模拟器）

测试 APK 的 SHA-256 为 `f34a543d87c5f0e46616ee0e79a1e58450eb41871d879a96d27c806d63c334c7`。AVD 显式开启前后模拟镜头，系统枚举两台相机，应用在该配置上进入顺序拍摄。以下是改动前的对照记录，当前状态见[第 20 节](#20-当前验证状态)：

| 路径 | 实测 |
|---|---|
| 顺序快门 → 相册 | 两次快门发布可读 JPEG，`is_pending=0`；读回可见画中画。 |
| 相册详情 → 暖色风格、左右版式 → 另存 | 新增独立 JPEG，读回可见左右分屏；原媒体行保留。 |
| 单后置录像 | 开录失败，无新增 MP4。依赖日志显示该模拟器只提供 HD，但画质选择器按 HD 为基准查找更低或更高档，遗漏 HD 本身，最终 `selectedQualities=[]`。修复须在同设备停止录像、读回并解码新 MP4。 |

性能预加载的第二版仪器套件在该 AVD 运行 `:feature:capture:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.ultracam.app.feature.capture.LutPreloadTest`，2/2 通过，包含首帧无同步 LUT 查询和延迟预加载触发重组。此记录不覆盖后续仓库索引锁修复、分屏录像、并发高级格式或真机相机驱动。

---

## 20. 当前验证状态

本节是双摄录像与并发高级原片的当前状态入口；第 14、19 节继续保留为改动前历史。

1. **实现接线**：`DualVideoEffect` / `DualVideoProcessor` 已接入 CameraX Preview 与 Recorder 的共享输出，支持角落画中画、上下分屏、左右分屏、全幅叠化；开录前可调整，STARTING / RECORDING / FINALIZING 期间锁定。`AppGraph` 已组装 `CameraHandoff` 与 `ConcurrentStillCapturer`；并发 RAW/JPEG_R 通过 `onFramesReady` 把非空帧快照交给独立持久化 job，`closeConfirmed=false` 时禁止回退和下一次相机打开。
2. **宿主 JVM 证据**：`DualVideoGeometryTest` 2 项与 `DualVideoLifecycleTest` 6 项，共 **8/8**；覆盖分屏居中裁切/比例，以及首帧失败、EGL 初始化失败、资源释放、录制前处理器失败、迟到 Finalize 和处理失败后的真实 Finalize 收口。
3. **最终宿主门控**：代码提交 `0d6df38` 从 `git archive HEAD` 解出的全新目录执行 `testDebugUnitTest lintDebug assembleDebug`、三组截图任务和 app/camera/capture 的 Android 测试源码编译，Gradle **644/644 tasks** 成功；JVM 单测 **338/338**，截图 capture **11/11**、gallery **9/9**、settings **6/6**，Lint **0 error**，`typecheck.py` 编译 110 个 Kotlin 文件。随后 `6bdf7ec` 只把同一个纯 Finalize 工厂从 Android 绑定文件迁到信号模块；该最终代码的 camera **120/120**、model **32/32**、`jvm_tests.sh` **250/250**，发布 workflow 静态检查与发布脚本测试 **4/4**。全程未启动设备、ADB、模拟器或虚拟机。
4. **Android 与物理设备待验**：`DualVideoMp4Test`、`DualVideoCameraXDistributionTest` 等 Android 测试源码已编译但未执行，不能记录为通过；本批次未使用物理设备。四版式 MP4 解码、Preview 摘除后继续编码、旋转/镜像、音轨、锁屏/后台、CameraX/HAL 与双路 DNG/JPEG_R 仍按[第 5 节](#5-真机验收清单)和[第 9.3 节](#93-真机门控未执行不能由模拟器结果替代)验收。

## 21. v1.0.0 发布草稿（2026-12-04）

- 标签与资产提交：`v1.0.0` → `85849b6c94c476fb74831b721d41f0aad2afba7b`。
- GitHub Actions：tag push run [`47146295485`](https://github.com/PlutoKeating/Project.UltraCam/actions/runs/47146295485)，`validation` 成功；云端没有发布密钥。
- 本机签名 APK：`com.ultracam.app`、`versionName=1.0.0`、`versionCode=1`、minSdk 33、targetSdk 36；单一 RSA-2048 签名者，证书 SHA-256 `7D:49:6C:93:1A:E5:5C:1F:D5:FD:36:89:8F:F1:58:60:7E:95:C4:BE:FF:3E:1F:03:0D:66:D2:E8:A8:32:D5:E5`。
- 资产：`UltraCam-1.0.0.apk`（36,440,518 bytes），SHA-256 `6fcbafb7df4e30b58ff124777953c4b3ac066e5007de2c11fe6697d04fc344b9`；另附 85-byte 校验文件。APK 内嵌 Git revision 与标签提交一致。
- GitHub Release 状态：**Draft**、非 prerelease、非 latest，包含上述两个资产。物理设备门控完成并取得用户明确授权前不得公开。

## 22. 核心拍照真机验收（2026-12-04）

用户将本轮硬件验收收拢为「只验证普通拍照能否完成」，并明确禁止继续测试录像、RAW/HDR、降级注入、异常或压力场景。本节只证明该核心路径。

- 设备：Xiaomi 2201123G，Android API 36；ADB 物理序列号 `e3832d36`。全程没有启动模拟器或虚拟机。
- 安装包：签名 `v1.0.0`，应用报告 `versionName=1.0.0`、`versionCode=1`。
- 行为：应用识别为顺序双摄普通照片模式；按界面正常完成后置快门、翻转确认和前置快门。
- MediaStore：新增 `_id=162`、`UltraCam_20261204_010044.jpg`，目录 `Pictures/UltraCam/`，`is_pending=0`。
- 读回：JPEG 1536×2048、459,880 bytes；SHA-256 `db26dbb63fc7eec7380589d5eb8820883efcb06ccd4db4a7086671faf11f1344`。文件头、Exif 和像素解码均有效。

四版式 MP4、双路 DNG/JPEG_R、后台/锁屏和其他硬件组合没有在本轮执行，不能从本节推导为真机已验证。

## 23. 极简界面重构宿主门控（2026-12-04）

本批次删除消费者设备能力页面与 `feature:capabilities`，保留 `core:camera` 的能力探测和真实功能门控。
当前工程为 11 个 Gradle 模块：1 个 app、7 个 core、3 个 feature。Capture 顶部只保留 Flash / Settings，
底部为最近照片 / 快门 / Tools；Tools 与 Flash 的状态语义均由宿主测试覆盖。

隔离归档使用以下宿主命令，不启动设备、ADB、模拟器或虚拟机。把脚本第二行的 shell-safe 占位路径替换为固定提交的设计源 checkout；不要使用重定向符号或隐式 sibling 路径。静态合同读取 `git ls-files`，因此归档解压后先建立只含归档内容的索引：

```bash
set -euo pipefail
export QZ_SOURCE_DIR=/path/to/pinned/checkout
COMMIT=$(git rev-parse HEAD)
DEST=$(mktemp -d /dev/shm/ultracam-ui-check.XXXXXX)
trap 'rm -rf "$DEST"' EXIT
git archive "$COMMIT" | tar -x -C "$DEST"
cd "$DEST"
git init -q
git add -A
: "${QZ_SOURCE_DIR:?set QZ_SOURCE_DIR to the pinned design-source checkout}"
python3 tools/generate_qz_compose.py --check
python3 -m unittest tools.test_generate_qz_compose
python3 tools/generate_qz_compose.py --verify-source
./gradlew testDebugUnitTest lintDebug assembleDebug \
  :core:ui:testDebugScreenshotTestDefaultTestSuite \
  :feature:capture:testDebugScreenshotTestDefaultTestSuite \
  :feature:gallery:testDebugScreenshotTestDefaultTestSuite \
  :feature:settings:testDebugScreenshotTestDefaultTestSuite \
  :app:compileDebugAndroidTestKotlin \
  :feature:capture:compileDebugAndroidTestKotlin \
  :feature:gallery:compileDebugAndroidTestKotlin \
  :feature:settings:compileDebugAndroidTestKotlin
DSH_OUTPUT_DIR="$DEST/.host-output" python3 tools/typecheck.py
DSH_OUTPUT_DIR="$DEST/.host-output" bash tools/jvm_tests.sh
python3 tools/test_ui_contract.py
git diff --cached --check
```

### 23.1 最终修复门控结果

完整门控来自 candidate `7bad2533d75fa0b0e4aa3149b4658db6e8ca6847` 的 `git archive` 隔离目录；
证据提交只更新本节和静态合同，最终 HEAD 再从归档重跑单测、四组截图、APK 与静态合同。clean clone
无需读取忽略目录即可复核：

| 门控 | 结果 |
|---|---|
| Quetzalcoatl generator | `--check` clean；显式 `QZ_SOURCE_DIR` 下 **12/12**；来源 25 entries 与固定 commit/tree/hash 一致 |
| Gradle 根门控 | `BUILD SUCCESSFUL`；620 tasks；宿主单测 **379/379**；Debug APK **47,036,482 bytes** |
| Compose 截图 | core-ui 6/6、Capture 8/8、Gallery/Detail 15/15、Settings 8/8，合计 **37/37** |
| Lint | **0 error / 14 warnings**：DiscouragedApi ×1、EmptySuperCall ×1、GradleDependency ×2、LockedOrientationActivity ×1、NewerVersionAvailable ×3、ObsoleteSdkInt ×1、OldTargetApi ×1、StaticFieldLeak ×1、UseKtx ×2、VisibleForTests ×1 |
| Android 测试源码 | app、capture、gallery、settings 四个 `compileDebugAndroidTestKotlin` **compile-only 通过**；未执行 instrumentation |
| 离线类型检查 | exit 0；编译 **112 个 Kotlin 文件**；生成 183 个资源；保留 10 个不可用传递 artifact warning |
| 独立纯 JVM | 51 个源码、33 个测试文件，**252/252** |
| UI 静态合同 | candidate **21/21**；加入 compatibility alias、Material Slider/16dp Canvas 与 approved spec 断言后，最终 HEAD **24/24** |
| 差异检查 | workflow mirror、Markdown links/anchors、`git diff --cached --check` 均通过 |

完整命令保留在上方代码块；忽略目录中的 Task report 复制 RED/GREEN 与 warning 明细，但不是计数的唯一来源。

### 23.2 极简界面候选真机普通拍照（2026-12-05）

- 候选：HEAD `acb1196fa98703afb88475eac7801ef752523e85` 的 Debug APK，以既有 UltraCam Release 证书重签后增量安装；APK SHA-256 `bc88f18e62c48ad43c5626377c311796aa361b68338be55611718995480224bb`。
- 设备：Xiaomi 2201123G，Android API 36，物理序列号 `e3832d36`；没有启动模拟器或虚拟机。
- 页面：顶部仅 Flash / Settings；底部最近照片 / Shutter / Tools；Photo / Video 与 Style rail 可见。应用进入正常顺序双摄照片流程。
- 行为：后置快门 → Flipped, continue → 前置快门，一次完成，没有执行录像、RAW/HDR、错误注入或压力场景。
- MediaStore：新增 `_id=167`、`UltraCam_20261205_115921.jpg`，目录 `Pictures/UltraCam/`，`is_pending=0`。
- 读回：JPEG 1536×2048、473,295 bytes；SHA-256 `31994530fddefb02f770e75a5a85f6a6cad01d3a89ee50b2ec4f5b6ff75cdcf5`；文件头、Exif 与像素解码有效。

本节只证明 UI 重构没有破坏普通拍照主路径；不声明 TalkBack 实际朗读、单手可达、取景叠层对比度或其他硬件媒体格式。

### 23.3 无技术提示拍摄页真机复查（2026-12-05）

- 候选：生产代码提交 `e24d2ef` 的 Debug APK，以既有 UltraCam Release 证书重签后增量安装；APK SHA-256 `378733921c2c4cc9cd010000ed6bae5e86bfe9ac3d341ab1c07b48899a67485a`。
- 设备：Xiaomi 2201123G，Android API 36，物理序列号 `e3832d36`；没有启动模拟器或虚拟机。
- 常态取景：顶部仅 Flash / Settings，底部最近照片 / Shutter / Tools；没有 `not available`、`unsupported`、`using sequential` 或对应中文能力说明。
- 行为：后置快门 → Flipped, continue → 前置快门，完成一次普通顺序双摄照片；没有执行录像、RAW/HDR、错误注入或压力场景。
- MediaStore：新增 `_id=171`、`UltraCam_20261205_123810.jpg`，目录 `Pictures/UltraCam/`，`is_pending=0`。
- 读回：JPEG 1536×2048、433,526 bytes；SHA-256 `51171c032beacc25360f42ed54d6f084779016090a87ed7f4be9908eaae4a8dc`；文件头、Exif 与像素解码有效。

## 24. v1.1.0 公开发布（2026-12-05）

- 发布提交与标签：`v1.1.0` → `7f37b3be33b9862c835d413eafbc696cb8345c4c`；`main` 已 fast-forward 合并并推送。
- 合并后宿主门控：generator/source、UI static、release 29/29、根单测、Lint、Debug、四截图套件、四模块 Android-test compile-only、typecheck 与 standalone JVM 全部通过。
- GitHub Actions：tag push run [`47486095197`](https://github.com/PlutoKeating/Project.UltraCam/actions/runs/47486095197)，`validation` 成功。
- 签名 APK：`com.ultracam.app`、`versionName=1.1.0`、`versionCode=2`、minSdk 33、targetSdk 36；单一既有 RSA-2048 发布证书。
- 资产：`UltraCam-1.1.0.apk`（36,426,838 bytes），SHA-256 `da4ae75e572ac0d09e6e558d38617fe24446aaaddd5055cf20b707fa96d0a60c`；另附 85-byte 校验文件；APK 内嵌 revision 与标签一致。
- GitHub Release：[`v1.1.0`](https://github.com/PlutoKeating/Project.UltraCam/releases/tag/v1.1.0) 已公开，非 prerelease，设为 latest。发布事务按唯一 Release ID 创建 Draft、上传并校验两项资产后才公开。清理阶段删除了已被取代且从未公开的 `v1.0.0` Draft 与资产；`v1.0.0` Git 标签保留。

## 24. v1.1.0 发布准备（2026-12-05）

- 应用身份更新为 `versionName=1.1.0`、`versionCode=2`；Debug 构建继续不依赖发布签名配置。
- 发布工具改为显式版本参数。`check_release_source.sh` 从标签提交的 `app/build.gradle.kts` 唯一解析并核对版本名/编号；`verify_apk.sh` 不从 APK 自推期望版本；`prepare_assets.sh` 生成版本化 APK 与摘要；`create_release.sh` 用 REST release ID 执行「确认 tag 无碰撞 → 建立草稿 ID 所有权 → 逐个上传两个资产 → 同 ID metadata 复核 → 按需 PATCH 公开」事务。回滚只删除仍为草稿的 owned ID，已公开或状态不明时绝不盲删，也不删除 Git 标签。
- 离线测试使用 Android SDK 37.1 / Build Tools 36.0.0 生成真实 APK fixture，覆盖错误 package、versionName、versionCode、SDK、debuggable、签名、标签、CI run/job、notes、checksum 与内嵌 revision 的拒绝路径。
- static-literal follow-up 后 `python3 -m unittest discover -s tools/release` 为 **29/29**，`python tools/test_ui_contract.py` 为 **24/24**；`python3 tools/release/check_workflow.py` 与 `bash -n tools/release/*.sh` 通过。显式移除四个签名环境变量后，`:app:assembleRelease` 按预期拒绝构建并只报告缺少的变量名。
- `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew testDebugUnitTest assembleDebug` 为 `BUILD SUCCESSFUL`（402 tasks）；Debug APK 的真实 badging 为 `com.ultracam.app`、`versionName=1.1.0`、`versionCode=2`、minSdk 33、targetSdk 36、debuggable。
- 本批次只准备本地提交。没有创建或修改标签，没有 push，也没有调用真实 `gh release`；既有 `v1.0.0` 标签与 Draft 保持不变。
- v1.1.0 的已验证发布口径见 [`releases/v1.1.0.md`](releases/v1.1.0.md)：全页面极简重构、无技术能力错误文案、普通顺序拍照真机读回。视频、RAW/DNG 与 Ultra HDR/JPEG_R 扩展矩阵未执行。
