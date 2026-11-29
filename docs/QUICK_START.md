# 快速开始

> 目标：让任何一个开发者（或未来的 Agent）在 30 分钟内把项目跑起来。
> 开发者环境是手机 proot（aarch64），**不能编译本项目**；构建在本地电脑的 Android Studio 完成。

---

## 1. 环境要求

| 组件 | 版本 | 说明 |
|---|---|---|
| Android Studio | Narwhal 及以上 | 需支持 AGP 9.x |
| JDK | 17 | Android Studio 自带，注意不要混用 21 以下的旧 JDK |
| Android SDK Platform | API 37 | `compileSdk = 37` |
| Build Tools | 37.0.0 | 与 compileSdk 对齐 |
| 设备 | Android 13+（API 33） | 双摄需要设备本身支持并发相机 |

本项目固定：AGP 9.5.x、Gradle 9.6+、Kotlin 2.2.10+、Compose BOM 2026.11.01、CameraX 1.7.0、Hilt 2.59.2、minSdk 33。

> AGP 9 起 Kotlin 已内建：不要在 `app/build.gradle.kts` 里 `apply(plugin = "org.jetbrains.kotlin.android")`。

## 2. 首次构建

```bash
git clone https://github.com/PlutoKeating/Project.UltraCam.git
cd Project.UltraCam
# 用 Android Studio 打开，等待 Gradle Sync 完成
./gradlew :app:assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

安装：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

没有 adb 时：把 APK 传到手机，用文件管理器点击安装（需允许「安装未知来源应用」）。

## 3. 需要申请的权限

- `CAMERA`：必需，运行时申请。
- `RECORD_AUDIO`：仅录像时需要。
- 存储：**不需要** `WRITE_EXTERNAL_STORAGE`。照片通过 MediaStore 写入 `DCIM/UltraCam`。

## 4. 首启应看到什么

1. 权限引导页 → 授权相机。
2. 「设备能力」页：显示本机是否支持前后并发、可用分辨率、GLES 版本、实时滤镜可用性。
   **这一步是验收双摄能否工作的唯一依据**，请把该页截图/文本保留到 issue 里。
3. 相机页。若能力页显示「不支持并发」，双摄入口会切到顺序拍摄模式。

## 5. 常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| Gradle Sync 报 AGP 版本不匹配 | Gradle 版本低于 AGP 要求 | 升级到 Gradle 9.6+ |
| 编译报 `Unresolved reference: ConcurrentCamera` | CameraX 版本被降级 | 确认 `camera-*` 全为 1.7.0 |
| 首次打开黑屏 | 相机被其他 App 占用 | 关闭其他相机应用后重进 |
| 双摄入口不见了 | 本机不支持并发 | 查看「设备能力」页，属于预期降级 |
| 双摄几秒后崩溃/黑屏 | HAL 不支持稳定并发 | 已自动降级；请提供 logcat：`adb logcat -s UltraCam:*` |

## 6. 调试命令

```bash
# 只看本应用的相机日志
adb logcat -s UltraCam:CameraX:AndroidRuntime:E

# 抓取相机能力
adb shell dumpsys media.camera | head -100

# 清理重装
adb uninstall com.ultracam.app && adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 7. 可选：云端构建

`docs/ci/android.yml` 是可直接使用的 GitHub Actions 构建脚本（在干净环境里构建并上传 `ultracam-debug` artifact）。当前 gh token 缺 `workflow` scope，所以它放在 `docs/ci/` 而不是直接生效。启用方式写在文件头部：网页端粘贴到 `.github/workflows/android.yml`，或本地 `gh auth refresh -s workflow` 后复制过去。
