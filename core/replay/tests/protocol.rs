#![forbid(unsafe_code)]
use serde_json::{Value, json};
use std::io::Write;
use std::process::{Command, Stdio};

#[test]
fn replay_reports_every_visible_and_persisted_field() -> Result<(), Box<dyn std::error::Error>> {
    let mut process = Command::new(env!("CARGO_BIN_EXE_unitcast-replay"))
        .env(
            "RATES",
            concat!(env!("CARGO_MANIFEST_DIR"), "/../data/corpus/rates-usd.json"),
        )
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()?;
    process
        .stdin
        .take()
        .ok_or("missing stdin")?
        .write_all(b"{\"text\":\"8 oz\",\"count\":2}\n{\"text\":\"zqxqz\"}\n")?;
    let output = process.wait_with_output()?;
    let metrics = std::str::from_utf8(&output.stderr)?;
    assert!(output.status.success(), "{metrics}");
    let rows = std::str::from_utf8(&output.stdout)?
        .lines()
        .map(serde_json::from_str::<Value>)
        .collect::<Result<Vec<_>, _>>()?;
    let answer: Value = serde_json::from_str(include_str!("response.json"))?;
    let error = json!({"reason":"UnknownWord","span":{"start":0,"end":5}});
    assert_eq!(rows.len(), 2);
    assert_eq!(rows[0], answer);
    assert_eq!(rows[1]["error"], error);
    // A text without an amount has the units that people start with.
    assert_eq!(rows[1]["buttons"][0]["key"], "USD");
    assert!(metrics.contains("First including reader, answer and buttons: "));
    assert!(metrics.contains("rows=2 total_ns="));
    Ok(())
}

#[test]
fn rate_chains_retain_their_operands_and_compute_every_answer() -> std::io::Result<()> {
    let status = Command::new("python3")
        .args([
            "-B",
            "../parity/rate_chains.py",
            env!("CARGO_BIN_EXE_unitcast-replay"),
        ])
        .status()?;
    assert!(status.success(), "independent rate check failed: {status}");
    Ok(())
}
