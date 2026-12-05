# Capture errorless presentation report

## Behavior

- Normal sequential, degraded, HDR fallback, and `CaptureHint` states render as ordinary capture modes without a status rail.
- Every typed `CaptureError` renders the same 48dp hairline rail with one amber status dot and one **Try again** action. The action retains the existing typed retry handler and disables while busy.
- Sequential flip/continue, recording phase/timer/silent states, and success feedback remain visible.
- Partial photo success now presents only **Saved**; role, capability, and failure details stay out of visible text and semantics.

## RED

Command:

```sh
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew :feature:capture:testDebugUnitTest --tests com.ultracam.app.feature.capture.CaptureAccessibilityPresentationTest
```

Expected failure: `captureStatusPresentation` was unresolved in the new host presentation tests. The first attempt used the machine's incomplete JDK 25 installation; rerunning with the repository-required JDK 17 reached the expected test compile failure.

## GREEN

Passed:

```sh
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew :feature:capture:testDebugUnitTest --tests com.ultracam.app.feature.capture.CaptureAccessibilityPresentationTest
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew :feature:capture:updateDebugScreenshotTestDefaultTestSuite
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew :feature:capture:testDebugScreenshotTestDefaultTestSuite
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew :feature:capture:testDebugUnitTest :feature:capture:compileDebugAndroidTestKotlin :feature:capture:lintDebug :app:assembleDebug testDebugUnitTest
```

Android test sources compiled. Connected/device/VM/ADB tests were not run, as required by the task.

## Image inspection

- `3 normal sequential_56d28261_0.png`: checked at 320dp / 1.3 font scale; no status rail, capability note, or fallback copy is visible.
- `3 error action_c76cb8a7_0.png`: checked at 320dp / 1.3 font scale; one compact amber signal and one retry action are visible, with no diagnostic or dismiss action.
- Sequential flip screenshot still shows the flip panel and continue action.
- Partial-success screenshot shows only the ice **已保存** feedback.

Impeccable detector:

```sh
/home/pluto/.config/opencode/skills/impeccable/scripts/impeccable detect --json feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt feature/capture/src/screenshotTest/kotlin/com/ultracam/app/feature/capture/CaptureScreenPreviewTest.kt core/ui/src/main/res/values/strings.xml core/ui/src/main/res/values-en/strings.xml
```

Result: `[]`.

## Commit

One commit: `fix(capture): hide technical capture diagnostics`.

## Follow-up: compact retry rail

### RED

The host presentation test was changed first to require `showErrorRail`; the focused unit command failed with the expected unresolved-property errors while production still exposed `showErrorSignal`.

### GREEN

The error presentation now uses a fixed 48dp single-line rail. Its 6dp amber LED is decorative; the only readable/action semantics are **Try again**. There is no title, message, dismiss action, or vertical status padding. All `CaptureErrorKind` values share the same projection and busy state disables retry.

Passed:

```sh
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew :feature:capture:testDebugUnitTest --tests com.ultracam.app.feature.capture.CaptureAccessibilityPresentationTest
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew :feature:capture:updateDebugScreenshotTestDefaultTestSuite
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew :feature:capture:compileDebugAndroidTestKotlin
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew :feature:capture:testDebugUnitTest :feature:capture:testDebugScreenshotTestDefaultTestSuite :feature:capture:compileDebugAndroidTestKotlin :feature:capture:lintDebug :app:assembleDebug testDebugUnitTest
```

### Image inspection

- Updated `3 error action_c76cb8a7_0.png` at 320×640 / 1.3 font scale: rail stays one line and 48dp high; only the amber dot and **Try again** are visible.
- Preview remains the dominant surface; style strip, photo/video mode, shutter, gallery, and Tools all remain visible and clear of the rail.
- `3 normal sequential_56d28261_0.png` remains rail-free.

Impeccable detector returned `[]` for the updated Capture screen, tests, preview source, and capture strings.

Follow-up commit: `fix(capture): compact the error retry rail`.
