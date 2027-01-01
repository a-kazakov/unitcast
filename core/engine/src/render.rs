use super::*;
use std::collections::BTreeSet;
use std::ops::{Mul, Sub};
use unitcast_catalog::{Factor, key, single_id};
use unitcast_converter::{Expression, Row};
use unitcast_number::{Fraction, NumberText, Precision, Scalar, Signed, ToPrimitive, integer};
use unitcast_parser::{
    Constant, Expr, Function, Node, Operator, PrintedWords, UnitFactor, UnitPlace,
};

pub(crate) fn amount(number: &str, symbol: &str) -> String {
    if symbol.chars().any(char::is_alphanumeric) {
        format!("{number} {symbol}")
    } else {
        format!("{number}{symbol}")
    }
}

impl Answer {
    pub(crate) fn new(kind: Kind, text: String) -> Self {
        Self {
            kind,
            number: text.clone(),
            unit: String::new(),
            key: None,
            units: vec![],
            numbers: vec![],
            label: text.clone(),
            text,
            rounded_at: None,
            exact: None,
            copies: vec![],
            precise: vec![],
            may_be_precise: false,
        }
    }

    pub(crate) fn copy(&mut self, way: Way, text: String) {
        let plain = text.replace('−', "-");
        if !self
            .copies
            .iter()
            .any(|c| c.text.replace('−', "-") == plain)
        {
            self.copies.push(AnswerCopy {
                way,
                shown: text.clone(),
                text,
                digits: 0,
            });
        }
    }
    pub(crate) fn formatted(&mut self) {
        self.copy(Way::Formatted, self.text.clone());
    }

    pub(crate) fn annotate(&mut self, note: &str) {
        self.label = if note.is_empty() {
            self.text.clone()
        } else {
            format!("{} ({note})", self.text)
        };
    }
    fn unit(&mut self, symbol: String, keys: Option<String>) {
        if !symbol.is_empty() {
            self.numbers.push(Span {
                start: 0,
                end: self.number.encode_utf16().count(),
            });
        }
        self.text = amount(&self.number, &symbol);
        self.label.clone_from(&self.text);
        self.unit = symbol;
        self.units.extend(keys.clone());
        self.key = keys;
    }

    fn precision(&mut self, numbers: &NumberText, source: &Scalar, shown: &Fraction) {
        self.may_be_precise = true;
        self.precise = numbers
            .precise(source, shown)
            .into_iter()
            .map(|c| AnswerCopy {
                way: if c.decimals {
                    Way::Decimals
                } else {
                    Way::Precise
                },
                text: c.text,
                shown: c.shown,
                digits: c.digits,
            })
            .collect();
    }

    fn exact(&mut self, source: &Scalar, node: &Node, unit: &[Factor], symbol: &str) {
        if self.rounded_at.is_none() {
            return;
        }
        if let Some(form) = source.exact_form() {
            let mut symbols = vec![];
            if collect(node, unit, self.kind == Kind::Percent, &mut symbols).is_some() {
                symbols.retain(|s| s != "1");
                symbols.sort();
                if form.symbols == symbols {
                    return;
                }
            }
            self.copy(Way::Exact, form.text.replace('−', "-"));
            self.exact = Some(ExactAnswer {
                text: amount(&form.text, symbol),
                number: form.text,
                unit: symbol.to_owned(),
            });
        }
    }
}

