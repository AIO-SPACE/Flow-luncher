use super::*;
use std::cmp::Reverse;
#[derive(Deserialize, Default, Debug, Clone)]
pub struct App {
    pub key: String,
    pub name: String,
    #[serde(default)]
    pub updated: u64,
    #[serde(default)]
    pub category: Option<i32>,
}

fn score(haystack: &str, q: &str, fuzzy: bool) -> Option<usize> {
    if q.is_empty() || haystack == q {
        return Some(0);
    }
    if haystack.starts_with(q) {
        return Some(1);
    }
    if haystack.split_whitespace().any(|w| w.starts_with(q)) {
        return Some(2);
    }
    if haystack.contains(q) {
        return Some(3);
    }
    if fuzzy {
        let mut chars = haystack.chars();
        if q.chars().all(|c| chars.any(|h| h == c)) {
            return Some(5);
        }
    }
    None
}
impl Engine {
    pub fn query(&self, r: &Value) -> Value {
        let s = &self.state;
        let q = strv(r, "q").trim().to_lowercase();
        let group = s.groups.get(strv(r, "group"));
        let order = r["sort"].as_i64().unwrap_or(s.get("sort") as i64);
        let all = r["all"] == true;
        let grouped: BTreeSet<_> = s.groups.values().flatten().collect();
        let mut rows = Vec::new();
        for a in &self.apps {
            if !all
                && (s.hidden.contains(&a.key)
                    || group.map_or(
                        q.is_empty()
                            && r["ignoreGrouping"] != true
                            && s.get("keep") == 0
                            && grouped.contains(&a.key),
                        |g| !g.contains(&a.key),
                    ))
            {
                continue;
            }
            let name = s.names.get(&a.key).unwrap_or(&a.name).to_lowercase();
            let Some(rank) = score(&name, &q, s.get("fuzzy") == 1).or_else(|| {
                (s.get("package") == 1
                    && a.key
                        .split('/')
                        .next()
                        .unwrap_or("")
                        .to_lowercase()
                        .contains(&q))
                .then_some(6)
            }) else {
                continue;
            };
            let usage = s.usage.get(&a.key);
            let metric = match order {
                1 => usage.map_or(0, |u| u.last),
                2 => usage.map_or(0, |u| u.count),
                3 => a.updated,
                _ => 0,
            };
            if r["usedOnly"] == true && metric == 0 {
                continue;
            }
            rows.push((rank, Reverse(metric), name, &a.key));
        }
        rows.sort_unstable();
        let limit = r["limit"].as_u64().unwrap_or(usize::MAX as u64) as usize;
        json!({"keys":rows.into_iter().take(limit).map(|row|row.3).collect::<Vec<_>>()})
    }
}

impl Engine {
    /// Build editable tabs based solely on categories declared by installed packages.
    /// Never replace a hand-edited tab or group an app twice.
    pub fn categories(&self) -> BTreeMap<String, Vec<String>> {
        let existing: BTreeSet<_> = self.state.groups.values().flatten().collect();
        let mut groups: BTreeMap<String, Vec<String>> = BTreeMap::new();
        for app in &self.apps {
            if self.state.hidden.contains(&app.key) || existing.contains(&app.key) {
                continue;
            }
            let name = match app.category {
                Some(0) => "Games",
                Some(1) => "Audio",
                Some(2) => "Video",
                Some(3) => "Photos",
                Some(4) => "Social",
                Some(5) => "News",
                Some(6) => "Maps",
                Some(7) => "Productivity",
                Some(8) => "Accessibility",
                _ => continue,
            };
            if !self.state.groups.contains_key(name) {
                groups.entry(name.into()).or_default().push(app.key.clone());
            }
        }
        groups
    }
}

impl Engine {
    /// Project the filtered results onto a page. The numeric offsets are indices
    /// into the active result set, so hidden apps never contribute to the rail.
    pub(super) fn drawer(&self, r: &Value) -> Value {
        let mut result = self.query(r);
        let keys = result["keys"].as_array().unwrap();
        let size = num(r, "capacity").max(1) as usize;
        let paged = self.state.get("style") == 1;
        let pages = if paged {
            keys.len().div_ceil(size).max(1)
        } else {
            1
        };
        let requested = num(r, "index");
        let index = if self.state.get("cycle") == 1 {
            requested.rem_euclid(pages as i32)
        } else {
            requested.clamp(0, pages as i32 - 1)
        };
        let mut rail = Vec::new();
        let mut seen = BTreeSet::new();
        if !paged
            && (self.state.get("letters") == 1 || self.state.get("fast") == 1)
            && keys.len() > size.max(16)
            && num(r, "sort") == 0
            && strv(r, "q").is_empty()
        {
            let apps: BTreeMap<_, _> = self
                .apps
                .iter()
                .map(|a| (a.key.as_str(), a.name.as_str()))
                .collect();
            for (offset, key) in keys.iter().enumerate() {
                let name = key.as_str().unwrap_or("");
                let label = self
                    .state
                    .names
                    .get(name)
                    .map(String::as_str)
                    .or_else(|| apps.get(name).copied())
                    .unwrap_or("");
                let letter = label
                    .trim()
                    .chars()
                    .next()
                    .filter(|c| c.is_alphabetic())
                    .unwrap_or('#')
                    .to_uppercase()
                    .next()
                    .unwrap_or('#');
                if seen.insert(letter) {
                    rail.push(json!([letter, offset]));
                }
            }
        }
        let start = index as usize * size;
        let end = if paged {
            (start + size).min(keys.len())
        } else {
            keys.len()
        };
        result["range"] = json!([start, end]);
        result["pages"] = json!(pages);
        result["index"] = json!(index);
        result["rail"] = json!(rail);
        result
    }
}

impl Engine {
    pub(super) fn find(&self, r: &Value) -> Value {
        let query = strv(r, "q").trim();
        let (sort, used_only) = match (query.is_empty(), num(r, "tab")) {
            (true, 0) => (2, true),
            (true, 1) => (1, true),
            (true, _) => (3, false),
            _ => (0, false),
        };
        let mut matches = self.query(&json!({
            "q":query, "sort":sort, "usedOnly":used_only, "ignoreGrouping":true,
            "limit":if query.is_empty() {24} else {200}
        }));
        if self.state.get("cards") != 0 && self.state.get("calc") == 1 {
            matches["answer"] = crate::experience::calculate(query)["answer"].clone();
        }
        matches
    }
}
