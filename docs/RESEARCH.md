# 调研记录（历史基线）

> 本文是动手前的调研结论，保留当时的判断与出处，**不做回填**。
> 实现阶段有三处偏离：Hilt → 显式依赖图、GPU/AGSL 管线 → 单一 CPU 像素管线、取景风格 → 色彩矩阵近似。
> 偏离原因与现状以 [ARCHITECTURE.md](ARCHITECTURE.md) 第 2.1 节为准。

> 状态：v1（2026-11-29），已合并三轮独立调研。本文件是 `docs/ARCHITECTURE.md` 的决策依据。
> 每条结论都标注来源；未验证项会显式写「未验证」。

---

## 0. 结论先行

1. **双摄照片与双摄视频是两条不同的管线，无法共用一套会话配置**：
   - 照片：CameraX **非合成模式**，两路 `Preview + ImageCapture` → 两路 JPEG → 应用侧 GPU 合成。
   - 视频：CameraX **合成模式**（`CompositionSettings`）→ 单条 MP4。
   - 原因是硬约束：合成模式**明确不支持 `ImageCapture`**（"The composition mode only supports preview and video capture. ImageCapture is currently not supported." — [ProcessCameraProvider.kt](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/camera/camera-lifecycle/src/main/java/androidx/camera/lifecycle/ProcessCameraProvider.kt)）。
2. **分辨率天花板是硬约束**：并发时 AOSP 只保证 720p（预览）+ 1440p（拍照）级别流；单张并发照片上限约 1920×1440 ≈ 2.7MP。
3. **并发前后摄是设备可选能力**：约 23% 的存量设备真正支持（Samsung/Xiaomi/OPPO/vivo 近 12 万台样本），CTS 不强制，且存在「声明支持但崩溃」「能拍但 ID 集合为空」两类反例。
4. **滤镜必须「非破坏性 + 所见即所得」**：预览与成片走同一个 GL 效果程序；原图与风格参数分离存储，相册可再编辑。这是 iPhone 摄影风格可事后编辑的机制，也是我们的数据模型基线。
5. **本机（proot aarch64）不适合构建**：实测 Maven 下载 9–30 KB/s。构建交付给用户本地 Android Studio，仓库另附 CI workflow 作为可选通道。

---

## 1. 需求解构：iPhone 18 到底提供了什么

### 1.1 Dual Capture（前后同拍）

