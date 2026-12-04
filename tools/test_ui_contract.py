#!/usr/bin/env python3
"""Static contract for the shipped Android UI and its host verification surface."""

from __future__ import annotations

import re
import subprocess
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
CURRENT_DOCS = (
    "README.md",
    "AGENTS.md",
    "docs/ARCHITECTURE.md",
    "docs/API.md",
    "docs/QUICK_START.md",
)
SCREENSHOT_TASKS = (
    ":core:ui:testDebugScreenshotTestDefaultTestSuite",
    ":feature:capture:testDebugScreenshotTestDefaultTestSuite",
    ":feature:gallery:testDebugScreenshotTestDefaultTestSuite",
    ":feature:settings:testDebugScreenshotTestDefaultTestSuite",
)


def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


def repository_files() -> list[Path]:
    excluded = {".git", ".gradle", ".kotlin", ".superpowers", "build"}
    return [
        path
        for path in ROOT.rglob("*")
        if path.is_file() and not excluded.intersection(path.relative_to(ROOT).parts)
    ]


class UiContractTest(unittest.TestCase):
    def test_workflow_mirror_is_byte_identical(self) -> None:
        self.assertEqual(
            (ROOT / ".github/workflows/android.yml").read_bytes(),
            (ROOT / "docs/ci/android.yml").read_bytes(),
        )

    def test_ci_runs_all_four_screenshot_suites_once(self) -> None:
        workflow = read(".github/workflows/android.yml")
        for task in SCREENSHOT_TASKS:
            self.assertEqual(1, workflow.count(task), task)

    def test_settings_and_current_docs_describe_only_three_feature_modules(self) -> None:
        settings = read("settings.gradle.kts")
        feature_modules = set(re.findall(r'include\("(:feature:[^"]+)"\)', settings))
        self.assertEqual(
            {":feature:capture", ":feature:gallery", ":feature:settings"},
            feature_modules,
        )
        for path in CURRENT_DOCS:
            text = read(path)
            self.assertNotIn("feature/capabilities", text, path)
            self.assertNotIn(":feature:capabilities", text, path)
        self.assertIn("11 Gradle modules", read("README.md"))
        self.assertIn("3 个界面模块", read("AGENTS.md"))
        self.assertIn("11 个 Gradle 模块", read("docs/ARCHITECTURE.md"))

    def test_consumer_capabilities_surface_is_absent(self) -> None:
        self.assertFalse((ROOT / "feature/capabilities").exists())
        inspected = (
            "settings.gradle.kts",
            "app/build.gradle.kts",
            "app/src/main",
            "feature/capture/src/main",
            "feature/settings/src/main",
        )
        forbidden = (":feature:capabilities", "Routes.CAPABILITIES", "onOpenCapabilities")
        for relative in inspected:
            target = ROOT / relative
            files = [target] if target.is_file() else [path for path in target.rglob("*") if path.is_file()]
            for path in files:
                text = path.read_text(encoding="utf-8", errors="ignore")
                for token in forbidden:
                    self.assertNotIn(token, text, str(path.relative_to(ROOT)))

    def test_current_docs_make_no_stale_capabilities_page_claim(self) -> None:
        forbidden = (
            "设备能力报告",
            "设备能力页",
            "能力页",
            "顶栏第二行",
            "five top-bar",
            "five top bar",
        )
        for path in CURRENT_DOCS:
            text = read(path)
            for claim in forbidden:
                self.assertNotIn(claim, text, path)

    def test_generated_foundations_stay_inside_theme(self) -> None:
        offenders = []
        for path in (ROOT / "app").rglob("*.kt"):
            if "GeneratedQzFoundations" in path.read_text(encoding="utf-8"):
                offenders.append(path)
        for base in (ROOT / "core", ROOT / "feature"):
            for path in base.rglob("*.kt"):
                relative = path.relative_to(ROOT).as_posix()
                if "/ui/theme/" in relative:
                    continue
                if "GeneratedQzFoundations" in path.read_text(encoding="utf-8"):
                    offenders.append(path)
        self.assertEqual([], [str(path.relative_to(ROOT)) for path in offenders])

    def test_feature_production_code_has_no_raw_color_literals(self) -> None:
        pattern = re.compile(
            r"Color\s*\(\s*0x[0-9A-Fa-f]+|Color\.(?:Black|White|Red|Green|Blue|Gray|DarkGray|LightGray|Yellow|Cyan|Magenta)\b"
        )
        offenders = []
        for path in (ROOT / "feature").glob("*/src/main/**/*.kt"):
            if pattern.search(path.read_text(encoding="utf-8")):
                offenders.append(str(path.relative_to(ROOT)))
        self.assertEqual([], offenders)

    def test_generator_output_is_clean(self) -> None:
        result = subprocess.run(
            ["python3", "tools/generate_qz_compose.py", "--check"],
            cwd=ROOT,
            text=True,
            capture_output=True,
        )
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_tracked_source_contains_no_external_checkout_path(self) -> None:
        forbidden = "/home/" + "pluto/profile-readme"
        offenders = []
        for path in repository_files():
            if forbidden in path.read_text(encoding="utf-8", errors="ignore"):
                offenders.append(str(path.relative_to(ROOT)))
        self.assertEqual([], offenders)

    def test_verification_records_current_four_suite_gate(self) -> None:
        verification = read("docs/VERIFICATION.md")
        self.assertIn("## 23. 极简界面重构宿主门控", verification)
        for task in SCREENSHOT_TASKS:
            self.assertIn(task, verification)


if __name__ == "__main__":
    unittest.main(verbosity=2)
