//! Page 0 is the leftmost desktop. Negative page numbers are dock pages.
//! Coordinates count half cells. Width and height count full cells.
use crate::{settings::*, *};

#[derive(Clone, Serialize, Deserialize, Debug, Default)]
#[serde(default)]
pub struct Item {
    pub id: i32,
    pub key: String,
    pub page: i32,
    pub x: i32,
    pub y: i32,
    pub w: i32,
    pub h: i32,
    pub title: String,
    pub members: Vec<String>,
    #[serde(skip_serializing_if = "BTreeMap::is_empty")]
    pub folder: BTreeMap<String, i32>,
    pub provider: String,
    pub inset: i32,
    pub tint: i32,
}
impl Item {
    pub fn large(&self) -> bool {
        matches!(
            self.key.as_str(),
            "!clock" | "!battery" | "!date" | "!pending" | "!bar"
        ) || self.key.starts_with("!widget:")
    }
    fn intersects(&self, b: &Item) -> bool {
        self.page == b.page
            && self.x < b.x + 2 * b.w
            && self.x + 2 * self.w > b.x
            && self.y < b.y + 2 * b.h
            && self.y + 2 * self.h > b.y
    }
    pub fn new(id: i32, key: &str, page: i32) -> Item {
        Item {
            id,
            key: key.into(),
            page,
            w: 1,
            h: 1,
            ..Item::default()
        }
    }
}

#[derive(Clone, Serialize, Deserialize, Default, Debug)]
pub struct Usage {
    pub count: u64,
    pub last: u64,
}

