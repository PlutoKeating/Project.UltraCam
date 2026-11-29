# UltraCam 1.0 发布加固设计

> 日期：2026-11-30
>
> 基线：`ccd53a1`（`main`，工作区干净）
>
> 目标：先完成模块化，再修复全部发布阻塞问题，完成自动化与模拟器验收，产出签名 Release APK；经用户真机验收确认后发布 GitHub Release。

## 1. 意图与成功标准

当前代码已具备完整产品原型，但双摄录像、会话降级、录制生命周期、单路失败回退、相册换主次、RAW/HEIF、能力探测和多项 UI 状态存在确定性缺陷。此次工作要把 UltraCam 从原型推进到可发布状态。

成功标准：

1. 所有 P0 与影响核心承诺的 P1 缺陷有根因修复和回归测试。
2. 代码按职责拆成可独立编译和测试的 Gradle 模块，依赖方向无环。
3. JVM 单测、Android Lint、Debug/Release 构建通过。
4. Compose 语义测试和关键页面截图测试通过；模拟器完成 UI/UX eyeball。
5. 产出使用 UltraCam 专用密钥签名的 Release APK，并通过 `apksigner` 验证。
6. GitHub Release 先保存为 draft；用户完成真机验收并明确确认后才公开。

## 2. 范围

### 2.1 本次包含

- Gradle 模块化与资源归属调整。
- 相机会话、降级、设置重协商、录制状态机与前台录像服务。
- 拍照失败回退和异常边界。
- 相册角色重排、镜像/水印保留、持久化事务与清理。
- RAW 帧配对、HEIF 编码与能力探测。
- 分辨率策略、LUT IO 与大图性能。
- 四种版式预览、视频 PiP/分屏手势、权限流、系统栏、无障碍、本地化。
- 单元测试、Compose 仪器测试、截图测试、CI、签名和发布文档。

### 2.2 本次不包含

- 后端、账号、云同步或网络上传。
- 更换 CameraX 或重写为 OpenGL/EGL 渲染。
- Google Play、F-Droid 发布。
- 在没有真机的情况下宣称完成 HAL、RAW、HDR、HEIF 硬件验收。

## 3. 方案选择

### 方案 A：现有单模块内逐项修复

改动面最小，但相机、渲染、存储、UI 继续耦合，测试边界和回归成本高。不采用。

### 方案 B：先模块化，再修复与测试（采用）

先把现有包迁移为职责模块，保持包名和行为不变；每迁移一组立即编译和测试。模块边界稳定后，再按根因修复并补测试。前期多一次机械迁移，后续修复更小、更可验证。

### 方案 C：借发布机会重写架构

引入 Hilt、多进程、OpenGL 或新相机抽象，改动范围超出当前缺陷，发布风险高。不采用。

## 4. 模块设计

```text
app                         应用组装、导航、AppGraph、MainActivity
core:model                  纯数据与几何，无 Android 依赖
core:style                  风格参数、曲线、矩阵、LUT、像素光栅
core:camera                 CameraX/Camera2、能力探测、会话、前台录像服务、RAW、手动参数
core:render                 JPEG、合成、水印、预览近似、成片管线
core:gallery                sidecar 数据与编解码
core:storage                MediaStore、私有原图、设置、LUT 文件、HEIF
core:ui                     Quetzalcoatl tokens、主题、组件、全部字符串与视觉资源
feature:capture             取景、快门、版式、风格、录制、RAW
feature:gallery             相册、详情、再编辑、分享、删除
feature:settings            设置与 LUT 管理
feature:capabilities        设备能力报告
```

依赖方向：

```text
feature/* -> core/*
core:render -> core:style, core:model, core:gallery
core:storage -> core:camera, core:style, core:gallery, core:model
core:camera -> core:model
core:ui -> core:model
app -> feature/*, core:camera, core:render, core:storage, core:style, core:ui
```

约束：

