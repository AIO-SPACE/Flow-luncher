//! Flow Rust engine. Android supplies launchable components and renders snapshots.
//! Mutations run as validated serial transactions; immutable projections share read access.
mod experience;
mod folders;
mod input;
mod layout;
mod search;
mod settings;
mod surfaces;
use jni::{
    objects::{JClass, JString},
    sys::jstring,
    JNIEnv,
};
use layout::State;
use search::App;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use settings::{ACTIONS, GESTURES, SETTINGS};
use std::{
    collections::{BTreeMap, BTreeSet},
    sync::{LazyLock, RwLock},
};

fn strv<'a>(r: &'a Value, k: &str) -> &'a str {
    r[k].as_str().unwrap_or("")
}
fn num(r: &Value, k: &str) -> i32 {
    r[k].as_i64().and_then(|v| v.try_into().ok()).unwrap_or(0)
}

/// Commands that depend only on their request are dispatched without touching Engine.
/// Persistent reads use a shared lock; mutations retain exclusive transaction ordering.
fn stateless_request(r: &Value) -> Option<Value> {
    Some(match strv(r, "op") {
        "schema" => json!({"settings":&*SETTINGS,"actions":ACTIONS,"gestures":GESTURES}),
        "action" => {
            let specific = strv(r, "specific");
            let generic = strv(r, "generic");
            let selected = if specific.is_empty() { generic } else { specific };
            json!({"action":if selected.is_empty() { "!none" } else { selected }})
        }
        "night" => {
            let hour = num(r, "hour");
            let start = num(r, "start");
            let end = num(r, "end");
            let dark = match num(r, "theme") {
                0 => r["system"] == true,
                1 => false,
                4 => if start > end { hour >= start || hour < end } else { hour >= start && hour < end },
                _ => true,
            };
            json!({"dark":dark})
        }
        "palette" => experience::palette(r),
        "page" => {
            let dock = r["dock"] == true;
            let count = num(r, if dock { "docks" } else { "pages" }).max(1);
            let looping = num(r, if dock { "dockLoop" } else { "loop" }) == 1;
            let next = num(r, "page").saturating_add(num(r, "delta"));
            json!({"page":if looping { next.rem_euclid(count) } else { next.clamp(0, count - 1) }})
        }
        "settlePage" => input::settle_page(r),
        "folderLayout" => folders::layout(r),
        "folderGeometry" => folders::geometry(r),
        "endPull" => surfaces::end_pull(r),
        "widgetList" => experience::widget_list(r),
        "calculate" => experience::calculate(strv(r, "q")),
        "motion" => json!({"gesture":input::gesture(r)}),
        _ => return None,
    })
}
#[derive(Default)]
pub struct Engine {
    state: State,
    apps: Vec<App>,
}
impl Engine {
    pub fn request(&mut self, r: Value) -> Value {
        stateless_request(&r)
            .or_else(|| self.read_request(&r))
            .unwrap_or_else(|| {
                self.handle(&r)
                    .unwrap_or_else(|error| json!({"error":error}))
            })
    }

    /// Queries and projections do not mutate Engine. Dispatching these under a shared
    /// lock lets searches, drawer paging and geometry reads overlap instead of queuing
    /// behind each other and every state mutation.
    fn read_request(&self, r: &Value) -> Option<Value> {
        let result = match strv(r, "op") {
            "snapshot" => Ok(json!({
                "snapshotVersion": 1,
                "revision": self.state.revision,
                "state": self.state
            })),
            "query" => Ok(self.query(r)),
            "find" => Ok(self.find(r)),
            "drawer" => Ok(self.drawer(r)),
            "drawerLayout" => Ok(self.state.drawer_layout(r)),
            "preview" => Ok(self.state.preview(r)),
            "snap" => Ok(self.state.snap(r)),
            "rectangles" => Ok(self.state.rectangles(r)),
            "adjust" => self.state.adjust(r),
            "backup" => {
                let mut candidate = self.state.clone();
                for item in &mut candidate.items {
                    if item.key.starts_with("!widget:") {
                        item.key = "!pending".into();
                    }
                }
                Ok(json!({"data":serde_json::to_string_pretty(&candidate).unwrap()}))
            }
            _ => return None,
        };
        Some(result.unwrap_or_else(|error| json!({"error":error})))
    }

