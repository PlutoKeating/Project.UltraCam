"""Exercise rejection paths using unsigned APKs produced by the real SDK."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[2]
VERIFY = ROOT / 'tools/release/verify_apk.sh'
SDK = Path(os.environ['ANDROID_HOME'])


class VerifyApkTest(unittest.TestCase):
    def test_reject_unsigned_or_incompatible_apk(self):
        defaults = dict(package='com.ultracam.app', code='1', version='1.0.0', minimum='33', target='36')
        with tempfile.TemporaryDirectory() as tmp:
            manifest = Path(tmp) / 'AndroidManifest.xml'
            apk = Path(tmp) / 'test.apk'
            for changes, reason in [({}, 'DOES NOT VERIFY'), ({'package': 'other.app'}, 'package/version'),
                                    ({'version': '2.0.0'}, 'package/version'), ({'code': '2'}, 'package/version'),
                                    ({'minimum': '32'}, 'minSdk'), ({'target': '35'}, 'targetSdk')]:
                with self.subTest(changes=changes):
                    manifest.write_text(('''<manifest xmlns:android="http://schemas.android.com/apk/res/android"
                        package="{package}" android:versionCode="{code}" android:versionName="{version}">
                        <uses-sdk android:minSdkVersion="{minimum}" android:targetSdkVersion="{target}"/>
                        <application/></manifest>''').format(**(defaults | changes)))
                    subprocess.run([SDK / 'build-tools/36.0.0/aapt2', 'link', '-I', SDK / 'platforms/android-37.1/android.jar',
                                    '--manifest', manifest, '-o', apk], check=True)
                    result = subprocess.run([VERIFY, apk], capture_output=True, text=True)
                    self.assertNotEqual(result.returncode, 0)
                    self.assertIn(reason, result.stderr)


if __name__ == '__main__':
    unittest.main()
