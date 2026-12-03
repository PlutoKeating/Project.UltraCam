#!/usr/bin/env python3
"""离线类型检查工具：在本机（无 Android SDK）把全部 Kotlin 源码编译一遍。

做法：
1. 从 Maven 仓库下拉 build.gradle.kts 里声明的依赖及其传递依赖（POM 解析）；
2. AAR 解出 classes.jar；
3. 用 Robolectric 的 android-all jar 充当 android.jar；
4. 调 kotlinc 做一次完整类型检查（不产出 APK）。

用途：在没有 Android SDK 的环境里提前发现 API 误用、签名不匹配、import 缺失。
它不替代真机构建，产出的 class 也无法直接装进手机。
DSH_TOOLCHAIN_DIR 指定已有工具链与依赖缓存；DSH_OUTPUT_DIR 可将生成物及缓存增量单独放置。
"""

from __future__ import annotations

import concurrent.futures
import glob
import os
import re
import shutil
import subprocess
import sys
import socket
import urllib.request
import zipfile
from dataclasses import dataclass, field
from xml.etree import ElementTree

import gen_rstub

ANDROID_MIRRORS = [
    "https://maven.aliyun.com/repository/google",
    "https://dl.google.com/dl/android/maven2",
    "https://maven.aliyun.com/repository/central",
]
CENTRAL_MIRRORS = [
    "https://maven.aliyun.com/repository/central",
    "https://repo1.maven.org/maven2",
    "https://maven.aliyun.com/repository/google",
]

KT = os.environ.get("DSH_TOOLCHAIN_DIR") or "/tmp/kt"
OUTPUT = os.environ.get("DSH_OUTPUT_DIR") or KT

ANDROID_ALL = ("org.robolectric", "android-all", "17-robolectric-16653203")

# 与 gradle/libs.versions.toml 保持一致
ROOTS = [
    ("androidx.compose", "compose-bom", "2026.11.01", "pom"),
    ("androidx.compose.ui", "ui", None, "aar"),
    ("androidx.compose.ui", "ui-graphics", None, "aar"),
    ("androidx.compose.foundation", "foundation", None, "aar"),
    ("androidx.compose.material3", "material3", None, "aar"),
    ("androidx.compose.ui", "ui-tooling-preview", None, "aar"),
    ("androidx.activity", "activity-compose", "1.13.0", "aar"),
    ("androidx.core", "core-ktx", "1.19.1", "aar"),
    ("androidx.lifecycle", "lifecycle-runtime-ktx", "2.11.1", "aar"),
    ("androidx.lifecycle", "lifecycle-service", "2.11.1", "aar"),
    ("androidx.lifecycle", "lifecycle-runtime-compose", "2.11.1", "aar"),
    ("androidx.lifecycle", "lifecycle-viewmodel-compose", "2.11.1", "aar"),
    ("androidx.navigation", "navigation-compose", "2.10.2", "aar"),
    ("androidx.camera", "camera-core", "1.7.0", "aar"),
    ("androidx.camera", "camera-camera2", "1.7.0", "aar"),
    ("androidx.camera", "camera-lifecycle", "1.7.0", "aar"),
    ("androidx.camera", "camera-view", "1.7.0", "aar"),
    ("androidx.camera", "camera-video", "1.7.0", "aar"),
    ("androidx.camera", "camera-effects", "1.7.0", "aar"),
    ("androidx.exifinterface", "exifinterface", "1.4.2", "aar"),
    ("androidx.heifwriter", "heifwriter", "1.2.0", "aar"),
    ("org.jetbrains.kotlinx", "kotlinx-coroutines-android", "1.11.0", "jar"),
]

TEST_ROOTS = [
    ("junit", "junit", "4.13.2", "jar"),
    ("org.json", "json", "20240303", "jar"),
    ("org.jetbrains.kotlinx", "kotlinx-coroutines-test", "1.11.0", "jar"),
]


def version_key(version: str) -> list[int]:
    parts = re.split(r"[.\-]", version)
    key: list[int] = []
    for part in parts[:4]:
        digits = re.sub(r"\D", "", part)
        key.append(int(digits) if digits else 0)
    return key


