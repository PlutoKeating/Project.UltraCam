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
- `RECORD_AUDIO`：仅录制音轨时需要，拒绝后仍可录制无声视频。
- `POST_NOTIFICATIONS`：用于显示录制通知，拒绝仍可录制，可在拍摄页停止。
- 存储：**不需要**任何存储权限。成片通过 MediaStore 写入 `Pictures/UltraCam`，RAW（DNG）写入 `DCIM/UltraCam`，原图与 sidecar 存在应用私有目录。

## 4. 首启应看到什么

1. 权限说明页 → 点「允许相机访问」后才弹系统 `CAMERA` 授权。首次拒绝可「重试」；永久拒绝时主按钮变为「打开系统设置」。麦克风与通知只在首次录像时请求。
2. 授予 `CAMERA` 后进入取景页。顶部只有 Flash 与 Settings；底部依次是最近照片、白色快门与 Tools，Photo/Video 位于快门上方。
3. 普通拍照不需要打开工具层。需要调整时点 Tools：Manual 与 Layout 各自替换当前工具层；RAW 是单独的高级拍摄动作，点按后工具层关闭。
4. 点普通快门。并发可用时一次完成；进入顺序拍摄时，按页面提示完成后置快门、翻转确认和前置快门。
5. 看到保存提示后打开系统相册，读回 `Pictures/UltraCam` 的新 JPEG，确认文件可解码、尺寸非零、`IS_PENDING=0`。

并发、RAW、Ultra HDR 与 HEIF 由后台能力探测直接门控。报 issue 时请附机型、系统版本、复现步骤和日志，格式与版式以实际读回的文件为准。

### 在设备上核对输出

- **录像（扩展验收）**：切到 Video；需要版式时从 Tools 打开 Layout，开录前选择小窗、上下分屏、左右分屏或全幅叠化并交换主次。每次录一段，在系统相册回放 MP4，对照预览中的角色、比例和裁边。开始录制到收尾期间 Tools 与版式不可修改；单后置文件只有后置画面。
- **高级原片（扩展验收）**：从 Tools 点 RAW；Ultra HDR 在 Settings 开启后用普通快门拍摄，两条路径分开测。Android 13+ 可查询双路 RAW，JPEG_R 要求 Android 14+。分别读回后置/前置 DNG，或带增益图的 HDR 原片与独立 SDR 成片。不要把回退产物记作并发通过。
- **导入 LUT**：在设置导入 33³ 或 65³ `.cube`，回拍摄页选择该项。在风格缩略图和保存的照片上对照颜色；实时取景仅近似色调，不显示完整 LUT、颗粒或质感。预加载在后台按当前窗口执行。

## 5. 常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| Sync 报 `org.jetbrains.kotlin.android plugin is no longer required` | AGP 9 内建 Kotlin，项目里多应用了 kotlin-android | 删掉该插件；本项目已处理，确认没有本地改动加回来 |
| Sync 报 `Minimum supported Gradle version` | 用了过旧的 Gradle | 用仓库自带 wrapper（9.9.3），不要用系统 Gradle |
| 依赖检查要求 compileSdk 37.1 | 本机只装了 android-37.0 | 安装 Android SDK Platform 37.1；所有模块使用相同 compileSdk |
| 编译报 `Unresolved reference: ConcurrentCamera` | CameraX 版本被降级 | 确认 `camera-*` 全为 1.7.0 |
| 首次打开黑屏 | 相机被其他 App 占用 | 关闭其他相机应用后重进 |
| App 进入顺序拍摄或单后置 | 本机不支持稳定前后并发，或并发绑定失败 | 按界面提示完成顺序拍摄；用 `adb logcat` 记录门控与降级原因 |
| 双摄几秒后崩溃/黑屏 | HAL 不支持稳定并发 | 已自动降级为顺序拍摄；请提供 `adb logcat -s UltraCam:*` |
| 快门后仍显示「正在合成」 | 相机回调在后台复制 JPEG 字节，随后由 CPU 渲染并写入相册 | 等待保存提示；如有失败，记录界面错误和日志 |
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
`./gradlew tasks --all | grep -i screenshot` 查看；当前四组宿主截图 suite 为：

```bash
# 生成/更新参考图（人工 eyeball 后再提交 src/screenshotTestDefaultDebug/reference）
./gradlew :feature:capture:updateDebugScreenshotTestDefaultTestSuite \
          :core:ui:updateDebugScreenshotTestDefaultTestSuite \
          :feature:gallery:updateDebugScreenshotTestDefaultTestSuite \
          :feature:settings:updateDebugScreenshotTestDefaultTestSuite

# 校验
./gradlew :core:ui:testDebugScreenshotTestDefaultTestSuite \
          :feature:capture:testDebugScreenshotTestDefaultTestSuite \
          :feature:gallery:testDebugScreenshotTestDefaultTestSuite \
          :feature:settings:testDebugScreenshotTestDefaultTestSuite
```

基础矩阵覆盖 320/360/412dp、fontScale 1.0/1.3 与中英文的对角组合；各 suite 另加权限、错误、
Tools、只读详情、确认对话框等高风险状态，实际计数见 [VERIFICATION §23](VERIFICATION.md#23-极简界面重构宿主门控2026-12-04)。结果只作为宿主视觉证据，不替代真机验收。

`typecheck.py` 动态扫描 `app`、`core/*`、`feature/*` 并生成 `core:ui` R / app BuildConfig 桩；`jvm_tests.sh` 动态扫描全部模块的纯 JVM 源文件与测试。

详见 [VERIFICATION.md](VERIFICATION.md)。

## 8. 云端验证与本机签名

仓库根目录的 `.github/workflows/android.yml` 对 `main` 推送、目标为 `main` 的 PR 和 `v*` 标签运行单测、Lint、Debug 构建与截图校验，上传 APK 及测试报告。工作流没有发布密钥，只读访问仓库。`docs/ci/android.yml` 是同份配置的镜像。

正式 APK 由维护者在本机签名。[发布工具说明](../tools/release/README.md)列出了环境变量、证书和提交验证步骤。发布脚本显式接收版本与 `versionCode`，可按授权创建非 latest 草稿或公开 latest Release；开发和 Debug 安装无需发布密钥。
