use crate::{Context, Reader};
use std::panic::{AssertUnwindSafe, catch_unwind};

pub type FormulaUnit = unitcast::FormulaUnit;

#[uniffi::remote(Record)]
pub struct FormulaUnit {
    pub key: String,
    pub symbol: String,
    pub names: Vec<String>,
}

pub type FormulaWords = unitcast::FormulaWords;

#[uniffi::remote(Record)]
pub struct FormulaWords {
    pub units: Vec<FormulaUnit>,
    pub months: Vec<String>,
    pub today: String,
    pub now: String,
}

/// For an app whose platform has a model that turns a phrase into a formula.
#[uniffi::export]
impl Reader {
    /// What the instruction for the model names, or nothing if the context is invalid.
    pub fn formula_words(&self, context: Context) -> Option<FormulaWords> {
        catch_unwind(AssertUnwindSafe(|| {
            let r = context.request(self.zones.clone())?;
            Some(self.engine.formula_words(&r))
        }))
        .unwrap_or_default()
    }

    /// The numbers of the formula that its phrase does not have, or nothing if they could not be compared.
    pub fn foreign_numbers(
        &self,
        phrase: String,
        formula: String,
        context: Context,
    ) -> Option<Vec<String>> {
        catch_unwind(AssertUnwindSafe(|| {
            let r = context.request(self.zones.clone())?;
            Some(self.engine.foreign_numbers(&phrase, &formula, &r))
        }))
        .unwrap_or_default()
    }
}
