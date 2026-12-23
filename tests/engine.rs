use flowrust::Engine;
use serde_json::{json, Value};
fn go(e: &mut Engine, v: Value) -> Value {
    let result = e.request(v);
    assert!(result.get("error").is_none(), "{result}");
    result
}
fn add(e: &mut Engine, key: &str, x: i32) -> Value {
    go(e, json!({"op":"add","key":key,"x":x}))["state"].clone()
}
#[test]
fn workspace_seed() {
    let e = &mut Engine::default();
    let s = go(
        e,
        json!({"op":"boot","seed":{"dock":["a","b","c","d","e"],"email":"m","market":"p","gallery":"g"}}),
    );
    assert_eq!(s["state"]["items"].as_array().unwrap().len(), 9);
    assert_eq!(s["state"]["items"][5]["x"], 8);
}
#[test]
fn folder_and_failed_drop() {
    let e = &mut Engine::default();
    add(e, "a", 0);
    add(e, "b", 0);
    let s = add(e, "c", 2);
    assert_eq!(s["items"][0]["members"], json!(["a", "b"]));
    assert!(e.request(json!({"op":"move","id":2,"page":7}))["error"].is_string());
    let data = go(e, json!({"op":"backup"}));
    let original: Value = serde_json::from_str(data["data"].as_str().unwrap()).unwrap();
    assert_eq!(s, original);
}
#[test]
fn reflow_without_loss() {
    let e = &mut Engine::default();
    go(
        e,
        json!({"op":"bulk","keys":(1..=51).map(|n|format!("app{n}")).collect::<Vec<_>>()}),
    );
    go(e, json!({"op":"set","key":"cols","value":3}));
    let s = go(e, json!({"op":"set","key":"rows","value":3}));
    assert_eq!(s["state"]["items"].as_array().unwrap().len(), 51);
    assert_eq!(s["state"]["pages"], 6);
}
#[test]
fn backup_roundtrip_and_reject_bad_coordinates() {
    let e = &mut Engine::default();
    let mut s = add(e, "時計", 0);
    let b = go(e, json!({"op":"backup"}));
    s["items"][0]["w"] = json!(2147483647);
    assert!(e.request(json!({"op":"restore","data":s.to_string()}))["error"].is_string());
    assert_eq!(go(e, json!({"op":"backup"})), b);
    assert_eq!(
        go(e, json!({"op":"restore","data":b["data"]}))["state"]["items"][0]["key"],
        "時計"
    );
}
#[test]
fn widget_rebinding() {
    let e = &mut Engine::default();
    add(e, "!widget:42", 0);
    let b = go(e, json!({"op":"backup"}));
    assert_eq!(
        go(e, json!({"op":"restore","data":b["data"]}))["state"]["items"][0]["key"],
        "!pending"
    );
}
#[test]
fn app_filter_and_sort() {
    let e = &mut Engine::default();
    go(
        e,
        json!({"op":"apps","apps":[{"key":"a","name":"Cloud Music"},{"key":"b","name":"Music"},{"key":"c","name":"Mustard"}]}),
    );
    assert_eq!(
        go(e, json!({"op":"query","q":"music"}))["keys"],
        json!(["b", "a"])
    );
    go(e, json!({"op":"hidden","keys":["a"]}));
    go(e, json!({"op":"used","key":"c","time":23}));
    assert_eq!(
        go(e, json!({"op":"query","sort":2}))["keys"],
        json!(["c", "b"])
    );
    assert_eq!(go(e, json!({"op":"query","q":"msc"}))["keys"], json!(["b"]));
}
#[test]
fn settings_and_gestures() {
    let e = &mut Engine::default();
    assert_eq!(
        go(e, json!({"op":"action","key":"up"}))["action"],
        "!drawer"
    );
    assert_eq!(go(e, json!({"op":"page","page":0,"delta":-1}))["page"], 1);
    go(e, json!({"op":"set","key":"theme","value":4}));
    assert_eq!(go(e, json!({"op":"night","hour":2}))["dark"], true);
    go(e, json!({"op":"set","key":"locked","value":1}));
    assert!(e.request(json!({"op":"remove","id":1}))["error"].is_string());
}
#[test]
fn grid_rounding_and_subgrid() {
    let e = &mut Engine::default();
    assert_eq!(go(e, json!({"op":"snap","col":1.0,"row":2.0}))["x"], 2);
    go(e, json!({"op":"set","key":"half","value":1}));
    let p = go(e, json!({"op":"snap","col":1.0,"row":2.0}));
    assert_eq!(p, json!({"x":1,"y":3}));
    add(e, "a", 1);
    add(e, "b", 3);
    let layout = go(e, json!({"op":"rectangles","width":723,"height":941}));
    assert_eq!(layout["1"][2], layout["2"][0]);
    assert_eq!(layout["1"][0], 72);
    assert_eq!(
        go(e, json!({"op":"snap","page":-1,"col":1.0,"row":2.0})),
        json!({"x":2,"y":0})
    );
}
#[test]
fn gesture_thresholds_and_rotation() {
    let e = &mut Engine::default();
    for (dx, dy, twice, g) in [
        (0, 0, true, "double"),
        (120, 40, false, "right"),
        (0, -60, true, "doubleUp"),
        (20, 20, false, ""),
        (20, -60, false, "up"),
    ] {
        assert_eq!(
            go(e, json!({"op":"motion","dx":dx,"dy":dy,"twice":twice}))["gesture"],
            g
        );
    }
    assert_eq!(
        go(
            e,
            json!({"op":"motion","multi":true,"turn":-355,"span":-99})
        )["gesture"],
        "pinch"
    );
    assert_eq!(
        go(
            e,
            json!({"op":"motion","multi":true,"turn":-315,"span":-99})
        )["gesture"],
        "cw"
    );
}
#[test]
fn icon_swipes_are_scoped() {
    let e = &mut Engine::default();
    go(
        e,
        json!({"op":"gesture","key":"up@pkg/app","title":"!voice"}),
    );
    assert_eq!(
        go(e, json!({"op":"action","app":"pkg/app","key":"up"}))["action"],
        "!voice"
    );
    assert_eq!(
        go(e, json!({"op":"action","app":"pkg/other","key":"up"}))["action"],
        "!drawer"
    );
}
#[test]
fn page_management_and_dock_reflow() {
    let e = &mut Engine::default();
    go(
        e,
        json!({"op":"boot","seed":{"dock":["a","b","c","d","e"]}}),
    );
    let s = go(e, json!({"op":"set","key":"slots","value":3}));
    assert_eq!(s["state"]["items"].as_array().unwrap().len(), 6);
    let s = go(e, json!({"op":"reorder","page":0,"value":1}));
    assert_eq!(s["state"]["default_page"], 1);
    let s = go(e, json!({"op":"deletePage","page":0}));
    assert_eq!(s["state"]["default_page"], 0);
}
#[test]
fn groups_and_renaming() {
    let e = &mut Engine::default();
    go(
        e,
        json!({"op":"apps","apps":[{"key":"x","name":"Mail"},{"key":"y","name":"Maps"}]}),
    );
    go(e, json!({"op":"name","key":"x","title":"Inbox"}));
    go(e, json!({"op":"group","title":"Work","keys":["x"]}));
    assert_eq!(
        go(e, json!({"op":"query","q":"inb","group":"Work"}))["keys"],
        json!(["x"])
    );
    go(e, json!({"op":"set","key":"keep","value":0}));
    assert_eq!(go(e, json!({"op":"query"}))["keys"], json!(["y"]));
}
#[test]
fn valid_schema_defaults() {
    let e = &mut Engine::default();
    let defs = go(e, json!({"op":"schema"}));
    println!("{} preferences", defs["settings"].as_array().unwrap().len());
    for d in defs["settings"].as_array().unwrap() {
        assert!(
            e.request(json!({"op":"set","key":d["key"],"value":d["max"].as_i64().unwrap()+1}))
                ["error"]
                .is_string()
        );
    }
}

