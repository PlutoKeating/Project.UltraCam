"""Exercise transactional draft and public release gates with simulated GitHub APIs."""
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
CHECKSUM = f'{ASSET}.sha256'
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
        self.log = self.tmp / 'gh-commands'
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
  "show $SHA:app/build.gradle.kts") printf '%s\n' "${{BUILD_GRADLE:-versionCode = {CODE}
versionName = \\"{VERSION}\\"}}";;
  "show $SHA:docs/releases/{TAG}.md") printf '%s' "$NOTES";;
  *) exit 99;; esac
''')
        executable(bin_dir / 'gh', f'''
{{
  first=1
  for arg in "$@"; do
    if [[ $first == 0 ]]; then printf '\t'; fi
    printf '%s' "$arg"
    first=0
  done
  printf '\n'
}} >> "$LOG"
case "$*" in
  'api --hostname github.com repos/{REPO}/git/ref/tags/{TAG} --jq .object.sha') echo "${{REMOTE_TAG:-$TAG_OBJECT}}";;
  'api --hostname github.com repos/{REPO}/actions/runs/42') echo "$RUN";;
  'api --hostname github.com repos/{REPO}/actions/runs/42/attempts/2/jobs') echo "$JOBS";;
  'release view {TAG} --repo github.com/{REPO}')
    [[ ${{EXISTING_RELEASE:-0}} == 1 ]] && exit 0
    if [[ ${{PREFLIGHT_ERROR:-}} == network ]]; then echo 'network unavailable' >&2; exit 1; fi
    echo 'release not found' >&2
    exit 1;;
  'release create {TAG} --repo github.com/{REPO} --verify-tag --draft --latest=false --title UltraCam {VERSION} --notes-file '*)
    [[ $# == 12 && $(cat "${{12}}") == "$NOTES" && ${{FAIL_AT:-}} != create ]];;
  'release upload {TAG} '*)
    name=$(basename -- "$4")
    if [[ $name == '{ASSET}' ]]; then [[ ${{FAIL_AT:-}} != upload1 ]];
    elif [[ $name == '{CHECKSUM}' ]]; then [[ ${{FAIL_AT:-}} != upload2 ]];
    else exit 98; fi;;
  'release view {TAG} --repo github.com/{REPO} --json isDraft,assets')
    [[ ${{FAIL_AT:-}} != verify ]] || exit 1
    if [[ ${{BAD_METADATA:-}} == name ]]; then
      printf '%s\n' '{{"isDraft":true,"assets":[{{"name":"wrong","size":1}}]}}'
    elif [[ ${{BAD_METADATA:-}} == size ]]; then
      printf '{{"isDraft":true,"assets":[{{"name":"{ASSET}","size":1}},{{"name":"{CHECKSUM}","size":%s}}]}}\n' "$CHECKSUM_SIZE"
    else
      printf '{{"isDraft":true,"assets":[{{"name":"{ASSET}","size":%s}},{{"name":"{CHECKSUM}","size":%s}}]}}\n' "$APK_SIZE" "$CHECKSUM_SIZE"
    fi;;
  'release edit {TAG} --repo github.com/{REPO} --draft=false --latest') [[ ${{FAIL_AT:-}} != edit ]];;
  'release delete {TAG} --repo github.com/{REPO} --yes') exit 0;;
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
        (self.tmp / CHECKSUM).write_text(
            f'{hashlib.sha256(self.apk.read_bytes()).hexdigest()}  {ASSET}\n'
        )

    def invoke(self, mode='--draft', **env_changes):
        env = {
            **self.env,
            'RUN': json.dumps(self.run_info),
            'JOBS': json.dumps({'jobs': [self.job]}),
            'APK_SIZE': str(self.apk.stat().st_size) if self.apk.exists() else '0',
            'CHECKSUM_SIZE': str((self.tmp / CHECKSUM).stat().st_size) if (self.tmp / CHECKSUM).exists() else '0',
            **env_changes,
        }
        return subprocess.run(
            ['bash', CREATE, '--local-verified', '42', self.tmp, VERSION, CODE, mode],
            env=env, capture_output=True, text=True,
        )

    def commands(self):
        if not self.log.exists():
            return []
        return [line.split('\t') for line in self.log.read_text().splitlines()]

    def release_actions(self):
        return [command[1] for command in self.commands() if command[:1] == ['release']]

    def remote_writes(self):
        return [action for action in self.release_actions() if action in {'create', 'upload', 'edit', 'delete'}]

    def clear_log(self):
        self.log.unlink(missing_ok=True)

    def test_draft_keeps_verified_complete_draft_and_publish_edits_last(self):
        self.stamp()
        draft = self.invoke('--draft')
        self.assertEqual(draft.returncode, 0, draft.stderr)
        self.assertEqual(self.release_actions(), ['view', 'create', 'upload', 'upload', 'view'])
        create = next(command for command in self.commands() if command[:2] == ['release', 'create'])
        self.assertIn('--draft', create)
        self.assertIn('--latest=false', create)
        self.assertNotIn(ASSET, create)
        uploads = [Path(command[3]).name for command in self.commands() if command[:2] == ['release', 'upload']]
        self.assertEqual(uploads, [ASSET, CHECKSUM])

        self.clear_log()
        publish = self.invoke('--publish')
        self.assertEqual(publish.returncode, 0, publish.stderr)
        self.assertEqual(self.release_actions(), ['view', 'create', 'upload', 'upload', 'view', 'edit'])
        edit = self.commands()[-1]
        self.assertIn('--draft=false', edit)
        self.assertIn('--latest', edit)

    def test_accepts_successful_main_or_tag_push_for_exact_sha(self):
        self.stamp()
        for ref in ['main', TAG]:
            with self.subTest(ref=ref):
                self.clear_log()
                self.run_info['head_branch'] = ref
                result = self.invoke()
                self.assertEqual(result.returncode, 0, result.stderr)

    def test_existing_release_performs_no_remote_write(self):
        self.stamp()
        result = self.invoke(EXISTING_RELEASE='1')
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.remote_writes(), [])
        self.assertEqual(self.release_actions(), ['view'])

    def test_unconfirmed_preflight_failure_performs_no_remote_write(self):
        self.stamp()
        result = self.invoke(PREFLIGHT_ERROR='network')
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.remote_writes(), [])
        self.assertEqual(self.release_actions(), ['view'])

    def test_create_and_upload_failures_roll_back_without_edit(self):
        self.stamp()
        expected = {
            'create': ['view', 'create', 'delete'],
            'upload1': ['view', 'create', 'upload', 'delete'],
            'upload2': ['view', 'create', 'upload', 'upload', 'delete'],
            'verify': ['view', 'create', 'upload', 'upload', 'view', 'delete'],
        }
        for failure, actions in expected.items():
            with self.subTest(failure=failure):
                self.clear_log()
                result = self.invoke('--publish', FAIL_AT=failure)
                self.assertNotEqual(result.returncode, 0)
                self.assertEqual(self.release_actions(), actions)
                self.assertNotIn('edit', self.release_actions())

    def test_bad_post_upload_metadata_rolls_back_and_edit_failure_also_rolls_back(self):
        self.stamp()
        for bad in ['name', 'size']:
            with self.subTest(bad=bad):
                self.clear_log()
                bad_metadata = self.invoke('--publish', BAD_METADATA=bad)
                self.assertNotEqual(bad_metadata.returncode, 0)
                self.assertEqual(self.release_actions(), ['view', 'create', 'upload', 'upload', 'view', 'delete'])

        self.clear_log()
        edit_failure = self.invoke('--publish', FAIL_AT='edit')
        self.assertNotEqual(edit_failure.returncode, 0)
        self.assertEqual(self.release_actions(), ['view', 'create', 'upload', 'upload', 'view', 'edit', 'delete'])

    def test_rejects_wrong_source_run_job_notes_or_signer_before_remote_write(self):
        self.stamp()
        cases = [
            ('env', 'DIRTY', ' M file'),
            ('env', 'LOCAL_TAG_COMMIT', 'old'),
            ('env', 'REMOTE_TAG', 'other'),
            ('env', 'BUILD_GRADLE', 'versionCode = 999\nversionName = "1.1.0"'),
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
                self.clear_log()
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
                self.assertEqual(self.remote_writes(), [])

    def test_rejects_wrong_revision_checksum_asset_mode_version_or_code(self):
        self.stamp('0' * 40)
        self.assertIn('not built from tagged HEAD', self.invoke().stderr)
        self.assertEqual(self.remote_writes(), [])
        self.clear_log()
        self.stamp()
        (self.tmp / CHECKSUM).write_text('incorrect')
        self.assertIn('checksum', self.invoke().stderr)
        self.assertEqual(self.remote_writes(), [])
        self.clear_log()
        self.stamp()
        unrelated = self.tmp / 'unrelated'
        unrelated.write_text('not the APK')
        (self.tmp / CHECKSUM).write_text(
            f'{hashlib.sha256(unrelated.read_bytes()).hexdigest()}  {unrelated}\n'
        )
        self.assertIn('checksum', self.invoke().stderr)
        self.assertEqual(self.remote_writes(), [])
        self.clear_log()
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


if __name__ == '__main__':
    unittest.main()
