use flowrust::Engine;
use serde_json::{json, Value};
fn ok(e: &mut Engine, r: Value) -> Value {
    let value = e.request(r);
    assert!(value.get("error").is_none(), "{value}");
    value
}
fn state(e: &mut Engine) -> Value {
    serde_json::from_str(ok(e, json!({"op":"backup"}))["data"].as_str().unwrap()).unwrap()
}
#[test]
fn auto_folder_reflows_from_available_space_instead_of_manual_controls() {
    let e = &mut Engine::default();
    for count in [1, 2, 3, 4, 7, 11, 28, 91, 1200, 4096] {
        for width in [220, 320, 330, 410, 570, 860] {
            for height in [180, 350, 720, 1180] {
                for horizontal in [false, true] {
                    let spec = ok(
                        e,
                        json!({"op":"folderLayout","width":width,"height":height,"icon":48,"label":23,"count":count,"horizontal":horizontal}),
                    );
                    let (cols, rows) = (
                        spec["cols"].as_i64().unwrap(),
                        spec["rows"].as_i64().unwrap(),
                    );
                    assert!(cols >= 1 && rows >= 1);
                    assert!(
                        spec["width"].as_i64().unwrap() <= width
                            && spec["height"].as_i64().unwrap() <= height
                    );
                    assert!(spec["pitch"].as_i64().unwrap() * rows + 74 <= height);
                    assert!(
                        !spec["footer"].as_bool().unwrap() || horizontal && cols * rows < count
                    );
                    if width == 330 && height == 720 && count == 3 {
                        assert_eq!((cols, rows), (3, 1));
                    }
                    if width == 330 && height == 720 && count >= 91 {
                        assert_eq!(cols, 5);
                    }
                }
            }
        }
    }
}
#[test]
fn large_folder_persists_and_can_extract_to_the_dock() {
    let e = &mut Engine::default();
    let members: Vec<_> = (0..1100).map(|n| format!("activity{n}")).collect();
    ok(e, json!({"op":"newFolder","keys":members,"page":0}));
    let saved = state(e);
    let fresh = &mut Engine::default();
    ok(fresh, json!({"op":"boot","data":saved.to_string()}));
    ok(
        fresh,
        json!({"op":"extract","id":1,"key":"activity800","page":-1,"x":2,"y":0}),
    );
    let now = state(fresh);
    assert_eq!(now["items"][0]["members"].as_array().unwrap().len(), 1099);
    assert_eq!(now["items"][1]["key"], "activity800");
    assert_eq!(now["items"][1]["page"], -1);
}
#[test]
fn invalid_drops_preserve_folder_and_last_member_leaves_cleanly() {
    let e = &mut Engine::default();
    ok(e, json!({"op":"newFolder","keys":["x"],"page":0}));
    let before = state(e);
    for x in [0, 200] {
        let result = e.request(json!({"op":"extract","id":1,"key":"x","page":0,"x":x,"y":0}));
        assert!(result.get("error").is_some());
        assert_eq!(before, state(e));
    }
    ok(
        e,
        json!({"op":"extract","id":1,"key":"x","page":0,"x":2,"y":0}),
    );
    assert_eq!(state(e)["items"][0]["key"], "x");
    assert_eq!(state(e)["items"].as_array().unwrap().len(), 1);
}
#[test]
fn global_palette_updates_both_surfaces_and_override_is_still_available() {
    let e = &mut Engine::default();
    for k in ["drawerTone", "homeTone"] {
        ok(e, json!({"op":"set","key":k,"value":1}));
    }
    ok(e, json!({"op":"set","key":"palette","value":3}));
    for area in ["home", "drawer", "settings"] {
        assert_eq!(
            ok(e, json!({"op":"palette","area":area,"dark":true}))["base"],
            0x10221f
        );
    }
    ok(e, json!({"op":"set","key":"drawerTone","value":4}));
    assert_eq!(
        ok(e, json!({"op":"palette","area":"drawer","dark":true}))["base"],
        0x21192f
    );
}
#[test]
fn version_five_in_place_boot_retains_layout_and_migrates_blue_drawer() {
    let e = &mut Engine::default();
    ok(e, json!({"op":"newFolder","keys":["a","b","c"]}));
    let mut prev = state(e);
    let prefs = prev["prefs"].as_object_mut().unwrap();
    for key in [
        "feedback", "resizeBlur", "springStiffness", "springDamping",
        "performanceProfile", "surfaceMode", "surfaceOpacity", "blurRadius", "hapticMode",
        "gestureSensitivity", "overscrollIntensity", "animationIntensity",
    ] {
        prefs.remove(key);
    }
    prefs.insert("drawerTone".to_string(), json!(1));
    prefs.insert("palette".to_string(), json!(3));
    assert_eq!(prefs.len(), 123);
    let new = ok(
        &mut Engine::default(),
        json!({"op":"boot","data":prev.to_string()}),
    );
    assert_eq!(new["state"]["prefs"]["drawerTone"], 0);
    assert_eq!(new["state"]["items"], prev["items"]);
    assert_eq!(new["state"]["prefs"]["resizeBlur"], 1);
    assert_eq!(new["state"]["prefs"]["feedback"], 1);
}
#[test]
fn spring_tuning_controls_are_exposed_and_range_checked() {
    let e = &mut Engine::default();
    let schema = ok(e, json!({"op":"schema"}));
    let settings = schema["settings"].as_array().unwrap();
    for (key, expected) in [
        ("springStiffness", vec!["Soft", "Balanced", "Firm"]),
        ("springDamping", vec!["Light", "Balanced", "Strong"]),
    ] {
        let item = settings.iter().find(|d| d["key"] == key).unwrap();
        let actual: Vec<_> = item["options"].as_array().unwrap()
            .iter().map(|v| v.as_str().unwrap()).collect();
        assert_eq!(actual, expected);
    }
    ok(e, json!({"op":"set","key":"springStiffness","value":2}));
    ok(e, json!({"op":"set","key":"springDamping","value":0}));
    assert!(e.request(json!({"op":"set","key":"springDamping","value":3}))
        .get("error").is_some());
}