#[test]
fn automatic_category_tabs_respect_hidden_and_custom_groups() {
    let e = &mut Engine::default();
    go(
        e,
        json!({"op":"apps","apps":[{"key":"x","name":"Photo","category":3},{"key":"y","name":"Music","category":1},{"key":"z","name":"Maps","category":6}]}),
    );
    go(e, json!({"op":"hidden","keys":["z"]}));
    go(e, json!({"op":"group","title":"Mine","keys":["x"]}));
    let s = go(e, json!({"op":"categories"}));
    assert_eq!(s["state"]["groups"], json!({"Mine":["x"],"Audio":["y"]}));
}

#[test]
fn v1_upgrade_keeps_layout_and_user_accent() {
    let e = &mut Engine::default();
    add(e, "dev.demo/Main", 2);
    let mut saved = go(e, json!({"op":"set","key":"accent","value":4}))["state"].clone();
    let defs = go(e, json!({"op":"schema"}))["settings"].clone();
    for d in defs.as_array().unwrap().iter().skip(69) {
        saved["prefs"]
            .as_object_mut()
            .unwrap()
            .remove(d["key"].as_str().unwrap());
    }
    for op in ["boot", "restore"] {
        let restored = go(e, json!({"op":op,"data":saved.to_string()}))["state"].clone();
        assert_eq!(restored["items"], saved["items"]);
        assert_eq!(restored["prefs"]["accent"], 4);
        assert_eq!(restored["prefs"]["followAccent"], 0);
        assert_eq!(restored["prefs"]["guides"], 1);
        assert_eq!(
            restored["prefs"].as_object().unwrap().len(),
            defs.as_array().unwrap().len()
        );
    }
    saved["prefs"].as_object_mut().unwrap().remove("cols");
    assert!(e.request(json!({"op":"restore","data":saved.to_string()}))["error"].is_string());
}
#[test]
fn dry_run_does_not_place_items() {
    let e = &mut Engine::default();
    add(e, "a", 0);
    let baseline = go(e, json!({"op":"backup"}));
    for (k, x, outcome) in [
        ("b", 0.5, "folder"),
        ("b", 2.5, "free"),
        ("a", 0.5, "blocked"),
    ] {
        let p = go(
            e,
            json!({"op":"preview","key":k,"col":x,"row":0.5,"w":1,"h":1}),
        );
        assert_eq!(p["kind"], outcome);
    }
    assert_eq!(baseline, go(e, json!({"op":"backup"})));
}
#[test]
fn widgets_grouped_by_app_and_filtered_by_profile() {
    let e = &mut Engine::default();
    let mut cmd = json!({"op":"widgetList","work":false,"items":[
    {"app":"Clock","name":"World","package":"clock","work":true},
    {"app":"Clock","name":"Small","package":"clock","work":false},
    {"app":"Clock","name":"Analog","package":"clock","work":false},
    {"app":"Flow","name":"Settings","package":"dev.flowrust","work":false,"shortcut":true},
    {"app":"Flow","name":"Time","package":"dev.flowrust","work":false}
    ]});
    assert_eq!(go(e, cmd.clone())["groups"], json!([[4, 3], [2, 1]]));
    cmd["q"] = json!("ANALOG");
    assert_eq!(go(e, cmd.clone())["groups"], json!([[2]]));
    cmd["q"] = json!("clo");
    cmd["work"] = json!(true);
    assert_eq!(go(e, cmd)["groups"], json!([[0]]));
}
#[test]
fn calculator_respects_precedence_and_invalid_input() {
    let e = &mut Engine::default();
    for (q, result) in [
        ("2+3×4", "14"),
        ("12 ÷ -3 − 1=", "-5"),
        ("0.1+0.2", "0.3"),
        ("10/2*3", "15"),
    ] {
        assert_eq!(go(e, json!({"op":"calculate","q":q}))["answer"], result);
    }
    for q in [
        "Maps",
        "1/0",
        "90",
        "-",
        "2+",
        "2.3.4+4",
        "NaN+1",
        &"1+".repeat(80),
    ] {
        assert!(go(e, json!({"op":"calculate","q":q}))
            .get("answer")
            .is_none());
    }
}
#[test]
fn theme_presets_preserve_apps_and_respect_overrides() {
    let e = &mut Engine::default();
    let desktop = add(e, "Mail", 4);
    for idx in 0..6 {
        let new = go(e, json!({"op":"preset","value":idx}));
        assert_eq!(desktop["items"], new["state"]["items"]);
        assert_eq!(new["state"]["prefs"]["palette"], idx);
    }
    assert_eq!(go(e, json!({"op":"palette","dark":true}))["base"], 0);
    go(e, json!({"op":"preset","value":0}));
    go(e, json!({"op":"set","key":"drawerTone","value":3}));
    assert_eq!(
        go(e, json!({"op":"palette","area":"drawer","dark":true}))["base"],
        0x10221f
    );
    assert_eq!(
        go(e, json!({"op":"palette","area":"settings","dark":true}))["base"],
        0x171a36
    );
    assert!(e.request(json!({"op":"preset","value":7}))["error"].is_string());
}
#[test]
fn rail_uses_visible_names_and_hides_filtered_initials() {
    let e = &mut Engine::default();
    let mut apps = (0..20)
        .map(|i| json!({"key":format!("app{i}"),"name":format!("Team {i}")}))
        .collect::<Vec<_>>();
    apps.push(json!({"key":"blocked","name":"Hidden"}));
    go(e, json!({"op":"apps","apps":apps}));
    go(e, json!({"op":"hidden","keys":["blocked"]}));
    go(e, json!({"op":"name","key":"app4","title":"Box"}));
    let r = go(e, json!({"op":"drawer","capacity":10,"sort":0}));
    assert_eq!(r["rail"], json!([["B", 0], ["T", 1]]));
    assert_eq!(r["range"], json!([0, 20]));
    assert_eq!(
        go(e, json!({"op":"drawer","q":"tea","capacity":10}))["rail"],
        json!([])
    );
}
#[test]
fn horizontal_drawer_wraps_and_bounds_the_last_page() {
    let e = &mut Engine::default();
    go(
        e,
        json!({"op":"apps","apps": (0..11).map(|i|json!({"key":format!("k{i}"),"name":format!("Item {i}")})).collect::<Vec<_>>() }),
    );
    go(e, json!({"op":"set","key":"style","value":1}));
    let r = go(e, json!({"op":"drawer","capacity":5,"index":-1}));
    assert_eq!(r["index"], 2);
    assert_eq!(r["pages"], 3);
    assert_eq!(r["range"], json!([10, 11]));
    assert_eq!(
        go(e, json!({"op":"drawer","capacity":5,"index":3}))["index"],
        0
    );
    go(e, json!({"op":"set","key":"cycle","value":0}));
    assert_eq!(
        go(e, json!({"op":"drawer","capacity":5,"index":3}))["index"],
        2
    );
    let empty = go(e, json!({"op":"drawer","capacity":0,"index":3,"q":"zzzz"}));
    assert_eq!(empty["range"], json!([0, 0]));
    assert_eq!(empty["pages"], 1);
}

