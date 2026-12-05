"""Exercise draft and public release gates with simulated GitHub APIs."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[2]
CREATE = ROOT / 'tools/release/create_release.sh'
SHA = 'a' * 40
TAG_OBJECT = 'b' * 40
PIN = '7d496c931ae55c1fd5fd36898ff158607e95c4beff3e1f030d66d2e8a832d5e5'
VERSION = '1.1.0'
CODE = '2'
TAG = f'v{VERSION}'
ASSET = f'UltraCam-{VERSION}.apk'
REPO = 'PlutoKeating/Project.UltraCam'


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.tmp = Path(temp.name)
        bin_dir = self.tmp / 'bin'
        bin_dir.mkdir()
        sdk = Path(os.environ['ANDROID_HOME'])
        tools = self.tmp / 'build-tools/36.0.0'
        tools.mkdir(parents=True)
        (tools / 'aapt').symlink_to(sdk / 'build-tools/36.0.0/aapt')
        self.run_info = dict(
            status='completed', conclusion='success', event='push',
            path='.github/workflows/android.yml',
            head_repository={'full_name': REPO}, head_branch=TAG,
            head_sha=SHA, run_attempt=2,
        )
        self.job = dict(name='validation', status='completed', conclusion='success')
        self.log = self.tmp / 'release-args'
        self.env = dict(
            PATH=f'{bin_dir}:/usr/bin:/bin', HOME=str(self.tmp), TMPDIR=str(self.tmp),
            ANDROID_HOME=str(self.tmp), ROOT=str(ROOT), SHA=SHA, PIN=PIN,
            TAG_OBJECT=TAG_OBJECT, NOTES='committed release notes', LOG=str(self.log),
        )

        def executable(path, body):
            path.write_text('#!/usr/bin/env bash\nset -eu\n' + body)
            path.chmod(0o755)

        executable(tools / 'apksigner', '''
[[ "$1 $2 $3" == "verify --verbose --print-certs" ]]
echo "Signer #1 certificate SHA-256 digest: $PIN"
''')
        executable(bin_dir / 'git', f'''case "$*" in
  'rev-parse --show-toplevel') echo "$ROOT";;
  'rev-parse HEAD') echo "$SHA";;
  'rev-parse --verify refs/tags/{TAG}^{{commit}}') echo "${{LOCAL_TAG_COMMIT:-$SHA}}";;
  'rev-parse refs/tags/{TAG}') echo "$TAG_OBJECT";;
  'status --porcelain --untracked-files=all') echo "${{DIRTY:-}}";;
  "cat-file -e $SHA:docs/releases/{TAG}.md") [[ ${{NOTES_PRESENT:-1}} == 1 ]];;
  "show $SHA:docs/releases/{TAG}.md") printf '%s' "$NOTES";;
  *) exit 99;; esac
''')
        executable(bin_dir / 'gh', f'''case "$*" in
  'api --hostname github.com repos/{REPO}/git/ref/tags/{TAG} --jq .object.sha') echo "${{REMOTE_TAG:-$TAG_OBJECT}}";;
  'api --hostname github.com repos/{REPO}/actions/runs/42') echo "$RUN";;
  'api --hostname github.com repos/{REPO}/actions/runs/42/attempts/2/jobs') echo "$JOBS";;
  'release create '*) printf '%s\n' "$@" > "$LOG";;
  *) exit 99;; esac
''')
        manifest = self.tmp / 'AndroidManifest.xml'
        manifest.write_text(f'''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.ultracam.app"
            android:versionCode="{CODE}" android:versionName="{VERSION}"><uses-sdk android:minSdkVersion="33" android:targetSdkVersion="36"/>
            <application/></manifest>''')
        self.apk = self.tmp / ASSET
        subprocess.run([
            sdk / 'build-tools/36.0.0/aapt2', 'link',
            '-I', sdk / 'platforms/android-37.1/android.jar',
            '--manifest', manifest, '-o', self.apk,
        ], check=True)
        self.base_apk = self.apk.read_bytes()

    def stamp(self, revision=SHA):
        self.apk.write_bytes(self.base_apk)
        with ZipFile(self.apk, 'a') as apk:
            apk.writestr('META-INF/version-control-info.textproto', f'repositories {{\n  revision: "{revision}"\n}}\n')
        (self.tmp / f'{ASSET}.sha256').write_text(
            f'{hashlib.sha256(self.apk.read_bytes()).hexdigest()}  {ASSET}\n'
        )

    def invoke(self, mode='--draft', **env_changes):
        env = {
            **self.env,
            'RUN': json.dumps(self.run_info),
            'JOBS': json.dumps({'jobs': [self.job]}),
            **env_changes,
        }
        return subprocess.run(
            ['bash', CREATE, '--local-verified', '42', self.tmp, VERSION, CODE, mode],
            env=env, capture_output=True, text=True,
        )

    def release_args(self):
        return self.log.read_text().splitlines()

    def test_draft_is_non_latest_and_publish_is_public_latest(self):
        self.stamp()
        draft = self.invoke('--draft')
        self.assertEqual(draft.returncode, 0, draft.stderr)
        draft_args = self.release_args()
        self.assertIn('--draft', draft_args)
        self.assertIn('--latest=false', draft_args)

        publish = self.invoke('--publish')
        self.assertEqual(publish.returncode, 0, publish.stderr)
        publish_args = self.release_args()
        self.assertNotIn('--draft', publish_args)
        self.assertIn('--latest=true', publish_args)
        self.assertIn(f'UltraCam {VERSION}', publish_args)

    def test_accepts_successful_main_or_tag_push_for_exact_sha(self):
        self.stamp()
        for ref in ['main', TAG]:
            with self.subTest(ref=ref):
                self.run_info['head_branch'] = ref
                result = self.invoke()
                self.assertEqual(result.returncode, 0, result.stderr)

    def test_rejects_wrong_tag_run_job_notes_or_signer(self):
        self.stamp()
        cases = [
            ('env', 'DIRTY', ' M file'),
            ('env', 'LOCAL_TAG_COMMIT', 'old'),
            ('env', 'REMOTE_TAG', 'other'),
            ('run', 'head_sha', 'other'),
            ('run', 'event', 'pull_request'),
            ('run', 'path', 'other.yml'),
            ('run', 'head_branch', 'v2.0.0'),
            ('run', 'conclusion', 'failure'),
            ('job', 'conclusion', 'skipped'),
            ('job', 'name', 'irrelevant'),
            ('env', 'NOTES', ''),
            ('env', 'NOTES_PRESENT', '0'),
            ('env', 'PIN', 'wrong'),
        ]
        for target_name, key, bad in cases:
            with self.subTest(key=key):
                target = {'run': self.run_info, 'job': self.job}.get(target_name)
                if target is None:
                    result = self.invoke(**{key: bad})
                else:
                    previous = target.get(key)
                    target[key] = bad
                    result = self.invoke()
                    if previous is None:
                        del target[key]
                    else:
                        target[key] = previous
                self.assertNotEqual(result.returncode, 0)
        self.assertFalse(self.log.exists())

    def test_rejects_wrong_revision_checksum_asset_mode_version_or_code(self):
        self.stamp('0' * 40)
        self.assertIn('not built from tagged HEAD', self.invoke().stderr)
        self.stamp()
        (self.tmp / f'{ASSET}.sha256').write_text('incorrect')
        self.assertIn('checksum', self.invoke().stderr)
        self.stamp()
        unrelated = self.tmp / 'unrelated'
        unrelated.write_text('not the APK')
        (self.tmp / f'{ASSET}.sha256').write_text(
            f'{hashlib.sha256(unrelated.read_bytes()).hexdigest()}  {unrelated}\n'
        )
        self.assertIn('checksum', self.invoke().stderr)
        self.stamp()
        self.apk.unlink()
        self.assertNotEqual(self.invoke().returncode, 0)
        self.assertNotEqual(self.invoke('--implicit').returncode, 0)
        bad_version = subprocess.run(
            ['bash', CREATE, '--local-verified', '42', self.tmp, '1.1', CODE, '--draft'],
            env=self.env, capture_output=True, text=True,
        )
        self.assertNotEqual(bad_version.returncode, 0)
        bad_code = subprocess.run(
            ['bash', CREATE, '--local-verified', '42', self.tmp, VERSION, '0', '--draft'],
            env=self.env, capture_output=True, text=True,
        )
        self.assertNotEqual(bad_code.returncode, 0)
        self.assertFalse(self.log.exists())


if __name__ == '__main__':
    unittest.main()
