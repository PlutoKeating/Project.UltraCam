# Capture errorless presentation report

## Behavior

- Normal sequential, degraded, HDR fallback, and `CaptureHint` states render as ordinary capture modes without a status rail.
- Every typed `CaptureError` renders the same amber **Action needed** signal and one **Try again** action. The action retains the existing typed retry handler and disables while busy.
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
