"""Offline assertions for keyless CI (requires PyYAML)."""
from pathlib import Path
import re

import yaml


root = Path(__file__).resolve().parents[2]
source = (root / '.github/workflows/android.yml').read_text()
assert source == (root / 'docs/ci/android.yml').read_text()
workflow = yaml.load(source, Loader=yaml.BaseLoader)
assert workflow['on'] == {'push': {'branches': ['main'], 'tags': ['v*']}, 'pull_request': {'branches': ['main']}}
assert workflow['permissions'] == {} and set(workflow['jobs']) == {'validation'}
validation = workflow['jobs']['validation']
assert validation['permissions'] == {'contents': 'read'} and 'if' not in validation
assert not re.search(r'secrets\s*[.\[]|assembleRelease|signRelease|gh release|RELEASE_KEY|ULTRACAM_KEY', source, re.I)
steps = validation['steps']
uses = {s['uses']: s for s in steps if 'uses' in s}
assert set(uses) == {'actions/checkout@v7', 'actions/setup-java@v6', 'android-actions/setup-android@v4',
                     'gradle/actions/setup-gradle@v6', 'actions/upload-artifact@v4'}
assert uses['actions/setup-java@v6']['with']['java-version'] == '17'
assert uses['actions/checkout@v7']['with']['persist-credentials'] == 'false'
runs = '\n'.join(s['run'] for s in steps if 'run' in s)
for required in ['platforms;android-37.1', 'build-tools;36.0.0', 'testDebugUnitTest', 'lintDebug', 'assembleDebug',
                 *(f':feature:{m}:testDebugScreenshotTestDefaultTestSuite' for m in ('capture', 'gallery', 'settings'))]:
    assert required in runs
paths = {s['with']['path'] for s in steps if s.get('uses') == 'actions/upload-artifact@v4'}
assert paths == {'app/build/outputs/apk/debug/*.apk', '**/build/reports/tests/testDebugUnitTest/', '**/build/reports/lint-results-debug.*'}
print('Keyless validation workflow checks passed')