#[test]
fn version_six_backup_migrates_appended_motion_controls() {
    let source = &mut Engine::default();
    ok(source, json!({"op":"newFolder","keys":["a","b"]}));
    let mut previous = state(source);
    let prefs = previous["prefs"].as_object_mut().unwrap();
    for key in [
        "springStiffness", "springDamping", "performanceProfile", "surfaceMode",
        "surfaceOpacity", "blurRadius", "hapticMode", "gestureSensitivity",
        "overscrollIntensity", "animationIntensity",
    ] {
        prefs.remove(key);
    }
    assert_eq!(prefs.len(), 125);

    let restored = ok(
        &mut Engine::default(),
        json!({"op":"boot","data":previous.to_string()}),
    );
    assert_eq!(restored["state"]["items"], previous["items"]);
    assert_eq!(restored["state"]["prefs"]["springStiffness"], 1);
    assert_eq!(restored["state"]["prefs"]["springDamping"], 1);
    assert_eq!(restored["state"]["prefs"]["performanceProfile"], 1);
    assert_eq!(restored["state"]["prefs"]["surfaceMode"], 0);
    assert_eq!(restored["state"]["prefs"]["hapticMode"], 2);
    assert_eq!(restored["state"]["prefs"]["gestureSensitivity"], 100);
    assert_eq!(restored["state"]["prefs"]["overscrollIntensity"], 100);
    assert_eq!(restored["state"]["prefs"]["animationIntensity"], 100);
}

#[test]
fn visual_and_performance_controls_are_versioned_and_range_checked() {
    let e = &mut Engine::default();
    let schema = ok(e, json!({"op":"schema"}));
    for (key, maximum) in [
        ("performanceProfile", 5),
        ("surfaceMode", 2),
        ("blurRadius", 40),
        ("hapticMode", 3),
        ("gestureSensitivity", 160),
        ("overscrollIntensity", 200),
        ("animationIntensity", 150),
    ] {
        let setting = schema["settings"].as_array().unwrap()
            .iter().find(|d| d["key"] == key).unwrap();
        assert_eq!(setting["max"].as_i64().unwrap(), maximum);
        ok(e, json!({"op":"set","key":key,"value":maximum}));
        assert!(e.request(json!({"op":"set","key":key,"value":maximum + 1})).get("error").is_some());
    }
    ok(e, json!({"op":"set","key":"surfaceOpacity","value":64}));
    ok(e, json!({"op":"set","key":"performanceProfile","value":4}));
}

