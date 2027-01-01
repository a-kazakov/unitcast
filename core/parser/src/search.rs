//! Best-first search over lexical readings. Reuse the tokenization, enforce
//! choices by position, and retain every reading that made a valid expression.
use super::grammar::{Reader, WordAt};
use crate::{
    words::{Sentence, Term},
    *,
};
use std::collections::{BTreeMap, BTreeSet};
use std::rc::Rc;

pub(crate) type Result<T> = std::result::Result<T, ParseError>;

/// The written phrases and their available meanings are independent of
/// explicit choices. Keeping them here lets every alternative share the
/// same work, including overlapping names. No state survives the query.
pub struct Analysis<'a> {
    parser: &'a Parser,
    query: &'a Query,
    tokens: Vec<Token>,
    split: Vec<Token>,
    sentence: Sentence,
    large: ParseError,
}
fn unclosed(tokens: &[Token]) -> Option<Span> {
    let mut depth = 0usize;
    for token in tokens.iter().rev() {
        match token.text.as_str() {
            ")" => depth = depth.saturating_add(1),
            "(" if depth == 0 => return Some(token.span),
            "(" => depth = depth.saturating_sub(1),
            _ => {}
        }
    }
    None
}

/// An open expression may still acquire a unit or a divisor. Only
/// delay diagnostics that could change when the group closes.
fn pending_group(tokens: &[Token], terms: &[Term], error: &ParseError) -> Option<Span> {
    let last = tokens.last()?;
    let open = unclosed(tokens)?;
    let pending = match error.reason {
        Reason::IncompatibleUnits => open.start <= error.span.start || last.text == "(",
        // A nested call or a format can finish before the group does.
        Reason::Syntax if error.span.end == last.span.end && error.span.start < last.span.start => {
            last.text == ")"
                || terms.last().is_some_and(|term| {
                    term.options
                        .iter()
                        .any(|a| a.has(|p| matches!(p, Production::RationalFormat)))
                })
        }
        // A conversion still needs its destination.
        Reason::Syntax if last.text == "(" && error.span == last.span => {
            matches!(terms, [_, .., mark, _]
                if mark.options.iter().any(|a| a.has(|p| matches!(p, Production::Target))))
        }
        _ => false,
    };
    pending.then_some(last.span)
}

fn written_target(tree: &Node, span: Span) -> bool {
    // A partial target can inherit a denominator from the input.
    // That occurrence still belongs to the source.
    matches!(&tree.kind, Expr::Convert(source, Target::Unit(units), _)
        if (span.end <= source.span.start || source.span.end <= span.start)
            && units.iter().any(|f| f.span == span && !f.open))
}

impl Sentence {
    fn competing_units(
        &self,
        parsed: &Parsed,
        source: &Node,
        units: &[UnitFactor],
    ) -> BTreeSet<Span> {
        let compound_source = self.terms.iter().any(|t| {
            t.token.span.end <= source.span.end
                && t.options.iter().any(|o| {
                    matches!(&o.reading, Some(Reading::Unit(u))
                        if u.factors.len() > 1 || u.factors.iter().any(|(_, n)| *n > 1))
                })
        });
        let target = |span| units.iter().any(|f| f.span == span);
        let ratio_target = self
            .terms
            .iter()
            .any(|t| target(t.token.span) && t.token.text.contains('/'));
        self.terms
            .iter()
            .filter_map(|t| {
                let span = t.token.span;
                let source_name = ratio_target && span.end <= source.span.end;
                let target_name = compound_source
                    && target(span)
                    && !parsed.ambiguous_words.iter().any(|w| w.span == span);
                ((source_name || target_name)
                    && t.options
                        .iter()
                        .filter(|o| o.unit.is_some())
                        .nth(1)
                        .is_some())
                .then_some(span)
            })
            .collect()
    }
}

