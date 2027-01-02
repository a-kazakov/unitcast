//! A platform may have a model that turns a free phrase into a formula. The
//! model is not part of the engine. Here is what every platform needs around
//! it: names that this engine reads, and the comparison of the numbers.
use crate::{
    Engine, Request,
    preferences::usual,
    session::{calculable, written},
};
use jiff::{
    SignedDuration,
    civil::{Date, DateTime, Time},
    tz::TimeZone,
};
use std::{
    collections::BTreeSet,
    ops::{Add, Mul, Neg},
};
use unitcast_catalog::{Language, language_codes};
use unitcast_evaluator::{Evaluator, factors};
use unitcast_number::{One, integer};
use unitcast_parser::{
    Expr, Fraction, NamedZone, Node, Operator, PrintedWords, Query, Span, Target, TokenKind,
    UnitFactor, UnitPlace, is_letter,
};

/// A unit that people use every day.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct FormulaUnit {
    pub key: String,
    /// The spelling for a formula. This engine reads nothing else in it.
    pub symbol: String,
    /// The names in the active languages, in their order.
    pub names: Vec<String>,
}

/// The words of a formula that depend on the active languages.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct FormulaWords {
    pub units: Vec<FormulaUnit>,
    /// The twelve months of a year, in their order.
    pub months: Vec<String>,
    pub today: String,
    pub now: String,
}

/// More parts than this in a row are not read together.
const LONGEST: usize = 40;
/// A longer word cannot stand for a number followed by a unit.
const LONGEST_WORD: usize = 24;
/// A phrase is a sentence. The parts of a longer text are not read.
const MOST_PARTS: usize = 400;
/// Minutes after which it is a different day and time everywhere.
const NEXT_DAY: i64 = 25 * 60 + 1;

impl Engine {
    /// What an instruction for a model has to name, as this engine reads it for the user of the request.
    pub fn formula_words(&self, r: &Request) -> FormulaWords {
        let (q, _) = self.settings("", r);
        let languages = self
            .parser
            .data
            .languages
            .iter()
            .filter_map(|l| self.catalog.language(&l.code).ok())
            .collect::<Vec<_>>();
        let international = language_codes()
            .next()
            .and_then(|code| self.catalog.language(code).ok());
        let units = self
            .families
            .everyday(&self.catalog)
            .filter_map(|id| {
                let symbol = self.formula_symbol(id, international.as_ref(), &languages, &q)?;
                let mut names = Vec::new();
                for language in &languages {
                    let name = language.name_of(id, UnitPlace::After(None));
                    if name != symbol && !names.contains(&name) {
                        names.push(name);
                    }
                }
                Some(FormulaUnit {
                    key: id.to_owned(),
                    symbol,
                    names,
                })
            })
            .collect();
        let months = self
            .parser
            .data
            .languages
            .first()
            .map(|l| l.calendar.month_names.values().cloned().collect())
            .unwrap_or_default();
        FormulaWords {
            units,
            months,
            today: self.word("from-today", Some(0)),
            now: self.word("now", None),
        }
    }

    fn word(&self, role: &str, value: Option<i32>) -> String {
        let languages = self.parser.data.languages.iter();
        languages
            .flat_map(|l| &l.roles)
            .find(|w| w.role == role && w.value == value)
            .map(|w| w.phrase.clone())
            .unwrap_or_default()
    }

    /// International symbols first: a model knows them, whatever the language of the phrase is.
    fn formula_symbol(
        &self,
        id: &str,
        international: Option<&Language>,
        languages: &[Language],
        q: &Query,
    ) -> Option<String> {
        let unit = self.catalog.unit(id)?;
        let symbols = international
            .into_iter()
            .map(|l| l.symbol_of(id, UnitPlace::After(None)));
        let own = languages.iter().flat_map(|l| {
            [
                l.symbol_of(id, UnitPlace::After(None)),
                l.name_of(id, UnitPlace::After(None)),
            ]
        });
        symbols.chain(own).find(|symbol| {
            let mut q = q.clone();
            q.text = format!("2 {symbol}");
            self.parser.parse(&q).is_ok_and(|parsed| {
                matches!(written(&parsed.tree).as_slice(), [u] if usual(&self.catalog, &factors(u)) == unit.usual_id())
            })
        })
    }

