# 让 UltraCam 用布局取代解释

**UltraCam 应采用“预览与照片为主语、动作按频率分层、异常就地说明”的重构路线，并用 Quetzalcoatl 最新令牌驱动原生 Compose，而不是仿制 Linear 或 Apple 的外观。** 最新设计系统保留黑色默认、Ice/Amber 语义、发丝线与单一白色主操作，真正的更新是字号和触控尺度增大、主按钮圆角从 5px 改为 8px，以及新增显式 Morning 主题与可选 Dusk 光学层；后两者不应自动进入摄影工作区。当前界面的主要问题也不在业务功能，而在展示层把正常状态、诊断信息、重复入口和常驻解释同时放上屏幕。推荐先保持 Capture 与照片 Detail 固定深色，以三层交互把快门、模式、最近照片置于第一层，把风格、版式和手动控制放入一层按需工具区，把设置与能力报告移出取景主层；其余页面以行、留白和发丝线组织，不堆卡片。工程上采用“clean commit 固定快照 → 允许列表生成 Compose 基础令牌 → 手写语义主题与原生组件 → feature 只负责页面编排”的方案，可同时改善 UX、DX 与 AX，且无需修改相机、存储、编辑、权限或能力模型。实施验收必须分成主机可验证的状态、语义、截图、构建证据，以及真机才能验证的 CameraX、户外对比度、TalkBack、系统权限和媒体产物证据。

## 新版放大可读性，但没有改写视觉语法