def normalize_version(version: str) -> str:
    """把 Gradle/Maven 的区间写法收敛成具体版本：[1.2.3] -> 1.2.3，[1.0,2.0) -> 1.0。"""
    value = version.strip()
    if value.startswith("[") or value.startswith("("):
        value = value[1:]
    if value.endswith("]") or value.endswith(")"):
        value = value[:-1]
    if "," in value:
        value = value.split(",")[0]
    return value.strip()


def log(message: str) -> None:
    print(message, flush=True)


def trace(message: str) -> None:
    if os.environ.get("TYPECHECK_TRACE"):
        print(message, file=sys.stderr, flush=True)


def path_for(group: str, artifact: str, version: str, ext: str) -> str:
    return f"{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}.{ext}"


def fetch(group: str, artifact: str, version: str, ext: str) -> str | None:
    socket.setdefaulttimeout(20)
    name = f"{group}-{artifact}-{version}.{ext}"
    for base in (KT, OUTPUT):
        local = os.path.join(base, "cache", name)
        if os.path.isfile(local) and os.path.getsize(local) > 0:
            return local
    os.makedirs(os.path.dirname(local), exist_ok=True)
    rel = path_for(group, artifact, version, ext)
    trace(f"  取 {group}:{artifact}:{version}.{ext}")
    mirrors = ANDROID_MIRRORS if group.startswith(("androidx.", "com.android.", "android.")) else CENTRAL_MIRRORS
    for mirror in mirrors:
        url = f"{mirror}/{rel}"
        try:
            with urllib.request.urlopen(url, timeout=15) as response:
                data = response.read()
        except Exception:  # noqa: BLE001 - 换下一个镜像继续
            continue
        if data:
            with open(local, "wb") as handle:
                handle.write(data)
            return local
    return None


@dataclass
class Dep:
    group: str
    artifact: str
    version: str | None
    packaging: str = "jar"


@dataclass
class Resolver:
    bom_versions: dict[tuple[str, str], str] = field(default_factory=dict)
    resolved: dict[tuple[str, str], Dep] = field(default_factory=dict)
    jars: list[str] = field(default_factory=list)
    missing: list[str] = field(default_factory=list)

    def load_bom(self, group: str, artifact: str, version: str) -> None:
        pom = fetch(group, artifact, version, "pom")
        if not pom:
            self.missing.append(f"{group}:{artifact}:{version} (pom)")
            return
        root = ElementTree.parse(pom).getroot()
        ns = {"m": "http://maven.apache.org/POM/4.0.0"}
        for dependency in root.findall("./m:dependencyManagement/m:dependencies/m:dependency", ns):
            g = dependency.findtext("m:groupId", default="", namespaces=ns)
            a = dependency.findtext("m:artifactId", default="", namespaces=ns)
            v = dependency.findtext("m:version", default="", namespaces=ns)
            if g and a and v and not v.startswith("${"):
                self.bom_versions[(g, a)] = v

    def resolve(self, group: str, artifact: str, version: str | None, packaging: str = "aar") -> None:
        key = (group, artifact)
        existing = self.resolved.get(key)
        if existing is not None and existing.version is not None:
            if version is None or version_key(version) <= version_key(existing.version):
                return
        if version is None:
            version = self.bom_versions.get(key)
        if version is not None:
            version = normalize_version(version)
        if version is None or not version:
            self.missing.append(f"{group}:{artifact} (无版本)")
            return
        dep = Dep(group, artifact, version, packaging)
        self.resolved[key] = dep

        pom = fetch(group, artifact, version, "pom")
        if pom:
            self.parse_children(pom)

        archive = fetch(group, artifact, version, packaging)
        if not archive and packaging == "aar":
            archive = fetch(group, artifact, version, "jar")
        if not archive:
            self.missing.append(f"{group}:{artifact}:{version} (包体)")
            return

        if archive.endswith(".aar"):
            name = f"{group}-{artifact}-{version}"
            target = os.path.join(OUTPUT, "libs", name)
            classes = os.path.join(KT, "libs", name, "classes.jar")
            if not os.path.exists(classes):
                classes = os.path.join(target, "classes.jar")
            if not os.path.exists(classes):
                os.makedirs(target, exist_ok=True)
                with zipfile.ZipFile(archive) as bundle:
                    if "classes.jar" in bundle.namelist():
                        bundle.extract("classes.jar", target)
            if os.path.exists(classes):
                self.jars.append(classes)
        else:
            self.jars.append(archive)

    def parse_children(self, pom_path: str) -> None:
        ns = {"m": "http://maven.apache.org/POM/4.0.0"}
        root = ElementTree.parse(pom_path).getroot()
        properties: dict[str, str] = {}
        for element in root.findall("./m:properties/*", ns):
            tag = element.tag.split("}")[-1]
            if element.text:
                properties[tag] = element.text.strip()
        for dependency in root.findall("./m:dependencies/m:dependency", ns):
            scope = dependency.findtext("m:scope", default="compile", namespaces=ns)
            if scope not in ("compile", "runtime"):
                continue
            if dependency.findtext("m:optional", default="false", namespaces=ns) == "true":
                continue
            g = dependency.findtext("m:groupId", default="", namespaces=ns)
            a = dependency.findtext("m:artifactId", default="", namespaces=ns)
            v = dependency.findtext("m:version", default="", namespaces=ns)
            if not g or not a:
                continue
            if v.startswith("${") and v.endswith("}"):
                v = properties.get(v[2:-1], "")
            dependency_type = dependency.findtext("m:type", default="", namespaces=ns)
            if dependency_type == "pom":
                continue
            packaging = "aar" if dependency_type == "aar" else "jar"
            self.resolve(g, a, v or None, packaging)


