# 架构设计（v0 提案）

> 本文档随实现演进；v0 为待人类确认的提案。决策依据见 [RESEARCH.md](RESEARCH.md)。
> 「待决策」章节列出所有需要人类拍板的点，确认后本节会被替换为最终结论。

---

## 1. 设计目标与约束

**目标**：一次快门 / 一次录制的成本内，得到「后置为主、前置为画中画」的成品，并且预览、成片、成片后的再编辑三者观感一致。

**硬约束**（来自平台，不可绕过）：

1. 并发双摄是设备可选能力，AOSP 只保证 720p 预览 + 1440p 拍照级别的并发流。
2. CameraX 合成模式（`CompositionSettings`）输出绑定 `VideoCapture`，照片不能走合成模式。
3. 每台相机在并发会话中最多两个 UseCase。
4. 并发前后摄已出现过 HAL 崩溃（Pixel 11 Pro XL），必须视为常态风险而非异常。

---

## 2. 分层与模块

```
app/                       组装层：Application、导航、主题、DI 图
core/camera/               相机域
  capability/              能力探测与缓存（并发组合、分辨率、Feature Group）
  session/                 会话编排：单摄 / 双摄并发 / 顺序降级
  watchdog/                运行期健康监控与自动降级
  capture/                 拍照：并行双路 capture 编组
core/imaging/              成像域
  gl/                      EGL 环境、SurfaceProcessor、shader
  composite/               画中画合成器（几何/圆角/描边/阴影）
  style/                   风格渲染（LUT + 曲线 + 颗粒）
  encode/                  JPEG/HEIF 编码、EXIF
core/gallery/              相册域：MediaStore、缩略图、删除
core/style/                风格模型、sidecar 编解码、内置风格资产
feature/capture/           相机界面：取景、快门、版式切换、手势
feature/styles/            风格选择、强度调节、LUT 导入
feature/gallery/           相册、再编辑、导出
```

**依赖方向**：`feature/* → core/*`，`core/*` 之间只允许 `camera → imaging`、`imaging → style`、`gallery → style`；`app` 依赖全部。

**首版落地形态**：单 Gradle 模块 `app`，按上面的包名分层；当 `core/imaging` 的 GL 代码超过 ~2000 行或需要被 `feature` 独立测试时，拆成多模块（拆分标准写死在这里，避免争论）。

---

## 3. 双摄拍照管线

```
┌─────────────┐     ┌──────────────────┐     ┌───────────────┐
│ Capability  │────>│ ConcurrentSession│────>│ ParallelCapture│
│  Probe      │     │  (Preview + IC×2)│     │  (await both)  │
└─────────────┘     └──────────────────┘     └───────┬───────┘
        │ 不支持 / 崩溃                              │ Bitmap×2
        v                                            v
┌─────────────┐                              ┌───────────────┐
│ Sequential  │─────────────────────────────>│  Compositor   │
│  (翻转引导)  │                              │ (GL: 主+PiP)   │
└─────────────┘                              └───────┬───────┘
                                                     │
                                             ┌───────v───────┐
                                             │  StyleEngine  │
                                             │ (与预览同参)   │
                                             └───────┬───────┘
                                                     │
                                        ┌────────────v────────────┐
                                        │ Encoder → MediaStore    │
                                        │ + sidecar(风格参数)      │
                                        └─────────────────────────┘
```

**不变式**：

- 预览叠加层、照片合成、视频合成共享同一份 `CompositeLayout` 与 `StyleParams` 快照；快门瞬间对二者各取一次快照，保证「看到的」与「拍到的」一致。
- 合成在 GPU 上完成，不落中间文件；全过程不阻塞主线程。
- 任何一步失败都必须产出**可用产物**（至少一张单摄照片），不允许静默丢片。

**分辨率策略**：向 HAL 申请并发组合允许的最大尺寸（目标 1920×1440），前置按实际能力（可能仅 640×480）。UI 明确标注当前拍摄尺寸，不制造画质预期落差。

## 4. 双摄视频管线

单会话：两路 `Preview` + 一个 `VideoCapture`，`ConcurrentCamera` 合成模式 + `CompositionSettings`（主画面 scale=1，副画面 scale≈0.35 + 角落 offset + 圆角/描边）。拖动/缩放只调 `setCompositionSettings()`，不重建会话；主次互换 = 交换两者 scale/offset/zOrder。

录音：CameraX `Recorder`（AAC），默认不混入两路音频（单麦克风）。

## 5. 风格系统

**模型**（对齐 iOS 的可再编辑语义）：

