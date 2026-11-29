#!/usr/bin/env bash
# 下载离线校验用到的 JVM 工具链（Kotlin 编译器、JUnit、org.json 等）。
# 只用于在没有 Android SDK 的机器上做静态校验，不参与 Android 构建。
set -euo pipefail

KT="${DSH_TOOLCHAIN_DIR:-/tmp/kt}"
MIRROR="${DSH_MAVEN_MIRROR:-https://maven.aliyun.com/repository/central}"
mkdir -p "$KT"

fetch() {
  local name="$1" path="$2"
  if [ -s "$KT/$name" ]; then
    return 0
  fi
  echo "  下载 $name"
  curl -fsSL -o "$KT/$name" "$MIRROR/$path"
}

fetch kotlin-compiler.jar "org/jetbrains/kotlin/kotlin-compiler-embeddable/2.4.21/kotlin-compiler-embeddable-2.4.21.jar"
fetch kotlin-stdlib.jar "org/jetbrains/kotlin/kotlin-stdlib/2.4.21/kotlin-stdlib-2.4.21.jar"
fetch compose-plugin.jar "org/jetbrains/kotlin/kotlin-compose-compiler-plugin-embeddable/2.4.21/kotlin-compose-compiler-plugin-embeddable-2.4.21.jar"
fetch coroutines.jar "org/jetbrains/kotlinx/kotlinx-coroutines-core-jvm/1.11.0/kotlinx-coroutines-core-jvm-1.11.0.jar"
fetch annotations.jar "org/jetbrains/annotations/23.0.0/annotations-23.0.0.jar"
fetch junit.jar "junit/junit/4.13.2/junit-4.13.2.jar"
fetch hamcrest.jar "org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar"
fetch json.jar "org/json/json/20240303/json-20240303.jar"

echo "工具链就绪：$KT"