    /// The numbers, dates and times of a formula that its phrase does not
    /// state. This engine reads both in the same way, so a number keeps its
    /// sign, its scale and its role: `120k` is `120000`, and `5:15 pm` is
    /// `17:15`. What the phrase leaves open is not stated. A formula that
    /// cannot be read has none, because it has no answer.
    pub fn foreign_numbers(&self, phrase: &str, formula: &str, r: &Request) -> Vec<String> {
        let (query, _) = self.settings("", r);
        let reader = Reader {
            engine: self,
            evaluator: self.evaluator(r),
            query,
        };
        let stated = reader.stated(formula);
        if stated.is_empty() {
            return vec![];
        }
        let known = reader.known(phrase);
        let mut foreign = vec![];
        for stated in stated
            .iter()
            .filter(|s| !s.is_given && !known.contains(&s.fact))
        {
            if foreign.last() != Some(&stated.text) {
                foreign.push(stated.text.clone());
            }
        }
        foreign
    }
}

#[derive(Debug, Clone, PartialEq, Eq, PartialOrd, Ord)]
enum Fact {
    Number(Fraction),
    Date(Date),
    Time(Time),
    /// The seconds between universal time and a zone that is nothing but this offset.
    Offset(i32),
}

/// A fact that a text states.
struct Stated {
    fact: Fact,
    text: String,
    /// The present day is known without a phrase.
    is_given: bool,
}

/// How the engine reads a text for the user of the request.
struct Reader<'a> {
    engine: &'a Engine,
    evaluator: Evaluator<'a>,
    query: Query,
}

/// A text means the same at another moment and in another home, except for what is counted from them.
struct Readings {
    queries: [Query; 3],
    trees: [Node; 3],
}

