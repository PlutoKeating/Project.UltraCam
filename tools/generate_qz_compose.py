#!/usr/bin/env python3
from __future__ import annotations

import argparse
import json
import re
import sys
from collections import defaultdict
from pathlib import Path
from typing import Any


ROOT = Path(__file__).resolve().parents[1]
DEFAULT_MAPPING = ROOT / "tools" / "qz_compose_mapping.json"
DEFAULT_SNAPSHOT = ROOT / "design" / "quetzalcoatl"
EXPECTED_SOURCE_COMMIT = "ef1c139d0d7900e5d175c230d04873ce36234e89"
EXPECTED_SOURCE_TREE = "e08476f2e00d3a63790d2c29d8abe52e56b11964"
MAPPING_FIELDS = {"sourceFile", "selector", "variable", "outputName", "type"}
OVERRIDE_FIELDS = {"androidValue", "overrideReason"}
MAPPING_TYPES = {"color", "dp", "android-dp-override", "duration-ms"}
COMMENT_RE = re.compile(r"/\*.*?\*/", re.DOTALL)
VARIABLE_RE = re.compile(r"^(--[a-zA-Z0-9_-]+)\s*:\s*(.+)$", re.DOTALL)
HEX_COLOR_RE = re.compile(r"^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$")
RGBA_RE = re.compile(
    r"^rgba\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(0(?:\.\d+)?|1(?:\.0+)?)\s*\)$"
)
PX_RE = re.compile(r"^(-?(?:\d+(?:\.\d+)?|\.\d+))px$")
REM_RE = re.compile(r"^(-?(?:\d+(?:\.\d+)?|\.\d+))rem$")
MS_RE = re.compile(r"^(\d+)ms$")
KOTLIN_NAME_RE = re.compile(r"^[A-Z][A-Za-z0-9]*$")


class GenerationError(ValueError):
    pass


def _load_mapping(path: Path) -> dict[str, Any]:
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise GenerationError(f"cannot read mapping: {error}") from error
    if not isinstance(data, dict):
        raise GenerationError("mapping root must be an object")
    return data


def _validate_mapping(data: dict[str, Any]) -> list[dict[str, Any]]:
    required = {"revision", "sourceCommit", "sourceTree", "output", "mappings"}
    missing_top = sorted(required - data.keys())
    if missing_top:
        raise GenerationError(f"mapping is missing fields: {', '.join(missing_top)}")
    if data["revision"] != 1:
        raise GenerationError("unsupported mapping revision")
    if data["sourceCommit"] != EXPECTED_SOURCE_COMMIT:
        raise GenerationError("mapping sourceCommit does not match the pinned source")
    if data["sourceTree"] != EXPECTED_SOURCE_TREE:
        raise GenerationError("mapping sourceTree does not match the pinned source")
    if not isinstance(data["mappings"], list) or not data["mappings"]:
        raise GenerationError("mappings must be a non-empty array")

    mappings: list[dict[str, Any]] = []
    source_keys: set[tuple[str, str, str]] = set()
    output_names: set[str] = set()
    for index, raw_entry in enumerate(data["mappings"]):
        if not isinstance(raw_entry, dict):
            raise GenerationError(f"mapping {index} must be an object")
        missing = sorted(MAPPING_FIELDS - raw_entry.keys())
        if missing:
            raise GenerationError(f"mapping {index} is missing fields: {', '.join(missing)}")
        value_type = raw_entry.get("type")
        allowed_fields = MAPPING_FIELDS | (OVERRIDE_FIELDS if value_type == "android-dp-override" else set())
        extra = sorted(raw_entry.keys() - allowed_fields)
        if extra:
            raise GenerationError(f"mapping {index} has unknown fields: {', '.join(extra)}")
        if not all(isinstance(raw_entry[field], str) and raw_entry[field] for field in MAPPING_FIELDS):
            raise GenerationError(f"mapping {index} fields must be non-empty strings")

        entry = dict(raw_entry)
        source_path = Path(entry["sourceFile"])
        if source_path.is_absolute() or ".." in source_path.parts:
            raise GenerationError(f"mapping {index} sourceFile must be snapshot-relative")
        if not entry["variable"].startswith("--"):
            raise GenerationError(f"mapping {index} variable must be a CSS custom property")
        if not KOTLIN_NAME_RE.fullmatch(entry["outputName"]):
            raise GenerationError(f"mapping {index} outputName is not a Kotlin property name")
        if entry["type"] not in MAPPING_TYPES:
            raise GenerationError(f"mapping {index} has unsupported type {entry['type']!r}")
        if entry["type"] == "android-dp-override":
            override_missing = sorted(OVERRIDE_FIELDS - raw_entry.keys())
            if override_missing:
                raise GenerationError(f"mapping {index} is missing fields: {', '.join(override_missing)}")
            android_value = entry["androidValue"]
            if isinstance(android_value, bool) or not isinstance(android_value, (int, float)) or android_value <= 0:
                raise GenerationError(f"mapping {index} androidValue must be a positive number")
            if not isinstance(entry["overrideReason"], str) or not entry["overrideReason"].strip():
                raise GenerationError(f"mapping {index} overrideReason must be a non-empty string")

        source_key = (entry["sourceFile"], entry["selector"], entry["variable"])
        if source_key in source_keys:
            raise GenerationError(f"duplicate mapping for {entry['variable']}")
        if entry["outputName"] in output_names:
            raise GenerationError(f"duplicate mapping output {entry['outputName']}")
        source_keys.add(source_key)
        output_names.add(entry["outputName"])
        mappings.append(entry)
    return mappings


