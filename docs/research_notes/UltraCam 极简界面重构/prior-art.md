# UltraCam 极简原生 Android 相机 / 编辑器界面：先例与设计方向

> 调研日期：2026-12-04。以下把「官方指导」与「针对 UltraCam 的推断」分开；借鉴层级、披露与状态原则，不复制 Linear、Apple 的专有资产、视觉材料或 Apple 平台专属交互。

## 什么让 Linear 与 Apple Notes 显得简单，哪些原则适合原生相机 App？

### Takeaway

两者的克制来自明确的任务层级、稳定的位置、较少的同时可见动作，以及让内容本身承担界面结构。可迁移到 UltraCam 的核心是「内容先行、动作按频率分层、状态就地表达」；黑色、圆角、模糊、图标造型等品牌表面不应照搬。

### Cited Findings

- **官方｜Linear：视觉权重服务当前任务。** Linear 2026 年刷新明确提出“不为尚未赢得的注意力竞争”：主工作区保持聚焦，导航退后；同时减少图标数量、缩小图标并移除不必要的彩色背景。[Linear — A calmer interface for a product in motion](https://linear.app/now/behind-the-latest-design-refresh)
- **官方｜Linear：结构可以存在，但不必高声可见。** 同一篇设计说明把边框与分隔线视为定位工具，同时承认它们会逐渐泛滥；新版用更少、对比更弱的分隔来保留结构而降低噪声。[Linear — A calmer interface for a product in motion](https://linear.app/now/behind-the-latest-design-refresh)
- **官方｜Linear：简单并不排斥密度。** 2024 年改版目标同时包含减少视觉噪声、保持视觉对齐，以及提高导航层级与信息密度；团队先对环境、外观、层级做压力测试，再进入实现。[Linear — How we redesigned the Linear UI](https://linear.app/now/how-we-redesigned-the-linear-ui)
- **官方｜Linear：先简单，再逐步强大。** Linear Method 把 “Simple first, then powerful” 和 “Aim for clarity” 列为原则，强调熟悉术语与避免让用户维护工具本身。[Linear Method — Principles & Practices](https://linear.app/method/introduction)
- **官方｜Apple HIG：简单是聚焦和直接，而不是追求空白。** Apple 的设计原则要求每个元素都应有存在理由，保留必要内容、让次要内容退后，以简洁用词、可识别控件和一致结构建立层级。[Apple HIG — Design principles](https://developer.apple.com/design/human-interface-guidelines/design-principles)
- **官方｜Apple HIG：工具栏只放最相关动作。** Apple 建议避免工具栏拥挤，优先当前视图中的高频或最重要动作，把较低优先级动作放入 More；动作含义必须清晰，不能要求用户试错。[Apple HIG — Toolbars](https://developer.apple.com/design/human-interface-guidelines/navigation-bars)
- **官方｜Apple HIG / Notes：内容可替代重复标题。** HIG 以 Notes 为例：单窗口编辑单条笔记时，首行内容已经提供上下文，工具栏可以不再重复当前笔记标题。[Apple HIG — Toolbars](https://developer.apple.com/design/human-interface-guidelines/navigation-bars)
- **官方｜Apple Notes：次级操作按对象和上下文披露。** Notes 把列表/画廊切换和排序放在文件夹动作菜单；移动、置顶、删除可通过长按或滑动进入；附件则集中在 Attachments 入口，并允许在附件上下文内改预览尺寸。[Apple Support — Organize notes in folders](https://support.apple.com/guide/iphone/organize-in-folders-ipha61270292/26/ios/26); [Apple Support — Add photos, video, and more](https://support.apple.com/guide/iphone/add-photos-video-and-more-iph23f4d9aa9/26/ios/26)
- **官方｜Apple HIG：状态反馈应匹配重要性。** 普通状态适合被动、就地显示；可能造成数据丢失的警告才应打断流程。反馈应使用多种通道，不只依赖颜色。[Apple HIG — Feedback](https://developer.apple.com/design/human-interface-guidelines/feedback)

### Inferences

- **跨产品原则，而非视觉仿制。** UltraCam 应采用 Linear 的权重纪律和 Notes 的动作分层，但控件、导航、返回行为、权限流继续遵循 Android / Material 语义；不要复制 SF Symbols、Liquid Glass、Apple 的工具栏布局或 Linear 的品牌色与组件外形。[Linear design refresh](https://linear.app/now/behind-the-latest-design-refresh); [Apple HIG — Design principles](https://developer.apple.com/design/human-interface-guidelines/design-principles)
- **全局层级建议：** 每屏只建立一个视觉主语：拍摄页是取景画面，图库是照片集合，详情编辑是当前照片，设置是选择本身，权限页是单个授权决定，能力页是本机结论。导航与说明的对比度低于主语，但仍满足可读性标准。[Linear design refresh](https://linear.app/now/behind-the-latest-design-refresh); [Android — Make apps more accessible](https://developer.android.com/guide/topics/ui/accessibility/apps)
- **Capture：** 默认只持续显示快门、最近成片、主次切换/镜头切换，以及当前真正影响成片的一档模式。风格、版式、曝光等仅在被操作时展开为一层临时控件；设置、设备能力与高级原片离开取景主层。[Apple HIG — Toolbars](https://developer.apple.com/design/human-interface-guidelines/navigation-bars); [Linear Method](https://linear.app/method/introduction)
- **Gallery：** 用稳定网格和日期/批次间距建立分组，不为每张图附加卡片、边框、文件名和重复日期。排序、视图切换、导入等属于顶栏 More；删除继续留在详情页，避免栅格成为高风险操作面。[Apple Support — Organize notes](https://support.apple.com/guide/iphone/organize-in-folders-ipha61270292/26/ios/26); [Apple HIG — Feedback](https://developer.apple.com/design/human-interface-guidelines/feedback)
- **Detail editor：** 照片占据主要面积；常用编辑维度以底部单层轨道进入，当前值通过滑杆位置、选中刻度与短标签共同表达。分享、另存、删除等对象动作不应与风格调整争夺同一层级。[Apple HIG — Toolbars](https://developer.apple.com/design/human-interface-guidelines/navigation-bars); [Apple Support — Add photos and more](https://support.apple.com/guide/iphone/add-photos-video-and-more-iph23f4d9aa9/26/ios/26)
- **Settings：** 保留短标题和控件；只有后果不明显、当前不可用或涉及隐私/存储时出现一行辅助文字。把能力报告作为单独对象，而不是在每个设置下重复硬件解释。[Apple HIG — Design principles](https://developer.apple.com/design/human-interface-guidelines/design-principles); [Linear design refresh](https://linear.app/now/behind-the-latest-design-refresh)
- **文案删减规则：** 删除品牌口号、鼓励语、重复页名、显而易见的操作提示和永久展示的教程句；保留动作名、当前值、具体失败原因、不可逆后果和恢复动作。布局、选中态与位置承担其余含义。[Apple HIG — Design principles](https://developer.apple.com/design/human-interface-guidelines/design-principles); [Apple HIG — Feedback](https://developer.apple.com/design/human-interface-guidelines/feedback)

### Gaps

- Apple 没有公开 Notes 的完整设计决策过程；公开用户指南能证明动作分层和信息架构，无法证明团队选择这些模式的内部原因。
- Linear 的官方文章主要描述桌面生产力软件；“降低导航权重”适合迁移，“更小、更密的点击控件”不适合直接迁移到触屏相机。
- 本轮没有设备或模拟器可用，因此无法用注视顺序、单手可达性或真实高亮场景验证 UltraCam 的视觉层级。

## 官方 CameraX 示例与高质量 OSS 相机如何处理模式、控件、错误和能力披露？

### Takeaway

成熟先例普遍让预览先出现，把快门固定在最强位置，再按「取景快捷项 → 完整设置 → 诊断/能力详情」分层。能力不是静态营销标签：当前镜头和当前组合决定控件是否可用；禁用态需要给出原因，运行时失败需要保留可用产物并提供恢复动作。

### Cited Findings

- **官方参考实现｜Jetpack Camera App（JCA）：** JCA 把取景器定义为打开相机即激活的核心功能，并把它设计为在硬件和处理允许时尽量 WYSIWYG；高质量防抖等场景则明确承认预览可能不完全等同成片。[Google JCA README](https://github.com/google/jetpack-camera-app/blob/main/README.md#viewfinder)
- **官方参考实现｜快捷项与完整设置双入口。** JCA 的画幅既可在完整设置里选，也可从取景页 quick dropdown 进入；闪光、单双流、HDR、双摄等同样在 quick settings 里按当前拍摄上下文出现。[Google JCA README](https://github.com/google/jetpack-camera-app/blob/main/README.md#aspect-ratio)
- **官方参考实现｜模式由输出语义驱动。** JCA 的双摄以主画面 + PiP 呈现，交换动作改变主副角色；双摄下仅主画面响应缩放/对焦，并明确双摄增加功耗与热负载。[Google JCA README — Dual Concurrent Camera](https://github.com/google/jetpack-camera-app/blob/main/README.md#dual-concurrent-camera)
- **官方参考实现｜能力随镜头和组合变化。** JCA 对防抖只开放当前镜头支持的模式；设置或镜头变化导致暂时不可用时，取景页图标变灰，条件恢复后重新启用。HDR 选择器在只有一种 HDR 输出可用时禁用，并允许点按查看禁用原因。[Google JCA README — Video stabilization](https://github.com/google/jetpack-camera-app/blob/main/README.md#video-stabilization); [Google JCA README — HDR](https://github.com/google/jetpack-camera-app/blob/main/README.md#hdr-high-dynamic-range)
- **官方 CameraX｜组合能力必须在绑定前查询。** Feature Group API 支持根据当前已选特性查询新增特性是否兼容，让 UI 立即禁用不兼容选项；`preferredFeatureGroup` 可按优先级自动取设备支持的最佳子集，`requiredFeatureGroup` 则要求应用先查询并显式处理失败。[Android Developers Blog — CameraX feature combinations](https://developer.android.com/blog/posts/beyond-single-features-guaranteeing-feature-combinations-with-camera-x-1-5)
- **官方 CameraX｜基础相机界面可以很少。** Android Developers 的 CameraX 示例从填满屏幕的 viewfinder 和一个 75dp 白色圆形快门开始，再增量加入效果；示例把保存失败转为具体反馈，而不是伪装成功。[Android Developers Blog — Building delightful camera and media experiences](https://android-developers.googleblog.com/2025/05/building-delightful-android-camera-media-experiences.html)
- **OSS｜GrapheneOS Camera 的主界面以预览为画布。** 源码布局用全屏 `PreviewView` 作为底层，网格、对焦环、倒计时和 QR 引导作为覆盖层；底部固定为翻转、84dp 快门、64dp 最近媒体三项，并另放模式条。设置按钮至少 48dp，装饰层从无障碍树移除。[GrapheneOS Camera — activity_main.xml](https://github.com/GrapheneOS/Camera/blob/main/app/src/main/res/layout/activity_main.xml)
- **OSS｜GrapheneOS Camera 把瞬时调节做成上下文层。** 曝光和缩放各自是默认隐藏的纵向面板；倒计时、录音静音、二维码格式等控件按模式显示，未参与当前任务时不占主界面。[GrapheneOS Camera — activity_main.xml](https://github.com/GrapheneOS/Camera/blob/main/app/src/main/res/layout/activity_main.xml)
- **OSS｜GrapheneOS Camera 把大量偏好移出取景页。** `MoreSettings` 用 General / Photo / Video / Storage 分区，行级控件包含标题、可选说明和 switch / value，硬件不适用项可直接 `gone`。[GrapheneOS Camera — more_settings.xml](https://github.com/GrapheneOS/Camera/blob/main/app/src/main/res/layout/more_settings.xml)
- **额外 OSS｜CameraX Android 示例 App：** 项目在底部以 Photo / Video / Slo-mo / Effects / Pano / Dual 切模式，取景快捷控件随模式变化；不支持的 OEM 模式隐藏，绑定组合失败时减少 use case，Dual 无法绑定时不显示入口。[arindamxd/camerax-android](https://github.com/arindamxd/camerax-android)
- **开发者讨论先例｜并发支持不能靠单项声明推断。** CameraX camera-samples 的并发相机 issue 记录了同一生命周期直接绑定前后相机导致 `IllegalArgumentException`，后续讨论也反复确认并非所有设备都支持前后并发；它说明 UI 不应先承诺“双摄”，再在快门后暴露平台限制。[android/camera-samples issue #350](https://github.com/android/camera-samples/issues/350)

### Inferences

- **Capture 的三层模型：** 第一层只留取景、快门、最近成片和一个明确的主副切换；第二层是当前模式的短暂快捷控件（版式、风格、闪光/曝光）；第三层是完整设置和能力报告。JCA 与 GrapheneOS 都支持这种“预览优先、上下文控件、完整设置分离”的方向。[Google JCA README](https://github.com/google/jetpack-camera-app/blob/main/README.md); [GrapheneOS Camera layout](https://github.com/GrapheneOS/Camera/blob/main/app/src/main/res/layout/activity_main.xml)
- **模式应描述用户产物，而非相机实现。** UltraCam 主模式只需“照片 / 视频”（若两者均是主任务）；“并发、顺序、单双流、Camera2 RAW 后端”属于能力状态或高级选择。双摄是 UltraCam 的产品特征，可用主副画面几何和小型状态标记表达，不需要永久占据一排技术标签。[Google JCA README — Dual camera](https://github.com/google/jetpack-camera-app/blob/main/README.md#dual-concurrent-camera); [CameraX feature combinations](https://developer.android.com/blog/posts/beyond-single-features-guaranteeing-feature-combinations-with-camera-x-1-5)
- **可用性状态必须来自当前组合。** 选择 HDR、RAW、录像或主副镜头后，重新投影可用项；禁用项保持可发现时，点按应解释“当前组合不支持”，而非笼统写“设备不支持”。完全无价值的模式可隐藏，用户已经选择过但暂时冲突的模式更适合保留禁用态和原因。[Google JCA README — HDR](https://github.com/google/jetpack-camera-app/blob/main/README.md#hdr-high-dynamic-range); [CameraX feature combinations](https://developer.android.com/blog/posts/beyond-single-features-guaranteeing-feature-combinations-with-camera-x-1-5)
- **能力页分成结论与证据。** 首屏先给“前后同拍：可用 / 顺序拍摄 / 仅后置”以及 RAW、HDR、HEIF 的可用结论；摄像头 ID、尺寸、声明/验证级别、原因码放入可展开“技术详情”。刷新是顶栏动作；探测失败在对应区块就地显示，不把整页变成错误页。[CameraX feature combinations](https://developer.android.com/blog/posts/beyond-single-features-guaranteeing-feature-combinations-with-camera-x-1-5); [Apple HIG — Feedback](https://developer.apple.com/design/human-interface-guidelines/feedback)
- **错误按影响分级：** 对焦失败/单帧波动只用几何反馈；降级和暂时不可用用取景边缘的一行状态；可恢复失败给“重试”；权限永久拒绝给“打开设置”；删除、丢弃未保存调整等数据风险才用确认对话框。[Apple HIG — Feedback](https://developer.apple.com/design/human-interface-guidelines/feedback); [Android — Request runtime permissions](https://developer.android.com/guide/topics/permissions/requesting)
- **图库与编辑延续相机的产物中心。** JCA 同时提供“立即保存”和“拍后复核”两种流程，说明复核是产品策略而非相机必备步骤。UltraCam 已保留原图和参数，应默认立即保存，把非破坏编辑留到详情页，避免每次快门后强制打断连续拍摄。[Google JCA README — Media Saving and Review](https://github.com/google/jetpack-camera-app/blob/main/README.md#media-saving-and-review)
- **设置不照抄 OSS 的每行图标 + 说明。** GrapheneOS 的完整设置证明分层可行，也显示功能增长后每行图标和副文案会造成纵向膨胀；UltraCam 应保留分区与整行点击，去掉不增加辨识度的图标和重复说明，仅对例外后果写副文案。[GrapheneOS Camera — more_settings.xml](https://github.com/GrapheneOS/Camera/blob/main/app/src/main/res/layout/more_settings.xml); [Linear design refresh](https://linear.app/now/behind-the-latest-design-refresh)

### Gaps

- JCA 自述其目标是验证 CameraX 特性并服务开发者/OEM；它是能力行为参考，不是“极简消费相机”的完成态视觉基准。
- GrapheneOS Camera 的 XML 能证明层级、尺寸和显隐策略，无法仅凭源码证明实际用户发现率或单手操作质量。
- CameraX Feature Group 只覆盖列入 API 的特性；UltraCam 的前后静态同拍、RAW/JPEG_R 成对查询仍需项目现有的精确能力模型，不能把单项 CameraX 结论泛化到整条管线。

## 哪些内容应移除、渐进披露或用几何表达？哪些极简模式会伤害无障碍与可发现性？

### Takeaway

可以删掉解释界面的文字，不能删掉解释状态、后果和恢复路径的文字。几何适合表达位置、选中、主副关系、进度和构图；动作含义、不可用原因、权限影响和错误恢复仍需短文本与可访问语义。

### Cited Findings

- **官方 Material：图标按钮仍需明确语义。** 辅助技术必须能理解图标含义、导航并激活按钮；图标应至少 3:1 对比，触控目标至少 48dp，并提供描述动作的无障碍标签。[Material 3 — Icon buttons accessibility](https://m3.material.io/components/icon-buttons/accessibility)
- **官方 Material：选中态不能只靠颜色。** toggle icon 的选中与未选中至少应通过两种属性区分，例如填充/字重与颜色共同变化。[Material 3 — Icon buttons guidelines](https://m3.material.io/components/icon-buttons/guidelines)
- **官方 Android：自定义极简控件也要保留物理目标。** Android 建议每个交互元素至少有 48×48dp 可聚焦触控区域；24dp 图形可以放在更大的透明点击区域中。[Android — Make apps more accessible](https://developer.android.com/guide/topics/ui/accessibility/apps)
- **官方 Android：文本与图标有最低对比要求。** 小于 18sp 的普通文本建议至少 4.5:1；较大/粗文本至少 3:1。内容描述应写交互目的与结果，装饰元素则从无障碍树排除。[Android — Make apps more accessible](https://developer.android.com/guide/topics/ui/accessibility/apps)
- **官方 Apple：界面不能依赖单一感知方式。** Apple 要求信息可感知且不只通过一种方式传达；同时提醒自动消失的限时界面对需要更多处理时间或使用辅助技术的人不友好，应优先显式关闭。[Apple HIG — Accessibility](https://developer.apple.com/design/human-interface-guidelines/foundations/accessibility)
- **官方 Android：权限请求必须在情境中出现。** Android 要求用户触发相关功能时再请求权限，教育界面可取消；拒绝后应保留尽可能多的功能，在受影响位置给具体说明，不能用全屏警告阻断整个 App，也不应持续催促改变决定。[Android — Request runtime permissions](https://developer.android.com/guide/topics/permissions/requesting)
- **官方 Android：系统权限框不会解释“为什么”。** 应用需在自己的情境界面说明访问的数据、功能收益与拒绝后受影响的能力；相机和麦克风每次使用前都要重新检查权限状态。[Android — Request runtime permissions](https://developer.android.com/guide/topics/permissions/requesting)
- **官方 Apple：隐藏界面需要可靠恢复入口。** HIG 允许为专注体验暂时隐藏工具栏，但要求发生在合适情境，并提供可靠的恢复方式。[Apple HIG — Toolbars](https://developer.apple.com/design/human-interface-guidelines/navigation-bars)
- **官方 Linear：更多图标和分隔并不自动带来清晰。** Linear 通过减少图标、彩色图标底和无理由分隔线来降低噪声，同时把主内容与导航拉开权重。[Linear design refresh](https://linear.app/now/behind-the-latest-design-refresh)

### Inferences

- **直接移除：** 欢迎口号、摄影提示、重复的“已准备好”句、每屏重复的产品名、已经由开关/选中态表达的二级标签、常驻的手势教程、能力页中的宣传性解释。空状态只保留一个事实和一个动作，例如“还没有照片” + “打开相机”。[Apple HIG — Design principles](https://developer.apple.com/design/human-interface-guidelines/design-principles); [Linear design refresh](https://linear.app/now/behind-the-latest-design-refresh)
- **渐进披露：** 版式参数、风格强度、手动曝光、RAW/HDR 原片细节、LUT 管理、文件格式与存储策略、摄像头 ID 和探测证据。第一次点按打开当前任务的一层面板；完整设置/技术证据再进入独立页面，避免在取景页连续叠两层抽屉。[Apple HIG — Toolbars](https://developer.apple.com/design/human-interface-guidelines/navigation-bars); [Google JCA README](https://github.com/google/jetpack-camera-app/blob/main/README.md)
- **适合几何表达：** 快门（中心圆）、当前版式（缩略几何图）、主副镜头（大画幅 + 小画幅及交换动画）、焦点（取景点上的环）、曝光偏移（相对中心刻度）、风格强度（轨道位置）、已选项（形状/填充 + 色彩）、录制（快门形态 + 持续计时）。这些元素仍需 48dp 目标、TalkBack 动作标签与非颜色选中态。[Material 3 — Icon buttons accessibility](https://m3.material.io/components/icon-buttons/accessibility); [Material 3 — Icon buttons guidelines](https://m3.material.io/components/icon-buttons/guidelines)
- **必须保留文字：** 权限用途与拒绝影响、降级原因、保存结果、哪一路失败、格式为何不可用、未保存更改、删除后果、错误恢复动作。文案采用“事实 + 动作”，例如“前置相机未响应，已保存后置画面”与“重试”，不加道歉、口号或内部异常名。[Android — Request runtime permissions](https://developer.android.com/guide/topics/permissions/requesting); [Apple HIG — Feedback](https://developer.apple.com/design/human-interface-guidelines/feedback)
- **Permission page：** 首次进入取景时，用取景区域的静态占位 + 一句“允许相机以开始取景” + 主按钮触发系统请求；提供返回图库/设置的路径。麦克风在用户第一次进入录像或开启录音时单独请求，拒绝后默认无声录像并在录音控件处说明。永久拒绝时才显示“系统设置”。[Android — Request runtime permissions](https://developer.android.com/guide/topics/permissions/requesting)
- **Capability page：** 用三态结论（可用 / 降级 / 不可用）和紧邻标签的几何状态点辅助扫描，但每项仍显示文字值；只在展开技术详情后显示 camera ID、分辨率、声明/验证和原因码。颜色承担强调，不承担唯一含义。[Android — Make apps more accessible](https://developer.android.com/guide/topics/ui/accessibility/apps); [Apple HIG — Accessibility](https://developer.apple.com/design/human-interface-guidelines/foundations/accessibility)
- **失败模式 1：过小圆点即控件。** 风格点、版式缩略图或状态 LED 如果视觉尺寸也是点击尺寸，会低于 48dp；应让小几何落在透明的大触控区内，并让整项拥有唯一语义标签。[Android — Make apps more accessible](https://developer.android.com/guide/topics/ui/accessibility/apps)
- **失败模式 2：纯图标、纯手势。** 双击翻转、长按进入动作、滑动删除可以是加速路径，不能是唯一入口；陌生的双摄、版式、RAW 图标要有首次可见短标签或可按住/聚焦获得说明。[Apple HIG — Toolbars](https://developer.apple.com/design/human-interface-guidelines/navigation-bars); [Material 3 — Icon buttons accessibility](https://m3.material.io/components/icon-buttons/accessibility)
- **失败模式 3：低对比覆盖取景。** 为了“无框”把白色图标直接压在任意画面上，会在高亮或复杂场景失去 3:1 对比；需要稳定的轻量 scrim、描边或容器，而不是依赖照片刚好够暗。[Material 3 — Icon buttons guidelines](https://m3.material.io/components/icon-buttons/guidelines)
- **失败模式 4：颜色和自动消失承担全部状态。** 冰蓝/琥珀 LED 可以快速提示，但降级、保存失败和录制状态还需形状、文本或计时；重要状态不能只显示短 Toast 后消失，必须能被重新找到或显式关闭。[Apple HIG — Accessibility](https://developer.apple.com/design/human-interface-guidelines/foundations/accessibility); [Apple HIG — Feedback](https://developer.apple.com/design/human-interface-guidelines/feedback)
- **失败模式 5：禁用但不可解释。** 直接隐藏所有不支持项会让用户无法理解功能是否存在，永久展示灰项又会制造噪声。规则应是：从未适用且无行动价值的项隐藏；当前组合冲突的项保留、禁用，并允许查看具体原因。[Google JCA README — HDR](https://github.com/google/jetpack-camera-app/blob/main/README.md#hdr-high-dynamic-range); [CameraX feature combinations](https://developer.android.com/blog/posts/beyond-single-features-guaranteeing-feature-combinations-with-camera-x-1-5)
- **失败模式 6：权限成为启动墙。** 相机权限是拍摄的必要条件，但不是浏览图库、看设置或阅读能力报告的必要条件；全屏不可退出的权限页会违反 Android 的可取消、可降级指导。[Android — Request runtime permissions](https://developer.android.com/guide/topics/permissions/requesting)

### Gaps

- 没有公开、可信的对照研究能给出“相机取景页最多几个可见按钮”的普适数字；应以任务频率、48dp 目标、字号放大和不同画幅截图压力测试决定。
- 公开资料对双摄 PiP 的 TalkBack 焦点顺序讨论很少；UltraCam 需要在实现阶段明确主画面、画中画、交换动作和拖拽/缩放的语义树。
- 没有真机证据验证黑底 + 极弱发丝线在户外强光和 HDR 取景中的可读性；实现时应使用 Android Accessibility Scanner、TalkBack、字体缩放和高亮场景截图补证。
