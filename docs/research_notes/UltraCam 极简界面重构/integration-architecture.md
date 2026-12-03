# Quetzalcoatl → UltraCam integration architecture

## What integration seam keeps web CSS authoritative while Android uses native Compose tokens/components?

### Takeaway

Use a **pinned, immutable Quetzalcoatl snapshot plus a small allowlisted generator**. The generator should read the vendored CSS custom properties, apply explicit Android conversions/overrides, and emit native Kotlin foundations into `core/ui`; hand-authored Compose theme policy and components should sit above that generated file. This keeps shipped builds repository-local, preserves web CSS as the value authority, and does not force CSS classes or web-only optics into Android.

### Cited Findings

- The DTCG 2025.10 format exists specifically to move platform-agnostic design decisions through translation tools into platform-specific code; it defines JSON tokens, explicit types, aliases, descriptions, and extension metadata. It is stable but is a W3C Community Group report, not a W3C Recommendation. — [DTCG Format Module 2025.10](https://www.w3.org/community/reports/design-tokens/CG-FINAL-format-20251028/)
- Compose officially supports extending `MaterialTheme`, replacing individual Material subsystems, or implementing a custom design system. When Material components remain in use, Android recommends wrapping/configuring only the components whose values or behavior must differ. — [Android: Custom design systems in Compose](https://developer.android.com/develop/ui/compose/designsystems/custom)
- Style Dictionary demonstrates the general translation model—one token source producing CSS, Android and Compose outputs—and includes a Compose Kotlin format. Its own Compose issue argues that developers should consume tokens through native Kotlin APIs rather than Android resource indirection. — [Style Dictionary](https://github.com/style-dictionary/style-dictionary); [Compose support discussion](https://github.com/style-dictionary/style-dictionary/issues/478)
- UltraCam already has the correct native boundary: `core/ui` owns `Qz`, `UltraCamTheme`, typography and reusable Compose components; all feature modules depend inward on `core/ui`. — [UltraCam architecture](../../../docs/ARCHITECTURE.md#3-分层与模块); [core/ui API](../../../docs/API.md#coreui)
- UltraCam’s current snapshot policy says the copied Quetzalcoatl subtree is immutable and Android adaptations belong outside it. The snapshot records source repository, subtree, exact commit and capture date. — [SNAPSHOT.md](../../../design/quetzalcoatl/SNAPSHOT.md)
- The current mapping is demonstrably an Android adaptation, not a byte-for-byte translation: snapshot CSS defines `--qz-ink-quiet: #666666`, while Compose defines `Qz.InkQuiet = #7B7B7B`; the Android documentation says the latter carries 4.5:1 body contrast. — [CSS source](../../../design/quetzalcoatl/tokens/colors.css); [Compose tokens](../../../core/ui/src/main/java/com/ultracam/app/ui/theme/Tokens.kt); [Android mapping](../../../docs/DESIGN.md#31-颜色)
- The updated local Quetzalcoatl work introduces an explicit `morning` theme and optional `dusk` optics, while UltraCam’s product policy remains a fixed black camera UI. The Android seam must therefore select and adapt source tokens rather than mirror every web mode. The latest committed upstream baseline is `9ddac9a…`; the redesign inspected on top of it is not yet committed. — [Committed upstream baseline](https://github.com/PlutoKeating/PlutoKeating/commit/9ddac9a2ff4140a1cf84d2e6ecf01754c6aac455); [UltraCam fixed-dark theme](../../../core/ui/src/main/java/com/ultracam/app/ui/theme/Theme.kt)

### Inferences

- Recommended flow: `pinned upstream subtree → vendored CSS snapshot → allowlisted CSS-variable reader → GeneratedQzFoundations.kt → hand-authored UltraCamTheme/components`. CSS owns raw values; a small checked-in map owns platform decisions such as `rem → dp`, font fallback, omitted web optics and the `InkQuiet` contrast override. The separation follows DTCG’s translation-tool model while preserving UltraCam’s existing `core/ui` boundary. — [DTCG translation model](https://www.w3.org/community/reports/design-tokens/CG-FINAL-format-20251028/#translation-tool); [UltraCam core/ui boundary](../../../docs/API.md#coreui)
- Do not parse arbitrary CSS or generate components from `.qz-*` classes. Read only named custom properties required by Android, fail on unknown syntax, and keep native behavior/semantics hand-authored. Web constructs such as `clamp()`, viewport horizons, hover, backdrop blur and CSS breakpoints have no faithful one-to-one Compose meaning. — [Quetzalcoatl snapshot contents](../../../design/quetzalcoatl/README.md#视觉基础); [Compose custom-system guidance](https://developer.android.com/develop/ui/compose/designsystems/custom)
- Do not add Style Dictionary today. It would add Node/npm and formatter configuration to a Gradle/Kotlin repository, while the current authority is CSS rather than DTCG JSON. A short Python standard-library generator matches UltraCam’s existing `tools/` practice and solves the actual narrow mapping. Adopt DTCG JSON upstream later if Quetzalcoatl gains multiple non-web consumers. — [Style Dictionary installation and extensibility](https://github.com/style-dictionary/style-dictionary#installation); [UltraCam repository layout](../../../README.md#架构全景)

### Gaps

- The updated Quetzalcoatl working tree has uncommitted files and edits, so it cannot yet supply a reproducible source commit. Snapshot refresh and generation must wait for an upstream commit or signed release; never import the dirty working tree and label it with the previous commit.
- No upstream DTCG `.tokens.json` exists in the inspected source. If one is introduced later, it should replace CSS parsing as generator input only after CI proves that generated web CSS remains equivalent.

## How should source version/provenance and generated/manual files be recorded?

### Takeaway

Record provenance at the snapshot, mapping and generated-output levels. Every generated Kotlin file should be reproducible from repository-local inputs and should identify the exact snapshot commit and mapping hash; every manual platform override should state its Android rationale and be test-covered.

### Cited Findings

- DTCG reserves `$description`, `$deprecated` and vendor-specific `$extensions`; tools must preserve extension data they do not understand. These fields can carry usage intent and provenance when/if the source moves to DTCG JSON. — [DTCG token properties](https://www.w3.org/community/reports/design-tokens/CG-FINAL-format-20251028/#additional-properties)
- Style Dictionary supports generated-file headers and source comments, and its pipeline separates source token files, transforms and platform outputs. — [Style Dictionary configuration](https://github.com/style-dictionary/style-dictionary#configjson)
- UltraCam’s existing `SNAPSHOT.md` already records upstream URL/path, exact commit, commit timestamp, snapshot timestamp, scope and licenses, but it has no machine-verifiable subtree manifest or generator identity. — [SNAPSHOT.md](../../../design/quetzalcoatl/SNAPSHOT.md)
- A practitioner postmortem found 93 missing theme tokens while a reference-resolution validator stayed green; the repair used byte-equivalence checking and a registry naming each mirrored file and its enforcement mechanism. — [Sugartown theme-drift postmortem](https://sugartown.io/nodes/unsupervised-design-system-theme-drift)

### Inferences

- Extend `SNAPSHOT.md` with: upstream repository URL, subtree path, exact commit/tag, commit time, import time, import command, snapshot format version, and a sorted SHA-256 manifest for all copied files. Do not put local absolute paths in it. — [Current snapshot record](../../../design/quetzalcoatl/SNAPSHOT.md); [project boundary rule](../../../AGENTS.md#2-核心职责)
- Keep a versioned `android-map` beside the snapshot or generator. Each entry should contain source variable, output symbol/type, conversion rule and optional Android override rationale. Example: `inkQuiet` maps from `--qz-ink-quiet` but overrides the resolved value to satisfy UltraCam’s body-text contrast contract. — [Current contrast contract](../../../core/ui/src/test/java/com/ultracam/app/ui/theme/ContrastTokenTest.kt)
- Generated Kotlin should begin with a deterministic header such as `Generated; do not edit`, snapshot commit, snapshot-manifest hash, mapping hash and generator path/version. No timestamps should enter generated content because they create meaningless diffs. — [Style Dictionary generated-file model](https://github.com/style-dictionary/style-dictionary#configjson)
- Keep generated foundations and manual code visibly separate: e.g. `theme/generated/GeneratedQzFoundations.kt` for values; `Theme.kt`, `Type.kt` and `components/*` for semantic Material mapping and native behavior. CI should regenerate to a temporary file and byte-compare. — [Compose custom-system guidance](https://developer.android.com/develop/ui/compose/designsystems/custom); [drift postmortem](https://sugartown.io/nodes/unsupervised-design-system-theme-drift)
- Font binaries are copied artifacts too: record original filename, license and SHA-256, then verify `core/ui/src/main/res/font` against the snapshot. UltraCam already distributes OFL license files in the snapshot and native font resources separately. — [Snapshot font provenance](../../../design/quetzalcoatl/SNAPSHOT.md); [Compose typography](../../../core/ui/src/main/java/com/ultracam/app/ui/theme/Type.kt)

### Gaps

- The upstream redesign has no committed version identifier yet, so no correct new provenance record can be written.
- The source does not currently expose a formal compatibility policy or release tags; commit pinning is therefore more reliable than a human version string.

## How can design tokens and reusable primitives remain deep modules rather than a generic wrapper layer?

### Takeaway

Keep generated values internal to `core/ui`; expose semantic theme roles and a small set of behavior-rich camera primitives. A reusable component earns its API by owning visual policy, interaction semantics, touch targets and state behavior together—not by renaming a Material composable.

### Cited Findings

- Android’s guidance says simple additions may extend `MaterialTheme`; replacement systems need explicit theme classes/CompositionLocals; Material components should be wrapped only when custom values or behavior must be supplied. It also warns that unconfigured Material defaults can leak unwanted color/type/shape/indication behavior. — [Android: Custom design systems in Compose](https://developer.android.com/develop/ui/compose/designsystems/custom)
- Halodoc describes three useful layers: global primitives, semantic aliases that communicate intent, and component-specific tokens tied to a component’s complete styling. — [Halodoc Android token architecture](https://blogs.halodoc.io/simplifying-android-apps-design-with-design-tokens/)
- UltraCam’s shared components already encode meaningful contracts: 48dp minimum touch targets, roles, labels, selection/toggle semantics and camera-specific visuals such as shutter, status LED, hairline slider and style strip. — [Atoms.kt](../../../core/ui/src/main/java/com/ultracam/app/ui/components/Atoms.kt); [Controls.kt](../../../core/ui/src/main/java/com/ultracam/app/ui/components/Controls.kt); [accessibility API contract](../../../docs/API.md#coreui)
- Features currently import `Qz` directly for colors, spacing and dimensions, so the public surface exposes both low-level foundations and reusable components. — [CaptureScreen](../../../feature/capture/src/main/java/com/ultracam/app/feature/capture/CaptureScreen.kt); [SettingsScreen](../../../feature/settings/src/main/java/com/ultracam/app/feature/settings/SettingsScreen.kt)

### Inferences

- Use three layers inside `core/ui`: **generated foundations** (raw palette/scales, internal), **UltraCam semantic theme** (`contentPrimary`, `statusAutomatic`, `statusNeedsHuman`, `structuralHairline`, typography/shape/motion roles), and **native primitives/components** (`StatusSignal`, `CameraShutter`, `ModeSelector`, `StyleStrip`, `ScreenHeader`). This gives features intent-bearing APIs while preserving the ability to implement with Material 3. — [Halodoc layering](https://blogs.halodoc.io/simplifying-android-apps-design-with-design-tokens/); [Compose theming options](https://developer.android.com/develop/ui/compose/designsystems/custom)
- Avoid a universal `QzButton`, `QzRow`, `QzBox`, or a generated mirror of every `.qz-*` class. Such wrappers merely forward parameters and make both humans and agents inspect two APIs. Wrap only when the module can enforce a Quetzalcoatl invariant or accessibility behavior. — [Compose wrapper guidance](https://developer.android.com/develop/ui/compose/designsystems/custom)
- Keep page composition in feature modules. `core/ui` should not know camera state machines or gallery domain models except narrowly reusable UI-facing models already declared in its API. This preserves the repository’s `feature/* → core/*` dependency direction. — [UltraCam architecture](../../../docs/ARCHITECTURE.md#3-分层与模块)
- For agent navigability, place the semantic role names and component APIs in one short `core/ui` README/API section, generated-file headers should point to the map/source, and feature code should prefer semantic roles/components over raw foundations. — [DTCG descriptions as tool-visible intent](https://www.w3.org/community/reports/design-tokens/CG-FINAL-format-20251028/#description); [UltraCam API map](../../../docs/API.md#coreui)

### Gaps

- A complete migration inventory is still needed to distinguish legitimate one-off camera geometry from visual constants that should become semantic roles. A blanket ban on every raw `dp`/`sp` would generate false positives.
- The exact public/internal Kotlin visibility boundary may require small package moves because existing features directly consume `Qz`.

## What automated consistency and screenshot/accessibility tests are worth adding?

### Takeaway

Add deterministic source/generation checks first, then preserve the existing contrast, screenshot and accessibility suites. Expand visual coverage only to the shared primitive specimen and the capabilities screen; add a narrow raw-color drift guard. Avoid a large new test framework.

### Cited Findings

- Android’s Compose screenshot tool compares rendered previews to approved references, produces an HTML diff report, and supports dimensions, locale and `fontScale` through preview parameters. — [Compose Preview Screenshot Testing](https://developer.android.com/studio/preview/compose-screenshot-testing)
- Compose accessibility checks can automatically detect missing labels, low contrast, small touch targets and traversal issues; Android recommends combining them with semantics assertions and manual assistive-technology testing. — [Compose accessibility checks](https://developer.android.com/develop/ui/compose/accessibility/testing); [Android accessibility testing](https://developer.android.com/guide/topics/ui/accessibility/testing)
- UltraCam already runs host-side screenshot suites in CI for capture, gallery and settings. Each suite covers six combinations across 320/360/412dp, Chinese/English and font scales 1.0/1.3. — [CI workflow](../../../.github/workflows/android.yml); [capture previews](../../../feature/capture/src/screenshotTest/kotlin/com/ultracam/app/feature/capture/CaptureScreenPreviewTest.kt); [gallery previews](../../../feature/gallery/src/screenshotTest/kotlin/com/ultracam/app/feature/gallery/GalleryScreenPreviewTest.kt); [settings previews](../../../feature/settings/src/screenshotTest/kotlin/com/ultracam/app/feature/settings/SettingsScreenPreviewTest.kt)
- UltraCam already computes WCAG contrast from actual `Qz` values and tests shared components for labels, roles, selection state, 48dp targets, traversal order and `tryPerformAccessibilityChecks()`. — [ContrastTokenTest](../../../core/ui/src/test/java/com/ultracam/app/ui/theme/ContrastTokenTest.kt); [AccessibilitySemanticsTest](../../../app/src/androidTest/java/com/ultracam/app/AccessibilitySemanticsTest.kt)
- A practitioner postmortem shows that “all references resolve” is insufficient when mirrored theme files can silently omit overrides; equality/coverage checks must test the intended invariant. — [Sugartown theme-drift postmortem](https://sugartown.io/nodes/unsupervised-design-system-theme-drift)

### Inferences

- Add `generate_qz_compose.py --check` to unit-test/CI validation. It should verify snapshot hashes, every mapped CSS variable exists exactly once, every mapping is consumed, conversion syntax is supported, generated Kotlin is byte-identical, and font hashes/licenses match. These checks directly prevent source/generated drift. — [DTCG invalid-reference/error requirements](https://www.w3.org/community/reports/design-tokens/CG-FINAL-format-20251028/#error-conditions-0); [drift postmortem](https://sugartown.io/nodes/unsupervised-design-system-theme-drift)
- Keep `ContrastTokenTest`, but point it at semantic text/surface pairs rather than every primitive. Add assertions for Material `ColorScheme` role mapping and explicit Android overrides, including `InkQuiet`. — [Current contrast test](../../../core/ui/src/test/java/com/ultracam/app/ui/theme/ContrastTokenTest.kt); [current Material mapping](../../../core/ui/src/main/java/com/ultracam/app/ui/theme/Theme.kt)
- Add one `core/ui` token/component specimen screenshot that renders semantic colors, typography, radii, hairlines and all stateful primitives. It provides a concentrated review artifact for token upgrades; keep the existing feature screenshots as end-to-end visual contracts. — [Compose screenshot capabilities](https://developer.android.com/studio/preview/compose-screenshot-testing)
- Add screenshot coverage for `feature:capabilities`, currently the only feature UI absent from screenshot CI. Do not multiply every state by every width; choose representative high-risk states: concurrent verified, degraded/amber and large-font narrow width. — [feature list](../../../docs/ARCHITECTURE.md#3-分层与模块); [current CI screenshot scope](../../../.github/workflows/android.yml)
- Keep the existing semantics suite and ensure it runs in an emulator CI job when infrastructure permits; add screen-level checks only for newly introduced primitives or changed semantics. Token generation itself needs no device. — [Compose accessibility checks](https://developer.android.com/develop/ui/compose/accessibility/testing); [existing semantics suite](../../../app/src/androidTest/java/com/ultracam/app/AccessibilitySemanticsTest.kt)
- Add a ratcheted static check that rejects new raw color literals in `feature/*` Compose UI and new direct imports of generated foundations. Do not prohibit all raw dimensions; camera preview geometry and minimum-touch dimensions have legitimate platform-specific constants. — [current shared component policy](../../../docs/API.md#coreui)

### Gaps

- The current main CI workflow does not run connected Android tests, so accessibility automation is present in source but not enforced by that workflow.
- Screenshot thresholds and baseline-update approval policy were not evaluated; the existing tooling should remain unless actual flaky diffs are observed.

## Which approach is smallest and safest for this repository today?

### Takeaway

Choose a **refreshed vendored snapshot + narrow generated Compose foundations + hand-authored native semantics/components**. It is smaller than creating/publishing a package, safer than continuing manual value copies, and preserves full review context. Do not import the redesign until upstream commits it.

### Cited Findings

| Approach | UX consistency | Developer/agent ergonomics | Reviewability/testability | Maintenance cost | Repository fit |
|---|---|---|---|---|---|
| Refreshed vendored snapshot only | Medium: authoritative reference is local, but Kotlin values can still drift | High discoverability; no build dependency | Full upstream diff is visible; no automatic Kotlin consistency | Low import cost, recurring manual comparison | Better than external paths, insufficient alone; current `#666666`/`#7B7B7B` split demonstrates the gap. [Snapshot](../../../design/quetzalcoatl/SNAPSHOT.md) [Compose mapping](../../../core/ui/src/main/java/com/ultracam/app/ui/theme/Tokens.kt) |
| Generated Compose tokens from vendored CSS | High for mapped foundations; native code remains idiomatic | High after one documented command; generated API is easy to inspect | Excellent with deterministic regeneration, map coverage and screenshots | Small one-time generator/map, low recurring upgrade cost | Best seam if generation is allowlisted and dependency-free. [DTCG translation model](https://www.w3.org/community/reports/design-tokens/CG-FINAL-format-20251028/#translation-tool) [Compose format precedent](https://github.com/style-dictionary/style-dictionary/issues/478) |
| Standalone versioned Maven/package artifact | Potentially high across many Android apps | Great for consumers, worse source navigability during review | Upgrade diff is opaque unless source/javadocs/changelog are reviewed separately | Highest: publishing, SemVer, compatibility, credentials and two-repository coordination | Premature for one Android consumer; UltraCam already has `core/ui`. [UltraCam module boundary](../../../docs/ARCHITECTURE.md#3-分层与模块) |
| Narrow manual mapping | Good while changes are rare and reviewers catch every delta | Smallest immediate code change | Easy diff, weak automatic provenance; duplicated values require bespoke equality tests | Lowest setup, highest repeated drift risk | Useful only as the explicit platform map above generated foundations, not as a second value source. [Theme-drift postmortem](https://sugartown.io/nodes/unsupervised-design-system-theme-drift) |

### Inferences

- Implement in two reviewable steps after upstream commit: (1) replace the vendored subtree and update provenance/manifest; (2) add the small map/generator, regenerate foundations, then adapt `Theme.kt`, typography and affected primitives. This keeps source import review separate from Android policy changes. — [current snapshot contract](../../../design/quetzalcoatl/SNAPSHOT.md); [current theme boundary](../../../core/ui/src/main/java/com/ultracam/app/ui/theme/Theme.kt)
- Keep `core/ui` as the Android package. A standalone package becomes justified only when at least a second independent Android repository needs the same native API and the owner is ready to maintain release compatibility. Until then, package publication creates more drift surfaces than it removes. — [UltraCam dependency graph](../../../docs/ARCHITECTURE.md#3-分层与模块)
- Do not adopt upstream `morning` automatically. UltraCam can remain fixed dark as an explicit product-semantic selection while still consuming shared dark foundations. This is a reviewed adaptation, not drift. — [UltraCam design policy](../../../docs/DESIGN.md#十一条硬规则摘要); [fixed-dark Compose theme](../../../core/ui/src/main/java/com/ultracam/app/ui/theme/Theme.kt)
- Net new tooling should be one standard-library script, one mapping file, deterministic generated Kotlin and CI checks; no runtime dependency and no Node dependency. — [Style Dictionary dependency requirements](https://github.com/style-dictionary/style-dictionary#installation); [UltraCam tool convention](../../../AGENTS.md#命令)

### Gaps

- Final token diffs and exact Android overrides cannot be enumerated until the upstream redesign is committed and snapshotted.
- If Quetzalcoatl’s owner plans multiple Android consumers soon, the package decision should be revisited with an explicit compatibility and release policy; current repository evidence shows only UltraCam.
