# Flow Rust 0.7.0

Flow is an independent Android home app. Rust handles layout, collisions, search, drawer measurements, gesture decisions, settings and backups. Java connects the engine to Android views, launchable apps and system widgets. It runs without Nova installed. See [feature coverage](doc/Coverage.md), [verification](doc/Verification.md), and the new 0.7 development notes in `doc/` for scope and test evidence.

## 0.7 development update

This source snapshot starts from the supplied 0.6.0 project. The current 0.7 development increment adds cached workspace geometry, stable-ID in-place reconciliation for common mutations, local widget-resize previews with a final Rust transaction, atomic state batches and versioned revisions, stateless Rust hot-path projections, a shared spring scheduler for launcher motion, six performance profiles with FrameMetrics-based Adaptive sampling, centralized overlay blur/opacity policy, four haptic levels, deferred asynchronous app discovery, and transactional cleanup of uninstalled apps and widget-provider IDs. This is still a development source snapshot: not all roadmap items are implemented, Rust tests and Android compilation are pending, and no 0.7 APK is included. See `doc/CHANGELOG-0.7.md`, `doc/Architecture-0.7.md`, and `doc/Verification-0.7.md` for precise scope and gaps.

## Install or update

The uploaded 0.6 APK is the reference build; this development source ZIP does not include a built 0.7 APK. After building and verifying your own APK with the instructions below, use Android 8 or later on an ARM64 phone or x86-64 emulator. To use Flow as your Home app, open **Flow → Select default launcher**. You can switch back in Android Settings.

The package remains `dev.flowrust.home`. Install a 0.7 APK over 0.6 only when it is signed with the same certificate. The source archive does not contain the supplied APK signing key, so a locally built development APK will normally require uninstalling the supplied build first; export a Flow backup before switching. Restoring replaces the current layout. The **Widgets → On home** list helps reconnect external providers after an import.

## Changes in 0.6

- **Folders** determine the number of columns and rows from the available screen, label and icon size, and app count. Earlier manual dimensions stay in backup files for compatibility. Vertical folders scroll and horizontal folders add pages. The engine accepts up to 4,096 distinct members in one folder.
- **Hold and drag** an app past the edge of a folder to reveal the desktop. Drop it in a free cell, the dock or another folder. A blocked or cancelled drop leaves the original membership intact. The last app leaving a folder removes the empty folder.
- **Style → Palette** applies to the drawer, settings and home together. To make an exception, choose a separate drawer or home palette afterwards. An old Blue drawer setting migrates to Inherit because earlier versions saved Blue as the default.
- **Look & feel** contains the haptic switch and three feedback styles. The app uses Android feedback events for holds, snap steps, rejected changes and completed gestures. Your phone and system touch feedback settings control the physical response.
- **Hold empty space** for an overview with live widget frames, removal buttons, a page selector, Widgets, Wallpapers & style, Layout and Home screen settings. Swipe between pages, tap a widget to resize, or tap Done. The Layout menu also lets you set the default page, add apps or create a folder.
- **Scrolling and loading** use background icon decoding, recycled app cells and a cached provider catalog. The widget list builds visible rows on demand. The vertical drawer and widget browser draw into the bottom inset with enough final scroll space to clear navigation.

## Existing features from 0.5

- **Home screen** shows one centered chevron by default. Tap it for apps or hold for desktop pages. Swiping replaces it with page feedback until the timeout. Choose dots, rings, a line or a number, adjust the size and color, or select **Always** for a persistent position marker. Turn off both indicators to remove the row.
- **Motion & menus** controls the speed of launcher animations, settings transitions, press effects, menu color, radius, dividers and app shortcuts. Choose compact, full or icons-only actions. The compact menu’s third standard action defaults to **Add to folder**. Other actions remain available under **More options**.
- **Settings** uses one window for categories and keeps up to six recent page views. A category remembers its scroll position and query until evicted or invalidated. Settings changes are saved immediately. Flow applies the desktop redraw when settings closes.
- **Page gestures** move the live grids as you drag. Release speed, distance and direction decide the result. A reverse flick cancels a drag. Choose slide, fade, zoom, flip, depth, stack or no page effect. Android controls transitions outside the launcher.

## Folders

1. Drop an app onto another icon, choose **Folders → New folder**, or hold a drawer or search result and choose **Add to folder**. The drawer menu also includes **New folder**. Each folder is a home or dock shortcut.
2. Tap the name to rename the folder. Use **+** to change its members. Hold an app, then drag it onto another inside the folder to reorder. The menu also offers **Make first**, **Move back**, **Move to home screen** and **Remove from folder** when applicable.
3. Under **Organize**, sort by name, reverse the order, select a first app, unpack the folder into home shortcuts or merge it into another folder. Merging keeps the destination style and skips duplicates. If unpacking runs out of space, the layout stays intact.
4. Use **Folder style** for one folder or **Settings → Folders** to change defaults. The preview chooser uses sample apps to demonstrate all eight patterns. Real previews only display apps in that folder. A check mark in its style list means a setting has a local override. Reset one option or use **Use global folder settings** to clear all overrides for this folder.
5. **Tap first app, swipe up to open** makes the first member a shortcut. You can always hold the folder and select **Open folder**. Use **Manage folders** to find folders on other pages.

## App drawer

