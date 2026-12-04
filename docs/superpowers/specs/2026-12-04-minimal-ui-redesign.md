# UltraCam 极简界面重构设计

**状态：已批准（2026-12-04）**

## 1. 意图

服务普通拍照用户。打开应用后，用户先看到取景和照片，随后才看到当前任务需要的工具。页面不靠标语、常驻说明、重复标签或诊断信息解释自身；看不懂的地方改布局和控件位置。

目标同时改善：

- **UX**：减少常态信息，稳定高频动作位置，异常只在发生处说明。
- **DX**：保留现有 typed state 和 feature 边界，减少重复字符串和条件分支。
- **AX**：设计来源、令牌、页面合同和截图矩阵可检索、可生成、可机械核对。

典型用例：用户打开应用，调整一次闪光灯或风格，按快门；随后从最近照片进入详情，按需再编辑或分享。设置与格式说明不占据这条主路径。

## 2. 已确定的产品决定

1. 采用“固定快照 + 生成基础令牌 + 手写 Android 语义组件”。
2. Quetzalcoatl 来源固定为 profile-readme 本地提交 `ef1c139d0d7900e5d175c230d04873ce36234e89`，设计系统 tree `e08476f2e00d3a63790d2c29d8abe52e56b11964`。UltraCam 不写入外部仓库绝对路径。
3. 全应用固定深色。Morning、Dusk、horizon、grain、mask、blur、网页滚动光学与光谱字标不进入 Android。
4. 拍摄页顶部只留 Flash、Settings。Manual、RAW、版式每次只展开一个工具层。
5. 相机权限继续是拍摄入口的硬门槛；保留 Android 可达的拒绝与系统设置恢复逻辑，不扩张为新的导航产品功能，也不在常态页面讲解低概率分支。
6. 照片详情使用固定内联编辑工具坞；只读照片不组合编辑控件。
7. RAW、视频、系统相册位置等范围说明只放设置页。
8. 删除设备能力整页、入口、导航目标和 `feature:capabilities` UI 模块。能力探测与类型继续留在 `core:camera`，只用于真实功能门控和错误裁决。
9. 拍摄页底部为“最近照片缩略图｜快门｜Tools”。Tools 打开 Manual、RAW、Layout；Manual/Layout 展开对应层，RAW 点击即执行并关闭工具层。
10. Settings 保留 Dual capture 与 Watermark，改为无常驻说明的单行开关。

## 3. 方案比较

| 方案 | 做法 | 代价 | 结论 |
|---|---|---|---|
| A 手工 presentation pass | 继续手写 `Qz` 值，只改页面 | 最快；设计来源继续漂移，下一次升级重复人工比对 | 不选 |
| B 固定快照 + 窄生成 + 原生语义 | vendored 完整来源；脚本只生成允许列表基础令牌；主题、语义与组件手写 | 增加一份 mapping、生成器和一致性测试 | **选定** |
| C 独立 Android 设计系统包 | 发布 Maven artifact 给 UltraCam | 当前只有一个 Android 消费者，增加发布和兼容治理 | 不选 |

## 4. 视觉语法

### 4.1 保留

- 纯黑画布；白色为每屏唯一实心主动作。
- Ice 表示 active / automatic / verified / done；Amber 表示 human action / manual / degraded / attention。颜色不能成为唯一信息。
- 1dp 低透明发丝线与留白分组，不用卡片、填色面板或阴影。
- Sora 用于界面，JetBrains Mono 只用于状态、尺寸和计时；中文回落系统字体。
- 动效只改变颜色和透明度，120–180ms；保存 signal 1800ms。Android 原生系统动效不另行仿制。
- 所有可操作目标至少 48dp；焦点、disabled、selected、live region 和角色语义保留。

### 4.2 更新映射

- 页面标题 22sp/28sp，500。
- 主行 17sp/28sp；条件说明 15sp/24sp。
- 控件文字 16sp/24sp，500。
- Mono 元信息 13–14sp/18–20sp，替换 11sp 常态信息。
- 白色主按钮 8dp 圆角；快门继续使用专用圆形。
- Android 继续用 48dp，不照搬 Web 的 44px。
- 不把网页 container、nav 高度、blur 数值和 `ch` 单位换算成 dp。

## 5. 页面设计

### 5.1 Permission

```text
Camera access
Take photos. Processing stays on this phone.

[ Allow camera ]
```

- 删除 kicker、独立隐私脚注和重复状态正文。
- 首次仍由用户点击后再弹系统权限。
- REQUESTING 禁止重复提交。
- DENIED / PERMANENTLY_DENIED 复用同一位置替换一句原因和一个恢复动作；不新增相册或设置旁路。
- 麦克风在录像情境请求，不进入首次相机权限说明。

### 5.2 Capture

```text
[ Flash ]                                      [ Settings ]

                  VIEWFINDER

             abnormal status rail (conditional)

                STYLE RAIL

       [ latest ]       [ shutter ]       [ tools ]

                         Photo · Video

              one open tool layer (optional)
```

