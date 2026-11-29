# 调研报告：在 Android 上复刻 iPhone 18 的双摄画中画与摄影风格

> 状态：v0 调研基线（2026-11-29）。结论用于驱动 `docs/ARCHITECTURE.md` 与待确认问题清单。
> 所有结论都标注了来源；「未验证」的条目会在正文里明确写出，不含推测性陈述。

---

## 0. 结论先行

1. **双摄画中画必须分两条管线**：照片用「两路 `ImageCapture` 并发拍摄 + 应用侧 GPU 合成」，视频用「CameraX 并发合成模式（`CompositionSettings`）」。CameraX 的合成模式只作用于 `VideoCapture`，不存在「直接拍出一张 PiP JPEG」的官方能力。
2. **分辨率天花板是硬约束**：Android 并发相机由 AOSP 只保证 720p（预览）+ 1440p（拍照）级别的流组合，即并发状态下单张照片约 2.7MP。这是 HAL 能力，不是应用能绕过的。
3. **并发双摄是设备可选能力，不是 Android 通用能力**：`getConcurrentCameraIds()` 为空、或机型只支持前后但 HAL 有缺陷（已有 Pixel 11 Pro XL 崩溃复现）都必须在产品里被当作一等公民处理，必须设计降级路径。
4. **滤镜应当是「非破坏性 + 预览所见即所得」**：iPhone 的摄影风格可事后二次编辑，靠的是保存原图 + 风格元数据。我们的架构应从第一天就存「原图 + 风格参数 sidecar」，导出时才烘焙。
5. **本机（proot Ubuntu/aarch64）不适合跑 Gradle 构建**：实测 dl.google.com Maven 下载约 9–25 KB/s、Maven Central 约 24 KB/s 且超时，Gradle 发行包 + AGP + Kotlin + AndroidX 依赖的量级是数百 MB，本机构建不现实。构建应走远端 CI 或用户自有电脑。

---

## 1. 需求解构：iPhone 18 到底提供了什么

### 1.1 Dual Capture（前后同拍）

