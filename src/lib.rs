//! Flow Rust engine. Android supplies launchable components and renders snapshots.
//! All commands run in one serial transaction. Reject before publishing changes.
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
    sync::{LazyLock, Mutex},
};

fn strv<'a>(r: &'a Value, k: &str) -> &'a str {
    r[k].as_str().unwrap_or("")
}
fn num(r: &Value, k: &str) -> i32 {
    r[k].as_i64().and_then(|v| v.try_into().ok()).unwrap_or(0)
}
#[derive(Default)]
pub struct Engine {
    state: State,
    apps: Vec<App>,
}
impl Engine {
    pub fn request(&mut self, r: Value) -> Value {
        self.handle(&r)
            .unwrap_or_else(|error| json!({"error":error}))
    }
    fn handle(&mut self, r: &Value) -> Result<Value, String> {
        let op = strv(r, "op");
        match op {
            "action" => {
                let gesture = strv(r, "key");
                let key = format!("{}@{}", gesture, strv(r, "app"));
                let action = self
                    .state
                    .gestures
                    .get(&key)
                    .or_else(|| self.state.gestures.get(gesture));
                return Ok(json!({"action":action}));
            }
            "page" => {
                let dock = r["dock"] == true;
                let n = self.state.get("docks");
                let max = if dock { n } else { self.state.pages };
                let next = num(r, "page").saturating_add(num(r, "delta"));
                return Ok(
                    json!({"page":if self.state.get(if dock {"dockLoop"} else {"loop"})==1{next.rem_euclid(max)}else{next.clamp(0,max-1)}}),
                );
            }
            "night" => {
                let h = num(r, "hour");
                let a = self.state.get("start");
                let b = self.state.get("end");
                let dark = match self.state.get("theme") {
                    0 => r["system"] == true,
                    1 => false,
                    4 => {
                        if a > b {
                            h >= a || h < b
                        } else {
                            h >= a && h < b
                        }
                    }
                    _ => true,
                };
                return Ok(json!({"dark":dark}));
            }
            "settlePage" => return Ok(input::settle_page(r)),
            "folderLayout" => return Ok(folders::layout(r)),
            "folderGeometry" => return Ok(folders::geometry(r)),
            "find" => return Ok(self.find(r)),
            "drawerLayout" => return Ok(self.state.drawer_layout(r)),
            "endPull" => return Ok(surfaces::end_pull(r)),
            "adjust" => return self.state.adjust(r),
            "drawer" => return Ok(self.drawer(r)),
            "palette" => return Ok(self.state.palette(r)),
            "preview" => return Ok(self.state.preview(r)),
            "widgetList" => return Ok(experience::widget_list(r)),
            "calculate" => return Ok(experience::calculate(strv(r, "q"))),
            "motion" => return Ok(json!({"gesture":input::gesture(r)})),
            "snap" => return Ok(self.state.snap(r)),
            "rectangles" => return Ok(self.state.rectangles(r)),
            _ => {}
        }
        if op == "query" {
            return Ok(self.query(r));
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
                        && [69, 87, 97, 99, 122, 123].contains(&old_len)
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
        if serde_json::to_vec(&candidate).unwrap().len() > 1_000_000 {
            return Err("Layout exceeds the size limit".into());
        }
        self.state = candidate;
        reply["state"] = json!(self.state);
        Ok(reply)
    }
}
static ENGINE: LazyLock<Mutex<Engine>> = LazyLock::new(|| Mutex::new(Engine::default()));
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
        let Ok(r) = serde_json::from_str::<Value>(&text) else {
            return json!({"error":"Invalid event"});
        };
        ENGINE.lock().unwrap_or_else(|p| p.into_inner()).request(r)
    }))
    .unwrap_or_else(|_| json!({"error":"Could not process this action"}));
    env.new_string(reply.to_string())
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}
