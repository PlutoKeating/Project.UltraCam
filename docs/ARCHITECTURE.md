# 架构设计

> 模块边界与运行时管线。平台背景见 [RESEARCH.md](RESEARCH.md)，录像及高级原片的验收条件见[双摄输出设计](superpowers/specs/2026-12-03-dual-output-design.md)。

---

## 1. 设计目标与硬约束

**目标**：一次快门 / 一次录制的成本内，得到「后置为主、前置为画中画」的成品；预览、成片、成片后的再编辑三者观感一致。

**平台硬约束**（不可绕过）：

1. 并发双摄是设备可选能力，AOSP 只保证 720p 预览 + 1440p 拍照级别的并发流。
2. CameraX 合成模式只支持 `Preview + VideoCapture`，**不支持 `ImageCapture`** → 照片必须应用侧合成。
3. 并发会话中每台相机最多 2 个 UseCase。
4. 并发前后摄存在 HAL 崩溃先例（Pixel 11 Pro XL），必须当作常态风险处理。

---

## 2. 已确认决策

| # | 决策 | 结论 |
|---|---|---|
| 1 | 设备范围 | 通用探测 + 重点机型优化；首选验证机型为小米/OPPO/vivo/一加等国产旗舰（确切型号以 M1 能力报告为准）；不支持时降级 |
| 2 | 照片产物 | 合成图 + 后台保留两张原图 + sidecar，可事后重排/换风格 |
| 3 | 版式 | 角落小窗、上下分屏、左右分屏、全幅叠化；可换主次 |
| 4 | 首版范围 | 照片 PiP + 风格 + 相册；录像、手动参数、RAW/HDR/HEIF、水印、LUT 导入均纳入路线 |
| 5 | 风格 | 8–10 款自研风格 + 强度 + 质感（柔肤/光晕/底片）+ 颗粒 + `.cube` 导入 |
| 6 | 参数来源 | 公开资料 + 社区 LUT 近似复刻，自研命名，不逆向 Apple 私有资产 |
| 7 | 滤镜时机 | 预览实时生效 + 保留原图，事后可改 |
| 8 | 技术栈 | Kotlin + Compose + CameraX 1.7；**依赖注入改为显式图 `AppGraph`**（见 2.1） |
| 9 | minSdk | 33（Android 13） |
| 10 | 降级 | 顺序拍摄（后置 → 引导翻转 → 前置 → 合成） |
| 11 | 构建 | 用户本地 Android Studio 构建；仓库提供 QUICK_START 与可选 CI |
| 12 | 托管与许可 | 新建 GitHub 开源仓库，**AGPL-3.0** |
| 13 | 署名 | PlutoKeating <plutokeating@users.noreply.github.com>，禁止 Agent 署名 |
| 14 | 命名 | 项目与仓库名 `Project.UltraCam`；应用显示名 `UltraCam`；包名 `com.ultracam.app`；中英双语 |
| 15 | Docker | 不涉及；AGENTS.md 中相关条款已删除 |

### 2.1 实现期调整（v2 追加）

| # | 调整 | 原因 |
|---|---|---|
| 16 | 去掉 Hilt，改显式依赖图 `AppGraph` | 应用只有十来个进程级单例；Hilt 需要 KSP + Gradle 插件，与 Compose 编译器、AGP 的版本三角是本项目最不可控的构建风险。手写图零插件、可读、启动更快，模块化后仍由 `app` 统一组装。 |
| 17 | 照片合成与调色走 CPU 像素管线 | 风格缩略图与相册再编辑复用照片渲染器；视频版式由独立的 GL 处理器完成。 |
| 18 | 取景调色用 RenderEffect 色彩矩阵近似 | 显示色调趋势；完整 LUT、质感和颗粒留在照片渲染路径。视频的 CameraEffect 负责版式。 |

---

## 3. 分层与模块

