[English](#english) · 简体中文

# Project.UltraCam

![Project.UltraCam](docs/assets/banner.svg)

[![License: AGPL-3.0](https://img.shields.io/badge/license-AGPL--3.0-blue.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&logoColor=white)](#设备兼容性)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2%2B-7F52FF?logo=kotlin&logoColor=white)](#技术栈)
[![CameraX](https://img.shields.io/badge/CameraX-1.7-4285F4?logo=android&logoColor=white)](#技术栈)
[![Compose](https://img.shields.io/badge/Compose-Material%203-4285F4)](#技术栈)
[![Status](https://img.shields.io/badge/status-M1%E2%80%93M7%20%E5%8F%91%E5%B8%83%E5%8A%A0%E5%9B%BA%E4%B8%AD-4ade80)](#路线图)

> 一台 Android 手机，同时打开前后摄像头，把两个世界叠进同一张照片——外加一套 iPhone 味道的调色。

**UltraCam** 是一个原生 Android 相机 App（Kotlin + Compose + CameraX），做两件 Android 上一直没人好好做的事：

1. **前后同框**：后置主画面 + 前置画中画，一次快门出一张合成照片，两个人都能入画。
2. **摄影风格**：接近 iPhone「摄影风格」的调色系统——色调、色温、强度，外加柔肤、光晕、底片和颗粒。

它不是 Apple 产品的移植，也不包含 Apple 的任何私有参数或 LUT。

> [!NOTE]
> M1–M7 原型正在做发布验证。普通顺序双摄拍照已在物理设备完成并读回 JPEG；四版式 MP4、双路 DNG/JPEG_R 与后台稳定性仍待物理验收。本仓库不含真机样张；构建见 [QUICK_START](docs/QUICK_START.md)，证据分层见 [VERIFICATION](docs/VERIFICATION.md)。

## 为什么又造一个相机 App

| 现状 | 问题 |
|---|---|
| iPhone 的 Dual Capture | 只有**视频**形态（FaceTime 场景），相机里拍不出一张前后合成照片 |
| 国产 ROM 的「双景录像」 | 是厂商相机 App 的私有功能，不对外开放 API，第三方 App 用不上 |
| Android 开源相机 | 要么只做单摄，要么只做 LUT 播放器，没有「照片画中画 + 调色」的完整链路 |

UltraCam 补的就是这块空白：把**照片级**的前后同框做成可复用的开源实现，并在同一套渲染管线里接上风格系统。

## 能做什么

### 让两个人同时入画

后置拍风景、前置拍自己。画中画小窗可以拖动、缩放、一键换主次——不再需要"先拍一张、再翻转拍一张、回来手动 P 图"。

### 一次快门，两个世界

并发机型上，一次快门分别向前后镜头发起拍摄，再由应用合成。两路不保证同一瞬间曝光。

### iPhone 风格，不叫 iPhone 的名字

10 款自研风格共享曲线、色温、质感与颗粒参数，也可导入 `.cube` 查找表（LUT）。拍摄页在后台预加载选中项及附近的 LUT；实时取景只用色彩矩阵近似，不逐像素应用 LUT。看导入效果请对照风格缩略图和处理后的照片，两者走完整像素管线。

### 拍坏了，还能改

原图和参数分开存：相册里换版式、换风格、调强度，都只是重新渲染一遍，不损失原始像素。

## 四种版式

| 版式 | 适用场景 |
|---|---|
| 角落画中画 | 默认形态，最接近 iPhone 的观感 |
| 上下分屏 | 双人对话、Vlog 站位 |
| 左右分屏 | 前后面平行叙事 |
| 全幅叠化 | 两路铺满画面，以透明度叠加 |

双摄录像也使用这四种版式。开录前可换版式或主次，分屏会分别居中裁切两路画面。开始录制至收尾期间锁定版式，停止后再改。单后置录像始终是单画面。

## 界面长什么样

![拍摄界面示意](docs/assets/ui.svg)

<sub>取景、风格条、最近照片与快门保持在主层；手动、RAW 和版式按需从 Tools 展开。</sub>

## 它是怎么工作的

![一次快门的完整旅程](docs/assets/flow.svg)

<sub>照片采集两路静态图像，再在应用内合成。</sub>

照片在后台复制 CameraX 返回的 JPEG 字节，再由 CPU 合成。双摄视频把真实后置、前置相机分别绑定到中间纹理的左右半区；同一个处理器按所选版式重新取样，向取景与 CameraX Recorder 提供合成画面，最终保存一条 MP4。

## 架构全景

![UltraCam 架构全景](docs/assets/architecture.svg)

<sub>五个职责边界清晰的阶段，加一条明确的降级阶梯。</sub>

代码按 Gradle 模块拆分，包名保持 `com.ultracam.app.*`：

```text
app/                   Application、权限入口、导航、AppGraph 组装
core/model/            跨模块 DTO、几何、风格参数与设置快照
core/style/            曲线、LUT、风格合成与像素渲染
core/gallery/          sidecar 数据与编解码
core/camera/           能力探测、会话编排、拍照/录制、RAW/手动控制
core/render/           CPU 合成、ImagePipeline、JPEG、预览近似、水印
core/storage/          设置、原图、MediaStore、LUT 文件、HEIF 导出
core/ui/               共享资源 R、Quetzalcoatl 主题与 Compose 组件
feature/capture/       取景、快门、风格条、版式、录制与 RAW
feature/gallery/       相册、详情、再编辑、分享与删除
feature/settings/      设置开关与 .cube 导入
```

依赖方向是 `feature/* → core/*`。`app` 依赖全部 feature，以及组装直接使用的 `core:camera`、`core:render`、`core:storage`、`core:style`、`core:ui`；完整边界见 [ARCHITECTURE](docs/ARCHITECTURE.md)。

## 设计语言

界面遵循 **Quetzalcoatl design system**：纯黑画布、几乎看不见的冰蓝与琥珀光、1px 发丝线分组、白色是唯一的实心。颜色只承载两种含义——冰蓝是「自动、已验证、已完成」，琥珀是「需要人」。

系统本体完整记录在 [`design/quetzalcoatl/`](design/quetzalcoatl/)，落地规则见 [docs/DESIGN.md](docs/DESIGN.md)。

## 设备兼容性

前后并发是 Android 的**可选**能力，不是平台标配：

- 平台只保证并发时 720p 预览 + 1440p 拍照，单张并发照片上限约 **2.7MP**。
- 存量设备中约 **23%** 真正支持前后并发（样本约 12 万台，多数为三星）。
- 存在「声明支持却崩溃」和「能拍但 API 返回空」两类反例。

所以 UltraCam 的降级路径是产品的一部分：

```text
双摄并发  →  顺序拍摄合成  →  单摄 + 说明原因
```

任何一级不可用，都会明确告诉你原因，而不是悄悄拍出一张糊图。

双路 DNG 和双路 Ultra HDR 是独立的快门路径。相机必须通过 Camera2 对该格式、两个真实 ID 与输出尺寸的整对配置查询；RAW 可在本项目支持的 Android 13+ 上查询，JPEG_R 还要求 Android 14+。高级原片拍摄会短暂中断取景。未获准时 RAW 按能力顺序拍摄或只拍后置，HDR 回普通双摄；若请求已经提交，只保留成功路并报告缺失，不补拍。只有实含增益图的 JPEG_R 才保存为 HDR 原片，风格与水印留给独立的 SDR 处理版。

## 安装

目前没有发布 Release，请从源码构建（需要 JDK 17 与 Android SDK；Android Studio 可选）：

```bash
git clone https://github.com/PlutoKeating/Project.UltraCam.git
cd Project.UltraCam
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

没有 adb？把 `app-debug.apk` 拷进手机，用文件管理器点击安装。

首启先显示相机权限说明，点按主按钮后才弹出系统授权；首次拒绝仍可重试，永久拒绝时请去系统设置开启。首次录像再请求麦克风和通知权限，拒绝麦克风仍可无声录像。取景页顶部只有闪光灯与设置；底部为最近照片、快门与 Tools。相机能力由后台探测并直接门控并发、RAW、HDR 与 HEIF，最终以绑定成功及实际保存的文件为准。

## 技术栈

| 层 | 选型 |
|---|---|
| 语言 / UI | Kotlin · Jetpack Compose · Material 3 |
| 相机 | CameraX 1.7（并发相机、合成模式、Camera2Interop） |
| 渲染 | 自建像素管线（Kotlin，含 3D LUT 四面体插值）· RenderEffect 色彩矩阵取景近似 |
| 存储 | MediaStore + `IS_PENDING`，成片写 `Pictures/UltraCam`，RAW 写 `DCIM/UltraCam` |
| 依赖 / 构建 | 11 个 Gradle 模块 + 显式依赖图 `AppGraph` · AGP 9.5.3 · Gradle 9.9.3 · Kotlin 2.4.21 · minSdk 33 / compileSdk 37.1 |

## 路线图

| 里程碑 | 内容 | 状态 |
|---|---|---|
| M1 | 工程脚手架、导航、权限、设备能力探测与功能门控 | 原型已实现，发布加固中 |
| M2 | 单摄拍照 + MediaStore 落盘 | 原型已实现，发布加固中 |
| M3 | 双摄并发拍摄 + 应用内画中画合成 + 顺序降级 | 原型已实现，发布加固中 |
| M4 | 风格系统：10 款风格、曲线/LUT、质感与颗粒 | 原型已实现，发布加固中 |
| M5 | 相册与再编辑（sidecar + 原图重渲染） | 原型已实现，发布加固中 |
| M6 | 双摄录像（合成模式 + 拖动画中画） | 原型已实现，发布加固中 |
| M7 | RAW（DNG）、Ultra HDR、HEIF 导出、水印、`.cube` 导入 | 原型已实现，发布加固中 |

> 真机行为需按 [VERIFICATION](docs/VERIFICATION.md) 的清单验收，特别是预览与解码 MP4 的版式、锁屏录制及两路高级原片。

## 常见问题

<details>
<summary>为什么我的手机没有双摄入口？</summary>

你的设备没有向系统声明前后并发能力。App 会自动切到「顺序拍摄」：先拍后置，引导你翻转，再拍前置，最后合成。效果一致，代价是两次快门。
</details>

<details>
<summary>双摄照片为什么只有约 2.7MP？</summary>

这是 Android 平台的并发流上限，由相机 HAL 决定，任何第三方 App 都绕不过。想要全分辨率，请用顺序拍摄模式。
</details>

<details>
<summary>会不会提取 iPhone 的滤镜参数？</summary>

不会。风格基于公开资料与自建 LUT 独立实现，命名也是自研的。我们只追求观感接近，不做像素级宣称，也不分发 Apple 的任何资产。
</details>

<details>
<summary>为什么用 AGPL-3.0？</summary>

AOSP 相机逻辑、CameraX 等依赖均为 Apache-2.0，与 AGPL-3.0 兼容。选择强 copyleft 是为了保证任何基于 UltraCam 的服务端或衍生产品都回馈社区。
</details>

## 文档

| 文档 | 内容 |
|---|---|
| [docs/QUICK_START.md](docs/QUICK_START.md) | 构建、安装、首启验收与排障 |
| [docs/DESIGN.md](docs/DESIGN.md) | Quetzalcoatl 在本项目的落地：令牌映射、相机页规则、图示规范 |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | 模块划分、双摄管线、降级阶梯、路线图 |
| [docs/RESEARCH.md](docs/RESEARCH.md) | 平台能力边界、社区方案盘点、设备覆盖数据 |
| [docs/API.md](docs/API.md) | 模块间接口契约 |
| [docs/VERIFICATION.md](docs/VERIFICATION.md) | 验证记录：做了什么、怎么复现、哪些必须真机验 |
| [docs/PRIVACY.md](docs/PRIVACY.md) | 相机、麦克风与通知权限；原片、成片和分享的数据去向 |
| [design/quetzalcoatl/](design/quetzalcoatl/) | 设计系统快照（tokens、组件、图法、字体） |
| [AGENTS.md](AGENTS.md) | 项目开发流程规范 |

> 文中图示均为手写 SVG，由 [tools/gen_assets.py](tools/gen_assets.py) 生成；改图后跑一次脚本即可，无需设计工具。

## 参与

- 有设备兼容性情报（尤其是「支持双摄」或「双摄崩溃」的机型）：开 issue，附上机型、系统版本、复现步骤与 `UltraCam` / `CameraX` 日志。
- 想贡献代码：先读 [AGENTS.md](AGENTS.md) 与 [docs/API.md](docs/API.md)，再按模块提 PR。
- 只想要双摄样张：自己拍一张，比看别人的样张更可信。

---

## English

**Project.UltraCam** is a native Android camera app (Kotlin, Jetpack Compose, CameraX 1.7) that captures the front and rear cameras simultaneously and composites them into a single picture-in-picture photo, then applies an iPhone-style photographic-look pipeline (tone curve, 3D LUT, skin-softening, glow, film grain).

The iPhone's Dual Capture is video-only, and OEM "dual view" modes are private to their own camera apps. UltraCam builds the missing piece in the open: photo-grade front+back compositing, with a truthful capability probe and a sequential-capture fallback for devices that lack concurrent streaming.

The repository contains 11 Gradle modules: one `app` assembly module, seven `core/*` modules, and three `feature/*` modules. Features depend on core modules; the app owns navigation and the explicit `AppGraph`.

Dual video offers corner PiP, top/bottom split, left/right split and full-frame blend. Fixed rear/front inputs feed one layout processor for preview and MP4. Splits center-crop each view. Choose the layout and primary lens before recording; both stay locked through finalization. Rear-only video has no second layer.

Current verification records 8/8 host JVM geometry and lifecycle tests. Android MP4 instrumentation sources exist but were not run in this batch, and physical-device decoding remains pending; see [VERIFICATION §20](docs/VERIFICATION.md#20-当前验证状态).

Concurrent originals require a Camera2 query for the **pair** of camera IDs and outputs: RAW on Android 13+ within this app, JPEG_R on Android 14+. These are separate shutter actions. Before submission RAW can fall back to sequential or rear-only capture; HDR can fall back to ordinary dual JPEG. After submission the app keeps successful originals without reshooting a missing view. Only files with a gain map are published as HDR; the styled composite is SDR. Device validation requires reading back the originals and the MP4.

CameraX photo callbacks copy JPEG bytes off the main thread. The capture screen preloads a bounded window of imported LUTs in the background. Live grading is a color-matrix approximation; photo thumbnails and processed photos use the full LUT.

Licensed under AGPL-3.0. Not affiliated with Apple; no Apple assets or parameters are used.

<div align="center">

**[⬆ 回到顶部](#projectultracam)**

</div>
