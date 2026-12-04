from __future__ import annotations

import hashlib
import importlib.util
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
GENERATOR_PATH = ROOT / "tools" / "generate_qz_compose.py"
MAPPING_PATH = ROOT / "tools" / "qz_compose_mapping.json"
SNAPSHOT_ROOT = ROOT / "design" / "quetzalcoatl"
SNAPSHOT_RECORD = SNAPSHOT_ROOT / "SNAPSHOT.md"
GENERATED_PATH = (
    ROOT
    / "core/ui/src/main/java/com/ultracam/app/ui/theme/generated/GeneratedQzFoundations.kt"
)

SOURCE_COMMIT = "ef1c139d0d7900e5d175c230d04873ce36234e89"
SOURCE_TREE = "e08476f2e00d3a63790d2c29d8abe52e56b11964"
MANIFEST_SHA256 = "4e73e33d600cee217fce028eef0aa34c66ea5ef91cb1fe8fe83521e6480df436"
ARCHIVE_SHA256 = "f69f9d3c2bc920b61f96ef2e23b4db731d11cacf00809a5ba78876f6e70c03d4"

SOURCE_FILES = {
    "AGENTS.md",
    "CLAUDE.md",
    "README.md",
    "SKILL.md",
    "Showcase.html",
    "components/components.css",
    "fonts/LICENSE-jetbrains-mono.txt",
    "fonts/LICENSE-sora.txt",
    "fonts/jetbrains-mono-latin-400-normal.woff2",
    "fonts/jetbrains-mono-latin-500-normal.woff2",
    "fonts/sora-latin-400-normal.woff2",
    "fonts/sora-latin-500-normal.woff2",
    "fonts/sora-latin-600-normal.woff2",
    "guidelines/components.md",
    "guidelines/diagrams.md",
    "scripts/optics.js",
    "styles.css",
    "tokens/base.css",
    "tokens/colors.css",
    "tokens/dusk.css",
    "tokens/fonts.css",
    "tokens/morning.css",
    "tokens/optics.css",
    "tokens/scale.css",
    "tokens/typography.css",
}

EXPECTED_MAPPINGS = [
    ("tokens/colors.css", ":root", "--qz-void", "Void", "color"),
    ("tokens/colors.css", ":root", "--qz-surface", "Surface", "color"),
    ("tokens/colors.css", ":root", "--qz-well", "Well", "color"),
    ("tokens/colors.css", ":root", "--qz-surface-elevated", "SurfaceElevated", "color"),
    ("tokens/colors.css", ":root", "--qz-ink", "Ink", "color"),
    ("tokens/colors.css", ":root", "--qz-ink-soft", "InkSoft", "color"),
    ("tokens/colors.css", ":root", "--qz-ink-support", "InkSupport", "color"),
    ("tokens/colors.css", ":root", "--qz-ink-subtle", "InkSubtle", "color"),
    ("tokens/colors.css", ":root", "--qz-ink-secondary", "InkSecondary", "color"),
    ("tokens/colors.css", ":root", "--qz-ink-quiet", "InkQuiet", "color"),
    ("tokens/colors.css", ":root", "--qz-ink-muted", "InkMuted", "color"),
    ("tokens/colors.css", ":root", "--qz-hairline", "Hairline", "color"),
    ("tokens/colors.css", ":root", "--qz-line-control", "LineControl", "color"),
    ("tokens/colors.css", ":root", "--qz-border-strong", "BorderStrong", "color"),
    ("tokens/colors.css", ":root", "--qz-ice", "Ice", "color"),
    ("tokens/colors.css", ":root", "--qz-amber", "Amber", "color"),
    ("tokens/scale.css", ":root", "--qz-radius-xs", "RadiusXs", "dp"),
    ("tokens/scale.css", ":root", "--qz-radius-sm", "RadiusSm", "dp"),
    ("tokens/scale.css", ":root", "--qz-radius-md", "RadiusMd", "dp"),
    ("tokens/scale.css", ":root", "--qz-radius-lg", "RadiusLg", "dp"),
    ("tokens/scale.css", ":root", "--qz-radius-xl", "RadiusXl", "dp"),
    ("tokens/scale.css", ":root", "--qz-radius-stage", "RadiusStage", "dp"),
    ("tokens/scale.css", ":root", "--qz-radius-device", "RadiusDevice", "dp"),
    ("tokens/scale.css", ":root", "--qz-radius-dot", "RadiusDot", "dp"),
    ("tokens/scale.css", ":root", "--qz-control-height", "ControlMinimum", "android-dp-override"),
    ("tokens/scale.css", ":root", "--qz-duration-instant", "DurationInstant", "duration-ms"),
    ("tokens/scale.css", ":root", "--qz-duration-fast", "DurationFast", "duration-ms"),
    ("tokens/scale.css", ":root", "--qz-duration-settle", "DurationSettle", "duration-ms"),
    ("tokens/scale.css", ":root", "--qz-duration-feedback", "DurationFeedback", "duration-ms"),
]

