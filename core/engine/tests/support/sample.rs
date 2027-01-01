#![forbid(unsafe_code)]

const STEP: usize = 8;

/// The largest sweeps check every eighth case of a language, beginning with another
/// one in each language, so that all cases are checked in some of them.
/// UNITCAST_FULL_SWEEPS=1 checks every case in every language.
pub fn takes(language: usize, case: usize) -> bool {
    std::env::var_os("UNITCAST_FULL_SWEEPS").is_some_and(|v| v == "1")
        || language % STEP == case % STEP
}
