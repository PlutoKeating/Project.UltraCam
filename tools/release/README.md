# UltraCam 1.0 发布工具

从仓库根运行；需要 JDK 17、`ANDROID_HOME` 下的 Platform 37.1 和 Build Tools 36.0.0。首版资产为 `UltraCam-1.0.0.apk` 和 `UltraCam-1.0.0.apk.sha256`。

**本地签名**：由密钥持有人从安全存储向构建进程注入 `ULTRACAM_KEYSTORE_FILE`（仓库外 PKCS12 文件的绝对路径）、`ULTRACAM_KEYSTORE_PASSWORD`、`ULTRACAM_KEY_ALIAS`、`ULTRACAM_KEY_PASSWORD`。不要把值写进命令行、Gradle 属性或日志。Debug 和单测无需这些变量。

先提交 `docs/releases/v1.0.0.md`，在最终提交上创建本地 `v1.0.0` 标签并保持工作区干净，再由密钥持有人运行：

```bash
./gradlew --no-daemon --no-configuration-cache --no-build-cache :app:assembleRelease
tools/release/prepare_assets.sh app/build/outputs/apk/release/app-release.apk build/release-assets
(cd build/release-assets && sha256sum -c UltraCam-1.0.0.apk.sha256)
```

`prepare_assets.sh` 要求新的输出目录；它对待分发的副本调用 `verify_apk.sh`，检查包名、版本名/编号、min/target SDK、不可调试、APK 签名有效且唯一证书指纹匹配计划，然后才生成校验文件。验证现有包：`tools/release/verify_apk.sh <apk>`。

**CI**：`main` 推送、目标为 `main` 的 PR 和 `v*` 标签推送只运行 `validation`（单测、Lint、Debug 构建、截图），只授予 `contents: read`。云端不配置发布密钥、不签 Release、不创建草稿。保护 `main` 与发布标签，只允许维护者修改。

**草稿**：本版已获准使用本地签名产物。推送经授权的最终提交和标签后，取同一 SHA 在 `main` 或 `v1.0.0` push 事件的成功 Android CI run ID，执行：

```bash
tools/release/create_draft_release.sh --local-verified <validation-run-id> build/release-assets
```

需要 `gh`、`jq` 和 `unzip`。脚本核对远端标签对象、提交、CI run 和该次尝试的 `validation` job；对上传副本重验摘要、包身份、唯一签名指纹及 APK 内 AGP 的 Git 提交记录。Notes 取自标签提交。唯一的远端写操作是创建非 latest 草稿；验证失败不会改用其他来源，也不公开。没有 CI 成功证据时停在本地。

**离线检查**：`python3 tools/release/check_workflow.py`（需要 PyYAML）；`python3 -m unittest discover -s tools/release`（SDK 负例与模拟 gh 的草稿门控，不创建密钥）。
