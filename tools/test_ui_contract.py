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
STALE_UI_CLAIMS = (
    "### 2. 设备能力报告",
    "点顶栏第二行第三枚",
    "能力报告 + 取景页",
    "冰蓝 LED",
    "双摄并发就绪",
    "若报告显示",
    "点「RAW」按钮",
    "capture_raw_button",
    "Device capability report",
    "device capability page",
    "five top-bar",
    "five top bar",
)
# VERIFICATION keeps the original evidence from these completed batches verbatim.
HISTORICAL_STALE_CLAIM_ALLOWLIST = {
    "docs/VERIFICATION.md": frozenset({9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19}),
}
SCREENSHOT_TASKS = (
    ":core:ui:testDebugScreenshotTestDefaultTestSuite",
    ":feature:capture:testDebugScreenshotTestDefaultTestSuite",
    ":feature:gallery:testDebugScreenshotTestDefaultTestSuite",
    ":feature:settings:testDebugScreenshotTestDefaultTestSuite",
)
ANDROID_TEST_COMPILE_TASKS = (
    ":app:compileDebugAndroidTestKotlin",
    ":feature:capture:compileDebugAndroidTestKotlin",
    ":feature:gallery:compileDebugAndroidTestKotlin",
    ":feature:settings:compileDebugAndroidTestKotlin",
)
LEGACY_QZ_ALIASES = (
    "Void",
    "Well",
    "Elevated",
    "Ink",
    "InkSoft",
    "InkSupport",
    "InkSecondary",
    "InkMuted",
    "LineControl",
    "Ice",
    "Amber",
)
ALLOWED_URI_SCHEMES = frozenset({"content", "http", "https", "qz-source"})
URI_WRAPPER_SCHEMES = frozenset({"jar", "zip"})
ALLOWED_POSIX_PATHS = (
    re.compile("/" + r"path/to/pinned/checkout$"),
    re.compile("/" + r"tmp/kt(?:/.*)?$"),
    re.compile("/" + r"tmp/[A-Za-z0-9._-]+\.partial$"),
    re.compile("/" + r"dev/shm/ultracam-ui-[A-Za-z0-9.*-]+(?:/.*)?$"),
    re.compile("/" + r"dev/shm/\.\.\.$"),
    re.compile("/" + r"usr/lib/jvm/java-17-openjdk-amd64(?:/.*)?$"),
    re.compile("/" + r"dev/null$"),
    re.compile("/" + r"bin/sh$"),
    re.compile("/" + r"docs/assets/local/$"),
    re.compile("/" + r"META-INF/[A-Za-z0-9{}.,_-]+$"),
)
SCHEME = re.compile(r"^(?P<scheme>[A-Za-z][A-Za-z0-9+.-]*):(?P<target>.*)$")
PATH_SEPARATOR = r"(?:/|" + re.escape(chr(92)) + r")"
WINDOWS_DRIVE_PATH = re.compile(r"^[A-Za-z]:" + PATH_SEPARATOR)
VARIABLE_ROOT_REFERENCE = re.compile(
    r'''(?x)(?:"?\$(?:\{[^}]+\}|[A-Za-z_][A-Za-z0-9_]*)"?|%[A-Za-z_][A-Za-z0-9_]*%)
        (?:/[^\s'"`)\],;]+)+'''
)
REFERENCE_CANDIDATE = re.compile(
    r"(?:^|[\s'\"`=(])"
    r"(?P<reference>"
    r"[A-Za-z]:" + PATH_SEPARATOR + r"[^\s'\"`)\],;]+"
    r"|(?:[A-Za-z][A-Za-z0-9+.-]*:)+" + PATH_SEPARATOR + r"+[^\s'\"`)\],;]+"
    r"|(?:file|jar|zip):[^\s'\"`)\],;]+"
    r"|//[^/\s'\"`)\],;]+/[^\s'\"`)\],;]+"
    r"|" + re.escape(chr(92)) + r"{2}[^\\/\s]+" + PATH_SEPARATOR + r"[^\s'\"`)\],;]+"
    r"|/(?![/*])(?:[A-Za-z0-9._~+*{}-]+/)+(?:[A-Za-z0-9._~+*{}-]+)?"
    r")",
    re.IGNORECASE | re.MULTILINE,
)


