use jiff::civil::Date;
use std::collections::BTreeMap;
use unitcast_catalog::{base_currency, excluded_rates, main_currencies};
use unitcast_number::{Fraction, Signed, decimal, integer};

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Rates {
    pub date: Date,
    pub values: BTreeMap<String, Fraction>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum InvalidRates {
    Malformed,
    Incomplete,
}

impl Rates {
    /// Exact decimal values for comparing a refreshed feed with the
    /// stored one, independent of trailing zeroes in the JSON.
    pub fn decimals(&self) -> impl Iterator<Item = (&str, String)> {
        self.values.iter().filter_map(|(key, value)| {
            Some((key.as_str(), unitcast_number::finite_decimal(value)?))
        })
    }

    /// Validate the platform's cached feed without turning its decimal
    /// literals into binary floating point. Only the base table is trusted.
    pub fn parse(text: &str) -> Result<Self, InvalidRates> {
        use InvalidRates::*;
        if text.len() > 1_048_576 {
            return Err(Malformed);
        }
        let json: serde_json::Value = serde_json::from_str(text).map_err(|_| Malformed)?;
        let date = json.get("date").and_then(|v| v.as_str()).ok_or(Malformed)?;
        let date = date.parse::<Date>().map_err(|_| Malformed)?;
        let base = base_currency();
        let table = json
            .get(base.to_ascii_lowercase())
            .and_then(|v| v.as_object())
            .ok_or(Incomplete)?;
        let excluded: Vec<_> = excluded_rates().collect();
        let mut values = BTreeMap::new();
        for (code, value) in table {
            if code.is_empty()
                || !code.bytes().all(|b| b.is_ascii_lowercase())
                || excluded.contains(&code.as_str())
            {
                continue;
            }
            if let Some(number) = value.as_number()
                && let Ok(rate) = decimal(number.as_str())
                && rate.is_positive()
            {
                values.insert(code.to_ascii_uppercase(), rate);
            }
        }
        if values.len() < unitcast_catalog::policy::MINIMUM_QUOTES {
            return Err(Incomplete);
        }
        values.insert(base.to_owned(), integer(1));
        if !main_currencies().all(|code| values.contains_key(code)) {
            return Err(Incomplete);
        }
        Ok(Self { date, values })
    }
}