- 预览占据最大面积。
- 删除常态分辨率行、`DUAL_READY` 文案、顶部 Gallery、顶部能力入口、常见单后置 RAW plan 标签。
- 顶部仅 Flash 和 Settings。
- 底部固定最近照片缩略图、白色快门、Tools；Photo/Video 稳定置于快门上方。Gallery 只有缩略图这一处入口。
- Tools 展开三项：Manual 打开手动滑杆，Layout 打开四版式，RAW 点击即按现有门控执行拍摄并关闭工具层。Manual 与 Layout 互斥；再次点击 Tools 收起当前层。
- 最近照片使用现有 `MediaStoreGallery.items(limit=1)` 与 `loadThumbnail`：页面 attach 和成功保存后刷新，只缓存一张有界缩略图；查询/解码失败静默回退为 Gallery outline 图标，不显示 loading 或错误文案。语义为“打开相册”并附最近文件名；不新增后台常驻观察器。
- 风格 rail 保持常驻，名称只显示当前/可见选项；不增加教学文案。
- 正常并发状态用稳定几何和非颜色状态语义表达；SEQUENTIAL、SINGLE、NO_CAMERA、busy、错误、部分成功、录像阶段/计时/无声标记保留必要文字。
- 顺序拍摄的翻转说明和继续动作必须保留，它要求用户完成下一步。
- PiP 拖动/缩放、交换主副、四版式、焦点和手动控制行为不改。
- 不在 UI 层复制相机能力布尔值；继续消费 `CaptureSessionState`、`RecordingState`、`SequentialStage` 和 `CompositeLayout`。

### 5.3 Gallery

```text
Photos
────────────────────────
[ img ][ img ][ img ]
[ img ][ img ][ img ]
```

- Header 后直接进入 edge-to-edge 三列网格，图片间只留 hairline。
- 有照片时不显示系统媒体说明、文件名、卡片或装饰。
- 空状态只显示“还没有照片”。媒体位置说明不在此页出现。
- 阻塞加载错误保留 Retry；已有列表刷新失败时保留网格并就地提示。
- 缩略图窗口、取消、24 项缓存和返回刷新合同不改。

### 5.4 Detail

```text
[ Back ]                               [ Share ] [ Delete ]

                       PHOTO

Style rail
Intensity
Layout · Primary

[ Save as new photo ]
```

- 删除泛化标题“照片”。图片是页面主语。
- toolbar 只留 Back、Share、Delete。
- 可编辑时在图片下方组合固定内联工具坞：Style → Intensity → Layout/Primary → Save as new。
- 只读时不组合 Style、Slider、Layout、Swap、Save 节点，只显示“缺少原图，无法再编辑”。Share/Delete 可用。
- load/render/save 错误保留 Retry；delete 错误只 Dismiss；删除确认对话框不改。
- 原图引用、另存、删除最后引用、未保存状态和 resume 合同不改。

### 5.5 Settings

```text
Settings

Capture
Grid                                           [ switch ]
Front and back together                       [ switch ]
Mirror front                                  [ switch ]
Watermark                                     [ switch ]
Keep originals                               [ switch ]
────────────────────────────────────────────────────
Formats
HEIF                                           [ switch ]
Ultra HDR                                      [ switch ]
────────────────────────────────────────────────────
Looks
Import LUT                                          >
────────────────────────────────────────────────────
Storage
Photos · Pictures/UltraCam
RAW & video · DCIM/UltraCam
────────────────────────────────────────────────────
UltraCam 1.0.0 · AGPL-3.0
```

- 使用 full-row toggle + Material Switch；Grid、Dual capture、Mirror front、Watermark、Keep originals 等自解释设置默认单行。
- 只在 disabled、格式冲突或关闭会损失再编辑能力时显示一行短因由。
- 删除设备能力导航行、全局 formats note、About 宣传和重复隐私段。
- 系统媒体范围只在 Storage section 出现。
- LUT 行保留名称和 `.cube · 33³/65³`；删除仍需确认。
- 所有 `SettingsSnapshot` 值和能力门控不改。

### 5.6 Capabilities 删除

- 删除 `feature/capabilities` 页面、Composable、ViewModel/UI state、导航 route、app 依赖和页面测试/截图。
- 不删除 `CameraCapabilityProbe`、`CameraCapabilities`、`CapabilityLevel`、reason code、会话查询或任何功能门控。
- 开发者诊断以代码、日志和 `docs/VERIFICATION.md` 为入口，不放进消费者 UI。

## 6. 设计系统工程结构

1. 用 `ef1c139d...` 的 `Quetzalcoatl design system/` 完整替换 `design/quetzalcoatl/`。
2. `design/quetzalcoatl/SNAPSHOT.md` 记录 source commit、source tree、复制范围、规范化 manifest/archive hash、字体 hash/license 和 Android mapping revision。
3. 新增 `tools/generate_qz_compose.py`：
   - mapping 的每一项指定 source file、selector 和 CSS variable；只读取允许列表；
   - 在指定作用域内未知、重复、缺失变量直接失败；Dark/Morning 有意重复的变量不能做全快照唯一断言；
   - Web-only 且未映射的 token 可以存在，mapping 中未消费项不可以存在；
   - 不解析 `.qz-*` 组件类；
   - 输出不含时间戳，保证 byte-identical。