#[derive(Clone, Serialize, Deserialize, Debug)]
pub struct State {
    pub version: u8,
    /// Monotonic transaction revision; serde default keeps older backups compatible.
    #[serde(default)]
    pub revision: u64,
    pub pages: i32,
    pub default_page: i32,
    pub items: Vec<Item>,
    pub prefs: BTreeMap<String, i32>,
    pub names: BTreeMap<String, String>,
    pub hidden: BTreeSet<String>,
    pub groups: BTreeMap<String, Vec<String>>,
    pub gestures: BTreeMap<String, String>,
    pub usage: BTreeMap<String, Usage>,
    pub pack: String,
    pub icons: BTreeMap<String, String>,
}
impl Default for State {
    fn default() -> Self {
        State {
            version: 1,
            revision: 0,
            pages: 2,
            default_page: 0,
            items: vec![],
            prefs: SETTINGS.iter().map(|d| (d.key.into(), d.default)).collect(),
            names: BTreeMap::new(),
            hidden: Default::default(),
            groups: BTreeMap::new(),
            gestures: GESTURES
                .iter()
                .map(|(k, _, v)| (k.to_string(), v.to_string()))
                .collect(),
            usage: BTreeMap::new(),
            pack: String::new(),
            icons: BTreeMap::new(),
        }
    }
}
impl State {
    pub fn get(&self, k: &str) -> i32 {
        self.prefs.get(k).copied().unwrap_or(0)
    }
    pub fn id(&self) -> i32 {
        self.items.iter().map(|i| i.id).max().unwrap_or(0) + 1
    }
    pub fn at(&self, id: i32) -> Result<usize, String> {
        self.items
            .iter()
            .position(|i| i.id == id)
            .ok_or_else(|| "Item no longer exists".into())
    }
    pub fn bounds(&self, p: i32) -> (i32, i32) {
        if p < 0 {
            (self.get("slots"), 1)
        } else {
            (self.get("cols"), self.get("rows"))
        }
    }
    fn inside(&self, it: &Item) -> bool {
        let (cols, rows) = self.bounds(it.page);
        it.page >= -self.get("docks")
            && it.page < self.pages
            && (it.page >= 0 || !it.large())
            && it.w > 0
            && it.w <= cols
            && it.h > 0
            && it.h <= rows
            && it.x >= 0
            && it.y >= 0
            && it.x <= 2 * (cols - it.w)
            && it.y <= 2 * (rows - it.h)
            && (it.large() || (it.w == 1 && it.h == 1))
            && ((it.page >= 0 && self.get("half") == 1) || (it.x % 2 == 0 && it.y % 2 == 0))
    }
    fn conflict(&self, it: &Item, b: &Item) -> bool {
        it.id != b.id && it.intersects(b) && !(self.get("overlap") == 1 && it.large() && b.large())
    }
    pub(super) fn free(&self, it: &Item) -> bool {
        self.inside(it) && !self.items.iter().any(|b| self.conflict(it, b))
    }
    pub fn verify(&self) -> Result<(), String> {
        if self.version != 1
            || !(1..=24).contains(&self.pages)
            || !(0..self.pages).contains(&self.default_page)
            || self.prefs.len() != SETTINGS.len()
            || !self.prefs.iter().all(|(k, &v)| limit(k, v))
            || self.items.len() > 1200
            || self.groups.len() > 100
            || self.groups.keys().any(|k| k.is_empty() || k == "All")
        {
            return Err("Invalid or incompatible Flow layout".into());
        }
        let mut ids = BTreeSet::new();
        let mut widgets = BTreeSet::new();
        for i in &self.items {
            if !(1..=100000000).contains(&i.id)
                || !ids.insert(i.id)
                || !(0..=3).contains(&i.inset)
                || (i.tint != 0 && (i.tint as u32 >> 24) != 255)
                || i.key.is_empty()
                || i.key.len() > 4096
                || !i.valid_folder()
                // Only folders may have members, and a folder must contain an app.
                || (i.key == "!folder") == i.members.is_empty()
                || !self.inside(i)
                || (i.key.starts_with("!widget:")
                    && (!widgets.insert(&i.key)
                        || i.key[8..].parse::<i32>().map_or(true, |v| v < 1)))
            {
                return Err("Invalid placement or item in layout".into());
            }
        }
        if self.items.iter().any(|a| !self.free(a)) {
            return Err("Items would overlap".into());
        }
        Ok(())
    }
    pub fn put(&mut self, it: Item, auto: bool) -> Result<(), String> {
        if auto {
            return self.autoplace(it);
        }
        if !self.inside(&it) {
            return Err("That item won’t fit here".into());
        }
        if self.free(&it) {
            self.items.push(it);
            return Ok(());
        }
        if it.large() || it.key == "!folder" {
            return Err("This space is occupied".into());
        }
        if let Some(b) = self
            .items
            .iter_mut()
            .find(|b| b.page == it.page && b.x == it.x && b.y == it.y && !b.large())
        {
            if b.key == it.key || b.members.contains(&it.key) {
                return Err("Already here".into());
            }
            if b.key != "!folder" {
                b.members
                    .push(std::mem::replace(&mut b.key, "!folder".into()));
                b.title = "Folder".into();
            }
            b.members.push(it.key);
            return Ok(());
        }
        Err("Pick an empty space or drop directly on an icon".into())
    }
    fn autoplace(&mut self, mut it: Item) -> Result<(), String> {
        let first = it.page.clamp(0, self.pages - 1);
        let pages = self.pages;
        for offset in 0..=pages {
            if offset == pages {
                if pages == 24 {
                    break;
                }
                self.pages += 1;
                it.page = pages;
            } else {
                it.page = (first + offset) % pages;
            }
            let (c, r) = self.bounds(it.page);
            for y in 0..=r - it.h {
                for x in 0..=c - it.w {
                    it.x = x * 2;
                    it.y = y * 2;
                    if self.free(&it) {
                        self.items.push(it);
                        return Ok(());
                    }
                }
            }
        }
        Err("No available space for this item".into())
    }
    // Keep valid placements before relocating items that no longer fit.
    fn reflow(&mut self) -> Result<(), String> {
        let mut other = vec![];
        for mut i in std::mem::take(&mut self.items) {
            if self.free(&i) {
                self.items.push(i)
            } else {
                i.w = i.w.min(self.get("cols"));
                i.h = i.h.min(self.get("rows"));
                other.push(i)
            }
        }
        for i in other {
            self.autoplace(i)?
        }
        Ok(())
    }
    pub fn pref(&mut self, k: &str, v: i32) -> Result<(), String> {
        if !limit(k, v) {
            return Err("Value out of range".into());
        }
        let grid = matches!(k, "cols" | "rows" | "half" | "slots" | "docks" | "overlap");
        if grid && self.get("locked") == 1 {
            return Err("Unlock the layout first".into());
        }
        if k == "palette" {
            for surface in ["drawerTone", "homeTone"] {
                self.prefs.insert(surface.into(), 0);
            }
        }
        self.prefs.insert(k.into(), v);
        if grid {
            self.reflow()?
        }
        Ok(())
    }
    pub fn start(&mut self, seed: &Value) {
        for (n, v) in seed["dock"]
            .as_array()
            .into_iter()
            .flatten()
            .take(5)
            .enumerate()
        {
            if let Some(k) = v.as_str().filter(|k| !k.is_empty()) {
                if self.items.iter().any(|item| item.page == -1 && item.key == k) {
                    continue;
                }
                let mut i = Item::new(self.id(), k, -1);
                i.x = 2 * n as i32;
                self.items.push(i);
            }
        }
        for (k, x, y) in [
            ("!settings", 4, 0),
            (strv(seed, "email"), 0, 4),
            (strv(seed, "gallery"), 1, 4),
            (strv(seed, "market"), 4, 4),
        ] {
            if !k.is_empty()
                && !self.items.iter().any(|item| item.page == 0 && item.key == k)
            {
                let mut i = Item::new(self.id(), k, 0);
                i.x = x * 2;
                i.y = y * 2;
                self.items.push(i)
            }
        }
    }
    /// Remove every persisted reference to an uninstalled package in one state transaction.
    /// A component key is stored as `package/class`; app-specific gestures use `key@component`.
    pub fn prune_package(&mut self, package: &str) -> Result<Value, String> {
        let package = package.trim();
        if package.is_empty() || package.len() > 255 || package.contains('/') {
            return Err("Invalid package name".into());
        }
        let prefix = format!("{package}/");
        let matches_component = |value: &str| value.starts_with(&prefix);
        let before_items = self.items.len();
        self.items.retain_mut(|item| {
            if matches_component(&item.key) || matches_component(&item.provider) {
                return false;
            }
            if item.key == "!folder" {
                item.members.retain(|member| !matches_component(member));
                return !item.members.is_empty();
            }
            true
        });
        let removed_items = before_items - self.items.len();
        let before_hidden = self.hidden.len();
        self.hidden.retain(|key| !matches_component(key));
        let removed_hidden = before_hidden - self.hidden.len();
        let before_names = self.names.len();
        self.names.retain(|key, _| !matches_component(key));
        let removed_names = before_names - self.names.len();
        let before_icons = self.icons.len();
        self.icons.retain(|key, _| !matches_component(key));
        let removed_icons = before_icons - self.icons.len();
        for members in self.groups.values_mut() {
            members.retain(|key| !matches_component(key));
        }
        self.groups.retain(|_, members| !members.is_empty());
        self.gestures.retain(|key, _| {
            key.rsplit_once('@').map_or(true, |(_, component)| !matches_component(component))
        });
        let before_usage = self.usage.len();
        self.usage.retain(|key, _| !matches_component(key));
        let removed_usage = before_usage - self.usage.len();
        Ok(json!({
            "package": package,
            "removedItems": removed_items,
            "removedHidden": removed_hidden,
            "removedNames": removed_names,
            "removedIcons": removed_icons,
            "removedUsage": removed_usage
        }))
    }