def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


def tracked_text_files() -> list[tuple[Path, str]]:
    result = subprocess.run(
        ["git", "ls-files", "-z"],
        cwd=ROOT,
        check=True,
        capture_output=True,
    )
    files = []
    for raw_path in result.stdout.split(b"\0"):
        if not raw_path:
            continue
        path = ROOT / raw_path.decode("utf-8")
        content = path.read_bytes()
        if b"\0" in content:
            continue
        try:
            text = content.decode("utf-8")
        except UnicodeDecodeError:
            continue
        files.append((path, text))
    return files


def external_checkout_paths(text: str) -> list[str]:
    text = VARIABLE_ROOT_REFERENCE.sub("", text)
    return [
        candidate
        for match in REFERENCE_CANDIDATE.finditer(text)
        if is_external_checkout_reference(candidate := match.group("reference"))
    ]


def is_external_checkout_reference(reference: str) -> bool:
    if ".." in re.split(r"[\\/]", reference):
        return True
    if WINDOWS_DRIVE_PATH.match(reference):
        return True

    scheme_match = SCHEME.match(reference)
    if scheme_match:
        scheme = scheme_match.group("scheme").lower()
        target = scheme_match.group("target")
        if scheme in ALLOWED_URI_SCHEMES:
            return False
        if scheme == "file":
            return True
        if scheme in URI_WRAPPER_SCHEMES:
            wrapped_target = target.split("!", 1)[0]
            if SCHEME.match(wrapped_target):
                return is_external_checkout_reference(wrapped_target)
            if wrapped_target.startswith(("/", "\\")):
                return True
            return False
        return target.startswith(("/", "\\")) or "/" in target or "\\" in target

    if reference.startswith(("//", "\\\\")):
        return True
    if reference.startswith("/"):
        return not any(allowed.fullmatch(reference) for allowed in ALLOWED_POSIX_PATHS)
    return False


def top_level_section_number(text: str, offset: int) -> int | None:
    section = None
    for match in re.finditer(r"(?m)^## (\d+)\.", text[:offset]):
        section = int(match.group(1))
    return section