impl Analysis<'_> {
    pub fn read(&self) -> Result<Parsed> {
        self.read_query(self.query)
    }
    pub fn with_choices(&self, choices: Vec<ReadingChoice>) -> Result<Parsed> {
        let mut q = self.query.clone();
        q.choices = choices;
        self.read_query(&q)
    }
    fn read_query(&self, q: &Query) -> Result<Parsed> {
        let Self {
            parser,
            tokens,
            split,
            sentence,
            large,
            ..
        } = self;
        let large = *large;
        let mut first = parser.search(q, sentence, large);
        // Splitting a compound on one side of a conversion can
        // make another reading viable on the other. Keep the complete
        // spelling and its span when both parses mean the same thing.
        if let Ok(parsed) = &mut first
            && sentence.terms.len() < split.len()
            && let Expr::Convert(source, Target::Unit(units), _) = &parsed.tree.kind
            && let spans = sentence.competing_units(parsed, source, units)
            && !spans.is_empty()
            && let Ok(short) = parser.prepare(q, split, true)
            && let Ok(other) = parser.search(q, &short, large)
            && parsed.tree.same_meaning(&other.tree)
        {
            for word in other.ambiguous_words {
                if !spans.contains(&word.span) || !matches!(word.selected, Reading::Unit(_)) {
                    continue;
                }
                if let Some(prior) = parsed
                    .ambiguous_words
                    .iter_mut()
                    .find(|w| w.span == word.span)
                {
                    if prior.selected == word.selected
                        && prior.options.iter().all(|r| word.options.contains(r))
                    {
                        *prior = word;
                    }
                } else {
                    parsed.ambiguous_words.push(word);
                }
            }
            parsed.ambiguous_words.sort_by_key(|w| w.span);
        }
        if first.is_err()
            && (sentence.terms.len() < split.len() || sentence.compound)
            && !sentence.has_complete_time_phrase()
            && let Ok(short) = parser.prepare(q, split, true)
            && let Ok(mut parsed) = parser.search(q, &short, large)
        {
            // The spelling still occurred, even when a shorter grouping
            // of the same tokens gives the only valid expression.
            for term in &sentence.terms {
                if term.languages.len() == 1
                    && term
                        .options
                        .iter()
                        .any(|o| !o.has(|role| matches!(role, Production::Ignore)))
                    && !q.choices.iter().any(|c| c.span == term.token.span)
                {
                    parsed.languages.extend(term.languages.iter().cloned());
                }
            }
            return Ok(parsed);
        }
        first.map_err(|mut e| {
            if e.reason == Reason::TooComplex {
                return large;
            }
            // Splitting a place and its case ending can make a place
            // look known where a rate requires a unit. Report the
            // original unknown word if no reading used the split.
            if matches!(e.reason, Reason::MissingOperator | Reason::Syntax)
                && let [.., join, place, ending] = sentence.terms.as_slice()
                && e.span == join.token.span
                && join
                    .options
                    .iter()
                    .any(|o| o.has(|p| matches!(p, Production::JoinUnits)))
                && place.options.iter().all(|o| o.zone.is_some())
                && ending.token.text.starts_with('_')
                && let Some(original) = tokens.last()
                && original.span == place.token.span.union(ending.token.span)
            {
                return ParseError {
                    reason: Reason::UnknownWord,
                    span: original.span,
                };
            }
            if let Some(span) = pending_group(tokens, &sentence.terms, &e) {
                return ParseError {
                    reason: Reason::Incomplete,
                    span,
                };
            }
            if e.reason == Reason::Incomplete && e.span == Span::default() {
                // With only introductory words or punctuation, the
                // missing expression begins after the entire query.
                let end = large.span.end;
                e.span = Span { start: end, end };
            }
            if e.reason == Reason::UnknownWord
                && sentence.terms.iter().any(|term| {
                    term.token.span == e.span
                        && term.options.iter().any(|a| a.zone.is_some())
                        && term.options.iter().any(|a| a.unit.is_some())
                })
            {
                // A place may also be a known unit outside a zone slot.
                e.reason = Reason::Syntax;
            }
            if e.reason == Reason::Syntax
                && let [before @ .., name, slash] = sentence.terms.as_slice()
                && before
                    .last()
                    .is_none_or(|open| open.token.text == "(" && e.span == name.token.span)
                && slash.token.text == "/"
                && name.options.iter().any(|a| a.unit.is_some())
            {
                e.reason = Reason::Incomplete;
                e.span = slash.token.span;
            }
            // If the opening phrase has no valid production, report its
            // first token. Later syntax errors keep their own span.
            let opening = e.reason == Reason::Syntax
                && sentence
                    .terms
                    .first()
                    .is_some_and(|term| term.token.span == e.span);
            if (opening || matches!(e.reason, Reason::MissingOperator | Reason::Incomplete))
                && let Some(token) = tokens.iter().find(|t| {
                    if e.reason == Reason::Incomplete {
                        t.span.end == e.span.end
                    } else {
                        t.span.start == e.span.start
                    }
                })
                && e.span.start <= token.span.start
                && e.span.end >= token.span.end
                && e.reason != Reason::UnknownWord
            {
                e.span = token.span
            }
            e
        })
    }
}
impl Parser {
    pub fn parse(&self, q: &Query) -> Result<Parsed> {
        self.analyze(q)?.read()
    }
    pub fn analyze<'a>(&'a self, q: &'a Query) -> Result<Analysis<'a>> {
        let tokens = match self.tokens(q) {
            Err(e) if e.reason == Reason::InvalidNumber => {
                if let Some(prefix) = (Span {
                    start: 0,
                    end: e.span.start,
                })
                .text(&q.text)
                {
                    let mut before = q.clone();
                    before.text = prefix.to_owned();
                    if let Ok(part) = self.tokens(&before)
                        && let Err(first) = self.prepare(&before, &part, false)
                        && first.reason == Reason::UnknownWord
                    {
                        return Err(first);
                    }
                }
                return Err(e);
            }
            other => other?,
        };
        let large = ParseError {
            span: Span {
                start: 0,
                end: q.text.encode_utf16().count(),
            },
            reason: Reason::TooComplex,
        };
        let mut depth = 0usize;
        for token in &tokens {
            match token.text.as_str() {
                "(" => depth = depth.saturating_add(1),
                ")" => depth = depth.saturating_sub(1),
                _ => {}
            }
            if depth >= 32 {
                return Err(large);
            }
        }
        let split = self.split(&tokens);
        if split.len() > 1_000 {
            return Err(large);
        }
        let sentence = self.prepare(q, &split, false)?;
        Ok(Analysis {
            parser: self,
            query: q,
            tokens,
            split,
            sentence,
            large,
        })
    }

    fn resolve_readings(
        &self,
        text: &str,
        tree: &Node,
        word: &mut AmbiguousWord,
        alive: &BTreeSet<Reading>,
    ) {
        // Adjacent denominations imply a choice of the smaller unit.
        // An explicit list already fixes their common standard.
        let monetary = |id: &str| {
            self.data
                .units
                .get(id)
                .is_some_and(|u| u.standard.is_some())
        };
        let denomination = match &tree.kind {
            Expr::Convert(_, Target::Units(units), _) => {
                units.iter().zip(units.iter().skip(1)).any(|(prior, next)| {
                    let Some(factor) = prior.first() else {
                        return false;
                    };
                    let between = Span {
                        start: factor.span.end,
                        end: word.span.start,
                    };
                    next.iter().any(|f| f.span == word.span && monetary(&f.id))
                        && between.text(text).is_some_and(|gap| gap.trim().is_empty())
                })
            }
            _ => false,
        };
        word.options.retain(|r| {
            alive.contains(r)
                || r == &word.selected
                || denomination
                    && matches!(r,Reading::Unit(u) if u.factors.iter().any(|(id,_)| monetary(id)))
        });
        if let Expr::Convert(source, Target::Unit(factors), _) = &tree.kind
            && word.span.end <= source.span.start
            && let [factor] = factors.as_slice()
            && factor.span == word.span
            && let Some(unit) = self.data.units.get(&factor.id)
        {
            // A fronted target asks for a matching dimension.
            word.options.retain(|r| match r {
                Reading::Unit(u) => match u.factors.as_slice() {
                    [(id, 1)] => self
                        .data
                        .units
                        .get(id)
                        .is_some_and(|other| other.dimension == unit.dimension),
                    _ => true,
                },
                _ => true,
            });
        }
    }

