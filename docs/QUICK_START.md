# 快速开始

> 目标：让任何一个开发者（或未来的 Agent）在 30 分钟内把项目跑起来。
> 当前验证环境是 x86_64 Ubuntu 26.04 + JDK 17 + Android SDK，可直接执行 Gradle 根任务；Android Studio 与真机不是编译 Debug APK 的前提。

---

## 1. 环境要求

| 组件 | 版本 | 说明 |
|---|---|---|
| Android Studio | Narwhal 及以上 | 需支持 AGP 9.x |
| JDK | 17 | 通过 `JAVA_HOME` 指向 JDK 17 安装目录 |
| Android SDK Platform | API 37.1 | `compileSdk = 37.1` |
| Build Tools | 36.0.0 | AGP 9.5 的默认版本，Sync 时自动下载 |
| 设备 | Android 13+（API 33） | 双摄需要设备本身支持并发相机 |

本项目固定：AGP 9.5.3、Gradle 9.9.3（wrapper 已带）、Compose BOM 2026.11.01、CameraX 1.7.0、minSdk 33 / targetSdk 36 / compileSdk 37.1。

> AGP 9 起 Kotlin 编译已内建：**不要**再应用 `org.jetbrains.kotlin.android`，否则 Sync 会直接失败（报 `The 'org.jetbrains.kotlin.android' plugin is no longer required for Kotlin support since AGP 9.0`）。Compose 编译器仍是独立插件 `org.jetbrains.kotlin.plugin.compose`，它会把 Kotlin Gradle 插件对齐到 2.4.21。

## 2. 首次构建

```bash
git clone https://github.com/PlutoKeating/Project.UltraCam.git
cd Project.UltraCam
# 用 Android Studio 打开，等待 Gradle Sync 完成（会自动下载 AGP、CameraX、Compose）
# 命令行构建时，先将 JAVA_HOME 指向 JDK 17 安装目录
./gradlew assembleDebug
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

1. 权限说明页 → 点「授予权限」后才弹系统授权 → 授予相机（麦克风可拒绝，只影响录像声音）。拒绝后可点「重试」；永久拒绝时主按钮变为「去系统设置开启」。
2. 取景页。顶栏第二行第三枚（共五枚，前两枚是手动与闪光灯）九宫格按钮打开「设备能力报告」：本机是否支持前后并发、并发可用分辨率、实时风格、RAW / Ultra HDR / HEIF。
   **这一步是验收双摄能否工作的唯一依据**，报 issue 时请附上这一页。
3. 若报告显示「不支持并发」，取景页会直接进入顺序拍摄：先拍后置，按提示翻转，再拍前置，最后自动合成。

## 5. 常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| Sync 报 `org.jetbrains.kotlin.android plugin is no longer required` | AGP 9 内建 Kotlin，项目里多应用了 kotlin-android | 删掉该插件；本项目已处理，确认没有本地改动加回来 |
| Sync 报 `Minimum supported Gradle version` | 用了过旧的 Gradle | 用仓库自带 wrapper（9.9.3），不要用系统 Gradle |
| 依赖检查要求 compileSdk 37.1 | 本机只装了 android-37.0 | 安装 Android SDK Platform 37.1；所有模块使用相同 compileSdk |
| 编译报 `Unresolved reference: ConcurrentCamera` | CameraX 版本被降级 | 确认 `camera-*` 全为 1.7.0 |
| 首次打开黑屏 | 相机被其他 App 占用 | 关闭其他相机应用后重进 |
| 双摄入口不见了 | 本机不支持并发 | 查看「设备能力」页，属于预期降级 |
| 双摄几秒后崩溃/黑屏 | HAL 不支持稳定并发 | 已自动降级为顺序拍摄；请提供 `adb logcat -s UltraCam:*` |
| 成片要等 1–2 秒才出现「已保存」 | CPU 像素管线在 300 万像素上的正常耗时 | 期间有「正在合成」遮罩；不是卡死 |
| 取景画面偏色但成片不同 | 取景用色彩矩阵近似，成片是完整渲染 | 以风格缩略图与成片为准 |
| HEIF 导出提示失败 | 设备没有 HEVC 编码器 / HEIC 解码器，或编码超时 | JPEG 已保存；失败会清掉 HEIF 临时文件与 pending 行，功能不受影响 |

## 6. 调试命令

```bash
# 只看本应用的相机日志
adb logcat -s UltraCam:CameraX:AndroidRuntime:E

# 抓取相机能力
adb shell dumpsys media.camera | head -100

# 清理重装
adb uninstall com.ultracam.app && adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 7. 完整门控与离线自检

```bash
# 完整 Gradle 门控：全部模块测试 + lint + Debug APK
# 先将 JAVA_HOME 指向 JDK 17 安装目录
./gradlew testDebugUnitTest lintDebug assembleDebug

# 不装 Android Studio 也能做的补充自检
python3 tools/typecheck.py
bash tools/jvm_tests.sh
```

Compose 截图测试使用 AGP 9.5 test suites（引擎 `0.0.1-alpha16`）。任务名由 AGP 生成，可用
`./gradlew tasks --all | grep -i screenshot` 查看；当前三个 feature 模块为：

```bash
# 生成/更新参考图（人工 eyeball 后再提交 src/screenshotTestDefaultDebug/reference）
./gradlew :feature:capture:updateDebugScreenshotTestDefaultTestSuite \
          :feature:gallery:updateDebugScreenshotTestDefaultTestSuite \
          :feature:settings:updateDebugScreenshotTestDefaultTestSuite

# 校验
./gradlew :feature:capture:testDebugScreenshotTestDefaultTestSuite \
          :feature:gallery:testDebugScreenshotTestDefaultTestSuite \
          :feature:settings:testDebugScreenshotTestDefaultTestSuite
```

截图每模块覆盖 6 种对角组合：320dp/1.0/zh、320dp/1.3/en、360dp/1.0/en、360dp/1.3/zh、
412dp/1.0/zh、412dp/1.3/en；不是 3×2×2 全交叉。结果只作为本机视觉证据，不替代真机验收。

`typecheck.py` 动态扫描 `app`、`core/*`、`feature/*` 并生成 `core:ui` R / app BuildConfig 桩；`jvm_tests.sh` 动态扫描全部模块的纯 JVM 源文件与测试。

详见 [VERIFICATION.md](VERIFICATION.md)。

## 8. 可选：云端构建

`docs/ci/android.yml` 是 GitHub Actions 构建模板，在 JDK 17 下运行根任务 `testDebugUnitTest`、`lintDebug`、`assembleDebug`，并上传 APK、全部模块测试报告与 lint 报告。启用方式写在文件头部：网页端粘贴到 `.github/workflows/android.yml`，或本地 `gh auth refresh -s workflow` 后复制过去。
