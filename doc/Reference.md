# Flow 0.6 interaction references

The supplied OPPO package identifies itself as `com.oppo.launcher` 11.1.00, code 11100. Inspection of the packaged widget resize frame showed four separately aligned edge images. The folder interpolator uses a cubic curve with control points (0.2, 0) and (0, 1). The bundled edit demonstration also shows scaled workspace content and a separate actions area. This was a resource inspection. The OPPO launcher was not run as a system app.

The phone screenshots supplied with the request show a continuous, thin frame with a white corner grip, a compact Remove widget action and a temporarily softened widget. Another capture shows a full workspace overview and a four-item toolbar. Those screenshots guided the visible UI. Flow independently implements the resizing, hit testing, action menu, page controls and feedback. A still image provides no measurement of the vibration waveform. No OPPO executable, wallpaper, video or extracted artwork is bundled.

## Earlier reference study

# Nova Launcher 9.0.8 inspection

The comparison uses the uploaded com.teslacoilsw.launcher build 90800, the phone captures, and installation attempts on an isolated Android 11 emulator. The initial question was how a user moves between screens and returns to their previous context. A list of preference names alone cannot establish that.

## Evidence from the supplied package

The manifest has 69 activity declarations, including third-party activities. Six DEX files expose recognizable Android lifecycle callbacks and class names. Some names are obfuscated. A class name or view in XML does not prove a feature is currently active. The companion [view inventory](Controls-map.tsv) records 369 named elements across 25 selected XML layouts, including child elements and alternate states. These include legacy layouts. The count is not a feature count.

| Surface | What the reference exposes | Behavior to check |
|---|---|---|
| First run and Home | First-run activity, Home intent, launcher shortcut handler, default workspace XML for multiple screen sizes | Opening from an app list, returning from another activity, pressing Home on another page |
| Workspace | Grid, half-cell placement, padding, page indicator, lock, wallpaper motion and widget overlap | Swiping between pages, long-pressing empty space, moving an icon, invalid placement and cancellation |
| Dock | Separate pages, slots, padding, background, continuous scrolling, overlay, auto-close and page memory | Swiping the dock independently from the workspace |
| Editor | Default-page selector and a preview action strip above a peeking widget sheet | Selecting a default, expanding or collapsing the tray and exiting editing |
| Widgets | Search, provider headers, personal and work variations, fast scroller, preview and resize frame | Search, expand an app, place a widget and restore after rotation |
| All apps | Separate vertical, list and horizontal choices, folder ordering, profiles, tabs, predictions, isolated groups, scroll indicator and menu controls | Opening, switching tabs, scrolling, searching, clearing and returning to the previous position |
| Search | Separate floating search surface, completion text, clear and market actions, result rows, shortcut actions, a scrollable content area and provider configuration | Tapping the dock versus searching inside the drawer, selecting a suggestion, changing focus, and closing the keyboard |
| Folders | Independent preview and window styles, immersive and window layouts, optional title, bottom placement, grid, corner radius and vertical or horizontal scrolling | Drag to combine, open, rename, edit membership and launch |
| Icon shortcuts | Anchored popup, deep shortcuts and notification area, app-specific actions, multiple visual styles and edit form | Hold versus drag, open App info, dismiss without moving, and restore a removed item |
| Settings and Style | Category navigation, search, palette, UI mode, icons, settings groups and separate icon layout controls | Finding a control, changing a setting and navigating back without losing position |
| Gestures | Single and two-finger swipes, double-tap variations, pinch, spread, rotation, and the home action | Avoid gesture collisions with widgets, the dock, search fields and scrolling views |
| Backup | Export, share, restore, path and reset controls | Confirm before destructive changes, validate the file, handle missing providers and recover an earlier layout |
| Integrations | System widgets, notification access, icon packs, web providers, optional account and network services | Keep offline behavior functional. A local launcher has no means to reproduce commercial servers or the connected account state. |

## Motion values from resources

| Resource family | Declared values | Interpretation |
|---|---|---|
| Workspace overview | 80% spring-loaded scale | The final visual scale also depends on insets and free space. |
| Drag feedback | 600 ms crosshair fade-in, 500 ms outline fade, drop interval 100–500 ms | Do not treat this as a fixed delay before an icon can move. |
| Folder | 30 ms delay and 200 ms material expansion | The expand duration is separate from the time necessary to form a folder. |
| Fast scroll | 225 ms activation, 275 ms release, scale 1.15 for grid and 1.05 for list | The target under the letter index changes scale, with a smaller change for wider rows. |
| Launch | Slide-up XML gives a 100 ms offset, 167 ms opacity change and 417 ms translation. The zoom variant starts at 80% scale and lasts 300 ms. | These are available variants. The OS or the active preset can change which one plays. |

