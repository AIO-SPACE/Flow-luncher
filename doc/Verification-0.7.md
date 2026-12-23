# Flow Rust 0.7 verification record

## Source checks performed in this development environment

- Inspected the uploaded `Flow-luncher-main.zip` source tree and `FlowRust-0.6.apk` reference package. The starting source identifies itself as 0.6.0.
- Removed the synchronous Rust/JNI rectangle query from `Home.Cells.onMeasure()` and added cached Java projection of Rust-owned item geometry.
- Added stable-ID workspace reconciliation for common add/move/remove/front/bulk mutations, with full-render fallback for overlay-active or unsupported cases.
- Moved widget resize pointer previews to local Java draft geometry; the save path still submits a single Rust `resize` operation.
- Added regression test source for 0.6 preference-prefix migration and new spring, performance, visual, haptic, gesture-sensitivity, overscroll and animation-intensity settings. These Rust tests are present but were not executed here.
- Ran source-level checks for gesture sensitivity scaling, drawer overscroll intensity and animation intensity wiring in Java.
- Added the atomic Rust batch transaction API and source tests for one-commit revision advancement, expected-revision rejection, nested-batch rejection and rollback. Cargo tests remain unexecuted because Rust tooling is unavailable.
- Wired `FlowPerformance` into `Home.onCreate()` and its listener cleanup into `onDestroy()`. Before this correction the class existed but was never instantiated, so adaptive/blur runtime policies were not active.
- Added API 24+ window `FrameMetrics` sampling, registered only while the Activity is visible and Adaptive mode is selected. A dedicated background HandlerThread copies the reused `FrameMetrics` record and posts scalar timings to the UI thread. Adaptive compares `TOTAL_DURATION` with `DEADLINE` on API 31+ and a refresh-rate target on API 26–30; first-draw frames are excluded. Dropped metric reports are retained as diagnostic count only.
- Moved PageMarker fade from `ValueAnimator` to the shared spring scheduler with velocity-preserving retargeting.
- Changed the shared scheduler to iterate a stable frame snapshot so completion callbacks that cancel or add other springs cannot invalidate the live active-list indexes.
- Migrated the accent and follow-accent pair to a single JNI batch transaction.
- Parsed all 25 Android and QA Java source files with a JDK compiler parser after the previous increments; no Java syntax diagnostics were reported. This is syntax parsing only, not Android type checking or bytecode compilation.
- Compiled the actual `FlowMotion.java` against a minimal local `Choreographer` stub and exercised settling at simulated 60 Hz, 90 Hz and 120 Hz, plus retarget, finish and cancel. This is a host-side scheduler logic check, not an Android view/device test.
- Passed `bash -n build.sh` and parsed all 55 Android/resource XML files.
- Static source inspection confirms `onMeasure()` no longer dispatches JNI and widget resize movement uses its local preview path; `resize` is sent on final save.

## Not run / not verified

The runtime does not contain `rustc`, `cargo`, Android SDK Build Tools, Android platform `android.jar`, Android NDK, `adb`, `apksigner` or `zipalign`; `ANDROID_HOME` and `ANDROID_NDK_HOME` are unset. Therefore `cargo test --locked`, Rust formatting/type checking, Android Java compilation, native ABI compilation, APK assembly, APK signing, `apksigner verify`, ZIP alignment verification, emulator interaction probes and physical-device testing could not be run.

No before/after cold/warm startup, frame rendering, dropped-frame, input-latency, CPU/GPU, RAM/GC, widget loading, battery or thermal benchmarks are available. The 60 Hz (16.67 ms), 90 Hz (11.11 ms) and 120 Hz (8.33 ms) budgets are engineering targets, not measured results. Adaptive now consumes Android `FrameMetrics` where available, but it has not been validated on an emulator or physical device and is not a substitute for Perfetto/JankStats profiling.

## Known functional limits

