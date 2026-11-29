# Project.UltraCam

[github.com/PlutoKeating/Project.UltraCam](https://github.com/PlutoKeating/Project.UltraCam) · AGPL-3.0

应用名：**UltraCam** · 包名：`com.ultracam.app`

Android 原生（Kotlin）相机应用：复刻 iPhone 18 的**前后双摄画中画**拍摄与**摄影风格**调色。

- **双摄照片**：前置 + 后置同时取景，一次快门产出一张画中画合成照片；原图与风格参数一并保留，可事后重排布局、重调风格。
- **双摄视频**：前后画面实时合成为一条 MP4（第二里程碑）。
- **摄影风格**：接近 iPhone「摄影风格」的调色系统——色调/色温/强度 + 柔肤、光晕、底片、颗粒，并支持 `.cube` LUT 导入。

> 本项目不是 Apple 产品的移植，也不分发 Apple 的私有参数或 LUT。风格为公开资料基础上的独立实现，使用自有命名。

## 当前状态

| 阶段 | 状态 |
|---|---|
| 需求调研与方案选型 | ✅ [docs/RESEARCH.md](docs/RESEARCH.md) |
| 架构与决策确认 | ✅ [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) |
| 工程脚手架（M1） | 🟡 进行中 |
| 双摄照片（M3） | ⬜ 待开始 |

路线图见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#11-路线图)。

## 文档

| 文档 | 内容 |
|---|---|
| [AGENTS.md](AGENTS.md) | 开发流程规范（强制阅读） |
| [docs/RESEARCH.md](docs/RESEARCH.md) | 平台能力边界、社区方案盘点、设备覆盖数据 |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | 模块划分、管线设计、降级阶梯、路线图 |
| [docs/API.md](docs/API.md) | 模块间接口契约 |
| [docs/QUICK_START.md](docs/QUICK_START.md) | 构建、安装、首启验收步骤 |

## 技术栈

Kotlin · Jetpack Compose · CameraX 1.7 · Hilt · GLES 3.0 / AGSL · MediaStore
minSdk 33 / compileSdk 37 / JDK 17

## 构建

本仓库的开发环境是手机 proot（aarch64），无法承载 Gradle 依赖下载，**构建在本地 Android Studio 完成**。完整步骤见 [docs/QUICK_START.md](docs/QUICK_START.md)。仓库另附 GitHub Actions 构建模板（`docs/ci/android.yml`）作为可选云端通道，启用方式见文件头部说明。

## 已知限制

- 前后并发是设备可选能力，约四分之一的存量设备支持；不支持时自动切换为「顺序拍摄 + 合成」。
- 并发状态下单张照片受平台限制约 1920×1440（约 2.7MP）；顺序模式不受此限。

## 许可证

[AGPL-3.0](LICENSE)。
