#!/usr/bin/env bash
# 纯 JVM 单元测试：编译「不依赖 Android」的源码 + app、core、feature 测试，再用 JUnit 跑一遍。
#
# 选择规则：源文件里出现 `import android` 就不参与——这些代码只能在设备上跑。
# 于是核心逻辑（几何、曲线、矩阵、LUT、合成、sidecar、降级裁决）全部可在本机验证。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
KT="${DSH_TOOLCHAIN_DIR:-/tmp/kt}"
bash "$ROOT/tools/toolchain.sh" >/dev/null

OUT="$KT/unit-out"
rm -rf "$OUT" && mkdir -p "$OUT"

CP_COMPILER="$KT/kotlin-compiler.jar:$KT/kotlin-stdlib.jar:$KT/coroutines.jar:$KT/json.jar:$KT/annotations.jar"
CP_APP="$KT/kotlin-stdlib.jar:$KT/junit.jar:$KT/hamcrest.jar:$KT/json.jar:$KT/annotations.jar"

PURE=$(
    {
        grep -rL "^import android" --include='*.kt' "$ROOT/app/src/main/java" || [[ $? -eq 1 ]]
        grep -rL "^import android" --include='*.kt' "$ROOT/core/model/src/main/java" || [[ $? -eq 1 ]]
        grep -rL "^import android" --include='*.kt' "$ROOT/core/style/src/main/java" || [[ $? -eq 1 ]]
        grep -rL "^import android" --include='*.kt' "$ROOT/core/gallery/src/main/java" || [[ $? -eq 1 ]]
        grep -rL "^import android" --include='*.kt' "$ROOT/core/camera/src/main/java" || [[ $? -eq 1 ]]
        grep -rL "^import android" --include='*.kt' "$ROOT/core/render/src/main/java" || [[ $? -eq 1 ]]
        grep -rL "^import android" --include='*.kt' "$ROOT/core/storage/src/main/java" || [[ $? -eq 1 ]]
        grep -rL "^import android" --include='*.kt' "$ROOT/feature/capture/src/main/java" || [[ $? -eq 1 ]]
        grep -rL "^import android" --include='*.kt' "$ROOT/feature/gallery/src/main/java" || [[ $? -eq 1 ]]
        grep -rL "^import android" --include='*.kt' "$ROOT/feature/settings/src/main/java" || [[ $? -eq 1 ]]
        grep -rL "^import android" --include='*.kt' "$ROOT/feature/capabilities/src/main/java" || [[ $? -eq 1 ]]
    } | tr '\n' ' '
)
TEST_ROOTS=(
    "$ROOT/app/src/test/java"
    "$ROOT/core/model/src/test/java"
    "$ROOT/core/style/src/test/java"
    "$ROOT/core/gallery/src/test/java"
    "$ROOT/core/camera/src/test/java"
    "$ROOT/core/render/src/test/java"
    "$ROOT/core/storage/src/test/java"
)
TESTS=$(
    for root in "${TEST_ROOTS[@]}"; do
        if [[ -d "$root" ]]; then
            find "$root" -name '*.kt'
        fi
    done | tr '\n' ' '
)
echo "纯 JVM 源文件 $(echo "$PURE" | wc -w) 个，测试文件 $(echo "$TESTS" | wc -w) 个"

java -cp "$CP_COMPILER" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -no-stdlib -jvm-target 17 -nowarn -classpath "$CP_APP" -d "$OUT" $PURE $TESTS

CLASSES=$(cd "$OUT" && find . -name '*Test.class' | sed 's|^\./||; s|\.class$||; s|/|.|g')
java -cp "$OUT:$CP_APP:$KT/coroutines.jar" org.junit.runner.JUnitCore $CLASSES