    fn search(&self, q: &Query, s: &Sentence, large: ParseError) -> Result<Parsed> {
        let plan = Plan::new(self, s, q);
        let mut best: Option<(i32, Parsed)> = None;
        let mut menus = BTreeMap::<Span, BTreeSet<Reading>>::new();
        let mut targets = BTreeMap::<Span, BTreeSet<Reading>>::new();
        let mut simple = BTreeMap::<Span, BTreeSet<Reading>>::new();
        let mut meanings = BTreeMap::<(Span, Reading), (i32, Rc<Node>)>::new();
        let mut failure = None;
        let mut selected = vec![0usize; plan.radices.len()];
        for _ in 0..plan.limit {
            let mut words = Vec::with_capacity(s.terms.len());
            let mut choices = Vec::new();
            let mut languages = BTreeSet::new();
            let mut cost = 0i32;
            let mut forced = true;
            let mut skipped = false;
            let mut question = None;
            let mut range_correction = false;
            let mut multiple_ranges = false;
            for (term, slot) in s.terms.iter().zip(&plan.slots) {
                let group = slot
                    .groups
                    .get(selected.get(slot.digit).copied().unwrap_or_default())
                    .ok_or(large)?;
                let index = *group.first().ok_or(large)?;
                let a = term.options.get(index).ok_or(large)?;
                if let Some(chosen) = slot.pick {
                    forced &= chosen == index
                        || a.reading.is_some()
                            && term
                                .options
                                .get(chosen)
                                .is_some_and(|o| o.reading == a.reading);
                    // A single picked reading may allow different
                    // grammatical roles. Keep their relative costs.
                    if let Some(first) = term.options.get(chosen)
                        && first.reading == a.reading
                    {
                        cost = cost.saturating_add(a.cost.saturating_sub(first.cost));
                    }
                } else {
                    cost = cost.saturating_add(a.cost);
                    if a.correction && a.has(|p| matches!(p, Production::RangeMiddle)) {
                        multiple_ranges = range_correction;
                        range_correction = true;
                    }
                }
                if a.has(|role| matches!(role, Production::Ignore)) {
                    if a.requires_conversion {
                        question = Some(term.token.span);
                    }
                    skipped = true;
                    continue;
                }
                if slot.pick.is_some() || a.correction {
                    languages.extend(a.languages.iter().cloned());
                } else if term.languages.len() == 1
                    || term.languages.len() < s.language_count && term.options.len() == 1
                {
                    languages.extend(term.languages.iter().cloned());
                }
                if let Some(reading) = &a.reading
                    && term.options.len() > 1
                {
                    choices.push((term, reading, group));
                }
                words.push(WordAt {
                    token: &term.token,
                    alt: a,
                    space: term.token.space || skipped,
                });
                skipped = false;
            }
            // A single disputed connector can rescue an interval.
            // If that fails, diagnose the original reading.
            if multiple_ranges {
                if !plan.advance(&mut selected) {
                    break;
                }
                continue;
            }
            let mut reader = Reader::new(self, q, words);
            let result = reader.finish().and_then(|answer| {
                if let Some(span) = question
                    && !matches!(answer.0.kind, Expr::Convert(..))
                {
                    Err(ParseError {
                        span,
                        reason: Reason::IncompatibleUnits,
                    })
                } else {
                    Ok(answer)
                }
            });
            match result {
                Ok((tree, penalty, known_dimension)) => {
                    cost = cost.saturating_add(penalty);
                    if !reader.literal_units.is_empty() {
                        choices.retain(|(term, _, _)| {
                            !reader.literal_units.contains(&term.token.span)
                        });
                    }
                    // All contested words on this path share a single tree.
                    let mut meaning = None;
                    for (term, reading, group) in &choices {
                        if matches!(reading, Reading::Word(_))
                            || term.languages.len() > 1
                                && term
                                    .options
                                    .iter()
                                    .any(|a| matches!(a.reading, Some(Reading::Word(_))))
                        {
                            let key = (term.token.span, (*reading).clone());
                            if meanings.get(&key).is_none_or(|(prior, _)| *prior > cost) {
                                let shared = meaning.get_or_insert_with(|| Rc::new(tree.clone()));
                                meanings.insert(key, (cost, Rc::clone(shared)));
                            }
                        }
                        // An alternative that reads the connector as
                        // division need not cancel a product's divisor.
                        if known_dimension && written_product(&tree)
                            || matches!(&tree.kind, Expr::Binary(Operator::Divide, _, amount)
                                if term.token.span.start >= amount.span.start || !written_rate_or_power(amount))
                            || matches!(&tree.kind, Expr::PerUnit(_, units)
                                if units.iter().any(|u| u.span == term.token.span))
                        {
                            simple.entry(term.token.span).or_default().extend(
                                group
                                    .iter()
                                    .filter_map(|&i| term.options.get(i)?.reading.clone()),
                            );
                        }
                        let readings = group
                            .iter()
                            .filter_map(|&i| term.options.get(i)?.reading.clone());
                        // A conversion particle can also put this unit in
                        // the denominator, preserving the same choice.
                        if written_target(&tree, term.token.span)
                            || !term.token.space
                                && matches!(&tree.kind, Expr::Quantity(_, units) | Expr::PerUnit(_, units)
                                    if units.iter().any(|u| u.exponent < 0 && u.span == term.token.span))
                        {
                            targets
                                .entry(term.token.span)
                                .or_default()
                                .extend(readings.clone());
                        }
                        menus.entry(term.token.span).or_default().extend(readings);
                    }
                    if forced && best.as_ref().is_none_or(|(prior, _)| cost < *prior) {
                        let mut ambiguous_words = Vec::new();
                        for (term, reading, _) in choices {
                            // A leading relative date can also name a rate
                            // when the article doubles as a conversion word.
                            if term.token.span.start == tree.span.start
                                && matches!(reading, Reading::Word(_))
                                && matches!(&tree.kind, Expr::Binary(_, start, _) if matches!(start.kind, Expr::Date(_) | Expr::Moment(..)))
                                && term.options.iter().any(|a| {
                                    a.has(|role| matches!(role, Production::RelativePrefix(_)))
                                })
                                && !s.terms.get(1).is_some_and(|article| {
                                    let has = |role: fn(Production) -> bool| {
                                        article.options.iter().any(|a| a.has(role))
                                    };
                                    has(|r| matches!(r, Production::ImpliedOne))
                                        && has(|r| matches!(r, Production::Target))
                                })
                            {
                                continue;
                            }
                            let options = term.options(self, reading, &tree);
                            if options.len() > 1 {
                                ambiguous_words.push(AmbiguousWord {
                                    span: term.token.span,
                                    selected: reading.clone(),
                                    options,
                                })
                            }
                        }
                        best = Some((
                            cost,
                            Parsed {
                                tree,
                                ambiguous_words,
                                languages,
                            },
                        ))
                    }
                }
                Err(e) if forced && !range_correction => {
                    let issue = Diagnosis::at(&reader, e, cost);
                    if failure
                        .as_ref()
                        .is_none_or(|old: &Diagnosis| issue.rank < old.rank)
                    {
                        failure = Some(issue)
                    }
                }
                Err(_) => {}
            }
            if !plan.advance(&mut selected) {
                break;
            }
        }
        let (_, mut parsed) = best.ok_or_else(|| failure.map_or(large, |f| f.unresolved(q, s)))?;
        // After the first target, a unit may have displaced the preferred
        // list conjunction. The competing connector made this list possible.
        if s.language_count > 1
            && let Expr::Convert(_, Target::Units(units), _) = &parsed.tree.kind
            && let Some(first) = units.first().and_then(|f| f.first())
        {
            for term in &s.terms {
                if term.token.span.start > first.span.start
                    && units.iter().flatten().any(|f| {
                        f.span.start == term.token.span.start || f.span.end == term.token.span.end
                    })
                    && term.options.iter().any(|o| o.list_member)
                    && let Some(word) = term
                        .options
                        .iter()
                        .find(|o| o.correction && o.has(|p| matches!(p, Production::Target)))
                    && !q.choices.iter().any(|c| c.span == term.token.span)
                {
                    parsed.languages.extend(word.languages.iter().cloned());
                }
            }
        }
        // A connector and a neighbouring unit can exchange roles on
        // the same path. Offer this choice only at the connector.
        let connectors: BTreeSet<_> = parsed
            .ambiguous_words
            .iter()
            .filter(|word| matches!(word.selected, Reading::Word(_)))
            .flat_map(|word| {
                word.options.iter().filter_map(|r| {
                    if !matches!(r, Reading::Unit(_)) {
                        return None;
                    }
                    meanings
                        .get(&(word.span, r.clone()))
                        .map(|(_, tree)| Rc::as_ptr(tree))
                })
            })
            .collect();
        let mut comparisons = BTreeMap::new();
        for word in &mut parsed.ambiguous_words {
            // A different grammar may drop the conversion and use its
            // last word in a new amount. That does not supply another
            // destination or a reading to remember for this target.
            let viable = if written_target(&parsed.tree, word.span) {
                &targets
            } else {
                &menus
            };
            if let Some(alive) = viable.get(&word.span) {
                self.resolve_readings(&q.text, &parsed.tree, word, alive);
            }
            // If a unit cancels a divisor or gives a known powered
            // dimension, do not suggest readings that break this relation.
            if let Some(known) = simple.get(&word.span)
                && written_product(&parsed.tree)
                && known.contains(&word.selected)
                && matches!(word.selected, Reading::Unit(_))
            {
                word.options
                    .retain(|r| !matches!(r, Reading::Unit(_)) || known.contains(r));
            }
            let term = s.terms.iter().find(|t| t.token.span == word.span);
            // If one language knows the suffix as a multiplier, its
            // successful reading goes before units from the other
            // language. Apply this only after discarding failed readings.
            if word.options.iter().all(|r| matches!(r, Reading::Unit(_)))
                && let Some(term) = term
                && term.languages.len() > 1
                && term.options.iter().any(|a| {
                    a.uses
                        .iter()
                        .any(|sense| matches!(sense, lexicon::Sense::Scale(_)))
                        && a.languages != term.languages
                        && term.options.iter().any(|u| {
                            u.reading.as_ref() == Some(&word.selected) && u.languages == a.languages
                        })
                })
            {
                word.options.sort_by_key(|r| *r != word.selected);
            }
            let primary_unit = term
                .and_then(|t| t.options.first())
                .is_some_and(|a| a.reading.as_ref() == Some(&word.selected) && a.unit.is_some());
            // Two languages can assign different roles to a word yet use
            // exactly the same one here. Offer only distinct expressions.
            word.options.retain(|r| {
                r == &word.selected
                    || meanings
                        .get(&(word.span, r.clone()))
                        .is_none_or(|(_, tree)| {
                            !(matches!(r, Reading::Word(_))
                                && connectors.contains(&Rc::as_ptr(tree))
                                && !primary_unit)
                                && !*comparisons
                                    .entry(Rc::as_ptr(tree))
                                    .or_insert_with(|| tree.same_meaning(&parsed.tree))
                        })
            });
        }
        parsed.ambiguous_words.retain(|w| w.options.len() > 1);
        self.add_angle_menus(q, &mut parsed);
        parsed.ambiguous_words.sort_by_key(|word| word.span);
        Ok(parsed)
    }
}

