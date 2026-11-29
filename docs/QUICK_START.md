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
| Build Tools | 36.0.0 | AGP 9.5 的默认版本，Sync 时自动下载 |
| 设备 | Android 13+（API 33） | 双摄需要设备本身支持并发相机 |

本项目固定：AGP 9.5.3、Gradle 9.9.3（wrapper 已带）、Compose BOM 2026.11.01、CameraX 1.7.0、minSdk 33 / compileSdk 37。

> AGP 9 起 Kotlin 编译已内建：**不要**再应用 `org.jetbrains.kotlin.android`，否则 Sync 会直接失败（报 `The 'org.jetbrains.kotlin.android' plugin is no longer required for Kotlin support since AGP 9.0`）。Compose 编译器仍是独立插件 `org.jetbrains.kotlin.plugin.compose`，它会把 Kotlin Gradle 插件对齐到 2.4.21。

## 2. 首次构建

```bash
git clone https://github.com/PlutoKeating/Project.UltraCam.git
cd Project.UltraCam
# 用 Android Studio 打开，等待 Gradle Sync 完成（会自动下载 AGP、CameraX、Compose）
./gradlew :app:assembleDebug
```

不打开 Android Studio 也能构建，但需要本机已装 JDK 17 与 Android SDK（`ANDROID_HOME` 指向 SDK 根目录）。

产物：`app/build/outputs/apk/debug/app-debug.apk`

安装：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

没有 adb 时：把 APK 传到手机，用文件管理器点击安装（需允许「安装未知来源应用」）。

## 3. 需要申请的权限

- `CAMERA`：必需，运行时申请。
- `RECORD_AUDIO`：仅录像时需要。
- 存储：**不需要**任何存储权限。成片通过 MediaStore 写入 `Pictures/UltraCam`，RAW（DNG）写入 `DCIM/UltraCam`，原图与 sidecar 存在应用私有目录。

## 4. 首启应看到什么

1. 权限引导页 → 授予相机（麦克风可拒绝，只影响录像声音）。
2. 取景页。右上角九宫格按钮打开「设备能力报告」：本机是否支持前后并发、并发可用分辨率、实时风格、RAW / Ultra HDR / HEIF。
   **这一步是验收双摄能否工作的唯一依据**，报 issue 时请附上这一页。
3. 若报告显示「不支持并发」，取景页会直接进入顺序拍摄：先拍后置，按提示翻转，再拍前置，最后自动合成。

## 5. 常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| Sync 报 `org.jetbrains.kotlin.android plugin is no longer required` | AGP 9 内建 Kotlin，项目里多应用了 kotlin-android | 删掉该插件；本项目已处理，确认没有本地改动加回来 |
| Sync 报 `Minimum supported Gradle version` | 用了过旧的 Gradle | 用仓库自带 wrapper（9.9.3），不要用系统 Gradle |
| 编译报 `Unresolved reference: ConcurrentCamera` | CameraX 版本被降级 | 确认 `camera-*` 全为 1.7.0 |
| 首次打开黑屏 | 相机被其他 App 占用 | 关闭其他相机应用后重进 |
| 双摄入口不见了 | 本机不支持并发 | 查看「设备能力」页，属于预期降级 |
| 双摄几秒后崩溃/黑屏 | HAL 不支持稳定并发 | 已自动降级为顺序拍摄；请提供 `adb logcat -s UltraCam:*` |
| 成片要等 1–2 秒才出现「已保存」 | CPU 像素管线在 300 万像素上的正常耗时 | 期间有「正在合成」遮罩；不是卡死 |
| 取景画面偏色但成片不同 | 取景用色彩矩阵近似，成片是完整渲染 | 以风格缩略图与成片为准 |
| HEIF 导出提示失败 | 设备没有可用的 HEVC 编码器 | JPEG 已保存，功能不受影响 |

## 6. 调试命令

```bash
# 只看本应用的相机日志
adb logcat -s UltraCam:CameraX:AndroidRuntime:E

# 抓取相机能力
adb shell dumpsys media.camera | head -100

# 清理重装
adb uninstall com.ultracam.app && adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 7. 不装 Android Studio 也能做的自检

```bash
python3 tools/typecheck.py     # 全量类型检查（自动下依赖，不产出 APK）
bash tools/jvm_tests.sh        # 55 项纯 JVM 单元测试
```

详见 [VERIFICATION.md](VERIFICATION.md)。

## 8. 可选：云端构建

`docs/ci/android.yml` 是可直接使用的 GitHub Actions 构建脚本（在干净环境里构建并上传 `ultracam-debug` artifact）。当前 gh token 缺 `workflow` scope，所以它放在 `docs/ci/` 而不是直接生效。启用方式写在文件头部：网页端粘贴到 `.github/workflows/android.yml`，或本地 `gh auth refresh -s workflow` 后复制过去。