WOFF2_HASHES = {
    "fonts/jetbrains-mono-latin-400-normal.woff2": "14425ba9c695763c1547f48a206b7aa60350a33ae23de09f0407877f3fcd89eb",
    "fonts/jetbrains-mono-latin-500-normal.woff2": "cb182feeed4d798ff6961d3c79f7026279448fca0676438aaecb21f3fc39553a",
    "fonts/sora-latin-400-normal.woff2": "98141d7eaa6e9ee35e0827d279018cd33c3e59c6650541ec7de1c692efd93942",
    "fonts/sora-latin-500-normal.woff2": "edd010ebf2f4940b52d8b98296a499c0a783d838e427fa301c67f80959c1f441",
    "fonts/sora-latin-600-normal.woff2": "fa9ab76f30510ad92153c6d6d72d0508884b85e9f0148abdfa963231b2a4845a",
}

TTF_HASHES = {
    "core/ui/src/main/res/font/jbmono_regular.ttf": "ce55e8c081d5416f3cc44db4832a45e7361cc23890320c2740731f450b2432f5",
    "core/ui/src/main/res/font/jbmono_medium.ttf": "897c9ac657679e0122b5966c43b8b15e057ac3194789c6c958b630aa1a737c68",
    "core/ui/src/main/res/font/sora_regular.ttf": "b26e1996f5cbc1817bdaea3426d9b7883bbf136b728521caa18705ac33b9930b",
    "core/ui/src/main/res/font/sora_medium.ttf": "b78619a7a0bf0e7b18189d4d4caea6befa1b7dd3dfe05bfffdf35e017f6a1584",
    "core/ui/src/main/res/font/sora_semibold.ttf": "601bf7dd63a8c90ab9711b45b71942a760b138147d4bd335e5d87d4c5982d428",
}


def load_generator():
    spec = importlib.util.spec_from_file_location("generate_qz_compose", GENERATOR_PATH)
    if spec is None or spec.loader is None:
        raise AssertionError("generator module cannot be loaded")
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


def normalized_hashes(root: Path) -> tuple[str, str]:
    entries = []
    for path in sorted(root.rglob("*")):
        if path.name == "SNAPSHOT.md":
            continue
        if path.is_symlink():
            entries.append((path.relative_to(root).as_posix(), "120000", "blob", os.readlink(path).encode()))
        elif path.is_file():
            mode = "100755" if path.stat().st_mode & 0o111 else "100644"
            entries.append((path.relative_to(root).as_posix(), mode, "blob", path.read_bytes()))
    manifest = b"".join(
        f"{mode} {entry_type} {hashlib.sha256(content).hexdigest()} {len(content)}  {path}\n".encode()
        for path, mode, entry_type, content in entries
    )
    archive = b"".join(
        mode.encode()
        + b"\0"
        + entry_type.encode()
        + b"\0"
        + path.encode()
        + b"\0"
        + str(len(content)).encode()
        + b"\0"
        + content
        for path, mode, entry_type, content in entries
    )
    return hashlib.sha256(manifest).hexdigest(), hashlib.sha256(archive).hexdigest()


