# Flow Rust 0.7 development changelog

## Implemented in the current source increment

### Performance and rendering foundation

- Removed the synchronous Rust/JNI `rectangles` query from `Home.Cells.onMeasure()`. The Android layer projects the Rust-owned half-cell coordinates into cached pixel rectangles and recalculates them only when grid dimensions change.
- Added stable-ID workspace reconciliation for `add`, `move`, `remove`, `front`, `bulk`, `reorder`, `rename`, and `widgetStyle` operations. Reconciliation now edits the existing `ViewGroup` in place instead of detaching every child first. Unchanged icons and widget wrappers remain attached; changed wrappers are replaced selectively while preserving the cached Android widget host content. Complex operations and overlay-active states retain the full-render fallback.
- Added explicit stale-view disposal for cached pages and detached widget frames, including memory-trim eviction of decoded app icon bitmaps.
- Kept Rust authoritative for persistent layout and validation. The JNI boundary remains JSON-based; no claim is made that compact typed snapshots or lock-free transactions are complete.

### Motion and interaction

- Added `FlowMotion`, a shared `Choreographer` frame scheduler with damped spring integration, bounded substeps, velocity preservation, interruptible retargeting, finishing, and cancellation.
- Desktop/dock page settling, drawer opening/closing and drawer pull-release, folder open/close, folder page/exit, Settings page transitions, quick-menu expansion, drawer reveal/focus/fast-scroll bubble, touch press feedback, Studio overview/sheet, Finder entry, widget-resize entry and the page indicator use the shared spring scheduler. A stable frame snapshot prevents animation completion callbacks from invalidating the scheduler's active-list iteration.
- Added persisted spring stiffness, damping, gesture sensitivity, overscroll intensity and animation intensity preferences. Existing 0.6 preference snapshots are upgraded by appending default values.
- Gesture sensitivity scales swipe and multi-touch gesture inputs; overscroll intensity controls drawer pull/release distance and fade; animation intensity scales ordinary transitions and shared-spring motion.
- Moved widget resize previews out of JNI. Temporary geometry and collision checks are local during pointer movement; a single `resize` command is sent on save and Rust validates the final transaction. Cancel discards the draft.

### Visual, haptic and adaptive policies

- Added Performance profile choices: Efficiency, Balanced, Fluid, Visual, Adaptive and Custom. Adaptive samples Android Window FrameMetrics while the Activity is visible and Adaptive is selected, alongside low-RAM status, memory-trim callbacks and Android thermal status. It reduces optional blur when pressure is detected; it does not collect full CPU/GPU/GC/energy telemetry.
- Added shared overlay background mode, opacity and blur intensity controls. Drawer, folder, context menu, Settings dialog and widget-resize surfaces use a common policy. On supported Android 12+ devices, active workspace overlays use a temporary hardware `RenderEffect`; Settings and the Activity window can request system blur-behind. Unsupported or disabled blur falls back to translucent/solid tint. No continuous screenshot recapture is used.
- Added runtime handling for Android's cross-window-blur availability and thermal callbacks; listeners are removed with the Activity lifecycle.
- Added Off/Subtle/Balanced/Strong haptic policy while respecting the existing master haptic switch and Android haptic feedback APIs.
- Added all three requested motion controls to the Settings schema and controls reference, with Rust range-validation and backup migration fixtures.
- Updated drawer palette refresh to include drawer-specific colors and added a Performance category in Settings.

### Compatibility metadata

- Bumped source/Cargo and Android manifest metadata to 0.7.0 / version code 7.
- App minimum remains Android API 26. Android 12+ blur and Android 10+ thermal inputs are guarded by SDK checks; older devices use non-blur visual fallbacks.
- No network permission, ads, analytics or tracking were added.

## Still outstanding from the 0.7 roadmap

