# 架构设计

> v2（2026-11-29，随 M1–M7 实现回填）。依据见 [RESEARCH.md](RESEARCH.md)。「已确认决策」由人类在需求确认轮拍板；v2 只记录实现期被迫调整的三处，并写明原因。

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
| 3 | 版式 | 角落小窗（可拖动/缩放/换主次）、上下/左右分屏、圆角描边阴影、预设模板 |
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
| 16 | 去掉 Hilt，改显式依赖图 `AppGraph` | 单模块应用只有 11 个单例；Hilt 需要 KSP + Gradle 插件，与 Compose 编译器、AGP 的版本三角是本项目最不可控的构建风险。手写图零插件、可读、启动更快，代价只是多写 30 行。 |
| 17 | 合成与调色统一走 CPU 像素管线，不用 OpenGL | 一台设备上 GPU 路径失败就整条链路失败；而 CPU 路径与风格缩略图、相册再编辑**共用同一份像素运算**，「预览/成片/再编辑」观感天然一致。实测 300 万像素单次成片约 1–2 秒，可接受；优化手段（多线程分块、原地处理）留在需要时再做。 |
| 18 | 取景实时风格用 RenderEffect 色彩矩阵近似，不用 `CameraEffect` + SurfaceProcessor | CameraX 1.7 的 `CameraEffect` 构造函数是 `@RestrictTo(LIBRARY_GROUP)`，第三方无法实现自己的 SurfaceProcessor 效果；`HeifWriter` 也是系统接口。两条路都只能绕开，见 §6。 |

---

## 3. 分层与模块

```
app/                       组装层：Application、导航、主题、依赖图 AppGraph
core/camera/               能力探测、会话编排（单摄 / 双摄非合成 / 双摄合成）、看门狗
core/imaging/              EGL、SurfaceProcessor、PiP 合成器、编码
core/style/                风格模型、sidecar 编解码、内置 LUT/曲线资产
core/gallery/              MediaStore 读写、缩略图、删除
feature/capture/           取景、快门、版式切换、手势
feature/styles/            风格选择、调参、.cube 导入
feature/gallery/           相册、再编辑、导出
```

**依赖方向**：`feature/* → core/*`；`core/imaging → core/style`；`core/camera` 不依赖任何 `feature`。`app` 依赖全部。

**落地形态**：首版单 Gradle 模块 `app`，按上述包名分层。拆分触发条件（写死，避免反复讨论）：`core/imaging` 超过 2000 行，或需要独立 golden test，或 `feature/gallery` 需要复用渲染管线做批量导出。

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
│ (翻转引导)   │                              │ GL：满幅 + PiP  │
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

- 预览叠加层、照片合成、视频合成共享同一份 `CompositeLayout` / `StyleParams` 快照；快门瞬间各取一次快照。
- 合成在 CPU（`StyleRasterizer` + `PixelCompositor`）完成，跑在 `Dispatchers.Default`，不落中间文件，不阻塞主线程。
- 任何一步失败都必须产出可用产物（至少一张单摄照片），不允许静默丢片。

**尺寸策略**：向 HAL 申请并发允许的最大尺寸（目标 1920×1440）；前置按实际能力（可能 640×480）。顺序模式下按各自传感器全分辨率拍摄。

## 5. 双摄视频管线

单会话合成模式：两个 `SingleCameraConfig` 共享 `Preview` + `VideoCapture`，`CompositionSettings` 控制 PiP。拖动/缩放只调 `setCompositionSettings()`，不重建会话；主次互换 = 交换 scale/offset/zOrder。音频单轨 AAC。

## 6. 风格系统

```kotlin
data class StyleParams(
    val presetId: String,      // 内置风格 id 或 "custom"
    val tone: Float,           // -1..1 色调
    val warmth: Float,         // -1..1 色温/颜色
    val intensity: Float,      // 0..1 强度
    val texture: Texture?,     // SOFT_SKIN / GLOW / FILM
    val grain: Float,          // 0..1
    val lutId: String?,        // 可选 .cube
)
```

