# Flow Rust 0.5.0 verification

## Build and installation

| Check | Result |
|---|---|
| Package | `dev.flowrust.home`, version 0.5.0, code 5 |
| Android | Minimum API 26, target and compile API 35 |
| Libraries | arm64-v8a and x86_64, 16 KiB ELF segment alignment |
| Signer | Development certificate. APK v2 and v3 verified. ZIP alignment passed with 16 KiB uncompressed library alignment. |
| Rebuild | A clean offline build used the locked cached dependencies and a fresh development key. All 56 ZIP entries matched byte for byte except the signer entry `META-INF/FLOWRUST.RSA`. APK signing blocks also differ. |
| Rust tests | 42 passed, 0 failed in each run. The suite includes release velocity, reverse flicks, folder geometry, order, per-folder inheritance, duplicate rejection, lock behavior, import and rollback on insufficient space. |
| Coexistence | The supplied 0.4 APK and the new 0.5 package both installed on the same Android 9 x86-64 emulator. Reinstalling the 0.5 development builds retained the test folder, order and preview override. |

The APK SHA-256 digest is `a31fbee3716969ad10a1bab5162e1e0b8b481a64168d2b642af6bf8905552ebb`. The development certificate SHA-256 digest is `9830e01c460ce7efc1e0ed703dc9fadeb4c0eb617d99835ca51f1a80af2fa703`.

## Settings navigation measurements

The included Android instrumentation opened Home screen, Folders and App drawer and returned to the settings list each time. Three passes produced 18 changes. Each run used the same emulator at 720 × 1600, 320 dpi, with software CPU emulation and SwiftShader. The baseline was rebuilt from 0.4 source under a separate test application ID and signed with the test key so the probe could instrument it.

| Measurement | [0.4 baseline](oldProbe.txt) | [0.5 release](releaseProbe.txt) |
|---|---:|---:|
| Distinct settings windows across the 18 changes | 18 | 1 |
| Distinct settings lists | 18 | 4 |
| Median UI-thread CPU time inside the navigation call | 142.70 ms | 5.45 ms |
| Median elapsed time to first pre-draw | 942.51 ms | 42.52 ms |
| Median UI-thread CPU time on passes two and three | 145.68 ms | 4.80 ms |
| Median elapsed time to first pre-draw on passes two and three | 921.82 ms | 39.82 ms |

These are single-run diagnostic measurements. Pre-draw marks the start of drawing after layout. It excludes GPU presentation and completion of the transition. Scheduling, software emulation and Android window handling affect timing. This experiment provides no estimate of phone frame rate or a guarantee that all stutter is gone. Individual ARM64 phone behavior, gesture navigation integration and high-refresh displays need physical testing.

To repeat on an isolated emulator, build and install the app with your own key. Use the same key for the probe. The optional probe runs separately and is excluded from the launcher APK.

```bash
bash build.sh
adb install -r build/FlowRust.apk
bash qa/build-probe.sh
adb install -r build/probe-home/probe.apk
adb shell am instrument -w dev.flowrust.home.qa/dev.flowrust.qa.NavigationProbe
```

## Emulator walkthrough

The following captures were made during the 0.5 development and release checks. Test packages visible in the screenshots belong to the emulator. The app list on a phone comes from Android.

| Interaction | Observation |
|---|---|
| Swipe to page two and return | The empty page moved independently of the dock. The [resting screen](screens/dismissedFinal.png) shows a single centered chevron. |
| Swipe up, hold an app, add to folder | The [drawer](screens/lastDrawer.png) presented an [anchored menu](screens/menuRelease.png). Adding Clock opened the [existing folder](screens/added.png) with its order preserved and Clock appended. |
| Type “cal” and hold the first result | The [search list](screens/releasedSearch.png) showed Calculator and Calendar. The [action menu](screens/releasedLong.png) opened against the result. Back dismissed the menu, then returned to the drawer. A downward pull from the header returned to Home. |
| Create and edit a folder | Dragging Email onto Gallery combined them. The selection sheet added more apps. Sorting alphabetically, changing preview to Fan and [dragging one app to reorder](screens/reordered.png) persisted across reopening. |
| Hold a member or edit the preview | The [member menu](screens/memberActions.png) offered ordering, extraction and removal. The [preview chooser](screens/previews2.png) showed eight examples. |
| Change categories and return | [Style](screens/styleFinal.png), [Motion & menus](screens/motionOptions.png) and [Folders](screens/finalFolderPrefs.png) opened in the same settings window. |

Nova's resources and the supplied screenshots informed the design. Live equivalence across every Nova screen could not be checked. The Rust tests cover additional operations such as merging and restoring. This release did not expand the widget implementation.