- At the time of this earlier changelog entry, typed/delta payloads and shared-read contention reduction remained outstanding. The later active implementation increment below adds typed move/resize deltas and shared `RwLock` reads; broader typed coverage, compact responses and profiling remain outstanding.
- Migrate all remaining animation families to `FlowMotion`; audit reduced-motion semantics across every external and widget transition.
- Complete collision-aware folder/drawer/widget interactions, comprehensive widget-host recreation tests, and all app transition restoration cases.
- Complete one semantic theme token system for all dialogs, widget catalog, overlays and external widget surfaces; add blur controls for any remaining non-integrated surfaces.
- Expand Adaptive resource policy beyond frame deadlines, low-RAM, memory-trim and thermal signals; add broader CPU/GPU/GC/energy instrumentation and user-tunable Custom controls.
- Run Rust tests, Android compilation, ABI builds, emulator/device regression and profiling. No physical-device results are claimed.

This source is a development increment, not a release candidate. No APK has been built or signed in this environment. See `Verification-0.7.md`.


## Continued implementation increment

- Added a backward-compatible monotonic `revision` field to Rust layout state. Older JSON backups deserialize with revision zero; committed mutations advance the revision while rejected operations leave it unchanged.
- Added a versioned `snapshot` request (`snapshotVersion: 1`) returning the current revision and authoritative state. This establishes a protocol boundary for later delta snapshots without changing existing mutation responses.
- Expanded shared FME View-property animation coverage to drawer reveal/focus/fast-scroll bubble, touch press feedback, folder page/exit, Studio overview/sheet, Finder entry and widget-resize entry. Added per-view spring cancellation and completion callbacks.
- Remaining framework-owned and platform-owned animation paths are explicitly tracked as incomplete. PageMarker fade was migrated in the later increment below.

## Additional implementation increment

- Added an atomic Rust `batch` operation for 1–64 persistent mutations. Each command is checked against an allowlist; nested and non-mutating engine operations are rejected. The batch validates once before publication and advances the monotonic revision once. Optional `expectedRevision` prevents stale UI state from overwriting newer state. Failed batches leave the authoritative layout untouched.
- Added `Home.changeBatch(...)` and migrated the accent/follow-accent settings pair to one JNI transaction.
- Instantiated `FlowPerformance` during Activity creation after its surface owners are initialized. This fixes a lifecycle wiring omission where the class existed but the runtime policy was never created. Its listeners are removed during Activity destruction.
- Added window `FrameMetrics` sampling for Adaptive mode, using `TOTAL_DURATION` and the API 31+ `DEADLINE`; API 26–30 use the active display refresh-rate budget. First-draw frames are ignored. Instrumentation report drops are counted separately instead of treating them as missed display frames.
- Migrated the page indicator fade to the shared spring scheduler with velocity-preserving retargeting.
- Added a regression test for atomic batch commit, one-revision advancement, stale revision rejection, nested-batch rejection and rollback after a later operation fails. The test is authored but cannot be executed without Cargo.

## Continued implementation increment — in-place workspace diff

- Replaced clear-and-repopulate reconciliation with an in-place stable-ID diff across the live desktop and dock containers. Unchanged children stay attached; reordered or moved children are detached only when their actual parent/order changes; removed items are disposed after both surfaces have had a chance to claim moved views.
- Expanded incremental handling to reorder, item rename and widget wrapper-style mutations. Widget provider views are detached from a replaced wrapper and can be rebound to the cached `AppWidgetHostView` instance.
- Extended the disposable-emulator interaction probe to assert that renaming a folder preserves an unrelated live widget wrapper instance. The probe is authored but not executed in this environment.

- Adaptive recovery now clears a previous memory-trim/frame-degradation response after 90 healthy samples when the system reports no low-memory state and the device is not low-RAM or thermally stressed. On API 26–30, the fallback slow-frame threshold is 1.15× the active refresh budget; API 31+ continues to compare actual total frame time with the allocated frame deadline.

- Deferred AppWidgetProvider catalog discovery until the widget catalog is explicitly opened; configuration/package invalidations now mark it stale and only reload immediately when the catalog is already visible. This removes idle catalog scanning from cold launcher startup.
- Adaptive performance refresh-rate sampling now refreshes on Activity configuration changes, with frame-health counters reset before collecting against the new display budget.

