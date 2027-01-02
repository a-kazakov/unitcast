use super::*;
use unitcast_catalog::{Turning, single_id};
use unitcast_number::{CheckedDiv, Function, Function::*, ToPrimitive, roman};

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
        _ => true,
    }
}

impl Measure {
    fn multiplicative(&self) -> Calc<()> {
        if self.zero.is_zero() {
            Ok(())
        } else {
            Err(OutOfDomain)
        }
    }
    fn multiplier(&self) -> Calc<Scalar> {
        if self.step {
            return Ok(self.value.sub(&self.zero.clone().into())?);
        }
        self.multiplicative()?;
        Ok(self.value.clone())
    }
    pub(super) fn negate(mut self) -> Calc<Self> {
        self.multiplicative()?;
        self.value = self.value.negated();
        self.calendar = self.calendar.map(|c| c.scale(&integer(-1)));
        Ok(self)
    }
}

impl Evaluator<'_> {
    fn defined(&self, m: Measure) -> Calc<Measure> {
        if self.catalog.has_absolute_zero(&m.dimension)
            && (m.value.is_negative() || m.value.real().is_none() && !m.value.is_infinite())
        {
            Err(OutOfDomain)
        } else {
            Ok(m)
        }
    }

    /// Preserve symbolic powers of π instead of inferring them from digits.
    fn size(&self, u: &[Factor]) -> Calc<Scalar> {
        let size = self.conversion.factor_of(u).ok_or(MissingRate)?;
        let mut power = 0i32;
        for (name, n) in u {
            let scale = &self
                .catalog
                .unit(single_id(name).ok_or(OutOfDomain)?)
                .ok_or(OutOfDomain)?
                .scale;
            power = power
                .checked_add(scale.power_of_pi.checked_mul(*n).ok_or(TooLarge)?)
                .ok_or(TooLarge)?;
        }
        if power == 0 {
            return Ok(size.into());
        }
        if power.unsigned_abs() > 128 {
            return Err(TooLarge);
        }
        let coefficient = size
            .checked_div(&unitcast_number::pi().pow(power))
            .ok_or(OutOfDomain)?;
        Ok(Scalar::scaled(coefficient, power)?)
    }

    fn turn(&self, value: &Scalar, source: &[Factor], target: &[Factor]) -> Calc<Scalar> {
        let n = self.conversion.power_of_turn(source, target);
        if n == 0 {
            return Ok(value.clone());
        }
        if n.unsigned_abs() > 128 {
            return Err(TooLarge);
        }
        let turn = Scalar::scaled(integer(2).pow(n), n)?;
        Ok(value.mul(&turn)?)
    }

    fn translated(
        &self,
        value: &Scalar,
        dimension: &Dimension,
        from: &[Factor],
        to: &[Factor],
    ) -> Calc<Scalar> {
        let target = self.catalog.dimension(to).ok_or(OutOfDomain)?;
        let v = self.turn(value, from, to)?;
        if target == *dimension {
            Ok(v)
        } else if target == dimension.inverse() {
            Ok(Scalar::from(1).div(&v)?)
        } else {
            Err(OutOfDomain)
        }
    }

    /// The digits in the requested unit, assuming the value already has
    /// its dimension and convention for counting turns.
    pub fn number_of(&self, value: &Scalar, u: &[Factor]) -> Option<Scalar> {
        let step = value.sub(&self.conversion.zero_of(u).into()).ok()?;
        step.div(&self.size(u).ok()?).ok()
    }

    /// Also handle inverse dimensions and conversions between turn conventions.
    pub fn converted(&self, amount: &Amount, u: &[Factor]) -> Option<Scalar> {
        let value = self
            .translated(&amount.value, &amount.dimension, &amount.unit(), u)
            .ok()?;
        self.number_of(&value, u)
    }

    /// What the larger parts of a sum leave for its last unit. The value is that of a target
    /// of several units, so it counts turns as the first of them does.
    pub fn rest(
        &self,
        amount: &Amount,
        parts: &[(&[Factor], &Fraction)],
        last: &[Factor],
    ) -> Option<Scalar> {
        let size = self.size(last).ok()?;
        let count = |value: &Scalar, from: &[Factor]| {
            let value = self.translated(value, &amount.dimension, from, last).ok()?;
            value.div(&size).ok()
        };
        let mut rest = count(&amount.value, &amount.unit())?;
        for (unit, number) in parts {
            let part = self.size(unit).ok()?.mul(&(*number).clone().into()).ok()?;
            rest = rest.sub(&count(&part, unit)?).ok()?;
        }
        Some(rest)
    }

    pub(super) fn quantity(&self, magnitude: Scalar, units: &[UnitFactor]) -> Calc<Measure> {
        let u = factors(units);
        let dimension = self.catalog.dimension(&u).ok_or(OutOfDomain)?;
        let zero = self.conversion.zero_of(&u);
        let mut value = magnitude.mul(&self.size(&u)?)?.add(&zero.clone().into())?;
        if self.logarithmic(units) {
            value = value.without_form()?;
        }
        let calendar = if dimension
            == self
                .catalog
                .unit(&self.catalog.clock)
                .ok_or(OutOfDomain)?
                .dimension
        {
            magnitude
                .real()
                .and_then(|m| self.calendar(m, units))
                .or_else(|| value.real().cloned().map(CalendarSpan::seconds))
        } else {
            None
        };
        self.defined(Measure {
            value,
            dimension,
            source: Some(Target::Unit(units.to_owned())),
            zero,
            calendar,
            step: false,
        })
    }

    pub(super) fn convert(&self, mut m: Measure, target: &Target, numeric: bool) -> Calc<Measure> {
        let units = match target {
            Target::Unit(u) => u,
            Target::Units(all) => {
                for u in all {
                    self.size(&factors(u))?;
                }
                all.first().ok_or(OutOfDomain)?
            }
            _ => {
                if !writable(m.real()?, target) {
                    return Err(OutOfDomain);
                }
                return Ok(Measure {
                    dimension: m.dimension,
                    source: Some(target.clone()),
                    ..Measure::plain(m.value)
                });
            }
        };
        let to = factors(units);
        let factor = self.size(&to)?;
        let dimension = self.catalog.dimension(&to).ok_or(OutOfDomain)?;
        let value = self.translated(&m.value, &m.dimension, &factors(unit(&m.source)), &to)?;
        if numeric {
            return Ok(Measure::plain(value.div(&factor)?));
        }
        if dimension != m.dimension {
            m.calendar = None;
        }
        Ok(Measure {
            value,
            dimension,
            source: Some(Target::Unit(units.clone())),
            zero: self.conversion.zero_of(&to),
            calendar: m.calendar,
            step: false,
        })
    }

    fn logarithmic(&self, u: &[UnitFactor]) -> bool {
        u.iter().any(|f| {
            self.catalog
                .unit(&f.id)
                .is_some_and(|unit| unit.traits.logarithmic)
        })
    }

    pub(super) fn sum(&self, a: Measure, b: Measure, subtract: bool) -> Calc<Measure> {
        if a.dimension != b.dimension || self.logarithmic(unit(&a.source)) {
            return Err(OutOfDomain);
        }
        let turned = self.turn(
            &b.value,
            &factors(unit(&b.source)),
            &factors(unit(&a.source)),
        )?;
        // The right operand measures a step without an absolute origin.
        let step = turned.sub(&b.zero.into())?;
        let value = if subtract {
            a.value.sub(&step)?
        } else {
            a.value.add(&step)?
        };
        let calendar = a
            .calendar
            .zip(b.calendar)
            .map(|(x, y)| x.plus(if subtract { y.scale(&integer(-1)) } else { y }));
        let source = match a.source {
            None | Some(Target::Percent) => b.source,
            source => source,
        };
        self.defined(Measure {
            value,
            dimension: a.dimension,
            source,
            zero: a.zero,
            calendar,
            step: false,
        })
    }

    fn result(
        &self,
        value: Scalar,
        dimension: Dimension,
        source: Option<Target>,
        calendar: Option<CalendarSpan>,
    ) -> Calc<Measure> {
        let zero = self.conversion.zero_of(&factors(unit(&source)));
        let value = if zero.is_zero() {
            value
        } else {
            value.add(&zero.clone().into())?
        };
        Ok(Measure {
            value,
            dimension,
            source,
            zero,
            calendar,
            step: true,
        })
    }

    pub(super) fn product(&self, a: Measure, b: Measure, divide: bool) -> Calc<Measure> {
        let calendar = if b.is_plain() {
            let factor = b.value.real().and_then(|n| {
                if divide {
                    Fraction::one().checked_div(n)
                } else {
                    Some(n.clone())
                }
            });
            a.calendar.as_ref().zip(factor).map(|(c, n)| c.scale(&n))
        } else if !divide && a.is_plain() {
            b.calendar
                .as_ref()
                .zip(a.value.real())
                .map(|(c, n)| c.scale(n))
        } else {
            None
        };
        let dimension = if divide {
            a.dimension.quotient(&b.dimension)
        } else {
            a.dimension.product(&b.dimension)
        };
        let source = source::product(self.catalog, &a, &b, divide, &dimension);
        let (x, y) = (a.multiplier()?, b.multiplier()?);
        let value = if divide { x.div(&y)? } else { x.mul(&y)? };
        self.result(value, dimension, source, calendar)
    }

    pub(super) fn power(&self, base: Measure, exponent: Scalar) -> Calc<Measure> {
        base.multiplicative()?;
        let value = base.value.pow(&exponent)?;
        if base.is_plain() {
            return Ok(Measure::plain(value));
        }
        let power = exponent.real().ok_or(OutOfDomain)?;
        self.result(
            value,
            base.dimension.power(power),
            source::raised(unit(&base.source), power),
            None,
        )
    }

    fn root(&self, m: Measure, n: Fraction) -> Calc<Measure> {
        m.multiplicative()?;
        let power = Fraction::one().checked_div(&n).ok_or(OutOfDomain)?;
        let value = if n == integer(2) {
            SquareRoot.apply(&[m.value])?
        } else if n == integer(3) {
            CubeRoot.apply(&[m.value])?
        } else {
            AnyRoot.apply(&[m.value, n.into()])?
        };
        self.result(
            value,
            m.dimension.power(&power),
            source::raised(unit(&m.source), &power),
            None,
        )
    }

    fn in_unit(&self, f: Function, m: Measure) -> Calc<Measure> {
        let size = if m.source == Some(Target::Percent) {
            Scalar::from(Fraction::new(1.into(), 100.into()))
        } else {
            self.size(&factors(unit(&m.source)))?
        };
        let zero: Scalar = m.zero.clone().into();
        let number = m.value.sub(&zero)?.div(&size)?;
        let result = f.apply(&[number])?.mul(&size)?.add(&zero)?;
        Ok(m.with_value(result))
    }

    pub(super) fn call(
        &self,
        f: Function,
        mut arguments: Vec<Measure>,
        angle: Option<&UnitFactor>,
    ) -> Calc<Measure> {
        if f.arity().is_some_and(|n| n != arguments.len()) {
            return Err(OutOfDomain);
        }
        // A remainder uses a quotient, a hypotenuse squares each side.
        // Neither operation is defined on a point with an arbitrary origin.
        if matches!(f, Modulo | Hypotenuse) {
            for arg in &mut arguments {
                if f == Modulo && arg.step {
                    arg.value = arg.multiplier()?;
                } else {
                    arg.multiplicative()?;
                }
            }
        }
        let mut args = arguments.into_iter();
        let first = args.next().ok_or(OutOfDomain)?;
        match f {
            Power => return self.power(first, args.next().ok_or(OutOfDomain)?.value),
            SquareRoot => return self.root(first, integer(2)),
            CubeRoot => return self.root(first, integer(3)),
            AnyRoot => return self.root(first, args.next().ok_or(OutOfDomain)?.real()?.clone()),
            Sum => return args.try_fold(first, |total, arg| self.sum(total, arg, false)),
            Absolute | Re | Im | Conjugate | Truncate | Floor | Ceiling | Round => {
                return self.in_unit(f, first);
            }
            _ => {}
        }
        let reference = factors(unit(&first.source));
        let scaled = |arg: &Measure| {
            !arg.zero.is_zero()
                || self.catalog.turning(&factors(unit(&arg.source))) == Some(Turning::Cycle)
        };
        let mut has_scale = scaled(&first);
        let mut values = vec![first.value.clone()];
        for arg in args {
            has_scale |= scaled(&arg);
            values.push(self.turn(&arg.value, &factors(unit(&arg.source)), &reference)?)
        }
        let mut value = f.apply(&values)?;
        if has_scale {
            value = value.without_form()?
        }
        match f {
            Average | Median | Minimum | Maximum | Hypotenuse => Ok(first.with_value(value)),
            Modulo | StandardDeviation => {
                if !first.zero.is_zero() {
                    value = value.add(&first.zero.clone().into())?;
                }
                Ok(first.with_value(value))
            }
            Variance => {
                let power = integer(2);
                Ok(Measure {
                    dimension: first.dimension.power(&power),
                    source: source::raised(unit(&first.source), &power),
                    ..Measure::plain(value)
                })
            }
            Argument | ArcSine | ArcCosine | ArcTangent | ArcCotangent | ArcSecant
            | ArcCosecant => {
                let source = match angle {
                    Some(u) => u.clone(),
                    None => UnitFactor::new(
                        self.catalog.angles.first().ok_or(OutOfDomain)?,
                        1,
                        Span::default(),
                    ),
                };
                Ok(Measure {
                    source: Some(Target::Unit(vec![source])),
                    ..Measure::plain(value)
                })
            }
            _ => Ok(Measure::plain(value)),
        }
    }
}
