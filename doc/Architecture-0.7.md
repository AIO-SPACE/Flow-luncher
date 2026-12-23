# Flow Rust 0.7 architecture notes

## Responsibilities

- **Rust engine:** authoritative persistent layout, stable item IDs, grid bounds, placement/collision validation, settings schema, gesture decisions, backup migration and final widget resize transaction.
- **Java Android layer:** Activity lifecycle, native Android views, rendering, app/widget APIs, pointer tracking, local gesture previews, haptics and visual effects.
- **JNI boundary:** most operations retain JSON request/response, while revision-checked primitive deltas cover workspace move and widget-resize commits. The synchronous rectangle query was removed from Android measurement. Stateless projections are dispatched without locking Engine; persistent read-only projections use a shared `RwLock` guard, and mutations acquire the exclusive write guard to preserve transaction ordering.

## Cached workspace geometry

Rust stores item coordinates in half-cell units and item sizes in full cells. `Home.Cells.calculateRects()` projects these authoritative values into pixel rectangles using the same integer rounding as the former Rust `rectangles` command. Results are cached and rebuilt when the view dimensions change. `onMeasure()` no longer invokes JNI.

For workspace mutations (`add`, `move`, `remove`, `front`, `bulk`, `reorder`, `rename`, `widgetStyle`, `prunePackage`), `Home.reconcileWorkspace()` collects attached views by stable item ID and reconciles the desktop/dock against the committed Rust state. The diff edits existing child order in place: unchanged views remain attached, moved/reordered views are reparented only when needed, and only appearance-changed cells are recreated. A widget wrapper can be replaced while its cached `AppWidgetHostView` content is detached and rebound. Stale IDs are disposed after both desktop and dock have had a chance to claim cross-surface moves. When an overlay is active or an unsupported operation occurs, the existing full render remains the safe fallback. This is incremental coverage, not a complete diff engine for every possible command.

## Flow Motion Engine

`Home` owns one `FlowMotion` scheduler. It posts at most one `Choreographer` callback while springs are active. Elapsed time is capped and integrated in substeps no larger than 1/120 second. Springs preserve velocity and can be retargeted, finished or cancelled. Stiffness/damping, animation intensity and the selected performance profile influence shared spring motion on pages, drawer, folders, Settings and quick menus. Gesture sensitivity scales swipe and multi-touch gesture input before the Rust gesture classifier. Overscroll intensity scales drawer pull translation, fade and release velocity. Reduced motion and the system animator scale are respected by launch paths that use the shared scheduler.

Integrated: desktop/dock page settling, drawer opening/closing and pull release, folder open/close/page/exit, Settings page transitions, quick-menu expansion, drawer reveal/focus/fast-scroll bubble, touch press feedback, Studio overview/sheet, Finder entry, widget-resize entry and PageMarker fade. Studio and Finder also register as active backdrop owners so same-Activity workspace blur remains coordinated when overlays are nested. The scheduler iterates a stable per-frame snapshot so completion callbacks may cancel or add other springs safely. A small number of framework/platform-owned transitions remain outside FME. Android app launches remain delegated to supported Android APIs; system-level app closing/recents animations are not claimed.

## Widget resizing

`WidgetResize` maintains a temporary draft while the pointer moves. A Java mirror of Rust's grid constraints and collision rules supplies immediate previews without an engine call per pointer event. Saving submits one `resize` transaction; Rust rechecks bounds/collisions before persistent state changes. Cancelling discards the draft. Rust remains authoritative if the local preview and final result disagree.

## Visual effects

`FlowEffects` owns active backdrop-overlay registrations so one closing surface does not disable blur needed by another. It centralizes overlay opacity/tint and applies effects only while an overlay is active. Drawer, folders, quick menus, Finder, Studio/widget catalog and widget resizing use the shared owner set; the Settings dialog uses the system window blur path.

On supported Android 12+ devices, an active same-Activity overlay can apply a temporary hardware `RenderEffect` to the launcher workspace content underneath it. The Activity/Settings window may also request platform blur-behind for content behind that window (typically the wallpaper/underlying window). Android documents that `setBlurBehindRadius()` requires `FLAG_BLUR_BEHIND`, is available from API 31, and may be unavailable or disabled at runtime; the implementation checks availability and removes the flags/radius on fallback. This system window effect does **not** blur sibling views inside the same Activity; that is why the in-app workspace `RenderEffect` is separate. The fallback is an alpha/tint surface, not a claim of real blur.

## Performance and lifecycle

`FlowPerformance` is created after Activity surface owners are initialized and removed during `Home.onDestroy()`. It exposes six profiles and samples display refresh rate, Android thermal status, memory-trim callbacks, low-RAM device status and `Window.OnFrameMetricsAvailableListener` data. FrameMetrics collection is registered only while the Activity is visible and Adaptive is selected; callbacks run on a dedicated background HandlerThread, copy the reused FrameMetrics record and post only scalar timing data to the main thread. Adaptive compares `FrameMetrics.TOTAL_DURATION` with `FrameMetrics.DEADLINE` on API 31+, and with a refresh-rate budget on API 26–30. First-draw frames are excluded. The dropped-report counter is diagnostic only; it is not interpreted as missed display frames. Shared-scheduler timing is only a fallback when FrameMetrics registration is unavailable. Adaptive currently lowers optional blur under observed pressure. API 26–30 frame misses use a 1.15× refresh-budget threshold; repeated healthy frames clear a prior trim/degradation state when the device is not low-RAM, thermally stressed or reporting low system memory. No CPU/GPU/GC/energy telemetry is claimed, and these signals are not a substitute for full Perfetto/JankStats profiling.

