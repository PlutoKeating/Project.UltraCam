"""Exercise version-derived local tag and notes source gates."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[2]
CHECK = ROOT / 'tools/release/check_release_source.sh'
SHA = 'a' * 40


class ReleaseSourceTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.tmp = Path(temp.name)
        git = self.tmp / 'git'
        git.write_text(f'''#!/usr/bin/env bash
set -eu
case "$*" in
  'rev-parse HEAD') echo '{SHA}';;
  'rev-parse --verify refs/tags/v1.1.0^{{commit}}') echo "${{TAG_COMMIT:-{SHA}}}";;
  'status --porcelain --untracked-files=all') echo "${{DIRTY:-}}";;
  'cat-file -e {SHA}:docs/releases/v1.1.0.md') [[ ${{NOTES_PRESENT:-1}} == 1 ]];;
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

    def test_rejects_invalid_semver_or_non_positive_code(self):
        for version, code in [('1.1', '2'), ('01.1.0', '2'), ('1.1.0/other', '2'), ('1.1.0', '0'), ('1.1.0', '-1')]:
            with self.subTest(version=version, code=code):
                self.assertNotEqual(self.invoke(version, code).returncode, 0)

    def test_rejects_tag_not_at_head_dirty_tree_or_missing_tagged_notes(self):
        for changes in [{'TAG_COMMIT': 'other'}, {'DIRTY': '?? file'}, {'NOTES_PRESENT': '0'}]:
            with self.subTest(changes=changes):
                self.assertNotEqual(self.invoke(**changes).returncode, 0)


if __name__ == '__main__':
    unittest.main()