// Prefer an explanation of the entire query. Without one, highlight
// the first unconsumed word of the longest successful prefix.
struct Diagnosis {
    error: ParseError,
    rank: (u8, usize, i32),
}

impl Diagnosis {
    /// If all readings failed, distinguish an unattached place name
    /// from the first misplaced marker in a known time phrase.
    fn zone_error(&self, terms: &[Term]) -> Option<ParseError> {
        use Production::*;
        use Reason::*;
        let has = |t: &Term, role: fn(Production) -> bool| t.options.iter().any(|a| a.has(role));
        let place = |t: &Term| t.options.iter().any(|a| a.zone.is_some());
        let error = |reason, t: &Term| {
            Some(ParseError {
                reason,
                span: t.token.span,
            })
        };
        if self.error.reason == IncompatibleUnits {
            // An unbound unit question between two places prevents
            // the second name from occupying a destination position.
            if let [.., first, question, marker, city] = terms
                && place(first)
                && has(question, |p| matches!(p, UnitQuestion))
                && has(marker, |p| matches!(p, Target | ZoneFirst))
                && place(city)
            {
                return error(UnknownWord, city);
            }
            // A clock can take a source before its destination. Once
            // the sum has failed the first conversion word and both
            // places are outside the arithmetic expression.
            if let [n, operator, rest @ .., city] = terms
                && n.token.value().is_some()
                && matches!(operator.token.text.as_str(), "+" | "-")
                && place(city)
            {
                for window in rest.windows(3) {
                    if let [last, marker, first] = window
                        && (last.token.value().is_some() || has(last, |p| matches!(p, Meridiem(_))))
                        && has(marker, |p| matches!(p, Target))
                        && place(first)
                        && self.error.span.end >= first.token.span.end
                    {
                        return Some(ParseError {
                            reason: IncompatibleUnits,
                            span: n.token.span.union(last.token.span),
                        });
                    }
                }
            }
            return None;
        }
        if self.error.reason == UnknownWord {
            for window in terms.windows(4) {
                // The optional end of a unit question may itself
                // name a place. Two adjacent names cannot both be
                // the implicit destination of a duration.
                if let [question, unit, ending, city] = window
                    && self.error.span == city.token.span
                    && has(question, |p| matches!(p, UnitQuestion))
                    && unit.options.iter().any(|a| a.unit.is_some())
                    && has(ending, |p| matches!(p, Ignore))
                    && place(ending)
                    && place(city)
                {
                    return error(Syntax, ending);
                }
                if let [operator, marker, city, question] = window
                    && self.error.span == city.token.span
                    && matches!(operator.token.text.as_str(), "(" | "+" | "-" | "*" | "/")
                    && has(marker, |p| matches!(p, Target | ZoneFirst))
                    && place(city)
                    && has(question, |p| matches!(p, CurrentMoment))
                {
                    return error(Syntax, marker);
                }
            }
        }
        let [number, middle @ .., city] = terms else {
            return None;
        };
        let n = number.token.value()?;
        if !place(city) {
            return None;
        }
        // A second amount without an operator cannot introduce
        // a clock. The closing place is outside any zone position.
        if self.error.reason == MissingOperator
            && let [.., hour, marker, relation] = middle
            && hour.token.value().is_some()
            && has(marker, |p| matches!(p, Meridiem(_)))
            && has(relation, |p| matches!(p, Target | ZoneFirst))
        {
            return error(UnknownWord, city);
        }
        // After a scalar the question cannot introduce a conversion.
        if self.error.reason == MissingOperator
            && let [question] = middle
            && has(question, |p| matches!(p, CurrentMoment))
        {
            return error(UnknownWord, city);
        }
        // A spoken clock has at most two digits for its hour. The
        // written duration can stand on its own, a day part cannot.
        if n <= &unitcast_number::integer(99) {
            return None;
        }
        match middle {
            [marker, relation]
                if has(marker, |p| matches!(p, Meridiem(_)))
                    && has(relation, |p| matches!(p, ZoneFirst)) =>
            {
                error(Syntax, marker)
            }
            [hour, count, minute, relation]
                if count.token.value().is_some()
                    && has(hour, |p| matches!(p, ClockSuffix))
                    && has(minute, |p| matches!(p, ClockMinute))
                    && has(relation, |p| matches!(p, ZoneFirst)) =>
            {
                error(UnknownWord, city)
            }
            _ => None,
        }
    }