impl Reader<'_> {
    /// The same reading that the engine calculates.
    fn tree(&self, query: &Query) -> Option<Node> {
        let analysis = self.engine.parser.analyze(query).ok()?;
        Some(calculable(&analysis, &self.evaluator).ok()?.tree)
    }

    fn query(&self, text: &str) -> Query {
        let mut query = self.query.clone();
        query.text = text.to_owned();
        query
    }

    fn can_read(&self, text: &str) -> bool {
        self.tree(&self.query(text)).is_some()
    }

    fn readings(&self, text: &str) -> Option<Readings> {
        let here = self.query(text);
        let mut later = here.clone();
        later.now = here
            .now
            .checked_add(SignedDuration::from_mins(NEXT_DAY))
            .ok()?;
        // These zones always have different dates, so at least one differs from the user’s local date.
        let mut away = here.clone();
        away.zone = ["-12:00", "+14:00"]
            .into_iter()
            .find(|zone| today(&here, zone) != today(&here, &here.zone))?
            .to_owned();
        let trees = [self.tree(&here)?, self.tree(&later)?, self.tree(&away)?];
        Some(Readings {
            queries: [here, later, away],
            trees,
        })
    }

    /// Everything that a text states, if it can be read.
    fn stated(&self, text: &str) -> Vec<Stated> {
        let mut stated = vec![];
        if let Some(readings) = self.readings(text) {
            let [here, later, away] = &readings.trees;
            let collector = Collector {
                reader: self,
                queries: &readings.queries,
                text,
            };
            collector.add([here, later, away], false, &mut stated);
        }
        stated
    }

    fn facts(&self, text: &str) -> Vec<Fact> {
        self.stated(text)
            .into_iter()
            .map(|stated| stated.fact)
            .collect()
    }

    /// Everything that is stated in the parts of a phrase that can be read.
    fn known(&self, phrase: &str) -> BTreeSet<Fact> {
        let phrase = phrase.split_whitespace().collect::<Vec<_>>().join(" ");
        let parts = parts_of(&phrase);
        let mut known = BTreeSet::new();
        let mut end = 0usize;
        for (index, first) in parts.iter().enumerate() {
            if index < end || !first.is_start {
                continue;
            }
            // The longest text that can be read decides what a word in it means:
            // there is no fifty in a hundred and fifty.
            let ends = index..parts.len().min(index.saturating_add(LONGEST));
            let texts = || {
                ends.clone().rev().filter_map(|last| {
                    let text = phrase.get(first.from..parts.get(last)?.to)?;
                    Some((last, text))
                })
            };
            let whole = texts()
                .find(|(_, text)| self.can_read(text))
                .map(|(last, text)| (last, self.facts(text)));
            let whole =
                whole.or_else(|| texts().find_map(|(last, text)| Some((last, self.zone(text)?))));
            let stated = if let Some((last, stated)) = whole {
                end = last.saturating_add(1);
                stated
            } else {
                let word = phrase.get(first.from..first.to).unwrap_or_default();
                self.joined(word)
            };
            known.extend(stated);
        }
        known
    }

    /// A zone alone is not an expression.
    fn zone(&self, text: &str) -> Option<Vec<Fact>> {
        let zone = self.engine.parser.zone(&self.query(text))?;
        Some(self.offset(&zone.id).into_iter().collect())
    }

    /// The offset of a zone that is nothing else, as `UTC+05:30`.
    fn offset(&self, zone: &str) -> Option<Fact> {
        let zone = self.query.zones.resolve(zone)?;
        let now = self.query.now;
        let is_fixed = zone.preceding(now).next().is_none() && zone.following(now).next().is_none();
        is_fixed.then(|| Fact::Offset(zone.to_offset(now).seconds()))
    }

    /// A number and its unit in one word, both in letters.
    fn joined(&self, word: &str) -> Vec<Fact> {
        let places = word.char_indices().map(|(at, _)| at).skip(2);
        let places = places.take(LONGEST_WORD);
        for (number, unit) in places.filter_map(|at| word.split_at_checked(at)) {
            if unit.chars().nth(1).is_none() {
                continue;
            }
            let text = format!("{number} {unit}");
            let tree = self.tree(&self.query(&text));
            if let Some(Expr::Quantity(n, _)) = tree.map(|tree| tree.kind)
                && self.number(&n, &text).is_some()
            {
                return self.facts(&text);
            }
        }
        vec![]
    }

    /// The one number that is written here: `-5`, `1/2`, `two and a half` or `half a million`, but not `3 + 4`,
    /// which would be a result.
    fn number(&self, node: &Node, text: &str) -> Option<Fraction> {
        match &node.kind {
            Expr::Number(number, _) => Some(number.clone()),
            Expr::Negate(n) => Some(self.number(n, text)?.neg()),
            Expr::Binary(Operator::Divide, a, b) if a.span == b.span => node.folded(),
            Expr::Binary(Operator::Multiply, a, b)
                if gap(a, b, text).is_some_and(|gap| self.goes_on(gap)) =>
            {
                Some(self.number(a, text)?.mul(self.number(b, text)?))
            }
            Expr::Binary(Operator::Add, a, b)
                if gap(a, b, text).is_some_and(|gap| self.goes_on(gap)) =>
            {
                let part = self.number(b, text).filter(|_| is_fraction(b))?;
                Some(self.number(a, text)?.add(part))
            }
            _ => None,
        }
    }

    /// The words of one number have nothing but hyphens between them, and maybe an `and` and an article. The parser
    /// says what a hyphen is.
    fn goes_on(&self, between: &str) -> bool {
        let Ok(tokens) = self.engine.parser.tokens(&self.query(between)) else {
            return false;
        };
        tokens.iter().all(|token| {
            let word = token.text.to_lowercase();
            let languages = self.engine.parser.data.languages.iter();
            word == "-"
                || languages.flat_map(|l| &l.roles).any(|w| {
                    ["and", "article"].contains(&w.role.as_str())
                        && w.phrase.trim_matches('_') == word
                })
        })
    }

    /// The numbers written out in the symbol of a unit. A subscript, as in `g₀`, belongs to the name.
    fn numbers_in_name(&self, id: &str) -> Vec<Fraction> {
        let symbol = self.engine.typed().symbol_of(id, UnitPlace::After(None));
        let tokens = self.engine.parser.tokens(&self.query(&symbol));
        tokens
            .into_iter()
            .flatten()
            .filter_map(|token| match token.kind {
                TokenKind::Number(number) => Some(number),
                _ => None,
            })
            .collect()
    }

    /// `two hours and a half`: the second number has no unit of its own and continues with the one
    /// before.
    fn number_around_unit(&self, node: &Node, text: &str) -> Option<Fraction> {
        let Expr::Binary(Operator::Add, a, b) = &node.kind else {
            return None;
        };
        let (Expr::Quantity(whole, unit), Expr::Quantity(part, same)) = (&a.kind, &b.kind) else {
            return None;
        };
        let has_no_unit = same.iter().all(|factor| factor.span == b.span);
        let is_one = has_no_unit && is_fraction(part) && factors(unit) == factors(same);
        let whole = self.number(whole, text).filter(|_| is_one)?;
        Some(whole.add(self.number(part, text)?))
    }
}

/// Walks through a tree and states what is written in it.
struct Collector<'a> {
    reader: &'a Reader<'a>,
    queries: &'a [Query; 3],
    text: &'a str,
}