- 保持现有包名，迁移以文件移动和 Gradle 配置为主，避免无关重命名。
- 所有模块使用 `minSdk 33`、`compileSdk 37`、JDK 17；core 模块统一使用 Android library，避免额外 Kotlin JVM 插件。
- `Shot`、`RawCapturePair`、`LensRole`、`SettingsSnapshot` 等跨模块 DTO 放 `core:model`，避免渲染层反向依赖相机层。
- `CaptureSessionCoordinator` 放 `core:camera`，只依赖 `core:model` 与 `RecordingPersistence` 接口；Service 不反向依赖 `app` 或 feature。
- `RecordingPersistence` 接口定义在 `core:camera`，接收 `.ready` 文件路径、录制元数据与发布账本；`core:storage` 实现，不在相机层把 MP4 读成 `ByteArray`。
- `CapturePersistenceService` 的照片接口接收字节与 sidecar；视频接口接收文件路径。应用启动时由它执行中断录制恢复。
- `RecordingNotificationFactory` 接口定义在 `core:camera`，实现放 `core:ui` 或 `app` 并由 AppGraph 注入，避免 `core:camera -> core:ui`。
- 导航留在 `app`，不迁入 `core:ui`；`feature:capture` 直接依赖 `camera-view`，通过 `CameraPreviewHost` 使用 `PreviewView`。
- Compose 仅用于 `core:ui`、`feature:*` 和 `app`。
- 资源集中到 `core:ui`，功能模块通过 `core:ui.R` 引用，避免反向依赖 `app`；`tools/gen_rstub.py` 同步生成多模块 R 桩。
- `tools/typecheck.py` 与 `tools/jvm_tests.sh` 改为扫描全部模块。
- 每完成一组模块迁移，运行模块级 Gradle 编译、类型检查和 JVM 测试；模块化提交与行为修复提交分开。

## 5. 内部边界调整

### 5.1 CaptureSessionCoordinator

统一持有：

- 用户设置与有效拍摄模式。
- 并发绑定结果与运行时降级状态。
- Watchdog 注册与停止。
- 录制状态：`Idle / Starting / Recording / Finalizing / Error`。
- 前台 `CameraRecordingService` 作为录像 LifecycleOwner；锁屏、切后台和离开拍摄页时继续录制，并显示持续通知。
- `ProcessCameraProvider` 仍由 `CameraSession` 单例持有；Service 不创建第二份 Provider。
- 开录顺序：可见前台检查权限 → 启动 Service → `startForeground()` → 绑定录像 → 收到 `VideoRecordEvent.Start` 才进入 Recording。
- 录像使用稳定 `Preview` 实例和 `attachPreviewSurface/detachPreviewSurface`；页面销毁只替换 SurfaceProvider，不 `unbindAll`、不重绑、不停止录像。
- `CameraSession` 的会话 Mutex 覆盖 Controller、RawCapturer、Service 的全部 bind/unbind 操作。
- 录像改用 `FileOutputOptions` 写私有 `.partial`；Finalize 成功后同目录原子 rename 为 `.ready`，再由持久化服务幂等发布 MediaStore。
- 发布账本记录 `captureId / 文件路径 / 发布状态`，避免“已发布但未清理 `.ready`”造成重复入库；失败保留 `.ready` 供重试。
- Service 使用 `START_NOT_STICKY`；进程死亡不自动续录。下次启动尝试抢救可播放的 `.partial`，不可播放的移入 `.corrupt` 供诊断和手动清理，不静默删除。
- 用户拒绝通知权限时仍允许前台录像，但接受通知抽屉不可见、仅 Task Manager 可见的平台限制。

CameraController 只执行 CameraX 操作；ViewModel 只消费状态和发送意图。看门狗降级必须更新有效模式，照片降为顺序拍摄；不支持并发或用户关闭双摄时禁用双摄录像入口，单后置录像仍可用。

### 5.2 CapturePersistenceService

统一处理：

- 私有原图与 sidecar 的临时写入、提交和失败回滚。
- 照片字节与 sidecar 的 `IS_PENDING` 发布、失败删除。
- 视频 `.ready` 文件发布、幂等账本与中断录制恢复。
- 无媒体引用的原图清理。
- 另存为时复用原图集合，避免无意义复制。

### 5.3 角色化原图

原图按 `BACK` / `FRONT` 角色保存和读取；换主次时重排输入，而不是只改元数据。sidecar 升级到 v2，保存前置镜像和水印等再编辑必需设置，并保持 v1 兼容。

### 5.4 StyleRepository

LUT 读取改为后台预加载或 `StateFlow` 暴露；Composable 不在 `remember` 中同步读盘。LUT 采样提供无分配路径，仅为柔肤/光晕计算模糊。

### 5.5 格式产物矩阵（提交批准）

CameraX 1.7 的并发 `ImageCapture` 只保证普通 JPEG；双 RAW、双 JPEG/R 必须使用 Camera2 精确 session 能力门控。RAW 与 Ultra HDR 每次快门互斥，HEIF 是导出容器。

| 输出 | 单摄 | 并发双摄 | 顺序双摄 | 风格 / 水印 / 镜像 | 产物语义 |
|---|---|---|---|---|---|
| SDR JPEG | ✅ | ✅ | ✅ | ✅ | 合成成片，应用全部处理 |
| HEIF | 编码器门控 | 编码器门控 | 编码器门控 | ✅ | 从处理后的 Bitmap 编码；首版不承诺 gain-map HDR HEIF |
| RAW DNG | 能力门控 | Camera2 精确门控 | 能力门控 | DNG 保持原始；处理作用于伴随 JPEG/HEIF | 每路一个 DNG + 可选处理版 |
| Ultra HDR JPEG_R | API34+ 能力门控 | Camera2 精确门控 | 能力门控 | 镜像同步 gain map；水印/风格仅在中性 gain map 安全时应用，否则保留 HDR 原片并输出 SDR 处理版 | HDR 原片 + SDR 处理版 |
| MP4 | ✅ | 已验证并发时 ✅ | ❌ | PiP/分屏拖动、缩放、镜像；风格与水印不烘焙 | CameraX 1.7 原生 CompositionSettings 支持动态 PiP 与分屏 |