- Swipe up on the desktop. The full-screen grid chooses its column count from available width, font scale and icon size. At standard text and icon sizes, common phone widths from 360 to 428 dp use five columns. Choose the Blue palette and Dark mode for a navy drawer. The initial mode follows Android.
- Swipe down from the search header to close from any scroll position. In the grid, pull down at the top. If you are farther down, the gesture scrolls toward the first row first. A short pull springs back. A two-finger pull can optionally open search.
- Drag the right-edge thumb to jump through apps. Enable **Always show alphabet index** for a persistent letter strip on long alphabetical lists. Tap the overflow menu in the search bar to sort, group apps or add several to Home.
- After creating a group, tap the symbol on the left of the search bar to select it. Top and bottom tabs remain available. Search opens over the current screen. Back closes the keyboard first and then returns you to your previous position.
- Hold an icon to open its actions. Keep holding and move to start dragging it to the desktop or dock. Blue outlines indicate free space, green indicates a folder target and red indicates a blocked drop.

## Widgets and resizing

1. Long-press empty space and tap **Widgets** or pull the tray up. Search by app or widget, expand a provider, then tap a preview for automatic placement or hold and drag to a cell. Work providers appear when Android exposes them.
2. Hold a widget or tap its frame in the overview. Drag the white bottom-right corner to change both dimensions, a side to move one edge, or the center to reposition it. Tap outside to save. Back cancels the current edits. Flow respects the nearest free cells.
3. **Home screen → Blur widget while resizing** softens the selected widget while a handle is held. Android 12 and later use a render effect on hardware-accelerated views. Older systems use an opacity change. Reduced motion disables the effect. **Remove widget** removes the selected instance. The adjacent menu exposes color, padding, configuration when available, and more actions. Android providers control their internal padding and the time it takes to deliver new content.
4. Use **Widgets → On home** or **Home screen → Manage widgets** to find widgets by name and page. The resize icon jumps directly into editing. Tap the row to see actions or reconnect a missing provider.
5. To honor provider size limits, turn off **Resize beyond widget recommendations**. When enabled, the provider may clip its content or retain a fixed aspect ratio at unsupported sizes. **Allow overlapping widgets** lets widgets share space. Icons remain protected from overlap.

## Other controls

Long-press an empty area to preview pages and change themes. Double-tap empty space for settings. Drag icons together to make a folder. Choose **Search → Search bar layout** for text or compact controls. The search panel includes local results, recent and frequent apps, arithmetic and an optional handoff to a browser. The [controls catalog](doc/Controls.md) lists the current preferences and 14 gesture bindings.

## Flow Rust 0.7 development status

This is an in-progress 0.7 source snapshot, not a verified release APK. See [the current 0.7 coverage matrix](doc/Coverage.md), [remaining work and release gates](doc/Remaining-Work-0.7.md), and [verification record](doc/Verification-0.7.md) before building or installing it. The supplied 0.6 archive and APK remain the rollback baseline.

## Build from source

The included Bash script targets Linux x86-64. The required toolchain is Rust 1.89.0, OpenJDK 17 or newer, an Android SDK platform 35 jar, Android Build Tools 35.0.0, Android NDK r27c (27.2.12479018), and the zip utility. Cargo downloads pinned crates on the first build. No Gradle project, server, proprietary launcher APK or API key is required.

```bash
rustup toolchain install 1.89.0 --profile minimal
rustup override set 1.89.0
rustup target add aarch64-linux-android x86_64-linux-android
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
cargo test --locked
bash build.sh
```

The signed development APK is written to `build/FlowRust.apk` and copied to `build/FlowRust-0.7.apk`. The script verifies its signature and ZIP alignment. You may override `BUILD_TOOLS` and `ANDROID_JAR` for a custom SDK location. Use `bash build.sh native` to build just the two native libraries. To regenerate the options table, run `cargo run --quiet --locked --example catalog >doc/Controls.md`.

The first build creates a local development keystore in `build/debug.jks`. The signing key for the supplied APK is excluded from this source distribution. Android treats a differently signed build as a separate signer. To switch from the supplied build to a self-built one, export your layout, switch back to your previous home app, uninstall the supplied build, then install your build and restore the layout. Keep your own signing key for updates. The script accepts `FLOW_KEYSTORE` and `FLOW_PASSWORD` from the environment.

## Source map

| Location | Responsibilities |
|---|---|
| src/lib.rs | JNI entry point, engine command dispatch, validation and backups |
| src/layout.rs | Desktop, dock, folders, resizing, placements, collision checks and reflow |
| src/surfaces.rs | Adaptive drawer dimensions, pull release thresholds and Rust-validated resize constraints |
| src/folders.rs | Folder geometry, membership rules, merge, unpack, order and validated styling overrides |
| src/input.rs | Grid geometry, half-cell snapping, gesture recognition and page settling |
| src/search.rs | Ranking, hidden apps, usage sorting, groups and app category tabs |
| src/experience.rs | Palette resolution, theme presets, drag validation, widget filtering and calculator |
| src/settings.rs | Preference schema, ranges, default gestures and actions |
| android/java/dev/flowrust | Android Activity, views, FlowMotion scheduler, menus, app discovery, icons, widget host, notification counts and platform shortcuts |
| tests | Engine and interaction tests, including a 0.3 layout from an isolated Android emulator |
| qa | Settings and touch interaction probes for a disposable emulator |
| docs | Controls, implementation limits and test notes |

## Data and permissions

The Android layer persists the Rust state in private app preferences. Launch counts and timestamps support recent and frequent sorting. Clear them under App drawer. Home layout backups are readable JSON and can include package names, hidden apps, app usage, labels and shortcut IDs. Keep those files private. Hiding an app only filters the drawer.

The APK declares no internet permission. Web searches open the selected search provider through an external browser. Voice search and Assistant invoke installed apps. Notification access is optional and is only used to calculate badge counts. The listener keeps aggregate counts in memory. Uninstallation actions open Android's confirmation UI.