Timings above were read from the package's integer, animation and animator resources. Software emulation can miss frames. It is unsuitable for claiming frame-perfect timing on a phone.


The [motion inventory](Motion-map.tsv) lists property-level values from the supplied XML. Flow uses its own controls and visual treatment. These records are comparison data and include settings beyond this release’s coverage.

## Flow 0.3 implementation

| Surface | Change in 0.3 |
|---|---|
| Home | Page transitions render the outgoing and incoming grids together. The direction follows the gesture when wrapping. |
| Drawer | Rounded inset panel, paired open and dismiss motion, swipeable group tabs and optional restoration of tab and scroll position. |
| Search | Keyboard-enabled panel over the current surface. Closing it returns to the same drawer state or home page. Rust supplies local results, usage views and calculator answers. |
| Dock | Independent loop, auto-hide after app launch and optional reset to its first page. |
| Folders | Configurable floating or expanded view, title visibility, bottom alignment, radius, and swipeable pages with row and column controls. |
| Appearance | Flow line icons, denser settings cards and a Reduce motion preference. |
| Persistence | Saves from 0.1 and 0.2 gain the new preferences without changing positions or configured values. |

Account services, connected search providers, work drawer tabs, the commercial card builder and proprietary backup import remain outside current coverage.

## Flow 0.4 interaction changes

The later reference captures distinguish two drawer surfaces. The older Flow panel has an outer inset, a separate group row and an always-visible index. The selected Nova example extends the background under the system bars and has a pill search field, five columns and a small edge thumb. Flow now uses that second arrangement by default. The grid uses measured display density and caption size. The overflow button is retained inside the pill for sorting and group management.

The supplied app_widget_resize_frame.xml resource shows handles at the midpoint of each edge and a thin outline. The widget_cell_content.xml hierarchy puts the preview above the label and dimensions. The screenshots show a compact menu pointing toward the widget. Flow implements this with its own Android views and Rust geometry. The activation distance, snapping, reversal and settling behavior are implementation choices. Exact motion equivalence has not been verified.

| Input | Flow behavior |
|---|---|
| Pull down from the search header or the top row | Cancel the pressed control, move the surface with the finger, test distance and release speed, dismiss or return |
| Scroll in the middle of the grid | Preserve normal scrolling until the grid reaches its start |
| Hold then release | Show actions anchored to the icon or widget |
| Hold then drag | Move into drag and drop with a placement preview |
| Drag one resize handle | Lock the opposite edge, snap the active edge, reject obstacles and update the hosted size |
| Tap outside the resize frame | Commit the pending geometry as one layout change |
| Back during resize | Restore the original rectangle |
| Browse widgets | Group visible providers by app and profile, show previews when available, request Android binding and configuration |
| On home | Group placed widgets by page and offer direct resize, actions or reconnection |

## Flow 0.5 choices

The 0.4 phone screenshot shows a chevron and a second group of dots beside it. In Flow 0.5 the two states occupy one center point in a 24 dp strip. The active page indication appears while dragging and returns to the chevron after the configured delay. A persistent marker is also available. This is a design choice based on the marked area.

The supplied package has circle, dot, line and off variants. Its folder resources include several grid, stack, fan and radial layouts, a window style, an immersive style, clipping, a first-app action, and separate preview and window controls. Flow computes its own unit-square preview coordinates in Rust. Android positions the window relative to the icon and keeps it within the usable display. Balanced mode uses a 200 ms expansion with a fast start and a 150 ms exit. Horizontal folder paging animates the next set of members inside the same window.

The reference’s fragment animations include opacity and scale changes. The stutter reported in Flow was addressed by retaining a single settings window, keeping a bounded number of views in it and postponing desktop reconstruction while editing preferences. The default forward and back durations are 184 and 152 ms. Speed, transition and motion-reduction controls affect the UI locally.

A search-result hold now passes the tapped view to the same anchored-menu implementation as the drawer. The short menu retains access to the full list. Back dismisses the menu before the search view, which in turn preserves the underlying drawer. Fast-scroll targeting uses a 225 ms scale-up and a 275 ms return in the default speed profile.

Resource values and screenshots capture only part of the reference app. An exhaustive live session in Nova was unavailable. This is an independent implementation, with remaining differences documented in [coverage](Coverage.md).
