#![forbid(unsafe_code)]
//! Index the language folders at build time. Only the selected languages
//! need to be parsed, and all strings are borrowed from the binary.
use std::{
    env, fs,
    io::{self, Write},
    path::PathBuf,
};

fn main() -> io::Result<()> {
    let root = PathBuf::from("../data/language");
    println!("cargo:rerun-if-changed={}", root.display());
    let out = env::var_os("OUT_DIR").ok_or(io::ErrorKind::NotFound)?;
    let mut file = fs::File::create(PathBuf::from(out).join("files.rs"))?;
    writeln!(file, "&[")?;
    for row in fs::read_to_string(root.join("languages.txt"))?.lines() {
        let code = row
            .split_whitespace()
            .next()
            .ok_or(io::ErrorKind::InvalidData)?;
        if !code.chars().all(|c| c.is_ascii_alphabetic()) {
            return Err(io::ErrorKind::InvalidData.into());
        }
        writeln!(file, "LanguageFiles {{ code: {code:?},")?;
        for field in ["words", "calendar", "names", "units", "places"] {
            let path = format!("{code}/{field}.txt");
            if root.join(&path).is_file() {
                writeln!(
                    file,
                    r#"{field}: include_str!(concat!(env!("CARGO_MANIFEST_DIR"),"/../data/language/{path}")),"#
                )?;
            } else if matches!(field, "units" | "places") {
                writeln!(file, "{field}: \"\",")?;
            } else {
                return Err(io::Error::new(io::ErrorKind::NotFound, path));
            }
        }
        writeln!(file, "}},")?;
    }
    writeln!(file, "]")
}
