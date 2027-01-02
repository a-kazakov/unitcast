use super::*;
use std::collections::BTreeSet;
use std::ops::Neg;
use std::sync::{Arc, OnceLock};
use unitcast_catalog::{Factor, key, single_id};
use unitcast_converter::{Expression, Part, Row};
use unitcast_number::{
    Fraction, NumberText, Precision, Scalar, ToPrimitive, WrittenNumber, integer,
};
use unitcast_parser::{Constant, Expr, Function, Node, Operator, PrintedWords, Query, UnitPlace};

pub(crate) fn amount(number: &str, symbol: &str) -> String {
    // A superscript keeps the spacing of the base symbol.
    if symbol
        .chars()
        .any(|c| c.is_alphanumeric() && !"⁰¹²³⁴⁵⁶⁷⁸⁹".contains(c))
    {
        format!("{number} {symbol}")
    } else {
        format!("{number}{symbol}")
    }
}

/// Clones of one answer share its numeric expression and any verified digits.
#[derive(Debug)]
pub(crate) struct CopyMenu {
    numbers: NumberText,
    source: Scalar,
    shown: Fraction,
    copies: OnceLock<Vec<AnswerCopy>>,
}

impl PartialEq for CopyMenu {
    fn eq(&self, other: &Self) -> bool {
        self.numbers == other.numbers && self.source == other.source && self.shown == other.shown
    }
}
impl Eq for CopyMenu {}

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
            precision: None,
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
        self.precision = Some(Arc::new(CopyMenu {
            numbers: *numbers,
            source: source.clone(),
            shown: shown.clone(),
            copies: OnceLock::new(),
        }));
    }

    #[cfg(test)]
    pub(crate) fn precision_ready(&self) -> bool {
        self.precision
            .as_ref()
            .is_some_and(|menu| menu.copies.get().is_some())
    }

    /// Additional verified digits for the selected answer. Request these on
    /// a worker thread when opening its copy menu. A tap uses `copies` alone.
    pub fn precise(&self) -> Vec<AnswerCopy> {
        let Some(menu) = &self.precision else {
            return vec![];
        };
        menu.copies
            .get_or_init(|| {
                menu.numbers
                    .precise(&menu.source, &menu.shown)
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
                    .collect()
            })
            .clone()
    }

    /// A rounded number needs its exact form. Below a complete decimal, a
    /// fraction is worth a line only if it is shorter than the decimal
    /// without the zeros at its end.
    fn exact(
        &mut self,
        source: &Scalar,
        shown: &WrittenNumber,
        node: &Node,
        unit: &[Factor],
        symbol: &str,
    ) {
        let complete = self.rounded_at.is_none();
        if complete && shown.value.is_integer() {
            return;
        }
        if let Some(form) = source.exact_form() {
            let decimal = shown.plain.trim_end_matches('0');
            if complete && form.text.chars().count() >= decimal.chars().count() {
                return;
            }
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

#[cfg(test)]
pub(crate) fn printed_factors(expr: &[Factor]) -> Vec<unitcast_parser::UnitFactor> {
    expr.iter()
        .map(|(id, n)| {
            let mut f =
                unitcast_parser::UnitFactor::new(single_id(id).unwrap_or(id), *n, Span::default());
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
        self.composed_text(language, expr, place, symbol)
    }

    fn composed_text(
        &self,
        language: &Language,
        expr: &[Factor],
        place: UnitPlace<'_>,
        symbol: bool,
    ) -> String {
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
    pub(crate) fn precision(&self, unit: &[Factor]) -> Precision {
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
            if price.is_some_and(|p| p > integer(unitcast_catalog::policy::PRECIOUS_PRICE)) {
                Precision::PreciousMoney
            } else {
                Precision::Money
            }
        } else {
            Precision::Quantity
        }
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
    /// The number and the unit of an amount, alone or as a part of a sum.
    fn written(
        &self,
        value: &Fraction,
        unit: &[Factor],
        step: Option<&Fraction>,
    ) -> (WrittenNumber, String) {
        let n = self.numbers.write(value, self.precision(unit), step);
        let place = UnitPlace::After(Some(&n.value));
        let symbol = self.engine.unit_text(&self.engine.shown, unit, place, true);
        (n, symbol)
    }

    pub fn single(
        &self,
        kind: Kind,
        value: &Scalar,
        unit: &[Factor],
        step: Option<&Fraction>,
        main: bool,
    ) -> Option<Answer> {
        self.rounded_to(kind, value, value.real()?, unit, step, main)
    }

    /// The value shown can be rounded already, as in what is left of a sum.
    fn rounded_to(
        &self,
        kind: Kind,
        value: &Scalar,
        shown: &Fraction,
        unit: &[Factor],
        step: Option<&Fraction>,
        main: bool,
    ) -> Option<Answer> {
        let (n, symbol) = if kind == Kind::Quantity {
            self.written(shown, unit, step)
        } else {
            let sign = if kind == Kind::Percent { "%" } else { "" };
            let n = self.numbers.write(shown, Precision::Plain, step);
            (n, sign.to_owned())
        };
        let mut a = Answer::new(kind, n.text.clone());
        a.unit(symbol.clone(), (!unit.is_empty()).then(|| key(unit)));
        a.rounded_at = value.rounded(&n.value).then_some(0);
        a.copy(Way::Number, n.plain.clone());
        if main {
            a.exact(value, &n, self.tree, unit, &symbol);
        }
        a.copy(Way::WithUnits, amount(&n.plain, &symbol));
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
        a.rounded_at = self.numbers.complex_rounded(value).then_some(0);
        a.formatted();
        a
    }

    /// The parts of a text that are not read as their own unit, or nothing
    /// if the shown language does not read the text at all.
    fn misread(
        &self,
        units: &[Expression],
        parts: &[(WrittenNumber, String)],
    ) -> Option<Vec<usize>> {
        let mut text = String::new();
        let mut places = vec![];
        for (n, symbol) in parts {
            if !text.is_empty() {
                text.push(' ');
            }
            let start = text.encode_utf16().count();
            text.push_str(&amount(&n.text, symbol));
            places.push(start..text.encode_utf16().count());
        }
        let query = Query {
            text,
            ..Engine::plain_query(self.request)
        };
        let tree = self.engine.shown_parser()?.parse(&query).ok()?.tree;
        let usual = |unit: &[Factor]| preferences::usual(&self.engine.catalog, unit);
        let found = session::written(&tree);
        let is_read = |(place, unit): (&std::ops::Range<usize>, &Expression)| {
            found.iter().any(|factors| {
                factors
                    .iter()
                    .all(|f| place.start <= f.span.start && f.span.end <= place.end)
                    && usual(&unitcast_evaluator::factors(factors)) == usual(unit)
            })
        };
        let wrong = places.iter().zip(units).enumerate();
        Some(
            wrong
                .filter(|(_, part)| !is_read(*part))
                .map(|(i, _)| i)
                .collect(),
        )
    }

    /// Each symbol that means something else in this sum gives way to the
    /// next longer name of its unit, if the sum is read correctly then.
    fn distinguish(&self, units: &[Expression], parts: &mut [(WrittenNumber, String)]) {
        let wrong = self.misread(units, parts).unwrap_or_default();
        if wrong.is_empty() {
            return;
        }
        let mut longer = parts.to_vec();
        for (i, (unit, part)) in units.iter().zip(&mut longer).enumerate() {
            if !wrong.contains(&i) {
                continue;
            }
            let place = UnitPlace::After(Some(&part.0.value));
            let language = &self.engine.shown;
            let name = [true, false]
                .map(|short| self.engine.composed_text(language, unit, place, short))
                .into_iter()
                .find(|name| *name != part.1);
            if let Some(name) = name {
                part.1 = name;
            }
        }
        if self.misread(units, &longer).is_some_and(|w| w.is_empty()) {
            parts.clone_from_slice(&longer);
        }
    }

    /// A sum is its parts as they are written alone, with a space between
    /// them. A single part that is left is an ordinary quantity.
    pub fn combined(&self, row: &Row, only: Option<&Scalar>, main: bool) -> Option<Answer> {
        let units = row.parts.iter().map(|p| p.unit.clone()).collect::<Vec<_>>();
        let signed = |i: usize, part: &Part| {
            if i == 0 && row.negative {
                part.value.clone().neg()
            } else {
                part.value.clone()
            }
        };
        if let ([part], Some(value)) = (row.parts.as_slice(), only) {
            let shown = signed(0, part);
            let mut a = self.rounded_to(Kind::Quantity, value, &shown, &part.unit, None, main)?;
            a.kind = Kind::Combined;
            a.key = None;
            a.units = self.engine.unit_keys(&units);
            return Some(a);
        }
        let mut rounded = row.rounded;
        let mut parts = vec![];
        for (i, part) in row.parts.iter().enumerate() {
            let value = signed(i, part);
            let (n, symbol) = self.written(&value, &part.unit, None);
            rounded |= n.value != part.value;
            parts.push((n, symbol));
        }
        self.distinguish(&units, &mut parts);
        let mut printed = String::new();
        let mut plain = String::new();
        let mut numbers = vec![];
        for (i, (n, symbol)) in parts.iter().enumerate() {
            if i != 0 {
                printed.push(' ');
                plain.push(' ');
            }
            let start = printed.encode_utf16().count();
            numbers.push(Span {
                start,
                end: start.saturating_add(n.text.encode_utf16().count()),
            });
            printed.push_str(&amount(&n.text, symbol));
            plain.push_str(&amount(&n.plain, symbol));
        }
        let mut a = Answer::new(Kind::Combined, printed);
        a.numbers = numbers;
        a.units = self.engine.unit_keys(&units);
        a.rounded_at = rounded.then_some(0);
        a.copy(Way::WithUnits, plain);
        a.formatted();
        self.lengths(&mut a, &units);
        Some(a)
    }
}
