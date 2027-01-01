//! A connector can bind one factor or a complete sum. At each precedence
//! level, collect the possible ends of the right operand before choosing
//! the left one. Equivalent shapes need just one reading at the next level.
use super::*;
use std::{collections::BTreeMap, rc::Rc};

const MAX_JOINS: usize = 8;
const MAX_SHAPES: usize = 12;
const FALLBACK: u32 = 100_000;
const DIVIDED_FALLBACK: u32 = 4000;
const UNUSUAL_RATE: u32 = 50;

#[derive(Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
enum Priority {
    Direct,
    Indirect,
    DividedByPrice,
}

#[derive(Clone)]
struct Candidate {
    value: Rc<Value>,
    cost: u32,
    priority: Priority,
}
impl Candidate {
    fn new(mut value: Value, cost: u32, priority: Priority) -> Self {
        value.shape.above.sort();
        value.shape.below.sort();
        Self {
            value: Rc::new(value),
            cost,
            priority,
        }
    }
    fn same_shape(&self, other: &Self) -> bool {
        let a = &self.value.shape;
        let b = &other.value.shape;
        a.kind == b.kind && a.dim == b.dim && a.above == b.above && a.below == b.below
    }
}

type Endings = BTreeMap<usize, Vec<Candidate>>;
type Readings = BTreeMap<(usize, u8), Endings>;

fn keep(table: &mut Endings, end: usize, entry: Candidate) {
    let slot = table.entry(end).or_default();
    if let Some(prev) = slot.iter_mut().find(|c| c.same_shape(&entry)) {
        if entry.cost < prev.cost {
            *prev = entry;
        }
    } else if slot.len() < MAX_SHAPES {
        slot.push(entry)
    }
}

/// Defer a quotient only when a more direct reading covers the same words.
fn prefer_direct(table: &mut Endings) {
    for entries in table.values_mut() {
        if let Some(first) = entries.iter().map(|e| e.priority).min() {
            for candidate in entries {
                if candidate.cost < FALLBACK && candidate.priority > first {
                    candidate.cost = candidate.cost.saturating_add(FALLBACK);
                }
            }
        }
    }
}

