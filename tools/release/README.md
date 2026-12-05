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

Release 构建会调用 `check_release_source.sh 1.1.0 2`，验证语义版本、正 `versionCode`、干净 HEAD、`v1.1.0` 指向 HEAD，以及发布说明存在于该标签提交。脚本还从标签提交的 `app/build.gradle.kts` 唯一解析 `versionName` / `versionCode`，要求两者与命令行参数精确一致，不维护第二份版本常量。`prepare_assets.sh` 要求新的输出目录，生成 `UltraCam-1.1.0.apk` 与对应 `.sha256`。它对待分发副本执行：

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

需要 `gh`、`jq` 和 `unzip`。脚本核对远端标签对象、本地标签提交、CI 的精确 SHA、push 事件及该次尝试唯一成功的 `validation` job；从标签提交读取 notes，并复验校验值、APK 身份、唯一签名指纹及 APK 内嵌 Git revision。

远端写入采用 REST release ID 所有权事务：先按 tag 查询并确认 Release 不存在，再 `POST` 创建不含资产的非 latest 草稿；只有响应给出正整数 ID、精确 tag 且 `draft=true` 后，脚本才拥有并记录该 ID。APK 与摘要随后分别上传到该 ID，`GET releases/<id>` 必须返回同一 ID/tag、草稿状态及恰好两个匹配本地字节数的资产。`--draft` 在核对后保留完整草稿；`--publish` 通过该 ID 执行 `PATCH`，并复核响应和后续 `GET` 都为同一份公开 Release。

拥有 ID 后发生失败时，回滚先 `GET` 该 ID：仍为草稿才 `DELETE releases/<id>`；已经公开则保留；状态不明或删除失败会用专用非零退出码明确报告 ID、URL 和人工清理要求。创建响应未建立 ID 所有权时不删除任何 Release。脚本绝不按 tag 删除 Release，也不删除 Git 标签。

若 create 请求返回失败、无法取得已验证 ID，脚本会立即按精确 tag 做只读诊断：发现 Release 时以 exit 73 报告 ambiguous create outcome、ID、URL 和 draft/public 状态并要求人工清理；确认 404 时保留原 create 退出码并说明没有发现 Release；查询状态不明时同样要求人工核验。所有这些分支都不上传、不 PATCH、不 DELETE，也不建立回滚所有权。

本目录不执行标签创建、推送或发布授权。`v1.0.0` Git 标签保留；其未公开 Draft 与旧资产已在 `v1.1.0` 公开后清理。

**离线检查**：`python3 tools/release/check_workflow.py`（需要 PyYAML）；`python3 -m unittest discover -s tools/release`（使用真实 Android SDK 生成 APK fixture，并模拟 GitHub 外部接口；不创建密钥）。
