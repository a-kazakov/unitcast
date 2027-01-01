#![forbid(unsafe_code)]
use serde_json::{Value, json};
use std::{
    io::Write,
    process::{Command, Stdio},
};

#[test]
fn a_stream_preserves_answer_order_and_points_to_the_unknown_word()
-> Result<(), Box<dyn std::error::Error>> {
    let mut run = Command::new(env!("CARGO_BIN_EXE_unitcast-replay"))
        .env(
            "RATES",
            concat!(env!("CARGO_MANIFEST_DIR"), "/../data/corpus/rates-usd.json"),
        )
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .spawn()?;
    let mut input = run.stdin.take().ok_or("no input")?;
    writeln!(
        input,
        "{}",
        json!({"text":"5 km + 0 km","now":"2026-12-30T05:36:00Z","zone":"UTC","count":2})
    )?;
    writeln!(input, "{}", json!({"text":"5 kilometters"}))?;
    drop(input);
    let output = run.wait_with_output()?;
    assert!(output.status.success());
    let mut lines = std::str::from_utf8(&output.stdout)?.lines();
    let answer: Value = serde_json::from_str(lines.next().ok_or("no answer")?)?;
    assert_eq!(answer["parsed"]["text"], "5 kilometers + 0 kilometers");
    let rows = answer["answers"].as_array().ok_or("no rows")?;
    assert_eq!(
        rows.iter().map(|r| r["text"].as_str()).collect::<Vec<_>>(),
        [Some("5 km"), Some("3.11 mi")]
    );
    let error: Value = serde_json::from_str(lines.next().ok_or("no error")?)?;
    assert_eq!(
        error["error"],
        json!({"reason":"UnknownWord","span":{"start":2,"end":13}})
    );
    assert!(lines.next().is_none());
    Ok(())
}
