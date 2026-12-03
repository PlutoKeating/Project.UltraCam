"""Dry-run draft publishing with simulated GitHub, Git refs and public signer report."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[2]
SHA = 'a' * 40
PIN = '7d496c931ae55c1fd5fd36898ff158607e95c4beff3e1f030d66d2e8a832d5e5'
ASSET = 'UltraCam-1.0.0.apk'
REPO = 'PlutoKeating/Project.UltraCam'


class DraftTest(unittest.TestCase):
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
        self.run_info = dict(status='completed', conclusion='success', event='push', path='.github/workflows/android.yml',
                             head_repository={'full_name': REPO}, head_branch='v1.0.0', head_sha=SHA, run_attempt=2)
        self.job = dict(name='validation', status='completed', conclusion='success')
        self.env = dict(PATH=f'{bin_dir}:/usr/bin:/bin', HOME=str(self.tmp), TMPDIR=str(self.tmp), ANDROID_HOME=str(self.tmp), ROOT=str(ROOT),
                        SHA=SHA, PIN=PIN, TAG_SHA='b' * 40, NOTES='committed release notes', LOG=str(self.tmp / 'uploads'))

        def executable(path, body):
            path.write_text('#!/bin/bash\nset -eu\n' + body)
            path.chmod(0o755)

        executable(tools / 'apksigner', '[[ "$1 $2 $3" == "verify --verbose --print-certs" ]]; echo "Signer #1 certificate SHA-256 digest: $PIN"')
        executable(bin_dir / 'git', '''case "$*" in
          'rev-parse --show-toplevel') echo "$ROOT";; 'rev-parse HEAD') echo "$SHA";;
          'rev-parse --verify refs/tags/v1.0.0^{commit}') echo "${LOCAL_HEAD:-$SHA}";;
          'rev-parse refs/tags/v1.0.0') echo "$TAG_SHA";; 'status --porcelain --untracked-files=all') echo "${DIRTY:-}";;
          "cat-file -e $SHA:docs/releases/v1.0.0.md") exit 0;; "show $SHA:docs/releases/v1.0.0.md") printf '%s' "$NOTES";;
          *) exit 99;; esac''')
        executable(bin_dir / 'gh', '''case "$*" in
          'api --hostname github.com repos/PlutoKeating/Project.UltraCam/git/ref/tags/v1.0.0 --jq .object.sha') echo "${REMOTE_TAG:-$TAG_SHA}";;
          'api --hostname github.com repos/PlutoKeating/Project.UltraCam/actions/runs/42') echo "$RUN";;
          'api --hostname github.com repos/PlutoKeating/Project.UltraCam/actions/runs/42/attempts/2/jobs') echo "$JOBS";;
          'release create '*)
            [[ "$1 $2 $3 $4 $5 $6 $7 $8" == 'release create v1.0.0 --repo github.com/PlutoKeating/Project.UltraCam --verify-tag --draft --latest=false' ]]
            [[ "$9 ${10} ${11}" == '--title UltraCam 1.0.0 --notes-file' && $# == 14 ]]
            [[ "$(cat "${12}")" == 'committed release notes' ]]
            cd "$(dirname "${13}")"; sha256sum -c "${14}"; echo draft >> "$LOG";;
          *) exit 99;; esac''')
        manifest = self.tmp / 'AndroidManifest.xml'
        manifest.write_text('''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.ultracam.app"
            android:versionCode="1" android:versionName="1.0.0"><uses-sdk android:minSdkVersion="33" android:targetSdkVersion="36"/>
            <application/></manifest>''')
        self.apk = self.tmp / ASSET
        subprocess.run([sdk / 'build-tools/36.0.0/aapt2', 'link', '-I', sdk / 'platforms/android-37.1/android.jar',
                        '--manifest', manifest, '-o', self.apk], check=True)

    def stamp(self, revision=SHA):
        with ZipFile(self.apk, 'a') as apk:
            apk.writestr('META-INF/version-control-info.textproto', f'repositories {{\n  revision: "{revision}"\n}}\n')
        (self.tmp / (ASSET + '.sha256')).write_text(f'{hashlib.sha256(self.apk.read_bytes()).hexdigest()}  {ASSET}\n')

    def invoke(self, *args):
        return subprocess.run([ROOT / 'tools/release/create_draft_release.sh', *args], env={**self.env,
                              'RUN': json.dumps(self.run_info), 'JOBS': json.dumps({'jobs': [self.job]})}, capture_output=True, text=True)

    def draft(self):
        return self.invoke('--local-verified', '42', self.tmp)

    def test_explicit_local_assets_only_create_draft(self):
        self.stamp()
        for ref in ['main', 'v1.0.0']:
            self.run_info['head_branch'] = ref
            result = self.draft()
            self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(Path(self.env['LOG']).read_text(), 'draft\ndraft\n')

    def test_reject_wrong_source_run_job_notes_or_signer(self):
        self.stamp()
        for target, key, bad in [(self.env, 'DIRTY', ' M file'), (self.env, 'LOCAL_HEAD', 'old'), (self.env, 'REMOTE_TAG', 'other'),
                                 (self.run_info, 'head_sha', 'other'), (self.run_info, 'event', 'pull_request'),
                                 (self.run_info, 'path', 'other.yml'), (self.run_info, 'head_branch', 'v2.0.0'),
                                 (self.run_info, 'conclusion', 'failure'), (self.job, 'conclusion', 'skipped'),
                                 (self.job, 'name', 'irrelevant'), (self.env, 'NOTES', ''), (self.env, 'PIN', 'wrong')]:
            with self.subTest(key=key):
                previous = target.get(key)
                target[key] = bad
                self.assertNotEqual(self.draft().returncode, 0)
                if previous is None:
                    del target[key]
                else:
                    target[key] = previous
        self.assertFalse(Path(self.env['LOG']).exists())

    def test_reject_stale_apk_checksum_missing_asset_and_implicit_mode(self):
        self.stamp('0' * 40)
        self.assertIn('not built from tagged HEAD', self.draft().stderr)
        (self.tmp / (ASSET + '.sha256')).write_text('incorrect')
        self.assertIn('checksum mismatch', self.draft().stderr)
        self.apk.unlink()
        self.assertNotEqual(self.draft().returncode, 0)
        self.assertNotEqual(self.invoke('42').returncode, 0)
        self.assertFalse(Path(self.env['LOG']).exists())
