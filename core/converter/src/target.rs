//! The form in which a query asks for its value. The value is already
//! known, so a target can fail but cannot change the calculation.
use unitcast_catalog::{Conversion, Factor, ScaleError, factors};
use unitcast_number::{Error::*, Fraction, Scalar, ToPrimitive, roman};
use unitcast_parser::{Dimension, Target};

type Calc<T> = Result<T, ScaleError>;

/// An evaluated amount in base units, and the units it was written in.
pub struct Measured<'a> {
    pub conversion: &'a Conversion<'a>,
    pub value: &'a Scalar,
    pub dimension: &'a Dimension,
    pub unit: Vec<Factor>,
}

fn writable(number: &Fraction, target: &Target) -> bool {
    match target {
        Target::Roman(_) => {
            number.is_integer()
                && number
                    .numer()
                    .to_u32()
                    .is_some_and(|n| roman::POSSIBLE.contains(&n))
        }
        Target::Rational(_) => number.denom().to_u32().is_some_and(|n| n <= 1_000_000),
        Target::NumberBase(_) => true,
        _ => false,
    }
}

impl Measured<'_> {
    /// The value in base units of the same or the inverse dimension, by the
    /// convention of the target for counting turns.
    pub fn value_for(&self, unit: &[Factor]) -> Calc<Scalar> {
        let catalog = self.conversion.catalog;
        let target = catalog.dimension(unit).ok_or(OutOfDomain)?;
        let value = self.conversion.turned(self.value, &self.unit, unit)?;
        if target == *self.dimension {
            Ok(value)
        } else if target == self.dimension.inverse() {
            Ok(Scalar::from(1).div(&value)?)
        } else {
            Err(OutOfDomain.into())
        }
    }

    pub fn number_in(&self, unit: &[Factor]) -> Calc<Scalar> {
        self.conversion.number_of(&self.value_for(unit)?, unit)
    }

    /// What the larger parts of a sum leave for its last unit.
    pub fn rest(&self, parts: &[(&[Factor], Fraction)], last: &[Factor]) -> Calc<Scalar> {
        let size = self.conversion.size(last)?;
        let count = |value: &Scalar, unit: &[Factor]| -> Calc<Scalar> {
            let unit = unit.to_vec();
            let part = Measured {
                value,
                unit,
                ..*self
            };
            Ok(part.value_for(last)?.div(&size)?)
        };
        let mut rest = count(self.value, &self.unit)?;
        for (unit, number) in parts {
            let part = self.conversion.size(unit)?.mul(&number.clone().into())?;
            rest = rest.sub(&count(&part, unit)?)?;
        }
        Ok(rest)
    }

    /// The number that answers the query, for a list of units in the first one.
    /// All forms without a unit show the same number.
    pub fn number_for(&self, target: &Target) -> Calc<Scalar> {
        match target {
            Target::Unit(_) | Target::Units(_) => {
                let units = target.units().iter().map(|u| factors(u));
                let units = units.collect::<Vec<_>>();
                for unit in &units {
                    self.conversion.size(unit)?;
                }
                self.number_in(units.first().ok_or(OutOfDomain)?)
            }
            Target::Percent => {
                self.value.real().ok_or(OutOfDomain)?;
                Ok(self.value.mul(&100.into())?)
            }
            _ => {
                let real = self.value.real().ok_or(OutOfDomain)?;
                if writable(real, target) {
                    Ok(self.value.clone())
                } else {
                    Err(OutOfDomain.into())
                }
            }
        }
    }
}