    /// If a second language offered a conversion and all readings
    /// failed, an unbound word in the preferred grammar takes priority
    /// over a value error from the attempted conversion.
    fn unresolved(self, q: &Query, sentence: &Sentence) -> ParseError {
        use Reason::*;
        let error = self.error;
        if matches!(
            error.reason,
            UnknownWord | MissingOperator | IncompatibleUnits
        ) && let Some(location) = self.zone_error(&sentence.terms)
        {
            return location;
        }
        let [source @ .., marker, target] = sentence.terms.as_slice() else {
            return error;
        };
        if sentence.language_count < 2
            || !q.choices.is_empty()
            || !matches!(error.reason, InvalidNumber | IncompatibleUnits)
            || !marker
                .options
                .iter()
                .any(|a| a.has(|p| matches!(p, Production::Target)))
        {
            return error;
        }
        let list = marker
            .options
            .first()
            .is_some_and(|a| a.has(|p| matches!(p, Production::TargetList)))
            && marker
                .options
                .iter()
                .any(|a| a.correction && a.has(|p| matches!(p, Production::Target)));
        let unit = marker.options.first().is_some_and(|a| a.unit.is_some());
        if unit
            && error.reason == InvalidNumber
            && marker.options.iter().any(|a| a.weaker_word)
            && source.iter().any(|t| {
                t.options.iter().any(|a| {
                    a.uses
                        .iter()
                        .any(|s| matches!(s, crate::lexicon::Sense::Month(_)))
                })
            })
        {
            return ParseError {
                reason: Syntax,
                span: marker.token.span,
            };
        }
        // A scale word absorbed the preceding digits. There is
        // no measured duration to which the destination can attach.
        let scale = unit && error.span.end <= marker.token.span.end
            && source.iter().any(|t|matches!(t.options.as_slice(),[a] if a.number_word().is_some_and(|w|w.kind==NumberWordKind::Scale)));
        if list || scale {
            if target.options.iter().any(|a| a.zone.is_some()) {
                return ParseError {
                    reason: UnknownWord,
                    span: target.token.span,
                };
            }
            if target
                .options
                .iter()
                .any(|a| a.unit.is_some() || a.has(|p| matches!(p, Production::Epoch)))
            {
                return ParseError {
                    reason: Syntax,
                    span: target.token.span,
                };
            }
        }
        error
    }