class SnapshotProvenanceTest(unittest.TestCase):
    def test_complete_pinned_tree_has_normalized_provenance(self) -> None:
        source_files = {
            path.relative_to(SNAPSHOT_ROOT).as_posix()
            for path in SNAPSHOT_ROOT.rglob("*")
            if (path.is_file() or path.is_symlink()) and path.name != "SNAPSHOT.md"
        }
        self.assertEqual(SOURCE_FILES, source_files)
        self.assertEqual((MANIFEST_SHA256, ARCHIVE_SHA256), normalized_hashes(SNAPSHOT_ROOT))

        record = SNAPSHOT_RECORD.read_text(encoding="utf-8")
        for expected in (SOURCE_COMMIT, SOURCE_TREE, MANIFEST_SHA256, ARCHIVE_SHA256):
            self.assertIn(expected, record)
        self.assertIn("Mapping revision | `1`", record)
        self.assertNotRegex(record, r"/(?:home|Users)/")

    def test_font_families_have_exact_hashes_and_licenses(self) -> None:
        record = SNAPSHOT_RECORD.read_text(encoding="utf-8")
        for relative_path, expected_hash in WOFF2_HASHES.items():
            self.assertEqual(expected_hash, hashlib.sha256((SNAPSHOT_ROOT / relative_path).read_bytes()).hexdigest())
            self.assertIn(expected_hash, record)
        for relative_path, expected_hash in TTF_HASHES.items():
            self.assertEqual(expected_hash, hashlib.sha256((ROOT / relative_path).read_bytes()).hexdigest())
            self.assertIn(expected_hash, record)
        self.assertIn("fonts/LICENSE-sora.txt", record)
        self.assertIn("fonts/LICENSE-jetbrains-mono.txt", record)