- `FlowMotion` covers page/dock settling, drawer surfaces, folders, Settings transitions, quick menus, touch feedback, Studio/Finder entry, widget-resize entry and PageMarker fade; a limited set of framework/platform-owned transitions remains outside it.
- Most JNI requests and responses still use JSON. Typed revision-checked deltas cover workspace moves and widget-resize commits; read-only state queries use shared `RwLock` access while mutations remain exclusive. Broader typed transport, compact responses, batch adoption and background Rust transactions remain future work.
- Workspace incremental reconciliation covers common operations only and falls back to a full render elsewhere.
- Blur is real where platform/device support permits, but has two distinct paths: same-Activity workspace `RenderEffect` and Android window blur-behind. On unsupported devices, the fallback is translucent/solid tint, not software blur.
- Theme color refresh now considers drawer-specific colors, but a full semantic theme audit across every dialog, widget catalog and third-party widget remains outstanding.
- App launch continues to use Android-supported launch APIs; privileged Quickstep/recents/system app-closing transitions are not implemented or claimed.

## Release status

**Development source only — not a verified APK release.** The supplied 0.6 APK was not modified. There is no `FlowRust-0.7.apk` from this session. Do not treat this source ZIP as a release candidate until Rust tests, Android compilation, signed APK verification, emulator regression and physical-device checks pass.


## Continued source verification

- Added Rust unit-test coverage for snapshot schema/revision advancement, rejected-operation stability and legacy state migration. These tests are authored but not executed here because `cargo`/`rustc` are not installed in the environment.
- Java source was checked for remaining direct property animator usage. PageMarker fade was moved to FME; `ValueAnimator.areAnimatorsEnabled()` remains only as a system reduced-animation preference check. Android compilation remains unavailable because Android SDK/Build Tools and `android.jar` are absent.
- No APK was generated, signed or device-tested in this increment.

## Latest checks

- Re-ran the JDK parser on all 25 Android and QA Java source files after the batch API, PageMarker and FrameMetrics changes; parsing completed without syntax errors. This is not Android type checking.
- Re-parsed all 55 Android/resource XML files and ran `bash -n` over the build and QA scripts.
- Static checks confirmed that PageMarker no longer directly uses `ValueAnimator`, `FlowPerformance` is constructed from `Home.onCreate()`, and the performance listeners are removed in `Home.onDestroy()`.
- The new Rust batch regression test has not been executed. `cargo`, `rustc`, Android SDK/NDK, `adb`, `apksigner` and `zipalign` remain unavailable.


## Latest workspace-diff increment

- Changed desktop/dock reconciliation to leave unchanged children attached while applying the committed Rust item list by stable ID. The previous clear/re-add path detached every live child on each incremental mutation.
- Added reorder, item rename and widget-style operations to the incremental path. Existing widget provider content is detached from a replaced wrapper before wrapper recreation; stale items are removed only after desktop and dock both reconcile, allowing cross-surface moves to reuse the same view.
- Extended the disposable-emulator interaction probe to rename a folder and assert an unrelated widget wrapper retains object identity. This probe has not been executed because Android SDK/Build Tools and an emulator are unavailable.
- Source-level syntax and resource checks are rerun below; this remains unverified Android runtime behavior until the probe runs on a disposable emulator and device.

- Refined Adaptive recovery so prior moderate/critical trim signals can clear after 90 healthy frame samples if current system-memory and thermal constraints permit. API 26–30 fallback slow-frame detection now uses a 1.15× budget threshold. This logic is source-reviewed but not verified on a device.

- Removed eager `Studio.warm()` from Activity startup. Widget-provider discovery is triggered by the widget catalog on first open; catalog invalidation no longer queues discovery while closed.
- `FlowPerformance` now refreshes the active display refresh-rate estimate on Activity configuration changes and resets the frame-health window.

- Moved page navigation, gesture action selection, night-mode evaluation and palette projection into pure Rust request handlers. The JNI entry dispatches these before taking the global engine mutex; Java supplies the current snapshot values. Added Rust integration test source for looping/clamped page targets, app-specific/generic gesture fallbacks, overnight theme scheduling and dynamic palette selection. Cargo tests remain unexecuted because Rust tooling is absent.


## Deferred app-catalog and uninstall increment