def build_classpath(roots: list[tuple], resolver: Resolver) -> None:
    for group, artifact, version, packaging in roots:
        if packaging == "pom":
            resolver.load_bom(group, artifact, version)
    for group, artifact, version, packaging in roots:
        if packaging == "pom":
            continue
        resolver.resolve(group, artifact, version, packaging)


def main() -> int:
    root_dir = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    resolver = Resolver()
    build_classpath(ROOTS, resolver)
    build_classpath(TEST_ROOTS, resolver)

    android = fetch(*ANDROID_ALL, "jar")
    if not android:
        log("!! 无法下载 android-all jar")
        return 2
    resolver.jars.append(android)

    kotlin_stdlib = fetch("org.jetbrains.kotlin", "kotlin-stdlib", "2.4.21", "jar")
    if kotlin_stdlib:
        resolver.jars.append(kotlin_stdlib)

    log(f"依赖数 {len(resolver.jars)}，缺失 {len(resolver.missing)}")
    for item in resolver.missing:
        log(f"  missing: {item}")

    classpath = ":".join(resolver.jars)
    root = root_dir
    sources = []
    source_roots = [
        path
        for pattern in (
            "app/src/main/java",
            "core/*/src/main/java",
            "feature/*/src/main/java",
        )
        for path in sorted(glob.glob(os.path.join(root_dir, pattern)))
        if os.path.isdir(path)
    ]
    for source_root in source_roots:
        for base, _, files in os.walk(source_root):
            for name in files:
                if name.endswith(".kt"):
                    sources.append(os.path.join(base, name))
    sources.sort()

    gen_rstub.main()
    sources.extend([gen_rstub.R_OUT, gen_rstub.BUILD_CONFIG_OUT])

    out = os.path.join(OUTPUT, "typecheck-out")
    shutil.rmtree(out, ignore_errors=True)
    os.makedirs(out, exist_ok=True)

    toolchain = subprocess.run(
        ["bash", os.path.join(root, "tools", "toolchain.sh")],
        capture_output=True,
        text=True,
    )
    log((toolchain.stdout or "").strip())
    if toolchain.returncode != 0:
        log((toolchain.stderr or "").strip())
        return 4

    compiler_cp = ":".join(
        [
            os.path.join(KT, name) for name in (
                "kotlin-compiler.jar", "kotlin-stdlib.jar", "coroutines.jar", "json.jar", "annotations.jar",
            )
        ]
    )
    command = [
        "java",
        f"-Djava.io.tmpdir={out}",
        "-Xmx2g",
        "-cp",
        compiler_cp,
        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
        "-no-stdlib",
        "-jvm-target",
        "17",
        "-nowarn",
        f"-Xplugin={KT}/compose-plugin.jar",
        "-classpath",
        classpath,
        "-d",
        out,
        *sources,
    ]
    log(f"编译 {len(sources)} 个 Kotlin 文件")
    result = subprocess.run(command, capture_output=True, text=True)
    output = (result.stdout or "") + (result.stderr or "")
    log(output.strip())
    return 0 if result.returncode == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
