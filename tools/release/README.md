# UltraCam 发布工具

从仓库根运行；需要 JDK 17、`ANDROID_HOME` 下的 Platform 37.1 和 Build Tools 36.0.0。发布版本与 `versionCode` 必须作为脚本参数显式传入，脚本不会从待验 APK 推导期望值。

**本地签名**：由密钥持有人从安全存储向构建进程注入 `ULTRACAM_KEYSTORE_FILE`（仓库外 PKCS12 文件的绝对路径）、`ULTRACAM_KEYSTORE_PASSWORD`、`ULTRACAM_KEY_ALIAS`、`ULTRACAM_KEY_PASSWORD`。不要把值写进命令行、Gradle 属性或日志。Debug 和单测无需这些变量。

以 `1.1.0` / `versionCode 2` 为例：先提交 `docs/releases/v1.1.0.md`，在最终提交上创建本地 `v1.1.0` 标签并保持工作区干净，再由密钥持有人运行：

```bash
./gradlew --no-daemon --no-configuration-cache --no-build-cache :app:assembleRelease
tools/release/prepare_assets.sh \
  app/build/outputs/apk/release/app-release.apk build/release-assets 1.1.0 2
(cd build/release-assets && sha256sum -c UltraCam-1.1.0.apk.sha256)
```

Release 构建会调用 `check_release_source.sh 1.1.0 2`，验证语义版本、正 `versionCode`、干净 HEAD、`v1.1.0` 指向 HEAD，以及发布说明存在于该标签提交。`prepare_assets.sh` 要求新的输出目录，生成 `UltraCam-1.1.0.apk` 与对应 `.sha256`。它对待分发副本执行：

```bash
tools/release/verify_apk.sh <apk> 1.1.0 2
```

验证拒绝错误包名、版本名、版本号、min/target SDK、debuggable APK、签名校验失败、多签名或非计划证书。

**CI**：`main` 推送、目标为 `main` 的 PR 和 `v*` 标签推送只运行 `validation`（单测、Lint、Debug 构建、截图），只授予 `contents: read`。云端不配置发布密钥、不签 Release、不创建 GitHub Release。保护 `main` 与发布标签，只允许维护者修改。

推送经授权的最终提交和标签后，取同一 SHA 在 `main` 或对应标签 push 事件的成功 Android CI run ID。创建非 latest 草稿：

```bash
tools/release/create_release.sh --local-verified \
  <validation-run-id> build/release-assets 1.1.0 2 --draft
```

经维护者明确授权后直接创建公开 latest Release：

```bash
tools/release/create_release.sh --local-verified \
  <validation-run-id> build/release-assets 1.1.0 2 --publish
```

需要 `gh`、`jq` 和 `unzip`。脚本核对远端标签对象、本地标签提交、CI 的精确 SHA、push 事件及该次尝试唯一成功的 `validation` job；从标签提交读取 notes，并复验校验值、APK 身份、唯一签名指纹及 APK 内嵌 Git revision。`--draft` 固定传 `--draft --latest=false`；`--publish` 不传 draft 标志并固定 `--latest=true`。验证失败时不调用发布命令。

本目录不执行标签创建、推送或发布授权。v1.0.0 的既有标签、草稿与资产不受通用脚本改造影响。

**离线检查**：`python3 tools/release/check_workflow.py`（需要 PyYAML）；`python3 -m unittest discover -s tools/release`（使用真实 Android SDK 生成 APK fixture，并模拟 GitHub 外部接口；不创建密钥）。