/// Compare the actual factors of the input with those of the exact form.
/// An expression that merely changes typography adds nothing to the answer.
fn collect(node: &Node, unit: &[Factor], percent: bool, out: &mut Vec<String>) -> Option<()> {
    if out.len() > 64 {
        return None;
    }
    match &node.kind {
        Expr::Number(n, _) if n.is_integer() => out.push(n.to_integer().to_string()),
        Expr::Constant(Constant::Pi) => out.push("π".into()),
        Expr::Constant(Constant::E) => out.push("e".into()),
        Expr::Quantity(n, u)
            if u.iter()
                .map(|f| (&f.id, f.exponent))
                .eq(unit.iter().map(|(id, e)| (id, *e))) =>
        {
            collect(n, unit, percent, out)?
        }
        Expr::Percent(n) if percent => collect(n, unit, percent, out)?,
        Expr::Negate(n) | Expr::Convert(n, _, _) => collect(n, unit, percent, out)?,
        Expr::Binary(Operator::Power, b, p) => {
            let Expr::Number(count, _) = &p.kind else {
                return None;
            };
            if !count.is_integer() {
                return None;
            }
            let power = count.to_u32().filter(|i| (1..=3).contains(i))?;
            for _ in 0..power {
                collect(b, unit, percent, out)?;
            }
        }
        Expr::Binary(_, l, r) => {
            collect(l, unit, percent, out)?;
            collect(r, unit, percent, out)?;
        }
        Expr::Call(f, args, _) => {
            let degree = match f {
                Function::SquareRoot => 2,
                Function::CubeRoot => 3,
                Function::AnyRoot => args.last()?.folded()?.to_u32()?,
                _ => return None,
            };
            let sign = match degree {
                2 => "√",
                3 => "∛",
                4 => "∜",
                _ => return None,
            };
            collect(args.first()?, unit, percent, out)?;
            out.push(sign.into());
        }
        _ => return None,
    }
    Some(())
}

fn superscript(power: i32) -> String {
    power
        .to_string()
        .chars()
        .filter_map(|c| {
            "-0123456789"
                .find(c)
                .and_then(|i| "⁻⁰¹²³⁴⁵⁶⁷⁸⁹".chars().nth(i))
        })
        .collect()
}

pub(crate) fn printed_factors(expr: &[Factor]) -> Vec<UnitFactor> {
    expr.iter()
        .map(|(id, n)| {
            let mut f = UnitFactor::new(single_id(id).unwrap_or(id), *n, Span::default());
            if let Some((count, _)) = id.split_once(' ')
                && let Ok(value) = count.parse()
            {
                f.count = value;
            }
            f
        })
        .collect()
}

impl Engine {
    pub(crate) fn unit_text(
        &self,
        language: &Language,
        expr: &[Factor],
        place: UnitPlace<'_>,
        symbol: bool,
    ) -> String {
        if symbol && let Some(name) = language.shown_as(&preferences::usual(&self.catalog, expr)) {
            return name.to_owned();
        }
        let render = |id: &str, n: i32, position: UnitPlace<'_>| {
            let single = single_id(id).unwrap_or(id);
            let mut s = if symbol {
                language.symbol_of(single, position)
            } else {
                language.name_of(single, position)
            };
            if let Some((count, _)) = id.split_once(' ') {
                s = format!("{count} {s}");
            }
            if n != 1 {
                s.push_str(&superscript(n));
            }
            s
        };
        let mut numerators = expr.iter().filter(|(_, n)| *n > 0).peekable();
        let mut result = String::new();
        while let Some((id, n)) = numerators.next() {
            if !result.is_empty() {
                result.push('·');
            }
            result.push_str(&render(
                id,
                *n,
                if numerators.peek().is_none() {
                    place
                } else {
                    UnitPlace::Each
                },
            ));
        }
        let inverse = result.is_empty();
        for (id, n) in expr.iter().filter(|(_, n)| *n < 0) {
            if !inverse {
                result.push('/');
            } else if !result.is_empty() {
                result.push('·');
            }
            result.push_str(&render(
                id,
                if inverse { *n } else { n.saturating_neg() },
                UnitPlace::Each,
            ));
        }
        result
    }

    pub(crate) fn unit_keys(&self, units: &[Expression]) -> Vec<String> {
        let mut names = units.iter().map(|u| key(u)).collect::<Vec<_>>();
        if let Some(set) = self.catalog.unit_set_of(&names) {
            names.push(set.key.clone());
        }
        names
    }
}

pub(crate) struct Render<'a> {
    pub engine: &'a Engine,
    pub request: &'a Request,
    pub tree: &'a Node,
    pub inputs: &'a [Expression],
    pub numbers: NumberText,
}

