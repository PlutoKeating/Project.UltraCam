"""Exercise REST release-ID ownership, publication, and rollback boundaries."""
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
RELEASE_ID = 42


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
        self.log = self.tmp / 'gh-commands.jsonl'
        self.state = self.tmp / 'gh-state.json'
        self.env = dict(
            PATH=f'{bin_dir}:/usr/bin:/bin', HOME=str(self.tmp), TMPDIR=str(self.tmp),
            ANDROID_HOME=str(self.tmp), ROOT=str(ROOT), SHA=SHA, PIN=PIN,
            TAG_OBJECT=TAG_OBJECT, NOTES='committed release notes', LOG=str(self.log),
            STATE=str(self.state),
        )

        def executable(path, body):
            path.write_text('#!/usr/bin/env bash\nset -eu\n' + body)
            path.chmod(0o755)

        executable(tools / 'apksigner', '''
[[ "$1 $2 $3" == "verify --verbose --print-certs" ]]
echo "Signer #1 certificate SHA-256 digest: $PIN"
''')
        escaped_quote = chr(92) + chr(34)
        version_declaration = 'versionName = ' + escaped_quote + VERSION + escaped_quote
        executable(bin_dir / 'git', f'''case "$*" in
  'rev-parse --show-toplevel') echo "$ROOT";;
  'rev-parse HEAD') echo "$SHA";;
  'rev-parse --verify refs/tags/{TAG}^{{commit}}') echo "${{LOCAL_TAG_COMMIT:-$SHA}}";;
  'rev-parse refs/tags/{TAG}') echo "$TAG_OBJECT";;
  'status --porcelain --untracked-files=all') echo "${{DIRTY:-}}";;
  "cat-file -e $SHA:docs/releases/{TAG}.md") [[ ${{NOTES_PRESENT:-1}} == 1 ]];;
  "show $SHA:app/build.gradle.kts") printf '%s\n' "${{BUILD_GRADLE:-versionCode = {CODE}
{version_declaration}}}";;
  "show $SHA:docs/releases/{TAG}.md") printf '%s' "$NOTES";;
  *) exit 99;; esac
''')
        gh = bin_dir / 'gh'
        gh.write_text(f'''#!/usr/bin/env python3
import json
import os
from pathlib import Path
import sys
from urllib.parse import parse_qs, urlsplit

args = sys.argv[1:]
with open(os.environ['LOG'], 'a') as log:
    log.write(json.dumps(args) + '\\n')

state_path = Path(os.environ['STATE'])
if state_path.exists():
    state = json.loads(state_path.read_text())
else:
    state = {{'release': None, 'gets': 0, 'tag_gets': 0}}

def save():
    state_path.write_text(json.dumps(state))

def emit(value):
    print(json.dumps(value, separators=(',', ':')))

def release(release_id={RELEASE_ID}, tag='{TAG}', draft=True, assets=None):
    return {{
        'id': release_id,
        'tag_name': tag,
        'draft': draft,
        'html_url': f'https://github.com/{REPO}/releases/tag/{{tag}}',
        'assets': list(assets or []),
    }}

asset_endpoint = '/' + '/'.join(('repos', '{REPO}', 'releases', '{RELEASE_ID}', 'assets'))

if args == ['api', '--hostname', 'github.com', 'repos/{REPO}/git/ref/tags/{TAG}', '--jq', '.object.sha']:
    print(os.environ.get('REMOTE_TAG', os.environ['TAG_OBJECT']))
elif args == ['api', '--hostname', 'github.com', 'repos/{REPO}/actions/runs/42']:
    print(os.environ['RUN'])
elif args == ['api', '--hostname', 'github.com', 'repos/{REPO}/actions/runs/42/attempts/2/jobs']:
    print(os.environ['JOBS'])
elif args == ['api', '--hostname', 'github.com', 'repos/{REPO}/releases/tags/{TAG}']:
    state['tag_gets'] += 1
    save()
    if os.environ.get('PREFLIGHT_ERROR') == 'network' or (os.environ.get('CREATE_DIAGNOSTIC_UNKNOWN') == '1' and state['tag_gets'] > 1):
        print('gh: network unavailable', file=sys.stderr)
        sys.exit(1)
    if os.environ.get('EXISTING_RELEASE') == '1' and state['release'] is None:
        emit(release(release_id=700))
    elif state['release'] is not None:
        emit(state['release'])
    else:
        print('gh: Not Found (HTTP 404)', file=sys.stderr)
        sys.exit(1)
elif len(args) == 8 and args[:5] == ['api', '--hostname', 'github.com', '--method', 'POST'] and args[5] == 'repos/{REPO}/releases' and args[6] == '--input':
    payload = json.loads(Path(args[7]).read_text())
    expected = {{'tag_name': '{TAG}', 'name': 'UltraCam {VERSION}', 'body': os.environ['NOTES'],
                'draft': True, 'prerelease': False, 'make_latest': 'false'}}
    if payload != expected:
        sys.exit(98)
    mode = os.environ.get('CREATE_MODE', 'valid')
    if mode in ('ambiguous-draft', 'ambiguous-public', 'ambiguous-wrong-tag'):
        state['release'] = release(release_id=900)
        if mode == 'ambiguous-public': state['release']['draft'] = False
        if mode == 'ambiguous-wrong-tag': state['release']['tag_name'] = 'v9.9.9'
        save()
        print('gh: connection reset', file=sys.stderr)
        sys.exit(1)
    if mode == 'failure-notfound':
        print('gh: service unavailable', file=sys.stderr)
        sys.exit(1)
    state['release'] = release()
    save()
    if mode == 'invalid-id': emit(release(release_id=0))
    elif mode == 'wrong-tag': emit(release(tag='v9.9.9'))
    elif mode == 'public': emit(release(draft=False))
    elif mode == 'invalid-json': print('{{')
    else: emit(state['release'])
elif len(args) == 8 and args[:3] == ['api', '--method', 'POST'] and args[4:6] == ['-H', args[5]] and args[6] == '--input':
    endpoint = args[3]
    parsed = urlsplit(endpoint)
    if parsed.scheme != 'https' or parsed.netloc != 'uploads.github.com' or parsed.path != asset_endpoint:
        sys.exit(97)
    name = parse_qs(parsed.query).get('name', [''])[0]
    expected_type = 'Content-Type: application/vnd.android.package-archive' if name == '{ASSET}' else 'Content-Type: text/plain'
    if args[5] != expected_type or name not in ('{ASSET}', '{CHECKSUM}'):
        sys.exit(96)
    failure = 'upload1' if name == '{ASSET}' else 'upload2'
    if os.environ.get('FAIL_AT') == failure:
        sys.exit(1)
    path = Path(args[7])
    asset = {{'id': 100 + len(state['release']['assets']), 'name': name, 'size': path.stat().st_size}}
    state['release']['assets'].append(asset)
    save()
    emit(asset)
elif args == ['api', '--hostname', 'github.com', 'repos/{REPO}/releases/{RELEASE_ID}']:
    state['gets'] += 1
    save()
    if os.environ.get('OWNED_GET_UNKNOWN') == '1':
        print('gh: network unavailable', file=sys.stderr)
        sys.exit(1)
    if os.environ.get('FAIL_AT') == 'metadata' and state['gets'] == 1:
        sys.exit(1)
    result = dict(state['release'])
    if os.environ.get('BAD_METADATA') == 'name' and state['gets'] == 1:
        result['assets'] = [{{'id': 1, 'name': 'wrong', 'size': 1}}]
    elif os.environ.get('BAD_METADATA') == 'size' and state['gets'] == 1:
        result['assets'][0] = dict(result['assets'][0], size=1)
    elif os.environ.get('PUBLISH_MODE') == 'bad-final-get' and state['gets'] == 2:
        result['tag_name'] = 'v9.9.9'
    emit(result)
elif len(args) == 6 and args[:5] == ['api', '--hostname', 'github.com', '--method', 'DELETE'] and args[5] == 'repos/{REPO}/releases/{RELEASE_ID}':
    if os.environ.get('DELETE_FAIL') == '1':
        print('gh: delete failed', file=sys.stderr)
        sys.exit(1)
    state['release'] = None
    save()
elif len(args) == 8 and args[:5] == ['api', '--hostname', 'github.com', '--method', 'PATCH'] and args[5] == 'repos/{REPO}/releases/{RELEASE_ID}' and args[6] == '--input':
    payload = json.loads(Path(args[7]).read_text())
    if payload != {{'draft': False, 'make_latest': 'true'}}:
        sys.exit(95)
    mode = os.environ.get('PUBLISH_MODE', 'success')
    if mode == 'failure-draft':
        sys.exit(1)
    state['release']['draft'] = False
    save()
    if mode == 'ambiguous-public':
        print('gh: connection reset', file=sys.stderr)
        sys.exit(1)
    if mode == 'bad-response-public':
        emit(dict(state['release'], id=999))
    else:
        emit(state['release'])
else:
    sys.exit(99)
''')
        gh.chmod(0o755)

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
            **env_changes,
        }
        return subprocess.run(
            ['bash', CREATE, '--local-verified', '42', self.tmp, VERSION, CODE, mode],
            env=env, capture_output=True, text=True,
        )

    def commands(self):
        if not self.log.exists():
            return []
        return [json.loads(line) for line in self.log.read_text().splitlines()]

    def clear_remote(self):
        self.log.unlink(missing_ok=True)
        self.state.unlink(missing_ok=True)

    def state_value(self):
        return json.loads(self.state.read_text()) if self.state.exists() else {'release': None}

    def rest_writes(self):
        writes = []
        for command in self.commands():
            if command[:1] != ['api']:
                continue
            if '--method' in command:
                method_index = command.index('--method')
                method = command[method_index + 1]
                if method in {'POST', 'PATCH', 'DELETE'}:
                    writes.append((method, command[method_index + 2]))
        return writes

    def delete_commands(self):
        return [item for item in self.rest_writes() if item[0] == 'DELETE']

    def post_create_mutations(self):
        return [item for item in self.rest_writes()
                if item[0] in {'PATCH', 'DELETE'} or item[1].startswith('https://uploads.github.com/')]

    def test_draft_retains_owned_verified_release_and_publish_verifies_public_state(self):
        self.stamp()
        draft = self.invoke('--draft')
        self.assertEqual(draft.returncode, 0, draft.stderr)
        saved = self.state_value()['release']
        self.assertEqual((saved['id'], saved['tag_name'], saved['draft']), (RELEASE_ID, TAG, True))
        self.assertEqual([(a['name'], a['size']) for a in saved['assets']], [
            (ASSET, self.apk.stat().st_size), (CHECKSUM, (self.tmp / CHECKSUM).stat().st_size),
        ])
        upload_base = 'https://' + '/'.join(('uploads.github.com', 'repos', REPO, 'releases', str(RELEASE_ID), 'assets'))
        upload_commands = [command for command in self.commands()
                           if command[:3] == ['api', '--method', 'POST'] and command[3].startswith('https://')]
        self.assertEqual([command[3] for command in upload_commands], [
            f'{upload_base}?name={ASSET}', f'{upload_base}?name={CHECKSUM}',
        ])
        self.assertEqual(self.delete_commands(), [])

        self.clear_remote()
        publish = self.invoke('--publish')
        self.assertEqual(publish.returncode, 0, publish.stderr)
        published = self.state_value()['release']
        self.assertEqual((published['id'], published['tag_name'], published['draft']), (RELEASE_ID, TAG, False))
        methods = [method for method, _ in self.rest_writes()]
        self.assertEqual(methods, ['POST', 'POST', 'POST', 'PATCH'])
        self.assertEqual(self.delete_commands(), [])

    def test_fake_tagged_gradle_fixture_preserves_exact_version_bytes(self):
        git = Path(self.env['PATH'].split(':', 1)[0]) / 'git'
        result = subprocess.run(
            [git, 'show', f'{SHA}:app/build.gradle.kts'],
            env=self.env, capture_output=True, text=True, check=True,
        )
        quote = chr(34)
        self.assertEqual(result.stdout, f'versionCode = {CODE}\nversionName = {quote}{VERSION}{quote}\n')

    def test_existing_collision_and_precreate_failure_perform_zero_remote_writes(self):
        self.stamp()
        collision = self.invoke(EXISTING_RELEASE='1')
        self.assertNotEqual(collision.returncode, 0)
        self.assertEqual(self.rest_writes(), [])

        self.clear_remote()
        local_failure = self.invoke(PIN='wrong')
        self.assertNotEqual(local_failure.returncode, 0)
        self.assertEqual(self.rest_writes(), [])

    def test_ambiguous_create_failure_reports_observed_release_without_claiming_ownership(self):
        self.stamp()
        for mode, state_name in [('ambiguous-draft', 'draft'), ('ambiguous-public', 'public')]:
            with self.subTest(mode=mode):
                self.clear_remote()
                result = self.invoke(CREATE_MODE=mode)
                self.assertEqual(result.returncode, 73)
                self.assertIn('ambiguous create outcome', result.stderr)
                self.assertIn('release ID 900', result.stderr)
                self.assertIn(f'https://github.com/{REPO}/releases/tag/{TAG}', result.stderr)
                self.assertIn(state_name, result.stderr)
                self.assertIn('manual cleanup required', result.stderr)
                self.assertEqual(self.post_create_mutations(), [])
                self.assertEqual(self.rest_writes(), [('POST', f'repos/{REPO}/releases')])
                self.assertEqual(self.state_value()['release']['id'], 900)

    def test_failed_create_confirmed_not_found_returns_original_failure_without_followup_write(self):
        self.stamp()
        result = self.invoke(CREATE_MODE='failure-notfound')
        self.assertEqual(result.returncode, 1)
        self.assertIn('no release found', result.stderr.lower())
        self.assertEqual(self.post_create_mutations(), [])
        self.assertEqual(self.rest_writes(), [('POST', f'repos/{REPO}/releases')])
        self.assertIsNone(self.state_value()['release'])

    def test_failed_create_unknown_or_wrong_tag_diagnostic_requires_manual_verification(self):
        self.stamp()
        for changes in [
            {'CREATE_MODE': 'failure-notfound', 'CREATE_DIAGNOSTIC_UNKNOWN': '1'},
            {'CREATE_MODE': 'ambiguous-wrong-tag'},
        ]:
            with self.subTest(changes=changes):
                self.clear_remote()
                result = self.invoke(**changes)
                self.assertEqual(result.returncode, 73)
                self.assertIn('manual verification required', result.stderr)
                self.assertEqual(self.post_create_mutations(), [])
        self.assertEqual(self.delete_commands(), [])

    def test_invalid_create_response_never_arms_rollback(self):
        self.stamp()
        for mode in ['invalid-id', 'wrong-tag', 'public', 'invalid-json']:
            with self.subTest(mode=mode):
                self.clear_remote()
                result = self.invoke(CREATE_MODE=mode)
                self.assertNotEqual(result.returncode, 0)
                self.assertEqual(self.delete_commands(), [])

    def test_each_upload_failure_rolls_back_only_owned_draft_id(self):
        self.stamp()
        for failure in ['upload1', 'upload2']:
            with self.subTest(failure=failure):
                self.clear_remote()
                result = self.invoke(FAIL_AT=failure)
                self.assertNotEqual(result.returncode, 0)
                self.assertEqual(self.delete_commands(), [('DELETE', f'repos/{REPO}/releases/{RELEASE_ID}')])
                self.assertIsNone(self.state_value()['release'])

    def test_metadata_failures_roll_back_owned_draft(self):
        self.stamp()
        for changes in [{'FAIL_AT': 'metadata'}, {'BAD_METADATA': 'name'}, {'BAD_METADATA': 'size'}]:
            with self.subTest(changes=changes):
                self.clear_remote()
                result = self.invoke(**changes)
                self.assertNotEqual(result.returncode, 0)
                self.assertEqual(self.delete_commands(), [('DELETE', f'repos/{REPO}/releases/{RELEASE_ID}')])

    def test_rollback_delete_failure_is_loud_and_uses_dedicated_status(self):
        self.stamp()
        result = self.invoke(FAIL_AT='upload1', DELETE_FAIL='1')
        self.assertEqual(result.returncode, 72)
        self.assertIn(f'release ID {RELEASE_ID}', result.stderr)
        self.assertIn(f'https://github.com/{REPO}/releases/tag/{TAG}', result.stderr)
        self.assertIsNotNone(self.state_value()['release'])

    def test_unknown_rollback_state_never_blind_deletes_and_is_loud(self):
        self.stamp()
        result = self.invoke(FAIL_AT='upload1', OWNED_GET_UNKNOWN='1')
        self.assertEqual(result.returncode, 71)
        self.assertEqual(self.delete_commands(), [])
        self.assertIn('manual cleanup', result.stderr.lower())
        self.assertIn(f'release ID {RELEASE_ID}', result.stderr)

    def test_ambiguous_publish_success_preserves_public_release(self):
        self.stamp()
        result = self.invoke('--publish', PUBLISH_MODE='ambiguous-public')
        self.assertEqual(result.returncode, 1)
        self.assertIn('preserved public owned release', result.stderr)
        self.assertFalse(self.state_value()['release']['draft'])
        self.assertEqual(self.delete_commands(), [])

    def test_publish_failure_while_still_draft_rolls_back(self):
        self.stamp()
        result = self.invoke('--publish', PUBLISH_MODE='failure-draft')
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.delete_commands(), [('DELETE', f'repos/{REPO}/releases/{RELEASE_ID}')])
        self.assertIsNone(self.state_value()['release'])

    def test_publish_response_and_final_get_identity_are_verified(self):
        self.stamp()
        for mode in ['bad-response-public', 'bad-final-get']:
            with self.subTest(mode=mode):
                self.clear_remote()
                result = self.invoke('--publish', PUBLISH_MODE=mode)
                self.assertNotEqual(result.returncode, 0)
                self.assertEqual(self.delete_commands(), [])
                self.assertFalse(self.state_value()['release']['draft'])

    def test_rejects_wrong_source_run_job_notes_signer_revision_and_checksum_before_create(self):
        self.stamp()
        cases = [
            ('env', 'DIRTY', ' M file'), ('env', 'LOCAL_TAG_COMMIT', 'old'),
            ('env', 'REMOTE_TAG', 'other'), ('run', 'head_sha', 'other'),
            ('run', 'event', 'pull_request'), ('run', 'path', 'other.yml'),
            ('run', 'conclusion', 'failure'), ('job', 'conclusion', 'skipped'),
            ('job', 'name', 'irrelevant'), ('env', 'NOTES', ''),
            ('env', 'NOTES_PRESENT', '0'), ('env', 'PIN', 'wrong'),
        ]
        for target_name, key, bad in cases:
            with self.subTest(key=key):
                self.clear_remote()
                target = {'run': self.run_info, 'job': self.job}.get(target_name)
                if target is None:
                    result = self.invoke(**{key: bad})
                else:
                    previous = target.get(key)
                    target[key] = bad
                    result = self.invoke()
                    target[key] = previous
                self.assertNotEqual(result.returncode, 0)
                self.assertEqual(self.rest_writes(), [])

        self.clear_remote()
        self.stamp('0' * 40)
        self.assertIn('not built from tagged HEAD', self.invoke().stderr)
        self.assertEqual(self.rest_writes(), [])
        self.clear_remote()
        self.stamp()
        (self.tmp / CHECKSUM).write_text('incorrect')
        self.assertIn('checksum', self.invoke().stderr)
        self.assertEqual(self.rest_writes(), [])


if __name__ == '__main__':
    unittest.main()