- iOS 27 上线，支持 iPhone 17 系列 / iPhone Air / iPhone 18 Pro / iPhone 18 Pro Max / iPhone Duo；FaceTime 通话中翻转摄像头即自动启用，iOS 27.2 起支持群组 FaceTime（[MacRumors, 2026-10-26](https://www.macrumors.com/2026/10/26/ios-27-2-dual-capture-facetime/)）。
- 社区反馈：**相机 App 里目前只有视频形态的 Dual Capture，没有「一次快门出一张前后合成照片」**（同文评论区）。→ 我们的照片 PiP 是差异化能力，产品表述上应据此定位。
- 硬件侧：iPhone 18 Pro 据发布报道引入可变光圈（[TrustedReviews](https://www.trustedreviews.com/news/the-iphone-18-pro-gets-the-biggest-camera-upgrade-in-years)）。可变光圈依赖硬件，本期不复刻。

### 1.2 摄影风格 3（Photographic Styles 3）

Apple 官方说明（[iOS 27 使用手册 · 摄影风格](https://support.apple.com/zh-tw/guide/iphone/iph629d2cd37/27/ios/27)）：

- 风格会「聪明地调整照片中**不同部分**的特定颜色」，即区域/语义化调色，不是全局 LUT。
- iPhone 18 Pro 机型新增**质感（Texture）**：柔肤、光晕、底片，以及**底片颗粒（Grain）**。
- 控制维度：预设风格（含「标准」）+ 色調 / 色温·颜色 二维调色盘 + 强度滑杆；风格 3 叠加质感与颗粒。
- **可事后编辑**：需以 HEIF「高效率」格式拍摄才能在「照片」里二次调整。

**工程含义**：风格 = 可复现的参数集合（色调曲线 + 局部颜色映射 + 强度 + 质感 + 颗粒），原始像素与参数分离存储。

### 1.3 社区与商业侧的可借鉴物

| 来源 | 内容 | 用途 |
|---|---|---|
| [homm/color-filters-reconstruction](https://github.com/homm/color-filters-reconstruction) | 用 3D LUT 反推滤镜的工具与方法论 | 把「观感」还原成 `.cube` 的标准流程 |
| [Magic Lantern 论坛「Reverse Engineering Picture Styles」](https://www.magiclantern.fm/forum/index.php?topic=16299) | 相机厂商 Picture Style 的逆向经验 | 单个风格的曲线/矩阵拟合方法 |
| [KirisameLonnet/LutinLens](https://github.com/KirisameLonnet/LutinLens)（Flutter/GPL-3.0） | 带 LUT 的开源相机 | 交互参考，代码不可直接用于 Kotlin |
| [YahiaAngelo/FilmCamera-Android](https://github.com/YahiaAngelo/FilmCamera-Android) | OpenGL 实时 LUT 相机（Kotlin） | 实时 LUT 渲染管线参考 |

**合规边界（已由人类确认）**：只用公开资料 + 社区/自建 LUT 做近似复刻，用自研命名，不逆向 Apple 私有二进制、不分发 Apple 参数。

---

## 2. 平台能力边界

### 2.1 AOSP 保证的并发流组合

Android 11 起 Camera2 提供 `getConcurrentCameraIds()`、`isConcurrentSessionConfigurationSupported()`、`SCALER_MANDATORY_CONCURRENT_STREAM_COMBINATIONS`（[AOSP](https://source.android.com/docs/core/camera/concurrent-streaming)）。

| Target 1 | Target 2 | 用途 |
|---|---|---|
| YUV / PRIV，s1440p | — | 应用内处理 / 取景分析 |
| JPEG，s1440p | — | 无预览拍照 |
| YUV/PRIV s720p | JPEG s1440p | **标准拍照（我们的照片路径）** |
| YUV/PRIV s720p | YUV/PRIV s1440p | 预览 + 处理 |

`s720p`=1280×720，`s1440p`=1920×1440（或该格式最大尺寸）。并发时 zoom 被限制在 `1×..MAX_DIGITAL_ZOOM`，物理镜头切换不保证；`CameraExtensionSession`（夜景/人像扩展）不支持并发。

### 2.2 CameraX 1.7.0 的并发 API 与硬限制

当前稳定版 **1.7.0（2026-11-18）**（[release notes](https://developer.android.com/jetpack/androidx/releases/camera)）。

```kotlin
val provider = ProcessCameraProvider.awaitInstance(context)
val combos: List<List<CameraInfo>> = provider.availableConcurrentCameraInfos
val primary   = ConcurrentCamera.SingleCameraConfig(backSelector, backGroup, owner)
val secondary = ConcurrentCamera.SingleCameraConfig(frontSelector, frontGroup, owner)
val cc = provider.bindToLifecycle(listOf(primary, secondary))
```

- 仅支持**双**并发；**每台相机最多 2 个 UseCase**；最大 720p/1440p。
- **非合成模式**：每台相机 `Preview + ImageCapture`（照片走这条），也支持 `Preview + ImageCapture + VideoCapture`（1.5.1 起）。
- **合成模式**：两个 `SingleCameraConfig` 共享同一 `Preview`/`VideoCapture` 实例；仅 `Preview + VideoCapture`，**不支持 `ImageCapture`**。
- `CompositionSettings`：NDC 坐标（-1..1，原点屏幕中心，+Y 向上），`setAlpha`/`setOffset`/`setScale`（负 scale = 镜像），1.7.0 新增 `setZOrder`、`setRoundedCornerRatio`、`setBorderWidthRatio`、`setBorderColor`，并可用 `ConcurrentCamera.setCompositionSettings()` 动态改版式。
- 绑定失败类型：`IllegalArgumentException`（组合不存在）、`UnsupportedOperationException`（设备不支持 / 相机被占用）——**没有**「并发不支持」的专用异常。
- 合成模式下若设置了 `CameraEffect`，`VideoCapture.mirrorMode` 会被忽略。

### 2.3 设备覆盖与真实反例

- 并发能力通过 `android.hardware.camera.concurrent.xml` 按设备声明；**CTS 不强制**（`ConcurrentCameraTest` 只遍历 `getConcurrentCameraIds()` 返回的组合，空集时用例体不执行）。
- 实测覆盖：近 12 万台 Samsung/Xiaomi/OPPO/vivo 样本中约 **23%** 可并发，多数为 Samsung（[STRV](https://www.strv.com/blog/can-we-use-the-front-back-cameras-at-the-same-time-on-android-engineering)）。
- **反例 1**：`getConcurrentCameraIds()` 返回空，但设备实际能同时开前后摄（Galaxy Z Flip、Poco X3 类）→ 不能只靠 ID 集合判断。
- **反例 2**：`getConcurrentCameraIds()` 返回 `{0,1}` 但 HAL 崩溃（Pixel 11 Pro XL，`libgoog_gasd_unifieddetector.so` 重入锁 abort，两台相机同报 `ERROR_CAMERA_DEVICE`）→ 必须运行期看门狗。
- 检测顺序：`PackageManager.FEATURE_CAMERA_CONCURRENT` **且** `availableConcurrentCameraInfos` 中存在 FRONT+BACK 对，**并且**仍然对 `bindToLifecycle` 做失败兜底。

### 2.4 与「逻辑多摄」的区别

`REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA` + `getPhysicalCameraIds()` 是**同侧**多摄融合（广角/超广/长焦共享一个会话），永远给不出前后同拍。不要试图从这条路径拼前后双摄。

---

## 3. 社区方案盘点

| 项目 | 形态 | 做法 | 可借鉴 | 许可 |
|---|---|---|---|---|
| [KomaDroid](https://github.com/takusan23/KomaDroid) | Camera2 + GLES，App | 独立开两台 `CameraDevice` → `SurfaceTexture` → 片元着色器合成 → RGBA `ImageReader` 出 JPEG / `MediaRecorder` 出视频；PiP 可拖动缩放、10-bit HDR | **唯一公开的「照片 + 视频全链路双摄 PiP」实现**，最接近目标 | **Apache-2.0** |
| [Debanshu777/Popp](https://github.com/Debanshu777/Popp) | CameraX 1.6.1 + Compose + Hilt | 双摄实时合成、5 种版式、可拖动 PiP（20–55% 画布宽）、录制中换主次、GLES+MediaCodec 单 MP4、私有相册 | 拖动不触发的重组实现、权限队列 | 未声明（只学架构） |
| [dica168/dualcam](https://github.com/dica168/dualcam) | CameraX 1.5，Pixel 10 Pro XL | 照片：两路 `ImageCapture` 拍后本地合成；视频：两路 `ImageAnalysis(RGBA)` → GL → MediaCodec；明确标注「720p~1440p 是 HAL 限制」 | 与我们结论一致的工程验证 | 未声明 |
| [android/camera-samples · camerax-concurrentcamera](https://github.com/android/camera-samples/tree/main/samples/camerax-concurrentcamera) | 官方样例 | `availableConcurrentCameraInfos` 门控 + 双 `Preview` 绑定 | 官方检测/绑定范式 | Apache-2.0 |
| [google/jetpack-camera-app](https://github.com/google/jetpack-camera-app) | 22 模块 Compose 相机 | `:core:camera` 会话抽象、单流/多流切换、Ultra HDR、宏基准 | **模块边界与 Hilt 接线的第一参考** | Apache-2.0 |
| [GrapheneOS Camera](https://github.com/GrapheneOS/Camera) | Kotlin + CameraX + View | 单模块、无 Compose、纯单摄；隐私姿态 | 拍照状态机、权限流、测试广度 | MIT |
| [c7t/concurrent-camera-repro](https://github.com/c7t/concurrent-camera-repro) | Camera2 最小复现 | 打印特性、并发 ID、帧率与最坏间隔 | 能力探针 + 崩溃取证模板 | 未声明 |
| [adaptive_dual_camera](https://pub.dev/documentation/adaptive_dual_camera/latest/) | Flutter 插件 | 以 `FEATURE_CAMERA_CONCURRENT` 门控、Dart 侧合成 | 「不依赖 `getConcurrentCameraIds()`」的判断依据 | MIT |

**取舍**：KomaDroid（Apache-2.0）是唯一许可清晰、能力最全的参考；Popp/dualcam 无许可证，只作架构参考，不复制代码。

---

## 4. 推荐架构

### 4.1 模块划分（对齐 Jetpack Camera App）

```
app/                  组装、导航、主题、Hilt 图
core/camera/          能力探测、会话编排（单摄/双摄非合成/双摄合成）、看门狗
core/imaging/         EGL/GL 渲染、3D LUT、PiP 合成器、编码
core/style/           风格模型、sidecar 编解码、内置 LUT 资产
core/gallery/         MediaStore 读写、缩略图
feature/capture/      取景、快门、版式切换、手势
feature/styles/       风格选择、调参、.cube 导入
feature/gallery/      相册、再编辑、导出
```

首版单模块 + 上述包分层；`core/imaging` 超过约 2000 行、或需要独立 golden test 时拆模块。

### 4.2 双摄照片管线

```
能力探测 ─┬─ 支持 ──> bind 非合成：后置(Preview+IC) / 前置(Preview+IC)
          │                 └─ 快门 → 并行 capture → 两路 JPEG
          │                        → GL 合成（满幅 + PiP 圆角/描边/阴影）
          │                        → 风格烘焙（同一 shader）
          │                        → MediaStore 写入 + 原图 sidecar
          └─ 不支持 ──> 顺序拍摄（后置→引导翻转→前置）→ 同一合成器
```

- 照片**不走**合成模式（会掉到视频分辨率，且 `ImageCapture` 不支持）。
- 合成器只有一份实现，预览叠加层、照片、视频共用几何与样式常量。
- 前置镜像：预览镜像与 EXIF 镜像（`ImageCapture.Metadata.isReversedHorizontal`）分开配置；`ImageCapture.Builder.setMirrorMode()` 会抛 `UnsupportedOperationException`。

### 4.3 双摄视频管线

合成模式：两个 `SingleCameraConfig` 共享 `Preview` + `VideoCapture`，主画面 `scale=1`，副画面 `scale≈0.3` + 角落 offset + 圆角/描边；拖动/缩放只调 `setCompositionSettings()`。音频单轨（AAC）。

### 4.4 风格管线

```
解码 → 线性化 → 色调曲线 → 色温/色相偏移 → 3D LUT(33³/65³, 四面体插值)
     → 质感（柔肤=局部低通混合 / 光晕=高光 bloom / 底片=抬黑偏色）
     → 颗粒 → 原图按强度混合 → sRGB 输出
```

- **预览**：`CameraEffect(targets = PREVIEW or IMAGE_CAPTURE)` + 自研 `SurfaceProcessor`（GLES3）。`IMAGE_CAPTURE` 不能单独作 target，必须与 `PREVIEW` 一起（这正好符合「所见即所得」）。
- **相册再编辑**：AGSL `RuntimeShader`（API 33+）+ `HardwareRenderer` 离屏渲染，同一份风格参数，两种宿主。
- **语义化近似**：YCbCr 肤色掩膜 + 亮度分区曲线，逼近 Apple「按区域调色」，不做分割模型。
- **数据**：`StyleParams` 存 sidecar JSON；导出时烘焙。

### 4.5 能力矩阵与降级

| 能力 | 探测 | 不支持时 |
|---|---|---|
| 并发双摄 | `FEATURE_CAMERA_CONCURRENT` + `availableConcurrentCameraInfos` 有 FRONT/BACK 对 | 顺序拍摄（引导翻转） |
| 并发分辨率 | `resolutionInfo` / stream 组合 | UI 标注「约 2.7MP」 |
| 实时滤镜 | GLES3 + `CameraEffect` 可用 | 拍照后处理 |
| HDR/Ultra HDR | `ImageCaptureCapabilities` + Feature Group | 灰度开关 |
| 会话稳定 | 帧间隔、`ERROR_CAMERA_DEVICE`、provider 重启 | 自动降级 + 记录设备指纹 |

### 4.6 已确认的格式限制（影响「专业格式」需求）

- **HEIF 不能直接拍**：CameraX `ImageCapture` 无 HEIF 输出格式，需要 JPEG 后经 `androidx.heifwriter.HeifWriter` 转码（多一次解码+编码）。
- **RAW 不是 DNG**：CameraX 给 `RAW_SENSOR` `ImageProxy`，要出 `.dng` 需 `DngCreator` + 缓存的 `TotalCaptureResult`（经 `Camera2Interop` 捕获），按时间戳配对。
- **RAW+JPEG** 是唯一可同时输出的模式，需要两个 `OutputFileOptions`，回调顺序不保证。
- **Ultra HDR** 与「单流模式」互斥；并发场景下能否启用需 `isFeatureGroupSupported()` 实测。

---

## 5. 技术选型

| 维度 | 决定 | 理由 |
|---|---|---|
| 相机 API | CameraX 1.7.0；仅在手动参数/DNG 场景用 `Camera2Interop` V2 | 并发、合成、Compose 取景、物理相机、自动旋转都已内建 |
| UI | Compose + `camera-compose` 的 `CameraXViewfinder` | 1.7 自带捏合变焦、点按对焦、屏幕闪光、流状态回调 |
| 渲染 | GLES3 `SurfaceProcessor`（预览/拍照）+ AGSL（相册再编辑） | 兼容性与效果一致性优先 |
| PiP | 照片＝应用侧 GL 合成；视频＝`CompositionSettings` | 平台能力的唯一正解 |
| 存储 | MediaStore + `IS_PENDING`，`DCIM/UltraCam` | 可见于系统相册，无 WRITE 权限需求 |
| DI | Hilt | 与参考实现一致 |
| minSdk | **33**（Android 13） | 已确认；可无痛使用 AGSL、HEIF、`getConcurrentCameraIds` |

### 版本矩阵（2026-11 现状）

| 组件 | 版本 |
|---|---|
| AGP | 9.5.x（GrapheneOS 在用 9.5.3）；9.6 需 Gradle 9.8.2 |
| Gradle | AGP 9.5 → 9.6.0+ |
| JDK | 17 |
| Kotlin | 2.2.10 起（AGP 9.6 默认 2.4.20） |
| Compose BOM | 2026.11.01 |
| CameraX | 1.7.0（要求 JVM target ≥ 11） |
| Hilt | 2.59.2 |
| compileSdk / targetSdk | 37 / 36 |

> AGP 9 的注意点：Kotlin 已内建，**不要**再 apply `org.jetbrains.kotlin.android`；`android.newDsl=false` 是过渡开关，AGP 10 移除。

---

## 6. 构建与验证环境（实测）

本机为手机上的 proot Ubuntu 24.04 / aarch64：有 JDK 17、kotlinc、node，**无 Android SDK / Gradle**。

实测下载速度（2026-11-29）：

- `dl.google.com` Maven：9–25 KB/s
- `repo1.maven.org`：约 24 KB/s，40s 超时
- GitHub Release：约 27 KB/s

结论：本地 Gradle 首次构建需要数百 MB 依赖，不可行。**构建由用户在本地 Android Studio 完成**；仓库提供：

- `docs/QUICK_START.md`：从零到装机的完整步骤与版本要求。
- `.github/workflows/android.yml`：推送到远端即可云端出 APK（可选通道，不强制使用）。

因为本机无法编译，所有代码交付必须额外注意：**依赖版本显式锁定、API 使用以官方文档为准、不引入需要原生编译的第三方库**；每批改动附「用户侧验证步骤」。

---

## 7. 风险清单

| 风险 | 影响 | 对策 |
|---|---|---|
| 并发覆盖仅约 20–25% | 核心体验只在部分机型成立 | 顺序拍摄降级 + 能力探测 UI |
| 并发照片上限 ~2.7MP | 与「iPhone 级画质」有客观差距 | UI 明示尺寸；顺序模式出全画幅 |
| HAL 崩溃（Pixel 11 先例） | 拍摄中断、黑屏 | 看门狗 + 自动降级 + 设备指纹黑名单 |
| 风格保真度 | 只能「观感接近」 | 自研命名；不做像素级宣称 |
| 双路预览 + GL 发热 | 中端机降频/掉帧 | 热状态降级（`PowerManager.getCurrentThermalStatus()`） |
| 用户本地构建失败 | 无法交付可用产物 | QUICK_START 精确版本 + 提供 CI 兜底 |

---

## 8. 参考资料

- AOSP 并发流：<https://source.android.com/docs/core/camera/concurrent-streaming>
- CameraX 配置（并发相机）：<https://developer.android.com/media/camera/camerax/configuration>
- CameraX 版本说明：<https://developer.android.com/jetpack/androidx/releases/camera>
- CameraX 架构与 JVM target：<https://developer.android.com/media/camera/camerax/architecture>
- CameraEffect / SurfaceProcessor：<https://developer.android.com/reference/androidx/camera/core/CameraEffect>
- CompositionSettings：<https://developer.android.com/reference/kotlin/androidx/camera/core/CompositionSettings>
- ProcessCameraProvider（合成模式不支持 ImageCapture）：<https://developer.android.com/reference/kotlin/androidx/camera/lifecycle/ProcessCameraProvider>
- MediaStore 规范：<https://developer.android.com/training/data-storage/shared/media>
- AGSL：<https://developer.android.com/develop/ui/views/graphics/agsl>
- Apple 摄影风格（iOS 27）：<https://support.apple.com/zh-tw/guide/iphone/iph629d2cd37/27/ios/27>
- 参考实现：<https://github.com/takusan23/KomaDroid>、<https://github.com/Debanshu777/Popp>、<https://github.com/dica168/dualcam>