4. 生成 `core/ui/.../theme/generated/GeneratedQzFoundations.kt`，feature 不得直接 import。
5. 手写 `UltraCamTheme` 语义角色与 Android override；每个 override 在 mapping 记录理由。
6. `core:ui` 只提供有行为价值的深组件：StatusSignal、CameraShutter、ModeSelector、StyleStrip、ScreenHeader 及主题化原生 Switch/Slider/Dialog。禁止创建只改名的 `QzBox/QzRow/QzButton` 包装层。
7. WOFF2 来源字体与 Android TTF 分别记录 SHA-256、字重和许可，不要求不同格式字节相等。

## 7. 保持不变的合同

- 相机、渲染、存储、录像、恢复、RAW/HDR/HEIF 实现不重写。
- `CaptureSessionReducer`、`RecordingState`、`shutterPending`、`rebindEnabled`、`SequentialStage` 不改语义。
- `CompositeLayout.PRESET_ORDER` 继续是照片、预览、详情和视频版式单一来源。
- 分辨率文案可从常态 UI 删除，`CaptureResolutionPolicy` 和真实绑定测试保留。
- Gallery 的 visible+prefetch、job 取消和 LRU 上限不改。
- Detail 的 error stage、共享原图和 destructive confirmation 不改。
- Permission 五态保留；删字不删除可达失败处理。
- 权限继续是整应用硬门槛：首次只请求 Camera；首次录像再请求麦克风并沿用通知流程，拒绝麦克风仍可无声录像。DENIED 只提供 Retry，PERMANENTLY_DENIED 提供系统设置。
- 双语资源、TalkBack、48dp、安全区域和 320dp/1.3 字号合同只增强，不削弱。

## 8. 实施顺序

1. 升级设计快照、生成器、mapping、一致性测试。
2. 更新 Theme、Type、Shape、共享组件和 specimen。
3. Permission。
4. Settings；同时删除 Capabilities UI 模块和导航。
5. Gallery。
6. Detail。
7. Capture（最后处理，避免高风险 transient state 与基础组件同时变化）。
8. 清理无引用资源、文档和 API；每批独立提交、编译和审查。

## 9. 验收

### 9.1 来源与静态边界

- 快照 source/tree/hash/font license 可重放。
- `python3 tools/generate_qz_compose.py --check` byte-identical。
- 每个 mapped CSS variable 恰好存在一次；无未消费 mapping。
- feature 不新增 raw color literal，不直接 import generated foundations。
- 不新增 Node、CSS runtime、Web optics 或 Gradle 运行时依赖。

### 9.2 主机行为

- 原有 permission、double shutter、busy/recording locks、sequential continuity、四版式、partial success、shared-original deletion、resume state 测试保留。
- 新增只读 Detail 无 edit semantics、单一工具层、Capabilities route 不存在、Settings 条件说明、Capture 常态删字测试。
- Token 对比度：正文 ≥4.5:1；图标/状态 ≥3:1；目标 ≥48dp；selected 不只靠颜色。
- 截图不做 locale × width × fontScale 全笛卡尔积；保留现有六组对角组合，并为高风险状态增加代表性窄屏。至少覆盖：
  - Permission 3 状态；
  - Capture 常态、顺序翻转、录像、部分成功、亮/暗预览占位；
  - Gallery 有内容/空/错误；
  - Detail 可编辑/只读/删除确认；
  - Settings 默认/unsupported/LUT；
  - 320dp、360dp、412dp，中文/英文，fontScale 1.0/1.3。
- Permission 与共享组件 specimen 放入 `core:ui` 新截图套件；CI、QUICK_START 和 AGENTS 从三组截图更新为四组。
- `testDebugUnitTest lintDebug assembleDebug`、三组截图、`typecheck.py`、`jvm_tests.sh` 通过。

### 9.3 物理设备

- 本批 UI 重构不扩大硬件功能验收；至少复查普通拍照主路径没有被页面重构破坏。
- 户外/暗室 overlay、TalkBack 顺序、CJK 字体回落、单手可达与系统权限返回只能记为物理设备证据。
- 用户已禁止用模拟器替代物理设备结论。

## 10. 非目标与失败标准

- 不增加新相机功能，不重写后端，不引入新的导航框架。
- 不复制 Linear 品牌、Apple 资产、SF Symbols 或 iOS 专属手势。
- 不为了“高级感”缩小字体、目标或对比度。
- 不把所有说明删除后塞进 contentDescription；视觉与语义各自只保留必要信息。
- 不保留已删除页面的死 route、资源、依赖或测试。
- README、AGENTS、ARCHITECTURE、API、QUICK_START、VERIFICATION、CI 镜像和模块数必须同步；历史计划与研究记录保留。
- 不以截图变漂亮作为完成；typed state、行为测试、可访问性和真实构建必须同时通过。