- Reworked Activity startup so the persisted workspace is rendered before launchable-app discovery. App discovery and Rust app-index update run on a dedicated HandlerThread; stale scans are generation-discarded and failed partial scans do not replace the current app catalog. First-install seed placement waits for a successful scan and only proceeds if the persistent state revision has not changed since the initial render.
- Moved LauncherApps callback registration/unregistration to `onStart()`/`onStop()`.
- Added Rust `prunePackage` transaction and tests covering desktop/dock item cleanup, folder membership, hidden/name/icon/usage metadata, groups and app-specific gesture cleanup; widget provider records are matched by provider component. AppWidgetHost IDs are released on package removal.
- Added a Rust source test that deferred first-install seed placement is idempotent. These Rust tests are authored but could not run because Rust/Cargo are absent.
- Re-ran Java syntax parsing for 25 Android/QA files, XML parsing for 55 Android/resource files, shell syntax checks for build/QA scripts, source-level cross-layer assertions for deferred startup, callback lifecycle, package pruning and JNI-free measurement, and the host-side FlowMotion scheduler test at simulated 60/90/120 Hz with retarget/finish/cancel.

## Final source-package verification for this increment

- Re-ran the Java syntax parser across all 25 files under `android/java` and `qa`; no syntax diagnostics were reported.
- Parsed all 55 XML resource/manifest files successfully.
- Ran `bash -n build.sh qa/build-probe.sh qa/build-interactions.sh`; all shell scripts passed syntax checking.
- Recompiled `FlowMotion.java` against the local minimal Android view/Choreographer test stubs and ran the host scheduler test. Settling, retarget, finish and cancel passed at simulated 60 Hz, 90 Hz and 120 Hz.
- Ran cross-layer source assertions for JNI-free `onMeasure`, render-before-app-scan startup ordering, background app-catalog discovery, callback lifecycle registration, package-prune dispatch/implementation, widget host ID release, FrameMetrics sampling, atomic batch dispatch and revision checks. All assertions passed.
- The new package-removal and deferred-seed Rust test cases are present in `tests/refinements.rs`, but they have not been compiled or run. No Rust correctness claim is made from source assertions alone.
- Reconfirmed that the original source archive and 0.6 APK were not modified. Their baseline SHA-256 values are recorded in `Rollback-0.7.md`.

**Final status:** source package integrity and available static/host checks passed. Rust compilation/tests, Android compilation, APK assembly/signing/verification, emulator/device regression and performance measurements remain release gates. This package is still a development snapshot, not a release candidate.


## Typed-delta and shared-read source increment

- Added an immutable read-request allowlist behind a shared `RwLock` read guard for snapshot, query, find, drawer, drawer layout, preview, snap, rectangles, adjust and backup. Unknown/mutating operations drop the read guard and continue under the write lock.
- Added primitive-argument JNI delta dispatch for workspace moves and widget resize commits. Both include the caller's state revision and route into the existing validated Rust mutation operations.
- Rewired desktop/dock drag-drop moves and widget-resize save to the typed delta entry point.
- Added Rust regression-test source for concurrent-read trait bounds, read-only revision stability, move/resize delta validation and stale revision rejection. Cargo tests are still unexecuted.
- Applied shared semantic scrim and foreground contrast tokens to Finder/folder backdrops, widget-resize controls and quick-menu interaction states.

**Environment check for this increment:** `cargo` and `rustc` are not installed, and Android SDK/NDK tools remain unavailable. The source changes therefore have not received Rust type checking, Android Java type compilation, APK packaging or runtime validation.

## Follow-up bug-hunt pass

- Expanded Java diagnostics beyond parsing and found missing `Home` declarations for `catalogThread`, `catalogHandler` and `catalogRequest`; added them. The worker generation is now volatile, and a lock serializes catalog publish against scan start/cancellation to prevent stale app catalogs from winning a race.
- Changed widget provider removal cleanup to enumerate the AppWidgetHost's full allocated-ID set, covering offscreen widgets that are not represented in the current `views` map.
- Re-ran the JDK parser/diagnostic pass. Android symbols remain unresolved because no `android.jar` is installed, so this is not a successful Android type compile. The previously missing catalog fields no longer appear as unresolved symbols.
