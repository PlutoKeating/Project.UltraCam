#!/usr/bin/env python3
"""从 res/ 生成 R 类桩，供离线类型检查使用。

作用有两个：
1. 让 kotlinc 能解析 `R.string.xxx` 这类引用；
2. 反向验证代码里引用的每个资源都真的存在——引用了不存在的资源会直接编译失败。
"""

from __future__ import annotations

import os
import sys
from xml.etree import ElementTree

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
RES = os.path.join(ROOT, "app/src/main/res")
OUT = "/tmp/kt/gen/R.kt"

TAGS = {
    "string": "string",
    "color": "color",
    "dimen": "dimen",
    "bool": "bool",
    "integer": "integer",
    "style": "style",
    "attr": "attr",
}

DIRS = {
    "font": "font",
    "drawable": "drawable",
    "mipmap-anydpi-v26": "mipmap",
    "mipmap-anydpi": "mipmap",
    "xml": "xml",
    "raw": "raw",
}


def collect() -> dict[str, set[str]]:
    values: dict[str, set[str]] = {}

    def add(kind: str, name: str) -> None:
        values.setdefault(kind, set()).add(name.replace(".", "_").replace("-", "_"))

    values_dir = os.path.join(RES, "values")
    for name in sorted(os.listdir(values_dir)) if os.path.isdir(values_dir) else []:
        if not name.endswith(".xml"):
            continue
        for element in ElementTree.parse(os.path.join(values_dir, name)).getroot():
            tag = element.tag
            if tag in TAGS and element.get("name"):
                add(TAGS[tag], element.get("name"))

    for folder, kind in DIRS.items():
        path = os.path.join(RES, folder)
        if not os.path.isdir(path):
            continue
        for name in os.listdir(path):
            if name.startswith("."):
                continue
            add(kind, name.split(".")[0])

    return values


def main() -> int:
    values = collect()
    lines = ["package com.ultracam.app", "", "object R {"]
    for kind in sorted(values):
        lines.append(f"    object {kind} {{")
        for name in sorted(values[kind]):
            lines.append(f"        const val {name}: Int = 0")
        lines.append("    }")
    lines.append("}")
    lines.append("")
    lines.append("object BuildConfig {")
    lines.append("    const val APPLICATION_ID: String = \"com.ultracam.app\"")
    lines.append("    const val VERSION_NAME: String = \"1.0.0\"")
    lines.append("    const val VERSION_CODE: Int = 1")
    lines.append("    const val DEBUG: Boolean = true")
    lines.append("}")
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as handle:
        handle.write("\n".join(lines) + "\n")
    total = sum(len(names) for names in values.values())
    print(f"R 桩已生成：{total} 个资源（{', '.join(f'{k}={len(v)}' for k, v in sorted(values.items()))}）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