```
app/                       组装层：Application、权限入口、导航、AppGraph
core/model/                跨模块 DTO、几何、风格参数、相机模型、设置快照
core/style/                曲线、LUT、风格合成、像素渲染、StyleRepository
core/gallery/              CaptureSidecar v1/v2 与 sidecar 编解码
core/camera/               能力探测、会话编排、拍照/录制、看门狗、RAW/手动控制
core/render/               CPU 合成、ImagePipeline、JPEG、预览近似、水印
core/storage/              设置、角色原图、引用账本、发布事务、MediaStore、LUT 文件、HEIF 导出、启动恢复
core/ui/                   共享资源 R、Quetzalcoatl 主题与 Compose 组件
feature/capture/           取景、快门、风格条、版式、手势、录制、RAW
feature/gallery/           相册、详情、再编辑、分享、删除
feature/settings/          设置开关与 .cube 导入
feature/capabilities/      设备能力报告
```

**依赖方向**：`feature/* → core/*`；`core/*` 不依赖 `feature` 或 `app`。包名保持 `com.ultracam.app.core.*` / `com.ultracam.app.feature.*`，共享 UI 保留 `com.ultracam.app.ui.*` 包名，资源 R 的 namespace 为 `com.ultracam.app.core.ui`。

| 消费方 | 直接项目依赖 |
|---|---|
| `app` | 全部四个 feature；`core:camera`、`core:render`、`core:storage`、`core:style`、`core:ui` |
| `feature:capture` | `core:camera`、`core:render`、`core:storage`、`core:style`、`core:model`、`core:ui`、`core:gallery` |
| `feature:gallery` | `core:render`、`core:storage`、`core:style`、`core:model`、`core:ui`、`core:gallery` |
| `feature:settings` | `core:camera`、`core:storage`、`core:style`、`core:model`、`core:ui` |
| `feature:capabilities` | `core:camera`、`core:model`、`core:ui` |
| `core:render` | `core:model`、`core:style`、`core:gallery` |
| `core:storage` | `core:model`、`core:style`、`core:gallery`、`core:camera`（实现 `RecordingPersistence`；`core:camera` 不反向依赖本模块） |
| `core:camera` / `core:style` / `core:gallery` | `core:model` |
| `core:ui` | `core:model`（通过 `api` 公开 Compose 组件使用的模型类型） |
| `core:model` | 无业务项目依赖 |

**落地形态**：12 个 Gradle 模块（1 个 app、7 个 core、4 个 feature）。`AppGraph` 只在 `app` 创建进程级单例；feature 的 ViewModel 在 `app` 导航中装配。模块测试随源码归属，`tools/typecheck.py` 与 `tools/jvm_tests.sh` 动态扫描 `app`、`core/*`、`feature/*`，新增模块无需再改脚本。

**相册的端口边界**：`feature:gallery` 用 `GalleryDataSource` 隔离 MediaStore 查询（`items` / `captureIdOf`），用 `ThumbnailSource` 隔离缩略图加载策略。删除只在详情页经 `DetailViewModel` → `MediaStoreGallery.delete` 完成，相册数据源不提供删除入口；生产实现分别包住这两个查询方法与 `loadThumbnail`；ViewModel 只加载 LazyGrid 实际上报的可见区间加预取窗口，离开窗口的加载 job 会取消，单张解码失败只留空位。已完成 Bitmap 进入上限 24 的 LRU 缓存（约一屏 3×5 加预取），淘汰项同步从界面状态移除，避免 400 张列表把几百 MB 位图留在内存。导航返回时由 `GalleryViewModel.onResume()` 刷新（首次加载失败后返回也会重试），详情页 `DetailViewModel.onResume()` 只刷新 captureId/sidecar/原图元数据，不清空预览、选择或保存提示；两者都不允许自动刷新覆盖用户尚未保存的风格或版式。`SkipFirstResumeEffect` 统一了“首次进入不刷新、返回才刷新”的生命周期规则。

## 3.1 照片私有产物、共享原图与崩溃恢复