    fn at(reader: &Reader<'_>, mut error: ParseError, cost: i32) -> Self {
        use Reason::*;
        let end = reader.words.last().map_or(0, |w| w.token.span.end);
        let mut complete = reader.at >= reader.words.len() || error.span.end >= end;
        if error.reason == Incomplete
            && let [only] = reader.words.as_slice()
            && only
                .alt
                .has(|role| matches!(role, Production::LeadingRate | Production::Target))
        {
            error.reason = Syntax;
        }
        // A relative phrase needs a duration before an operator
        // can extend it. A slash still belongs to the written unit.
        if error.reason == Incomplete
            && let [first, .., last] = reader.words.as_slice()
            && first
                .alt
                .has(|p| matches!(p, Production::RelativePrefix(_)))
            && (last.token.text == "/"
                || !reader.words.iter().any(|word| {
                    word.alt
                        .unit
                        .and_then(|id| reader.parser.data.spellings.get(id))
                        .is_some_and(|spelling| reader.starts_with_duration(spelling))
                }))
        {
            error = ParseError {
                reason: Syntax,
                span: first.token.span,
            };
        }
        // A clock followed by an interval endpoint or a destination
        // is complete even when it gives an impossible time of day.
        if error.reason == InvalidNumber
            && error
                .span
                .text(&reader.query.text)
                .is_some_and(|s| s.contains(':'))
            && reader.has(|p| {
                matches!(
                    p,
                    Production::Target | Production::RangeMiddle | Production::RangeStartSuffix
                )
            })
            && (reader.zone_follows() || reader.get(1).is_some_and(|w| w.token.value().is_some()))
        {
            complete = true;
        }
        // A named date followed by a clock can fail before the clock
        // is read. A weekday abbreviation cannot rescue the invalid date.
        if error.reason == InvalidNumber
            && reader.has(|p| matches!(p, Production::LeadingRate | Production::ClockPrefix))
            && reader.get(1).is_some_and(|w| w.token.value().is_some())
            && reader.words.iter().take(reader.at).any(|word| {
                word.token.span.start >= error.span.start
                    && word
                        .alt
                        .uses
                        .iter()
                        .any(|s| matches!(s, crate::lexicon::Sense::Month(_)))
            })
        {
            complete = true;
        }
        if error.reason == Syntax
            && let Some((word, tail)) = reader
                .words
                .iter()
                .enumerate()
                .find(|(_, w)| w.token.span == error.span)
                .map(|(index, w)| (w, reader.words.get(index.saturating_add(1))))
            && tail.is_some_and(|t| t.token.value().is_some())
            && word
                .alt
                .unit
                .and_then(|i| reader.parser.data.spellings.get(i))
                .is_some_and(|u| u.written_before)
        {
            error.reason = MissingOperator;
        }
        if !complete
            && error.reason == IncompatibleUnits
            && let Some(next) = reader.word()
        {
            let operator = matches!(next.token.text.as_str(), "+" | "-" | "*" | "/" | "^" | "→")
                || next
                    .alt
                    .has(|role| matches!(role, Production::Infix(..) | Production::Target));
            if operator && reader.get(1).is_none() {
                error = ParseError {
                    reason: Incomplete,
                    span: next.token.span,
                };
                complete = true;
            } else if next.token.text == ")" {
                let mut balance = 0i32;
                complete = reader.words.iter().all(|word| {
                    match word.token.text.as_str() {
                        "(" => balance = balance.saturating_add(1),
                        ")" => balance = balance.saturating_sub(1),
                        _ => {}
                    }
                    balance >= 0
                }) && (balance == 0
                    || reader.words.last().is_some_and(|w| w.token.text == "("));
            } else if operator && next.token.text != "/" {
                complete = true;
            }
        }
        if !complete
            && error.reason == IncompatibleUnits
            && let Some(next) = reader.word()
        {
            error = ParseError {
                span: next.token.span,
                reason: if next.alt.zone.is_some() {
                    // Outside a zone position a place alone is unknown.
                    UnknownWord
                } else if matches!(
                    next.token.kind,
                    TokenKind::Number(_) | TokenKind::Fraction(..)
                ) || next.token.text == "("
                {
                    MissingOperator
                } else {
                    Syntax
                },
            };
        }
        let priority =
            match error.reason {
                // An explicitly marked clock is complete. Prefer its
                // invalid field to an unfinished amount that uses one
                // of the two markers as a unit instead.
                InvalidNumber
                    if complete
                        && error.span.start == 0
                        && error.span.end == end
                        && (reader.words.first().is_some_and(|w| {
                            w.alt.has(|p| matches!(p, Production::ClockPrefix))
                        }) && reader.words.last().is_some_and(|w| {
                            w.alt.has(|p| matches!(p, Production::ClockSuffix))
                        }) || matches!(reader.words.as_slice(), [day, marker, ..]
                            if day.alt.has(|p| matches!(p, Production::RelativeDay))
                                && marker.alt.has(|p| matches!(p, Production::ClockPrefix))))
                        && reader.words.iter().any(|w| w.token.text == ":") =>
                {
                    0
                }
                // If a secondary conversion phrase also failed to
                // interpret the date, keep the original diagnostic.
                _ if reader.words.iter().any(|w| {
                    w.alt.weaker_word && w.alt.has(|p| matches!(p, Production::Target))
                }) && reader.words.iter().any(|w| {
                    w.alt
                        .uses
                        .iter()
                        .any(|s| matches!(s, crate::lexicon::Sense::Month(_)))
                }) =>
                {
                    8
                }
                // The primary reading may still be unfinished. A weaker
                // reading of a unit incurs at least 3,000 in lexical cost.
                // A clock marker can have a higher lexical cost than
                // a preposition. Its following operator is still open.
                Incomplete
                    if complete
                        && (cost < 3000
                            || matches!(reader.words.as_slice(), [.., marker, operator]
                        if marker.alt.has(|p| matches!(p, Production::Meridiem(_)))
                        && matches!(operator.token.text.as_str(), "+" | "-" | "*" | "/"))) =>
                {
                    0
                }
                InvalidNumber if complete => 1,
                IncompatibleUnits if complete => 2,
                Incomplete if complete => 3,
                MissingOperator => 4,
                TooComplex if complete => 5,
                TooComplex => 7,
                _ => 6,
            };
        let remaining = if priority == 6 || priority == 4 {
            end.saturating_sub(error.span.start)
        } else if priority <= 1
            && reader.words.iter().any(|w| w.token.text == ":")
            && (reader.words.iter().any(|w| w.alt.zone.is_some()) || priority == 0)
        {
            // Keep a source place in the invalid clock span, while a
            // following destination stays outside it.
            end.saturating_sub(error.span.end.saturating_sub(error.span.start))
        } else {
            0
        };
        Self {
            error,
            rank: (priority, remaining, cost),
        }
    }
}

struct Slot {
    digit: usize,
    groups: Vec<Vec<usize>>,
    pick: Option<usize>,
}
struct Plan {
    slots: Vec<Slot>,
    radices: Vec<usize>,
    limit: usize,
}

