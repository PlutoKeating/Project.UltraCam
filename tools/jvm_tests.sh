#!/usr/bin/env bash
# 纯 JVM 单元测试：编译「不依赖 Android」的源码 + app、core、feature 测试，再用 JUnit 跑一遍。
#
# 选择规则：源文件里出现 `import android` 或 `import androidx` 就不参与——这些代码只能在设备上跑。
# 于是核心逻辑（几何、曲线、矩阵、LUT、合成、sidecar、降级裁决）全部可在本机验证。
set -euo pipefail
shopt -s nullglob

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
KT="${DSH_TOOLCHAIN_DIR:-/tmp/kt}"
bash "$ROOT/tools/toolchain.sh" >/dev/null

OUT="$KT/unit-out"
rm -rf "$OUT" && mkdir -p "$OUT"

CP_COMPILER="$KT/kotlin-compiler.jar:$KT/kotlin-stdlib.jar:$KT/coroutines.jar:$KT/json.jar:$KT/annotations.jar"
CP_APP="$KT/kotlin-stdlib.jar:$KT/coroutines.jar:$KT/junit.jar:$KT/hamcrest.jar:$KT/json.jar:$KT/annotations.jar"

SOURCE_ROOTS=(
    "$ROOT"/app/src/main/java
    "$ROOT"/core/*/src/main/java
    "$ROOT"/feature/*/src/main/java
)
PURE=$(
    for source_root in "${SOURCE_ROOTS[@]}"; do
        [[ -d "$source_root" ]] || continue
        # 排除 Android 依赖源文件，以及只转述 Android-bound 类型但没有 android import 的转发文件
        grep -rLE '^import (android|androidx)(\.|$)|RecordingSessionCoordinator|RecordingNotificationFactory' \
            --include='*.kt' \
            --exclude='CameraCompositionSettingsRecorder.kt' \
            "$source_root" || [[ $? -eq 1 ]]
    done | tr '\n' ' '
)
TEST_ROOTS=(
    "$ROOT"/app/src/test/java
    "$ROOT"/core/*/src/test/java
    "$ROOT"/feature/*/src/test/java
)
# 依赖 Android stub / coroutines-test 的测试由 Gradle testDebugUnitTest 在 JVM 上运行；
# 这里只收纯 JVM 测试，避免引入 Android SDK 与额外测试运行器。
TESTS=$(
    for root in "${TEST_ROOTS[@]}"; do
        if [[ -d "$root" ]]; then
            find "$root" -name '*.kt' | while IFS= read -r file; do
                grep -qE '^import (android|androidx)(\.|$)|RecordingSessionCoordinator|kotlinx\.coroutines\.test' "$file" ||
                    printf '%s\n' "$file"
            done
        fi
    done | tr '\n' ' '
)
echo "纯 JVM 源文件 $(echo "$PURE" | wc -w) 个，测试文件 $(echo "$TESTS" | wc -w) 个"

java -cp "$CP_COMPILER" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -no-stdlib -jvm-target 17 -nowarn -classpath "$CP_APP" -d "$OUT" $PURE $TESTS

CLASSES=$(cd "$OUT" && find . -name '*Test.class' | sed 's|^\./||; s|\.class$||; s|/|.|g')
java -cp "$OUT:$CP_APP:$KT/coroutines.jar" org.junit.runner.JUnitCore $CLASSES
