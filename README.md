# UltraCam

Android 原生（Kotlin）相机应用：复刻 iPhone 18 的**前后双摄画中画**拍摄与**摄影风格**调色。

- 双摄照片：前置 + 后置同时取景，一次快门产出一张画中画合成照片（并保留可选的原图 + 风格参数，支持事后重排与再编辑）。
- 双摄视频：前后画面实时合成为一条 MP4。
- 摄影风格：接近 iPhone「摄影风格」的调色系统（色调/色温/强度 + 柔肤、光晕、底片、颗粒）。

> 本项目**不是** Apple 产品的移植，也不分发 Apple 的私有参数或 LUT；风格为公开资料基础上的独立实现。

## 当前状态

| 阶段 | 状态 |
|---|---|
| 需求调研与方案选型 | ✅ 完成，见 [docs/RESEARCH.md](docs/RESEARCH.md) |
| 架构设计 | 🟡 v0 提案，见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) |
| 决策确认 | 🟡 待人类确认（问题清单见 ARCHITECTURE 的「待决策」章节） |
| 代码实现 | ⬜ 未开始 |

## 文档

- [AGENTS.md](AGENTS.md) — 开发流程规范（强制阅读）
- [docs/RESEARCH.md](docs/RESEARCH.md) — 社区调研、平台能力边界、方案对比
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 模块划分、管线设计、状态机、降级策略
- [docs/API.md](docs/API.md) — 模块间接口契约

## 技术栈

Kotlin · Jetpack Compose · CameraX 1.7 · Hilt · GLES 3.0（3D LUT）· MediaStore

## 构建

本仓库的开发环境是手机上的 proot Ubuntu（aarch64），实测无法承载 Gradle 全量依赖下载（约 9–30 KB/s）。构建走远端 CI：推送到远端后由 GitHub Actions 产出 `app-debug.apk`，下载安装验收。详见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) 的「构建与验证」章节。

## 许可证

待定。