照片不再按「主图/副图」位置存原图，而是按镜头角色写 `captures/<captureId>/back.jpg` 与 `front.jpg`，sidecar 升级到 v2（`mirrorFront`、`watermarkText`）。v1 数据仍可读取：sidecar 能明确判定 `lensLabel` 时迁移 legacy `primary.jpg`/`secondary.jpg`；v1 单摄只写 `primary.jpg`，`lensLabel=="back"` 迁移为 `back.jpg`，前置/无法判定时保持只读且绝不被恢复当成损坏原图隔离。详情页对无法判定角色的旧目录只读展示，不猜测像素顺序。

发布是事务而不是顺序写文件：

```text
captures/.staging/<captureId>/   （原图 + sidecar）
        │  MediaStore IS_PENDING=0 正好 1 行
        ▼
captures/<captureId>/            （原子 rename，原图 + sidecar）
        │  写 references.json（captureId → originalSetId / mediaUri）
        ▼
captures/references.json         （临时文件 + 原子替换）
```

- 任一步失败都删除本次 pending/published 行与暂存目录；`commit` 因同名目录已存在而失败时只删新行，**旧照片原图不动**。发布与提交在 `NonCancellable` 中完成，取消仍继续向上传播。
- 另存为不复制原图：新 captureId 只写自己的 `sidecar.json` 并通过引用账本指向同一 `originalSetId`。源集合若还没有账本记录（升级前数据/账本丢失），先补登源引用再登记副本，避免删除副本时把仍在相册里的源照片原图当孤儿。删除只在详情页发生：先删除 MediaStore 行，再减引用，计数归零才删除原图目录，并与发布/恢复共用同一把 `photoMutex`；相册栅格本身不提供删除入口。`newCaptureId` 在快门路径只用进程内计数、已发放集合与目录存在性判重，不解析账本 JSON。
- 启动恢复由 `CapturePersistenceService.recoverCaptures()` 执行，只触碰 `Pictures/UltraCam` / `DCIM/UltraCam` 的直接子项与 `captures/`：
  1. 删除崩溃残留 pending 行，`delete` 返回 0 行按失败记录；pending 创建（含 HDR/RAW/HEIF）与恢复共用 `photoMutex`，不会删到正在写入的行；
  2. 已发布 + staged 原图 → 补提交、补账本；
  3. 无媒体行的 staged 事务 → 回滚；
  4. **先**补登已发布但缺账本的照片，**再**释放媒体已删的引用；顺序颠倒会删掉仍被旧副本引用、但自身未登记的源照片原图；
  5. 计数归零才删原图；
  6. 损坏原图整体移入 `captures/.corrupt/`，隔离失败时保留现场；损坏 sidecar 保留并报告；
  7. 单条失败记录 `RECOVERY_FAILED` 后继续，`CancellationException` 继续抛出；
  8. 幂等以 `hasMutations == false` 与文件字节不变为准；损坏 sidecar 诊断可能重复出现。损坏的账本改名保留，本轮不删除任何原图目录。
- HDR 原片先于 SDR 处理版发布，是独立可重试的媒体记录；SDR 事务失败不会删除已发布的 HDR 原片。HDR 原片不挂 captureId，删除 SDR 成片不会联动删除同拍 HDR；它们与 RAW DNG 一样由用户在系统相册中自行管理。

## 4. 双摄拍照管线

```
┌─────────────┐    ┌───────────────────┐    ┌────────────────┐
│ Capability  │──>│ ConcurrentSession  │──>│ ParallelCapture │
│  Probe      │    │ 后置 Preview+IC    │    │  (await both)   │
└─────────────┘    │ 前置 Preview+IC    │    └───────┬────────┘
      │ 不支持      └───────────────────┘            │ 两路 JPEG
      v                                              v
┌─────────────┐                              ┌────────────────┐
│ Sequential  │─────────────────────────────>│   Compositor   │
│ (翻转引导)   │                              │ CPU：满幅 + PiP │
└─────────────┘                              └───────┬────────┘
                                                     │
                                             ┌───────v────────┐
                                             │  StyleEngine   │
                                             │ 与预览同参数     │
                                             └───────┬────────┘
                                                     │
                                        ┌────────────v─────────────┐
                                        │ MediaStore(IS_PENDING)   │
                                        │ + 原图 + sidecar.json    │
                                        └──────────────────────────┘
```

