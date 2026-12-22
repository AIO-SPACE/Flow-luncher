use flowrust::Engine;
use serde_json::{json, Value};

fn call(e: &mut Engine, cmd: Value) -> Value {
    let out = e.request(cmd);
    assert!(out.get("error").is_none(), "{out}");
    out
}
fn folder(e: &mut Engine) -> Value {
    call(
        e,
        json!({"op":"newFolder","title":"Travel","keys":["map","train","bus"],"page":1}),
    )
}
fn backup(e: &mut Engine) -> Value {
    serde_json::from_str(call(e, json!({"op":"backup"}))["data"].as_str().unwrap()).unwrap()
}
#[test]
fn folder_order_and_override_persist_independently() {
    let e = &mut Engine::default();
    let id = folder(e)["id"].clone();
    call(e, json!({"op":"reorderMember","id":id,"key":"bus","to":0}));
    call(
        e,
        json!({"op":"folderStyle","id":id,"key":"preview","value":6}),
    );
    call(e, json!({"op":"set","key":"preview","value":5}));
    let saved = backup(e);
    let s = call(
        &mut Engine::default(),
        json!({"op":"restore","data":saved.to_string()}),
    );
    assert_eq!(s["state"], saved);
    assert_eq!(
        s["state"]["items"][0]["members"],
        json!(["bus", "map", "train"])
    );
    assert_eq!(s["state"]["items"][0]["folder"]["preview"], 6);
    assert_eq!(s["state"]["prefs"]["preview"], 5);
    let result = call(
        e,
        json!({"op":"folderStyle","id":id,"key":"preview","inherit":true}),
    );
    assert!(result["state"]["items"][0].get("folder").is_none());
}
#[test]
fn folder_edits_reject_invalid_and_duplicate_members() {
    let e = &mut Engine::default();
    folder(e);
    let before = backup(e);
    for cmd in [
        json!({"op":"members","id":1,"keys":["a","a"]}),
        json!({"op":"members","id":1,"keys":["!folder"]}),
        json!({"op":"reorderMember","id":1,"key":"map","to":3}),
        json!({"op":"extract","id":1,"key":"unknown"}),
        json!({"op":"folderStyle","id":1,"key":"folderCols","value":9}),
        json!({"op":"folderStyle","id":1,"key":"locked","value":1}),
        json!({"op":"mergeFolders","id":1,"target":1}),
        json!({"op":"newFolder","keys":[]}),
    ] {
        assert!(e.request(cmd)["error"].is_string());
        assert_eq!(before, backup(e));
    }
}
#[test]
fn merging_preserves_destination_then_extract_and_unpack() {
    let e = &mut Engine::default();
    folder(e);
    call(
        e,
        json!({"op":"newFolder","keys":["rail","map"],"page":0,"title":"Go"}),
    );
    let merged = call(e, json!({"op":"mergeFolders","id":1,"target":2}));
    assert_eq!(
        merged["state"]["items"][0]["members"],
        json!(["rail", "map", "train", "bus"])
    );
    assert_eq!(merged["state"]["items"][0]["title"], "Go");
    let extract = call(e, json!({"op":"extract","id":2,"key":"map","page":1}));
    assert_eq!(extract["state"]["items"][1]["key"], "map");
    assert_eq!(extract["page"], 1);
    let unfolded = call(e, json!({"op":"unpack","id":2}));
    let items = unfolded["state"]["items"].as_array().unwrap();
    assert_eq!(items.len(), 4);
    assert_eq!(items.iter().find(|i| i["id"] == 2).unwrap()["key"], "rail");
    assert!(items.iter().all(|i| i["members"] == json!([])));
}
#[test]
fn locked_layout_cannot_be_modified_through_folder_actions() {
    let e = &mut Engine::default();
    folder(e);
    call(e, json!({"op":"set","key":"locked","value":1}));
    for op in [
        "newFolder",
        "reorderMember",
        "members",
        "extract",
        "unpack",
        "mergeFolders",
        "folderStyle",
    ] {
        assert_eq!(
            e.request(json!({"op":op,"id":1}))["error"],
            "Home screen is locked"
        );
    }
}
#[test]
fn no_room_for_unpack_rolls_back_entire_transaction() {
    let e = &mut Engine::default();
    for key in ["cols", "rows"] {
        call(e, json!({"op":"set","key":key,"value":3}));
    }
    folder(e);
    let keys = (1..=215).map(|i| format!("app{i}")).collect::<Vec<_>>();
    call(e, json!({"op":"bulk","keys":keys}));
    let full = backup(e);
    assert_eq!(full["pages"], 24);
    assert!(e.request(json!({"op":"unpack","id":1}))["error"].is_string());
    assert_eq!(full, backup(e));
}
#[test]
fn old_04_layout_keeps_04_drawer_preferences() {
    let e = &mut Engine::default();
    let mut old = backup(e);
    let defs = call(e, json!({"op":"schema"}));
    let prefs = old["prefs"].as_object_mut().unwrap();
    for d in defs["settings"].as_array().unwrap().iter().skip(99) {
        prefs.remove(d["key"].as_str().unwrap());
    }
    assert_eq!(prefs.len(), 99);
    old["prefs"]["letters"] = json!(1);
    old["prefs"]["drawerSize"] = json!(46);
    old["prefs"]["tabs"] = json!(0);
    let migrated = call(e, json!({"op":"restore","data":old.to_string()}));
    for (k, v) in old["prefs"].as_object().unwrap() {
        assert_eq!(migrated["state"]["prefs"][k], *v, "{k}");
    }
    assert_eq!(migrated["state"]["prefs"]["speed"], 1);
}
#[test]
fn geometry_is_bounded_and_draws_front_member_last() {
    let e = &mut Engine::default();
    for (mode, cap) in [4, 3, 3, 3, 5, 9, 9, 1].into_iter().enumerate() {
        for count in 1..=12 {
            let out = call(e, json!({"op":"folderGeometry","count":count,"mode":mode}));
            let tiles = out["tiles"].as_array().unwrap();
            assert_eq!(tiles.len(), count.min(cap));
            assert_eq!(tiles.last().unwrap()[0], 0);
            for t in tiles {
                for i in 1..=3 {
                    assert!((0.0..=1.0).contains(&t[i].as_f64().unwrap()));
                }
            }
        }
    }
}
#[test]
fn swipe_distance_velocity_reversal_and_cancel() {
    let e = &mut Engine::default();
    for (p, v, cancel, expected) in [
        (0.06, 0.5, false, false),
        (0.4, 0., false, true),
        (0.1, 2., false, true),
        (0.51, -2., false, false),
        (0.9, 3., true, false),
    ] {
        let out = call(
            e,
            json!({"op":"settlePage","progress":p,"velocity":v,"cancel":cancel}),
        );
        assert_eq!(out["commit"], expected);
        assert!((92..=288).contains(&out["ms"].as_i64().unwrap()));
    }
}