impl Plan {
    // Each grammatical choice occupies a digit of a mixed-radix number.
    // Equivalent spellings share a digit, but remain distinct menu entries.
    fn new(parser: &Parser, s: &Sentence, q: &Query) -> Self {
        let mut radices = Vec::new();
        let mut slots = Vec::new();
        let limit = 20_000usize
            .checked_div(s.terms.len())
            .unwrap_or(512)
            .min(512);
        let mut total = 1usize;
        // A smaller denomination may determine which standard the preceding
        // word belongs to. Such a standard must get its own attempt.
        let mut required = BTreeSet::new();
        for term in &s.terms {
            let mut standards = term.options.iter().filter_map(|option| {
                let row = parser.data.spellings.get(option.unit?)?;
                let [(id, _)] = row.reading.factors.as_slice() else {
                    return None;
                };
                parser.data.units.get(id)?.standard.as_ref()
            });
            if let Some(first) = standards.next()
                && standards.all(|s| s == first)
            {
                required.insert(first);
            }
        }
        for term in &s.terms {
            let pick = term.picked(q);
            let mut groups = Vec::<Vec<usize>>::new();
            for (index, option) in term.options.iter().enumerate() {
                let spelling = option.unit.and_then(|i| parser.data.spellings.get(i));
                let prior = spelling.and_then(|name| {
                    groups.iter_mut().find(|group| {
                        let Some(other) = group
                            .first()
                            .and_then(|&i| term.options.get(i))
                            .and_then(|a| a.unit)
                            .and_then(|i| parser.data.spellings.get(i))
                        else {
                            return false;
                        };
                        interchangeable(parser, name, other, &required)
                    })
                });
                if let Some(group) = prior {
                    if pick == Some(index) {
                        group.insert(0, index)
                    } else {
                        group.push(index)
                    }
                } else {
                    groups.push(vec![index])
                }
            }
            if let Some(p) = pick
                && let Some(i) = groups.iter().position(|g| g.first() == Some(&p))
            {
                groups.swap(0, i);
            }
            let digit = if groups.len() > 1 {
                total = total.saturating_mul(groups.len());
                radices.push(groups.len());
                radices.len().saturating_sub(1)
            } else {
                usize::MAX
            };
            slots.push(Slot {
                digit,
                groups,
                pick,
            });
            // A later target can borrow a denominator. Compare its
            // numerator with the preferred reading of the earlier word
            // before grouping the other standards of this dimension.
            if let Some(id) = term
                .options
                .get(pick.unwrap_or_default())
                .and_then(|a| parser.data.spellings.get(a.unit?))
                .and_then(|row| row.reading.factors.first())
                .and_then(|(id, _)| parser.data.units.get(id)?.standard.as_ref())
            {
                required.insert(id);
            }
        }
        // When independent choices exceed the work budget, search consistent
        // interpretations of repeated words first. The same dimension may be
        // required at every term of a long sum or list of arguments.
        if total > limit {
            let mut repeats = BTreeMap::new();
            radices.clear();
            // In a short question, try the grammatical roles of all
            // connectors before less common spellings of the units. The
            // same word may join two factors, introduce a target, then
            // join two more factors.
            let mut order = s
                .terms
                .iter()
                .zip(&mut slots)
                .enumerate()
                .collect::<Vec<_>>();
            let short = s.terms.len() <= 16;
            if short {
                order.sort_by_key(|(_, (term, _))| {
                    term.options.iter().any(|o| {
                        o.has(|r| {
                            matches!(
                                r,
                                Production::Infix(..) | Production::Target | Production::JoinUnits
                            )
                        })
                    })
                });
                for (position, (term, slot)) in &mut order {
                    // With many homonyms, try grammatical joins and targets before
                    // less likely readings, even if the spelling also names a unit.
                    if slot.pick.is_some() {
                        continue;
                    }
                    let amount = s
                        .terms
                        .get(position.saturating_add(1))
                        .is_some_and(|next| next.token.value().is_some());
                    slot.groups.sort_by_key(|g| {
                        let Some(option) = g.first().and_then(|&i| term.options.get(i)) else {
                            return 4;
                        };
                        // Keep the preferred attached scale in the first
                        // combination even when many repeated terms
                        // exhaust the search budget.
                        if option.cost < 0
                            && option
                                .uses
                                .iter()
                                .any(|s| matches!(s, crate::lexicon::Sense::Scale(_)))
                        {
                            return 0;
                        }
                        if position
                            .checked_sub(1)
                            .and_then(|i| s.terms.get(i))
                            .is_some_and(|prev| prev.token.value().is_some())
                            && option.unit.is_some()
                            && term
                                .options
                                .iter()
                                .any(|o| o.has(|r| matches!(r, Production::Target)))
                            && s.terms.get(position.saturating_add(1)).is_some_and(|t| {
                                matches!(t.token.text.as_str(), "+" | "-" | "*" | "×")
                                    || t.token.text == term.token.text
                            })
                        {
                            return 0;
                        }
                        if amount
                            && option
                                .has(|p| matches!(p, Production::Lasting | Production::LeadingRate))
                            || !amount
                                && option.has(|p| {
                                    matches!(p, Production::Target | Production::JoinUnits)
                                })
                        {
                            1
                        } else if option
                            .unit
                            .and_then(|index| parser.data.spellings.get(index))
                            .is_some_and(|u| u.written_after && !u.part)
                        {
                            2
                        } else {
                            3
                        }
                    });
                }
            } else {
                // In a compact sequence of amounts every name must agree
                // with its neighbours before unrelated parts of the query
                // can be read. Vary those choices first.
                order.sort_by_key(|(i, (term, _))| {
                    !term.token.space
                        && i.checked_sub(1)
                            .and_then(|n| s.terms.get(n))
                            .is_some_and(|previous| previous.token.value().is_some())
                        && s.terms
                            .get(i.saturating_add(1))
                            .is_some_and(|next| !next.token.space && next.token.value().is_some())
                });
            }
            for (position, (term, slot)) in order {
                if slot.groups.len() == 1 {
                    continue;
                }
                let separate = short && term.options.iter().any(|a| !a.uses.is_empty());
                // A denominator can rank a grammatical spelling before
                // the unit that leads after a number. Share a digit only
                // when the same index would select the same reading.
                let readings = slot
                    .groups
                    .iter()
                    .map(|group| term.options.get(*group.first()?)?.reading.as_ref())
                    .collect::<Vec<_>>();
                slot.digit = *repeats
                    .entry((
                        &term.token.text,
                        readings,
                        slot.pick,
                        separate.then_some(position),
                    ))
                    .or_insert_with(|| {
                        let digit = radices.len();
                        radices.push(slot.groups.len());
                        digit
                    });
            }
        }
        Self {
            slots,
            radices,
            limit,
        }
    }

    fn advance(&self, selected: &mut [usize]) -> bool {
        for (slot, &radix) in selected.iter_mut().zip(&self.radices).rev() {
            *slot = slot.saturating_add(1);
            if *slot < radix {
                return true;
            }
            *slot = 0;
        }
        false
    }
}

