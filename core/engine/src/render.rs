use super::*;
use std::collections::BTreeSet;
use std::ops::Neg;
use std::sync::{Arc, OnceLock};
use unitcast_catalog::{Catalog, Factor, key, single_id};
use unitcast_converter::{Expression, Part, Row};
use unitcast_evaluator::{Amount, Evaluator};
use unitcast_number::{
    ExactForm, Fraction, NumberText, PreciseCopy, Precision, Scalar, Signed, ToPrimitive,
    WrittenNumber, Zero, integer,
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

/// Inserts the numbers of an answer, as written and with their sizes, into its text. The screen
/// and every copy share the same layout.
pub(crate) trait Layout: Fn(&[(&str, &Fraction)]) -> String + Send + Sync + 'static {}
impl<T: Fn(&[(&str, &Fraction)]) -> String + Send + Sync + 'static> Layout for T {}

type Numbers = [(Scalar, Fraction)];
type Copies = dyn Fn(&Numbers) -> Vec<AnswerCopy> + Send + Sync;

/// The numbers of an answer with their digits on the screen, and how to write them with more.
/// Clones of one answer share any verified digits.
pub(crate) struct CopyMenu {
    numbers: Vec<(Scalar, Fraction)>,
    write: Box<Copies>,
    copies: OnceLock<Vec<AnswerCopy>>,
}

impl std::fmt::Debug for CopyMenu {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        self.numbers.fmt(f)
    }
}
impl PartialEq for CopyMenu {
    fn eq(&self, other: &Self) -> bool {
        self.numbers == other.numbers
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

    pub(crate) fn precision(
        &mut self,
        numbers: Vec<(Scalar, Fraction)>,
        write: impl Fn(&Numbers) -> Vec<AnswerCopy> + Send + Sync + 'static,
    ) {
        self.may_be_precise = true;
        self.precision = Some(Arc::new(CopyMenu {
            numbers,
            write: Box::new(write),
            copies: OnceLock::new(),
        }));
    }

    /// Offer the whole answer with more digits in each of its rounded numbers.
    pub(crate) fn longer(
        &mut self,
        style: NumberText,
        numbers: Vec<(Scalar, Fraction)>,
        layout: impl Layout,
    ) {
        self.precision(numbers, move |numbers| {
            let lists = style.precise(numbers);
            let copies = lists.iter().map(|list| {
                let text = |part: fn(&PreciseCopy) -> &str| {
                    layout(&list.iter().map(|n| (part(n), &n.value)).collect::<Vec<_>>())
                };
                AnswerCopy {
                    way: if list.iter().any(|n| n.decimals) {
                        Way::Decimals
                    } else {
                        Way::Precise
                    },
                    text: text(|n| &n.text),
                    shown: text(|n| &n.shown),
                    digits: list.iter().map(|n| n.digits).max().unwrap_or_default(),
                }
            });
            copies.collect()
        });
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
            .get_or_init(|| (menu.write)(&menu.numbers))
            .clone()
    }

    /// A rounded number needs its exact form. Below a complete decimal, a
    /// fraction is worth a line only if it is shorter than the decimal
    /// without the zeros at its end.
    fn exact(&mut self, form: Option<ExactForm>, node: &Node, unit: &[Factor], symbol: &str) {
        if let Some(form) = form {
            let plain = self.copies.first().map_or("", |c| c.text.as_str());
            let decimal = plain
                .trim_end_matches('0')
                .trim_end_matches(|c: char| !c.is_numeric());
            let is_shorter = form.text.chars().count() < decimal.chars().count();
            if self.rounded_at.is_none() && !is_shorter {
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
        Expr::Constant(Constant::ImaginaryUnit) => out.push("i".into()),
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

fn unit_text(
    catalog: &Catalog,
    language: &Language,
    expr: &[Factor],
    place: UnitPlace<'_>,
    symbol: bool,
) -> String {
    if symbol && let Some(name) = language.shown_as(&preferences::usual(catalog, expr)) {
        return name.to_owned();
    }
    composed_text(language, expr, place, symbol)
}

/// The name of a unit from those of its factors.
fn composed_text(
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

impl Engine {
    pub(crate) fn unit_text(
        &self,
        language: &Language,
        expr: &[Factor],
        place: UnitPlace<'_>,
        symbol: bool,
    ) -> String {
        unit_text(&self.catalog, language, expr, place, symbol)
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
    ) -> Option<Answer> {
        match value.real() {
            Some(shown) => self.rounded_to(kind, value, shown, unit, step),
            None if kind == Kind::Percent => None,
            None => self.unusual(value, unit),
        }
    }

    /// The value shown can be rounded already, as in what is left of a sum.
    fn rounded_to(
        &self,
        kind: Kind,
        value: &Scalar,
        shown: &Fraction,
        unit: &[Factor],
        step: Option<&Fraction>,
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
        a.exact(value.exact_form(), self.tree, unit, &symbol);
        a.copy(Way::WithUnits, amount(&n.plain, &symbol));
        a.formatted();
        a.longer(self.numbers, vec![(value.clone(), n.value)], |n| {
            n.iter().map(|(text, _)| *text).collect()
        });
        self.lengths(&mut a, &[unit.to_vec()]);
        Some(a)
    }

    /// An answer that is more than one number with its unit.
    pub fn composed(
        &self,
        kind: Kind,
        way: Way,
        values: Vec<Scalar>,
        precision: Precision,
        layout: impl Layout,
    ) -> Option<Answer> {
        let written = values
            .iter()
            .map(|v| Some(self.numbers.write(v.real()?, precision, None)))
            .collect::<Option<Vec<_>>>()?;
        let text = |part: fn(&WrittenNumber) -> &str| {
            layout(
                &written
                    .iter()
                    .map(|n| (part(n), &n.value))
                    .collect::<Vec<_>>(),
            )
        };
        let mut a = Answer::new(kind, text(|n| &n.text));
        let mut pairs = values.iter().zip(&written);
        let rounded = pairs.any(|(v, n)| v.rounded(&n.value));
        a.rounded_at = rounded.then_some(0);
        a.copy(way, text(|n| &n.plain));
        let shown = written.into_iter().map(|n| n.value);
        a.longer(
            self.numbers,
            values.into_iter().zip(shown).collect(),
            layout,
        );
        Some(a)
    }

    /// An infinite or a complex number.
    fn unusual(&self, value: &Scalar, unit: &[Factor]) -> Option<Answer> {
        let place = UnitPlace::After(None);
        let symbol = self.engine.unit_text(&self.engine.shown, unit, place, true);
        let in_brackets = |number: &str| {
            if !unit.is_empty() && number.contains(' ') {
                format!("({number})")
            } else {
                number.to_owned()
            }
        };
        let mut a = if value.is_infinite() {
            let sign = if value.is_negative() { "−" } else { "" };
            let mut a = Answer::new(Kind::Number, format!("{sign}∞"));
            a.copy(Way::Number, a.text.replace('−', "-"));
            a
        } else {
            let part = |f: Function| f.apply(std::slice::from_ref(value)).ok();
            let parts = vec![part(Function::Re)?, part(Function::Im)?];
            let exact = exact_complex(&parts);
            let (kind, way) = (Kind::Number, Way::Number);
            let mut a = self.composed(kind, way, parts, Precision::Plain, |n| match n {
                [(real, a), (imaginary, _)] => {
                    let real = (!a.is_zero()).then_some(*real);
                    complex(real, &imaginary_part(imaginary))
                }
                _ => String::new(),
            })?;
            a.exact(exact, self.tree, unit, &symbol);
            a
        };
        let plain = a.copies.first()?.text.clone();
        if !unit.is_empty() {
            a.kind = Kind::Quantity;
            a.number = in_brackets(&a.text);
            a.unit(symbol.clone(), Some(key(unit)));
        }
        a.copy(Way::WithUnits, amount(&in_brackets(&plain), &symbol));
        a.formatted();
        Some(a)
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
    fn distinguish(&self, units: &[Expression], parts: &[(WrittenNumber, String)]) -> Vec<Name> {
        let shown = vec![Name::Shown; parts.len()];
        let wrong = self.misread(units, parts).unwrap_or_default();
        if wrong.is_empty() {
            return shown;
        }
        let (mut names, mut longer) = (shown.clone(), parts.to_vec());
        for i in wrong {
            let Some(((unit, part), name)) =
                units.get(i).zip(longer.get_mut(i)).zip(names.get_mut(i))
            else {
                continue;
            };
            let (catalog, language) = (&self.engine.catalog, &self.engine.shown);
            for next in [Name::Symbols, Name::Words] {
                let text = next.text(catalog, language, unit, &part.0.value);
                if text != part.1 {
                    (*name, part.1) = (next, text);
                    break;
                }
            }
        }
        if self.misread(units, &longer).is_some_and(|w| w.is_empty()) {
            names
        } else {
            shown
        }
    }

    /// A sum is written as its parts are alone, with a space between
    /// them. A single part that is left is an ordinary quantity.
    pub fn combined(&self, amount: &Amount, eval: &Evaluator<'_>, row: &Row) -> Option<Answer> {
        let units = row.parts.iter().map(|p| p.unit.clone()).collect::<Vec<_>>();
        let parts = signed(&row.parts, row.negative);
        let mut a = if let [part] = parts.as_slice() {
            let value = eval.converted(amount, &part.unit)?;
            let mut a = self.rounded_to(Kind::Quantity, &value, &part.value, &part.unit, None)?;
            a.kind = Kind::Combined;
            a.key = None;
            a
        } else {
            self.sum(amount, eval, row, &parts)?
        };
        a.units = self.engine.unit_keys(&units);
        self.lengths(&mut a, &units);
        Some(a)
    }

    fn sum(
        &self,
        amount: &Amount,
        eval: &Evaluator<'_>,
        row: &Row,
        parts: &[Part],
    ) -> Option<Answer> {
        let (catalog, shown) = (self.engine.catalog.clone(), self.engine.shown.clone());
        let units = parts.iter().map(|p| p.unit.clone()).collect::<Vec<_>>();
        let mut written = parts
            .iter()
            .map(|p| self.written(&p.value, &p.unit, None))
            .collect::<Vec<_>>();
        let names = self.distinguish(&units, &written);
        for (((n, symbol), name), unit) in written.iter_mut().zip(&names).zip(&units) {
            *symbol = name.text(&catalog, &shown, unit, &n.value);
        }
        let names = units.into_iter().zip(names).collect::<Vec<_>>();
        let rounded = written
            .iter()
            .zip(parts)
            .any(|((n, _), p)| n.value != p.value.abs());
        let text = |number: fn(&WrittenNumber) -> &str| {
            let parts = written
                .iter()
                .map(|(n, symbol)| (number(n), symbol.as_str()));
            joined(parts)
        };
        let (printed, numbers) = text(|n| &n.text);
        let mut a = Answer::new(Kind::Combined, printed);
        a.numbers = numbers;
        a.rounded_at = (row.rounded || rounded).then_some(0);
        a.copy(Way::WithUnits, text(|n| &n.plain).0);
        a.formatted();

        // More digits can undo a carry, so they start from the parts before it.
        // The value of a negative sum is negative in every part, and only the text has one sign.
        let parts = signed(&row.unrounded, row.negative);
        let (last, whole) = parts.split_last()?;
        let larger = whole
            .iter()
            .map(|p| {
                let size = p.value.abs();
                let value = if row.negative { size.neg() } else { size };
                (p.unit.as_slice(), value)
            })
            .collect::<Vec<_>>();
        let Some(rest) = eval.rest(amount, &larger, &last.unit) else {
            return Some(a);
        };
        let numbers = whole
            .iter()
            .map(|p| (p.value.clone().into(), p.value.abs()))
            .chain([(
                if last.value.is_negative() {
                    rest
                } else {
                    rest.magnitude()
                },
                self.written(&last.value, &last.unit, None).0.value,
            )])
            .collect();
        let name_of = |unit: &Expression| {
            let name = names.iter().find(|(other, _)| other == unit);
            name.map(|(_, name)| *name).unwrap_or_default()
        };
        let units = parts.into_iter().map(|p| (name_of(&p.unit), p.unit));
        let units = units.collect::<Vec<_>>();
        a.longer(self.numbers, numbers, move |numbers| {
            let parts = numbers
                .iter()
                .zip(&units)
                .filter(|((_, n), _)| !n.is_zero());
            let written = parts
                .map(|((text, n), (name, unit))| (*text, name.text(&catalog, &shown, unit, n)))
                .collect::<Vec<_>>();
            joined(
                written
                    .iter()
                    .map(|(text, symbol)| (*text, symbol.as_str())),
            )
            .0
        });
        Some(a)
    }
}

/// How a part of a sum writes its unit.
#[derive(Clone, Copy, Default)]
enum Name {
    /// As the unit is written alone.
    #[default]
    Shown,
    /// By the symbols of its factors, without a shorter sign that stands for all of them.
    Symbols,
    Words,
}
impl Name {
    fn text(self, catalog: &Catalog, language: &Language, unit: &[Factor], n: &Fraction) -> String {
        let place = UnitPlace::After(Some(n));
        match self {
            Self::Shown => unit_text(catalog, language, unit, place, true),
            Self::Symbols => composed_text(language, unit, place, true),
            Self::Words => composed_text(language, unit, place, false),
        }
    }
}

/// The sign of a sum belongs to its first part.
fn signed(parts: &[Part], negative: bool) -> Vec<Part> {
    let mut parts = parts.to_vec();
    if negative && let Some(first) = parts.iter_mut().find(|p| !p.value.is_zero()) {
        first.value = first.value.clone().neg();
    }
    parts
}

/// Amounts with a space between them, and where their numbers are.
fn joined<'a>(parts: impl Iterator<Item = (&'a str, &'a str)>) -> (String, Vec<Span>) {
    let mut text = String::new();
    let mut numbers = vec![];
    for (number, symbol) in parts {
        if !text.is_empty() {
            text.push(' ');
        }
        let start = text.encode_utf16().count();
        text.push_str(number);
        numbers.push(Span {
            start,
            end: text.encode_utf16().count(),
        });
        text.push_str(&amount("", symbol));
    }
    (text, numbers)
}

/// `a + bi`, without a part that is zero.
fn complex(real: Option<&str>, imaginary: &str) -> String {
    let Some(real) = real else {
        return imaginary.to_owned();
    };
    let size = imaginary.trim_start_matches(['−', '-']);
    let minus = imaginary.strip_suffix(size).unwrap_or_default();
    let sign = if minus.is_empty() { "+" } else { minus };
    format!("{real} {sign} {size}")
}

fn imaginary_part(number: &str) -> String {
    let size = number.trim_start_matches(['−', '-']);
    let minus = number.strip_suffix(size).unwrap_or_default();
    format!("{minus}{}i", if size == "1" { "" } else { size })
}

/// The exact form of a complex number, if both of its parts have one.
fn exact_complex(parts: &[Scalar]) -> Option<ExactForm> {
    let [real, imaginary] = parts else {
        return None;
    };
    let b = imaginary.exact_form()?;
    let is_whole = b.text.trim_start_matches('−').parse::<u64>().is_ok();
    let imaginary = if is_whole {
        imaginary_part(&b.text)
    } else if b.text.contains(' ') && !b.text.contains('(') {
        format!("({})·i", b.text)
    } else {
        format!("{}·i", b.text)
    };
    let mut symbols = b.symbols;
    symbols.push("i".to_owned());
    let text = if real.real()?.is_zero() {
        complex(None, &imaginary)
    } else {
        let a = real.exact_form()?;
        symbols.extend(a.symbols);
        complex(Some(&a.text), &imaginary)
    };
    symbols.sort();
    Some(ExactForm { text, symbols })
}
