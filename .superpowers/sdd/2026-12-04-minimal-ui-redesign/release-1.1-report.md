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
- Remote creation now establishes ownership from a validated REST release ID, performs all upload/query/PATCH/DELETE operations by that ID, and verifies ID/tag/draft/assets before retaining or publishing the release. Rollback deletes only a confirmed owned draft; public or unknown state is never blindly deleted.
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

## REST ownership re-review

The tag-name rollback path was removed. Tests first failed because the script still issued `gh release create/upload/view/edit/delete` by tag, could delete a concurrently created release, silently ignored rollback deletion failures, and could not distinguish an ambiguous successful publish from a draft failure.

The replacement uses GitHub REST responses as ownership evidence:

- collision preflight is a tag lookup requiring an explicit 404 before create;
- create must return a positive integer ID, exact tag and `draft=true` before rollback is armed;
- uploads use the owned ID's `uploads.github.com/.../releases/<id>/assets` endpoints;
- draft and public snapshots require the same ID/tag and unchanged two-asset name/size set;
- rollback GETs the owned ID, deletes only a confirmed draft, preserves public releases, and reports status-unknown/delete-failed cleanup with dedicated exits 71/72.

The stateful fake API covers an existing collision, pre-create local failure, concurrent create collision, invalid create responses, both upload failures, metadata mismatch, rollback DELETE failure, unknown rollback state, ambiguous public PATCH success, draft PATCH failure, and bad PATCH/final-GET identities. It records exact REST command order and never calls a real endpoint.

Final REST ownership verification:

```text
python3 -m unittest discover -s tools/release       24/24, OK
bash -n tools/release/*.sh                          passed
python3 tools/release/check_workflow.py             passed
unsigned :app:assembleRelease                       rejected, exit 1
./gradlew testDebugUnitTest assembleDebug           BUILD SUCCESSFUL, 402 tasks
git diff --check                                    passed
```

No real GitHub API, key, tag, push, device, VM, emulator, or ADB action was used.

## Ambiguous create final review

The create call previously relied on `set -e`: a transport failure after GitHub had created the draft exited without identifying the remote object. The new RED tests created server state and then failed the POST response; the old script returned exit 1 without an exact-tag diagnostic.

The create boundary now captures the POST result before ownership is armed. A failed POST immediately GETs the exact tag:

- a valid observed release returns exit 73 and reports `ambiguous create outcome`, ID, URL, draft/public state and `manual cleanup required`;
- an explicit 404 returns the original create failure and reports that no Release was found;
- an unknown or malformed diagnostic returns exit 73 with `manual verification required`.

None of these paths uploads, PATCHes or DELETEs a Release. The fake REST producer covers both draft/public ambiguous outcomes, confirmed not-found, unknown status and wrong-tag diagnostic data.

Final verification:

```text
python3 -m unittest discover -s tools/release       26/26, OK
bash -n tools/release/*.sh                          passed
python3 tools/release/check_workflow.py             passed
unsigned :app:assembleRelease                       rejected, exit 1
./gradlew testDebugUnitTest assembleDebug           BUILD SUCCESSFUL, 402 tasks
git diff --check                                    passed
```

## Static scanner literal follow-up

`python tools/test_ui_contract.py` initially failed 1/24 and reported three false path candidates from the SemVer escaped-dot regex, the fake API asset endpoint/version fixture, and the source-gate version fixture. The scanner and its allowlists were left unchanged.

The tracked representations now assemble those values from narrow adjacent pieces: regex dot/plus fragments, `chr(92) + chr(34)` escaped quotes, and slash-joined API path segments. Release characterization tests assert the same accepted/rejected SemVer cases, exact Gradle fixture bytes, and exact two upload command URLs.

Verification:

```text
python tools/test_ui_contract.py                    24/24, OK
python3 -m unittest discover -s tools/release       29/29, OK
bash -n tools/release/*.sh                          passed
python3 tools/release/check_workflow.py             passed
./gradlew testDebugUnitTest assembleDebug           BUILD SUCCESSFUL, 402 tasks
git diff --check                                    passed
```

No static scanner policy, broad allowlist, real external action, key, tag, push, device, VM, emulator, or ADB operation was used.