impl<'a> Render<'a> {
    pub fn new(
        engine: &'a Engine,
        request: &'a Request,
        tree: &'a Node,
        inputs: &'a [Expression],
    ) -> Self {
        let numbers = NumberText {
            decimal: request.locale.decimal_separator,
            group: request.locale.group_separator,
        };
        Self {
            engine,
            request,
            tree,
            inputs,
            numbers,
        }
    }
    fn precision(&self, unit: &[Factor]) -> Precision {
        let catalog = &self.engine.catalog;
        if let [(id, 1)] = unit
            && id == &catalog.circular
        {
            return Precision::Plain;
        }
        let currency = unit.iter().find(|(name, n)| {
            *n > 0
                && catalog
                    .unit(name)
                    .is_some_and(|u| u.scale.currency.as_ref() == Some(name))
        });
        if let Some((name, _)) = currency {
            let price = catalog
                .conversion(&self.request.rates.values)
                .factor_of(&[(name.clone(), 1)]);
            if price.is_some_and(|p| p > integer(100)) {
                Precision::PreciousMoney
            } else {
                Precision::Money
            }
        } else {
            Precision::Quantity
        }
    }
    fn full_name(&self, expr: &[Factor], value: &Fraction) -> String {
        self.engine.parser.print_unit(
            &printed_factors(expr),
            UnitPlace::After(Some(value)),
            &self.request.locale,
            &self.engine.shown,
        )
    }
    pub(crate) fn lengths(&self, answer: &mut Answer, units: &[Expression]) {
        let mut notes = vec![];
        for (name, _) in units.iter().flatten() {
            let Some(unit) = self
                .engine
                .catalog
                .unit(name)
                .filter(|u| u.length.is_some())
            else {
                continue;
            };
            let written = self
                .inputs
                .iter()
                .flatten()
                .filter_map(|(id, _)| self.engine.catalog.unit(id))
                .filter(|u| u.usual_id() == unit.usual_id())
                .map(|u| &u.id)
                .collect::<BTreeSet<_>>();
            if written.len() == 1 && written.contains(name) {
                continue;
            }
            if let Some(note) = self.engine.shown.length_of(name)
                && !notes.contains(&note)
            {
                notes.push(note);
            }
        }
        answer.annotate(&self.request.locale.with_numbers_of(&notes.join("; "), true));
    }
    pub fn single(
        &self,
        kind: Kind,
        value: &Scalar,
        unit: &[Factor],
        step: Option<&Fraction>,
        main: bool,
    ) -> Option<Answer> {
        let precision = if kind == Kind::Quantity {
            self.precision(unit)
        } else {
            Precision::Plain
        };
        let n = self.numbers.write(value.real()?, precision, step);
        let mut a = Answer::new(kind, n.text);
        let symbol = match kind {
            Kind::Percent => "%".to_owned(),
            Kind::Quantity => self.engine.unit_text(
                &self.engine.shown,
                unit,
                UnitPlace::After(Some(&n.value)),
                true,
            ),
            _ => String::new(),
        };
        a.unit(symbol.clone(), (!unit.is_empty()).then(|| key(unit)));
        a.rounded_at = value.rounded(&n.value).then_some(0);
        a.copy(Way::Number, n.plain.clone());
        if main {
            a.exact(value, self.tree, unit, &symbol);
        }
        a.copy(Way::WithUnits, amount(&n.plain, &symbol));
        if !unit.is_empty() {
            a.copy(Way::WithNames, n.plain + &self.full_name(unit, &n.value));
        }
        a.formatted();
        a.precision(&self.numbers, value, &n.value);
        self.lengths(&mut a, &[unit.to_vec()]);
        Some(a)
    }

    pub fn unusual(&self, value: &Scalar, unit: &[Factor]) -> Answer {
        let has_unit = !unit.is_empty();
        let mut a = Answer::new(
            if has_unit {
                Kind::Quantity
            } else {
                Kind::Number
            },
            self.numbers.scalar(value, has_unit),
        );
        if has_unit {
            a.unit(
                self.engine
                    .unit_text(&self.engine.shown, unit, UnitPlace::After(None), true),
                Some(key(unit)),
            );
        }
        if let Some((x, y)) = value.parts()
            && [x, y].iter().any(|v| {
                let shown = self.numbers.write(v, Precision::Plain, None).value;
                v.abs().sub(shown).abs().mul(integer(1_000_000_000_000)) > v.abs()
            })
        {
            a.rounded_at = Some(0);
        }
        a.formatted();
        a
    }