#[test]
fn finder_includes_group_members_and_respects_hidden_and_empty_history() {
    let engine = &mut Engine::default();
    go(
        engine,
        json!({"op":"apps","apps":[
            {"key":"a","name":"Camera","updated":10},
            {"key":"b","name":"Calendar","updated":20},
            {"key":"c","name":"Mail","updated":30}
        ]}),
    );
    go(engine, json!({"op":"set","key":"keep","value":0}));
    go(engine, json!({"op":"group","title":"Work","keys":["a"]}));
    go(engine, json!({"op":"hidden","keys":["b"]}));
    assert_eq!(go(engine, json!({"op":"find","tab":0}))["keys"], json!([]));
    assert_eq!(
        go(engine, json!({"op":"find","tab":2}))["keys"],
        json!(["c", "a"])
    );
    assert_eq!(
        go(engine, json!({"op":"find","q":"ca"}))["keys"],
        json!(["a"])
    );
    go(engine, json!({"op":"used","key":"a","time":2}));
    assert_eq!(
        go(engine, json!({"op":"find","tab":1}))["keys"],
        json!(["a"])
    );
}

#[test]
fn v02_backup_preserves_preferences_and_migrates_dock_loop() {
    let engine = &mut Engine::default();
    add(engine, "photos", 2);
    let mut old = go(engine, json!({"op":"set","key":"docks","value":2}))["state"].clone();
    let schema = go(engine, json!({"op":"schema"}));
    for field in schema["settings"].as_array().unwrap().iter().skip(87) {
        old["prefs"]
            .as_object_mut()
            .unwrap()
            .remove(field["key"].as_str().unwrap());
    }
    let restored = go(engine, json!({"op":"boot","data":old.to_string()}));
    assert_eq!(restored["state"]["items"], old["items"]);
    assert_eq!(restored["state"]["prefs"]["dockLoop"], 1);
    assert_eq!(
        go(engine, json!({"op":"page","dock":true,"page":0,"delta":-1}))["page"],
        1
    );
    go(engine, json!({"op":"set","key":"dockLoop","value":0}));
    assert_eq!(
        go(engine, json!({"op":"page","dock":true,"page":0,"delta":-1}))["page"],
        0
    );
}