    pub fn alter(&mut self, r: &Value) -> Result<Value, String> {
        let op = strv(r, "op");
        let k = strv(r, "key");
        let title = strv(r, "title").trim();
        let id = num(r, "id");
        let page = num(r, "page");
        let v = num(r, "value");
        let list = || -> Result<Vec<String>, String> {
            serde_json::from_value(r["keys"].clone()).map_err(|_| "Invalid selection".into())
        };
        if self.get("locked") == 1
            && matches!(
                op,
                "add"
                    | "move"
                    | "remove"
                    | "resize"
                    | "widgetStyle"
                    | "members"
                    | "newFolder"
                    | "reorderMember"
                    | "extract"
                    | "unpack"
                    | "folderStyle"
                    | "mergeFolders"
                    | "rename"
                    | "addPage"
                    | "deletePage"
                    | "reorder"
                    | "bind"
                    | "bulk"
                    | "front"
            )
        {
            return Err("Home screen is locked".into());
        }
        match op {
            "set" => self.pref(k, v)?,
            "pack" => self.pack = k.into(),
            "hidden" => self.hidden = list()?.into_iter().collect(),
            "group" => {
                if title.is_empty() || title == "All" {
                    return Err("Choose a different group name".into());
                }
                if !k.is_empty() && k != title {
                    self.groups.remove(k);
                }
                self.groups.insert(title.into(), list()?);
            }
            "ungroup" => {
                self.groups.remove(k);
            }
            "gesture" => {
                self.gestures.insert(k.into(), title.into());
            }
            "icon" => {
                if title.is_empty() {
                    self.icons.remove(k);
                } else {
                    self.icons.insert(k.into(), title.into());
                }
            }
            "name" => {
                if title.is_empty() {
                    self.names.remove(k);
                } else {
                    self.names.insert(k.into(), title.into());
                }
            }
            "used" => {
                let u = self.usage.entry(k.into()).or_default();
                u.last = r["time"].as_u64().unwrap_or(0);
                u.count = u.count.saturating_add(1);
            }
            "clearUsage" => self.usage.clear(),
            "default" => self.default_page = page,
            "addPage" => {
                if self.pages == 24 {
                    return Err("Page limit reached".into());
                }
                self.pages += 1;
            }
            "deletePage" => {
                if self.pages <= 1
                    || page < 0
                    || page >= self.pages
                    || self.items.iter().any(|i| i.page == page)
                {
                    return Err("Only empty extra pages can be removed".into());
                }
                self.pages -= 1;
                for i in &mut self.items {
                    if i.page > page {
                        i.page -= 1
                    }
                }
                if self.default_page > page || self.default_page >= self.pages {
                    self.default_page -= 1;
                }
            }
            "reorder" => {
                if !(0..self.pages).contains(&page) || !(0..self.pages).contains(&v) {
                    return Err("No such page".into());
                }
                let swap = |x| {
                    if x == page {
                        v
                    } else if x == v {
                        page
                    } else {
                        x
                    }
                };
                self.default_page = swap(self.default_page);
                for i in &mut self.items {
                    i.page = swap(i.page)
                }
            }
            "bulk" => {
                for key in list()? {
                    self.autoplace(Item::new(self.id(), &key, page))?
                }
            }
            "add" | "move" => {
                let mut it = if op == "move" {
                    let pos = self.at(id)?;
                    self.items.remove(pos)
                } else {
                    let mut t = Item::new(self.id(), k, page);
                    t.w = num(r, "w").max(1);
                    t.h = num(r, "h").max(1);
                    t.title = title.into();
                    t.provider = strv(r, "provider").into();
                    t
                };
                it.page = page;
                it.x = num(r, "x");
                it.y = num(r, "y");
                self.put(it, r["auto"] == true)?;
            }
            "bind" => {
                let pos = self.at(id)?;
                if !self.items[pos].large() || !k.starts_with("!widget:") {
                    return Err("Invalid widget".into());
                }
                let provider = strv(r, "provider");
                // Retain the user's name on a reconnect to the same provider.
                if self.items[pos].provider != provider || self.items[pos].title.is_empty() {
                    self.items[pos].title = title.into();
                }
                self.items[pos].key = k.into();
                self.items[pos].provider = provider.into();
            }
            "newFolder" | "reorderMember" | "extract" | "unpack" | "folderStyle"
            | "mergeFolders" => return self.edit_folder(r),
            "members" => {
                let pos = self.at(id)?;
                if self.items[pos].key != "!folder" {
                    return Err("Select a folder".into());
                }
                let a = list()?;
                if a.is_empty() {
                    self.items.remove(pos);
                } else {
                    self.items[pos].members = a;
                }
            }
            "rename" => {
                let pos = self.at(id)?;
                self.items[pos].title = title.into();
            }
            "widgetStyle" => {
                let idx = self.at(id)?;
                let i = &mut self.items[idx];
                if !i.large() {
                    return Err("Choose a widget".into());
                }
                if r["inset"].is_number() {
                    i.inset = num(r, "inset");
                }
                if r["tint"].is_number() {
                    i.tint = num(r, "tint");
                }
            }
            "resize" => {
                let idx = self.at(id)?;
                let mut i = self.items[idx].clone();
                if !i.large() {
                    return Err("Choose a widget".into());
                }
                let (cols, rows) = self.bounds(i.page);
                i.w = num(r, "w").clamp(1, cols);
                i.h = num(r, "h").clamp(1, rows);
                i.x = if r["x"].is_number() {
                    num(r, "x")
                } else {
                    i.x.min(2 * (cols - i.w))
                };
                i.y = if r["y"].is_number() {
                    num(r, "y")
                } else {
                    i.y.min(2 * (rows - i.h))
                };
                if !self.free(&i) {
                    return Err("This widget won’t fit here".into());
                }
                self.items[idx] = i;
            }
            "remove" => {
                let pos = self.at(id)?;
                self.items.remove(pos);
            }
            "front" => {
                let pos = self.at(id)?;
                let i = self.items.remove(pos);
                self.items.push(i);
            }
            _ => return Err("Unknown command".into()),
        }
        Ok(json!({}))
    }
}
