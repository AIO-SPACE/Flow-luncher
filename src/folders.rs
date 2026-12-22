//! Per-folder overrides inherit unspecified values from the live global schema.
//! The engine commits one complete candidate, including multi-item operations.
use crate::{
    layout::{Item, State},
    *,
};

impl Item {
    pub(super) fn valid_folder(&self) -> bool {
        if self.key != "!folder" {
            return self.folder.is_empty() && self.members.is_empty();
        }
        let mut seen = BTreeSet::new();
        !self.members.is_empty()
            && self.members.len() <= 4096
            && self.members.iter().all(|k| {
                !k.trim().is_empty()
                    && k.len() <= 4096
                    && k != "!folder"
                    && !k.starts_with("!widget:")
                    && seen.insert(k)
            })
            && self.folder.iter().all(|(k, v)| {
                SETTINGS
                    .iter()
                    .any(|s| s.section == "Folders" && k == s.key && (s.min..=s.max).contains(v))
            })
    }
}

impl State {
    pub(super) fn edit_folder(&mut self, r: &Value) -> Result<Value, String> {
        let op = strv(r, "op");
        let page = num(r, "page").clamp(0, self.pages - 1);
        if op == "newFolder" {
            let id = self.id();
            let mut it = Item::new(id, "!folder", page);
            it.title = strv(r, "title").trim().to_owned();
            if it.title.is_empty() {
                it.title = "Folder".into();
            }
            it.members =
                serde_json::from_value(r["keys"].clone()).map_err(|_| "Invalid app list")?;
            if !it.valid_folder() {
                return Err("Choose one or more different apps".into());
            }
            self.put(it, true)?;
            return Ok(json!({"id":id,"page":self.items[self.at(id)?].page}));
        }
        let id = num(r, "id");
        let pos = self.at(id)?;
        let it = &mut self.items[pos];
        if it.key != "!folder" {
            return Err("Select a folder".into());
        }
        let k = strv(r, "key");
        match op {
            "folderStyle" => {
                if r["reset"] == true {
                    it.folder.clear();
                } else if r["inherit"] == true {
                    it.folder.remove(k);
                } else {
                    let value = r["value"]
                        .as_i64()
                        .and_then(|v| i32::try_from(v).ok())
                        .ok_or("Invalid value")?;
                    it.folder.insert(k.to_owned(), value);
                }
            }
            "reorderMember" | "extract" => {
                let from = it
                    .members
                    .iter()
                    .position(|a| a == k)
                    .ok_or("App no longer in this folder")?;
                let exact = op == "extract" && r["x"].is_number() && r["y"].is_number();
                if exact && it.page == num(r, "page") && it.x == num(r, "x") && it.y == num(r, "y")
                {
                    return Err("Drop outside the original folder".into());
                }
                let app = it.members.remove(from);
                if op == "reorderMember" {
                    let to = r["to"]
                        .as_u64()
                        .filter(|t| *t <= it.members.len() as u64)
                        .ok_or("Invalid position")?;
                    it.members.insert(to as usize, app);
                } else {
                    if it.members.is_empty() {
                        self.items.remove(pos);
                    }
                    let new_id = self.id();
                    let manual = exact;
                    let page = if manual { num(r, "page") } else { page };
                    let mut out = Item::new(new_id, &app, page);
                    if manual {
                        out.x = num(r, "x");
                        out.y = num(r, "y");
                    }
                    self.put(out, !manual)?;
                    return Ok(
                        json!({"page":self.items.iter().find(|i|i.id==new_id).map_or(page,|i|i.page)}),
                    );
                }
            }
            "unpack" => {
                let old = self.items.remove(pos);
                let mut keys = old.members.into_iter();
                let mut first = Item::new(old.id, &keys.next().ok_or("Empty folder")?, old.page);
                first.x = old.x;
                first.y = old.y;
                self.put(first, false)?;
                for k in keys {
                    self.put(
                        Item::new(self.id(), &k, if old.page < 0 { page } else { old.page }),
                        true,
                    )?;
                }
            }
            "mergeFolders" => {
                let target = num(r, "target");
                let dst = self.at(target)?;
                if dst == pos || self.items[dst].key != "!folder" {
                    return Err("Choose another folder".into());
                }
                let old = self.items.remove(pos);
                let t = self.at(target)?;
                let members = &mut self.items[t].members;
                for k in old.members {
                    if !members.contains(&k) {
                        members.push(k);
                    }
                }
                return Ok(json!({"page":self.items[t].page,"id":target}));
            }
            _ => return Err("Unknown folder command".into()),
        }
        Ok(json!({}))
    }
}