    pub fn combined(&self, row: &Row, only: Option<&Scalar>, main: bool) -> Answer {
        let units = row.parts.iter().map(|p| p.unit.clone()).collect::<Vec<_>>();
        let mut a = Answer::new(Kind::Combined, String::new());
        a.units = self.engine.unit_keys(&units);
        let keys = units.iter().map(|u| key(u)).collect::<Vec<_>>();
        let set = self.engine.catalog.unit_set_of(&keys);
        let style = set.map(|s| self.engine.shown.style_of(s));
        let signs = set.is_some_and(|s| s.units.first() == keys.first());
        let simple = units.iter().all(|u| {
            matches!(u.as_slice(), [(_, 1)])
                && !self
                    .engine
                    .unit_text(&self.engine.shown, u, UnitPlace::After(None), true)
                    .contains(['·', '/'])
        });
        let named_sep = if simple { " " } else { " + " };
        let joined = style.as_ref().is_some_and(|s| s.joined);
        let sep = if joined {
            ""
        } else if style.is_some() {
            " "
        } else {
            named_sep
        };
        let start = |sep: &str| {
            if row.negative && sep.contains('+') && units.len() > 1 {
                "-("
            } else {
                ""
            }
        };
        let mut printed = start(sep).replace('-', "−");
        let mut plain = start(sep).to_owned();
        let mut named = start(named_sep).to_owned();
        let mut rounded = row.rounded;
        for (i, part) in row.parts.iter().enumerate() {
            let n = self.numbers.write(&part.value, Precision::Quantity, None);
            let symbol = style
                .as_ref()
                .and_then(|s| s.symbols.get(&key(&part.unit)))
                .filter(|name| signs || name.chars().any(char::is_alphabetic))
                .cloned()
                .unwrap_or_else(|| {
                    self.engine.unit_text(
                        &self.engine.shown,
                        &part.unit,
                        UnitPlace::After(Some(&n.value)),
                        true,
                    )
                });
            if i != 0 {
                printed.push_str(sep);
                plain.push_str(sep);
                named.push_str(named_sep);
            }
            let offset = printed.encode_utf16().count();
            let negative = i == 0 && row.negative;
            if negative && start(sep).is_empty() {
                printed.push('−');
                plain.push('-');
            }
            if negative && start(named_sep).is_empty() {
                named.push('-');
            }
            printed.push_str(&n.text);
            a.numbers.push(Span {
                start: offset,
                end: printed.encode_utf16().count(),
            });
            let suffix = if joined {
                symbol.clone()
            } else {
                amount("", &symbol)
            };
            printed.push_str(&suffix);
            plain.push_str(&n.plain);
            plain.push_str(&suffix);
            named.push_str(&n.plain);
            named.push_str(&self.full_name(&part.unit, &n.value));
            if let Some(scalar) = only {
                rounded = scalar.rounded(&n.value);
                a.rounded_at = rounded.then_some(0);
                a.copy(
                    Way::Number,
                    format!("{}{}", if negative { "-" } else { "" }, n.plain),
                );
                if main {
                    a.exact(scalar, self.tree, &part.unit, &symbol);
                }
                a.precision(&self.numbers, scalar, &n.value);
            }
        }
        if !start(sep).is_empty() {
            printed.push(')');
            plain.push(')');
        }
        if !start(named_sep).is_empty() {
            named.push(')');
        }
        a.number.clone_from(&printed);
        a.text = printed;
        a.rounded_at = rounded.then_some(0);
        a.copy(Way::WithUnits, plain);
        a.copy(Way::WithNames, named);
        a.formatted();
        self.lengths(&mut a, &units);
        a
    }
}
