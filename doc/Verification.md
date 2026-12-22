# Verification for Flow Rust 0.6.0

## Release checks

A second build from a separate source directory produced identical contents for all 61 APK entries, including both native libraries, DEX and resources. The APK uses package `dev.flowrust.home`, version code 6, minimum API 26 and target API 35. It contains ARM64 and x86-64 native libraries. The supplied 0.5 APK and this release have the same signer. Android accepted an in-place update on the test emulator. Signing schemes v2 and v3 passed verification, as did the 16 KB ZIP alignment check.

```text
Signer certificate SHA-256
9830e01c460ce7efc1e0ed703dc9fadeb4c0eb617d99835ca51f1a80af2fa703

APK SHA-256
9481b9cc34ee15f6e3bec328168c00988629ab460a226e61319781ddb23ca4b1
```

## Rust tests

All 48 tests passed with `cargo test --locked`. Rustfmt and Clippy with warnings treated as errors also passed. The six new tests in `tests/refinements.rs` include 480 viewport combinations, a saved folder with 1,100 members, a dock drop, invalid destinations, the last app leaving a folder, palette inheritance, migration from 0.5, and two-axis resizing near obstacles and provider limits. Geometry tests exercise up to 4,096 members. The large collections use synthetic identifiers.

## Android checks

The interaction test uses the actual Android views and Rust engine on a software-emulated Android 9 x86-64 device at 540 × 1200 and 240 dpi. The test controls the activity directly, invokes editor actions and dispatches touch events to the window for widget resizing and dragging a folder member. Captures use the launcher view hierarchy with a plain backdrop so the phone wallpaper and system bars are excluded.

| Check | Evidence |
|---|---|
| Hold an empty space and open the editor | [Overview](screens/06-edit.png) |
| Open the picker, expand Flow and return to editing | [Widget picker](screens/06-tray.png) and [expanded group](screens/06-choices.png) |
| Drag the corner grip from a 3 × 1 search widget to 4 × 2 and commit | [Selected](screens/06-grip.png) and [dragging](screens/06-drag.png) |
| Open a three-member folder and hold its first icon | [Automatic sizing](screens/06-folder.png) |
| Move the icon beyond the edge and release into a free cell | [Drag](screens/06-extract.png) and [result](screens/06-home.png) |
| Open the drawer under the same dark green palette | [Drawer](screens/06-drawer.png) |

The test replaces the in-memory app catalog with 175 sample component names using artwork from the emulator. It scrolls in alternating directions, jumps back and forth seven times, waits for icon requests, checks that visible cells are attached, and compares each icon and label with the cache entry for its current component. It also checks whether the last row clears the navigation area. The [filled drawer capture](screens/06-dense.png) shows the synthetic entries after the reversals. The [test result](InteractionProbe-0.6.txt) records the successful run. Frame rates on physical devices can differ.

### Repeating the checks

Use a fresh disposable Android emulator with at least five launcher activities. The test temporarily replaces the layout with a fixture. It attempts to restore the prior state on exit. Build both APKs with the same local key.

```bash
cargo test --locked
bash build.sh
bash qa/build-interactions.sh
adb install -r build/FlowRust.apk
adb install -r build/touch-home/probe.apk
adb shell am instrument -w dev.flowrust.home.qa/dev.flowrust.InteractionProbe
```

## Hardware checks still needed

The test device exercises the Android 8–11 opacity fallback. A hardware-accelerated Android 12+ phone is needed to judge RenderEffect blur and the actual strength of feedback. Live third-party widget content, work profiles, provider binding dialogs and gesture navigation depend on the device and installed apps. No timing or vibration measurements from an OPPO handset are claimed. Earlier notes in [Verification-0.5.md](Verification-0.5.md) refer to the previous release.