Thermal and cross-window-blur listeners are registered only behind API-level checks and removed in `Home.onDestroy()`. Memory trims evict decoded icon bitmaps and reduce optional effects without touching persistent launcher state. The installed-app catalog is scanned on a dedicated HandlerThread after the persisted workspace has been rendered; scans are generation-tagged so stale results are discarded. The Rust app index is updated on that worker, and fresh-install default placement is completed only after app discovery and only if the state revision still matches the initial snapshot. LauncherApps package callbacks are registered in `onStart()` and unregistered in `onStop()`. An uninstall is pruned in one Rust transaction from desktop/dock entries, folder membership, drawer groups, hidden/name/icon/usage metadata and app-specific gestures; associated AppWidgetHost IDs are released. The expensive installed-widget-provider catalog scan is separately deferred until the widget catalog is opened; closed-catalog invalidations only mark the cache stale. Refresh-rate estimates are updated on Activity configuration changes.

## Persistence compatibility

The layout schema remains version 1. New preferences are appended to the settings list. Boot/restore migration accepts recognized old preference prefixes and appends defaults for new keys. The 0.6-sized settings snapshot remains a covered Rust test fixture; execution of Cargo tests is pending a Rust toolchain.

## Deferred architecture work

- Broader compact typed/delta JNI payloads and reduced JSON response allocation. Revision-checked typed deltas now cover workspace move and widget resize commits; other requests and responses remain JSON.
- Read-only state requests (`snapshot`, query/find/drawer, layout/preview/snap/rectangles/adjust and backup) use shared `RwLock` access. Mutations remain exclusively locked and transaction-ordered; contention still requires profiling on device.
- Moving non-UI-heavy Rust work off the main thread with explicit transaction ordering; batching is currently exposed through selected UI paths only.
- Full diff rendering for all operations, state restoration and configuration changes.
- Auditing the few remaining framework-owned animation paths and reduced-motion semantics across external/widget transitions.
- Complete unified theme/effect coverage for every surface and full Adaptive resource telemetry.
- Android build, runtime, memory, thermal, battery and device regression verification.


## Versioned state snapshot protocol

The serialized `State` now includes a monotonic `revision` counter with a serde default of zero. This preserves compatibility with earlier backup files that do not contain the field. Each successfully validated and committed state transaction advances the revision; failed transactions do not publish a new revision. The read-only `snapshot` operation returns `{ snapshotVersion: 1, revision, state }`. Existing mutation responses continue to return their current state shape, so this is an additive protocol step rather than a breaking JNI migration. Initial lock-contention reduction is now implemented through shared read access; broader typed payload coverage, compact responses and on-device contention profiling remain future work.

## Shared View-property motion

`FlowMotion.to(...)` animates alpha, translation and scale as one scalar spring progress on the shared Choreographer callback. A weak view-to-spring map supports cancellation when a recycled view is rebound. It is used for the drawer, folder page/exit, touch feedback, Studio, Finder and widget-resize entry. PageMarker's previous ValueAnimator fade has also moved to a retargetable scalar spring. Selected framework/platform-owned paths remain separate.

## Atomic mutation batches

`op=batch` accepts an `operations` array containing 1–64 State mutations. Only the allowlisted persistent mutation commands are accepted; nested batches, queries, app-discovery operations and lifecycle commands are rejected. The engine clones the current state, applies every operation to the candidate, validates the complete candidate, advances revision once and then publishes. If any operation or final validation fails, the candidate is discarded. An optional `expectedRevision` makes stale updates fail rather than overwrite a newer state. The Java `changeBatch` helper sends this as one JNI request; the accent/follow-accent preference pair uses it.

## Stateless hot-path projections

Page destination calculation now receives the current page counts and loop flags from the Activity's committed state snapshot. Gesture action selection receives only the app-specific and generic values for the selected gesture key. Night-mode evaluation receives the theme schedule, and palette projection receives the relevant surface preferences plus Android dynamic colors where available. These functions remain in Rust but are pure request-to-response projections, so the JNI dispatcher can execute them without acquiring the global `Engine` mutex. Persistent read-only requests separately use the shared `RwLock` path, while mutations remain exclusive. The Activity is still responsible for supplying its latest committed preference/gesture snapshot.


## Shared Engine reads and typed workspace deltas

The JNI dispatcher first handles request-only projections, then attempts the immutable `Engine::read_request` path under a shared `RwLock` read guard. Snapshot, search, drawer projection, geometry, preview, adjustment and backup operations do not mutate the engine and may proceed concurrently. If a request is not in the read-only allowlist, the dispatcher drops the read guard and acquires the write lock before running the existing validated transaction path. This keeps all persistent mutations serialized.

`dispatchDelta` accepts primitive arguments and a captured state revision. Delta code 1 commits a workspace move; code 2 commits a widget resize. Both are translated into the existing `State::alter` operation and retain the same candidate validation, collision checks, revision advancement and rollback behavior as JSON requests. A stale revision is rejected before mutation. The response is still the normal JSON mutation response, so only the request side is compact at this stage.

The theme token pass introduces a shared scrim color and applies semantic surface, text and contrast-derived selection colors to Finder, folder backdrops, drawer search/fast-scroll controls, widget-resize controls and quick-menu states. This remains a partial audit, not proof that every Android-owned or third-party surface is themeable.
