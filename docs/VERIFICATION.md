# 验证记录

> 记录时间：2026-11-29。对应提交见文末。所有命令都可复现。

## 1. 环境与方法

本机是 Android 手机上的 proot Ubuntu 24.04（aarch64），**没有 Android SDK、没有 Android Studio、没有连接设备**。
因此验证分三层，能做的全做，做不到的写清楚为什么。

| 层 | 手段 | 覆盖内容 |
|---|---|---|
| A 构建配置 | Gradle 9.9.3 + AGP 9.5.3 真实执行 `projects` / `dependencies` | 构建脚本语法、插件组合、版本目录、全部依赖解析 |
| B 类型检查 | kotlinc 2.4.21 + Compose 编译器插件 + 真实依赖类库 + Android API 37 类库 | 全部 49 个源文件的类型正确性、API 签名、资源引用 |
| C 单元测试 | JUnit 4 + 纯 JVM 源文件 | 几何、曲线、矩阵、LUT、合成、sidecar、降级裁决 |

## 2. 结果

| 项 | 命令 | 结果 |
|---|---|---|
| 工程可配置 | `gradle projects` | 通过，输出 `Project 'Project.UltraCam'` + `:app` |
| 依赖可解析 | `gradle :app:dependencies --configuration debugCompileClasspath` | 通过，`FAILED` 计数 0 |
| 全量类型检查 | `python3 tools/typecheck.py` | **0 error**，编译 49 个源文件 |
| 单元测试 | `bash tools/jvm_tests.sh` | **55 项全通过** |
| 资源引用 | 由 `tools/gen_rstub.py` 从 `res/` 生成 R 桩后编译 | 通过；代码引用不存在的资源会直接编译失败 |
| 清单与 XML | `aapt` 不在本机，改用 `xml.etree` 全量解析 | 全部 `res/**/*.xml` 与 `AndroidManifest.xml` 格式合法 |

依赖解析到的关键版本（与 `gradle/libs.versions.toml` 一致）：CameraX 1.7.0（core / camera2 / lifecycle / view / video / effects）、Compose BOM 2026.11.01 → compose-ui 1.13.0、Material3 1.5.0、activity-compose 1.13.0、navigation-compose 2.10.2、lifecycle 2.11.1、coroutines 1.11.0、exifinterface 1.4.2。

代码规模：49 个源文件 / 7588 行 Kotlin；8 个测试文件 / 788 行；100 个资源（88 条字符串、5 个字体、2 个 mipmap、1 个 drawable、2 个 xml、1 个 style、1 个 color）。

### 2.1 风格渲染的视觉证据

下图由**出货代码本身**（`StyleRasterizer` + `StyleComposer`，与成片同一套像素运算）在一张合成测试图上生成，
十款风格各自独立渲染，不是示意图也不是调色板占位：

![十款风格在同一画面上的渲染结果](assets/verification/styles.jpg)

结论：十款风格两两可区分——暖负片整体偏暖、冷负片偏青、高调整体提亮、低调压暗四角、褪色抬黑位、
石墨去色、天际线暗部青亮部橙、柔肤磨平纹理、光晕在亮部散开。这张图只能证明「运算与区分度」，
真实照片上的观感仍需你在手机上确认。

## 3. 验证中抓到的真实问题

这一层的价值就在这里：有三个问题只有真的跑构建/编译才会暴露。

1. **AGP 9.5.3 内置 Kotlin，拒绝 `org.jetbrains.kotlin.android`**
   `gradle help` 直接失败：`The 'org.jetbrains.kotlin.android' plugin is no longer required for Kotlin support since AGP 9.0`。
   已移除该插件，改由 AGP 内置 Kotlin 编译；Compose 编译器插件（`org.jetbrains.kotlin.plugin.compose` 2.4.21）按官方规则把 KGP 对齐到 2.4.21。
   若没这一步，仓库在任何人机器上都会**第一行构建脚本就失败**。
2. `Camera2CameraInfo.cameraCharacteristics` 在 1.7 不存在 → 改用 `CameraManager.getCameraCharacteristics(id)`。类型检查抓到。
3. `SingleCameraConfig` 是 `ConcurrentCamera` 的嵌套类，不是 `camera-lifecycle` 的顶层类。类型检查抓到。

另有 5 处纯逻辑缺陷由单元测试抓到并修正：合成器边界像素覆盖率、黑白矩阵断言、LUT 恒等性、明暗枢轴方向、胶片质感通道串扰。

## 4. 本机无法验证的部分（需要你的机器）

| 项 | 为什么做不到 | 在你的机器上怎么补 |
|---|---|---|
| `assembleDebug` 出 APK | 没有 aarch64 的 Android build-tools（aapt2 只发布 x86_64），也没有平台资源包 | 用 Android Studio 打开仓库 → Run；或 `./gradlew :app:assembleDebug` |
| 安装与启动 | 无 adb、无设备 | `adb install -r app/build/outputs/apk/debug/app-debug.apk` |
| 双摄并发真机行为 | 依赖具体 HAL | 见下方验收清单第 3 项 |
| Ultra HDR / RAW / HEIF | 依赖设备编码器与相机能力 | 见验收清单第 7 项 |
| 取景观感、性能、耗电 | 需要真实屏幕与传感器 | 见验收清单第 1、4 项 |

## 5. 真机验收清单