@unittest.skipUnless(os.environ.get("QZ_SOURCE_DIR"), "QZ_SOURCE_DIR supplies the pinned source repository")
class SourceVerifierTest(unittest.TestCase):
    def setUp(self) -> None:
        self.temporary = tempfile.TemporaryDirectory()
        self.root = Path(self.temporary.name)
        self.source = self.root / "source"
        subprocess.run(
            ["git", "clone", "--shared", "--no-checkout", os.environ["QZ_SOURCE_DIR"], str(self.source)],
            check=True,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        subprocess.run(
            ["git", "-C", str(self.source), "checkout", "--detach", SOURCE_COMMIT],
            check=True,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        self.vendored = self.root / "vendored"
        shutil.copytree(SNAPSHOT_ROOT, self.vendored, symlinks=True)
        self.generator = load_generator()

    def tearDown(self) -> None:
        self.temporary.cleanup()

    def commit(self, message: str) -> None:
        subprocess.run(["git", "-C", str(self.source), "config", "user.name", "Verifier Test"], check=True)
        subprocess.run(
            ["git", "-C", str(self.source), "config", "user.email", "verifier@example.invalid"], check=True
        )
        subprocess.run(["git", "-C", str(self.source), "add", "-A"], check=True)
        subprocess.run(
            ["git", "-C", str(self.source), "commit", "-m", message],
            check=True,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )

    def test_pinned_source_passes_library_explicit_cli_and_environment_cli(self) -> None:
        self.generator.verify_source_checkout(self.source, self.vendored)

        explicit = subprocess.run(
            [sys.executable, str(GENERATOR_PATH), "--verify-source", str(self.source)],
            cwd=ROOT,
            text=True,
            capture_output=True,
            check=False,
        )
        self.assertEqual(0, explicit.returncode, explicit.stdout + explicit.stderr)

        environment = os.environ.copy()
        environment["QZ_SOURCE_DIR"] = str(self.source)
        from_environment = subprocess.run(
            [sys.executable, str(GENERATOR_PATH), "--verify-source"],
            cwd=ROOT,
            env=environment,
            text=True,
            capture_output=True,
            check=False,
        )
        self.assertEqual(0, from_environment.returncode, from_environment.stdout + from_environment.stderr)

    def test_wrong_commit_and_wrong_tree_are_rejected(self) -> None:
        (self.source / "outside-subtree.txt").write_text("same design tree\n", encoding="utf-8")
        self.commit("change only repository commit")
        with self.assertRaisesRegex(self.generator.GenerationError, "source commit"):
            self.generator.verify_source_checkout(self.source, self.vendored)

        subprocess.run(["git", "-C", str(self.source), "reset", "--hard", SOURCE_COMMIT], check=True, stdout=subprocess.DEVNULL)
        source_token = self.source / "Quetzalcoatl design system/tokens/colors.css"
        source_token.write_text(source_token.read_text(encoding="utf-8") + "\n", encoding="utf-8")
        self.commit("change design tree")
        with self.assertRaisesRegex(self.generator.GenerationError, "source tree"):
            self.generator.verify_source_checkout(self.source, self.vendored)

    def test_dirty_source_subtree_is_rejected(self) -> None:
        source_token = self.source / "Quetzalcoatl design system/tokens/colors.css"
        source_token.write_text(source_token.read_text(encoding="utf-8") + "\n", encoding="utf-8")
        with self.assertRaisesRegex(self.generator.GenerationError, "dirty source subtree"):
            self.generator.verify_source_checkout(self.source, self.vendored)

    def test_regular_file_cannot_replace_the_claude_symlink(self) -> None:
        claude = self.vendored / "CLAUDE.md"
        target_bytes = claude.read_bytes()
        claude.unlink()
        claude.write_bytes(target_bytes)
        with self.assertRaisesRegex(self.generator.GenerationError, "CLAUDE.md.*mode"):
            self.generator.verify_source_checkout(self.source, self.vendored)

    def test_complete_subtree_comparison_rejects_missing_changed_and_extra_entries(self) -> None:
        mutations = {
            "missing": lambda root: (root / "tokens/dusk.css").unlink(),
            "changed": lambda root: (root / "AGENTS.md").write_text("changed\n", encoding="utf-8"),
            "extra": lambda root: (root / "EXTRA.md").write_text("extra\n", encoding="utf-8"),
        }
        for name, mutate in mutations.items():
            candidate = self.root / f"vendored-{name}"
            shutil.copytree(SNAPSHOT_ROOT, candidate, symlinks=True)
            mutate(candidate)
            with self.subTest(name=name):
                with self.assertRaisesRegex(self.generator.GenerationError, name):
                    self.generator.verify_source_checkout(self.source, candidate)


class MappingContractTest(unittest.TestCase):
    def test_mapping_is_the_exact_primitive_allowlist(self) -> None:
        mapping = json.loads(MAPPING_PATH.read_text(encoding="utf-8"))
        self.assertEqual(1, mapping["revision"])
        self.assertEqual(SOURCE_COMMIT, mapping["sourceCommit"])
        self.assertEqual(SOURCE_TREE, mapping["sourceTree"])
        actual = [
            (
                entry["sourceFile"],
                entry["selector"],
                entry["variable"],
                entry["outputName"],
                entry["type"],
            )
            for entry in mapping["mappings"]
        ]
        self.assertEqual(EXPECTED_MAPPINGS, actual)
        control_minimum = next(entry for entry in mapping["mappings"] if entry["outputName"] == "ControlMinimum")
        self.assertEqual(48, control_minimum["androidValue"])
        self.assertEqual(
            "Android interactive targets remain at least 48dp; the compact Web control height resolves to 44px.",
            control_minimum["overrideReason"],
        )

    def test_missing_duplicate_and_unused_mapping_entries_are_rejected(self) -> None:
        generator = load_generator()
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "tokens").mkdir()
            (root / "tokens/test.css").write_text(":root { --qz-value: 8px; }\n", encoding="utf-8")

            base = {
                "revision": 1,
                "sourceCommit": SOURCE_COMMIT,
                "sourceTree": SOURCE_TREE,
                "output": "Generated.kt",
                "mappings": [
                    {
                        "sourceFile": "tokens/test.css",
                        "selector": ":root",
                        "variable": "--qz-value",
                        "outputName": "Value",
                        "type": "dp",
                    }
                ],
            }

            for missing_field in ("sourceFile", "selector", "variable", "outputName", "type"):
                broken = json.loads(json.dumps(base))
                del broken["mappings"][0][missing_field]
                with self.subTest(missing_field=missing_field):
                    with self.assertRaisesRegex(generator.GenerationError, "missing"):
                        generator.generate_from_data(broken, root)

            duplicate = json.loads(json.dumps(base))
            duplicate["mappings"].append(dict(duplicate["mappings"][0]))
            with self.assertRaisesRegex(generator.GenerationError, "duplicate"):
                generator.generate_from_data(duplicate, root)

            unused = json.loads(json.dumps(base))
            unused["mappings"][0]["variable"] = "--qz-absent"
            with self.assertRaisesRegex(generator.GenerationError, "unused"):
                generator.generate_from_data(unused, root)

    def test_selector_scope_duplicate_declarations_and_unknown_values_are_checked(self) -> None:
        generator = load_generator()
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "token.css").write_text(
                ":root { --qz-value: 8px; }\n@media (x) { :root { --qz-value: 9px; } }\n",
                encoding="utf-8",
            )
            mapping = {
                "revision": 1,
                "sourceCommit": SOURCE_COMMIT,
                "sourceTree": SOURCE_TREE,
                "output": "Generated.kt",
                "mappings": [
                    {
                        "sourceFile": "token.css",
                        "selector": ":root",
                        "variable": "--qz-value",
                        "outputName": "Value",
                        "type": "dp",
                    }
                ],
            }
            self.assertIn("val Value = 8.dp", generator.generate_from_data(mapping, root))

            (root / "token.css").write_text(
                ":root { --qz-value: 8px; --qz-value: 9px; }\n",
                encoding="utf-8",
            )
            with self.assertRaisesRegex(generator.GenerationError, "duplicate declaration"):
                generator.generate_from_data(mapping, root)

            (root / "token.css").write_text(":root { --qz-value: calc(8px); }\n", encoding="utf-8")
            with self.assertRaisesRegex(generator.GenerationError, "unsupported"):
                generator.generate_from_data(mapping, root)


class GeneratedFoundationsTest(unittest.TestCase):
    def test_output_is_deterministic_checked_in_and_machine_independent(self) -> None:
        generator = load_generator()
        first = generator.generate(MAPPING_PATH, SNAPSHOT_ROOT)
        second = generator.generate(MAPPING_PATH, SNAPSHOT_ROOT)
        self.assertEqual(first, second)
        self.assertEqual(first, GENERATED_PATH.read_text(encoding="utf-8"))
        self.assertNotIn(str(ROOT), first)
        self.assertNotIn("/" + "home/", first)
        self.assertNotRegex(first, re.compile(r"20\d\d[-T]\d\d"))
        self.assertNotRegex(first, re.compile(r"\b(?:content|status|action|media)[A-Z]", re.IGNORECASE))
        self.assertIn("val ControlMinimum = 48.dp", first)
        self.assertNotIn("ControlHeight", first)

    def test_check_mode_accepts_only_byte_identical_output(self) -> None:
        result = subprocess.run(
            [sys.executable, str(GENERATOR_PATH), "--check"],
            cwd=ROOT,
            text=True,
            capture_output=True,
            check=False,
        )
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