// Coordinates are unit-square centers, diameters and rotation in degrees.
// Draw back to front so the first shortcut is the visible cover of a stack.
pub(super) fn geometry(r: &Value) -> Value {
    use std::f64::consts::{FRAC_PI_2, TAU};
    let mode = num(r, "mode");
    let cap = match mode {
        1..=3 => 3,
        4 => 5,
        5 | 6 => 9,
        7 => 1,
        _ => 4,
    };
    let n = num(r, "count").clamp(0, cap);
    let mut tiles = vec![];
    for i in (0..n).rev() {
        let step = i as f64 - 0.5 * (n - 1) as f64;
        let (x, y, d, a) = match mode {
            1 => (0.5 - 0.086 * step, 0.5 - 0.086 * step, 0.61, 0.0),
            2 => (0.5 + 0.30 * step, 0.5, 0.32, 0.0),
            3 => (
                0.5 + 0.20 * step,
                0.5 + 0.055 * step.abs(),
                0.47,
                step * 19.0,
            ),
            4 | 6 if n > 1 => {
                let center = mode == 6 && n > 5;
                if center && i == 0 {
                    (0.5, 0.5, 0.30, 0.0)
                } else {
                    let angle = TAU * ((i - i32::from(center)) as f64)
                        / ((n - i32::from(center)) as f64)
                        - FRAC_PI_2;
                    let rad = if center { 0.337 } else { 0.276 };
                    (
                        0.5 + rad * angle.cos(),
                        0.5 + rad * angle.sin(),
                        if center { 0.236 } else { 0.325 },
                        0.0,
                    )
                }
            }
            4 | 6 | 7 => (0.5, 0.5, 0.72, 0.0),
            _ => {
                let cols = if mode == 5 && n > 4 { 3 } else { 2 };
                let rows = (n + cols - 1) / cols;
                let d = if n == 1 {
                    0.70
                } else if cols == 3 {
                    0.253
                } else {
                    0.38
                };
                let width = (n - (i / cols) * cols).min(cols);
                let coord =
                    |j: i32, total: i32| 0.5 + (j as f64 - 0.5 * (total - 1) as f64) * (d + 0.03);
                (coord(i % cols, width), coord(i / cols, rows), d, 0.0)
            }
        };
        tiles.push(json!([i, x, y, d, a]));
    }
    json!({"tiles":tiles})
}

// Calculate a viewport for the complete list. Only horizontal folders paginate.
pub(super) fn layout(r: &Value) -> Value {
    let w = num(r, "width").clamp(120, 8192);
    let h = num(r, "height").clamp(120, 8192);
    let n = num(r, "count").clamp(1, 4096);
    let icon = num(r, "icon").clamp(24, 100);
    let label = num(r, "label").clamp(0, 96);
    let max_cols = ((w - 18) / (icon + 14).max(54)).max(1);
    let ideal = match n {
        1 | 2 => 2,
        3 => 3,
        4 => 2,
        5..=9 => 3,
        _ => (n as f64).sqrt().ceil() as i32,
    };
    let pitch = (icon + label + 19).max(58);
    let space = (h - 74).max(1);
    let full_rows = (space / pitch).max(1);
    let cols = ideal.max((n + full_rows - 1) / full_rows).min(max_cols);
    let total = (n + cols - 1) / cols;
    let footer = if r["horizontal"] == true && total > full_rows && space >= pitch + 43 {
        43
    } else {
        0
    };
    let rows = total.min(((space - footer) / pitch).max(1));
    let width = if r["expanded"] == true {
        w
    } else {
        (cols * (icon + 36) + 22).max(246).min(w)
    };
    let body = (pitch * rows).min(space - footer);
    let height = if r["expanded"] == true {
        h
    } else {
        body + 74 + footer
    };
    json!({"width":width,"height":height,"cols":cols,"rows":rows,"pitch":pitch.min(body),"footer":footer>0})
}
