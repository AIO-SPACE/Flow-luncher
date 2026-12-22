//! Drawer measurements in dp. Widget coordinates count half cells, spans full cells.
use crate::{json, layout::State, num, strv, Value};
impl State {
    pub(super) fn drawer_layout(&self, r: &Value) -> Value {
        let width = num(r, "width").clamp(100, 4000);
        let list = self.get("style") == 2;
        let usable = width - 10 - if r["rail"] == true { 22 } else { 0 };
        let label = num(r, "label").clamp(9, 48);
        let columns = if list {
            1
        } else if self.get("adaptiveDrawer") == 1 {
            let pitch = (self.get("drawerSize") + 16).max(74).max(label * 3 + 29);
            ((width + pitch / 5) / pitch).clamp(2, 12)
        } else {
            self.get("drawerCols")
        };
        let icon = if list {
            40
        } else {
            self.get("drawerSize").min((usable / columns - 6).max(12))
        };
        let lines = if self.get("wrap") == 1 { 2 } else { 1 };
        let caption = if self.get("drawerLabels") == 1 {
            9 + (label * 5 + 3) / 4 * lines
        } else {
            0
        };
        let row = if list {
            60.max(label * lines + 21)
        } else {
            icon + caption + 25
        };
        json!({"columns":columns,"icon":icon,"row":row})
    }
    /// Return the last free rectangle without mutating or reordering the real widget.
    pub(super) fn adjust(&self, r: &Value) -> Result<Value, String> {
        let source = &self.items[self.at(num(r, "id"))?];
        if !source.large() || self.get("locked") == 1 {
            return Err("Widget cannot be edited".into());
        }
        let (cols, rows) = self.bounds(source.page);
        let mut base = source.clone();
        if r["start"].is_object() {
            base.x = num(&r["start"], "x");
            base.y = num(&r["start"], "y");
            base.w = num(&r["start"], "w");
            base.h = num(&r["start"], "h");
            if !self.free(&base) {
                return Err("Invalid starting bounds".into());
            }
        }
        let mut next = base.clone();
        let mut blocked = false;
        let limit = |k: &str, d: i32, l: i32, h: i32| {
            if r[k].is_number() {
                num(r, k).clamp(l, h)
            } else {
                d
            }
        };
        let dx = num(r, "dx").clamp(-48, 48);
        let dy = num(r, "dy").clamp(-48, 48);
        let edge = strv(r, "edge");
        match edge {
            "move" => {
                let step = if self.get("half") == 1 { 1 } else { 2 };
                next.x = (base.x + dx * step).clamp(0, 2 * (cols - base.w));
                next.y = (base.y + dy * step).clamp(0, 2 * (rows - base.h));
                if !self.free(&next) {
                    blocked = true;
                    next = base;
                }
            }
            "corner" => {
                // Shrink first so diagonal moves can clear an adjacent icon.
                // Grow one cell at a time without freezing both axes on collision.
                let w = (base.w + dx).clamp(
                    limit("minW", 1, 1, base.w),
                    limit("maxW", cols, base.w, cols),
                );
                let h = (base.h + dy).clamp(
                    limit("minH", 1, 1, base.h),
                    limit("maxH", rows, base.h, rows),
                );
                next.w = base.w.min(w);
                next.h = base.h.min(h);
                for _ in 0..(w - next.w).max(h - next.h) {
                    if next.w < w {
                        next.w += 1;
                        if !self.free(&next) {
                            next.w -= 1;
                        }
                    }
                    if next.h < h {
                        next.h += 1;
                        if !self.free(&next) {
                            next.h -= 1;
                        }
                    }
                }
                blocked = next.w != w || next.h != h || w != base.w + dx || h != base.h + dy;
            }
            "left" | "right" | "top" | "bottom" => {
                let horizontal = matches!(edge, "left" | "right");
                let leading = matches!(edge, "left" | "top");
                let (size, total, delta, lo, hi) = if horizontal {
                    (base.w, cols, dx, "minW", "maxW")
                } else {
                    (base.h, rows, dy, "minH", "maxH")
                };
                let want = (size + if leading { -delta } else { delta })
                    .clamp(limit(lo, 1, 1, size), limit(hi, total, size, total));
                for n in 1..=(want - size).abs() {
                    let by = n * (want - size).signum();
                    let mut trial = base.clone();
                    if horizontal {
                        trial.w += by;
                        if leading {
                            trial.x -= 2 * by;
                        }
                    } else {
                        trial.h += by;
                        if leading {
                            trial.y -= 2 * by;
                        }
                    }
                    if !self.free(&trial) {
                        blocked = true;
                        break;
                    }
                    next = trial;
                }
            }
            _ => return Err("Invalid handle".into()),
        }
        Ok(json!({"x":next.x,"y":next.y,"w":next.w,"h":next.h,"blocked":blocked}))
    }
}
pub(super) fn end_pull(r: &Value) -> Value {
    let d = num(r, "distance");
    let v = num(r, "velocity");
    let cut = (num(r, "height") / 10).clamp(48, 82);
    json!({"close":v > -480 && (d>=cut || (d>=20 && v>=550))})
}
