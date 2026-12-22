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
    prefs.remove("feedback");
    prefs.remove("resizeBlur");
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