**渲染顺序**：线性化 → 色调曲线 → 色温/色相 → 3D LUT（33³/65³，四面体插值）→ 质感 → 颗粒 → 按强度混合 → sRGB。

**取景预览**：`View.setRenderEffect(RenderEffect.createColorFilterEffect(ColorMatrixColorFilter))`，矩阵由 `PreviewGrade` 从同一份 `StyleLook` 折算（曲线的中间调斜率并入对比度、黑位偏移并入亮度）。它不包含 3D LUT、质感、颗粒与暗角，所以风格条里每一格都用真实取景帧做一次完整 CPU 渲染，让用户在拍之前看到准确结果。

**相册再编辑**：同一套 CPU 管线按新参数重渲染，复用同一份 `StyleParams` 与 LUT 资产；不再单独维护 AGSL 版本，避免三套实现互相漂移。

**非破坏性**：原图 + `sidecar.json` 一同入库；「再编辑」只改 sidecar，导出时才烘焙。

## 7. 能力探测与降级阶梯

探测：`FEATURE_CAMERA_CONCURRENT` **且** `availableConcurrentCameraInfos` 含 FRONT+BACK 对，**且** `bindToLifecycle` 成功。

降级阶梯（逐级回退，任一级可用即停）：

1. 双摄并发 + 实时风格
2. 双摄并发 + 仅拍照后处理风格
3. 顺序拍摄合成（引导翻转，两次快门）
4. 单摄 + 明确提示「本机不支持前后同拍」

降级必须：说明原因、写诊断日志、同会话内记住选择不反复试探。

## 8. 线程与生命周期

- 相机操作走 CameraX executor；GL 自带 EGL 线程；编码在并发度 1 的受控池（避免大图 OOM）。
- `CameraSession` 持有 `ProcessCameraProvider`（`@ActivityRetainedScoped`），**不放进 ViewModel**；ViewModel 只持设置与风格 id。
- `unbindAll()` 是进程级操作，全局唯一 owner。
- 页面切换必须显式 `unbind()`；相机资源在离开页面时释放。

## 9. 错误处理

- 硬失败（权限拒绝、无相机、并发绑定抛 `IllegalArgumentException`/`UnsupportedOperationException`）→ 明确文案 + 可操作建议。
- 软失败（对焦失败、单帧掉帧）→ 不打断拍摄。
- HAL 崩溃（`ERROR_CAMERA_DEVICE` 4 / provider 重启）→ 看门狗捕获 → 切降级下一级 → 记录设备指纹。
- 禁止「拍失败仍显示成功」。

## 10. 构建与验证

- 构建：用户在本地 Android Studio（AGP 9.5.x / Gradle 9.6+ / JDK 17 / Kotlin 2.2.10+ / Compose BOM 2026.11.01 / CameraX 1.7.0 / compileSdk 37 / minSdk 33）。见 [QUICK_START.md](QUICK_START.md)。
- 可选：`.github/workflows/android.yml` 在远端出 APK。
- 验证分层：单元测试（风格参数编解码、布局几何、降级状态机）→ 真机手动验收（能力探针输出 + 拍摄样张）→ 仪器测试（仅在有设备时）。
- 本机无法编译，因此每次交付必须显式列出「用户侧验证步骤」。

## 11. 路线图

| 阶段 | 内容 | 交付判定 |
|---|---|---|
| M1 骨架 | 工程脚手架、导航、权限、能力探针页 | 已实现 |
| M2 单摄拍照 | Preview + ImageCapture + MediaStore | 已实现 |
| M3 双摄照片 | 并发绑定 + 并行拍摄 + 应用内合成 + 降级 | 已实现 |
| M4 风格系统 | 10 款风格 + 曲线/LUT + 强度/质感/颗粒 | 已实现 |
| M5 相册与再编辑 | 相册、sidecar、原图重渲染 | 已实现 |
| M6 视频 | 合成模式 + 拖动 PiP + 录制 | 已实现 |
| M7 进阶 | RAW(DNG)、Ultra HDR、HEIF、水印、LUT 导入 | 已实现 |

> M3 是「设备能力」风险最高的一步，M1 的能力报告就是为了提前暴露它。
