"""Exercise version-derived local tag and notes source gates."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[2]
CHECK = ROOT / 'tools/release/check_release_source.sh'
LIB = ROOT / 'tools/release/release_lib.sh'
SHA = 'a' * 40


class ReleaseSourceTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.tmp = Path(temp.name)
        git = self.tmp / 'git'
        escaped_quote = chr(92) + chr(34)
        version_declaration = '        versionName = ' + escaped_quote + '1.1.0' + escaped_quote
        git.write_text(f'''#!/usr/bin/env bash
set -eu
case "$*" in
  'rev-parse HEAD') echo '{SHA}';;
  'rev-parse --verify refs/tags/v1.1.0^{{commit}}'|'rev-parse --verify refs/tags/v1.2.0^{{commit}}') echo "${{TAG_COMMIT:-{SHA}}}";;
  'status --porcelain --untracked-files=all') echo "${{DIRTY:-}}";;
  'cat-file -e {SHA}:docs/releases/v1.1.0.md'|'cat-file -e {SHA}:docs/releases/v1.2.0.md') [[ ${{NOTES_PRESENT:-1}} == 1 ]];;
  'show {SHA}:app/build.gradle.kts') printf '%s\n' "${{BUILD_GRADLE:-        versionCode = 2
{version_declaration}}}";;
  *) exit 99;;
esac
''')
        git.chmod(0o755)
        self.env = {**os.environ, 'PATH': f'{self.tmp}:/usr/bin:/bin'}

    def invoke(self, version='1.1.0', code='2', **env_changes):
        return subprocess.run(
            [CHECK, version, code], env=self.env | env_changes,
            capture_output=True, text=True,
        )

    def test_accepts_clean_head_with_version_derived_tag_and_notes(self):
        result = self.invoke()
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_semver_validator_preserves_release_regex_behavior(self):
        command = 'source "$1"; validate_release_identity "$2" "$3"'
        for version in ['1.1.0', '1.2.3-alpha.1+build.5']:
            with self.subTest(valid=version):
                result = subprocess.run(['bash', '-c', command, 'bash', LIB, version, '2'], capture_output=True, text=True)
                self.assertEqual(result.returncode, 0, result.stderr)
        for version in ['1.1', '01.1.0', '1.2.3-01']:
            with self.subTest(invalid=version):
                result = subprocess.run(['bash', '-c', command, 'bash', LIB, version, '2'], capture_output=True, text=True)
                self.assertNotEqual(result.returncode, 0)

    def test_fake_gradle_fixture_preserves_exact_version_bytes(self):
        result = subprocess.run(
            [self.tmp / 'git', 'show', f'{SHA}:app/build.gradle.kts'],
            env=self.env, capture_output=True, text=True, check=True,
        )
        quote = chr(34)
        self.assertEqual(
            result.stdout,
            f'        versionCode = 2\n        versionName = {quote}1.1.0{quote}\n',
        )

    def test_rejects_invalid_semver_or_non_positive_code(self):
        for version, code in [('1.1', '2'), ('01.1.0', '2'), ('1.1.0/other', '2'), ('1.1.0', '0'), ('1.1.0', '-1')]:
            with self.subTest(version=version, code=code):
                self.assertNotEqual(self.invoke(version, code).returncode, 0)

    def test_rejects_valid_but_wrong_source_version_or_positive_code(self):
        wrong_name = self.invoke(version='1.2.0')
        self.assertNotEqual(wrong_name.returncode, 0)
        self.assertIn('source versionName', wrong_name.stderr)
        wrong_code = self.invoke(code='999')
        self.assertNotEqual(wrong_code.returncode, 0)
        self.assertIn('source versionCode', wrong_code.stderr)

    def test_rejects_missing_or_duplicate_source_identity(self):
        valid = 'versionCode = 2\nversionName = "1.1.0"'
        cases = [
            'versionName = "1.1.0"',
            'versionCode = 2',
            valid + '\nversionName = "1.1.0"',
            valid + '\nversionCode = 2',
        ]
        for build_gradle in cases:
            with self.subTest(build_gradle=build_gradle):
                result = self.invoke(BUILD_GRADLE=build_gradle)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn('exactly one', result.stderr)

    def test_rejects_tag_not_at_head_dirty_tree_or_missing_tagged_notes(self):
        for changes in [{'TAG_COMMIT': 'other'}, {'DIRTY': '?? file'}, {'NOTES_PRESENT': '0'}]:
            with self.subTest(changes=changes):
                self.assertNotEqual(self.invoke(**changes).returncode, 0)


if __name__ == '__main__':
    unittest.main()
