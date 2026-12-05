"""Exercise APK identity and signer gates with manifests built by the real SDK."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[2]
VERIFY = ROOT / 'tools/release/verify_apk.sh'
REAL_SDK = Path(os.environ['ANDROID_HOME'])
PIN = '7d496c931ae55c1fd5fd36898ff158607e95c4beff3e1f030d66d2e8a832d5e5'


class VerifyApkTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.tmp = Path(temp.name)
        tools = self.tmp / 'build-tools/36.0.0'
        tools.mkdir(parents=True)
        (tools / 'aapt').symlink_to(REAL_SDK / 'build-tools/36.0.0/aapt')
        apksigner = tools / 'apksigner'
        apksigner.write_text(
            '#!/usr/bin/env bash\n'
            'set -eu\n'
            '[[ "$1 $2 $3" == "verify --verbose --print-certs" ]]\n'
            '[[ ${SIGNATURE_VALID:-1} == 1 ]] || exit 1\n'
            'echo "Signer #1 certificate SHA-256 digest: ${SIGNER_PIN}"\n'
            '[[ ${EXTRA_SIGNER:-0} == 0 ]] || echo "Signer #2 certificate SHA-256 digest: ${SIGNER_PIN}"\n'
        )
        apksigner.chmod(0o755)
        self.env = {
            **os.environ,
            'ANDROID_HOME': str(self.tmp),
            'SIGNER_PIN': PIN,
        }

    def build_apk(self, **changes):
        values = dict(package='com.ultracam.app', code='2', version='1.1.0', minimum='33', target='36', debug='') | changes
        manifest = self.tmp / 'AndroidManifest.xml'
        apk = self.tmp / 'test.apk'
        manifest.write_text(('''<manifest xmlns:android="http://schemas.android.com/apk/res/android"
            package="{package}" android:versionCode="{code}" android:versionName="{version}">
            <uses-sdk android:minSdkVersion="{minimum}" android:targetSdkVersion="{target}"/>
            <application {debug}/></manifest>''').format(**values))
        subprocess.run([
            REAL_SDK / 'build-tools/36.0.0/aapt2', 'link',
            '-I', REAL_SDK / 'platforms/android-37.1/android.jar',
            '--manifest', manifest, '-o', apk,
        ], check=True)
        return apk

    def invoke(self, apk, version='1.1.0', code='2', env=None):
        return subprocess.run(
            [VERIFY, apk, version, code],
            env=env or self.env,
            capture_output=True,
            text=True,
        )

    def test_accepts_expected_release_identity(self):
        result = self.invoke(self.build_apk())
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("versionCode='2' versionName='1.1.0'", result.stdout)
        self.assertIn(f'signerSha256={PIN}', result.stdout)

    def test_rejects_wrong_package_version_code_sdk_debuggable_or_signer(self):
        cases = [
            ({'package': 'other.app'}, {}, 'package'),
            ({'version': '1.0.0'}, {}, 'versionName'),
            ({'code': '1'}, {}, 'versionCode'),
            ({'minimum': '32'}, {}, 'minSdk'),
            ({'target': '35'}, {}, 'targetSdk'),
            ({'debug': 'android:debuggable="true"'}, {}, 'Debuggable'),
            ({}, {'SIGNER_PIN': 'wrong'}, 'signer'),
            ({}, {'SIGNATURE_VALID': '0'}, 'signature verification'),
        ]
        for manifest_changes, env_changes, reason in cases:
            with self.subTest(reason=reason):
                result = self.invoke(self.build_apk(**manifest_changes), env=self.env | env_changes)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(reason, result.stderr)

    def test_expected_version_and_code_are_not_inferred_from_apk(self):
        apk = self.build_apk()
        self.assertIn('versionName', self.invoke(apk, version='1.0.0').stderr)
        self.assertIn('versionCode', self.invoke(apk, code='1').stderr)

    def test_real_apksigner_rejects_unsigned_sdk_fixture(self):
        result = self.invoke(self.build_apk(), env={**os.environ, 'ANDROID_HOME': str(REAL_SDK)})
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('signature verification', result.stderr)

    def test_rejects_multiple_signer_lines(self):
        result = self.invoke(self.build_apk(), env=self.env | {'EXTRA_SIGNER': '1'})
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('signer', result.stderr)


if __name__ == '__main__':
    unittest.main()