新版 Quetzalcoatl 不是全面换肤。默认 Dark 的 `#000000` 画布、`#FFFFFF` 主墨色、`#D4D4D4` 正文、`#BAE6FD` Ice、`#E5A03D` Amber、7.5% 白发丝线、Sora/JetBrains Mono 字体、120–180ms 动效和微弱光学上限都保持不变（[上游 colors.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/colors.css)，[上游 optics.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/optics.css)）。上游新增 `tokens/morning.css` 与 `tokens/dusk.css`，并修改规则、排版、尺度和组件文件；Morning 是用户显式选择的暖白主题，不跟随系统，Dusk 是可叠加光学层，橙、棕、紫黑只能出现在背景光学效果中，不能成为状态色（[Morning tokens](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/morning.css)，[Dusk tokens](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/dusk.css)）。更新后的 CSS 仍要求颜色只承担 active/verified/done 与 human/manual/attention 两组语义，符合 UltraCam 现有的状态模型。Android 端应继续让媒体工作区保持黑色，**本轮排除 Dusk、网页 horizon、grain、mask、scroll coupling、backdrop blur、hover 与品牌光谱字标**，因为这些网页技术会污染取景判断并增加合成成本；Compose 应使用 Material 主题与原生交互反馈承接同一意图，而不是逐 CSS 类复刻。Android 官方也建议通过 `MaterialTheme` 定制颜色、字体和形状，并只包装确实需要自定义策略的组件（[Android custom design systems](https://developer.android.com/develop/ui/compose/designsystems/custom)）。

下表是可进入 Android 映射评审的精确差异；网页容器宽度、导航高度和 blur 只记录来源变化，不直接转换为 dp（[上游 typography.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/typography.css)，[上游 scale.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/scale.css)，[上游 components.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/components/components.css)）。

| 项目 | UltraCam 现有快照 | 最新上游工作树 | Compose 裁决 |
|---|---:|---:|---|
| Display | `2.8–4.35rem` | `3–5.5rem` | App 不复制 Hero；仅权限/空状态可用 36sp/44sp |
| Title | `1.75–2.35rem` | `2–2.85rem` | 页面标题统一 22sp/28sp、500 |
| Body | `1rem` | `1.0625rem` | 主行 17sp/28sp；条件说明 15sp/24sp |
| Control | `0.86rem` | `1rem` | 控件文字 16sp/24sp、500 |
| Meta | `0.78rem` | `0.875rem` | Mono 13–14sp/18–20sp，不再使用现有 11sp 默认值 |
| Lead / section measure | `66ch / 72ch` | `58ch / 65ch` | 体现为更短行长，不把 `ch` 带入 Compose |
| Container / nav container | `1180 / 1260px` | `1240 / 1320px` | web-only；Android 依可用窗口约束 |
| Nav height | `74px` | `80px` | 不复制为 app bar 高度，保留系统 insets 与 48dp 目标 |
| Section pad | `7.5rem` | `clamp(6rem,10vw,9rem)` | 页面用 semantic section gap，紧凑屏按约束收敛 |
| Compact section pad | `4.5rem` | `5rem` | 增加呼吸感，不制造空白墙 |
| Cell pad | `1.5rem 1.25rem` | `1.875rem 1.5rem` | 设置/能力行增大内边距并允许换行 |
| Control minimum | 未显式 | `44px` | Android 取官方更严格的 48dp，不降到 44dp（[Compose accessibility defaults](https://developer.android.com/develop/ui/compose/accessibility/api-defaults)） |
| Primary/nav radius | `5px` | `8px` | 白色主按钮 8dp；普通 outline 可保留 6dp；快门继续圆形专用控件 |
| Nav / stage blur | `16 / 20px` | `10 / 6px` | 从 Android 规则中删除 blur 数值，使用不透明 surface |
| Input focus | `1px + 3px offset` | `2px + 3px offset` | Compose 保留明显焦点环，不按像素复制 |
| Feedback | 文档写 1600ms | token/实现为 1800ms | 普通保存 signal 1800ms；关键失败不能只依赖自动消失 |
| Theme | Dark only | Dark default + explicit Morning | 本轮推荐 Dark；Morning 作为单独产品决定，不跟随 OS |
| Optics | Dark horizon | optional Dusk overlay | 本轮不映射到产品令牌 |

当前 Android 映射还有两项已知漂移：`Qz.InkQuiet` 是 `#7B7B7B`，上游实际值是 `#666666`；`HairlineStrong = 0x1F2E2E2E` 没有上游对应项。修复方式不是把低对比色直接用于正文，而是把上游基础值与 UltraCam 的可访问语义角色分层，并对正文/背景组合做 4.5:1 测试；现有 token 单一来源可见于 [`Tokens.kt`](../../core/ui/src/main/java/com/ultracam/app/ui/theme/Tokens.kt)，固定 Dark 映射可见于 [`Theme.kt`](../../core/ui/src/main/java/com/ultracam/app/ui/theme/Theme.kt)。新版自身也存在文档漂移：README 与 components guideline 仍写旧容器、尺寸、圆角和 blur，应以 `tokens/*.css` 与 `components/components.css` 为准。

**现在不能把 `/home/pluto/profile-readme/Quetzalcoatl design system` 直接 vendoring 为“最新版本”。** 研究时上游仓库 HEAD 为 `9ddac9a2ff4140a1cf84d2e6ecf01754c6aac455`，设计系统变更仍未提交；UltraCam 当前快照固定在 `579400a39d497ad2f5a4775b08486a527579f8ca`，并要求整目录不可就地修改（[`SNAPSHOT.md`](../../design/quetzalcoatl/SNAPSHOT.md)）。因此界面方案可以先定稿，实际快照升级必须等待 clean upstream commit，再记录 source commit、UTC 时间、复制范围、规范化 archive SHA-256、字体 hash/license 与 Android mapping revision。这个门禁是可复现性要求，不影响先完成页面信息架构与验收定义。

## 六个页面的问题都来自重复投影

当前功能状态已经集中在 `PermissionUiState`、`CaptureSessionState`、`RecordingState`、`CompositeLayout`、`SettingsSnapshot`、`CameraCapabilities` 和 `DetailUiState` 等类型中；重构不需要重做状态机。界面噪声来自同一事实被文字、图标、标签和说明重复投影：Capture 用 LED、模式、分辨率和常驻 hint 同时描述会话；Gallery 在照片网格外长期解释系统相册；只读 Detail 一边说明不能编辑，一边展示整套禁用编辑器；Settings 把每个清晰标签都扩成两行；Capabilities 把同一个并发结论拆成多行。**删字的对象是重复说明，必须保留的文字是状态改变、失败原因、权限影响、数据后果与恢复动作。** Apple 的反馈原则同样区分被动就地反馈和会造成数据丢失的打断式警告（[Apple HIG Feedback](https://developer.apple.com/design/human-interface-guidelines/feedback)）。

| 页面 | 当前主要噪声 | 布局替代 | 必须保留 |
|---|---|---|---|
| Permission | `Camera · Permission` kicker、标题、状态正文、独立隐私脚注重复争夺层级 | 标题 + 一句“用途/本地处理”合并 rationale + 一个白色主操作；拒绝状态就地替换动作 | 首次不自动弹系统权限；REQUESTING 禁用；可恢复拒绝的 Retry/Settings；永久拒绝的系统设置路径；麦克风可选语义 |
| Capture | 顶部模式/分辨率/五图标、常驻 `DUAL_READY`、底部重复 Gallery、RAW plan 标签与多条状态带 | 预览成为主语；顶部只留 Flash、Manual、Settings；Capabilities 从 Settings 进入；第一层为模式/快门/最近照片，第二层为风格 rail，第三层按需展开版式/手动/RAW | 四版式、主副交换、PiP 手势、焦点、拍照/停止、录像 timer、无声录像、顺序翻转、busy、降级、部分成功、Retry/Dismiss |
| Gallery | 空状态正文、永久系统媒体说明、每次进入都占底部 | header + edge-to-edge 三列发丝线网格；空状态只给一个事实，系统媒体说明只在空/首次教育出现 | 返回、加载、阻塞错误与 Retry、已有网格下的非阻塞刷新错误、缩略图占位与可访问文件标签 |
| Detail | 泛化标题“照片”、图片下整套编辑器、只读时仍展示所有禁用控件 | 图片最大化；back/share/delete 组成轻 toolbar；可编辑时显示固定 inline edit dock；只读时只显示一句缺少原图 | 风格、强度、四版式、主副交换、另存为新照片、分享、删除确认、load/render/save/delete 分阶段错误 |
| Settings | 每个 toggle 的常驻 description、全局格式说明、About 宣传段、重复设备解释 | section label + 单行整行可点 setting + 原生 Switch；只有 disabled/后果状态出现一行短因由；能力报告为导航行 | 所有设置值、HEIF/HDR 能力门控、LUT 导入/尺寸/移除确认、版本与 AGPL、保留原图的再编辑后果 |
| Capabilities | 并发支持、pair、验证、JPEG size 分成相邻重复行，底部长平台科普 | “并发结论”摘要块 + 可展开技术元数据；格式矩阵和相机列表仍用 full-width rows + hairlines | 型号/SDK、Refresh、四级能力、原因码、pair ID/尺寸、实时风格能力、相机列表和“实拍为最终检查”范围说明 |

删除清单应作为审查合同，而不是“尽量简化”的口号。下表给出第一轮可以明确删除、合并或条件化的可见内容；资源只在引用搜索、编译和双语测试通过后删除，typed value 不随视觉文案一起删除。

| 处置 | 精确对象 | 保留信息的落点 |
|---|---|---|
| 删除 | Capture 顶部 Gallery 重复入口 | 底部最近照片入口 |
| 删除 | Capture 常态分辨率行 | Capabilities 的 effective size；保存后保留实际输出尺寸 |
| 隐藏常态 | `CaptureHint.DUAL_READY` 可见文案 | Ice signal + 短模式；`SEQUENTIAL/SINGLE_ONLY/NO_CAMERA` 继续显示 |
| 条件隐藏 | 常见单后置 RAW-plan 标签 | RAW 按钮 `stateDescription`；多文件/顺序计划才显示短说明 |
| 移位 | Capture 顶部 Capabilities | Settings 的“设备能力”导航行 |
| 删除 | Permission kicker | 页面标题 |
| 合并 | Permission 独立 local/no-upload 脚注 | 一句必要 rationale；信任事实保留在授权决策点 |
| 删除 | Gallery 空状态第二句 | “还没有照片”与返回相机路径 |
| 条件显示 | Gallery 永久系统媒体说明 | 空状态或首次教育；不占用常态网格 |
| 删除 | Detail 泛化标题“照片” | 图片本身提供上下文，类似 Notes 不重复对象标题的做法（[Apple HIG Toolbars](https://developer.apple.com/design/human-interface-guidelines/navigation-bars)） |
| 结构删除 | 只读 Detail 的 Style/Intensity/Layout/Swap/Save | 一句“缺少原图，无法再编辑”；Share/Delete 仍在 |
| 删除 | Settings 的 Grid、Watermark 常驻 description | 标签 + Switch 状态 |
| 条件显示 | Dual/Mirror/Keep originals、HEIF/HDR 的说明 | 仅在关闭会损失能力、当前禁用或格式冲突时给短因由 |
| 删除 | Settings 全局 formats note | Gallery 一次性范围说明 + 各行禁用原因 + Capabilities |
| 删除 | Settings About 宣传/隐私段 | Permission 的授权 rationale；About 只留 `UltraCam <version> · AGPL-3.0` |
| 压缩 | LUT 导入说明 | 行内只保留 `.cube · 33³/65³`；格式错误在结果处说明 |
| 合并 | Capabilities 的 pair/verified/JPEG size 多行 chrome | 一个并发摘要块，底层数据完整保留 |
| 压缩 | Capabilities 长平台科普 | “结果来自本机；成功拍摄是最终检查。” |

不能删的内容同样明确：录像阶段、计时与无声标记；顺序拍摄的翻转标题、说明和继续动作；Camera/RAW/HDR 的部分成功事实；失败的是前置还是后置；保存/发布/恢复失败；Retry/Dismiss；删除与 LUT 移除确认；当前格式为何禁用；权限用途与恢复路径。普通“已保存”可以只用 1800ms Ice signal 加 polite live region，**部分保存、失败和需要用户决定的状态必须保留可见文本并可重新找到**。这遵循 Android 对 48dp 目标、内容描述和非颜色单一信号的要求（[Android accessibility](https://developer.android.com/guide/topics/ui/accessibility/apps)）。

## 先例支持三层交互，生成式映射最稳妥

Linear 的更新把主工作区置于视觉中心，减少图标、彩色图标底和无理由分隔，同时保留更弱的结构线；它追求的是权重纪律，不是“元素越小越高级”（[Linear design refresh](https://linear.app/now/behind-the-latest-design-refresh)）。Apple HIG 要求每个元素有存在理由，工具栏只承载当前视图最相关动作；Notes 在内容已提供上下文时不重复对象标题，并把排序、视图、移动、置顶和删除放到对象或上下文动作中（[Apple HIG design principles](https://developer.apple.com/design/human-interface-guidelines/design-principles)，[Apple Notes organization](https://support.apple.com/guide/iphone/organize-in-folders-ipha61270292/26/ios/26)）。UltraCam 可迁移的是“内容先行、稳定位置、渐进披露与就地反馈”，不能复制 SF Symbols、Apple 平台专属手势、Linear 品牌色或桌面端紧凑命中区。

相机先例进一步支持三层模型。Google Jetpack Camera App 将 viewfinder 作为启动即激活的核心，把画幅、闪光、双摄、HDR 等按当前组合放入 quick settings，并让禁用 HDR 控件可以解释原因（[JCA README](https://github.com/google/jetpack-camera-app/blob/main/README.md)）。CameraX 官方要求在绑定前查询特性组合并即时禁用不兼容项，而不是把单项能力错误推广为组合能力（[CameraX feature combinations](https://developer.android.com/blog/posts/beyond-single-features-guaranteeing-feature-combinations-with-camera-x-1-5)）；社区 issue 也记录了不支持并发的设备在同一生命周期绑定前后摄时抛出 `IllegalArgumentException`，说明界面不能先承诺双摄、再把平台限制留到快门后暴露（[android/camera-samples #350](https://github.com/android/camera-samples/issues/350)）。GrapheneOS Camera 以全屏 PreviewView 为画布，底部固定翻转、快门、最近媒体，曝光/缩放面板按上下文显示，大量偏好进入独立设置（[GrapheneOS Camera layout](https://github.com/GrapheneOS/Camera/blob/main/app/src/main/res/layout/activity_main.xml)）。这些先例都支持 UltraCam 的“产物主层 → 当前任务工具层 → 完整设置/诊断层”，同时要求禁用项解释当前组合，而不是笼统宣称整台设备不支持。

有三种真正不同的实施路线。推荐第二种，因为它同时解决界面和设计系统漂移；第一种只适合紧急视觉修剪，第三种只有出现第二个独立 Android 消费者后才值得维护。

| 路线 | 做法 | 优点 | 代价与风险 | 结论 |
|---|---|---|---|---|
| A · 手工 presentation pass | 保持当前快照和 `Qz` 手写值，只改六个 screen、共享组件与资源 | 最少文件、最快看到删字结果；业务风险最低 | 最新 token 仍靠人工同步；`InkQuiet` 漂移继续存在；下一次上游更新重复比对 | 可作为临时原型，不宜成为最终集成 |
| B · 固定快照 + 生成基础令牌 + 原生语义组件 | 等待 clean commit，完整 vendoring；标准库脚本读取允许列表 CSS 变量并生成 Kotlin foundations；Theme/组件手写 | 值可追溯、构建无网络、feature API 原生、升级差异可审；UX/DX/AX 同时收敛 | 增加一个 map、一个脚本和生成检查；需要明确 Android override | **推荐** |
| C · 独立 Android design-system package | 从上游或新仓发布 Maven artifact，UltraCam 版本化消费 | 多 App 共享时一致性强，消费者升级明确 | 发布凭据、SemVer、兼容性、双仓审查与调试成本最高；当前只有一个 Android 消费者 | 暂不采用；出现第二个独立消费者后复议 |

路线 B 不需要 Style Dictionary、Node 或运行时依赖。DTCG 2025.10 证明“平台无关 token 经 translation tool 产生平台产物”是成熟模型，但当前上游没有 DTCG JSON，且该规范是 Community Group report；此时窄允许列表 CSS reader 比引入通用工具更符合仓库规模（[DTCG format](https://www.w3.org/community/reports/design-tokens/CG-FINAL-format-20251028/)，[Style Dictionary](https://github.com/style-dictionary/style-dictionary)）。生成器只读取明确命名的 custom properties，遇到未知语法失败；不解析 `.qz-*` 组件类，也不生成 Compose 控件。这样 `core/ui` 仍是深模块：它拥有令牌、48dp、角色、状态、焦点、live region 和相机专用视觉合同，而不是提供一层只改名字的 `QzBox/QzRow/QzButton`。

## 每页只保留一个主语和一层当前任务

目标行为应按页面直接验收。以下方案保持现有导航目的、动作结果与状态来源，改变的只有同时可见的层级、条件组合和文字长度。

| 页面 | 默认目标状态 | 展开/异常状态 | AX 目标 |
|---|---|---|---|
| Permission | 静态黑色工作区；22–36sp 标题；一句“拍照需要相机权限，照片在本机处理”；一个 48dp+、8dp radius 白色主按钮 | REQUESTING 不重复触发；DENIED 提供重试并保留系统设置次操作；PERMANENTLY_DENIED 主操作改为系统设置；麦克风在用户进入录像/录音情境时再请求 | 系统权限框不在 composition 时自动出现；动作、禁用态与目的有本地化语义；图库/设置不被相机权限墙永久阻断，若现有导航尚不支持则列为独立产品变更 |
| Capture | 预览占最大面积；顶部 Flash/Manual/Settings；底部最近照片、白色快门、Photo/Video；Style rail 稳定居中；正常双摄只用非颜色单一的 signal + 几何身份 | Layout/Manual/RAW 每次只展开一层；Capabilities 从 Settings 进入；顺序翻转使用不透明底部 panel；降级/错误 rail 位于预览下沿；录像显示阶段、timer、silent；保存部分产物列出每一路 | 所有小图形包在 48dp 目标；选中用形状/填充+颜色；layout presets 是 PiP 手势的非手势替代；状态只宣布一次；预览 overlay 在亮/暗画面均有 3:1 图标对比 |
| Gallery | Header 下即三列 edge-to-edge 方格；格间 1dp hairline；无文件名、卡片、阴影；图片自身承担内容层级 | Empty 只显示“还没有照片”；首次/空状态可提示 RAW/视频在系统相册；阻塞错误给 Retry；刷新失败保留已有网格并就地显示 | 每格 button label 继续取 display name；图片 decorative；visible+prefetch 解码与 24 项缓存不变；返回刷新合同不变 |
| Detail | 图片占首屏；toolbar 只留 back/share/delete；可编辑照片在下方显示固定可滚动 dock：Style → intensity → layout/primary；Save as new 是唯一白色主操作 | 只读时完全不 compose 编辑器，只显示“缺少原图，无法再编辑”；load/render/save 错误保留 Retry，delete 错误只 Dismiss；删除继续用 AlertDialog | Preview 使用准确描述；read-only 语义树没有 edit actions；Slider 有 range/setProgress；dialog 宣读后果与 Cancel/Delete |
| Settings | 发丝线 section + 单行 full-row controls；使用 Material 3 Switch 并主题化；About 只留版本/许可 | disabled HEIF/HDR 在本行给原因；关闭 Keep originals 时显示再编辑后果；LUT 显示名称与 `33³/65³`，移除需确认；Device capabilities 为导航行 | 整行 toggleable，状态由原生 Switch 表达；不把删除的视觉说明全部复制到 contentDescription；长值换行而非缩字 |
| Capabilities | 首屏先给“前后同拍：并发 / 顺序 / 仅后置”、RAW/HDR/HEIF 结论；Refresh 在 header；每个结论同时有文字和 signal | 技术详情展开后显示 level、reason、camera ID、pair、effective size、focal lengths；失败只替换对应 section；底部只留本机范围一句 | 13–14sp Mono 可换行；Ice/Amber 不是唯一信息；展开状态、Refresh 与长 reason 均可聚焦和朗读 |

这套页面行为保留的合同不止是“按钮还在”。Capture 必须继续以 `CaptureSessionReducer` 维持运行时降级，以 `RecordingState` 提供唯一计时与终态，以 `SequentialStage/shutterPending/rebindEnabled` 保护第一帧和防止双提交，以 `CompositeLayout.PRESET_ORDER` 统一照片、预览、详情编辑和视频；分辨率文案移走后，`CaptureResolutionPolicy` 及其绑定测试必须原样保留（[`ARCHITECTURE.md`](../ARCHITECTURE.md#4-双摄拍照管线)）。Gallery 必须继续只加载 visible+prefetch、取消离窗 job、把缓存限制在 24，并在返回时刷新而不覆盖 Detail 未保存编辑。Detail 必须继续共享原图引用、另存不覆盖、删除最后引用才清原图、按错误 stage 路由 Retry/Dismiss。Settings 必须继续直接修改 `SettingsSnapshot`；Capabilities 必须保留 `VERIFIED/DECLARED/UNVERIFIED/UNSUPPORTED` 四级语义和稳定 reason code，不能为界面简洁降成 boolean。Permission 必须继续区分 EXPLAIN、REQUESTING、DENIED、PERMANENTLY_DENIED 与 GRANTED，且麦克风拒绝只影响声音。

## 单向生成和分层证据控制交付风险

推荐架构把来源、平台决策和页面行为分成四层。第一层是 `design/quetzalcoatl/` 的不可变完整快照，只从 clean upstream commit 整目录替换；`SNAPSHOT.md` 记录 commit、manifest/hash、scope 和字体许可。第二层是 `core/ui/theme/generated/GeneratedQzFoundations.kt`，由 `tools/generate_qz_compose.py` 从快照中的 allowlist 生成，文件头写 snapshot commit、snapshot manifest hash、mapping hash 与 generator path，不写时间戳。第三层是手写的 UltraCam semantic theme，例如 `contentPrimary`、`contentSupporting`、`statusAutomatic`、`statusNeedsHuman`、`structuralHairline`、`mediaSurface`、`primaryActionShape`；Android override 在 mapping 中写原因并由测试覆盖。第四层是行为丰富的原生组件：`StatusSignal`、`CameraShutter`、`ModeSelector`、`StyleStrip`、`ScreenHeader`、原生 Switch/Slider/Dialog 主题适配。feature 页面只组合这些 API 和现有 typed state，不导入 generated foundations，不把 camera/gallery domain state搬进 `core/ui`。

实现顺序也应保持可审查：先等待并 vendoring clean 快照及来源 hash；再加入 map/generator 和 byte-compare check；随后更新 Theme、Type、shape 与共享组件 specimen；最后按 Permission → Settings/Capabilities → Gallery/Detail → Capture 的顺序做 presentation pass。Capture 放最后，因为它拥有最多高风险 transient state，前面几页可以先验证新令牌、Switch、header、rail 和条件组合。除非多问题错误需要现有结构化字段直接渲染成列表，ViewModel、相机、渲染、存储与持久化模块不应变更；不新增 Gradle 模块、运行时依赖或 Node 工具链。

验收需按证据来源分开，避免把主机截图当作 HAL 或触屏证据。

| 层级 | 可量化通过条件 | 建议命令/证据 |
|---|---|---|
| 主机 · 来源一致性 | 上游 design-system worktree clean；snapshot manifest 与 archive hash 匹配；每个 mapped CSS variable 恰好存在一次；map 无遗漏/未消费项；生成 Kotlin byte-identical；字体 hash/license 匹配 | `python3 tools/generate_qz_compose.py --check`；规范化 `tar ... | sha256sum`；`git diff --exit-code` 检查生成结果 |
| 主机 · token/AX 单测 | Dark 语义正文对背景 ≥4.5:1；图标/状态 ≥3:1；Material role 映射准确；所有交互目标 ≥48dp；selected 不只靠颜色；Slider/Switch/Radio/Button roles 完整 | `./gradlew testDebugUnitTest`；保留并扩展 `ContrastTokenTest` 与语义断言 |
| 主机 · 页面行为 | 现有 permission gate、double shutter、busy/recording locks、sequential continuity、四版式、partial success、shared-original deletion、resume state、双语资源测试全部通过；只更新展示断言 | feature/app 相关 unit 与 Compose tests；不削弱 state/action assertions |
| 主机 · 截图 | 现有 Capture 11、Gallery 6、Detail 3、Settings 6 个基线全部人工 diff；新增 Permission 3、Capabilities 至少 3、Capture flip bright/dark、recording/saved partial、Gallery real thumbnails/empty/error、Detail dialog/read-only、Settings unsupported/LUT 状态；320dp + 1.3 fontScale 无裁切 | `./gradlew :feature:capture:testDebugScreenshotTestDefaultTestSuite :feature:gallery:testDebugScreenshotTestDefaultTestSuite :feature:settings:testDebugScreenshotTestDefaultTestSuite`；为 capabilities/core-ui 新增对应 screenshot task 后纳入 CI |
| 主机 · 静态边界 | `feature/*` 不新增 raw color literals，不直接 import generated foundations；不新增 web optics、CSS runtime 或 Node 依赖；只读 Detail 不存在 edit semantics | ratcheted grep/static test；module dependency check；Compose semantics tree |
| 主机 · 构建质量 | unit、lint、assemble 全绿；文档/API 与最终 UI 一致 | `./gradlew testDebugUnitTest lintDebug assembleDebug`；`python3 tools/typecheck.py`；`bash tools/jvm_tests.sh` |
| 模拟器/连接设备 · Android UI | 自动 accessibility checks 无 missing label、小目标、低对比或 traversal issue；中文/英文、fontScale 1.0/1.3/2.0、键盘/D-pad 焦点可用；系统 bars 与 safeDrawing 不遮挡 | connected Compose tests、Accessibility Scanner、截图与焦点录像；这属于 Android runtime 证据，不等同物理相机证据 |
| **物理设备** | 亮天空/暗室下 overlay 可读；TalkBack 顺序与 PiP/交换/版式动作可理解；Sora+CJK 实际回落正确；单手快门和工具区可达；权限拒绝/永久拒绝/系统设置返回正确；并发→顺序→单后置降级、照片/视频、RAW/HDR/HEIF、分享/删除与真实媒体文件均正确 | 按 [`VERIFICATION.md`](../VERIFICATION.md) 真机清单执行；检查实际 JPEG/DNG/MP4/HEIF、MediaStore 与 logcat。Camera HAL、增益图、编码、户外对比度和触觉不能由主机测试替代 |

交付视觉还需满足几个直接指标：Capture 常态不再出现 resolution、`DUAL_READY` 和重复 Gallery，且同一时刻最多一个展开工具层；每页最多一个白色 filled primary action；只读 Detail 的编辑节点数为零；Capabilities 保留全部底层 facts 但并发摘要只占一个视觉区块；Settings 的自解释 toggle 默认只有一行；异常与恢复动作永远不被仅颜色或 1800ms 自动消失替代。Compose screenshot 的宽度/locale/fontScale 能由官方 Preview Screenshot Testing 固定并产生差异报告（[Compose screenshot testing](https://developer.android.com/studio/preview/compose-screenshot-testing)），自动 accessibility checks 仍需与人工 TalkBack 结合（[Compose accessibility testing](https://developer.android.com/develop/ui/compose/accessibility/testing)）。

仍有五个需要用户拍板的产品决定。**推荐项**依次是：本轮维持 Dark-only，等 Morning 语义 surfaces 补齐后再评估只用于 Permission/Gallery/Settings/Capabilities；Capture 顶部保留 Flash、Manual、Settings，并把 Capabilities 移到 Settings；Detail 使用固定 inline edit dock，不使用带位移动画的 bottom sheet；Gallery 的系统媒体范围说明只在空状态/首次教育出现；Dusk 不进入 Android 产品。若选择 Morning，还必须同时决定主题入口、持久化字段、system bar icon appearance、media route 强制 Dark 规则，以及缺失的 elevated/dialog/inline-code 语义值。若保留 Capture 顶部 Capabilities，则应以替换而非追加为原则，不能恢复五图标拥挤。若选择 bottom sheet，需要明确采用 Android 原生 motion 作为 Quetzalcoatl “不自定义位移动画”规则的受控例外，并增加大字号、键盘和状态恢复测试。

## Conclusion

这次重构的关键资产是 UltraCam 已经拥有可信的 typed state 和跨模块合同，因此可以大胆删除视觉重复而不削弱功能真相。把诊断信息从主任务移到可发现的能力页，把缺失能力转换成条件组合，把正常状态转换成几何与稳定位置，界面会同时获得 Linear 的权重纪律与 Notes 的内容中心感，同时仍然是原生 Android 相机。

设计系统升级应在 upstream clean commit 之后发生；在此之前最有价值的工作是批准页面层级、删除清单和 Dark/Morning 边界。批准后采用生成基础令牌、手写语义与原生组件的路线，可以让下一次 Quetzalcoatl 更新变成可重放的来源差异，而不是又一次人工找色值和修截图。
