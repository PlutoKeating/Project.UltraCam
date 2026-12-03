# Quetzalcoatl 更新差异与 UltraCam Compose 翻译

## 更新源与 UltraCam 快照之间改了什么？

### Takeaway

更新不是一次全面换肤：默认深色的颜色、字体家族、基础间距、光学地平线、图示语法都没有变。实质变化集中在 4 件事：新增显式 Morning 主题与可选 Dusk 光学层；整体放大网页字体、布局和控制命中尺寸；主按钮圆角与模糊值调整；组件同步增大。UltraCam 当前快照仍是旧版，而且上游改动尚未提交，不能把它标成一个新的 commit 版本。

### Cited Findings

#### 文件级精确差异

- 更新源相对 vendored 快照修改了 `AGENTS.md`、`README.md`、`SKILL.md`、`Showcase.html`、`styles.css`、`tokens/typography.css`、`tokens/scale.css`、`components/components.css`，新增 `tokens/morning.css` 与 `tokens/dusk.css`；UltraCam 独有 `SNAPSHOT.md`。默认深色的 `tokens/colors.css`、`tokens/optics.css`、`tokens/base.css`、字体文件、`scripts/optics.js` 和两份 guidelines 没有文件差异。更新入口已显式导入 Dusk 与 Morning。— [更新 styles.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/styles.css#L1-L10); [当前快照记录](file:///home/pluto/Project.UltraCam/design/quetzalcoatl/SNAPSHOT.md#L17-L34)
- 硬规则从“只能黑色、没有浅色模式”变为“默认黑色；Morning 必须显式选择，不随 OS；Dusk 是作用域受限的可选光学例外”。其余 96/4、颜色语义、发丝线、单一白色主操作、字重和动效规则未变。— [更新 AGENTS.md](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/AGENTS.md#L1-L15); [旧 AGENTS.md](file:///home/pluto/Project.UltraCam/design/quetzalcoatl/AGENTS.md#L1-L11)
- Morning 令牌定义暖白 `#FFFCF7` 画布、深墨 `#282039` 主文字、`#226378` Ice、`#97420C` Amber、暖色 surfaces/lines，并把网页 Hero 改为 Georgia/Times 衬线；它是显式主题。— [morning.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/morning.css#L1-L56)
- Dusk 不是一套主题，而是可叠加在 Dark 或 Morning 上的 horizon：它引入橙、棕、紫黑 conic gradients、更强颗粒和 mask。更新硬规则把这些颜色限定在 Dusk 光学层，不能成为状态色。— [dusk.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/dusk.css#L1-L14); [更新 AGENTS.md](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/AGENTS.md#L3-L7)
- 默认深色 token 值没有变化：Void `#000000`、Ink `#FFFFFF`、InkSoft `#D4D4D4`、InkQuiet `#666666`、Hairline white/7.5%、Ice `#BAE6FD`、Amber `#E5A03D`；六色 spectrum 仍只属于品牌字标。— [更新 colors.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/colors.css#L5-L80)
- 默认光学参数没有变化：Ice/Amber horizon alpha 上限仍为 0.14/0.11，颗粒 0.024，只有 6px LED 发光，且 web 版本依赖 fixed layer、CSS gradients 与 scroll-written custom properties。— [更新 optics.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/optics.css#L10-L75)

#### Typography delta

| Token | 快照 | 更新源 | 变化 |
|---|---:|---:|---:|
| Display | `clamp(2.8rem,5.2vw,4.35rem)` | `clamp(3rem,6vw,5.5rem)` | 放大 |
| Monument | `1.9rem…2.7rem` | `2.15rem…3.4rem` | 放大 |
| Title | `1.75rem…2.35rem` | `2rem…2.85rem` | 放大 |
| Lead | `1.02rem…1.16rem` | `1.125rem…1.35rem` | 放大 |
| Wordmark | `1.28rem` | `1.4rem` | 放大 |
| Cell title | `1.05rem` | `1.2rem` | 放大 |
| Body | `1rem` | `1.0625rem` | 放大 |
| UI | `0.9rem` | `0.975rem` | 放大 |
| Control | `0.86rem` | `1rem` | 明显放大 |
| Caption | `0.84rem` | `0.925rem` | 放大 |
| Meta | `0.78rem` | `0.875rem` | 放大 |
| Micro | `0.75rem` | `0.8125rem` | 放大 |
| Lead measure | `66ch` | `58ch` | 收窄 |
| Section measure | `72ch` | `65ch` | 收窄 |

以上数值均来自 token diff；字重、tracking 和 leading 没变。— [更新 typography.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/typography.css#L5-L65); [快照 typography.css](file:///home/pluto/Project.UltraCam/design/quetzalcoatl/tokens/typography.css#L5-L65)

#### Layout、shape、depth delta

| Token | 快照 | 更新源 | Android 意义 |
|---|---:|---:|---|
| Container | 1180px | 1240px | web-only 最大宽度，不直译 |
| Nav container | 1260px | 1320px | web-only |
| Gutter | 2.25rem | `clamp(2.25rem,4vw,3.5rem)` | Android 用窗口约束 |
| Nav height | 74px | 80px | 不直译成 Android app bar |
| Section pad | 7.5rem | `clamp(6rem,10vw,9rem)` | 意图是更有呼吸感 |
| Compact section pad | 4.5rem | 5rem | 更宽松 |
| Cell pad | `1.5rem 1.25rem` | `1.875rem 1.5rem` | 行/栅格更宽松 |
| Control height | 无 | 2.75rem（compact root 下 44px） | Android 应取 48dp |
| Primary/nav radius | 5px | 8px | Compose 映射 8dp |
| Nav blur | 16px | 10px | web-only，降低 |
| Stage blur | 20px | 6px | web-only，显著降低 |

基础 spacing `0.2/0.4/0.7/1/1.25/1.5/2.25/3.25/4.5/7.5/8.5rem`、其余 radius、stroke 与 motion 没变。— [更新 scale.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/scale.css#L3-L76); [快照 scale.css](file:///home/pluto/Project.UltraCam/design/quetzalcoatl/tokens/scale.css#L3-L75)

#### Component delta

- 所有主要 web controls 获得或继承至少 44px 的控制高度；nav links、menu trigger/item、white/outline/copy buttons、links、segments 与 input 均增大 padding、gap 和/或字号。输入 focus outline 从 1px 增到 2px，保持 3px offset。— [更新 components.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/components/components.css#L118-L445); [更新 scale.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/scale.css#L17-L29)
- Stage pane padding/gap、choice padding/line-height 也增大，并新增 `overflow-wrap:anywhere`，说明更新目标包含大字号和长文本健壮性。— [更新 components.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/components/components.css#L940-L1001)
- 组件种类没有增加；上游仍没有 checkbox、switch、dropdown、multiline input 或 modal dialog，明确要求产品需要时新增/回写。— [更新 README.md](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/README.md#L186-L191)

#### 更新源自身的冲突

- `README.md` 仍写 1180/1260px container、74px nav、7.5/4.5rem section、1.5/1.25rem cell、5px primary radius、16/20px blur；实际 token 已改为 1240/1320、80px、clamped 6–9rem/5rem、1.875/1.5rem、8px、10/6px。— [README 旧值](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/README.md#L123-L139); [scale 实值](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/scale.css#L17-L60)
- `guidelines/components.md` 仍写 74px nav、5px white button 和旧的较小尺寸；组件 CSS 已由 token/新 padding 驱动。实施时必须以 `tokens/` 与 `components.css` 为准。— [guidelines 旧值](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/guidelines/components.md#L27-L33); [guidelines 按钮旧值](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/guidelines/components.md#L59-L70); [硬规则的 token 优先](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/AGENTS.md#L13-L15)
- Morning 并未覆盖所有 dark token，例如 `surface-elevated`、`inline-code`、`border-strong`、`ice-rgb`、`amber-rgb`；直接把 CSS 变量继承逻辑搬到 Android 会造成浅色主题中残留黑 surface 或使用 dark optics RGB。— [Morning 覆盖列表](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/morning.css#L2-L34); [Dark 完整列表](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/colors.css#L5-L80)
- 研究时更新源目录是 dirty working tree：设计系统路径最近一次已提交变更为 `aec10b8aec7199c8738de3627ed0fcc3bf222d29`（2026-11-28），仓库 HEAD 为 `9ddac9a2ff4140a1cf84d2e6ecf01754c6aac455`，但 Morning/Dusk 与上述尺寸改动都仍是未提交文件。现有快照记录的是 `579400a39d497ad2f5a4775b08486a527579f8ca`。— [现有 SNAPSHOT.md](file:///home/pluto/Project.UltraCam/design/quetzalcoatl/SNAPSHOT.md#L5-L15)

### Inferences

- **权威顺序：** 对更新源内部冲突，按 `AGENTS.md` 的“use tokens”规则采用 `tokens/*.css` 与 `components/components.css`；README/guidelines 的旧数值只作意图说明，不进入 Compose 映射。— [AGENTS.md](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/AGENTS.md#L13-L15)
- **这次升级的产品意图：** 保留安静、无卡片、低色彩的体系，同时改善字号、长文宽度、可触达尺寸和 daylight 选择；不能把它理解成要给相机 App 增加营销站式大标题、更多渐变或更多容器。— [typography.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/typography.css#L18-L46); [scale.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/scale.css#L17-L29)
- **Morning 与 Dusk 要分开决策：** Morning 是完整的显式用户主题候选；Dusk 只是可选装饰层。两者不应共用一个 Android “主题”开关。— [更新 README.md](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/README.md#L3-L6)

### Gaps

- 上游改动尚未提交，因此没有可复现的新 upstream commit；在上游形成 clean commit 前，不应替换 UltraCam 快照。
- 上游没有 Morning 的完整 semantic surface 表，也没有 Android 主题映射；Compose 侧需要明确补齐 palette，而不能依赖 CSS 继承。
- 上游 README/guidelines 尚未同步新 token 值；升级时应把这些不一致记录为 upstream drift，不在 UltraCam 快照内就地修复。

## 哪些 token/组件可以直接映射到 Compose，哪些必须使用 Android 原生等价物？

### Takeaway

颜色角色、字重、发丝线、spacing、圆角、状态原语和 120–180ms 反馈可以直接翻译；网页的 rem/clamp、sticky nav、hover、viewport optics、scroll coupling、backdrop blur、grain、CSS masks、光谱文字和断点不能照搬。Android controls 应优先用现有 Material 3/Compose API并覆写 Quetzalcoatl token，保留 48dp 命中区域、TalkBack semantics、字体缩放和窗口自适应。

### Cited Findings

#### 建议的 Compose token 映射

| 系统意图 | Dark Compose | Morning Compose | 备注 |
|---|---|---|---|
| Canvas/background | `#000000` | `#FFFCF7` | Morning 仅显式选择 |
| Primary text/action | `#FFFFFF` / on `#000000` | `#282039` / on `#FFF8ED` | 唯一 filled action |
| Body text | `#D4D4D4` | `#463C40` | 保持高对比 |
| Support text | `#B5B5B5` | `#574951` | 不作为默认副标签泛滥 |
| Quiet/meta | `#666666` | `#685C60` | 不承载正文 |
| Hairline | white 7.5% | `#55435025` | 结构分组 |
| Control line | white 14% | `#61545A80` | controls/dialog outline |
| Ice semantic | `#BAE6FD` | `#226378` | verified/active/automatic/done + 文字/位置 |
| Amber semantic | `#E5A03D` | `#97420C` | human/manual/drift/attention + 文字 |
| Neutral surfaces | `#070707/#0A0A0A/#0E0E0E` | `#FBF5EB/#E7DED4` | Morning elevated 需项目显式裁决 |

Dark 值来自完整 color tokens，Morning 值来自 opt-in override。— [colors.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/colors.css#L8-L64); [morning.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/morning.css#L2-L34)

- Compose `MaterialTheme` 可以统一提供 color scheme、typography、shapes，并让 Material 组件消费这些定制值；UltraCam 已有 `MaterialTheme` 映射，因此无需新增框架或依赖。— [Android Material 3 theming](https://developer.android.com/develop/ui/compose/designsystems/material3); [UltraCam Theme.kt](file:///home/pluto/Project.UltraCam/core/ui/src/main/java/com/ultracam/app/ui/theme/Theme.kt#L1-L40)
- UltraCam 当前 `Qz.InkQuiet = #7B7B7B` 与设计系统实际 `#666666` 冲突；`HairlineStrong = 0x1F2E2E2E` 也没有对应上游 token。令牌层应按 semantic roles 补齐，而不是继续保留项目自造色值。— [UltraCam Tokens.kt](file:///home/pluto/Project.UltraCam/core/ui/src/main/java/com/ultracam/app/ui/theme/Tokens.kt#L13-L35); [上游 colors.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/colors.css#L24-L51)
- 基础 spacing 没变，UltraCam 当前 `4/7/12/17/22/26/39/57/79dp` 是可复用的 Android 映射；新增 web layout clamp 不应进入每个页面。Android 只需补全少数 semantic aliases，如 `screenGutter`、`rowMinHeight`、`sectionGap`，值仍从 Qz primitive 导出。— [UltraCam Tokens.kt](file:///home/pluto/Project.UltraCam/core/ui/src/main/java/com/ultracam/app/ui/theme/Tokens.kt#L37-L48); [更新 scale.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/scale.css#L3-L35)
- Web control minimum 是 44px；Android 官方要求所有可交互元素至少 48dp，并建议用 `minimumInteractiveComponentSize` 或 `sizeIn` 保留较小视觉体。UltraCam 已有 48dp `minimumTouchTarget()`，应保留，不降为 44dp。— [Compose accessibility defaults](https://developer.android.com/develop/ui/compose/accessibility/api-defaults); [UltraCam Atoms.kt](file:///home/pluto/Project.UltraCam/core/ui/src/main/java/com/ultracam/app/ui/components/Atoms.kt#L38-L43)

#### Typography 翻译

更新后的 web `rem/clamp` 不能换算成固定 Android sp；App chrome 不是营销 Hero。建议用下列精简 Android ramp，全部尊重系统 fontScale：

| Compose role | 建议 | 用途 |
|---|---|---|
| `displayLarge` | Sora 500, 36sp/44sp, -0.04em | 只给权限/真正空状态标题 |
| `titleLarge` | Sora 500, 22sp/28sp, -0.035em | 页面标题 |
| `bodyLarge` | Sora 400, 17sp/28sp | 主行标签、必要正文 |
| `bodyMedium` | Sora 400, 15sp/24sp | 条件说明/错误 |
| `labelLarge` | Sora 500, 16sp/24sp | buttons/controls |
| `labelSmall/meta` | JetBrains Mono 400/500, 13–14sp/18–20sp | 状态、数值、设备报告 |

此 ramp 保留更新源“字号整体增大、body 1.0625rem、control 1rem、meta .875rem、leading 宽松”的意图，并使用 M3 的可定制 type roles；UltraCam 当前 11sp mono、14sp control 已偏离新版。— [更新 typography.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/typography.css#L18-L38); [UltraCam Type.kt](file:///home/pluto/Project.UltraCam/core/ui/src/main/java/com/ultracam/app/ui/theme/Type.kt#L33-L90); [Android Material 3 typography](https://developer.android.com/develop/ui/compose/designsystems/material3)

#### 组件对照

| Quetzalcoatl/web | Compose 等价 | 翻译规则 |
|---|---|---|
| White primary button | Material `Button` 或项目 `PrimaryAction` | 48dp+，8dp radius，单屏一个；相机快门保留圆形专用控件 |
| Outline/text/link buttons | `OutlinedButton`/`TextButton`/clickable row | 用 neutral line；箭头仅用于导航 |
| Segmented | `SingleChoiceSegmentedButtonRow` 或现有 `selectableGroup` | 4 项短标签；大字号下滚动/重新排版，不靠缩小字 |
| Input | `TextField`/`BasicTextField` themed | cursor Amber，focus 明确；不要复刻 web CSS shell |
| Toggle | Material 3 `Switch`，父 row `toggleable` | Quetzalcoatl colours；保留滑动、role、disabled semantics |
| Slider | Material 3 `Slider` 或现有 custom slider | 若 custom，继续提供 `ProgressBarRangeInfo`/`setProgress` |
| Menu/popover | `DropdownMenu` | 唯一可有 elevation 的浮层；不用 CSS shadow 数值 |
| Delete/LUT confirmation | Material 3 `AlertDialog` | 原生 interruptive confirmation；保留必要后果文案 |
| Rail | `LazyColumn`/`LazyVerticalGrid` + 1dp dividers | 不包 Card，不加外框；图片栅格保持 edge-to-edge |
| Signal dot/tick/ring | 小型 Compose `Canvas`/`Box` | 可直接映射；颜色旁必须有文字/位置/semantics |
| Screen header/nav | Android top app bar pattern或现有轻量 header | 遵循系统 back、insets；不复制 80px sticky web nav |

Material `Switch` 原生表达 checked/unchecked、拖动与颜色定制；`AlertDialog` 原生适合删除确认；Material/Foundation controls 默认提供大量 accessibility semantics。— [Switch docs](https://developer.android.com/develop/ui/compose/components/switch); [Dialog docs](https://developer.android.com/develop/ui/compose/components/dialog); [Compose accessibility defaults](https://developer.android.com/develop/ui/compose/accessibility/api-defaults)

#### 明确禁止逐字复制到 Android 的 web-only 设计

- 不复制 `position:fixed` viewport horizon、scroll proximity JS、`requestAnimationFrame`、CSS custom-property light response。Android 页面应静态、稳定；摄影画面上不能覆盖改变观感的光学层。— [optics.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/optics.css#L47-L75); [scripts 入口说明](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/README.md#L91-L101)
- 不复制全屏 SVG turbulence grain、mask-image、conic-gradient Dusk、P3 CSS colour、backdrop-filter。它们是 web 渲染技巧，会增加 GPU/合成成本并污染照片/取景判断。Dusk 若以后启用，只能成为非摄影空状态的静态、低透明度品牌背景，而且不能产生状态语义。— [dusk.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/dusk.css#L1-L14); [optics.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/optics.css#L38-L45)
- 不复制 Morning 的 Georgia/Times Hero。UltraCam 没有营销 Hero，Android 也不保证这些字体；继续用 Sora + 系统 CJK fallback。— [morning.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/morning.css#L36-L50); [UltraCam Type.kt](file:///home/pluto/Project.UltraCam/core/ui/src/main/java/com/ultracam/app/ui/theme/Type.kt#L13-L26)
- 不复制 `.qz-wordmark` 的六条 CSS text bands、hover、pointer cursor、sticky nav、`ch` measures、web breakpoints、half-pixel SVG positioning或 `text-wrap:balance`。UltraCam 的品牌标题保持单色；Android focus/pressed/selected 替代 hover；布局按可用 window/composable constraints。— [wordmark 限制](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/guidelines/components.md#L35-L50); [Android adaptive layouts](https://developer.android.com/develop/ui/compose/layouts/adaptive/support-different-display-sizes)
- 不把 web 1px 当作物理屏幕 1px。Compose 结构线统一 1dp，Canvas stroke 用 density 换算；不要散落 `0.5dp` 对齐 hack。
- 不照搬“只有 opacity/color 动”的 web 实现去禁用 Android 系统级 ripple、overscroll、dialog 或 system permission transitions；保留平台反馈，但产品自定义动画不位移、不缩放、不弹跳。Material 3/Compose 已提供平台 ripple 与 overscroll。— [Android Material 3 system UI](https://developer.android.com/develop/ui/compose/designsystems/material3)

### Inferences

- **Morning 推荐策略：** Dark 继续默认且 Capture/Detail viewer 永远使用 dark media workspace；如果产品决定提供 Morning，只让 Permission、Gallery chrome、Settings、Capabilities 使用显式 app preference，不跟随 OS。照片/取景像素本身不着色。这个 route exception 应写入 `docs/DESIGN.md`。— [更新 AGENTS.md](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/AGENTS.md#L3-L6)
- **Dusk 推荐策略：** 本轮 Android 重构不实现。它是可选装饰且依赖 web masks/grain；极简目标、摄影准确性与性能都不需要它。保留在 vendored source，不进入 `Qz` product tokens。— [dusk.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/dusk.css#L1-L14)
- **DX 结构：** 保持 `core:ui` 单一 token source；给 `UltraCamTheme(theme: QzTheme = Dark)` 增加完整 Dark/Morning palettes 时再加 enum，不引入设计系统框架。Material components 从 `MaterialTheme` 取颜色/字体/shape，自绘相机控件从 `Qz` semantic token 取值。— [当前 Theme.kt](file:///home/pluto/Project.UltraCam/core/ui/src/main/java/com/ultracam/app/ui/theme/Theme.kt#L11-L39)
- **AX 不随删字删除：** 可见副标签可以删，但 control 的 localized `contentDescription`、role、stateDescription、live region、progress semantics 必须保留。Compose 官方也要求图标提供文本描述，并用正确 API取得默认语义。— [Compose accessibility defaults](https://developer.android.com/develop/ui/compose/accessibility/api-defaults)

### Gaps

- Morning 是否成为 UltraCam 用户选项属于产品决策；当前更新源只证明它是系统允许的显式主题，没有要求每个产品必须实现。
- Morning 的 elevated/dialog/inline-code tokens 不完整；若产品批准 Morning，应先在映射文档中确定这些 Android semantic surfaces，再实现。
- 本研究不运行设备或模拟器，无法验证 Sora/CJK fallback、fontScale 200%、keyboard/D-pad focus ring与 TalkBack 顺序；应由截图测试和后续 Android accessibility test 覆盖。

## UltraCam 现有哪些规则已过时或冲突？每个页面应怎样重构？

### Takeaway

`docs/DESIGN.md` 的 Dark-only、旧字号/圆角/blur、`InkQuiet`、滑入式再编辑面板与 1600ms feedback 已过时或冲突。页面层更大的问题是常驻说明、副标签、重复入口和调试信息：重构应保留动作、状态、必要错误与破坏性后果，删去 slogan、平台科普、系统路径说明、重复模式标签和 settings descriptions；TalkBack 文案继续存在。

### Cited Findings

#### stale/conflicting rules 清单

| 现有规则/实现 | 冲突 | 改法 |
|---|---|---|
| `docs/DESIGN.md`: 永远 `#000`、没有浅色模式 | 更新源允许显式 Morning | 写“Dark 默认；Morning opt-in；不随 OS”，并记录 route policy |
| `InkQuiet #7B7B7B` | 源 token 是 `#666666` | 改 token/文档与 contrast test |
| 32/22/16/14/11–12sp ramp | 更新 source 尤其放大 control/meta | 用新的 Android ramp，保留 fontScale |
| Primary radius 5dp | 更新 token 8px | Compose primary 8dp；outline 6dp |
| Nav/stage blur 16/20 | 更新 10/6，且 Android 不应复制 CSS blur | 从 Android rule 删除 blur 数字；用 opaque surfaces |
| “再编辑面板从底部升起” | 硬规则禁止位移动画 | 改为固定 inline controls 或 Android-native sheet only when product explicitly accepts native motion |
| 保存 LED 1600ms | 更新 token feedback 1800ms，代码已 delay 1800ms | 文档统一 1800ms |
| “状态色之外还有说明文字” | 用户要求删 explanatory/secondary copy | 改成“颜色 + geometry/position/accessible state”；可见文字只在歧义或错误时出现 |

证据：— [现有 DESIGN dark/quiet/type/shape](file:///home/pluto/Project.UltraCam/docs/DESIGN.md#L12-L80); [现有 DESIGN detail/feedback](file:///home/pluto/Project.UltraCam/docs/DESIGN.md#L94-L100); [现有 checklist](file:///home/pluto/Project.UltraCam/docs/DESIGN.md#L134-L145); [更新 AGENTS.md](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/AGENTS.md#L1-L15); [更新 scale.css](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/tokens/scale.css#L41-L66)

- 当前 Theme 强制单一 dark theme，MainActivity 也固定浅色 system-bar icons，若采用 Morning 必须一起改 system bar appearance；否则 Morning 只会改 content 而破坏系统栏可读性。— [Theme.kt](file:///home/pluto/Project.UltraCam/core/ui/src/main/java/com/ultracam/app/ui/theme/Theme.kt#L7-L39); [MainActivity.kt](file:///home/pluto/Project.UltraCam/app/src/main/java/com/ultracam/app/MainActivity.kt#L48-L74)
- 当前 settings 每个 toggle 都有常驻 description，另有 formats note、about paragraph、LUT import description；Gallery 也常驻 system note。这些正是用户要求删除的 explanatory/secondary copy。— [SettingsScreen.kt](file:///home/pluto/Project.UltraCam/feature/settings/src/main/java/com/ultracam/app/feature/settings/SettingsScreen.kt#L114-L200); [Settings LUT/about](file:///home/pluto/Project.UltraCam/feature/settings/src/main/java/com/ultracam/app/feature/settings/SettingsScreen.kt#L200-L319); [GalleryScreen.kt](file:///home/pluto/Project.UltraCam/feature/gallery/src/main/java/com/ultracam/app/feature/gallery/GalleryScreen.kt#L316-L381)
- Capture 顶部同时显示 mode、resolution、manual、flash、capabilities、settings、gallery，底部再次显示 photo/video、gallery、RAW 及 RAW mode；常驻 `hint_dual_ready` 和保存文字又增加噪声。— [Capture top bar](file:///home/pluto/Project.UltraCam/feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt#L414-L531); [Capture status](file:///home/pluto/Project.UltraCam/feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt#L551-L658); [Capture bottom](file:///home/pluto/Project.UltraCam/feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt#L826-L909)
- 当前 custom Toggle 是点/环视觉，不具备 Material Switch 的 thumb/track drag affordance；它虽有 `Role.Switch` 和整行 48dp touch target，但 Android-native equivalent 更易理解。— [Controls.kt ToggleRow](file:///home/pluto/Project.UltraCam/core/ui/src/main/java/com/ultracam/app/ui/components/Controls.kt#L169-L238); [Android Switch docs](https://developer.android.com/develop/ui/compose/components/switch)

#### 全局极简内容规则

- **默认只显示：** 页面标题（能由上下文推断时也可省）、当前值、主要动作、必要导航、当前异常/需要人介入状态。
- **移除可见 copy：** slogan、kicker、隐私口号、平台能力科普、保存路径、实现细节、重复状态、每行 description、显而易见的 empty-state body。
- **条件显示：** permission rationale 一句；disabled 原因一行；destructive confirmation 的实际后果；降级/失败与下一步；Capabilities 中用户主动展开的 reason。
- **AX 保留：** 删除的视觉 labels 转入 localized semantics；图标、开关、slider、图片、状态和点击结果继续有 role/state/action/live-region 信息。— [Compose accessibility defaults](https://developer.android.com/develop/ui/compose/accessibility/api-defaults)

#### 逐页翻译指南

1. **Permission**
   - 删 `permission_kicker` 与底部 `permission_note`；标题 + 一句当前状态 rationale + 一个白色 primary action。首次说明可写“拍照需要相机权限”；麦克风说明等真正进入录像授权时再出现。
   - DENIED 保留“重试”；PERMANENTLY_DENIED 保留“打开系统设置”，不再同时放第二个链接。系统权限弹窗是 Android 原生界面，不做 Quetzalcoatl 仿制。
   - Dark 使用静态黑背景；Morning 若获批可用暖白 palette，但不复制 serif Hero。当前多段结构见源。— [PermissionScreen.kt](file:///home/pluto/Project.UltraCam/core/ui/src/main/java/com/ultracam/app/ui/components/PermissionScreen.kt#L28-L127)

2. **Capture**
   - 预览占主导。顶部只留必要的 flash、manual、settings；Gallery 只保留底部一个入口；Capabilities 移到 Settings。删除常驻 resolution 与 `DUAL_READY` copy；双摄正常用 LED/几何状态表达，只有降级时显示 Amber 单行 rail。
   - Photo/Video、layout、style 分三层按使用频率组织：底部模式 selector + shutter 是第一层；style 是横向 rail；layout/manual/RAW 是按需展开的工具层。工具层关闭时不显示解释或 raw mode label。
   - 保存成功只用 Ice LED 1800ms + TalkBack live region；部分失败/RAW/HDR 多产物才显示一句文本。错误 rail 保留 Retry/Dismiss，但把“点此关闭”改为“关闭”。
   - PiP drag/pinch、focus、shutter、recording timer 是相机原生 interaction，可保留；不要给它们加 spring/scale。预览与照片上不叠 horizon/grain。— [Capture layout](file:///home/pluto/Project.UltraCam/feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt#L333-L411); [PiP gestures](file:///home/pluto/Project.UltraCam/feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt#L1145-L1182)

3. **Gallery**
   - 保留 header + 3-column edge-to-edge hairline grid；删除 `gallery_system_note`。
   - Empty state 只显示“还没有照片”；删“拍下的成片会出现在这里”。Loading 用语义化静态状态/小 signal，不放居中解释段。
   - 每格无可见文件名；contentDescription 继续用 item label。缩略图失败的 dash 可以保留为 neutral placeholder。— [GalleryContent](file:///home/pluto/Project.UltraCam/feature/gallery/src/main/java/com/ultracam/app/feature/gallery/GalleryScreen.kt#L262-L399)

4. **Detail / re-edit**
   - 图片占主导；toolbar 只留 back/share/delete，可删泛化标题“照片”。Delete 继续用 `AlertDialog`，因为它是不可逆动作；正文压缩成准确后果，不写内部账本实现。
   - Style、intensity、layout 放在图片下方的固定、可滚动 edit dock；不实现“从底部升起”的自定义动画。只读照片隐藏编辑 controls，显示一条“缺少原图”状态，不把整套 disabled controls 留在屏幕。
   - Save as new 是本页唯一 white primary；saved 用 Ice signal/live region，错误用 Amber + Retry。— [DetailContent](file:///home/pluto/Project.UltraCam/feature/gallery/src/main/java/com/ultracam/app/feature/gallery/DetailScreen.kt#L470-L675); [Delete dialog](file:///home/pluto/Project.UltraCam/feature/gallery/src/main/java/com/ultracam/app/feature/gallery/DetailScreen.kt#L708-L750)

5. **Settings**
   - 用 section label + 单行 setting + native `Switch`；默认删所有 descriptions。`前后同拍`、`前置镜像`、`构图网格`、`保留原图`、`水印`、`HEIF`、`HDR` 已足够表达。
   - Disabled HEIF/HDR 只在该行显示短原因；删全局 `settings_formats_note`。Capabilities 作为单行 navigation row。LUT 行只显示名字与必要的 `33³/65³` meta；导入行不再解释“出现在末尾”。
   - About 只留 `UltraCam <version> · AGPL-3.0`；删本地应用宣传段。若 Morning 获批，主题 selector 应放在 Settings，但只在产品拍板后加入。— [SettingsContent](file:///home/pluto/Project.UltraCam/feature/settings/src/main/java/com/ultracam/app/feature/settings/SettingsScreen.kt#L93-L334)

6. **Capabilities**
   - 这是用户主动进入的诊断页，允许高信息密度；保留 label/value rows、format levels、camera list 和 Refresh。删底部 AOSP 平台科普段。
   - 默认 reason 只对 `UNVERIFIED/UNSUPPORTED` 显示，`VERIFIED/DECLARED` 的细节放展开/secondary detail；状态必须同时有词，不只靠 Ice/Amber。
   - 不把网页 rail 变成卡片；继续用 full-width rows + hairlines。设备字符串和尺寸使用 13–14sp mono，允许换行。— [CapabilityScreen.kt](file:///home/pluto/Project.UltraCam/feature/capabilities/src/main/java/com/ultracam/app/feature/capabilities/CapabilityScreen.kt#L73-L188); [FormatRow](file:///home/pluto/Project.UltraCam/feature/capabilities/src/main/java/com/ultracam/app/feature/capabilities/CapabilityScreen.kt#L234-L274)

7. **Dialogs and transient states**
   - Delete/LUT removal 保留 Android `AlertDialog`；Dialog 是原生 interruptive confirmation，不应用 hairline rail 替代。按钮只写“取消/删除”或“取消/移除”。— [Android Dialog docs](https://developer.android.com/develop/ui/compose/components/dialog)
   - Busy overlay、loading、saved/error 的可见文字按“用户是否需要决定下一步”裁剪；TalkBack live regions 不裁剪。

### Inferences

- **Linear/Apple Notes cleanliness 的布局实现：** 用层级、位置、whitespace、hairline 和唯一主操作建立理解，不用在删字后补图标标签或 tooltip。若一组 controls 需要说明才能懂，调整分组与控件类型。
- **摄影产品例外：** Camera/Detail 的黑色工作区属于功能约束；即使 Morning 获批也保持黑色 media surface，避免环境色改变预览判断。其它 chrome 可使用 Morning palette。— [Morning 是显式例外](file:///home/pluto/profile-readme/Quetzalcoatl%20design%20system/AGENTS.md#L3-L6)
- **AX 与视觉极简并行：** 视觉文本减少后，semantics test 的重要性上升；现有 `contentDescription`、`stateDescription`、roles、liveRegion 与 slider progress semantics 是应保留的基础。— [Atoms semantics](file:///home/pluto/Project.UltraCam/core/ui/src/main/java/com/ultracam/app/ui/components/Atoms.kt#L144-L207); [Controls semantics](file:///home/pluto/Project.UltraCam/core/ui/src/main/java/com/ultracam/app/ui/components/Controls.kt#L77-L126)
- **响应式：** 页面级 compact/medium/expanded 决策集中在 route/content shell；nested controls 根据实际约束布局，不读取设备型号或固定屏幕宽度。— [Android adaptive layouts](https://developer.android.com/develop/ui/compose/layouts/adaptive/support-different-display-sizes)

### Gaps

- 删除哪些 settings descriptions 是否会影响首次理解，需要截图/可用性验收；本轮约束要求先删，只有具体误解证据才能加回一句。
- Capture 顶栏最终保留哪 3 个动作、Morning 是否面向用户、Detail 是否使用 native bottom sheet 都是产品交互选择；上述指南给出与当前目标最一致的默认答案。
- 不使用设备或模拟器，因此页面重构完成后仍需 Compose screenshot 覆盖 compact/expanded、中文/英文、fontScale，以及后续 TalkBack/keyboard 真机验收。

## 如何记录 snapshot/version/source 才能防止漂移？

### Takeaway

继续使用“完整、不可就地修改的 vendored snapshot + 独立 Android mapping”模式，但升级只接受 clean upstream commit。`SNAPSHOT.md` 必须同时记录 upstream commit、UTC 时间、相对路径、规范化内容 hash、文件范围和 Compose mapping revision；`docs/DESIGN.md` 只写 Android 差异，不复制 token 数值表。

### Cited Findings

- 现有 `SNAPSHOT.md` 已记录上游仓库、路径、commit、commit/snapshot 时间、字体许可、复制范围和“不要就地修改”；这个边界是正确的。— [SNAPSHOT.md](file:///home/pluto/Project.UltraCam/design/quetzalcoatl/SNAPSHOT.md#L1-L48)
- 现有说明“UltraCam 从此只认这份记录，不再追踪上游”会掩盖人工升级流程；应改为“runtime/build 只认 vendored snapshot；上游升级由显式 vendoring 操作完成”。— [SNAPSHOT.md](file:///home/pluto/Project.UltraCam/design/quetzalcoatl/SNAPSHOT.md#L1-L4)
- 本次研究的更新源不是 clean commit；因此当前可描述为 `repo HEAD 9ddac9… + dirty design-system working tree`，不能合法替换成一个 commit ID。规范化 tar hash（排序文件、mtime=epoch、uid/gid=0）为 `a17497f4d3a7243d75f73d7d0bd97e72865ead6d1834f4582a511e70ff806f3f`；当前 vendored 内容（排除 `SNAPSHOT.md`）为 `480c696a1a254dfbd468dfd1610749f51863e68acfe5dce1af9b82fd3f584ae9`。这些 hash 只用于本次 dirty-tree research identification，新快照必须在上游提交后重算。

#### 推荐 `SNAPSHOT.md` schema

```markdown
# Quetzalcoatl snapshot

- source_repository: https://github.com/PlutoKeating/PlutoKeating
- source_path: Quetzalcoatl design system/
- source_commit: <40-char clean commit>
- source_commit_time_utc: <ISO-8601>
- snapshot_time_utc: <ISO-8601>
- source_worktree: clean
- content_archive_sha256: <normalized tar hash, excluding SNAPSHOT.md>
- vendoring_policy: exact-copy
- compose_mapping: docs/DESIGN.md
- compose_mapping_revision: <UltraCam commit that updates mapping>
- font_licenses: SIL-OFL-1.1
```

`snapshot_scope` 继续列出每个目录/文件；Morning/Dusk 必须进入范围。内容 hash 命令应写入文档，例如：

```bash
tar --sort=name --mtime='UTC 1970-01-01' --owner=0 --group=0 \
  --numeric-owner --exclude='./SNAPSHOT.md' -cf - \
  -C design/quetzalcoatl . | sha256sum
```

### Inferences

- **升级门禁：** 上游 `git status --short -- 'Quetzalcoatl design system'` 必须为空；复制整个目录；恢复/更新 `SNAPSHOT.md`；验证 normalized hash；再更新 `docs/DESIGN.md` 与 Compose token tests。dirty source 只能研究，不能发布为版本。
- **避免双份真相：** `docs/DESIGN.md` 不再抄整张 CSS token 数值；改为记录 snapshot id、Android semantic mapping、native substitutions、route theme policy和明确的 web-only exclusions。实际 Compose 数值只在 `core/ui/.../Tokens.kt`，并在文件头写 `Quetzalcoatl source_commit`。— [当前 Tokens.kt 单一来源意图](file:///home/pluto/Project.UltraCam/core/ui/src/main/java/com/ultracam/app/ui/theme/Tokens.kt#L7-L10)
- **漂移测试：** 保留/扩展 `ContrastTokenTest`，增加 Dark/Morning semantic contrast、禁止产品层直接出现 design colours、control minimum 48dp 的 component tests；不测试 CSS class 本身。截图基线覆盖每个 destination 的 Dark，Morning 仅在产品批准后加入。
- **上游 drift 单独记录：** README/guidelines 与 token code 的不一致写进 snapshot notes 的 `Known upstream inconsistencies`，不修改 vendored 文件；下一次升级对照时才能判断是 upstream 修复还是本地误改。

### Gaps

- 新版上游 commit 尚不存在；最终 `source_commit`、commit time 与 clean archive hash 必须在上游提交后填写。
- `compose_mapping_revision` 只有 UltraCam 实现提交产生后才能记录。
- 是否把 normalized hash 生成做成现有工具脚本属于实现选择；本研究不建议增加依赖，shell/tar/sha256sum 已足够。
