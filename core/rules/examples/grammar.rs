//! Print the validated grammar for the registered rules.
fn main() -> Result<(), unitcast_parser::ConfigError> {
    print!("{}", unitcast_parser::grammar(&unitcast_rules::rules())?);
    Ok(())
}