    /// Apply a small, version-checked mutation supplied as primitive JNI arguments.
    /// Code 1 is a workspace move; code 2 is a widget resize. Both still pass
    /// through the same candidate/validation/commit path as JSON mutations.
    pub fn delta(
        &mut self,
        code: i32,
        id: i32,
        page: i32,
        x: i32,
        y: i32,
        w: i32,
        h: i32,
        expected_revision: u64,
    ) -> Value {
        if expected_revision != self.state.revision {
            return json!({"error":"Layout changed; refresh and retry"});
        }
        let request = match code {
            1 => json!({"op":"move","id":id,"page":page,"x":x,"y":y}),
            2 => json!({"op":"resize","id":id,"x":x,"y":y,"w":w,"h":h}),
            _ => return json!({"error":"Unsupported delta operation"}),
        };
        self.request(request)
    }

    fn handle(&mut self, r: &Value) -> Result<Value, String> {
        let op = strv(r, "op");
        // Multiple related mutations cross JNI and acquire the engine lock only once.
        // Work on a private candidate so any invalid operation aborts the whole batch.
        if op == "batch" {
            let operations = r["operations"]
                .as_array()
                .ok_or_else(|| "Batch operations are required".to_string())?;
            if operations.is_empty() || operations.len() > 64 {
                return Err("A batch must contain between 1 and 64 operations".into());
            }
            if let Some(expected) = r["expectedRevision"].as_u64() {
                if expected != self.state.revision {
                    return Err("Layout changed; refresh and retry".into());
                }
            }
            let mut candidate = self.state.clone();
            for (index, operation) in operations.iter().enumerate() {
                if !operation.is_object() || strv(operation, "op").is_empty() {
                    return Err(format!("Invalid operation at batch index {index}"));
                }
                match strv(operation, "op") {
                    // The batch boundary accepts only State mutations. Engine, discovery,
                    // query, lifecycle and nested-batch commands are intentionally excluded.
                    "set" | "pack" | "hidden" | "group" | "ungroup" | "gesture"
                    | "icon" | "name" | "used" | "clearUsage" | "default"
                    | "addPage" | "deletePage" | "reorder" | "bulk" | "add" | "move"
                    | "bind" | "newFolder" | "reorderMember" | "extract" | "unpack"
                    | "folderStyle" | "mergeFolders" | "members" | "rename"
                    | "widgetStyle" | "resize" | "remove" | "front" => {
                        candidate.alter(operation).map_err(|error| {
                            format!("Batch operation {index} failed: {error}")
                        })?;
                    }
                    _ => return Err(format!("Unsupported batch operation at index {index}")),
                }
            }
            candidate.verify()?;
            candidate.revision = self.state.revision.saturating_add(1);
            if serde_json::to_vec(&candidate).unwrap().len() > 1_000_000 {
                return Err("Layout exceeds the size limit".into());
            }
            self.state = candidate;
            return Ok(json!({
                "state": self.state,
                "revision": self.state.revision,
                "committed": operations.len()
            }));
        }
        match op {
            "settlePage" => return Ok(input::settle_page(r)),
            "folderLayout" => return Ok(folders::layout(r)),
            "folderGeometry" => return Ok(folders::geometry(r)),
            "endPull" => return Ok(surfaces::end_pull(r)),
            "widgetList" => return Ok(experience::widget_list(r)),
            "calculate" => return Ok(experience::calculate(strv(r, "q"))),
            "motion" => return Ok(json!({"gesture":input::gesture(r)})),
            _ => {}
        }
        let mut candidate = self.state.clone();
        let mut reply = json!({});
        match op {
            "schema" => {
                return Ok(json!({"settings":&*SETTINGS,"actions":ACTIONS,"gestures":GESTURES}))
            }
            "apps" => {
                self.apps =
                    serde_json::from_value(r["apps"].clone()).map_err(|_| "Invalid app list")?;
                return Ok(reply);
            }

            "preset" => candidate.preset(num(r, "value"))?,
            "categories" => {
                let categories = self.categories();
                if categories.is_empty() {
                    return Err("Android supplied no new categories".into());
                }
                candidate.groups.extend(categories);
            }
            "boot" | "reset" | "restore" => {
                candidate = State::default();
                if op == "restore" || (op == "boot" && !strv(r, "data").is_empty()) {
                    candidate = serde_json::from_str(strv(r, "data"))
                        .map_err(|_| "Could not read this Flow backup")?;
                    let old_len = candidate.prefs.len();
                    if candidate.version == 1
                        && (69..=SETTINGS.len()).contains(&old_len)
                        && SETTINGS[..old_len]
                            .iter()
                            .all(|d| candidate.prefs.contains_key(d.key))
                    {
                        for d in &SETTINGS[old_len..] {
                            candidate.prefs.insert(d.key.into(), d.default);
                        }
                        // Earlier releases seeded a local blue override, masking global changes.
                        if candidate.get("drawerTone") == 1 {
                            candidate.prefs.insert("drawerTone".into(), 0);
                        }
                        if old_len < 99 {
                            // Only replace pre-0.4 built-in drawer defaults.
                            for (k, old, new) in [
                                ("pull", 1, 0),
                                ("letters", 1, 0),
                                ("tabs", 0, 2),
                                ("predict", 1, 0),
                                ("drawerSize", 46, 51),
                            ] {
                                if candidate.get(k) == old {
                                    candidate.prefs.insert(k.into(), new);
                                }
                            }
                            if candidate.get("drawerCols") != 5 {
                                candidate.prefs.insert("adaptiveDrawer".into(), 0);
                            }
                            if old_len == 69 && candidate.get("accent") != 0 {
                                candidate.prefs.insert("followAccent".into(), 0);
                            }
                        }
                    }
                    candidate.verify()?;
                    if op == "restore" {
                        for i in &mut candidate.items {
                            if i.key.starts_with("!widget:") {
                                i.key = "!pending".into()
                            }
                        }
                    }
                } else {
                    candidate.start(&r["seed"]);
                }
            }
            "snapshot" => {
                return Ok(json!({"snapshotVersion":1,"revision":self.state.revision,"state":self.state}));
            }
            "prunePackage" => reply = candidate.prune_package(strv(r, "package"))?,
            "seed" => candidate.start(&r["seed"]),
            "backup" => {
                for i in &mut candidate.items {
                    if i.key.starts_with("!widget:") {
                        i.key = "!pending".into()
                    }
                }
                return Ok(json!({"data":serde_json::to_string_pretty(&candidate).unwrap()}));
            }
            _ => {
                reply = candidate.alter(r)?;
            }
        }
        candidate.verify()?;
        candidate.revision = self.state.revision.saturating_add(1);
        if serde_json::to_vec(&candidate).unwrap().len() > 1_000_000 {
            return Err("Layout exceeds the size limit".into());
        }
        self.state = candidate;
        reply["state"] = json!(self.state);
        Ok(reply)
    }
}
static ENGINE: LazyLock<RwLock<Engine>> = LazyLock::new(|| RwLock::new(Engine::default()));
#[no_mangle]
pub extern "system" fn Java_dev_flowrust_Home_dispatch(
    mut env: JNIEnv,
    _: JClass,
    input: JString,
) -> jstring {
    let reply = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let Ok(text) = env.get_string(&input) else {
            return json!({"error":"Could not read event"});
        };
        let text: String = text.into();
        if text.len() > 1_000_000 {
            return json!({"error":"Request exceeds the size limit"});
        }
        let Ok(r) = serde_json::from_str::<Value>(&text) else {
            return json!({"error":"Invalid event"});
        };
        if let Some(reply) = stateless_request(&r) {
            reply
        } else {
            let reader = ENGINE.read().unwrap_or_else(|p| p.into_inner());
            if let Some(reply) = reader.read_request(&r) {
                reply
            } else {
                drop(reader);
                ENGINE.write().unwrap_or_else(|p| p.into_inner()).request(r)
            }
        }
    }))
    .unwrap_or_else(|_| json!({"error":"Could not process this action"}));
    env.new_string(reply.to_string())
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}


/// Compact typed JNI delta for workspace moves and widget-resize commits. This avoids
/// allocating a JSON request string in Java and parsing it again in Rust for these paths.
#[no_mangle]
pub extern "system" fn Java_dev_flowrust_Home_dispatchDelta(
    mut env: JNIEnv,
    _: JClass,
    code: jni::sys::jint,
    id: jni::sys::jint,
    page: jni::sys::jint,
    x: jni::sys::jint,
    y: jni::sys::jint,
    w: jni::sys::jint,
    h: jni::sys::jint,
    expected_revision: jni::sys::jlong,
) -> jstring {
    let reply = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        // A negative JNI revision is malformed input, not revision zero. Coercing it
        // to zero could let a bad/stale caller mutate a freshly initialized engine.
        if expected_revision < 0 {
            return json!({"error":"Invalid layout revision"});
        }
        ENGINE
            .write()
            .unwrap_or_else(|p| p.into_inner())
            .delta(
                code,
                id,
                page,
                x,
                y,
                w,
                h,
                expected_revision as u64,
            )
    }))
    .unwrap_or_else(|_| json!({"error":"Could not process this action"}));
    env.new_string(reply.to_string())
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}