- Moved page navigation, gesture action selection, night-mode evaluation and per-surface palette projection into stateless Rust request handlers. Java passes the current committed preference/gesture values; JNI dispatch now answers these hot/common UI queries before acquiring the global engine mutex.


## Continued stability and startup increment

- Moved installed-app discovery off the Activity's first-render path. The workspace now loads from the persisted Rust snapshot first; a dedicated `HandlerThread` scans launchable activities and updates the Rust app catalog before refreshing drawer/search views. Fresh-install seed placement is deferred until that catalog is ready and is skipped if the state revision changed while scanning. Stale scans are discarded by generation.
- Moved `LauncherApps.Callback` registration to `onStart()` and removal to `onStop()` so package change callbacks are not kept active while the launcher Activity is stopped.
- Added a single Rust `prunePackage` transaction for package uninstall. It removes matching desktop/dock items and widget-provider records, removes app members from folders and deletes newly empty folders, and prunes hidden/name/icon/usage/group/app-specific gesture references.
- Release associated `AppWidgetHost` IDs when their provider package is removed instead of only dropping Java view references.
- Added source tests for package-prune consistency, invalid package rollback, and deferred idempotent fresh-install seeding. Rust tests are authored but remain unexecuted without Cargo.

- Added Finder and Studio/widget-catalog backdrop ownership to the centralized blur policy; their panel surfaces now use the shared opacity policy, and closing either overlay releases only its own blur ownership.


## Active implementation — JNI contention, typed deltas and theme tokens

- Replaced the single global `Mutex<Engine>` dispatch with `RwLock<Engine>`. Immutable snapshots, search/find, drawer projection, drawer layout, preview, snap, rectangles, adjust and backup operations use a shared read lock. Mutations still acquire the write lock and keep the existing clone/validate/publish transaction semantics.
- Added `dispatchDelta`, a typed JNI entry point with primitive arguments and expected-revision checking. Workspace drag/drop moves and widget-resize commits now bypass Java JSON request construction and Rust JSON request parsing while reusing the established `move`/`resize` validation path. Mutation responses remain JSON snapshots.
- Added Rust regression-test source for read-only revision stability, typed move and resize commits, stale-revision rejection, collision validation and the `Send + Sync` requirement used by shared readers. These tests have not been executed because Cargo is unavailable in this environment.
- Added a shared theme-derived scrim token and applied it to Finder and folder backdrops. Drawer search/fast-scroll foregrounds, widget-resize controls and quick-menu interaction states now use semantic contrast-aware tokens.

### Regression fix — typed widget resize reconciliation
- Fixed the typed widget-resize commit path so a successful Rust commit runs the same workspace reconciliation used by other incremental mutations.
- Added `resize` to the incremental reconciliation allowlist. This clears `dirtyLayout` after a successful resize and retains the existing widget host/view by stable item ID instead of leaving the workspace in a dirty state until a later full render.
- Extended the Android interaction probe to assert the committed dimensions/revision, retained widget view identity, and cleared dirty-layout flag.

### Bug-hunt pass — catalog lifecycle and widget cleanup

- Fixed a Java compile blocker: the background app-catalog worker's `HandlerThread`, `Handler` and request-generation fields were referenced but not declared on `Home`.
- Made catalog generations visible across the UI and worker threads, and serialized the final Rust catalog publish against new scan/cancel requests. An older scan can no longer overwrite the catalog produced by a newer scan after passing an earlier generation check.
- Changed provider-uninstall cleanup to enumerate all IDs owned by the `AppWidgetHost`, rather than only currently mounted `AppWidgetHostView` instances. Widgets on non-visible desktop/dock pages are now eligible for ID cleanup too.
- These fixes are source-reviewed. Android type compilation and emulator lifecycle tests remain blocked by the missing Android SDK/Build Tools in this environment.