enum Join {
    Sign(Operator),
    Word {
        minimum: u8,
        apply: fn(&Facts) -> Action,
        wide: bool,
        lasting: bool,
    },
    Divisors(Vec<UnitFactor>),
}
impl Join {
    fn accepts(&self, level: u8) -> bool {
        match self {
            Self::Sign(Operator::Add | Operator::Subtract) => level == SUM,
            Self::Word { minimum, wide, .. } => level == *minimum || level == CONVERSION && *wide,
            _ => level == PRODUCT,
        }
    }
    fn combine(
        &self,
        reader: &mut Reader<'_>,
        l: &Candidate,
        r: &Candidate,
        whole: bool,
    ) -> Option<Candidate> {
        let mut cost = l.cost.saturating_add(r.cost);
        let mut priority = Priority::Direct;
        let left = (*l.value).clone();
        let right = (*r.value).clone();
        let mut value = match self {
            Self::Sign(operator) => reader.binary(*operator, left, right).ok()?,
            Self::Divisors(_) => return None,
            Self::Word {
                minimum,
                apply,
                wide,
                lasting,
            } => {
                let facts = reader.facts(&left, &right);
                if whole {
                    if !facts.reverse_cancels
                        || !facts.right_written
                        || !matches!(
                            right.node.kind,
                            Expr::Quantity(..)
                                | Expr::PerUnit(..)
                                | Expr::Binary(Operator::Divide, ..)
                        )
                    {
                        return None;
                    }
                    if let Expr::Binary(_, _, factor) = &right.node.kind
                        && factor.folded().is_some()
                    {
                        return None;
                    }
                    cost = cost.saturating_add(UNUSUAL_RATE);
                    reader.binary(Operator::Multiply, left, right).ok()?
                } else {
                    let price = right.units.len() == 1 && reader.price(&right);
                    if !*wide && *minimum == PRODUCT && !facts.written_cancels {
                        priority = if price {
                            Priority::DividedByPrice
                        } else {
                            Priority::Indirect
                        };
                    }
                    if (*wide || *minimum == CONVERSION)
                        && !facts.cancels
                        && !(facts.counts_right && facts.reverse_exact_above && !facts.exact_below)
                    {
                        priority = if *minimum == CONVERSION
                            && price
                            && !facts.reverse_cancels
                            && !facts.counts_right
                        {
                            Priority::DividedByPrice
                        } else {
                            Priority::Indirect
                        };
                        if !lasting && *wide && facts.reverse_cancels {
                            cost = cost.saturating_add(UNUSUAL_RATE);
                        }
                    }
                    reader.apply(apply(&facts), left, right).ok()?
                }
            }
        };
        // A later connector tests the written sides of its rate. Equal
        // dimensions cancel during calculation, only equal names here.
        if matches!(value.node.kind, Expr::Binary(Operator::Multiply, ..)) {
            value.units = Reader::combined_factors([(&l.value.units, 1), (&r.value.units, 1)])?;
        }
        Some(Candidate::new(value, cost, priority))
    }
    fn extend(
        &self,
        reader: &mut Reader<'_>,
        entries: &[Candidate],
        readings: &Readings,
        after: usize,
        level: u8,
    ) -> Endings {
        let mut extended = Endings::new();
        for left in entries {
            if let Self::Divisors(units) = self {
                if let Ok(value) = reader.per_unit((*left.value).clone(), units.clone()) {
                    let cost = left
                        .cost
                        .saturating_add(if left.priority != Priority::Direct {
                            DIVIDED_FALLBACK
                        } else {
                            0
                        });
                    keep(
                        &mut extended,
                        after,
                        Candidate::new(value, cost, Priority::Direct),
                    );
                }
                continue;
            }
            // A complete matching rate goes before an interpretation
            // that leaves part of its denominator for the next join.
            let mut used = after;
            if matches!(self, Self::Word { lasting: true, .. })
                && let Some(products) = readings.get(&(after, PRODUCT))
            {
                for (&end, list) in products {
                    for right in list {
                        if let Some(rate) = self.combine(reader, left, right, true) {
                            used = end;
                            extended.entry(end).or_default().push(rate);
                        }
                    }
                }
            }
            let Some(rights) = readings.get(&(after, level.saturating_add(1))) else {
                continue;
            };
            for (&end, list) in rights.range(used..) {
                for right in list {
                    if let Some(combined) = self.combine(reader, left, right, false) {
                        extended.entry(end).or_default().push(combined);
                    }
                }
            }
        }
        prefer_direct(&mut extended);
        extended
    }
}

#[derive(Default)]
struct Sequence {
    factors: BTreeMap<usize, Value>,
    joins: Vec<Join>,
}

impl Sequence {
    fn read(reader: &mut Reader<'_>) -> Option<Self> {
        let mut sequence = Self::default();
        'expression: loop {
            let value = reader.expression(PHRASE).ok()?;
            if value.weight > 48 || value.moment() || value.each || value.kind() == Kind::Percent {
                return None;
            }
            sequence.factors.insert(sequence.joins.len(), value);
            while let Some(w) = reader.word() {
                // An adjacent target applies to the completed expression,
                // so resolve its connectors before converting it.
                if reader.unit_start() && reader.default(|p| matches!(p, AdjacentTarget)) {
                    break 'expression;
                }
                if sequence.joins.len() >= MAX_JOINS {
                    return None;
                }
                let operation = reader.operator();
                reader.step();
                if (operation == Some(Operator::Divide) || w.alt.has(|p| matches!(p, JoinUnits)))
                    && reader.unit_after(0).is_some()
                {
                    let units = reader.read_units(false, true).ok()?;
                    sequence.joins.push(Join::Divisors(units.list));
                    continue;
                }
                let join = if let Some(sign) = operation {
                    Join::Sign(sign)
                } else {
                    if w.alt.has(|p| matches!(p, LeadingRate | AmountEach | Sides))
                        || !w
                            .alt
                            .has(|p| matches!(p, WholeSums | UnitQuestion | Production::Target))
                    {
                        return None;
                    }
                    let (minimum, apply) = w.alt.roles().find_map(|(p, _)| {
                        if let Infix(level, _, f) = p {
                            Some((level, f))
                        } else {
                            None
                        }
                    })?;
                    Join::Word {
                        minimum,
                        apply,
                        wide: w.alt.has(|p| matches!(p, WholeSums)),
                        lasting: w.alt.has(|p| matches!(p, Lasting)),
                    }
                };
                reader.word()?;
                sequence.joins.push(join);
                break;
            }
            if reader.word().is_none() {
                break;
            }
        }
        (sequence.joins.len() >= 2).then_some(sequence)
    }
    fn resolve(self, reader: &mut Reader<'_>) -> Option<Candidate> {
        let mut readings = Readings::new();
        for (begin, value) in self.factors.into_iter().rev() {
            let mut current = Endings::new();
            keep(
                &mut current,
                begin,
                Candidate::new(value, 0, Priority::Direct),
            );
            readings.insert((begin, PHRASE), current.clone());
            for level in (CONVERSION..=PRODUCT).rev() {
                for (at, join) in self.joins.iter().enumerate().skip(begin) {
                    if !join.accepts(level) {
                        continue;
                    }
                    let Some(entries) = current.get(&at) else {
                        continue;
                    };
                    for (end, list) in
                        join.extend(reader, entries, &readings, at.saturating_add(1), level)
                    {
                        for choice in list {
                            keep(&mut current, end, choice);
                        }
                    }
                }
                prefer_direct(&mut current);
                readings.insert((begin, level), current.clone());
            }
        }
        // All candidates here have identical lexical readings. The
        // number of result units distinguishes different spellings only.
        readings
            .remove(&(0, CONVERSION))?
            .remove(&self.joins.len())?
            .into_iter()
            .min_by_key(|c| c.cost)
    }
}