impl Collector<'_> {
    fn add(&self, nodes: [&Node; 3], is_negative: bool, stated: &mut Vec<Stated>) {
        let [node, later, away] = nodes;
        let number = self.reader.number(node, self.text);
        if let Some(number) = number.or_else(|| self.reader.number_around_unit(node, self.text)) {
            let number = if is_negative { number.neg() } else { number };
            stated.push(self.fact(Fact::Number(number), node));
            return;
        }
        match &node.kind {
            Expr::Date(date) => self.add_date(nodes, *date, &self.home(), stated),
            Expr::Time(time, _) => {
                stated.push(self.fact(Fact::Time(*time), node));
                self.add_offset(nodes, stated);
            }
            Expr::Moment(at, zone) => {
                self.add_offset(nodes, stated);
                // The present time is not something anyone has written.
                let is_now = moment(later).is_some_and(|(later, _)| later.time() != at.time());
                if !is_now {
                    stated.push(self.fact(Fact::Time(at.time()), node));
                }
                // The end of a range may be on the next day, and only its own words say if that is written.
                let is_open = has_open_day([node, later, away], self.queries)
                    || self.reader.readings(self.source(node)).is_some_and(|own| {
                        let [here, later, away] = &own.trees;
                        moment(here).is_some_and(|(own, _)| own.time() == at.time())
                            && has_open_day([here, later, away], &own.queries)
                    });
                if !is_now && !is_open {
                    self.add_date(nodes, at.date(), &zone.id, stated);
                }
            }
            Expr::Negate(_) => self.add_parts(nodes, !is_negative, stated),
            Expr::Quantity(_, units) | Expr::PerUnit(_, units) => {
                self.add_parts(nodes, is_negative, stated);
                self.add_counts(node, units, stated);
            }
            Expr::Percent(_) => self.add_parts(nodes, is_negative, stated),
            Expr::Convert(_, target, _) => {
                self.add_parts(nodes, is_negative, stated);
                match target {
                    Target::Unit(units) => self.add_counts(node, units, stated),
                    Target::Units(list) => list
                        .iter()
                        .for_each(|units| self.add_counts(node, units, stated)),
                    Target::Zone(_) => self.add_offset(nodes, stated),
                    Target::NumberBase(base) => {
                        stated.push(self.fact(Fact::Number(integer(i64::from(*base))), node));
                    }
                    Target::Percent
                    | Target::Rational(_)
                    | Target::Roman(_)
                    | Target::Timestamp => {}
                }
            }
            Expr::Call(_, _, unit) => {
                self.add_parts(nodes, false, stated);
                self.add_counts(node, unit.as_slice(), stated);
            }
            _ => self.add_parts(nodes, false, stated),
        }
    }

    fn add_parts(
        &self,
        [node, later, away]: [&Node; 3],
        is_negative: bool,
        stated: &mut Vec<Stated>,
    ) {
        let others = later.parts().into_iter().zip(away.parts());
        for (part, (later, away)) in node.parts().into_iter().zip(others) {
            if !is_implied(node, part) {
                self.add([part, later, away], is_negative, stated);
            }
        }
    }

    fn add_date(
        &self,
        [_, later, _]: [&Node; 3],
        date: Date,
        zone: &str,
        stated: &mut Vec<Stated>,
    ) {
        let [now, next, _] = self.queries;
        let next_date = match &later.kind {
            Expr::Date(date) => Some(*date),
            _ => moment(later).map(|(at, _)| at.date()),
        };
        let is_today = date == today(now, &now.zone) && next_date == Some(today(next, &next.zone));
        stated.push(Stated {
            is_given: is_today && date == today(now, zone),
            ..self.fact(Fact::Date(date), later)
        });
    }

    /// The zone of the user is in many answers, but it is not written. It is different if the user is elsewhere.
    fn add_offset(&self, [node, _, away]: [&Node; 3], stated: &mut Vec<Stated>) {
        if let (Some(zone), Some(away)) = (zone_of(node), zone_of(away))
            && zone.id == away.id
            && let Some(offset) = self.reader.offset(&zone.id)
        {
            stated.push(self.fact(offset, node));
        }
    }

    /// `per 100 g` has a number of its own, as does a unit name such as `L/100 km`.
    fn add_counts(&self, node: &Node, units: &[UnitFactor], stated: &mut Vec<Stated>) {
        for unit in units {
            let named = self.reader.numbers_in_name(&unit.id);
            let count = Fraction::from_integer(unit.count.clone());
            for count in named.into_iter().chain([count]).filter(|n| !n.is_one()) {
                stated.push(Stated {
                    text: count.to_string(),
                    ..self.fact(Fact::Number(count), node)
                });
            }
        }
    }

    fn fact(&self, fact: Fact, node: &Node) -> Stated {
        Stated {
            fact,
            text: self.source(node).to_owned(),
            is_given: false,
        }
    }

    fn source(&self, node: &Node) -> &str {
        node.span.text(self.text).unwrap_or_default()
    }

    fn home(&self) -> String {
        self.reader.query.zone.clone()
    }
}