约束：

- 双 RAW/双 JPEG/R 无法通过设备精确 session 查询时，禁用并发高阶格式；双 RAW 可提供明确标注的顺序双 RAW，双 Ultra HDR 不伪造并发能力。
- 不实现 RAW demosaic，不把风格或水印烧入 DNG。
- 首个版本不实现双摄 HDR 融合后重算 gain map 的单文件管线；保留 HDR 原片并提供 SDR 处理版。
- HeifWriter 1.2 可编码 10-bit HEIC，但公开 API 不提供 gain map；首版不承诺 gain-map HDR HEIF。API36+ `ImageFormat.HEIC_ULTRA_HDR` 仅作为设备直出能力的增强项。
- CameraX 1.7 `CompositionSettings` 支持动态 PiP 与分屏；首版实现两种布局，叠化按 API 能力处理。

## 6. 修复批次

### 批次 0：模块化

- 建立模块与 version catalog。
- 按 `core:model/style/gallery` → `core:camera/render/storage/ui` → `feature:*` → `app` 顺序迁移。
- 更新测试脚本、CI、README、ARCHITECTURE、API 文档。
- 每个迁移提交保持模块级 Gradle 编译、类型检查和 JVM 测试通过。

### 批次 1：核心确定性缺陷

- 修正双摄录像主副 camera ID，照片/视频共用 ID 映射。
- 修正 Watchdog 全相机监听、错误状态处理和有效模式降级。
- 设置变化触发重新协商；关闭双摄明确回到单后置。
- 录制状态机、前台服务与统一 Finalize/Abort；录像中禁用会破坏会话的应用内操作，设备错误时停止并 Finalize，不中途重绑。
- 双路拍照返回全部成功/单路成功/失败组合；单路成功也保存。
- 顺序拍摄第二张失败时保留第一张供重试或落盘。
- 编排层统一异常转换，保留协程取消语义。
- 本批次新增并运行相机 ID、模式/降级、录像状态机、失败组合、通知动作、Surface detach/reattach 不中断、重挂不 unbind/rebind、会话 Mutex 串行化测试。

### 批次 2：数据与格式正确性

- 相册换主次真正交换前后画面。
- 再编辑保留镜像和水印。
- RAW 使用实际 camera ID，并按时间戳配对 CaptureResult；双 RAW 增加 Camera2 精确 session 探测与每路 DNG 输出。
- Ultra HDR 增加 gain map 感知路径；双 JPEG/R 使用 Camera2 精确门控，保留 HDR 原片并输出 SDR 处理版。
- HEIF 使用公开 `HeifWriter` 或等价的可靠编码路径；检查编码器、总超时、EOS 和资源释放。
- 保存失败回滚，清理孤儿原图和 pending 媒体。
- 能力报告区分声明能力与验证能力；并发分辨率、RAW/HDR/HEIF 按真实 API、精确 session 和编码器探测。
- 本批次新增并运行角色重排、sidecar v2、事务回滚、崩溃恢复、格式能力矩阵测试。

### 批次 3：性能与 UI/UX

- 并发与顺序/单摄使用不同分辨率策略；文档只承诺真实实现。
- LUT IO 后台化、JPEG 拷贝后台化、LUT 采样无分配。
- 照片四种版式有真实预览；视频 PiP 与分屏支持拖动/缩放并在开录前同步。
- 快门提交待生效手势；缩略图任务取消或版本化，避免选中态回退。
- 权限说明先于系统请求；区分首次拒绝与永久拒绝；麦克风拒绝可拍照。
- 应用 `safeDrawing` insets，顶栏改为窄屏自适应。
- 图标补 content description，开关/分段/滑杆补语义，触控目标至少 48dp。
- 正文对比度达到 4.5:1；英文环境不再混入中文。
- 删除、LUT 移除增加确认；详情只读时禁用整个编辑区。
- 相册返回刷新、错误重试、缩略图按可见项加载；说明 RAW/视频位于系统相册。
- 本批次新增并运行 Compose 语义、导航、权限、窄屏、字体缩放和关键状态截图测试。

### 批次 4：测试与发布工程