```kotlin
data class StyleParams(
    val presetId: String,      // 内置风格 id，或 "custom"
    val tone: Float,           // -1..1  色调
    val warmth: Float,         // -1..1  色温/颜色
    val intensity: Float,      // 0..1   强度
    val texture: Texture?,     // SOFT_SKIN / GLOW / FILM / null
    val grain: Float,          // 0..1
    val lutId: String?,        // 可选外部 .cube
)
```

**渲染顺序**：解码 → 色调曲线 → 色温/色相偏移 → 3D LUT → 质感（柔肤=局部低通混合 / 光晕=高光 bloom / 底片=抬黑+轻微偏色）→ 颗粒 → 强度混合 → 输出。

**语义化近似**：用 YCbCr 肤色掩膜保护肤色、亮度分区分别调整高光/中间调/阴影，逼近 Apple「按区域调色」的观感，但不引入分割模型（实时性与功耗优先）。

**非破坏性**：原图 + `sidecar.json`（`StyleParams` + `CompositeLayout`）同时入库；相册里的「再编辑」只改 sidecar，导出时才烘焙。导出默认 HEIF（API 30+），可选 JPEG。

## 6. 能力探测与降级

| 探测项 | 来源 | 用途 |
|---|---|---|
| 并发组合 | `getAvailableConcurrentCameraInfos()` | 是否展示双摄入口 |
| 并发流尺寸 | `StreamConfigurationMap` / CameraX 解析 | UI 标注、Shutter 尺寸 |
| Feature Group | `CameraInfo.isFeatureGroupSupported()` | HDR/60fps 等开关灰度 |
| GLES 版本 | `ActivityManager.deviceConfigurationInfo` | 实时滤镜可用性 |
| 运行期健康 | 帧间隔、`ERROR_CAMERA_DEVICE`、provider 重启 | 自动降级 |

**降级阶梯**（从上到下逐级回退，任一级可用即停）：

1. 双摄并发 + 实时风格
2. 双摄并发 + 仅拍照后处理风格
3. 顺序拍摄合成（引导翻转，2 次快门）
4. 单摄 + 明确提示「本机不支持前后同拍」

降级发生时必须：Toast/Snackbar 说明原因、写诊断日志、记住本次选择（同会话不反复试探）。

## 7. 线程与生命周期

- 相机操作统一在 CameraX 的 executor；GL 渲染自带 EGL 线程；编码在 `Dispatchers.Default` 的受控池（并发度 = 1，避免多张大图 OOM）。
- `ViewModel` 持有会话状态，`LifecycleOwner` 用 `LocalLifecycleOwner`；页面切换必须显式 `unbindAll()`，避免相机被占。
- 进程被杀后恢复：以 MediaStore 中的半成品 + sidecar 状态判定，未完成项标记为「待完成」而非丢弃。

## 8. 错误处理

- 硬失败（权限拒绝、无相机、并发绑定抛 `IllegalArgumentException`）→ 面向用户的明确说明 + 可操作建议。
- 软失败（对焦失败、单帧掉帧）→ 不打断拍摄。
- HAL 崩溃（`ERROR_CAMERA_DEVICE` / provider 重启）→ watchdog 捕获 → 自动切降级阶梯下一级 → 记录设备指纹用于后续黑名单。
- 不做静默兜底：不允许「拍失败但仍显示成功」。

## 9. 构建与验证

- 开发者环境为手机 proot（aarch64），实测依赖下载 9–30 KB/s，无法本地跑 Gradle。
- 构建：GitHub Actions（`assembleDebug` / `assembleRelease`），产物上传 artifact；本机下载 APK 安装验收。
- 验证分三层：单元测试（风格参数编解码、布局几何、降级决策状态机）、仪器测试（相机能力探针在真机的输出快照）、人工验收（真机拍摄样张对比）。
- 每次改动必须更新文档 + 本地提交（见 AGENTS.md §3、§5）。

## 10. 待决策（人类确认后固化为结论）

1. 目标设备范围与重点验证机型。
2. 双摄照片产物形态（合成 / 合成+原图 / 是否可事后重排）。
3. PiP 版式集合与交互（拖动、缩放、主次互换、模板）。
4. 是否首版包含双摄录像。
5. 风格数量与是否支持 `.cube` 导入。
6. 风格参数来源与合规边界。
7. 滤镜是否实时作用于预览。
8. 技术栈确认（Compose + CameraX 1.7 + Hilt）。
9. minSdk 选择。
10. 无并发设备时的降级策略。
11. 构建与分发方式。
12. 代码托管与推送授权。
13. 仓库署名身份。
14. 界面语言与视觉方向。
15. 是否涉 Docker（AGENTS.md 要求确认）。
16. 首版 MVP 的边界。
