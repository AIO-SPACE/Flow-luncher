//! One source of truth for the settings UI, defaults and import validation.
use serde::Serialize;
use std::sync::LazyLock;
#[derive(Serialize)]
pub struct Setting {
    pub section: &'static str,
    pub key: &'static str,
    pub label: &'static str,
    pub default: i32,
    pub min: i32,
    pub max: i32,
    pub options: Vec<&'static str>,
}
pub static SETTINGS: LazyLock<Vec<Setting>> = LazyLock::new(|| {
    let mut out = vec![];
    macro_rules! numeric {
        ($s:expr,$k:literal,$t:literal,$d:literal,$l:literal,$h:literal) => {
            out.push(Setting {
                section: $s,
                key: $k,
                label: $t,
                default: $d,
                min: $l,
                max: $h,
                options: vec![],
            })
        };
    }
    macro_rules! menu {
        ($s:expr,$k:literal,$t:literal,$d:literal,$o:literal) => {{
            let options: Vec<_> = $o.split('|').collect();
            out.push(Setting {
                section: $s,
                key: $k,
                label: $t,
                default: $d,
                min: 0,
                max: options.len() as i32 - 1,
                options,
            })
        }};
    }
    macro_rules! flag {
        ($s:expr,$k:literal,$t:literal,$d:literal) => {
            menu!($s, $k, $t, $d, "Off|On")
        };
    }
    let s = "Home screen";
    numeric!(s, "cols", "Desktop columns", 5, 3, 12);
    numeric!(s, "rows", "Desktop rows", 5, 3, 12);
    flag!(s, "half", "Subgrid positioning", 0);
    flag!(s, "locked", "Lock layout", 0);
    flag!(s, "loop", "Infinite scroll", 1);
    flag!(s, "wallScroll", "Wallpaper scrolling", 1);
    numeric!(s, "padding", "Horizontal padding (dp)", 8, 0, 32);
    numeric!(s, "vertical", "Vertical padding (dp)", 8, 0, 32);
    menu!(
        s,
        "indicator",
        "Page indicator",
        1,
        "None|Dots|Line|Number|Rings"
    );
    flag!(s, "arrow", "Swipe indicator", 1);
    flag!(s, "overlap", "Allow overlapping widgets", 0);
    flag!(s, "autoadd", "Add newly installed apps", 0);
    flag!(s, "homeLabels", "Show labels", 1);
    numeric!(s, "homeSize", "Icon size (dp)", 48, 28, 80);
    menu!(
        s,
        "effect",
        "Transition effect",
        0,
        "Slide|Fade|Zoom|Flip|None|Depth|Stack"
    );
    let s = "App drawer";
    menu!(
        s,
        "style",
        "App drawer style",
        0,
        "Vertical|Horizontal pages|List"
    );
    numeric!(s, "drawerCols", "Drawer columns", 5, 3, 12);
    numeric!(s, "drawerSize", "Icon size (dp)", 51, 28, 80);
    flag!(s, "drawerLabels", "Show labels", 1);
    flag!(s, "predict", "Frequently used apps", 0);
    flag!(s, "fast", "Fast scrollbar", 1);
    flag!(s, "remember", "Remember position", 0);
    flag!(s, "close", "Close after launch", 1);
    flag!(s, "keyboard", "Show keyboard on open", 0);
    flag!(s, "pull", "Two-finger pull to search", 0);
    flag!(s, "keep", "Keep grouped apps in All", 1);
    menu!(
        s,
        "tabs",
        "Group navigation",
        2,
        "Top tabs|Bottom tabs|In search bar"
    );
    numeric!(s, "opacity", "Background opacity (%)", 100, 25, 100);
    menu!(
        s,
        "sort",
        "Default order",
        0,
        "Alphabetical|Recent|Frequent|New & updated"
    );
    let s = "Dock";
    flag!(s, "dock", "Show dock", 1);
    numeric!(s, "slots", "Dock icons", 5, 2, 12);
    numeric!(s, "docks", "Dock pages", 1, 1, 5);
    numeric!(s, "dockSize", "Icon size (dp)", 48, 28, 80);
    flag!(s, "dockLabels", "Show labels", 0);
    menu!(
        s,
        "dockBg",
        "Dock background",
        0,
        "None|Rounded|Pill|Rectangle"
    );
    numeric!(s, "dockAlpha", "Background opacity (%)", 50, 0, 100);
    let s = "Folders";
    menu!(
        s,
        "preview",
        "Folder preview",
        0,
        "Grid|Stack|Line|Fan|Radial|Grid of nine|Ring of nine|First app"
    );
    menu!(
        s,
        "folderShape",
        "Folder background",
        0,
        "Circle|Rounded square|Square|None|Squircle"
    );
    numeric!(s, "folderCols", "Folder columns", 3, 2, 6);
    flag!(s, "folderClose", "Close after launch", 1);
    flag!(s, "first", "Tap first app, swipe up to open", 0);
    let s = "Search";
    menu!(
        s,
        "bar",
        "Search bar placement",
        2,
        "None|Top|Below dock|Above dock"
    );
    menu!(
        s,
        "barShape",
        "Search bar shape",
        0,
        "Pill|Rounded|Rectangle"
    );
    menu!(
        s,
        "barTone",
        "Search bar colour",
        0,
        "Follow theme|Light|Dark|Accent"
    );
    numeric!(s, "barAlpha", "Search bar opacity (%)", 94, 15, 100);
    flag!(s, "voice", "Voice search button", 1);
    menu!(
        s,
        "engine",
        "Web search provider",
        0,
        "Google|DuckDuckGo|Bing|Brave"
    );
    flag!(s, "package", "Search package names", 1);
    flag!(s, "fuzzy", "Fuzzy matching", 1);
    let s = "Look & feel";
    menu!(
        s,
        "theme",
        "Night mode",
        0,
        "Follow system|Light|Dark|AMOLED|Schedule"
    );
    numeric!(s, "start", "Night starts at hour", 19, 0, 23);
    numeric!(s, "end", "Night ends at hour", 7, 0, 23);
    menu!(
        s,
        "accent",
        "Accent colour",
        0,
        "Coral|Ocean|Iris|Jade|Amber|Rose"
    );
    menu!(s,"shape","Icon shape",0,"System|Round|Rounded square|Square|Squircle|Teardrop|Pentagon|Hexagon|Heptagon|Octagon|Flower|Pebble|Vessel");
    flag!(s, "mono", "Monochrome icons", 0);
    numeric!(s, "textSize", "Label size (sp)", 13, 9, 20);
    menu!(
        s,
        "font",
        "Label font",
        0,
        "Regular|Medium|Condensed|Serif|Monospace"
    );
    flag!(s, "shadow", "Home label shadows", 1);
    flag!(s, "wrap", "Two-line labels", 0);
    flag!(s, "darkText", "Dark home labels", 0);
    numeric!(s, "dim", "Wallpaper dim (%)", 12, 0, 85);
    flag!(s, "status", "Show notification bar", 1);
    menu!(
        s,
        "orientation",
        "Screen orientation",
        0,
        "Portrait|Auto-rotate|Landscape"
    );
    menu!(s, "launch", "App animation", 0, "System|Fade|Zoom|None");
    flag!(s, "vibrate", "Haptic feedback", 1);
    let s = "Notification badges";
    menu!(s, "badges", "Badge style", 0, "Off|Dots|Numeric dots");
    menu!(
        s,
        "corner",
        "Badge position",
        0,
        "Top right|Top left|Bottom right|Bottom left"
    );
    menu!(s, "badgeTone", "Badge colour", 0, "Accent|Red|Blue|Green");
    numeric!(s, "badgeSize", "Badge size (dp)", 16, 12, 24);
    // New preferences follow the original 69 so v1 backups can be upgraded.
    menu!(
        "Search",
        "barStyle",
        "Search bar layout",
        0,
        "Compact|Text and microphone|Text only"
    );
    menu!(
        "Search",
        "barEnd",
        "Quick action",
        0,
        "Assistant|Voice search|Camera|App drawer"
    );
    flag!("Home screen", "guides", "Placement guides", 1);
    flag!("Home screen", "hints", "Show alignment markers", 1);
    numeric!(
        "Home screen",
        "widgetRadius",
        "Widget corner radius (dp)",
        20,
        0,
        40
    );
    menu!(
        "App drawer",
        "drawerMotion",
        "Opening animation",
        0,
        "Slide|Fade|Scale|None"
    );
    flag!("App drawer", "letters", "Always show alphabet index", 0);
    flag!("App drawer", "cycle", "Loop horizontal pages", 1);
    menu!(
        "App drawer",
        "drawerSearch",
        "Search position",
        0,
        "Top|Bottom"
    );
    menu!(
        "Cards",
        "cards",
        "Show cards",
        1,
        "Never|In search|Search and drawer"
    );
    flag!("Cards", "dateCard", "Date and clock", 1);
    flag!("Cards", "charge", "Battery", 1);
    flag!("Cards", "calc", "Quick calculator", 1);
    flag!("Cards", "recents", "Recent apps", 1);
    menu!(
        "Look & feel",
        "palette",
        "Palette",
        0,
        "System|Blue|Peach|Mint|Violet|Graphite"
    );
    menu!(
        "Look & feel",
        "drawerTone",
        "Drawer palette",
        0,
        "Inherit|Blue|Peach|Mint|Violet|Graphite"
    );
    menu!(
        "Look & feel",
        "homeTone",
        "Home palette",
        0,
        "Inherit|Blue|Peach|Mint|Violet|Graphite"
    );
    flag!("Look & feel", "followAccent", "Use palette accent", 1);
    // 0.3 controls are appended to keep both earlier preference schemas readable.
    menu!(
        "Folders",
        "folderWindow",
        "Open folders as",
        0,
        "Floating|Expanded"
    );
    menu!(
        "Folders",
        "folderScroll",
        "Folder scrolling",
        0,
        "Vertical|Horizontal"
    );
    numeric!("Folders", "folderRows", "Folder rows per page", 3, 2, 5);
    numeric!(
        "Folders",
        "folderRadius",
        "Folder corner radius (dp)",
        24,
        4,
        36
    );
    flag!("Folders", "folderTitle", "Show folder name", 1);
    flag!("Folders", "folderBottom", "Open near the bottom", 0);
    flag!("Dock", "dockLoop", "Loop dock pages", 1);
    flag!("Dock", "dockRemember", "Keep dock page after launch", 1);
    flag!("Dock", "dockAuto", "Hide dock after launch", 0);
    flag!("Look & feel", "reduce", "Reduce motion", 0);
    flag!("App drawer", "adaptiveDrawer", "Fit columns to screen", 1);
    flag!(
        "Home screen",
        "freeResize",
        "Resize beyond widget recommendations",
        1
    );
    // Append only. Older backup revisions use the number of saved keys as their schema.
    let s = "Motion & menus";
    menu!(
        s,
        "speed",
        "Animation speed",
        1,
        "Relaxed|Balanced|Fast|Instant"
    );
    menu!(
        s,
        "screenMotion",
        "Settings transitions",
        0,
        "Shared axis|Fade|Zoom|None"
    );
    menu!(
        s,
        "popupStyle",
        "App shortcuts menu",
        0,
        "Compact|Full|Icons only"
    );
    menu!(
        s,
        "popupColor",
        "Menu background",
        0,
        "Deep blue|Surface|Black|Accent"
    );
    numeric!(s, "popupRadius", "Menu corner radius (dp)", 16, 0, 32);
    flag!(s, "dividers", "Menu dividers", 1);
    flag!(s, "shortcutMenu", "Show app shortcuts", 1);
    flag!(s, "tapPop", "Press animation", 1);
    let s = "Home screen";
    menu!(
        s,
        "markerMode",
        "Page indicator visibility",
        0,
        "While paging|Always|After changing pages"
    );
    menu!(s, "markerColor", "Indicator color", 0, "White|Accent|Black");
    numeric!(s, "markerSize", "Indicator size (%)", 100, 70, 150);
    numeric!(s, "markerDelay", "Indicator timeout (ms)", 800, 200, 2000);
    let s = "Folders";
    flag!(s, "folderLabels", "Show app labels", 1);
    numeric!(s, "folderSize", "App icon size (dp)", 48, 28, 72);
    menu!(
        s,
        "folderColor",
        "Folder color",
        0,
        "Surface|Midnight|Ocean|Forest|Plum|Charcoal|Accent"
    );
    numeric!(s, "folderAlpha", "Preview opacity (%)", 85, 0, 100);
    numeric!(s, "folderPanel", "Window opacity (%)", 98, 50, 100);
    flag!(s, "folderOutline", "Outline preview", 0);
    flag!(s, "folderClip", "Clip icons to shape", 1);
    menu!(
        s,
        "folderMotion",
        "Folder animation",
        0,
        "From icon|Fade|Rise|None"
    );
    flag!(s, "folderRemember", "Remember position", 0);
    flag!(s, "folderCount", "Show app count on preview", 0);
    numeric!(s, "folderDim", "Dim wallpaper (%)", 38, 0, 85);
    menu!(
        "Motion & menus",
        "quickAction",
        "Compact menu action",
        0,
        "Add to folder|Widgets|Change icon|Swipe up action|Swipe down action"
    );
    menu!(
        "Look & feel",
        "feedback",
        "Haptic style",
        1,
        "Subtle|Balanced|Firm"
    );
    flag!("Home screen", "resizeBlur", "Blur widget while resizing", 1);
    // 0.7 motion controls are appended so every earlier backup remains a valid prefix.
    menu!("Motion & menus", "springStiffness", "Spring stiffness", 1, "Soft|Balanced|Firm");
    menu!("Motion & menus", "springDamping", "Spring damping", 1, "Light|Balanced|Strong");
    // Visual and resource policies are shared across launcher-owned surfaces.
    menu!("Performance", "performanceProfile", "Performance profile", 1, "Efficiency|Balanced|Fluid|Visual|Adaptive|Custom");
    menu!("Look & feel", "surfaceMode", "Overlay background", 0, "Solid|Transparent|Blur");
    numeric!("Look & feel", "surfaceOpacity", "Overlay opacity (%)", 88, 20, 100);
    numeric!("Look & feel", "blurRadius", "Background blur intensity", 18, 0, 40);
    menu!("Motion & menus", "hapticMode", "Haptic strength", 2, "Off|Subtle|Balanced|Strong");
    numeric!("Motion & menus", "gestureSensitivity", "Gesture sensitivity (%)", 100, 60, 160);
    numeric!("Motion & menus", "overscrollIntensity", "Overscroll intensity (%)", 100, 0, 200);
    numeric!("Motion & menus", "animationIntensity", "Animation intensity (%)", 100, 0, 150);
    out
});
pub fn limit(k: &str, v: i32) -> bool {
    SETTINGS
        .iter()
        .any(|d| d.key == k && v >= d.min && v <= d.max)
}
pub const GESTURES: &[(&str, &str, &str)] = &[
    ("up", "Swipe up", "!drawer"),
    ("down", "Swipe down", "!search"),
    ("double", "Double tap", "!settings"),
    ("pinch", "Pinch in", "!pages"),
    ("spread", "Pinch out", "!widgets"),
    ("twoUp", "Two fingers up", "!settings"),
    ("twoDown", "Two fingers down", "!wallpaper"),
    ("cw", "Rotate clockwise", "!next"),
    ("ccw", "Rotate counterclockwise", "!prev"),
    ("doubleUp", "Double tap + swipe up", "!voice"),
    ("doubleDown", "Double tap + swipe down", "!dock"),
    ("left", "Swipe left", "!next"),
    ("right", "Swipe right", "!prev"),
    ("home", "Home button on default page", "!default"),
];
pub const ACTIONS: &[(&str, &str)] = &[
    ("!drawer", "App drawer"),
    ("!search", "Search"),
    ("!settings", "Flow settings"),
    ("!pages", "Desktop previews"),
    ("!edit", "Edit home screen"),
    ("!style", "Style"),
    ("!camera", "Camera"),
    ("!default", "Default page"),
    ("!next", "Next page"),
    ("!prev", "Previous page"),
    ("!dock", "Toggle dock"),
    ("!status", "Toggle notification bar"),
    ("!voice", "Voice search"),
    ("!assist", "Assistant"),
    ("!widgets", "Widgets"),
    ("!wallpaper", "Wallpapers"),
    ("!system", "System settings"),
    ("!none", "No action"),
];
