//! Print an up-to-date reference for Flow's public preferences and gesture defaults.
use flowrust::Engine;
use serde_json::json;
fn main() {
    let schema = Engine::default().request(json!({"op":"schema"}));
    let data: Vec<_> = schema["settings"]
        .as_array()
        .unwrap()
        .iter()
        .filter(|d| d["key"] != "folderRows" && d["key"] != "folderCols")
        .collect();
    println!("# Flow Rust controls\n\nThe Rust engine exposes {} preferences. The table shows fresh-install values.\n",data.len());
    println!("|Section|Setting|Default|Choices|\n|---|---|---|---|");
    for d in data {
        let opt = d["options"].as_array().unwrap();
        let (choices, default) = if opt.is_empty() {
            (
                format!("{} to {}", d["min"], d["max"]),
                d["default"].to_string(),
            )
        } else {
            (
                opt.iter()
                    .map(|k| k.as_str().unwrap())
                    .collect::<Vec<_>>()
                    .join(", "),
                opt[d["default"].as_u64().unwrap() as usize]
                    .as_str()
                    .unwrap()
                    .to_string(),
            )
        };
        println!(
            "|{}|{}|{}|{}|",
            d["section"].as_str().unwrap(),
            d["label"].as_str().unwrap(),
            default,
            choices
        );
    }
    println!("\n## Gesture assignments\n\n|Gesture|Default action|\n|---|---|");
    for g in schema["gestures"].as_array().unwrap() {
        let action = schema["actions"]
            .as_array()
            .unwrap()
            .iter()
            .find(|a| a[0] == g[2])
            .unwrap();
        println!(
            "|{}|{}|",
            g[1].as_str().unwrap(),
            action[1].as_str().unwrap()
        );
    }
}