**不变式**：

- 照片与视频使用 `CompositeLayout` 表达同一套版式；照片管线另取 `StyleParams`，视频布局处理器不烘焙照片风格。
- 合成在 CPU（`StyleRasterizer` + `PixelCompositor`）完成，跑在 `Dispatchers.Default`，不落中间文件，不阻塞主线程。
- 任何一步失败都必须产出可用产物（至少一张单摄照片），不允许静默丢片：两路中任一路成功就按单图落盘并说明失败的是哪一路；顺序拍摄第二张失败时保住第一张，单图保存也失败时留在翻转步骤供重试。
- HDR 原片先发布、SDR 处理版后走私有原图事务；SDR 失败不回滚已发布的 HDR 原片，重试复用同一 URI。
- 拍照边界把拍摄/渲染/MediaStore 异常转成界面错误；`CancellationException` 继续抛出，不转成 `Failed`，也不被界面吞掉。

**尺寸策略**：由 `CaptureResolutionPolicy`（`core:model`）唯一裁决。并发每路按 `min(1920/w, 1440/h)` 等比例收进 1920×1440（16:9 得到 1920×1080，绝不改变宽高比），并同时设置匹配的 `AspectRatioStrategy`；单摄与顺序拍摄按各自 `CameraSummary.maxJpegSize` 申请（前置按实际能力，可能 640×480；多后置机型按真实绑定的 camera ID 选摘要），成片再由 `ImagePipeline` 把长边夹到 2560，`JpegIo` 的解码采样保证中间位图长边也不超过该上限。探测数据缺失或无效时回退到 1920×1440。绑定（`openPhoto` / `bindLens`）与取景页顶部标签消费同一份策略结果，因此并发模式不会再显示或申请传感器全尺寸，顺序模式也不会丢掉前置流。

## 5. 双摄视频管线

`CameraController.openVideo` 将探测到的 BACK、FRONT 两个 ID 绑定到同一 `UseCaseGroup`，内含 `Preview`、`VideoCapture<Recorder>` 和同时面向两者的 `DualVideoEffect`。两个 `SingleCameraConfig` 的 `CompositionSettings` 固定把后置放入中间纹理左半区、前置放入右半区。`DualVideoProcessor` 再按照片共用的 `CompositeGeometry` 重取样：小窗、上下分屏、左右分屏或全幅叠化。分屏为每路独立居中裁切，不把压缩后的中间纹理直接送给编码器。处理器输入、输出 Surface 未在绑定时限内就绪则报错。

只有协商允许双摄且未运行时降级时才传入 pair；否则绑定单后置，绕过合成器。双摄开录前可换版式、拖动缩放小窗及交换主次；`updateComposition` 更新处理器的布局快照，不交换物理 ID 或重绑。Service 开录时接收所选布局。STARTING、RECORDING、FINALIZING 期间页面拒绝修改版式与主次，终态后可再改。

录像落盘走消费方定义的 `RecordingPersistence` 端口（`core:camera`），由 `core:storage` 的 `CapturePersistenceService` 实现：CameraX 写私有 `.partial`，Finalize 后同目录原子 rename 为 `.ready`，再以 `UltraCam_<captureId>.mp4` 确定性发布到 `DCIM/UltraCam`。发布账本先写 captureId/capturedAt/hasAudio，成功后再补尺寸与 URI；账本用临时文件原子替换。失败保留 `.ready` 并允许重试，不可播放的 partial 隔离到 `.corrupt` 而不删除；任何路径都不留下永久 `IS_PENDING`，重复发布不会新增 MediaStore 行。进程重启时按账本幂等恢复为 PUBLISHED / READY / CORRUPT。