fn interchangeable(
    parser: &Parser,
    a: &UnitSpelling,
    b: &UnitSpelling,
    required: &BTreeSet<&String>,
) -> bool {
    if a.written_after != b.written_after
        || a.written_before != b.written_before
        || a.singular != b.singular
        || a.part != b.part
        || a.reading.count != b.reading.count
    {
        return false;
    }
    if a.reading == b.reading {
        return true;
    }
    let ([first], [second]) = (a.reading.factors.as_slice(), b.reading.factors.as_slice()) else {
        return false;
    };
    let (Some(x), Some(y)) = (
        parser.data.units.get(&first.0),
        parser.data.units.get(&second.0),
    ) else {
        return false;
    };
    // Variant lengths obey the same grammar. Keep their readings alive
    // without multiplying the search space at every occurrence. A pick
    // still moves its spelling to the front of this group.
    if first.1 == second.1
        && x.dimension == y.dimension
        && x.usual.as_ref().unwrap_or(&x.id) == y.usual.as_ref().unwrap_or(&y.id)
    {
        return true;
    }
    first.1 == second.1
        && x.dimension == y.dimension
        && x.standard.as_ref() == Some(&x.id)
        && y.standard.as_ref() == Some(&y.id)
        && !required.contains(&x.id)
        && !required.contains(&y.id)
}

// An explicit power or denominator can resolve the other side of a
// product. Multiplication by a scalar alone supplies no such context.
fn written_product(tree: &Node) -> bool {
    let Expr::Binary(Operator::Multiply, left, right) = &tree.kind else {
        return false;
    };
    written_rate_or_power(left) || written_rate_or_power(right)
}

fn written_rate_or_power(node: &Node) -> bool {
    match &node.kind {
        Expr::Quantity(_, factors) | Expr::PerUnit(_, factors) => {
            factors.iter().any(|f| f.exponent != 1)
        }
        Expr::Binary(Operator::Divide, _, _) => true,
        _ => false,
    }
}

impl Term {
    fn picked(&self, q: &Query) -> Option<usize> {
        let wanted = &q
            .choices
            .iter()
            .find(|c| c.span == self.token.span)?
            .reading;
        self.options
            .iter()
            .position(|a| a.reading.as_ref() == Some(wanted))
    }
    fn options(&self, parser: &Parser, selected: &Reading, tree: &Node) -> Vec<Reading> {
        // After a complete amount, a choice of numeral or article
        // does not disable a compatible conversion in another language.
        let converting = matches!(
            tree.kind,
            Expr::Convert(_, Target::Unit(_) | Target::Units(_), _)
        ) && self.options.iter().any(|a| {
            a.reading.as_ref() == Some(selected) && a.has(|r| matches!(r, Production::Target))
        });
        // A language's grammatical reading represents all its roles in
        // this position. Only another language that knows it solely as
        // a unit can introduce a competing unit reading.
        let word_languages = self
            .options
            .iter()
            .filter(|a| matches!(a.reading, Some(Reading::Word(_))))
            .flat_map(|a| a.languages.iter().cloned())
            .collect::<BTreeSet<_>>();
        let unit_languages = self
            .options
            .iter()
            .filter(|a| a.unit.is_some())
            .flat_map(|a| a.languages.iter().cloned())
            .collect::<BTreeSet<_>>();
        // A list member can double as a conversion marker in a
        // different language. Keep that choice when both trees work.
        let list_member = self
            .options
            .iter()
            .any(|o| o.list_member && o.reading.as_ref() == Some(selected));
        let mut list = Vec::new();
        for option in &self.options {
            let Some(r) = &option.reading else { continue };
            if selected != r {
                if let Some(spelling) = option.unit.and_then(|i| parser.data.spellings.get(i))
                    && spelling.exact_alternative
                    && spelling.text != self.token.text
                    && self
                        .options
                        .iter()
                        .filter_map(|o| parser.data.spellings.get(o.unit?))
                        .any(|u| {
                            u.text == self.token.text
                                && &Reading::Unit(u.reading.clone()) == selected
                        })
                {
                    continue;
                }
                match (selected, r) {
                    (Reading::Word(_), Reading::Word(_))
                        if converting
                            && (option.number_word().is_some()
                                || option.has(|r| matches!(r, Production::ImpliedOne)))
                            && !option.has(|r| {
                                matches!(r, Production::Target | Production::Infix(..))
                            }) =>
                    {
                        continue;
                    }
                    (Reading::Word(_), Reading::Unit(_))
                        if !option.list_member && option.languages.is_subset(&word_languages)
                            || option
                                .unit
                                .and_then(|i| parser.data.spellings.get(i))
                                .is_some_and(|s| s.text != self.token.text)
                                && self.options.iter().any(|o| {
                                    o.reading.as_ref() == Some(selected)
                                        && o.has(|role| matches!(role, Production::Target))
                                }) =>
                    {
                        continue;
                    }
                    (Reading::Unit(_), Reading::Word(_))
                        if !self.token.space
                            && option.scale_language.is_some()
                            && self.options.iter().any(|a| {
                                a.reading.as_ref() == Some(selected)
                                    && a.unit
                                        .and_then(|i| parser.data.spellings.get(i))
                                        .is_some_and(|u| u.exact_alternative)
                            }) =>
                    {
                        continue;
                    }
                    (Reading::Unit(_), Reading::Word(_))
                        if !option.languages.is_disjoint(&unit_languages)
                            && option.has(|role| {
                                matches!(role, Production::ClockSuffix | Production::ClockPrefix)
                                    || matches!(role, Production::Target)
                                        && !list_member
                                        && unit_languages.is_subset(&word_languages)
                            }) =>
                    {
                        continue;
                    }
                    _ => {}
                }
            }
            if !list.contains(r) {
                list.push(r.clone())
            }
        }
        // In a contested phrase the different unit variants of one
        // language form a group in that language's own order.
        if !word_languages.is_empty()
            && unit_languages.len() > 1
            && list.iter().all(|r| matches!(r, Reading::Unit(_)))
        {
            let mut languages = vec![];
            for a in &self.options {
                if a.unit.is_some() && !languages.contains(&&a.languages) {
                    languages.push(&a.languages);
                }
            }
            list.sort_by_key(|reading| {
                self.options
                    .iter()
                    .find(|a| a.reading.as_ref() == Some(reading))
                    .and_then(|a| languages.iter().position(|lang| **lang == a.languages))
            });
        }
        list
    }
}
