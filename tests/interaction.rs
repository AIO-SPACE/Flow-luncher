use flowrust::Engine;
use serde_json::{json, Value};

fn send(e: &mut Engine, r: Value) -> Value {
    let out = e.request(r);
    assert!(out.get("error").is_none(), "{out}");
    out
}
fn widget() -> Engine {
    let mut e = Engine::default();
    send(
        &mut e,
        json!({"op":"add","key":"!clock","page":0,"x":2,"y":2,"w":2,"h":2}),
    );
    e
}
fn snapshot(e: &mut Engine) -> Value {
    serde_json::from_str(send(e, json!({"op":"backup"}))["data"].as_str().unwrap()).unwrap()
}

#[test]
fn actual_previous_android_layout() {
    let data = include_str!("fixtures/phone03.json");
    let old: Value = serde_json::from_str(data).unwrap();
    assert_eq!(old["prefs"].as_object().unwrap().len(), 97);
    for op in ["boot", "restore"] {
        let s = send(&mut Engine::default(), json!({"op":op,"data":data}))["state"].clone();
        assert_eq!(s["prefs"]["pull"], 0);
        assert_eq!(s["prefs"]["adaptiveDrawer"], 1);
        assert_eq!(s["prefs"]["letters"], 0);
        assert_eq!(s["prefs"]["tabs"], 2);
        assert_eq!(s["prefs"]["drawerSize"], 51);
        for key in [
            "groups",
            "gestures",
            "pages",
            "default_page",
            "names",
            "hidden",
        ] {
            assert_eq!(old[key], s[key]);
        }
        for (n, i) in old["items"].as_array().unwrap().iter().enumerate() {
            for (k, v) in i.as_object().unwrap() {
                assert_eq!(&s["items"][n][k], v);
            }
        }
    }
}

#[test]
fn old_custom_columns_and_tabs() {
    let mut old: Value = serde_json::from_str(include_str!("fixtures/phone03.json")).unwrap();
    old["prefs"]["drawerCols"] = json!(6);
    old["prefs"]["drawerSize"] = json!(43);
    old["prefs"]["tabs"] = json!(1);
    old["groups"] = json!({"games":["a","b"]});
    let e = &mut Engine::default();
    let migrated = send(e, json!({"op":"restore","data":old.to_string()}));
    assert_eq!(migrated["state"]["prefs"]["adaptiveDrawer"], 0);
    assert_eq!(migrated["state"]["groups"], old["groups"]);
    assert_eq!(migrated["state"]["prefs"]["tabs"], 1);
    assert_eq!(
        send(e, json!({"op":"drawerLayout","width":360,"label":13}))["columns"],
        6
    );
}
#[test]
fn columns_keep_icon_inside_the_cell() {
    let e = &mut Engine::default();
    for (width, cols) in [
        (320, 4),
        (360, 5),
        (384, 5),
        (412, 5),
        (428, 5),
        (432, 6),
        (610, 8),
    ] {
        let d = send(e, json!({"op":"drawerLayout","width":width,"label":13}));
        assert_eq!(d["columns"], cols);
        assert_eq!(d["row"], 102);
    }
    for w in (225..900).step_by(7) {
        for font in [12, 17, 21, 27] {
            let d = send(
                e,
                json!({"op":"drawerLayout","width":w,"label":font,"rail":true}),
            );
            assert!((d["icon"].as_i64().unwrap() + 6) * d["columns"].as_i64().unwrap() <= w - 32);
        }
    }
}
#[test]
fn pull_distinguishes_short_drag_flick_and_reversal() {
    for (distance, velocity, close) in [
        (14, 970, false),
        (21, 558, true),
        (62, 320, false),
        (88, 0, true),
        (103, -900, false),
    ] {
        assert_eq!(
            send(
                &mut Engine::default(),
                json!({"op":"endPull","height":800,"distance":distance,"velocity":velocity})
            )["close"],
            close
        );
    }
}
#[test]
fn handle_keeps_opposite_edge_fixed() {
    let mut e = widget();
    let old = snapshot(&mut e);
    for (edge, dx, dy, x, y, w, h) in [
        ("left", -1, 0, 0, 2, 3, 2),
        ("right", 1, 0, 2, 2, 3, 2),
        ("top", 0, -1, 2, 0, 2, 3),
        ("bottom", 0, 1, 2, 2, 2, 3),
        ("left", 1, 0, 4, 2, 1, 2),
        ("top", 0, 1, 2, 4, 2, 1),
        ("bottom", 0, -7, 2, 2, 2, 1),
        ("right", -2, 0, 2, 2, 1, 2),
        ("move", 1, 1, 4, 4, 2, 2),
    ] {
        let result = send(
            &mut e,
            json!({"op":"adjust","id":1,"edge":edge,"dx":dx,"dy":dy}),
        );
        assert_eq!(
            [&result["x"], &result["y"], &result["w"], &result["h"]],
            [&json!(x), &json!(y), &json!(w), &json!(h)]
        );
    }
    assert_eq!(snapshot(&mut e), old);
}
#[test]
fn collision_commits_only_last_free_span() {
    let e = &mut widget();
    send(e, json!({"op":"add","key":"app","x":8,"y":2}));
    let r = send(e, json!({"op":"adjust","id":1,"edge":"right","dx":9}));
    assert_eq!(r["w"], 3);
    assert_eq!(r["blocked"], true);
    assert!(e.request(json!({"op":"resize","id":1,"x":2,"y":2,"w":4,"h":2}))["error"].is_string());
    assert_eq!(snapshot(e)["items"][0]["w"], 2);
    let saved = send(
        e,
        json!({"op":"resize","id":1,"x":r["x"],"y":r["y"],"w":r["w"],"h":r["h"]}),
    );
    assert_eq!(saved["state"]["items"][0]["w"], 3);
    assert_eq!(saved["state"]["items"][1]["key"], "app");
}
#[test]
fn subgrid_and_provider_bounds() {
    let e = &mut widget();
    send(e, json!({"op":"set","key":"half","value":1}));
    let first = send(
        e,
        json!({"op":"adjust","id":1,"edge":"move","dx":-1,"dy":1}),
    );
    assert_eq!(first["x"], 1);
    assert_eq!(first["y"], 3);
    let second = send(
        e,
        json!({"op":"adjust","id":1,"start":first,"edge":"right","dx":7,"maxW":3}),
    );
    assert_eq!(second["w"], 3);
    assert_eq!(second["x"], 1);
    assert_eq!(
        send(
            e,
            json!({"op":"adjust","id":1,"start":second,"edge":"left","dx":2,"minW":2})
        )["w"],
        2
    );
}
#[test]
fn style_survives_restore_and_respects_lock() {
    let e = &mut widget();
    send(
        e,
        json!({"op":"widgetStyle","id":1,"inset":2,"tint":-12345}),
    );
    let old = snapshot(e);
    let restored = send(e, json!({"op":"restore","data":old.to_string()}));
    assert_eq!(restored["state"]["items"][0]["inset"], 2);
    assert_eq!(restored["state"]["items"][0]["tint"], -12345);
    assert!(e.request(json!({"op":"widgetStyle","id":1,"inset":4}))["error"].is_string());
    send(e, json!({"op":"set","key":"locked","value":1}));
    for op in ["widgetStyle", "adjust", "resize", "remove"] {
        assert!(
            e.request(json!({"op":op,"id":1,"edge":"right","w":3,"h":3,"inset":1}))["error"]
                .is_string()
        );
    }
    assert_eq!(snapshot(e)["items"], old["items"]);
}

