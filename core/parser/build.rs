#![forbid(unsafe_code)]

#[path = "../policy.rs"]
mod policy;

fn main() -> std::io::Result<()> {
    policy::compile("data/weights.txt", "weights.rs", "i32")
}
