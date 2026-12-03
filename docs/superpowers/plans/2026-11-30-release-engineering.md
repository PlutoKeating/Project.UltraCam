# UltraCam 1.0 Release Engineering Implementation Plan

> 2026-12-03 用户确认：本版走本机签名、云端只读验证。下文有关云端签名及下载云签资产的历史步骤已由[收尾交接](2026-12-03-release-handoff.md)和[发布命令](../../../tools/release/README.md)取代；必须核对同一提交的成功 CI 结果才能创建草稿。

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 产出可复现、可验证的 UltraCam 1.0 签名 Release APK，启用本地质量门控对应的 CI 配置，并在用户真机验收前创建 GitHub Draft Release。

**Architecture:** Gradle 只从环境变量读取签名配置；密钥与密码保存在仓库外。CI 承担测试、Lint、Debug/Release 构建与报告上传；发布脚本只消费已验证 APK 并生成校验值，不持有长期凭据。

**Tech Stack:** AGP 9.5.3 / Gradle 9.9.3、JDK 17、Android SDK 37.1、Build Tools 36.0.0、keytool/PKCS12、apksigner、GitHub Actions、GitHub CLI。

**Spec:** `docs/superpowers/specs/2026-11-30-release-hardening-design.md`

## Global Constraints

- `applicationId = com.ultracam.app`、versionName `1.0.0`、versionCode `1`、minSdk 33、targetSdk 36、compileSdk 37.1、JDK 17。
- Release 首版不启用混淆；不附 AAB。
- Keystore 使用 PKCS12、RSA 2048、SHA-256withRSA、有效期至少 25 年，保存在 `~/.config/ultracam-release/` 并创建第二份本地备份；`.gitignore` 同时忽略 `*.p12` / `*.pfx`。
- 本机 Release 构建工具固定 Build Tools 36.0.0，与 CI、QUICK_START 和 AGP 默认值一致；设计文档中“Build Tools 37”按此实现值解释。
- 首次密钥已生成并记录在 `keystore-evidence.md`；证书 SHA-256 为 `7D:49:6C:93:1A:E5:5C:1F:D5:FD:36:89:8F:F1:58:60:7E:95:C4:BE:FF:3E:1F:03:0D:66:D2:E8:A8:32:D5:E5`，后续 Release 必须匹配。
- 环境变量固定为 `ULTRACAM_KEYSTORE_FILE`、`ULTRACAM_KEYSTORE_PASSWORD`、`ULTRACAM_KEY_ALIAS`、`ULTRACAM_KEY_PASSWORD`；CI secrets 使用独立名称，不回显或上传。
- 密钥、密码、token 不进入聊天、日志、仓库文档或源码；Gradle 只读环境变量。
- APK 与 SHA-256 是首个 Release 资产；Release Notes 只写已验证行为。
- GitHub Release 先保存为 draft；用户真机验收并明确确认后才公开。
- 不提交构建产物、缓存、个人机器路径；提交者固定为 `PlutoKeating <plutokeating@users.noreply.github.com>`，禁止 Agent 署名。

## Review Focus

- **签名配置缺失时 Release 构建失败**：不能静默产出未签名或 debug 签名 APK。
- **密钥泄露或丢失**：仓库与 CI 日志无私钥，仓库外备份可恢复。
- **CI 假绿**：workflow 真实运行并上传测试/Lint/APK 证据；token 缺 scope 时明确记录未运行。
- **APK 标识或签名错误**：`aapt dump badging` 与 `apksigner verify` 双重校验。
- **草稿误公开**：发布动作只创建 draft，公开动作必须等待用户真机确认。

---

## Task 1: 环境签名配置与仓库外密钥

**Files:**
- Modify: `app/build.gradle.kts`
- Modify: `.gitignore`
- Create: `tools/release/README.md`
- Create: `tools/release/verify_apk.sh`

**Interfaces:**
- Consumes: `ULTRACAM_KEYSTORE_FILE`、`ULTRACAM_KEYSTORE_PASSWORD`、`ULTRACAM_KEY_ALIAS`、`ULTRACAM_KEY_PASSWORD`。
- Produces: `app/build/outputs/apk/release/app-release.apk`，仅在四项环境变量齐全时签名。
- Produces: `checkReleaseSigningEnv` Gradle task，在 `packageRelease`/`signRelease` 之前运行；缺四项时 packaging 不启动。
- Produces: `tools/release/verify_apk.sh <apk>`，从 `$ANDROID_HOME/build-tools/36.0.0/` 解析 `aapt`/`apksigner`，输出 package/version/SDK/signer/SHA-256，并以非零退出码拒绝错误包。
- Produces: Task 1 只建立签名和本地验证能力；workflow 文件由 Task 2 创建。

