//! Gesture recognition and grid snapping in device-independent units.
//! The Android adapter supplies pointer histories and the physical panel size.
use crate::{json, layout::State, num, Value};

pub(super) fn gesture(r: &Value) -> &'static str {
    let dx = num(r, "dx") as i64;
    let dy = num(r, "dy") as i64;
    if r["multi"] == true {
        let turn = (num(r, "turn") as i64 + 180).rem_euclid(360) - 180;
        let span = num(r, "span");
        if turn.abs() > 32 {
            return if turn > 0 { "cw" } else { "ccw" };
        }
        if span > 44 {
            return "spread";
        }
        if span < -44 {
            return "pinch";
        }
        if dy > 44 {
            return "twoDown";
        }
        if dy < -44 {
            return "twoUp";
        }
        return "";
    }
    if dx.abs().max(dy.abs()) <= 37 {
        return if r["twice"] == true { "double" } else { "" };
    }
    if dx.abs() > dy.abs() {
        return if dx > 0 { "right" } else { "left" };
    }
    match (dy > 0, r["twice"] == true) {
        (true, true) => "doubleDown",
        (false, true) => "doubleUp",
        (true, false) => "down",
        (false, false) => "up",
    }
}

impl State {
    pub(super) fn snap(&self, r: &Value) -> Value {
        let page = num(r, "page");
        let (cols, rows) = self.bounds(page);
        let half = self.get("half") == 1 && page >= 0;
        let convert = |key: &str, span: &str, cells: i32| {
            let center = r[key].as_f64().unwrap_or(0.0).clamp(0., cells as f64);
            let size = num(r, span).clamp(1, cells);
            let units = if half { 2.0 } else { 1.0 };
            let pos = (center - 0.5 * size as f64).clamp(0., (cells - size) as f64);
            ((pos * units).round() * 2. / units) as i32
        };
        json!({"x":convert("col","w",cols),"y":convert("row","h",rows)})
    }

    pub(super) fn rectangles(&self, r: &Value) -> Value {
        let page = num(r, "page");
        let (cols, rows) = self.bounds(page);
        let width = num(r, "width").clamp(0, 50000);
        let height = num(r, "height").clamp(0, 50000);
        let x = |v: i32| (v * width + cols) / (2 * cols);
        let y = |v: i32| (v * height + rows) / (2 * rows);
        let mut result = serde_json::Map::new();
        for it in self.items.iter().filter(|i| i.page == page) {
            result.insert(
                it.id.to_string(),
                json!([x(it.x), y(it.y), x(it.x + it.w * 2), y(it.y + it.h * 2)]),
            );
        }
        Value::Object(result)
    }
}

/// Decide on release, using the velocity along the selected page direction.
/// An intentional reverse flick can cancel even after crossing the distance threshold.
pub(super) fn settle_page(r: &Value) -> Value {
    let progress = r["progress"].as_f64().unwrap_or(0.0).clamp(0.0, 1.0);
    let speed = r["velocity"].as_f64().unwrap_or(0.0).clamp(-16.0, 16.0);
    let commit = r["cancel"] != true
        && speed > -1.15
        && (progress >= 0.32 || (progress >= 0.035 && speed >= 0.95));
    let remaining = if commit { 1.0 - progress } else { progress };
    let ms = (92.0 + 196.0 * remaining.sqrt() / (1.0 + 0.16 * speed.abs())).round() as i32;
    json!({"commit":commit,"ms":ms})
}
