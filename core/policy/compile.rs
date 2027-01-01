//! Compile numeric tables into typed constants, so configuration errors
//! fail the build and reading a weight never parses text during a query.
use std::{collections::BTreeSet, env, fs, io, path::PathBuf};

pub fn constants(data: &str, default_type: &str) -> io::Result<String> {
    let mut output = String::new();
    let mut names = BTreeSet::new();
    for line in data.lines().map(str::trim) {
        if line.is_empty() || line.starts_with('#') {
            continue;
        }
        let invalid = || {
            io::Error::new(
                io::ErrorKind::InvalidData,
                format!("Bad policy row: {line}"),
            )
        };
        let mut fields = line.split_whitespace();
        let name = fields.next().ok_or_else(invalid)?;
        let value = fields.next().ok_or_else(invalid)?;
        let kind = fields.next().unwrap_or(default_type);
        if !name.starts_with(|c: char| c.is_ascii_uppercase())
            || !name
                .bytes()
                .all(|c| c.is_ascii_uppercase() || c == b'_' || c.is_ascii_digit())
            || !names.insert(name)
            || fields.next().is_some()
        {
            return Err(invalid());
        }
        let literal = match kind {
            "i32" => value.parse::<i32>().ok().map(|v| v.to_string()),
            "i64" => value.parse::<i64>().ok().map(|v| v.to_string()),
            "usize" => value.parse::<usize>().ok().map(|v| v.to_string()),
            "f64" => value
                .parse::<f64>()
                .ok()
                .filter(|v| v.is_finite())
                .map(|v| format!("{v:?}")),
            _ => None,
        }
        .ok_or_else(invalid)?;
        output.push_str(&format!("pub const {name}: {kind} = {literal};\n"));
    }
    Ok(output)
}

pub fn compile(source: &str, file: &str, default_type: &str) -> io::Result<()> {
    println!("cargo:rerun-if-changed={source}");
    let out = PathBuf::from(env::var_os("OUT_DIR").ok_or(io::ErrorKind::NotFound)?);
    fs::write(
        out.join(file),
        constants(&fs::read_to_string(source)?, default_type)?,
    )
}