录像会话属于进程级前台 Service，不属于页面：`RecordingSessionCoordinator` 用 Mutex 串行 start/stop，Finalize 只消费一次；终态编排在协调者自己的作用域中执行，清理走 `NonCancellable`，STARTING 期间的停止只排队、不在 active 前调用 `stopRecording()`；`CameraRecordingService` 先 `startForeground` 再绑定相机，`START_NOT_STICKY`，null intent 不恢复录制，按实际音频权限声明 camera 或 camera|microphone 前台类型。页面 attach/detach 只替换 SurfaceProvider，不 unbind、不停录制；页面 stop 与通知 stop 共用 `stop()` 终态出口。终态先释放 wake lock/通知/相机，再由页面观察 `RecordingState` 用自己的 owner 重开预览，避免把预览挂在正在 `stopSelf()` 的 Service 上。`RecordingStateReducer` 是录像状态的唯一裁决点：自发 Finalize 暂存、`Stop` 时重放；20 秒等待超时进入 `FAILED` 且保留 `.partial` 供恢复扫描接手。界面只读这一份 `RecordingState`，不另起计时器，忙碌或录制中统一禁用会重绑会话的入口。

## 6. 风格系统

```kotlin
data class StyleParams(
    val presetId: String = StylePresets.NATURAL_ID,
    val intensity: Float = 0.85f,   // 0..1
    val tone: Float = 0f,           // -1..1
    val warmth: Float = 0f,         // -1..1
    val grain: Float = 0f,          // 0..1
    val texture: TextureChoice = TextureChoice.FOLLOW_PRESET,
    val lutId: String? = null,      // 可选 .cube
    val lutStrength: Float = 1f,    // 0..1
)
```

**照片渲染顺序**：分离色调 → 颜色矩阵 → 曲线 → 3D LUT（33³/65³，四面体插值）→ 质感 → 暗角 → 颗粒 → 按强度与原片混合。

**取景预览**：`View.setRenderEffect(RenderEffect.createColorFilterEffect(ColorMatrixColorFilter))`，矩阵由 `PreviewGrade` 从同一份 `StyleLook` 折算（曲线的中间调斜率并入对比度、黑位偏移并入亮度）。它不包含 3D LUT、质感、颗粒与暗角，所以风格条里每一格都用真实取景帧做一次完整 CPU 渲染，让用户在拍之前看到准确结果。

**加载边界**：拍摄页在 IO 上刷新风格索引。`StyleRepository.preload` 在后台读取并解析选中、可见及下一项的 LUT，页面窗口最多保留 4 项。窗口变化会取消旧任务；Compose 只读取 `CaptureUiState.loadedLuts`。预加载不改变实时预览的矩阵算法。

**相册再编辑**：同一套 CPU 管线按新参数重渲染，复用同一份 `StyleParams` 与 LUT 资产；不再单独维护 AGSL 版本，避免三套实现互相漂移。

**非破坏性**：原图 + `sidecar.json` 一同入库；「再编辑」只改 sidecar，导出时才烘焙。

## 7. 能力探测与降级阶梯

探测：`FEATURE_CAMERA_CONCURRENT` **且** `availableConcurrentCameraInfos` 含 FRONT+BACK 对，**且** 两个真实相机 ID 均可转换、非空、非 `unknown` 且不相同，**且** `bindToLifecycle` 成功。用户关闭双摄时直接选择 `SINGLE_BACK`。

降级阶梯（逐级回退，任一级可用即停）：

1. 双摄并发 + 实时风格
2. 双摄并发 + 仅拍照后处理风格
3. 顺序拍摄合成（引导翻转，两次快门）
4. 单摄 + 明确提示「本机不支持前后同拍」

