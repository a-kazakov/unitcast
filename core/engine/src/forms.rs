use crate::{
    Answer, AnswerCopy, Kind, Way,
    moments::Moment,
    render::{Render, amount},
};
use std::collections::BTreeSet;
use std::ops::Mul;
use unitcast_catalog::{Factor, single_id};
use unitcast_converter::{self as display, Preferences};
use unitcast_evaluator::{Amount, Evaluation, Evaluator, factors};
use unitcast_number::{BigInt, Fraction, Function, One, Precision, Scalar};
use unitcast_number::{CheckedDiv, Signed};
use unitcast_parser::{Target, UnitPlace};

impl Render<'_> {
    pub fn forms(
        &self,
        result: &Evaluation,
        text: &str,
        eval: &Evaluator<'_>,
        prefs: &Preferences,
    ) -> Option<Vec<Answer>> {
        let mut answers = match result {
            Evaluation::PointInTime(p) => self.moments(Moment {
                at: &p.at,
                zone: &p.zone,
                day: p.is_day,
                target: p.target.as_ref(),
                written: p.written_as.as_ref(),
            })?,
            Evaluation::Amount(a) => self.quantities(a, eval, prefs)?,
        };
        answers.retain(|a| {
            a.kind != Kind::FromNow || a.text.to_lowercase() != text.trim().to_lowercase()
        });
        answers.truncate(self.request.count.clamp(1, 256));
        Some(answers)
    }
    fn quantities(
        &self,
        a: &Amount,
        eval: &Evaluator<'_>,
        prefs: &Preferences,
    ) -> Option<Vec<Answer>> {
        let Some(value) = a.value.real() else {
            return self.unusual_forms(a, eval, prefs);
        };
        let target = a.target.as_ref().or(a.source.as_ref());
        let answer = match target {
            Some(Target::Percent) => {
                self.single(Kind::Percent, &a.value.mul(&100.into()).ok()?, &[], None)?
            }
            Some(Target::Roman(_)) => {
                use unitcast_number::{ToPrimitive, roman};
                let n = value;
                if !n.is_integer() {
                    return None;
                }
                let text = roman::encode(n.to_integer().to_u32()?)?;
                let mut answer = Answer::new(Kind::Digits, text.clone());
                answer.copy(Way::Number, text);
                answer
            }
            Some(Target::Rational(_)) => {
                let plain = value.to_string();
                let mut answer = Answer::new(Kind::Digits, plain.replace('-', "−"));
                answer.copy(Way::Number, plain);
                answer
            }
            Some(Target::NumberBase(radix)) => self.digits(&a.value, *radix)?,
            Some(Target::Units(units)) => {
                let units = units.iter().map(|u| factors(u)).collect::<Vec<_>>();
                let row = display::split(&eval.conversion, value, &units, |unit, n| {
                    self.numbers.write(n, self.precision(unit), None).value
                })?;
                self.combined(a, eval, &row)?
            }
            None if a.dimension.is_none() => self.single(Kind::Number, &a.value, &[], None)?,
            Some(Target::Unit(u)) if a.target.is_some() => {
                let unit = factors(u);
                self.single(
                    Kind::Quantity,
                    &eval.number_of(&a.value, &unit)?,
                    &unit,
                    self.step(a, eval, &unit).as_ref(),
                )?
            }
            _ => {
                let amount = display::Amount {
                    value: value.clone(),
                    dimension: a.dimension.clone(),
                    source: a.source.as_ref().map(|_| a.unit()),
                    written: a.is_written,
                    inputs: self.inputs.to_vec(),
                    parts: a
                        .parts
                        .iter()
                        .map(|p| (p.unit.clone(), p.number.clone()))
                        .collect(),
                };
                let rows = self.engine.families.rank(
                    &self.engine.catalog,
                    &self.request.rates.values,
                    &amount,
                    prefs,
                    self.request.count.clamp(1, 256),
                );
                return rows
                    .iter()
                    .enumerate()
                    .map(|(i, row)| {
                        if row.key.contains('+') {
                            return self.combined(a, eval, row);
                        }
                        let part = row.parts.first()?;
                        let scalar = eval.converted(a, &part.unit)?;
                        let step = if i == 0 {
                            self.step(a, eval, &part.unit)
                        } else {
                            None
                        };
                        self.single(Kind::Quantity, &scalar, &part.unit, step.as_ref())
                    })
                    .collect();
            }
        };
        Some(vec![answer])
    }

    // A displayed total should still show a change of one of the smallest
    // written parts, even when ordinary quantity rounding would hide it.
    fn step(&self, a: &Amount, eval: &Evaluator<'_>, unit: &[Factor]) -> Option<Fraction> {
        let part = a.parts.last()?;
        if eval.catalog.dimension(unit)? != a.dimension {
            return None;
        }
        eval.conversion
            .factor_of(&[(part.unit.clone(), 1)])?
            .checked_div(&eval.conversion.factor_of(unit)?)
    }

    fn digits(&self, number: &Scalar, radix: u32) -> Option<Answer> {
        let value = number.real()?;
        let text = self.numbers.digits(value, radix, 12).ok()?;
        let places = text
            .split_once(self.request.locale.decimal_separator)
            .map_or(0, |(_, s)| s.len());
        let scale = BigInt::from(radix).pow(u32::try_from(places).ok()?);
        let mut a = Answer::new(Kind::Digits, text);
        a.rounded_at = (!value.mul(scale).is_integer()).then_some(0);
        let (numbers, plain) = (self.numbers, a.text.replace('−', "-"));
        a.copy(Way::Number, plain.clone());
        a.precision(vec![(number.clone(), value.abs())], move |list| {
            let digits = list
                .iter()
                .filter_map(|(n, _)| numbers.precise_digits(n, radix));
            let longer = digits.filter(|copy| copy.text != plain);
            let copies = longer.map(|n| AnswerCopy {
                way: Way::Precise,
                text: n.text,
                shown: n.shown,
                digits: n.digits,
            });
            copies.collect()
        });
        Some(a)
    }

    fn ordered_base_units(&self, amount: &Amount) -> Option<Vec<Factor>> {
        let catalog = &self.engine.catalog;
        let mut bases = catalog.base_units(&amount.dimension)?;
        // The dimension map is canonical. Equal exponents on display follow
        // the order in which their dimensions first occur in the expression.
        let order = self
            .inputs
            .iter()
            .flatten()
            .filter_map(|(name, _)| catalog.unit(single_id(name)?))
            .flat_map(|unit| unit.dimension.0.keys())
            .collect::<Vec<_>>();
        bases.sort_by_key(|(name, power)| {
            let index = catalog
                .unit(name)
                .and_then(|u| u.dimension.0.keys().next())
                .and_then(|base| order.iter().position(|key| *key == base))
                .unwrap_or(usize::MAX);
            (std::cmp::Reverse(*power), index)
        });
        Some(bases)
    }
    fn unusual_forms(
        &self,
        a: &Amount,
        eval: &Evaluator<'_>,
        prefs: &Preferences,
    ) -> Option<Vec<Answer>> {
        let catalog = &self.engine.catalog;
        let source = a.unit();
        let mut bases = BTreeSet::new();
        let simple = !source.is_empty()
            && source.len() <= 2
            && source.iter().all(|(id, _)| {
                single_id(id)
                    .and_then(|name| catalog.unit(name))
                    .is_some_and(|u| u.dimension.0.keys().all(|base| bases.insert(base)))
            });
        let unit = if a.target.is_some() || simple {
            source
        } else if a.dimension.is_none() {
            vec![]
        } else {
            let members = self
                .engine
                .families
                .related(catalog, &source)
                .filter(|m| m.dimension == a.dimension)
                .filter_map(|m| m.units.first())
                .collect::<Vec<_>>();
            members
                .iter()
                .copied()
                .find(|u| eval.conversion.factor_of(u).is_some_and(|n| n.is_one()))
                .or_else(|| members.first().copied())
                .cloned()
                .or_else(|| self.ordered_base_units(a))?
        };
        let value = if unit.is_empty() {
            a.value.clone()
        } else {
            eval.number_of(&a.value, &unit)?
        };
        let mut rows = vec![self.unusual(&value, &unit)?];
        if unit.is_empty()
            && !value.is_infinite()
            && let Some(polar) = self.polar(&value, eval, prefs)
        {
            rows.push(polar)
        }
        Some(rows)
    }

    fn polar(&self, value: &Scalar, eval: &Evaluator<'_>, prefs: &Preferences) -> Option<Answer> {
        let c = &self.engine.catalog;
        let first = vec![(c.angles.first()?.clone(), 1)];
        let unit = prefs
            .uses
            .iter()
            .find(|(k, _)| c.angles.contains(k))
            .map(|(id, _)| vec![(id.clone(), 1)])
            .or_else(|| {
                self.engine
                    .families
                    .related(c, &first)
                    .next()?
                    .units
                    .first()
                    .cloned()
            })?;
        let size = Function::Absolute.apply(std::slice::from_ref(value)).ok()?;
        let angle = Function::Argument.apply(std::slice::from_ref(value)).ok()?;
        let angle = eval.number_of(&angle, &unit)?;
        let symbol = self
            .engine
            .unit_text(&self.engine.shown, &unit, UnitPlace::After(None), true);
        let layout = move |n: &[(&str, &Fraction)]| match n {
            [(size, _), (angle, _)] => format!("{size} ∠ {}", amount(angle, &symbol)),
            _ => String::new(),
        };
        let parts = vec![size, angle];
        self.composed(
            Kind::Number,
            Way::Number,
            parts,
            Precision::Quantity,
            layout,
        )
    }
}