- JVM：相机 ID 映射、模式/降级状态机、失败组合、角色重排、sidecar v2、清理、分辨率策略、LUT 采样等价。
- Compose 仪器：权限、设置、导航、语义、录制冲突操作、关键状态截图。
- Android 仪器：MediaStore pending、前台 Service 生命周期、通知动作、Surface 重挂、录制 Finalize、视频 PiP/分屏输出、RAW/HEIF 能力与编码（设备支持时）。
- 启用 GitHub Actions：单测、Lint、Debug/Release 构建、截图测试；tag 触发签名发布草稿。
- Gradle 从环境变量读取签名配置；keystore 保存在仓库外。
- 更新 README、QUICK_START、ARCHITECTURE、API、VERIFICATION、Release Notes 和隐私说明。

## 7. 验收矩阵

| 层级 | 必须通过 |
|---|---|
| 静态 | 所有模块类型检查；Android Lint 无新增 error |
| JVM | 所有模块 `testDebugUnitTest`；现有 55 项保持通过并新增回归测试 |
| Compose | 关键页面语义与截图测试；320/360/412dp、字体 1.0/1.3、中英文 |
| 模拟器 | 启动、权限、单摄、顺序降级、相册、设置、能力页、双摄入口禁用、UI eyeball |
| 构建 | `assembleDebug`、`assembleRelease` 成功；Release APK 签名验证通过 |
| 真机（用户门控） | 至少一台支持并发和一台仅支持降级的设备；双摄照片/视频、RAW、HDR、HEIF、后台/锁屏持续录像、稳定性与样张；不设耗时和内存硬门槛 |
| 发布 | GitHub Release draft 生成；用户确认真机验收后才公开 |

## 8. 发布与回滚

- 版本保持 `1.0.0` / `versionCode 1`，tag `v1.0.0`。
- 新建 UltraCam 专用 release keystore，RSA 2048，有效期至少 25 年；仓库外备份。
- GitHub Release 资产：签名 APK、SHA-256、Release Notes；首个版本不附 AAB。
- 发布前保留 main 当前提交与签名密钥备份；发布后记录 commit、tag、资产校验值。
- 若真机验收发现 P0/P1，不公开 Release，回到对应修复批次。

## 9. 已确定的工程决定

- 构建与模拟器验收在当前 Linux 工作机执行：JDK 17、Android SDK 37、Build Tools 37、API 34 模拟器和 KVM 均可用；旧文档中“本机不能编译”的说明已过时。
- UltraCam 专用 release keystore 由 Agent 在仓库外生成，保存在 `~/.config/ultracam-release/`，权限 600，并创建第二份本地备份；密码不进入聊天、日志或仓库。
- 用户已授权直接修改 `main`、推送 `v1.0.0` tag、启用 workflow 和创建 GitHub Draft Release；公开发布仍需真机验收后的明确确认。
- CI 是质量门控；若 GitHub token 的 workflow scope 阻塞激活，本地完整验证和签名 APK 仍可完成，但必须在交付中明确记录 CI 未运行。
- 首个 GitHub Release 资产为签名 APK 与 SHA-256；AAB 暂不附带。Release 保持当前不混淆配置以降低首版风险。
- 前台录像新增 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_CAMERA`、`FOREGROUND_SERVICE_MICROPHONE`、`POST_NOTIFICATIONS`；Service 声明 `camera|microphone`，无声录像只使用 camera 类型。
- sidecar v1 缺失的镜像/水印字段使用安全默认值；RAW 时间戳精确配对，LUT 缓存保持 4 项并在后台预热。

## 10. 风险与处理

- **模块迁移暴露 R/资源问题**：分组迁移并频繁编译，包名保持不变。
- **模拟器无法验证相机 HAL**：发布前设置用户真机门控，不把模拟器结果当硬件验收。
- **GitHub token 缺 workflow scope**：先完成本地验证与 Release；CI 激活若被权限阻塞，明确记录，不阻断已验证的 APK 发布。
- **新签名密钥丢失**：仓库外备份并记录恢复位置，不把密码写入仓库或聊天。
- **全分辨率 CPU 渲染内存压力**：保留输出长边限制，文档明确“原图全分辨率、成片有上限”；真机测峰值后调整。

## 11. 产品决策状态

1. **已确认**：后台、锁屏或离开拍摄页时，由前台服务继续录像。
2. **已确认**：无法双摄或用户关闭双摄时，禁用双摄录像入口；单后置录像仍可用。
3. **待批准**：RAW、Ultra HDR、HEIF 按 §5.5 的现实产物矩阵扩展到双摄、风格、水印、镜像；平台不支持的单文件组合不伪造能力。
4. **已确认**：真机性能只验稳定性：无崩溃、无 ANR、无丢片、无永久 pending；不设耗时和内存硬门槛。
5. **待批准**：拒绝通知权限仍允许前台录像；进程死亡不自动续录，但尝试抢救可播放片段并保留损坏片段供诊断。
