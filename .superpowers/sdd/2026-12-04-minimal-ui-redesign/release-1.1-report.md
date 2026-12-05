# UltraCam v1.1.0 release preparation

## Changes

- Updated `app` to `versionName=1.1.0` / `versionCode=2`.
- Replaced hard-coded v1.0 release scripts with explicit version/code parameters and a single `create_release.sh` supporting `--draft` and `--publish`.
- Added source-tag, APK identity/signing, versioned asset, CI run/job, checksum and embedded-revision rejection tests using Android SDK-built APK fixtures.
- Added truthful v1.1.0 notes and synchronized release instructions. The existing `v1.0.0` tag and Draft were not changed.

## TDD evidence

- Initial `python3 -m unittest discover -s tools/release -v` failed on the absent generic release API and hard-coded v1.0 behavior.
- `test_prepare_assets` failed before parameterizing asset preparation.
- The adversarial checksum test proved a checksum file could name an unrelated file; exact fixed-name checksum comparison then closed that path.
- Final release suite: **13/13**.

## Verification

```text
python3 -m unittest discover -s tools/release       13/13, OK
python3 tools/release/check_workflow.py             passed
bash -n tools/release/*.sh                          passed
unsigned :app:assembleRelease                       rejected, exit 1
./gradlew testDebugUnitTest assembleDebug           BUILD SUCCESSFUL, 402 tasks
aapt dump badging app-debug.apk                     1.1.0/code 2, min 33, target 36, debuggable
git diff --check                                    passed
```

The Release rejection was run with all four `ULTRACAM_*` signing variables explicitly removed; no credential value was read or printed. No device, VM, emulator, ADB, tag, push, real GitHub API, or release action was used.

## Remaining external actions

The parent session owns v1.1.0 tag creation/push, successful exact-SHA CI run selection, local signed Release build, asset preparation, and authorized `--publish` invocation. Video, RAW/DNG and Ultra HDR/JPEG_R device matrices remain unexecuted and are excluded from the v1.1.0 verified claims.
