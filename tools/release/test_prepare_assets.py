"""Exercise versioned release asset preparation with a real SDK-built APK."""
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[2]
PREPARE = ROOT / 'tools/release/prepare_assets.sh'
REAL_SDK = Path(os.environ['ANDROID_HOME'])
PIN = '7d496c931ae55c1fd5fd36898ff158607e95c4beff3e1f030d66d2e8a832d5e5'


class PrepareAssetsTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.tmp = Path(temp.name)
        tools = self.tmp / 'sdk/build-tools/36.0.0'
        tools.mkdir(parents=True)
        (tools / 'aapt').symlink_to(REAL_SDK / 'build-tools/36.0.0/aapt')
        signer = tools / 'apksigner'
        signer.write_text(f'''#!/usr/bin/env bash
set -eu
echo "Signer #1 certificate SHA-256 digest: {PIN}"
''')
        signer.chmod(0o755)
        manifest = self.tmp / 'AndroidManifest.xml'
        manifest.write_text('''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.ultracam.app"
            android:versionCode="2" android:versionName="1.1.0"><uses-sdk android:minSdkVersion="33" android:targetSdkVersion="36"/>
            <application/></manifest>''')
        self.apk = self.tmp / 'input.apk'
        subprocess.run([
            REAL_SDK / 'build-tools/36.0.0/aapt2', 'link',
            '-I', REAL_SDK / 'platforms/android-37.1/android.jar',
            '--manifest', manifest, '-o', self.apk,
        ], check=True)
        self.env = {**os.environ, 'ANDROID_HOME': str(self.tmp / 'sdk')}

    def invoke(self, version='1.1.0', code='2'):
        return subprocess.run(
            [PREPARE, self.apk, self.tmp / 'assets', version, code],
            env=self.env, capture_output=True, text=True,
        )

    def test_writes_versioned_apk_and_matching_checksum(self):
        result = self.invoke()
        self.assertEqual(result.returncode, 0, result.stderr)
        asset = self.tmp / 'assets/UltraCam-1.1.0.apk'
        checksum = self.tmp / 'assets/UltraCam-1.1.0.apk.sha256'
        self.assertEqual(asset.read_bytes(), self.apk.read_bytes())
        self.assertEqual(checksum.read_text(), f'{hashlib.sha256(asset.read_bytes()).hexdigest()}  {asset.name}\n')

    def test_rejects_mismatched_version_or_code(self):
        self.assertNotEqual(self.invoke(version='1.0.0').returncode, 0)
        self.assertNotEqual(self.invoke(code='1').returncode, 0)


if __name__ == '__main__':
    unittest.main()