def _top_level_rules(css: str) -> list[tuple[str, str]]:
    text = COMMENT_RE.sub("", css)
    rules: list[tuple[str, str]] = []
    position = 0
    while position < len(text):
        opening = text.find("{", position)
        if opening < 0:
            if text[position:].strip():
                raise GenerationError("unknown CSS syntax after the final rule")
            break
        header = text[position:opening].strip()
        if not header:
            raise GenerationError("unknown CSS rule with an empty selector")
        depth = 1
        closing = opening + 1
        while closing < len(text) and depth:
            if text[closing] == "{":
                depth += 1
            elif text[closing] == "}":
                depth -= 1
            closing += 1
        if depth:
            raise GenerationError(f"unknown CSS syntax: unclosed rule {header!r}")
        rules.append((header, text[opening + 1 : closing - 1]))
        position = closing
    return rules


def _declarations_for_selector(css: str, selector: str, source_file: str) -> dict[str, str]:
    bodies = [body for header, body in _top_level_rules(css) if header == selector]
    if not bodies:
        raise GenerationError(f"missing selector {selector!r} in {source_file}")

    declarations: dict[str, str] = {}
    for body in bodies:
        for fragment in body.split(";"):
            declaration = fragment.strip()
            if not declaration or not declaration.startswith("--"):
                continue
            match = VARIABLE_RE.fullmatch(declaration)
            if match is None:
                raise GenerationError(f"unknown CSS custom-property syntax in {source_file}: {declaration!r}")
            variable, value = match.groups()
            value = value.strip()
            if variable in declarations:
                raise GenerationError(
                    f"duplicate declaration for {variable} in selector {selector!r} of {source_file}"
                )
            declarations[variable] = value
    return declarations


def _number(value: float) -> str:
    if value.is_integer():
        return str(int(value))
    return f"{value:.4f}".rstrip("0").rstrip(".")


def _color_expression(value: str, variable: str) -> str:
    hex_match = HEX_COLOR_RE.fullmatch(value)
    if hex_match:
        digits = hex_match.group(1)
        if len(digits) == 3:
            digits = "".join(character * 2 for character in digits)
        return f"Color(0xFF{digits.upper()})"

    rgba_match = RGBA_RE.fullmatch(value)
    if rgba_match:
        red, green, blue = (int(rgba_match.group(index)) for index in range(1, 4))
        alpha = float(rgba_match.group(4))
        if any(channel > 255 for channel in (red, green, blue)):
            raise GenerationError(f"unsupported color channel in {variable}: {value}")
        alpha_byte = round(alpha * 255)
        return f"Color(0x{alpha_byte:02X}{red:02X}{green:02X}{blue:02X})"
    raise GenerationError(f"unsupported color value for {variable}: {value}")


