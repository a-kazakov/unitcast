use crate::{
    Answer, AnswerCopy, Kind, Way,
    render::{Render, amount},
};
use std::collections::BTreeSet;
use std::ops::Mul;
use unitcast_catalog::Factor;
use unitcast_converter::{self as display, Preferences};
use unitcast_evaluator::{Amount, Evaluation, Evaluator, factors};
use unitcast_number::{BigInt, Fraction, Function, PreciseCopy, Precision, Scalar};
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
            Evaluation::PointInTime(p) => self.moments(p, eval)?,
            Evaluation::Date(d) => self.dates(*d, eval)?,
            Evaluation::Time(t) => vec![self.clock(*t)],
            Evaluation::Amount(a) => self.quantities(a, eval, prefs)?,
        };
        answers.retain(|a| a.kind != Kind::FromNow || !self.repeats(&a.text, text));
        answers.truncate(self.request.count.clamp(1, 256));
        Some(answers)
    }
    fn quantities(
        &self,
        a: &Amount,
        eval: &Evaluator<'_>,
        prefs: &Preferences,
    ) -> Option<Vec<Answer>> {
        let target = a.target.as_ref().or(a.source.as_ref());
        let answer = match target {
            Some(Target::Percent) => {
                self.single(Kind::Percent, &a.value.mul(&100.into()).ok()?, &[], None)?
            }
            Some(Target::Roman(_)) => {
                use unitcast_number::{ToPrimitive, roman};
                let n = a.value.real()?;
                if !n.is_integer() {
                    return None;
                }
                let text = roman::encode(n.to_integer().to_u32()?)?;
                self.notation(text, &a.value, |_| None)?
            }
            Some(Target::Rational(_)) => {
                let plain = a.value.real()?.to_string();
                self.notation(plain.replace('-', "−"), &a.value, |_| None)?
            }
            Some(Target::NumberBase(radix)) => self.digits(&a.value, *radix)?,
            None if a.dimension.is_none() => {
                let mut rows = vec![self.single(Kind::Number, &a.value, &[], None)?];
                if a.value.real().is_none() && !a.value.is_infinite() {
                    rows.extend(self.polar(&a.value, eval, prefs));
                }
                return Some(rows);
            }
            Some(Target::Unit(u)) if a.target.is_some() => {
                let unit = factors(u);
                self.single(
                    Kind::Quantity,
                    &eval.number_of(&a.value, &unit)?,
                    &unit,
                    self.step(a, eval, &unit).as_ref(),
                )?
            }
            Some(Target::Units(units)) => {
                let units = units.iter().map(|u| factors(u)).collect::<Vec<_>>();
                let Some(value) = a.value.real() else {
                    // Only a real number has a whole part.
                    let unit = units.first()?;
                    let value = eval.number_of(&a.value, unit)?;
                    return Some(vec![self.single(Kind::Quantity, &value, unit, None)?]);
                };
                let row = display::split(&eval.conversion, value, &units, |unit, n| {
                    self.numbers.write(n, self.precision(unit), None).value
                })?;
                self.combined(a, eval, &row)?
            }
            _ => {
                let size = Function::Absolute.apply(std::slice::from_ref(&a.value));
                let value = a.value.real().cloned();
                let is_real = value.is_some();
                let amount = display::Amount {
                    // An infinite amount has no size, so it has the rows of a single unit.
                    value: value
                        .or_else(|| size.ok()?.real().cloned())
                        .or_else(|| eval.conversion.factor_of(&a.unit()))?,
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
                    .filter(|row| is_real || row.parts.len() == 1)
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
        let numbers = self.numbers;
        let longer = move |n: &Scalar| numbers.precise_digits(n, radix);
        let mut a = self.notation(text, number, longer)?;
        a.rounded_at = (!value.mul(scale).is_integer()).then_some(0);
        Some(a)
    }

    /// A number in a notation other than the usual one: its text, followed by the usual number with
    /// its own ways to copy. `longer` has more digits in the same notation.
    fn notation(
        &self,
        text: String,
        number: &Scalar,
        longer: impl Fn(&Scalar) -> Option<PreciseCopy> + Send + Sync + 'static,
    ) -> Option<Answer> {
        let usual = self.single(Kind::Number, number, &[], None)?;
        let mut a = Answer::new(Kind::Digits, text);
        let plain = a.text.replace('−', "-");
        a.copy(Way::Formatted, plain);
        for copy in &usual.copies {
            a.copy(copy.way, copy.text.clone());
        }
        let known = a.copies.iter().map(|c| c.text.clone());
        let known = known.collect::<BTreeSet<_>>();
        let shown = vec![(number.clone(), number.real()?.abs())];
        a.precision(shown, move |list| {
            let digits = list.iter().filter_map(|(n, _)| longer(n));
            let same = digits.map(|n| AnswerCopy {
                way: Way::Precise,
                text: n.text,
                shown: n.shown,
                digits: n.digits,
            });
            let mut known = known.clone();
            let all = same.chain(usual.precise());
            all.filter(|copy| known.insert(copy.text.clone())).collect()
        });
        Some(a)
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
        let (kind, way) = (Kind::Number, Way::Number);
        let mut a = self.composed(kind, way, parts, Precision::Quantity, layout)?;
        a.formatted();
        Some(a)
    }
}
