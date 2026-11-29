# Quetzalcoatl — 快照记录

> 本目录是 **Quetzalcoatl design system** 的一次性完整快照。UltraCam 从此只认这份记录，不再追踪上游。

## 来源

| 项 | 值 |
| --- | --- |
| 上游仓库 | https://github.com/PlutoKeating/PlutoKeating |
| 上游路径 | `Quetzalcoatl design system/` |
| 上游提交 | `579400a39d497ad2f5a4775b08486a527579f8ca` |
| 提交时间 | 2026-11-28T08:01:07Z |
| 快照时间 | 2026-11-29 |
| 版权 | PlutoKeating |
| 字体许可 | SIL OFL 1.1（`fonts/LICENSE-sora.txt`、`fonts/LICENSE-jetbrains-mono.txt`） |

## 快照范围

整目录逐字复制，未做任何修改：

```
AGENTS.md               硬性规则（11 条，违反其一即不是 Quetzalcoatl）
CLAUDE.md               指向 AGENTS.md
README.md               艺术方向、原则、视觉基础、目录与用法
SKILL.md                agent 使用清单
Showcase.html           活样张页
styles.css              唯一入口
tokens/                 colors / typography / scale / optics / base / fonts
components/components.css
guidelines/components.md  组件结构与状态
guidelines/diagrams.md    图的画法（本项目图示的唯一依据）
scripts/optics.js       滚动耦合的光学响应
fonts/                  Sora 400/500/600、JetBrains Mono 400/500（Latin 子集）
```

## 为什么不再追踪上游

本项目是 Android 客户端，不是在维护设计系统本身。固定一个版本可以保证：

- 图示与将来的 Compose 主题处于同一套数值上，不会因为上游改动而漂移；
- 构建可复现，不依赖外部仓库；
- 需要升级时，整目录替换并更新本文件即可。

## 使用约束

- **不要就地修改**本目录下的 token 或组件样式。UltraCam 的适配写在 `docs/DESIGN.md`，通过映射层使用系统，而不是改写系统本身。
- 新增的组件、状态或图示语法，先记在 `docs/DESIGN.md`，再考虑是否回写上游。
- `Showcase.html` 需要在其所在目录打开才能加载 `styles.css` 与字体。