降级必须：说明原因、写诊断日志、同会话内记住选择不反复试探。`CaptureSessionReducer` 是有效会话状态的唯一裁决点：绑定失败或看门狗报错都会设置持久 `runtimeDegraded`，之后重新协商、切换照片/视频都只按当前能力退到 `SEQUENTIAL` 或 `SINGLE_BACK`，不再尝试 `CONCURRENT`；fallback 再失败直接显示错误。看门狗观察本会话绑定的全部物理 `CameraInfo.cameraState`，由 `WatchdogPolicy` 判定是否有已关闭且带原因的相机；录制中降级只走停止/Finalize，不中途重绑。

**格式能力矩阵**：`CameraCapabilities.formats` 区分声明、配置通过、未验证及不支持。Camera2 的 `isConcurrentSessionConfigurationSupported` 自 API 30 提供；应用 minSdk 33，因此 RAW 无需等待 API 35，JPEG_R 仍需 API 34+。后置与前置 ID、输出格式、每路尺寸和 Surface 必须成对获准；两个单摄声明或普通 JPEG 绑定均不能打开双路高级原片。RAW 和 HDR 分开查询、分开拍摄。

| 输出 | 单摄 | 并发双摄 | 顺序双摄 | 处理与产物 |
|---|---|---|---|---|
| SDR JPEG | 支持 | 支持 | 支持 | 应用风格/水印/镜像；可再编辑事务 |
| HEIF | 编码器+解码器门控 | 同左 | 同左 | 从处理后 Bitmap 编码；首版不承诺 gain-map HDR HEIF |
| RAW DNG | 默认后置支持 RAW | 整对 RAW_SENSOR 输出通过查询 | 按能力回退 | 每路精确匹配本镜头的传感器时间戳与元数据再生成 DNG |
| Ultra HDR JPEG_R | API 34+ 且角色声明 | API 34+、整对 JPEG_R 输出通过查询 | 主次按角色门控 | 逐路实测增益图后发布 HDR 原片；可解码基础图参与独立 SDR 输出 |
| MP4 | 单后置，不合成 | 双摄绑定且效果 Surface 就绪 | 不支持顺序录像 | 两路合为一条视频，支持全部四种版式 |

高级原片快门先停看门狗，由 `CameraHandoff` 在同一相机租约内解绑 CameraX 并等待旧相机关闭，再交给 Camera2。两台设备都打开后才配置会话，两边都配置好才提交请求，然后按角色等待结果。`ConcurrentStillCapture.capture(..., onFramesReady)` 在设备关闭等待前最多交付一次非空、已解绑回调的帧快照，消费方用独立 job 持久化；关闭未确认时进程级栅栏继续阻止下一次打开。只有没有请求获准且关闭已确认（`canFallback`）时，RAW 才走顺序路径、HDR 才回普通双摄 JPEG。已有请求获准时不补拍：保留成功原片，分别报告缺帧、缺增益图或保存失败。HDR 仅返回一张可解码基础图时，SDR 只保存该路。页面 token 保证只由仍附着的当前页面恢复取景。

## 8. 线程与生命周期

- 相机操作走 CameraX executor；CPU 像素运算走 `Dispatchers.Default`；编码在并发度 1 的受控池（避免大图 OOM）。
- CameraX 静态 JPEG 回调使用可注入的调度器（默认 `Dispatchers.IO`）提供的 executor，在回调内复制字节并关闭 `ImageProxy`。即使请求取消后才收到图像，也会关闭而不复制。
- 全部 bind/unbind 由 `CameraSession.withLease` 串行化并限定在 `Dispatchers.Main`；provider 初始化用独立 Mutex，避免租约内调用 `provider()` 自锁。`CameraController` 的 `openPhoto/openVideo/bindLens/release` 与 `RawCapturer.captureDng` 都在租约内执行，租约内调用 `releaseLocked()`，禁止嵌套。
- `AppGraph` 持有进程级 `CameraSession`、`CameraHandoff` 与 `ConcurrentStillCapturer`；`CameraSession` 独占 `ProcessCameraProvider`，这些对象**不放进 ViewModel**，feature ViewModel 只编排会话、设置与页面状态。
- `unbindAll()` 是进程级操作，全局唯一 owner 是 `CameraSession` / `CameraController`。
- 页面切换必须显式 `unbind()`；相机资源在离开页面时释放。
- 录制期间是例外：相机归前台 Service 的 coordinator 所有，页面离开只摘 Surface；终态后才由仍附着的页面重开预览。页面上的计时器不存在，elapsed 只来自 coordinator 的 `RecordingState.elapsedNanos`。
- HEIF 导出的 `HeifWriter` 使用进程级、后台优先级（`THREAD_PRIORITY_BACKGROUND`）的单个 `HandlerThread`，由 `HeifExporter` 显式注入 `Builder.setHandler`；不按次创建，也不在 `close()` 后退出。库在未注入 Handler 时会自建 `HeifEncoderThread` 且 `close()` 不退出 looper，按次创建会永久累积线程。