/// The zone of a time, or the one that it is converted to.
fn zone_of(node: &Node) -> Option<&NamedZone> {
    match &node.kind {
        Expr::Moment(_, zone) | Expr::Time(_, Some(zone)) => Some(zone),
        Expr::Convert(_, Target::Zone(zone), _) => Some(zone),
        _ => None,
    }
}

fn moment(node: &Node) -> Option<(&DateTime, &str)> {
    match &node.kind {
        Expr::Moment(at, zone) => Some((at, &zone.id)),
        _ => None,
    }
}

/// A time without a day gets the current one in its zone, wherever the user is.
fn has_open_day(nodes: [&Node; 3], queries: &[Query; 3]) -> bool {
    nodes
        .into_iter()
        .zip(queries)
        .all(|(node, query)| moment(node).is_some_and(|(at, zone)| today(query, zone) == at.date()))
}

fn today(query: &Query, zone: &str) -> Date {
    let zone = query.zones.resolve(zone).unwrap_or(TimeZone::UTC);
    zone.to_datetime(query.now).date()
}

/// The text between two operands, if they are written in this order.
fn gap<'t>(a: &Node, b: &Node, text: &'t str) -> Option<&'t str> {
    let (start, end) = (a.span.end, b.span.start);
    (start <= end).then(|| Span { start, end }.text(text))?
}

/// A word like `half` may be a number or a division.
fn is_fraction(node: &Node) -> bool {
    match &node.kind {
        Expr::Number(number, None) => !number.is_integer(),
        Expr::Binary(Operator::Divide, ..) => true,
        _ => false,
    }
}

/// A unit alone means one of it, and a logarithm has a base, but nobody has written these numbers.
/// They take the position of
/// the word that implies them.
fn is_implied(node: &Node, part: &Node) -> bool {
    match &node.kind {
        Expr::Quantity(n, unit) => {
            n.folded().is_some_and(|n| n.is_one())
                && unit.first().is_some_and(|factor| factor.span == part.span)
        }
        Expr::Call(_, parts, _) => {
            parts.first() != Some(part) && part.span.start == node.span.start
        }
        _ => false,
    }
}

/// A place where a readable text may end, and maybe start.
struct Part {
    from: usize,
    to: usize,
    is_start: bool,
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum Kind {
    Space,
    Digit,
    Letter,
    Sign,
}

fn kind_of(c: char) -> Kind {
    if c.is_whitespace() {
        Kind::Space
    } else if c.is_numeric() {
        Kind::Digit
    } else if is_letter(c) {
        Kind::Letter
    } else {
        Kind::Sign
    }
}

/// Numbers, words and single signs. Scripts without spaces have a part for each letter. So do letters right after a
/// number, which may be a unit with an ending, but nothing starts in the middle of them.
fn parts_of(phrase: &str) -> Vec<Part> {
    let dense = |c: char| matches!(c as u32, 0xe00..=0xeff | 0x1000..=0x109f | 0x1780..=0x17ff | 0x3040..=0x30ff | 0x3400..=0x9fff | 0xf900..=0xfaff);
    let mut parts: Vec<Part> = vec![];
    let mut before = Kind::Space;
    let mut is_after_number = false;
    let mut letters = phrase.char_indices().peekable();
    while let Some((from, c)) = letters.next() {
        let to = from.saturating_add(c.len_utf8());
        let mut kind = kind_of(c);
        let next = letters.peek().map_or(Kind::Space, |(_, c)| kind_of(*c));
        // A separator between two digits is a part of their number.
        if before == Kind::Digit && next == Kind::Digit && ".,:'’٫٬".contains(c) {
            kind = Kind::Digit;
        }
        let goes_on = match kind {
            Kind::Digit => before == Kind::Digit,
            Kind::Letter => {
                before == Kind::Letter && (!c.is_alphabetic() || !is_after_number && !dense(c))
            }
            Kind::Space | Kind::Sign => false,
        };
        if goes_on && let Some(part) = parts.last_mut() {
            part.to = to;
        } else if kind != Kind::Space {
            let is_inside = kind == Kind::Letter && before == Kind::Letter && !dense(c);
            parts.push(Part {
                from,
                to,
                is_start: !is_inside,
            });
        }
        is_after_number = match kind {
            Kind::Letter => before == Kind::Digit || before == Kind::Letter && is_after_number,
            _ => false,
        };
        before = kind;
    }
    parts.truncate(MOST_PARTS);
    parts
}
