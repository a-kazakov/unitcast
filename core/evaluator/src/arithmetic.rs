use super::*;
use unitcast_catalog::Turning;
use unitcast_number::{CheckedDiv, Function, Function::*};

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

    pub(super) fn quantity(&self, magnitude: Scalar, units: &[UnitFactor]) -> Calc<Measure> {
        let u = factors(units);
        let dimension = self.catalog.dimension(&u).ok_or(OutOfDomain)?;
        let zero = self.conversion.zero_of(&u);
        let mut value = magnitude
            .mul(&self.conversion.size(&u)?)?
            .add(&zero.clone().into())?;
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
            source: Some(Source::Units(units.to_owned())),
            zero,
            calendar,
            step: false,
        })
    }

    /// State the unit of an angle, or count it if only the number is needed.
    pub(super) fn angle(&self, m: Measure, unit: &UnitFactor, numeric: bool) -> Calc<Measure> {
        let units = vec![unit.clone()];
        let to = factors(&units);
        let value = self
            .conversion
            .turned(&m.value, &factors(super::unit(&m.source)), &to)?;
        if numeric {
            return Ok(Measure::plain(value.div(&self.conversion.size(&to)?)?));
        }
        Ok(Measure {
            source: Some(Source::Units(units)),
            ..m.with_value(value)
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
        let turned = self.conversion.turned(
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
            None | Some(Source::Percent) => b.source,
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
        source: Option<Source>,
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
            a.calendar.as_ref().and_then(|span| {
                let n = b.value.real()?;
                if divide {
                    Some(span.scale(&Fraction::one().checked_div(n)?))
                } else {
                    Some(span.scale(n))
                }
            })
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
        let size = if m.source == Some(Source::Percent) {
            Scalar::from(Fraction::new(1.into(), 100.into()))
        } else {
            self.conversion.size(&factors(unit(&m.source)))?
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
            values.push(self.conversion.turned(
                &arg.value,
                &factors(unit(&arg.source)),
                &reference,
            )?)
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
                    source: Some(Source::Units(vec![source])),
                    ..Measure::plain(value)
                })
            }
            _ => Ok(Measure::plain(value)),
        }
    }
}
