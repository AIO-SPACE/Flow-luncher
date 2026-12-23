# Flow Rust 0.7 remaining work and release gate

This is a development source snapshot. The items below are deliberately separated from the parts already present in source; a feature is not considered release-complete until the Rust/Android build and runtime checks run.

## Phase 1 — performance foundation

**Implemented in source:** JNI has been removed from Android cell measurement; layout rectangles are cached in the Android view layer; common workspace mutations reconcile by stable item ID without detaching unchanged views; widget resize previews are local; move and resize commits use compact, revision-checked typed JNI arguments; atomic state batches and versioned revisions exist; request-only projections avoid Engine access; read-only state queries use a shared `RwLock` read path; installed-app discovery is deferred to a background HandlerThread; widget-provider catalog discovery is lazy. Uninstalled-package references and associated widget IDs are pruned.

**Still required:** extend typed/delta JNI encoding to more operations and compact responses, reduce JSON allocation on remaining repeated requests, widen batch adoption, move suitable expensive Rust operations off the UI thread, profile lock contention, and run measurement/layout/Recycler regression on real devices. Mutations remain exclusively locked and transaction-ordered. Incremental workspace reconciliation still falls back to a full render for unsupported operations and active overlays.

## Phase 2 — Flow Motion Engine

**Implemented in source:** shared Choreographer-driven spring scheduler, frame-rate-independent substeps, retargeting/cancellation/finish, velocity-aware page settling and shared View-property transitions across several launcher surfaces.

**Still required:** audit every remaining framework/platform transition, consistent interruption and reversal behavior across all external widget and app launch transitions, accessibility/reduced-motion verification, and tests on 60/90/120 Hz physical devices. Android system app-close and privileged Quickstep/recents behavior remains outside Flow's supported scope.

## Phase 3 — interaction overhaul

**Implemented in source:** stable-ID desktop/dock reconciliation, existing recycled drawer, dynamic folder layout and membership logic, local widget resize preview with final Rust validation, native widget host, package install/removal refresh, app shortcuts and context menus inherited from 0.6.

**Still required:** complete folder and drawer gesture migration/QA, rapid app switching and interrupted launch/return testing, widget host/configuration/rotation/resize lifecycle testing, resizer neighbor movement where appropriate, drag/drop collision regression and OEM-specific Android behavior.

## Phase 4 — visual architecture

**Implemented in source:** centralized FlowEffects owner policy; solid/transparent/blur surface modes; supported Android 12+ in-window RenderEffect and blur-behind paths with tint/alpha fallback; shared palette projection and drawer refresh; haptic levels and motion/effect controls. Finder and folder scrims now use a shared theme-derived token; drawer search/fast-scroll, widget-resize controls and quick-menu interaction states use semantic contrast-aware tokens.

**Still required:** finish the semantic token audit for all dialogs, widget catalog cards, folders, menus and overlays; verify theme transitions and system wallpaper-derived colors on multiple OEM implementations; verify real blur/fallback rendering and haptic accessibility behavior. Third-party widget contents cannot be themed internally by the launcher.

## Phase 5 — adaptive optimization

**Implemented in source:** Efficiency, Balanced, Fluid, Visual, Adaptive and Custom profiles; low-RAM, trim, thermal and window FrameMetrics inputs; optional blur reduction under adaptive pressure; recovery after sustained healthy frames.

**Still required:** Perfetto/JankStats traces, CPU/GPU/RAM/GC/energy/battery/thermal measurements, startup and widget timing measurements, per-device tuning and proof that optional effects do not affect touch/input latency. No benchmark numbers are claimed in this snapshot.

## Phase 6 — quality assurance and release

Required before release:

1. Install Rust 1.89, Cargo targets for `aarch64-linux-android` and `x86_64-linux-android`, Android SDK platform 35, Build Tools 35.0.0 and NDK 27.2.12479018.
2. Run `cargo fmt --check` and `cargo test --locked`.
3. Run `bash build.sh` and compile both native ABIs plus Android resources/Java.
4. Verify APK signature and alignment with `apksigner verify` and `zipalign -c -P 16 4`.
5. Run `qa/build-probe.sh` and `qa/build-interactions.sh` on disposable API 26+ emulators.
6. Test install/upgrade/backup/restore, launcher role, app install/removal, widget bind/rebind/remove, orientation, rotation, blur fallbacks, reduced motion, process death and lifecycle transitions on representative physical devices.
7. Capture before/after startup, frame-time, scroll, widget, memory, CPU/GPU and battery traces. Publish only measured results, including test device/build details.
8. Produce the signed `FlowRust-0.7.apk`, source ZIP, final changelog, architecture/build/test docs, limitations and rollback guide.

## Current verification boundary

The available environment has a JDK and shell, but no `rustc`, `cargo`, Android SDK/Build Tools, Android platform jar, NDK, adb, apksigner or zipalign. Java syntax parsing, XML parsing, shell syntax and a host-side spring scheduler test pass. Rust integration tests are authored but not run. Android type compilation, native compilation, APK assembly/signing, emulator/physical-device checks and performance benchmarks remain unverified. Do not label this source snapshot a release candidate or claim a verified APK.