## 9. 错误处理

- 硬失败（权限拒绝、无相机、并发绑定抛 `IllegalArgumentException`/`UnsupportedOperationException`）→ 明确文案 + 可操作建议。
- 软失败（对焦失败、单帧掉帧）→ 不打断拍摄。
- HAL 崩溃（`ERROR_CAMERA_DEVICE` 4 / provider 重启）→ 看门狗捕获 → 切降级下一级 → 记录设备指纹。
- 禁止「拍失败仍显示成功」。

## 10. 构建与验证

- 构建：JDK 17、AGP 9.5.3、Gradle 9.9.3、Kotlin 2.4.21、Compose BOM 2026.11.01、CameraX 1.7.0、compileSdk 37.1 / minSdk 33 / targetSdk 36。见 [QUICK_START.md](QUICK_START.md)。
- 根任务门控：先将 `JAVA_HOME` 指向 JDK 17，再执行 `./gradlew testDebugUnitTest lintDebug assembleDebug`；离线补充检查为 `python3 tools/typecheck.py` 与 `bash tools/jvm_tests.sh`。
- `.github/workflows/android.yml` 在云端运行三个根任务和截图验证；签名密钥保留在维护者设备，发布脚本校验同一提交的 CI 结果、本机 APK 与摘要，再创建草稿。
- 验证分层：Gradle 单元测试与 lint → Compose 截图基线（AGP 9.5 test suites，3 个页面 × 6 种宽度/字号/语言组合）→ 离线类型检查 / 纯 JVM 测试 → 仪器测试（Compose 界面契约、录像状态机、照片恢复与事务，API 34 模拟器为 smoke）→ 真机手动验收（HAL、格式、锁屏、通知栏、来电、低存储）。当前环境与结果见 [VERIFICATION.md](VERIFICATION.md)。模拟器只证明界面、状态投影与文件事务，不替代真机 HAL / 格式 / 稳定性结论。
- 当前双摄输出证据按「实现接线、宿主 JVM、Android MP4、物理设备」分层记录；见 [VERIFICATION.md §20](VERIFICATION.md#20-当前验证状态)。

## 11. 路线图

| 阶段 | 内容 | 交付判定 |
|---|---|---|
| M1 骨架 | 工程脚手架、导航、权限、能力探针页 | 原型已实现，发布加固中 |
| M2 单摄拍照 | Preview + ImageCapture + MediaStore | 原型已实现，发布加固中 |
| M3 双摄照片 | 并发绑定 + 并行拍摄 + 应用内合成 + 降级 | 原型已实现，发布加固中 |
| M4 风格系统 | 10 款风格 + 曲线/LUT + 强度/质感/颗粒 | 原型已实现，发布加固中 |
| M5 相册与再编辑 | 相册、sidecar、原图重渲染 | 原型已实现，发布加固中 |
| M6 视频 | 合成模式 + 拖动 PiP + 录制 | 原型已实现，发布加固中 |
| M7 进阶 | RAW(DNG)、Ultra HDR、HEIF、水印、LUT 导入 | 原型已实现，发布加固中 |

> 双摄录像布局、后台连续性及两路高级原片须按[真机清单](VERIFICATION.md#5-真机验收清单)核对实际媒体文件。
