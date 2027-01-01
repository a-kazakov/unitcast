#![forbid(unsafe_code)]

mod compile;

fn main() -> std::io::Result<()> {
    compile::compile("../parser/data/weights.txt", "weights.rs", "i32")?;
    compile::compile("../catalog/data/policy.txt", "catalog.rs", "f64")
}