#[test]
fn versioned_snapshots_advance_only_on_committed_transactions() {
    let e = &mut Engine::default();
    let first = go(e, json!({"op":"snapshot"}));
    assert_eq!(first["snapshotVersion"], 1);
    assert_eq!(first["revision"], 0);
    go(e, json!({"op":"add","key":"app.one","x":0}));
    let second = go(e, json!({"op":"snapshot"}));
    assert_eq!(second["revision"], 1);
    assert_eq!(second["state"]["revision"], 1);
    assert!(e.request(json!({"op":"move","id":999,"page":0}))["error"].is_string());
    let third = go(e, json!({"op":"snapshot"}));
    assert_eq!(third["revision"], 1);
}

#[test]
fn legacy_state_without_revision_migrates_to_zero() {
    let e = &mut Engine::default();
    let mut state = go(e, json!({"op":"snapshot"}))["state"].clone();
    state.as_object_mut().unwrap().remove("revision");
    let restored = go(e, json!({"op":"restore","data":state.to_string()}));
    assert_eq!(restored["state"]["revision"], 1);
}

#[test]
fn read_projections_do_not_advance_state_revision() {
    let e = &mut Engine::default();
    go(e, json!({"op":"boot","seed":{"dock":["a","b"]}}));
    let before = go(e, json!({"op":"snapshot"}));
    let revision = before["revision"].as_u64().unwrap();
    go(e, json!({"op":"query","q":"a"}));
    go(e, json!({"op":"find","q":"a"}));
    go(e, json!({"op":"drawer","capacity":8,"index":0}));
    go(e, json!({"op":"drawerLayout","width":360,"label":13}));
    go(e, json!({"op":"rectangles","page":0,"width":360,"height":720}));
    go(e, json!({"op":"preview","page":0,"col":1,"row":1,"w":1,"h":1,"key":"c"}));
    go(e, json!({"op":"backup"}));
    let after = go(e, json!({"op":"snapshot"}));
    assert_eq!(after["revision"], revision);
    assert_eq!(after["state"], before["state"]);
}