- [ ] **Step 1: 写失败验证脚本**

`verify_apk.sh` 对缺失文件、错误 package、错误 versionName、错误 min/target SDK、无签名或签名校验失败返回非零；对合法 APK 输出 `apksigner verify` 与 `sha256sum` 证据。先运行脚本确认当前不存在的 Release APK 被拒绝。

- [ ] **Step 2: 实现环境签名配置**

`app/build.gradle.kts` 从四项环境变量创建 `signingConfigs.create("release")`：四项齐全时赋给 release buildType；缺项时不抛配置期异常，普通 task 仍可运行。新增 `checkReleaseSigningEnv` task，缺项时抛错；先用 `./gradlew :app:tasks --all | grep -i sign` 确认 AGP 9.5.3 实际存在的签名 task，再让真实存在的 `packageRelease`/签名 task `dependsOn` 且 `mustRunAfter` 该 task，确保并行构建下 packaging 也不启动、不产出未签名 APK。保持 `isMinifyEnabled=false`，不调用 bundle。

- [ ] **Step 3: 生成并备份密钥**

在 `~/.config/ultracam-release/` 用 PKCS12 生成 UltraCam 专用 RSA-2048 / SHA-256withRSA keystore，validity 10000 天；权限 600，创建第二份本地备份。记录恢复位置与生成日期，不记录密码。

- [ ] **Step 4: 构建并验证 Release**

通过环境变量运行 `assembleRelease`，再运行 `verify_apk.sh`。确认 package/version/SDK/签名与 SHA-256。

- [ ] **Step 5: 提交**

```bash
git add app/build.gradle.kts .gitignore tools/release
git commit -m "build: 增加环境签名与 Release APK 验证"
```

## Task 2: CI 质量门控与证据

**Files:**
- Create: `.github/workflows/android.yml`
- Modify: `docs/README.md`（如存在）
- Modify: `docs/QUICK_START.md`
- Modify: `docs/VERIFICATION.md`
- Create: `docs/PRIVACY.md`
- Modify: `README.md`

**Interfaces:**
- Consumes: JDK 17、Android SDK 37.1、Gradle wrapper。
- Produces: unit-test、lint、Debug APK、Release APK 与报告 artifact。
- Produces: 可选的 signed release job，只在仓库 secrets 齐全时运行。

- [ ] **Step 1: 写 workflow 静态断言**

用本地 YAML 解析与断言检查：所有 `uses:` 固定版本、`on.push.tags=['v*']` 与 branches 共存、JDK 17、SDK 37.1、四个根/模块任务、artifact 路径、validation 的 `permissions: contents: read`、trusted release 的 `contents: write` 与 `needs: validation`、无明文密钥。先确认当前缺少 workflow 时断言失败。

- [ ] **Step 2: 实现 CI workflow**

workflow 的 `on.push` 同时包含 `branches: [main]` 与 `tags: ['v*']`，另有 PR 与 manual。validation job 在这些事件上统一运行 `testDebugUnitTest`、`lintDebug`、`assembleDebug`，`permissions: contents: read` 并上传报告。trusted release job `needs: validation`，仅在 tag `v*` 或显式维护者 dispatch 后运行签名 `assembleRelease`，`permissions: contents: write`；tag 推送也会先触发 validation，避免 `needs` 被跳过。所有 `uses:` 固定版本：`actions/checkout@v7`、`actions/setup-java@v6`、`android-actions/setup-android@v4`、`gradle/actions/setup-gradle@v6`。仓库外临时目录解码 Base64 keystore，`trap` 清理，不回显密钥；secrets 不齐全时明确失败。

- [ ] **Step 3: 本地等价验证**

运行 workflow 中的本地命令，确认与 CI 一致。记录 GitHub token 缺 `workflow` scope 导致 workflow 无法激活或运行的证据。

- [ ] **Step 4: 更新文档**

在 QUICK_START 记录环境变量与本地签名命令；在 README、docs/README（如存在）、ARCHITECTURE、API、VERIFICATION 记录发布流程、CI 状态、artifact 与阻塞原因；新增 `docs/PRIVACY.md`，说明本地处理、无账号、无上传、权限用途与媒体保存位置；Release Notes 由 Task 3 创建。

- [ ] **Step 5: 提交**

```bash
git add .github/workflows/android.yml README.md docs/ARCHITECTURE.md docs/API.md docs/PRIVACY.md docs/QUICK_START.md docs/VERIFICATION.md
git commit -m "ci: 增加 Android 质量门控与签名发布任务"
```