- Dual Capture 在 iOS 27 上线，iPhone 17 系列 / iPhone Air / iPhone 18 Pro / iPhone 18 Pro Max / iPhone Duo 支持；**通话场景（FaceTime）翻转摄像头即自动启用**，iOS 27.2 起支持群组 FaceTime（[MacRumors, 2026-10-26](https://www.macrumors.com/2026/10/26/ios-27-2-dual-capture-facetime/)）。
- 社区反馈明确指出：**相机 App 里目前只有视频形态的 Dual Capture，没有「一次快门出一张前后合成照片」**（同文评论区："would also like to see a simple dual photo capture using the camera app instead of the current video only option"）。→ 这恰好是我们要做的差异化点，也是必须在产品定义里讲清楚的地方：我们做的是**照片 + 视频双形态**，比 iPhone 当前形态更完整。
- 硬件侧：iPhone 18 Pro 据发布报道引入可变光圈（[TrustedReviews](https://www.trustedreviews.com/news/the-iphone-18-pro-gets-the-biggest-camera-upgrade-in-years)）。可变光圈属于硬件能力，Android 上只有极少数机型支持，本期不复刻。

### 1.2 摄影风格 3（Photographic Styles 3）

Apple 官方说明（[iOS 27 使用手册 · 摄影风格](https://support.apple.com/zh-tw/guide/iphone/iph629d2cd37/27/ios/27)）：

- 风格会「聪明地调整照片中**不同部分**的特定颜色」，即区域/语义化的调色，而不是全局一个滤镜。
- iPhone 18 Pro 机型新增**质感（Texture）**：柔肤、光晕、底片，以及**底片颗粒（Grain）**。
- 控制维度：预设风格（含「标准」）+ 色調（tone）/ 色温·颜色（warmth·color）二维调色盘 + 强度滑杆；风格 3 额外叠加质感与颗粒。
- **可事后编辑**：在「照片」App 里继续微调；但风格 2/3 需要以 HEIF「高效率」格式拍摄才可后编辑。

→ 工程含义：Apple 的「风格」= 一组可复现的参数（色调曲线 + 局部颜色映射 + 强度 + 质感 + 颗粒），并且**原始像素与风格参数分离存储**。我们照此设计数据模型，就能获得同等甚至更好的可编辑性。

---

## 2. 技术底座：Android 并发双摄的真实边界

### 2.1 平台层（AOSP）

Android 11 起 Camera2 提供（[AOSP: Concurrent camera streaming](https://source.android.com/docs/core/camera/concurrent-streaming)）：

- `CameraManager.getConcurrentCameraIds()`
- `CameraManager.isConcurrentSessionConfigurationSupported()`
- `CameraCharacteristics.SCALER_MANDATORY_CONCURRENT_STREAM_COMBINATIONS`

厂商只要声明并发，就必须保证以下组合：

| 组合 | 保证 |
|---|---|
| YUV / PRIV，s1440p | 应用内处理 / 取景分析 |
| JPEG，s1440p | 无预览拍照 |
| YUV·PRIV s720p + JPEG s1440p | **标准拍照（我们要用的）** |
| YUV·PRIV s720p + YUV·PRIV s1440p | 预览 + 应用内处理 |

`s720p` = 1280×720，`s1440p` = 1920×1440（或该格式的最大尺寸）。**结论：并发拍照的上限是 1920×1440 级别，约 2.7MP。**

AOSP 同时说明了 ISP 资源竞争、`ERROR_MAX_CAMERAS_IN_USE`、并发时必须先 open 两台相机再配置 session、并发下 zoom 只能走 `ZOOM_RATIO` 1x–MAX_DIGITAL_ZOOM 等实现约束。

### 2.2 CameraX 层（推荐直接用）

CameraX 自 1.3 起支持双并发相机，当前稳定版 **1.7.0（2026-11-18）**（[CameraX release notes](https://developer.android.com/jetpack/androidx/releases/camera)）：

- `ProcessCameraProvider.getAvailableConcurrentCameraInfos()` 查可用组合；`bindToLifecycle(listOf(SingleCameraConfig, ...))` 绑定（[配置文档](https://developer.android.com/media/camera/camerax/configuration)）。
- 限制（官方原话）：仅支持**双**并发；**每台相机最多两个 UseCase**；最大分辨率 720p/1440p。
- **非合成模式**：1.6.x 起支持 `Preview + ImageCapture + VideoCapture` 同时绑定，且各相机可独立拿 `ImageCapture` 结果 → **照片走这条**。
- **合成模式（`CompositionSettings`）**：把两路合成一路，用于 PiP/分屏。参数为归一化设备坐标的 `setOffset/ setScale/ setAlpha`，1.7.0 新增动态 `setCompositionSettings()`、`setZOrder()`、`setRoundedCornerRatio()`、`setBorderWidthRatio()/setBorderColor()`；且 1.6.x 起 **`CameraEffect` 可作用于合成输出**。
  → 合成模式的输出接的是 `VideoCapture`（官方示例即 `addUseCase(mVideoCapture)`），**视频走这条**。
- 其它 1.7 相关能力：Compose 原生 `CameraXViewfinder`（捏合变焦、点按对焦、屏幕闪光）、物理相机绑定、`setAutoRotationEnabled`、QHD 录制、MIME/码率/声道控制。
- **Feature Group API（1.5+）**：`GroupableFeature`（`HDR_HLG10`/`FPS_60`/`PREVIEW_STABILIZATION`/`IMAGE_ULTRA_HDR`）+ `CameraInfo.isFeatureGroupSupported()` + `preferredFeatureGroup`，用于「拍前查询组合是否支持」，避免运行期抛 `IllegalArgumentException`（[Android Developers Blog](https://developer.android.com/blog/posts/beyond-single-features-guaranteeing-feature-combinations-with-camera-x-1-5)）。

### 2.3 真实设备与坑

- 并发前后摄是**厂商实现**，不是平台默认。Pixel、部分三星/国产旗舰支持；低端机与部分定制 ROM 压根不声明。产品必须按「支持 / 不支持 / 支持但会崩」三态设计。
- **HAL 崩溃确实存在**：`c7t/concurrent-camera-repro` 记录 Pixel 11 Pro XL 在并发前后流下数秒到数分钟内 camera provider abort（`libgoog_gasd_unifieddetector.so`、Tachyon client 重入锁），两台相机同时报 `ERROR_CAMERA_DEVICE`，而 `getConcurrentCameraIds()` 却返回 `{0,1}`。→ 必须做运行期看门狗 + 自动降级 + 诊断日志。
- 并发下的前置常见只有 640×480 级别（同上复现工程默认 `frontWidth=640`），画中画小窗尚可接受，但主画面绝不能用前置。

---

## 3. 社区方案盘点

| 项目 | 形态 | 做法 | 可借鉴点 | 许可 |
|---|---|---|---|---|
| [Debanshu777/Popp](https://github.com/Debanshu777/Popp) | Kotlin/Compose/CameraX 1.6.1 | 双摄实时合成、5 种版式、可拖动 PiP（20–55% 画布宽）、录制中换主次、GLES + MediaCodec 写单 MP4、私有相册 | **最接近目标形态的参考实现**；拖动不重组的实现思路；权限队列 | 未声明（只能学习，不能抄代码） |
| [dica168/dualcam](https://github.com/dica168/dualcam) | Kotlin/CameraX 1.5，针对 Pixel 10 Pro XL | 照片：两路 Preview + ImageCapture，拍后本地合成 JPEG；视频：两路 Preview + ImageAnalysis(RGBA) → GL 纹理 → MediaCodec；写明「并发限制 720p~1440p 是 HAL 限制」 | **与我们结论一致的工程验证**；「分别保存」模式 | 未声明 |
| [c7t/concurrent-camera-repro](https://github.com/c7t/concurrent-camera-repro) | Camera2 最小复现 | 打印所有相机特性、并发 ID 集合、帧率与最坏间隔 | 设备能力探针 + HAL 崩溃取证模板 | 未声明 |
| [KomaDroid](https://play.google.com/store/apps/details?id=io.github.takusan23.komadroid)（takusan23） | Android App | 前后摄同拍照片/视频 | 老牌可用的产品化参照 | 见仓库 |
| [Google jetpack-camera-app](https://android.googlesource.com/platform/external/jetpack-camera-app/) | AOSP 官方示例 | CameraX 官方相机 | 架构/生命周期/拍照命名规范 | Apache-2.0 |
| [GrapheneOS Camera](https://github.com/GrapheneOS/Camera) | Kotlin/CameraX/M3 | 隐私向相机 | 最小权限、无广告的工程纪律 | MIT |
| [android/camera-samples](https://github.com/android/camera-samples) | 官方样例 | CameraXAdvanced / Camera2 样例 | 并发、扩展、RAW 的官方示例 | Apache-2.0 |
| [YahiaAngelo/FilmCamera-Android](https://github.com/YahiaAngelo/FilmCamera-Android) | Kotlin/OpenGL | 实时 LUT 胶片模拟相机 | 实时 LUT 渲染管线参考 | 见仓库 |
| [LibreStatic/opencinecam](https://github.com/LibreStatic/opencinecam) | Kotlin/Camera2 | OCLog2/HLG10、手动控制 | 专业相机参数面 | 见仓库 |
| [homm/color-filters-reconstruction](https://github.com/homm/color-filters-reconstruction) | 工具/Python | 用 3D LUT 反推滤镜 | **把「滤镜」还原成 LUT 的方法论** | 见仓库 |

**取舍结论**：没有任何一个开源项目同时满足「照片 PiP + 视频 PiP + 摄影风格 3」；Popp 与 dualcam 分别在两条管线上给了可用的工程验证，二者都无许可证，因此**只借鉴架构与坑，不复制代码**。

---

## 4. 推荐架构

### 4.1 模块划分

```
app/                      # 组装、导航、主题、DI
core/camera/              # 能力探测、单/双摄会话编排、降级策略、看门狗
core/imaging/             # GLES 渲染管线、3D LUT、PiP 合成器、EXIF、编码
core/gallery/             # MediaStore 读写、缩略图
core/style/               # 风格模型、参数编解码、sidecar 持久化
feature/capture/          # 相机界面（Compose）
feature/styles/           # 风格选择/调参/导入
feature/gallery/          # 相册与再编辑
```

首版可以是单模块 + 上述包分层，等到 `core/imaging` 的 GL 代码稳定后再拆模块（拆分标准写进 ARCHITECTURE.md）。

### 4.2 双摄照片管线（核心）

```
能力探测 ──┬─ 支持并发 ──> 绑定 F/B 各 (Preview + ImageCapture)
           │                     │
           │                     └─ 快门 → 并行 capture 两路（协程 + suspendCancellableCoroutine）
           │                                   → GPU 合成（后置满幅 + 前置 PiP 圆角/描边/阴影）
           │                                   → 套用风格（同一 shader，与预览一致）
           │                                   → JPEG 编码 → MediaStore
           │                                   → 原图 + 风格 sidecar 入库（可再编辑）
           └─ 不支持/崩溃 ──> 顺序拍摄两段（引导翻转）→ 同一合成器 → 同格式产物
```

关键决策点：

- **照片不走合成模式**：合成模式输出绑定 `VideoCapture`，用它抽帧会掉到视频分辨率；走两路 `ImageCapture` 才能吃满 1440p 上限。
- **合成器单一实现**：预览叠加层、照片合成、视频合成共用同一套几何/样式常量，保证「所见即所得」。
- **前置镜像**：`Preview.setMirrorMode()` 与拍照镜像要分开处理（镜像与否是 UX 决策，默认预览镜像、成片不镜像或反之，需产品确认）。

### 4.3 双摄视频管线

`CompositionSettings` 直接做 PiP：主画面 scale=(1,1)，副画面 scale≈(0.35,0.35)、offset 到角落，`setRoundedCornerRatio` 圆角、`setBorderWidthRatio` 描边。拖动/缩放时只更新 `setCompositionSettings()`，不重建会话。录制用 CameraX `Recorder`（H.264/HEVC + AAC）。

### 4.4 风格/滤镜管线

- **实时**：CameraX `CameraEffect` + `SurfaceProcessor`（OpenGL ES 3.0），作用于 `Preview` 与 `ImageCapture`，保证预览=成片；合成模式下作用于合成输出。
- **算法**：33³ 3D LUT（四面体插值）+ 色调曲线 + 色相/饱和度分区 + 颗粒 + 暗角，按「强度」混合回原图。
- **语义化近似**：Apple 的「按区域调色」用低成本近似——YCbCr 肤色掩膜（保护肤色不被染色）+ 亮度分区曲线（高光/中间调/阴影分别处理）。不做重模型的语义分割，理由是实时性与功耗。
- **数据模型**（对齐 iOS 可再编辑）：`StyleParams(tone, warmth, intensity, texture, grain, lutId)` 存 sidecar JSON，原图（HEIF/JPEG）与参数分离；导出时烘焙，编辑时重渲染。
- **格式**：默认 HEIF（API 30+ 支持），可选 JPEG；风格 2/3 的「可再编辑」语义要求保留原图，这一点与 Apple 一致。

### 4.5 能力矩阵与降级

| 能力 | 探测方式 | 不支持时 |
|---|---|---|
| 并发双摄 | `getAvailableConcurrentCameraInfos()` 含 FRONT+BACK | 顺序拍摄合成 / 关闭双摄入口 |
| 并发分辨率 | 探测 stream 组合 | UI 标注「约 2.7MP」 |
| 实时滤镜 | GLES3 支持 + `CameraEffect` 可用 | 退化为拍照后处理 |
| HDR/Ultra HDR | Feature Group API | 灰度开关 |
| 稳定并发 | 运行期 watchdog（连续 N 帧掉帧 / `ERROR_CAMERA_DEVICE`） | 自动切顺序模式并提示 |

---

## 5. 关键技术选型对比

| 维度 | 方案 A（推荐） | 方案 B | 结论 |
|---|---|---|---|
| 相机 API | CameraX 1.7 | Camera2 手写 | A：并发/合成/物理相机/Compose 取景都已内建；B 只在需要私有 HAL 能力时才下探 |
| UI | Compose + `CameraXViewfinder` | XML + PreviewView | A：1.7 的取景器已带手势与屏幕闪光 |
| 渲染 | GLES3 `SurfaceProcessor` | AGSL `RuntimeShader` | A 兼容性最好；AGSL 仅在 API 33+ 且需要动态 shader 时叠加使用 |
| 合成 | 应用侧 GL 合成（照片）+ `CompositionSettings`（视频） | 全部自绘 | 照片必须应用侧；视频用官方合成省一条编码链路 |
| 存储 | MediaStore（`DCIM/UltraCam`） | 应用私有目录 | A：可见于系统相册；私有目录仅用于 sidecar/草稿 |
| DI | Hilt | 手写 | 与 Popp 等参考实现一致，规模合适 |

---

## 6. 构建与验证环境（实测）

本机为 Android 手机上的 proot Ubuntu 24.04 / aarch64，已有 JDK 17、kotlinc、node，**没有 Android SDK / Gradle**。

实测网络（2026-11-29）：

- `dl.google.com` Maven：约 **9–25 KB/s**（40s 只下到 360KB / 987KB）
- `repo1.maven.org`：约 **24 KB/s** 且 40s 超时
- GitHub Release：约 **30 KB/s**

结论：本机装 Gradle 发行包（~130MB）+ AGP + Kotlin 编译器 + AndroidX 依赖（数百 MB）不可行（数小时且极易失败）。aarch64 版 SDK 工具链存在（[lzhiyong/android-sdk-tools](https://github.com/lzhiyong/android-sdk-tools) 36.0.0 提供 aarch64 的 aapt2/d8 等），但依赖下载仍是瓶颈。

→ 推荐：**远端 CI 构建**（GitHub Actions `assembleDebug` → 下载 APK → 装到本机验收），或用户自有电脑用 Android Studio 构建。本仓库同时提供 CI workflow 与本机构建脚本说明。

---

## 7. 风险清单

1. **设备覆盖**：并发双摄不保证可用；核心体验可能只在部分机型成立。
2. **分辨率**：并发照片上限 ~2.7MP，与「iPhone 级画质」存在客观差距，需要在产品表述与 UI 上坦诚标注。
3. **HAL 稳定性**：已有 Pixel 11 并发崩溃先例，必须看门狗 + 自动降级 + 日志取证。
4. **风格保真度**：Apple 的风格是 ISP 级语义渲染，我们只能做到「观感接近」，不能声称像素级一致。
5. **合规**：不得分发 Apple 的私有 LUT/参数；只能使用公开资料 + 自建/开源 LUT，并在 UI 上用自有命名。
6. **性能/发热**：双路预览 + GL 效果在中端机上会明显发热降频，需要帧率与分辨率自适应。

---

## 8. 参考资料

- AOSP：<https://source.android.com/docs/core/camera/concurrent-streaming>
- CameraX 配置（并发相机）：<https://developer.android.com/media/camera/camerax/configuration>
- CameraX 版本说明（1.7.0 / 合成模式）：<https://developer.android.com/jetpack/androidx/releases/camera>
- CameraX 1.5 Feature Group：<https://developer.android.com/blog/posts/beyond-single-features-guaranteeing-feature-combinations-with-camera-x-1-5>
- CameraX 双并发相机公告（2024-10）：<https://android-developers.googleblog.com/2024/10/camerax-update-makes-dual-concurrent-camera-easier.html>
- Apple 摄影风格（iOS 27）：<https://support.apple.com/zh-tw/guide/iphone/iph629d2cd37/27/ios/27>
- iOS 27.2 Dual Capture 扩展：<https://www.macrumors.com/2026/10/26/ios-27-2-dual-capture-facetime/>
- 参考实现：<https://github.com/Debanshu777/Popp> · <https://github.com/dica168/dualcam> · <https://github.com/c7t/concurrent-camera-repro>