#[test]
fn reconnect_preserves_the_frame_and_customizations() {
    let e = &mut Engine::default();
    send(
        e,
        json!({"op":"add","key":"!widget:18","page":1,"provider":"tools/Clock","title":"Clock","w":2,"h":2,"x":4,"y":2}),
    );
    send(e, json!({"op":"rename","id":1,"title":"Home time"}));
    send(
        e,
        json!({"op":"widgetStyle","id":1,"inset":3,"tint":-989191}),
    );
    let old = snapshot(e);
    assert_eq!(old["items"][0]["key"], "!pending");
    send(e, json!({"op":"restore","data":old.to_string()}));
    let out = send(
        e,
        json!({"op":"bind","id":1,"key":"!widget:51","provider":"tools/Clock","title":"Clock"}),
    );
    assert_eq!(out["state"]["items"][0]["key"], "!widget:51");
    assert_eq!(snapshot(e), old);
}

#[test]
fn overlap_preserves_widget_stack_and_stops_at_icons() {
    let e = &mut widget();
    send(e, json!({"op":"set","key":"overlap","value":1}));
    send(e, json!({"op":"add","key":"!battery","x":6,"y":2}));
    send(e, json!({"op":"add","key":"browser","x":8,"y":2}));
    let r = send(e, json!({"op":"adjust","edge":"right","id":1,"dx":2}));
    assert_eq!(r["w"], 3);
    assert_eq!(r["blocked"], true);
    send(e, json!({"op":"resize","id":1,"w":3,"h":2}));
    assert_eq!(snapshot(e)["items"][0]["id"], 1);
    send(e, json!({"op":"front","id":1}));
    assert_eq!(snapshot(e)["items"][2]["id"], 1);
}

#[test]
fn all_handles_stay_in_bounds_after_repeated_adjustments() {
    let e = &mut widget();
    let initial = snapshot(e);
    let mut draft = initial["items"][0].clone();
    for n in 0..300 {
        let edge = ["left", "top", "right", "bottom", "move"][n % 5];
        draft = send(
            e,
            json!({"op":"adjust","id":1,"edge":edge,"start":draft,"dx":(n as i32*47%29)-14,"dy":(n as i32*37%23)-11}),
        );
        for (origin, span) in [("x", "w"), ("y", "h")] {
            let x = draft[origin].as_i64().unwrap();
            let w = draft[span].as_i64().unwrap();
            assert!(x >= 0 && w >= 1 && x % 2 == 0 && x + 2 * w <= 10);
        }
    }
    assert_eq!(snapshot(e), initial);
}