#[test]
fn corner_resize_respects_provider_and_obstacles_independently() {
    let e = &mut Engine::default();
    ok(
        e,
        json!({"op":"add","key":"!clock","x":0,"y":0,"w":2,"h":2,"page":0}),
    );
    ok(e, json!({"op":"add","key":"icon","x":6,"y":0,"page":0}));
    let old = state(e);
    for (dx, dy, w, h) in [(1, 1, 3, 3), (2, 2, 3, 4), (-2, -1, 1, 2), (0, 8, 2, 4)] {
        let trial = ok(
            e,
            json!({"op":"adjust","id":1,"edge":"corner","dx":dx,"dy":dy,"minW":1,"minH":2,"maxH":4}),
        );
        assert_eq!(trial["w"], w);
        assert_eq!(trial["h"], h);
        assert_eq!(trial["x"], 0);
        assert_eq!(trial["y"], 0);
        assert_eq!(trial["blocked"], dx + 2 != w || dy + 2 != h);
        assert_eq!(old, state(e));
    }
}


#[test]
fn batch_mutations_commit_once_and_reject_invalid_or_stale_transactions() {
    let e = &mut Engine::default();
    let before = ok(e, json!({"op":"snapshot"}));
    assert_eq!(before["revision"], 0);

    let committed = ok(
        e,
        json!({
            "op":"batch",
            "expectedRevision":0,
            "operations":[
                {"op":"set","key":"surfaceOpacity","value":61},
                {"op":"set","key":"animationIntensity","value":125}
            ]
        }),
    );
    assert_eq!(committed["committed"], 2);
    assert_eq!(committed["revision"], 1);
    assert_eq!(committed["state"]["revision"], 1);
    assert_eq!(committed["state"]["prefs"]["surfaceOpacity"], 61);
    assert_eq!(committed["state"]["prefs"]["animationIntensity"], 125);

    let committed_state = state(e);
    let failed = e.request(json!({
        "op":"batch",
        "expectedRevision":1,
        "operations":[
            {"op":"set","key":"surfaceOpacity","value":72},
            {"op":"set","key":"springDamping","value":99}
        ]
    }));
    assert!(failed.get("error").is_some());
    assert_eq!(state(e), committed_state, "failed batch must roll back all earlier edits");

    let stale = e.request(json!({
        "op":"batch",
        "expectedRevision":0,
        "operations":[{"op":"set","key":"surfaceOpacity","value":20}]
    }));
    assert!(stale.get("error").is_some());
    assert_eq!(state(e), committed_state);

    let nested = e.request(json!({
        "op":"batch",
        "expectedRevision":1,
        "operations":[{"op":"batch","operations":[{"op":"set","key":"surfaceOpacity","value":20}]}]
    }));
    assert!(nested.get("error").is_some());
    assert_eq!(state(e), committed_state);
}


#[test]
fn stateless_page_target_respects_loop_and_bounds_without_state() {
    let mut engine = Engine::default();
    let wrapped = engine.request(json!({
        "op":"page", "page":0, "delta":-1, "dock":false,
        "pages":4, "docks":3, "loop":1, "dockLoop":0
    }));
    assert_eq!(wrapped["page"], 3);

    let clamped = engine.request(json!({
        "op":"page", "page":3, "delta":1, "dock":false,
        "pages":4, "docks":3, "loop":0, "dockLoop":1
    }));
    assert_eq!(clamped["page"], 3);

    let dock_wrapped = engine.request(json!({
        "op":"page", "page":0, "delta":-1, "dock":true,
        "pages":4, "docks":3, "loop":0, "dockLoop":1
    }));
    assert_eq!(dock_wrapped["page"], 2);
}


#[test]
fn stateless_action_night_and_palette_use_supplied_settings() {
    let mut engine = Engine::default();
    let specific = engine.request(json!({
        "op":"action", "key":"left", "generic":"!next", "specific":"!open:demo"
    }));
    assert_eq!(specific["action"], "!open:demo");
    let fallback = engine.request(json!({
        "op":"action", "key":"left", "generic":"!next", "specific":""
    }));
    assert_eq!(fallback["action"], "!next");
    let absent = engine.request(json!({"op":"action", "key":"unbound", "specific":"", "generic":""}));
    assert_eq!(absent["action"], "!none");

    let overnight = engine.request(json!({
        "op":"night", "theme":4, "start":20, "end":6, "hour":23, "system":false
    }));
    assert_eq!(overnight["dark"], true);
    let daytime = engine.request(json!({
        "op":"night", "theme":4, "start":20, "end":6, "hour":12, "system":true
    }));
    assert_eq!(daytime["dark"], false);

    let custom = engine.request(json!({
        "op":"palette", "area":"home", "dark":false, "palette":0,
        "homeTone":0, "drawerTone":0, "theme":3, "dynamic":true,
        "base":0x123456, "raised":0x234567, "accent":0x345678,
        "deep":0x456789, "selected":0x56789a
    }));
    assert_eq!(custom["base"], 0);
    assert_eq!(custom["accent"], 0x345678);
}