## Task 3: Release 模拟器验收与发布资产

**Files:**
- Create: `tools/release/create_draft_release.sh`
- Create: `docs/releases/v1.0.0.md`
- Modify: `docs/VERIFICATION.md`

**Interfaces:**
- Consumes: trusted CI job 产出的已验证 Release APK artifact、`gh run download <run-id>` 得到的 SHA-256、当前 commit、tag `v1.0.0`。
- Produces: GitHub Draft Release，资产与 CI artifact 同一个 APK 与 SHA-256，不用本地重建包替代。
- Produces: 真机验收清单与回滚引用。
- Fallback: 若 `workflow` scope 阻塞导致没有 CI run，发布脚本必须失败并记录原因；只有用户显式授权本地已验证 APK 时，才允许使用本地 Release APK 并额外记录该授权与校验值。默认路径始终是 CI artifact。

- [ ] **Step 1: 写失败发布脚本检查**

脚本接收 CI run id，用 `gh run download <run-id>` 下载 trusted release artifact；在 APK 未通过 `verify_apk.sh`、tag 不匹配、commit 不干净、资产缺失或 SHA-256 与 CI 记录不一致时拒绝创建 Release；默认只执行 `gh release create --draft`。

- [ ] **Step 2: 完成模拟器验收**

安装 Release APK，执行 acceptance matrix 的模拟器层：启动、权限、单摄照片、顺序降级、相册、设置、能力页、双摄入口禁用与关键截图；单摄录像可作 smoke，但不把后台/锁屏、格式与稳定性当作真机结论。记录命令与结果。

- [ ] **Step 3: 生成资产与 Release Notes**

计算 SHA-256，生成 `docs/releases/v1.0.0.md`，只写已验证功能、已知限制和真机待验项。

- [ ] **Step 4: 创建 Draft Release**

先记录发布前 main commit，再创建并 `git push origin v1.0.0`；用 `gh run list --workflow=android.yml --event push --json databaseId,headBranch,status,conclusion --limit 20` 找到 `headBranch=v1.0.0` 的 tag run id，并用 `timeout 1800 gh run watch <run-id> --exit-status` 做有界等待；超时按 CI-blocked fallback 处理；调用 `create_draft_release.sh <run-id>` 下载 trusted job artifact，核对同一份 SHA-256 后执行 `gh release create --verify-tag --draft --latest=false` 上传下载的 APK 和校验值；不公开。若 CI scope 阻塞，脚本必须失败；只有在用户显式授权本地 fallback 后才能使用本地已验证 APK 并记录理由。记录 commit、tag、资产校验值与 signer certificate SHA-256 pin。

- [ ] **Step 5: 提交**

```bash
git add tools/release/create_draft_release.sh docs/releases/v1.0.0.md docs/VERIFICATION.md
git commit -m "docs: 准备 1.0 Release 草稿与真机验收"
```

## Task 4: 真机确认后的公开发布

**Files:**
- Modify: `docs/releases/v1.0.0.md`
- Modify: `docs/VERIFICATION.md`

**Interfaces:**
- Consumes: 用户明确真机验收确认、现有 Draft Release、资产校验值。
- Produces: 公开 GitHub Release 与发布记录。

- [ ] **Step 1: 核对真机证据**

确认至少一台并发设备和一台降级设备完成照片、视频、RAW、HDR、HEIF、后台/锁屏与稳定性验收；任何 P0/P1 都回到修复批次。

- [ ] **Step 2: 公开 Release**

仅在用户明确确认后执行 `gh release edit v1.0.0 --draft=false`；再次核对资产校验值。

- [ ] **Step 3: 记录发布与回滚**

记录公开时间、发布前 main commit、commit、tag、签名证书 SHA-256 pin、资产 SHA-256、CI run URL 与回滚引用；保留旧 tag/release，回滚使用同证书更高 versionCode。

- [ ] **Step 4: 提交**

```bash
git add docs/releases/v1.0.0.md docs/VERIFICATION.md
git commit -m "docs: 记录 UltraCam 1.0 公开发布"
```

## Self-Review

- 签名配置无私钥泄露路径，普通验证任务无需 secrets，Release 执行时失败明确。
- CI 分为不可信验证与可信发布，配置与本地命令一致，未运行时如实记录。
- Release APK 经过标识、签名、模拟器 smoke 与校验值验证；真机稳定性与格式另设用户门控。
- Draft 与公开动作分离，真机确认是硬门控；回滚使用同证书更高 versionCode，并记录证书 pin 与发布前基线。