按顺序做，每项都写明「预期」和「不符合时看哪里」。

### 1. 启动与权限（M1）
1. 首次打开 → 出现「需要相机权限」，只有这一个白色按钮。
2. 授予后进入取景页；拒绝后按钮变成「去系统设置开启」。
- 预期：取景画面立即出现，无黑屏超过 2 秒。
- 不符合：`MainActivity` 权限流 / `CameraController.openPhoto`。

### 2. 设备能力报告（M1）
1. 点右上角九宫格。
2. 记录「前后摄并发」是「支持」还是「不支持」，以及并发组合的分辨率。
- 预期：真机数值，不是推断；`LEGACY` 机型大概率显示不支持。
- 这份报告决定后续所有行为，先记下来。

### 3. 双摄照片（M3）
1. 支持并发：取景页显示冰蓝 LED + 「双摄并发就绪」，小窗在右下角。
2. 按快门 → 正在拍摄 → 已保存 + 分辨率。
3. 拖动/双指缩放小窗，松手后停在新位置/新尺寸。
- 预期：相册里出现一张成片，小窗内容来自前置。
- 不支持并发：直接出现「请翻转手机」，按引导拍第二张后合成。
- 不符合：`CameraController.captureBoth` / `PixelCompositor`。

### 4. 风格（M4）
1. 风格条里每一格都是**你当前画面**的真实渲染缩略图（不是静态色块）。
2. 选「暖负片」→ 取景画面整体偏暖（近似），缩略图与成片是完整效果。
3. 调强度到 0 → 成片等于原片。
- 预期：同一风格在缩略图与成片里观感一致。
- 已知差异：取景只用色彩矩阵近似，缺少颗粒/暗角/质感；这是 §6 的取舍，见 ARCHITECTURE 2.1。

### 5. 相册与再编辑（M5）
1. 相册按三列栅格排列，无卡片。
2. 打开任一张 → 换风格、换版式、调强度 → 画面重新渲染。
3. 「保存为新照片」→ 相册多一张；原照片仍在。
- 预期：新照片可以继续再编辑（原图已复制给新 id）。
- 若提示「缺少原图」：说明拍摄时关掉了「保留原图」。

### 6. 录制（M6）
1. 切到「视频」→ 取景变成合成画面（小窗已在画面里）。
2. 按快门开始录制，计时器走秒；再按停止。
3. 相册（系统）里出现 MP4，播放时画中画在右下角。
- 预期：一条可播放的 MP4，音轨存在（授予了麦克风）。
- 分屏版式在录制时会退化为小窗，这是 CameraX 合成模式的限制。

### 7. 进阶（M7）
1. 点「RAW」按钮 → 出现「RAW · xxx KB」提示；DCIM/UltraCam 下出现 `.dng`，可用 Lightroom/Snapseed 打开。
2. 设置里开「HDR 优先」→ 回到取景拍一张 → 成片不做调色（保留增益图），提示以 `HDR ·` 开头。
3. 设置里开「同时导出 HEIF」→ 拍一张 → 相册出现 `.heic`。若失败会给出提示且不影响 JPEG。
4. 设置里开「方形水印」→ 成片左下角出现等宽小字 + 一条发丝线。
- 不符合：`RawCapturer` / `HeifExporter` / `ImagePipeline.persistDirect`。

### 8. 降级与稳定性（贯穿）
1. 打开系统相机 App 占用相机，再回到 UltraCam → 应提示「相机被占用，已切换到顺序拍摄」而不是崩溃。
2. 设置里关掉「前后同拍」→ 取景页出现琥珀色方块（不再有冰蓝 LED）。
- 预期：任何一级失败都有明确文案，绝不出现「显示成功但相册没东西」。

## 6. 复现命令

```bash
# 1. 全量类型检查（无需 Android SDK；首次会下依赖，约 200 MB）
python3 tools/typecheck.py

# 2. 单元测试（纯 JVM，秒级）
bash tools/jvm_tests.sh

# 3. 构建配置与依赖解析（需要本机有 Gradle 9.9+，或用 ./gradlew）
./gradlew projects
./gradlew :app:dependencies --configuration debugCompileClasspath
```

两个脚本都依赖 `/tmp/kt` 下的工具链，`tools/typecheck.py` 会在缺依赖时自动下载。它们**不能**打包 APK，只做静态与逻辑校验。

## 7. 已知风险与观测点

| 风险 | 观测方法 | 兜底 |
|---|---|---|
| 某些机型并发绑定抛 `IllegalArgumentException` | 能力报告 + 取景页降级提示 | 自动切顺序拍摄，文案说明原因 |
| 并发时 HAL 报 `ERROR_CAMERA_DEVICE` | 看门狗监听 `CameraState` | 同上，并记录原因 |
| HEIF 编码器缺失或拒绝 HEVC | 提示「HEIF 导出失败」 | JPEG 已落盘，功能不受影响 |
| CPU 成片耗时（300 万像素约 1–2 秒） | 快门到「已保存」的间隔 | 期间有「正在合成」遮罩；后续可改多线程分块 |
| 取景色彩近似与成片有差距 | 对比风格缩略图与成片 | 缩略图是完整渲染，用户拍前就能看到准确结果 |

## 8. 对应提交

见 `git log --oneline`。验证结果对应的提交是引入 M1–M7 实现的那一笔，之后若有修改，重跑第 6 节命令即可复现。