#[test]
fn uninstall_prunes_workspace_folder_and_all_app_specific_references_atomically() {
    let e = &mut Engine::default();
    let package = "com.example.removed";
    let app = format!("{package}/.MainActivity");
    let widget_provider = format!("{package}/.WidgetProvider");

    ok(e, json!({"op":"newFolder","keys":[app,"com.example.keep/.MainActivity"],"page":0}));
    ok(e, json!({
        "op":"add","key":format!("{package}/.SecondActivity"),
        "page":0,"x":8,"y":0
    }));
    ok(e, json!({
        "op":"add","key":"!widget:17","provider":widget_provider,
        "page":0,"x":0,"y":6,"w":2,"h":2
    }));
    ok(e, json!({"op":"hidden","keys":[app,"com.example.keep/.MainActivity"]}));
    ok(e, json!({"op":"name","key":app,"title":"Old label"}));
    ok(e, json!({"op":"icon","key":app,"title":"old-icon"}));
    ok(e, json!({
        "op":"group","title":"Removed apps",
        "keys":[app,"com.example.keep/.MainActivity"]
    }));
    ok(e, json!({"op":"gesture","key":format!("up@{app}"),"title":"!settings"}));
    ok(e, json!({"op":"used","key":app,"time":123}));

    let revision = state(e)["revision"].as_u64().unwrap();
    let pruned = ok(e, json!({"op":"prunePackage","package":package}));
    assert_eq!(pruned["removedItems"], 2);
    assert_eq!(pruned["removedHidden"], 1);
    assert_eq!(pruned["removedNames"], 1);
    assert_eq!(pruned["removedIcons"], 1);
    assert_eq!(pruned["removedUsage"], 1);

    let after = state(e);
    assert_eq!(after["revision"].as_u64().unwrap(), revision + 1);
    let items = after["items"].as_array().unwrap();
    assert_eq!(items.len(), 1);
    assert_eq!(items[0]["key"], "!folder");
    assert_eq!(items[0]["members"], json!(["com.example.keep/.MainActivity"]));
    assert_eq!(after["hidden"], json!(["com.example.keep/.MainActivity"]));
    assert!(after["names"].get(app.as_str()).is_none());
    assert!(after["icons"].get(app.as_str()).is_none());
    assert!(after["usage"].get(app.as_str()).is_none());
    assert!(after["groups"].get("Removed apps").is_none());
    let gesture_key = format!("up@{app}");
    assert!(after["gestures"].get(gesture_key.as_str()).is_none());
}

#[test]
fn invalid_package_prune_is_rejected_without_changing_state() {
    let e = &mut Engine::default();
    ok(e, json!({"op":"add","key":"com.example/.Main","page":0,"x":0,"y":0}));
    let before = state(e);
    let long_package = "x".repeat(256);
    for package in ["", "com.example/class", long_package.as_str()] {
        let result = e.request(json!({"op":"prunePackage","package":package}));
        assert!(result.get("error").is_some());
        assert_eq!(state(e), before);
    }
}

#[test]
fn fresh_install_seed_can_finish_after_catalog_scan_without_duplicates() {
    let e = &mut Engine::default();
    let empty = json!({"dock":[],"email":"","gallery":"","market":""});
    let booted = ok(e, json!({"op":"boot","data":"","seed":empty}));
    assert_eq!(booted["state"]["items"].as_array().unwrap().len(), 1);
    assert_eq!(booted["state"]["items"][0]["key"], "!settings");

    let seed = json!({
        "dock":["com.phone/.Dialer","com.msg/.Compose","com.map/.Map","com.web/.Browser","com.cam/.Camera"],
        "email":"com.mail/.Inbox",
        "gallery":"com.gallery/.Main",
        "market":"com.store/.Main"
    });
    ok(e, json!({"op":"seed","seed":seed}));
    let once = state(e);
    ok(e, json!({"op":"seed","seed":seed}));
    let twice = state(e);
    assert_eq!(once["items"], twice["items"]);
    assert_eq!(twice["items"].as_array().unwrap().len(), 9);
    assert_eq!(twice["revision"].as_u64().unwrap(), once["revision"].as_u64().unwrap() + 1);
}
