#![forbid(unsafe_code)]
//! Index the language folders at build time. Only the selected languages
//! need to be parsed, and all strings are borrowed from the binary.
use std::{
    collections::BTreeMap,
    env, fs,
    io::{self, Write},
    path::{Path, PathBuf},
};

/// Each translation repeats the same place names in the first column.
/// Store a byte offset into one shared list alongside the local forms.
#[derive(Default)]
struct Places {
    names: String,
    starts: BTreeMap<String, u16>,
}
impl Places {
    fn add(&mut self, source: &Path, forms: &Path) -> io::Result<Vec<u16>> {
        let mut offsets = Vec::new();
        let mut local = String::new();
        if source.is_file() {
            for row in fs::read_to_string(source)?.lines() {
                if row.starts_with('#') || row.is_empty() {
                    continue;
                }
                let (name, spellings) = row.split_once('|').ok_or(io::ErrorKind::InvalidData)?;
                let offset = if let Some(&position) = self.starts.get(name) {
                    position
                } else {
                    let position = u16::try_from(self.names.len())
                        .map_err(|_| io::Error::other("Place table needs wider offsets"))?;
                    self.starts.insert(name.into(), position);
                    self.names.push_str(name);
                    self.names.push('\n');
                    position
                };
                offsets.push(offset);
                local.push_str(spellings);
                local.push('\n');
            }
        }
        fs::write(forms, local)?;
        Ok(offsets)
    }
}

fn main() -> io::Result<()> {
    let root = PathBuf::from("../data/language");
    println!("cargo:rerun-if-changed={}", root.display());
    let out = PathBuf::from(env::var_os("OUT_DIR").ok_or(io::ErrorKind::NotFound)?);
    let mut file = fs::File::create(out.join("files.rs"))?;
    let mut places = Places::default();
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
        let offsets = places.add(
            &root.join(code).join("places.txt"),
            &out.join(format!("{code}.txt")),
        )?;
        writeln!(file, "place_offsets: &{offsets:?},")?;
        writeln!(
            file,
            r#"place_forms: include_str!(concat!(env!("OUT_DIR"),"/{code}.txt")),"#
        )?;
        for field in ["words", "calendar", "names", "units"] {
            let path = format!("{code}/{field}.txt");
            if root.join(&path).is_file() {
                writeln!(
                    file,
                    r#"{field}: include_str!(concat!(env!("CARGO_MANIFEST_DIR"),"/../data/language/{path}")),"#
                )?;
            } else if field == "units" {
                writeln!(file, "{field}: \"\",")?;
            } else {
                return Err(io::Error::new(io::ErrorKind::NotFound, path));
            }
        }
        writeln!(file, "}},")?;
    }
    fs::write(out.join("place-keys.txt"), places.names)?;
    writeln!(file, "]")
}