#[test]
fn typed_delta_uses_revision_guard_and_existing_validation() {
    let e = &mut Engine::default();
    go(e, json!({"op":"add","key":"a","page":0,"x":0,"y":0}));
    let revision = go(e, json!({"op":"snapshot"}))["revision"].as_u64().unwrap();
    let moved = e.delta(1, 1, 0, 4, 2, 0, 0, revision);
    assert!(moved.get("error").is_none(), "{moved}");
    assert_eq!(moved["state"]["items"][0]["x"], 4);
    let stale = e.delta(1, 1, 0, 6, 2, 0, 0, revision);
    assert_eq!(stale["error"], "Layout changed; refresh and retry");
    assert_eq!(go(e, json!({"op":"snapshot"}))["state"]["items"][0]["x"], 4);
}

#[test]
fn typed_resize_delta_reuses_widget_collision_validation() {
    let e = &mut Engine::default();
    go(e, json!({"op":"add","key":"!clock","page":0,"x":0,"y":0,"w":2,"h":2}));
    go(e, json!({"op":"add","key":"app","page":0,"x":8,"y":0}));
    let revision = go(e, json!({"op":"snapshot"}))["revision"].as_u64().unwrap();
    let resized = e.delta(2, 1, 0, 0, 0, 3, 2, revision);
    assert!(resized.get("error").is_none(), "{resized}");
    assert_eq!(resized["state"]["items"][0]["w"], 3);
    let revision = resized["revision"].as_u64().unwrap();
    let rejected = e.delta(2, 1, 0, 0, 0, 99, 2, revision);
    assert!(rejected["error"].is_string());
    assert_eq!(go(e, json!({"op":"snapshot"}))["state"]["items"][0]["w"], 3);
}

#[test]
fn engine_supports_shared_read_lock_requirements() {
    fn assert_send_sync<T: Send + Sync>() {}
    assert_send_sync::<Engine>();
}


#[test]
fn typed_delta_rejects_unsupported_codes_without_mutation() {
    let e = &mut Engine::default();
    go(e, json!({"op":"add","key":"a","page":0,"x":0,"y":0}));
    let before = go(e, json!({"op":"snapshot"}));
    let revision = before["revision"].as_u64().unwrap();
    let rejected = e.delta(99, 1, 0, 4, 2, 1, 1, revision);
    assert_eq!(rejected["error"], "Unsupported delta operation");
    let after = go(e, json!({"op":"snapshot"}));
    assert_eq!(after["revision"], before["revision"]);
    assert_eq!(after["state"], before["state"]);
}