def _kotlin_declaration(entry: dict[str, Any], value: str) -> str:
    output_name = entry["outputName"]
    variable = entry["variable"]
    value_type = entry["type"]
    if value_type == "color":
        return f"    val {output_name} = {_color_expression(value, variable)}"
    if value_type == "dp":
        match = PX_RE.fullmatch(value)
        if match is None:
            raise GenerationError(f"unsupported dp value for {variable}: {value}")
        return f"    val {output_name} = {_number(float(match.group(1)))}.dp"
    if value_type == "android-dp-override":
        match = REM_RE.fullmatch(value)
        if match is None:
            raise GenerationError(f"unsupported overridden dp source value for {variable}: {value}")
        return f"    val {output_name} = {_number(float(entry['androidValue']))}.dp"
    if value_type == "duration-ms":
        match = MS_RE.fullmatch(value)
        if match is None:
            raise GenerationError(f"unsupported duration value for {variable}: {value}")
        return f"    const val {output_name} = {int(match.group(1))}"
    raise GenerationError(f"unsupported mapping type {value_type!r}")


def generate_from_data(data: dict[str, Any], snapshot_root: Path) -> str:
    mappings = _validate_mapping(data)
    grouped: dict[tuple[str, str], list[dict[str, Any]]] = defaultdict(list)
    for entry in mappings:
        grouped[(entry["sourceFile"], entry["selector"])].append(entry)

    declarations_by_scope: dict[tuple[str, str], dict[str, str]] = {}
    for (source_file, selector) in grouped:
        source_path = snapshot_root / source_file
        try:
            css = source_path.read_text(encoding="utf-8")
        except OSError as error:
            raise GenerationError(f"missing source file {source_file}: {error}") from error
        declarations_by_scope[(source_file, selector)] = _declarations_for_selector(css, selector, source_file)

    kotlin_lines: list[str] = []
    unused: list[str] = []
    for entry in mappings:
        scope = (entry["sourceFile"], entry["selector"])
        declarations = declarations_by_scope[scope]
        value = declarations.get(entry["variable"])
        if value is None:
            unused.append(f"{entry['sourceFile']} {entry['selector']} {entry['variable']}")
            continue
        kotlin_lines.append(_kotlin_declaration(entry, value))
    if unused:
        raise GenerationError("unused mapping; missing variable: " + ", ".join(unused))

    return "\n".join(
        [
            "// Generated by tools/generate_qz_compose.py. Do not edit.",
            f"// Source commit: {data['sourceCommit']}",
            f"// Source tree: {data['sourceTree']}",
            f"// Mapping revision: {data['revision']}",
            "package com.ultracam.app.ui.theme.generated",
            "",
            "import androidx.compose.ui.graphics.Color",
            "import androidx.compose.ui.unit.dp",
            "",
            "internal object GeneratedQzFoundations {",
            *kotlin_lines,
            "}",
            "",
        ]
    )


def generate(mapping_path: Path, snapshot_root: Path) -> str:
    return generate_from_data(_load_mapping(mapping_path), snapshot_root)


def _output_path(data: dict[str, Any]) -> Path:
    output = data.get("output")
    if not isinstance(output, str) or not output:
        raise GenerationError("mapping is missing output")
    relative = Path(output)
    if relative.is_absolute() or ".." in relative.parts:
        raise GenerationError("mapping output must be repository-relative")
    return ROOT / relative


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Generate primitive Compose foundations from pinned Quetzalcoatl CSS")
    parser.add_argument("--check", action="store_true", help="fail unless the checked-in Kotlin is byte-identical")
    args = parser.parse_args(argv)
    try:
        data = _load_mapping(DEFAULT_MAPPING)
        rendered = generate_from_data(data, DEFAULT_SNAPSHOT)
        output = _output_path(data)
        if args.check:
            if not output.exists() or output.read_text(encoding="utf-8") != rendered:
                raise GenerationError(f"generated output is stale: {output.relative_to(ROOT)}")
            return 0
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_text(rendered, encoding="utf-8")
        return 0
    except GenerationError as error:
        print(f"generate_qz_compose: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