def section(text: str, heading: str) -> str:
    start = text.index(heading)
    next_heading = text.find("\n## ", start + len(heading))
    return text[start:] if next_heading < 0 else text[start:next_heading]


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

    def test_current_sections_make_no_stale_ui_claim(self) -> None:
        offenders = []
        for path in (*CURRENT_DOCS, "docs/VERIFICATION.md"):
            text = read(path)
            allowed_sections = HISTORICAL_STALE_CLAIM_ALLOWLIST.get(path, frozenset())
            for claim in STALE_UI_CLAIMS:
                for match in re.finditer(re.escape(claim), text, flags=re.IGNORECASE):
                    section_number = top_level_section_number(text, match.start())
                    if section_number in allowed_sections:
                        continue
                    offenders.append(f"{path} §{section_number or 'preamble'}: {claim}")
        self.assertEqual([], offenders)

    def test_current_device_guides_follow_the_minimal_photo_path(self) -> None:
        guides = {
            "docs/QUICK_START.md §4": section(read("docs/QUICK_START.md"), "## 4. 首启应看到什么"),
            "docs/VERIFICATION.md §5": section(read("docs/VERIFICATION.md"), "## 5. 真机验收清单"),
        }
        required = ("CAMERA", "取景", "Tools", "普通快门", "系统相册", "读回")
        for label, text in guides.items():
            for phrase in required:
                self.assertIn(phrase, text, f"{label}: {phrase}")

    def test_generated_foundations_stay_inside_theme(self) -> None:
        offenders = []
        for path in (ROOT / "app").rglob("*.kt"):
            if "GeneratedQzFoundations" in path.read_text(encoding="utf-8"):
                offenders.append(path)
        for base in (ROOT / "core", ROOT / "feature"):
            for path in base.rglob("*.kt"):
                relative = path.relative_to(ROOT).as_posix()
                if "/" + "ui/theme/" in relative:
                    continue
                if "GeneratedQzFoundations" in path.read_text(encoding="utf-8"):
                    offenders.append(path)
        self.assertEqual([], [str(path.relative_to(ROOT)) for path in offenders])

    def test_qz_public_api_has_no_compatibility_aliases(self) -> None:
        tokens = read("core/ui/src/main/java/com/ultracam/app/ui/theme/Tokens.kt")
        callers = []
        legacy_reference = re.compile(r"\bQz\.(" + "|".join(LEGACY_QZ_ALIASES) + r")\b")
        for alias in LEGACY_QZ_ALIASES:
            self.assertNotRegex(tokens, rf"(?m)^\s*val {alias}\s*=", alias)
        for base in (ROOT / "app", ROOT / "core", ROOT / "feature"):
            for path in base.rglob("*.kt"):
                if legacy_reference.search(path.read_text(encoding="utf-8")):
                    callers.append(str(path.relative_to(ROOT)))
        self.assertEqual([], callers)

    def test_slider_contract_matches_material_canvas_implementation(self) -> None:
        api = read("docs/API.md")
        controls = read("core/ui/src/main/java/com/ultracam/app/ui/components/Controls.kt")
        self.assertNotIn("34dp 视觉轨道", api)
        for contract in ("Material 3 `Slider`", "16dp `Canvas`", "ProgressBarRangeInfo", "setProgress"):
            self.assertIn(contract, api)
        self.assertIn("Slider(", controls)
        self.assertIn(".height(16.dp)", controls)

    def test_minimal_ui_spec_records_approval(self) -> None:
        spec = read("docs/superpowers/specs/2026-12-04-minimal-ui-redesign.md")
        self.assertIn("**状态：已批准（2026-12-04）**", spec)
        self.assertNotIn("**状态：待用户批准**", spec)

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

    def test_absolute_checkout_detector_covers_common_platform_paths(self) -> None:
        backslash = chr(92)
        fixtures = (
            "/" + "home/alice/work/project",
            "/" + "Users/bob/work/project",
            backslash.join(("C:", "Users", "carol", "work", "project")),
            "D:" + "/" + "work/project",
            "file" + ":" + "///" + "home/dana/work/project",
        )
        for fixture in fixtures:
            self.assertTrue(external_checkout_paths(fixture), fixture)
        for allowed in ("https://example.com/home/alice/project", "DCIM/UltraCam", "/tmp/kt"):
            self.assertEqual([], external_checkout_paths(allowed), allowed)

    def test_absolute_checkout_detector_covers_generic_roots_and_repo_segments(self) -> None:
        backslash = chr(92)
        fixtures = (
            "/" + "workspace/agent/repository",
            "/" + "workspaces/agent/repository",
            "/" + "opt/src/repository",
            "/" + "src/repository",
            "/" + "mnt/build/repository",
            "file" + ":" + "/" * 2 + "buildhost/share/repository",
            "file" + ":" + "/" + "var/build/repository",
            "file" + ":" + "relative/repository",
            "path:" + "/" + "var/build/repository",
            backslash * 2 + backslash.join(("buildhost", "share", "repository")),
            "/" + "var/lib/build/arbitrary-repository",
            "/" + "var/lib/build/Project.UltraCam/docs",
            "/" + "srv/repos/profile-readme/Quetzalcoatl design system",
            "/" + "tmp/ktsx/cache",
            "/" + "tmp/kt-other/cache",
            "/" + "tmp/kt2/cache",
        )
        for fixture in fixtures:
            self.assertTrue(external_checkout_paths(fixture), fixture)
        for allowed in (
            "https://buildhost/workspace/Project.UltraCam",
            "content://media/external/images/media/42",
            "qz-source://profile-readme/tokens/colors.css",
            "Pictures/UltraCam",
            "DCIM/UltraCam",
            "/" + "tmp/kt",
            "/" + "tmp/kt/cache/compiler.jar",
            "tmp/kt/cache/compiler.jar",
        ):
            self.assertEqual([], external_checkout_paths(allowed), allowed)

    def test_path_policy_rejects_traversal_before_allowlist(self) -> None:
        backslash = chr(92)
        traversals = (
            "/tmp/kt/" + "../../home/alice/repo",
            "/dev/shm/ultracam-ui-x/" + "../../home/alice/repo",
            backslash.join(("C:", "tmp", "kt", "..", "..", "Users", "alice", "repo")),
            backslash * 2
            + backslash.join(("buildhost", "share", "ultracam-ui-x", "..", "..", "Users", "alice", "repo")),
        )
        for fixture in traversals:
            self.assertTrue(external_checkout_paths(fixture), fixture)
        for allowed in (
            "/tmp/kt/cache/compiler.jar",
            "/dev/shm/ultracam-ui-x/logs/gate.log",
        ):
            self.assertEqual([], external_checkout_paths(allowed), allowed)

    def test_path_policy_rejects_forward_unc_and_nested_local_schemes(self) -> None:
        fixtures = (
            "/" * 2 + "server/share/repo",
            "/" * 2 + "server/share/../repo",
            "jar" + ":" + "file" + ":" + "/" + "home/alice/repo.jar",
            "jar" + ":" + "file" + ":" + "/" * 3 + "home/alice/repo.jar",
            "zip" + ":" + "file" + ":" + "/" + "workspace/repo.zip",
            "jar" + ":" + "zip" + ":" + "file" + ":" + "/" + "home/alice/repo.zip",
            "jar" + ":" + "path" + ":" + "/" + "workspace/repo.jar",
        )
        expected_hex = (
            "2f2f7365727665722f73686172652f7265706f",
            "2f2f7365727665722f73686172652f2e2e2f7265706f",
            "6a61723a66696c653a2f686f6d652f616c6963652f7265706f2e6a6172",
            "6a61723a66696c653a2f2f2f686f6d652f616c6963652f7265706f2e6a6172",
            "7a69703a66696c653a2f776f726b73706163652f7265706f2e7a6970",
            "6a61723a7a69703a66696c653a2f686f6d652f616c6963652f7265706f2e7a6970",
            "6a61723a706174683a2f776f726b73706163652f7265706f2e6a6172",
        )
        for fixture, exact_hex in zip(fixtures, expected_hex, strict=True):
            self.assertEqual(exact_hex, fixture.encode().hex())
            self.assertTrue(external_checkout_paths(fixture), fixture)

    def test_path_policy_preserves_allowed_uri_and_bounded_path_near_misses(self) -> None:
        allowed = (
            "https://server/share/repo",
            "http://server/share/repo",
            "content://media/external/images/media/42",
            "qz-source://profile-readme/tokens/colors.css",
            "jar:https://example.com/repo.jar!/META-INF/manifest.mf",
            "zip:content://media/external/file/42",
            "/tmp/kt/cache/compiler.jar",
            "/dev/shm/ultracam-ui-round5/logs/gate.log",
        )
        for fixture in allowed:
            self.assertEqual([], external_checkout_paths(fixture), fixture)

        rejected = (
            "/" + "tmp/ktsx/cache/compiler.jar",
            "/" + "dev/shm/ultracam-ui/logs/gate.log",
            "jar" + ":" + "/" + "home/alice/repo.jar",
            "zip" + ":" + "path" + ":" + "/" + "workspace/repo.zip",
            "jar:https://example.com/repo.jar!/" + "../secret",
        )
        for fixture in rejected:
            self.assertTrue(external_checkout_paths(fixture), fixture)

    def test_tracked_text_contains_no_external_checkout_path(self) -> None:
        offenders = []
        for path, text in tracked_text_files():
            matches = external_checkout_paths(text)
            if matches:
                offenders.append(f"{path.relative_to(ROOT)}: {', '.join(matches)}")
        self.assertEqual([], offenders)

    def test_verification_records_current_four_suite_gate(self) -> None:
        verification = read("docs/VERIFICATION.md")
        self.assertIn("## 23. 极简界面重构宿主门控", verification)
        for task in SCREENSHOT_TASKS:
            self.assertIn(task, verification)
        for evidence in (
            "379/379",
            "37/37",
            "**0 error / 14 warnings**",
            "112 个 Kotlin 文件",
            "252/252",
            "24/24",
            "47,036,482 bytes",
        ):
            self.assertIn(evidence, verification)

    def test_verification_gate_compiles_four_android_test_modules(self) -> None:
        current = section(read("docs/VERIFICATION.md"), "## 23. 极简界面重构宿主门控")
        for task in ANDROID_TEST_COMPILE_TASKS:
            self.assertEqual(1, current.count(task), task)
        self.assertIn("compile-only 通过", current)

    def test_verification_archive_commands_prepare_git_index_for_static_scan(self) -> None:
        current = section(read("docs/VERIFICATION.md"), "## 23. 极简界面重构宿主门控")
        commit = current.index("COMMIT=$(git rev-parse HEAD)")
        destination = current.index("DEST=$(mktemp -d /dev/shm/ultracam-ui-check.XXXXXX)")
        cleanup = current.index("trap '")
        archive = current.index('git archive "$COMMIT"')
        init = current.index("git init -q")
        add = current.index("git add -A")
        source = current.index(': "${QZ_SOURCE_DIR:?')
        static = current.index("python3 tools/test_ui_contract.py")
        diff = current.index("git diff --cached --check")
        self.assertNotIn("<commit>", current)
        self.assertLess(commit, archive)
        self.assertLess(destination, archive)
        self.assertLess(cleanup, archive)
        self.assertLess(archive, init)
        self.assertLess(init, add)
        self.assertLess(add, source)
        self.assertLess(add, static)
        self.assertLess(static, diff)

    def test_verification_archive_script_is_fail_fast_and_requires_explicit_source(self) -> None:
        current = section(read("docs/VERIFICATION.md"), "## 23. 极简界面重构宿主门控")
        script = re.search(r"```bash\n(?P<body>.*?)\n```", current, re.DOTALL)
        self.assertIsNotNone(script)
        body = script.group("body")
        lines = body.splitlines()
        self.assertEqual("set -euo pipefail", lines[0])
        export = body.index("export QZ_SOURCE_DIR=" + "/path" + "/" + "to/pinned/checkout")
        guard = body.index(': "${QZ_SOURCE_DIR:?')
        self.assertLess(export, guard)
        self.assertNotIn("QZ_SOURCE_DIR=../", body)

    def test_current_hdr_checklist_matches_original_and_sdr_contract(self) -> None:
        current = section(read("docs/VERIFICATION.md"), "## 5. 真机验收清单")
        for contract in (
            "HDR 原片",
            "增益图",
            "不改写",
            "SDR 处理照片",
            "风格",
            "水印",
            "镜像",
            "MediaStoreGallery.saveHdrOriginal",
            "CaptureViewModel",
            "settleConcurrentHdr",
            "0–2",
            "最多一份",
        ):
            self.assertIn(contract, current)
        self.assertNotIn("成片不做调色", current)
        self.assertNotIn("ImagePipeline.persistDirect", current)

    def test_current_hdr_checklist_reports_no_gain_map_by_capture_mode(self) -> None:
        current = section(read("docs/VERIFICATION.md"), "## 5. 真机验收清单")
        for contract in (
            "`settleHdr`",
            "`OriginalIssue.NO_GAIN_MAP`",
            "顺序混合 HDR/SDR",
            "`completeSequentialCapture`",
            "不按角色声称",
            "`saveHdrSingle`",
            "`HdrOutputNote.NO_GAIN_MAP`",
        ):
            self.assertIn(contract, current)
        self.assertNotIn("没有增益图的角色不发布 HDR 原片并明确提示", current)


if __name__ == "__main__":
    unittest.main(verbosity=2)
