//! Projection of persistent launcher state into Android-facing UI models.
use crate::{json, layout::State, num, strv, BTreeMap, Value};

/// Pure palette projection. Android supplies the small preference snapshot and, on
/// Android 12+, dynamic system colors; this avoids taking the persistent-state mutex
/// for each surface palette during a render.
pub(super) fn palette(r: &Value) -> Value {
        let slot = match strv(r, "area") {
            "drawer" => num(r, "drawerTone"),
            "home" => num(r, "homeTone"),
            _ => 0,
        };
        let idx = if slot == 0 { num(r, "palette") } else { slot };
        let dark = r["dark"] == true;
        let (mut base, mut raised, mut accent, mut deep, mut selected): (u32, u32, u32, u32, u32) =
            match (idx, dark) {
                (2, true) => (0x24191a, 0x432922, 0xffb09a, 0x792e1d, 0x743e32),
                (3, true) => (0x10221f, 0x16362e, 0x6cdcc1, 0x005046, 0x225448),
                (4, true) => (0x21192f, 0x35274b, 0xc7a5ff, 0x492785, 0x554174),
                (5, true) => (0x19191b, 0x303033, 0xc4c7d1, 0x2e3238, 0x454951),
                (_, true) => (0x171a36, 0x1e2951, 0x639dff, 0x002f6c, 0x314575),
                (2, false) => (0xfff8f6, 0xffe4dc, 0x993c24, 0x792e1d, 0xffd4c8),
                (3, false) => (0xf4fbf8, 0xdcefe8, 0x006b54, 0x005046, 0xc1e9d9),
                (4, false) => (0xfcf8ff, 0xeee5ff, 0x6934ae, 0x492785, 0xe2ceff),
                (5, false) => (0xf9f9fb, 0xe9eaef, 0x494f60, 0x2e3238, 0xd6d9e1),
                (_, false) => (0xf8f9ff, 0xe4eaff, 0x285ca9, 0x002f6c, 0xd0dfff),
            };
        if idx == 0 && r["dynamic"] == true {
            let color = |key| num(r, key) as u32 & 0xffffff;
            accent = color("accent");
            deep = color("deep");
            selected = color("selected");
            raised = color("raised");
            base = color("base");
        }
        if num(r, "theme") == 3 {
            base = 0;
        }
        json!({"base":base,"surface":raised,"accent":accent,"deep":deep,"selection":selected})
}

impl State {
    pub(super) fn preset(&mut self, index: i32) -> Result<(), String> {
        let (palette, theme, shape, bar, mono, dim, dock) = match index {
            0 => (0, 0, 0, 0, 0, 12, 0),
            1 => (1, 2, 1, 0, 0, 18, 0),
            2 => (2, 1, 2, 1, 0, 8, 1),
            3 => (3, 0, 4, 0, 0, 14, 2),
            4 => (4, 2, 5, 0, 0, 20, 1),
            5 => (5, 3, 2, 0, 1, 32, 0),
            _ => return Err("Unknown theme".into()),
        };
        for (key, v) in [
            ("palette", palette),
            ("theme", theme),
            ("shape", shape),
            ("barStyle", bar),
            ("mono", mono),
            ("dim", dim),
            ("dockBg", dock),
            ("followAccent", 1),
            ("homeTone", 0),
            ("drawerTone", 0),
            ("barTone", 0),
        ] {
            self.pref(key, v)?;
        }
        Ok(())
    }
    // Dry-run the same insertion as a drop. This also checks folder duplicates.
    pub(super) fn preview(&self, r: &Value) -> Value {
        let snap = self.snap(r);
        let mut trial = self.clone();
        let mut request = r.clone();
        request["op"] = if num(r, "id") == 0 {
            json!("add")
        } else {
            json!("move")
        };
        request["x"] = snap["x"].clone();
        request["y"] = snap["y"].clone();
        let base = trial.items.len() + usize::from(num(r, "id") == 0);
        let kind = if trial.alter(&request).is_err() {
            "blocked"
        } else if trial.items.len() < base {
            "folder"
        } else {
            "free"
        };
        json!({"x":snap["x"],"y":snap["y"],"kind":kind})
    }
}

// Keys include the Android profile serial. Identically named providers never merge across profiles.
pub(super) fn widget_list(r: &Value) -> Value {
    let needle = strv(r, "q").to_lowercase();
    let mut groups: BTreeMap<(bool, String, String, i64), Vec<usize>> = BTreeMap::new();
    if let Some(entries) = r["items"].as_array() {
        for (idx, it) in entries.iter().enumerate() {
            let name = strv(it, "app").to_lowercase();
            let key = strv(it, "package");
            if it["work"] != r["work"]
                || !(name.contains(&needle)
                    || strv(it, "name").to_lowercase().contains(&needle)
                    || key.to_lowercase().contains(&needle))
            {
                continue;
            }
            groups
                .entry((
                    !matches!(
                        key,
                        "dev.flowrust" | "dev.flowrust.launcher" | "dev.flowrust.home"
                    ),
                    name,
                    key.to_owned(),
                    it["profile"].as_i64().unwrap_or_default(),
                ))
                .or_default()
                .push(idx);
        }
        for ids in groups.values_mut() {
            ids.sort_by_cached_key(|&idx| {
                (
                    entries[idx]["shortcut"] == true,
                    strv(&entries[idx], "name").to_lowercase(),
                )
            });
        }
    }
    json!({"groups":groups.into_values().collect::<Vec<_>>()})
}

// Small, bounded arithmetic parser for the local search card. No script execution.
pub(super) fn calculate(query: &str) -> Value {
    fn parse(q: &str) -> Option<f64> {
        if q.len() > 96 {
            return None;
        }
        let s = q
            .trim()
            .trim_end_matches('=')
            .replace('×', "*")
            .replace('÷', "/")
            .replace('−', "-");
        let mut rest = s.as_str().trim();
        let mut total = 0.0;
        let mut term = 0.0;
        let mut op = '+';
        let mut first = true;
        loop {
            rest = rest.trim_start();
            let end = rest
                .char_indices()
                .take_while(|(i, c)| c.is_ascii_digit() || *c == '.' || (*i == 0 && *c == '-'))
                .map(|(i, _)| i + 1)
                .last()?;
            let value = rest[..end].parse::<f64>().ok()?;
            term = match op {
                '+' | '-' => {
                    total += term;
                    if op == '+' {
                        value
                    } else {
                        -value
                    }
                }
                '*' => term * value,
                '/' if value != 0. => term / value,
                _ => return None,
            };
            rest = rest[end..].trim_start();
            if rest.is_empty() {
                return (!first && (total + term).is_finite()).then_some(total + term);
            }
            op = rest.chars().next()?;
            rest = &rest[op.len_utf8()..];
            first = false;
        }
    }
    match parse(query) {
        Some(v) => {
            let text = if v.abs() > 1e13 || (v != 0. && v.abs() < 1e-9) {
                format!("{v:.8e}")
            } else {
                format!("{v:.10}")
                    .trim_end_matches('0')
                    .trim_end_matches('.')
                    .to_string()
            };
            json!({"answer":text})
        }
        None => json!({}),
    }
}
