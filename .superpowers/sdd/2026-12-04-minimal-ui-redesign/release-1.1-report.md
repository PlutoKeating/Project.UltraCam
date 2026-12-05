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

## Review follow-up

- The source gate now parses exactly one `versionName` and `versionCode` from the tagged `app/build.gradle.kts`; missing, duplicate, wrong semantic version, and wrong positive code are rejected without a duplicate version constant.
- Remote creation now preflights absence, creates an empty non-latest draft, uploads exactly two assets in order, verifies their names and byte sizes from release metadata, and only then publishes when requested. Any failure from create onward triggers best-effort Release deletion without tag deletion.
- APK verification now has an explicit multiple-signer-lines rejection test.

TDD RED evidence: the new source tests accepted wrong `1.2.0` / code `999` and missing/duplicate declarations; transactional tests showed direct create without collision preflight, upload verification, or rollback; an unconfirmed network failure also proceeded to write. The implementation closed each path. Final verification counts are recorded after the follow-up gate below.

Follow-up verification:

```text
python3 -m unittest discover -s tools/release       20/20, OK
bash -n tools/release/*.sh                          passed
python3 tools/release/check_workflow.py             passed
unsigned :app:assembleRelease                       rejected, exit 1
./gradlew testDebugUnitTest assembleDebug           BUILD SUCCESSFUL, 402 tasks
git diff --check                                    passed
```

The fake GitHub boundary logs every command and asserts write ordering; create, either upload, metadata verification, and publish-edit failures exercise rollback without calling a real GitHub endpoint.