impl<'a> Reader<'a> {
    // A reversed rate can end in a number in the input but in the
    // original price in the formula. Only the latter takes a target.
    fn final_rate_target(&self, prior: &Candidate) -> Option<(Reader<'a>, Value)> {
        let [.., join, number, target] = self.words.as_slice() else {
            return None;
        };
        target.alt.unit?;
        number.token.value()?;
        if !target.space || !(join.token.text == "/" || join.alt.has(|p| matches!(p, Infix(..)))) {
            return None;
        }
        let mut other = Reader::new(self.parser, self.query, self.words.clone());
        other.probing_rate = true;
        other.group_target = Some(self.words.len().saturating_sub(1));
        let candidate = Sequence::read(&mut other)?.resolve(&mut other)?;
        if other.word().is_none() {
            return None;
        }
        let value = other
            .target(Rc::unwrap_or_clone(candidate.value), false)
            .ok()?;
        let cost = candidate.cost.saturating_add(other.penalty.max(0) as u32);
        (other.word().is_none() && cost < prior.cost.saturating_add(16_000))
            .then_some((other, value))
    }
    pub(super) fn rate_chain(&mut self) -> Option<Value> {
        if self.words.len() > 48
            || !self.words.iter().any(|w| {
                w.alt.has(|p| matches!(p, WholeSums)) && !w.alt.has(|p| matches!(p, LeadingRate))
            })
        {
            return None;
        }
        self.words
            .iter()
            .filter(|term| {
                matches!(term.token.text.as_str(), "+" | "-" | "*" | "/")
                    || term.alt.has(|p| matches!(p, Infix(..)))
            })
            .nth(1)?;
        let mut reader = Reader::new(self.parser, self.query, self.words.clone());
        reader.probing_rate = true;
        let sequence = Sequence::read(&mut reader)?;
        let candidate = sequence.resolve(&mut reader)?;
        if reader.word().is_none()
            && candidate.priority != Priority::Direct
            && self.default(|p| matches!(p, AdjacentTarget))
            && let Some((other, converted)) = self.final_rate_target(&candidate)
        {
            self.literal_units = other.literal_units;
            self.angles = other.angles;
            self.penalty = other.penalty;
            return Some(converted);
        }
        let mut value = Rc::unwrap_or_clone(candidate.value);
        if reader.word().is_some() {
            value = reader.target(value, false).ok()?;
            // Prefer an exact target on the established rate to a
            // reading that must change the scope of a connector.
            reader.penalty = reader.penalty.saturating_sub(16_000);
            if reader.word().is_some() {
                return None;
            }
        }
        self.literal_units = reader.literal_units;
        self.angles = reader.angles;
        self.penalty = reader.penalty;
        Some(value)
    }
}
