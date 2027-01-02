//! Best-first search over lexical readings. Reuse the tokenization, enforce
//! choices by position, and retain every reading that made a valid expression.
use super::grammar::{Reader, WordAt};
use crate::words::Alternative;
use crate::{
    words::{Sentence, Term},
    *,
};
use std::collections::{BTreeMap, BTreeSet};
use std::sync::Arc;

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
fn closing(tokens: &[Token]) -> Option<usize> {
    let mut depth = 0usize;
    tokens.iter().position(|token| {
        match token.text.as_str() {
            "(" => depth = depth.saturating_add(1),
            ")" if depth == 0 => return true,
            ")" => depth = depth.saturating_sub(1),
            _ => {}
        }
        false
    })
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
fn pending_group(tokens: &[Token], error: &ParseError) -> Option<Span> {
    if !matches!(error.reason, Reason::Syntax | Reason::IncompatibleUnits) {
        return None;
    }
    let last = tokens.last()?;
    let open = unclosed(tokens)?;
    (open.start <= error.span.start || last.text == "(").then_some(last.span)
}

impl Analysis<'_> {
    pub fn read(&self) -> Result<Parsed> {
        self.read_query(self.query, &|_| true)
    }
    pub fn with_choices(&self, choices: Vec<ReadingChoice>) -> Result<Parsed> {
        self.with_matching_choices(choices, |_| true)
    }
    pub fn with_matching_choices(
        &self,
        choices: Vec<ReadingChoice>,
        accept: impl Fn(&Tree) -> bool,
    ) -> Result<Parsed> {
        let mut q = self.query.clone();
        q.choices = choices;
        self.read_query(&q, &accept)
    }
    /// Rank complete readings by viability, then by the normal grammar and
    /// vocabulary scores. Keep the best failure for its diagnostic.
    pub fn read_matching(&self, accept: impl Fn(&Tree) -> bool) -> Result<Parsed> {
        self.read_query(self.query, &accept)
    }
    fn read_query(&self, q: &Query, accept: &dyn Fn(&Tree) -> bool) -> Result<Parsed> {
        let parsed = self.resolve(q, accept)?;
        q.check_cancelled()?;
        // Scaling a complete group must not rescue an invalid product
        // by reinterpreting an affine point or a moment as another quantity.
        // Check the operand once, without descending into nested groups.
        if let Some(Expr::Binary(Operator::Multiply | Operator::Divide, left, right)) =
            parsed.tree.calculation()
            && let [open, rest @ ..] = self.split.as_slice()
            && open.text == "("
            && let Some(end) = closing(rest)
            && let Some(close) = rest.get(end)
            && left.span.end <= close.span.end
            && close.span.end <= right.span.start
            && right.folded().is_some()
            && let Some(inner) = rest.get(..end)
        {
            let sentence = self.parser.prepare(q, inner, false)?;
            let original = self.resolve_phrases(q, inner, &sentence, accept)?;
            if original.tree.target.is_some() || !left.same_meaning(&original.tree.value) {
                return Err(ParseError {
                    span: open.span.union(close.span),
                    reason: Reason::IncompatibleUnits,
                });
            }
        }
        Ok(parsed)
    }
    fn resolve_phrases(
        &self,
        q: &Query,
        split: &[Token],
        sentence: &Sentence,
        accept: &dyn Fn(&Tree) -> bool,
    ) -> Result<Parsed> {
        let parser = self.parser;
        let large = self.large;
        let first = parser.search(q, sentence, large, accept);
        if first.is_err()
            && !q.is_cancelled()
            && (sentence.terms.len() < split.len() || sentence.compound)
            && !sentence.has_complete_time_phrase()
            && let Ok(short) = parser.prepare(q, split, true)
            && let Ok(mut parsed) = parser.search(q, &short, large, accept)
        {
            // A complete conversion phrase still needs a destination.
            // Its last word alone might also name a divisor.
            if parsed.tree.target.is_none()
                && sentence.terms.last().is_some_and(|last| {
                    last.token.text.contains(' ')
                        && last
                            .options
                            .iter()
                            .any(|a| a.has(|p| matches!(p, Production::Target)))
                })
            {
                return first;
            }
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
        q.check_cancelled()?;
        first
    }

    fn resolve(&self, q: &Query, accept: &dyn Fn(&Tree) -> bool) -> Result<Parsed> {
        let tokens = &self.tokens;
        let sentence = &self.sentence;
        let large = self.large;
        let first = self.resolve_phrases(q, &self.split, sentence, accept);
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
            if let Some(span) = pending_group(tokens, &e) {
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
    /// A text that is nothing but a zone, which is not an expression without a time.
    pub fn zone(&self, q: &Query) -> Option<NamedZone> {
        let analysis = self.analyze(q).ok()?;
        let terms = &analysis.sentence.terms;
        let words = terms.iter().map(|term| {
            let zone = term.options.iter().find(|option| option.zone.is_some());
            Some(WordAt {
                token: &term.token,
                alt: zone.or_else(|| term.options.first())?,
                space: term.token.space,
                skipped_word: false,
            })
        });
        let mut reader = Reader::new(self, q, words.collect::<Option<Vec<_>>>()?);
        let zone = reader.zone(false).ok()??;
        reader.word().is_none().then_some(zone)
    }
    pub fn analyze<'a>(&'a self, q: &'a Query) -> Result<Analysis<'a>> {
        let large = ParseError {
            span: Span {
                start: 0,
                end: q.text.encode_utf16().count(),
            },
            reason: Reason::TooComplex,
        };
        q.check_cancelled()?;
        // Report an earlier unknown word without scanning the prefix again.
        let tokens = self.scan(q, |prefix| {
            self.prepare(q, prefix, false)
                .err()
                .filter(|e| e.reason == Reason::UnknownWord)
        })?;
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
        let split = self.split(q, &tokens)?;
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
        tree: &Tree,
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
        let denomination = match &tree.target {
            Some(Target::Units(units)) => {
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
        if let Some(Target::Unit(factors)) = &tree.target
            && word.span.end <= tree.value.span.start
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

    fn search(
        &self,
        q: &Query,
        s: &Sentence,
        large: ParseError,
        accept: &dyn Fn(&Tree) -> bool,
    ) -> Result<Parsed> {
        q.check_cancelled()?;
        let plan = Plan::new(self, s, q)?;
        // A conventional spelling keeps its original priority only among
        // readings that work. Menu choices follow the same order.
        type Rank = (bool, usize, usize, i32, bool, crate::algebra::Attachment);
        let mut best: Option<(Rank, Parsed)> = None;
        let mut menus = BTreeMap::<Span, BTreeSet<Reading>>::new();
        let mut simple = BTreeMap::<Span, BTreeSet<Reading>>::new();
        let mut meanings = BTreeMap::<(Span, Reading), (Rank, Arc<Tree>)>::new();
        let mut failure = None;
        let mut selected = vec![0usize; plan.radices.len()];
        for _ in 0..plan.limit {
            q.check_cancelled()?;
            let mut words = Vec::with_capacity(s.terms.len());
            let mut choices = Vec::new();
            let mut languages = BTreeSet::new();
            let mut split_powers = 0usize;
            // Omitting a stop and changing the case or an accent as well is
            // possible, but the exact spelling of another unit comes first.
            let mut secondary = 0usize;
            let mut cost = 0i32;
            let mut forced = true;
            let mut skipped = false;
            let mut question = None;
            let mut missing_part = None;
            let mut covered = 0;
            for (position, (term, slot)) in s.terms.iter().zip(&plan.slots).enumerate() {
                q.check_cancelled()?;
                if term.token.span.start < covered {
                    continue;
                }
                let group = slot
                    .groups
                    .get(selected.get(slot.digit).copied().unwrap_or_default())
                    .ok_or(large)?;
                let index = *group.first().ok_or(large)?;
                let a = term.options.get(index).ok_or(large)?;
                let mut token = &term.token;
                if let Some(first) = &term.first_word {
                    if a.unit.is_some() {
                        covered = token.span.end;
                    } else {
                        token = first;
                    }
                }
                if a.splits_power {
                    split_powers = split_powers.saturating_add(1);
                }
                let exact = |u: &UnitSpelling| phrase_key(&u.text) == phrase_key(&term.token.text);
                let spelling = |a: &Alternative| self.data.spellings.get(a.unit?);
                if spelling(a).is_some_and(|u| {
                    u.abbreviated
                        && !exact(u)
                        && (u.exact_alternative
                            || term.options.iter().filter_map(spelling).any(exact))
                }) {
                    secondary = secondary.saturating_add(1);
                }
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
                }
                if a.has(|role| matches!(role, Production::Ignore)) {
                    if a.requires_conversion {
                        question = Some(term.token.span);
                    }
                    skipped = true;
                    continue;
                }
                // Omitting an intervening word cannot make a number
                // a percentage. A sign introducing its own number
                // can still be at the start of that amount.
                if skipped
                    && a.has(|role| matches!(role, Production::Percentage))
                    && s.terms
                        .get(position.saturating_add(1))
                        .is_none_or(|next| next.token.value().is_none())
                {
                    // A conversion at the end cannot supply the missing part.
                    missing_part = Some(large.span);
                }
                // An explicit pick identifies a meaning. Without one a
                // spelling known to all active languages teaches none.
                if slot.pick.is_some() {
                    let evidence = if a.unit.is_some() {
                        &a.primary
                    } else {
                        &a.languages
                    };
                    languages.extend(evidence.iter().cloned());
                } else if term.languages.len() == 1
                    || term.languages.len() < s.language_count && term.options.len() == 1
                {
                    languages.extend(term.languages.iter().cloned());
                }
                // Only independently written names get individual menus.
                if !term.rate_factor
                    && let Some(reading) = &a.reading
                    && term.options.len() > 1
                {
                    choices.push((term, reading, group));
                }
                words.push(WordAt {
                    token,
                    alt: a,
                    space: token.space || skipped,
                    skipped_word: skipped,
                });
                skipped = false;
            }
            let mut reader = Reader::new(self, q, words);
            let result = reader.finish().and_then(|answer| {
                let unanswered = question.filter(|_| {
                    answer.0.target.is_none() && answer.0.value.destination().is_none()
                });
                if let Some(span) = missing_part.or(unanswered) {
                    Err(ParseError {
                        span,
                        reason: Reason::IncompatibleUnits,
                    })
                } else {
                    Ok(answer)
                }
            });
            match result {
                Ok((tree, penalty, known_dimension, reciprocal)) => {
                    let failed = !accept(&tree);
                    q.check_cancelled()?;
                    cost = cost.saturating_add(penalty);
                    if !reader.literal_units.is_empty() {
                        choices.retain(|(term, _, _)| {
                            !reader.literal_units.contains(&term.token.span)
                        });
                    }
                    // A direct conversion wins an otherwise equal tie.
                    let rank = (
                        failed,
                        reader.alternate_suffixes.saturating_add(secondary),
                        split_powers,
                        cost,
                        reciprocal,
                        reader.attachment,
                    );
                    // All contested words on this path share a single tree.
                    let mut meaning = None;
                    for (term, reading, group) in &choices {
                        q.check_cancelled()?;
                        // Only the first spelling in a grammatical group was
                        // evaluated. The remaining choices are checked when
                        // building their own answers.
                        let readings = group
                            .iter()
                            .skip(usize::from(failed))
                            .filter_map(|&i| term.options.get(i)?.reading.clone());
                        menus.entry(term.token.span).or_default().extend(readings);
                        if failed {
                            continue;
                        }
                        if matches!(reading, Reading::Word(_))
                            || term.options.iter().any(|o| o.scale().is_some())
                            || term.languages.len() > 1
                                && term
                                    .options
                                    .iter()
                                    .any(|a| matches!(a.reading, Some(Reading::Word(_))))
                        {
                            let key = (term.token.span, (*reading).clone());
                            if meanings.get(&key).is_none_or(|(prior, _)| *prior > rank) {
                                let shared = meaning.get_or_insert_with(|| Arc::new(tree.clone()));
                                meanings.insert(key, (rank, Arc::clone(shared)));
                            }
                        }
                        // An alternative that reads the connector as
                        // division need not cancel a product's divisor.
                        if known_dimension && written_product(&tree)
                            || matches!(tree.calculation(), Some(Expr::Binary(Operator::Divide, _, amount))
                                if known_dimension || term.token.span.start >= amount.span.start || !written_rate_or_power(amount))
                            || matches!(tree.calculation(), Some(Expr::PerUnit(_, units))
                                if units.iter().any(|u| u.span == term.token.span))
                        {
                            simple.entry(term.token.span).or_default().extend(
                                group
                                    .iter()
                                    .filter_map(|&i| term.options.get(i)?.reading.clone()),
                            );
                        }
                    }
                    if forced && best.as_ref().is_none_or(|(prior, _)| rank < *prior) {
                        let mut ambiguous_words = Vec::new();
                        for (term, reading, _) in choices {
                            // A leading relative date can also name a rate
                            // when the article doubles as a conversion word.
                            if term.token.span.start == tree.span.start
                                && matches!(reading, Reading::Word(_))
                                && matches!(tree.calculation(), Some(Expr::Binary(_, start, _)) if matches!(start.kind, Expr::Date(_) | Expr::Moment(..)))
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
                            rank,
                            Parsed {
                                tree,
                                ambiguous_words,
                                alternatives: BTreeMap::new(),
                                languages,
                            },
                        ))
                    }
                }
                Err(e) if forced => {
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
        let (_, mut parsed) = best.ok_or_else(|| failure.map_or(large, |f| f.error))?;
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
                        .map(|(_, tree)| Arc::as_ptr(tree))
                })
            })
            .collect();
        let mut comparisons = BTreeMap::new();
        for word in &mut parsed.ambiguous_words {
            q.check_cancelled()?;
            if let Some(alive) = menus.get(&word.span) {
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
            // A numeric selection must not change the case alternatives
            // of a compatible unit.
            if let Some(term) = term {
                let spelling = |r: &Reading| {
                    term.options.iter().find_map(|a| {
                        (a.reading.as_ref() == Some(r)).then_some(())?;
                        self.data.spellings.get(a.unit?)
                    })
                };
                if word
                    .options
                    .iter()
                    .any(|r| spelling(r).is_some_and(|u| u.text == term.token.text))
                {
                    word.options.retain(|r| {
                        r == &word.selected
                            || !spelling(r)
                                .is_some_and(|u| u.exact_alternative && u.text != term.token.text)
                    });
                }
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
                                && connectors.contains(&Arc::as_ptr(tree))
                                && !primary_unit)
                                && !*comparisons
                                    .entry(Arc::as_ptr(tree))
                                    .or_insert_with(|| tree.same_meaning(&parsed.tree))
                        })
            });
        }
        parsed.ambiguous_words.retain(|w| w.options.len() > 1);
        // A long expression can give many words the same alternative
        // tree. Reuse that work for menus when no explicit picks constrain it.
        if q.choices.is_empty() {
            for word in &parsed.ambiguous_words {
                q.check_cancelled()?;
                for reading in word.options.iter().filter(|r| **r != word.selected) {
                    let key = (word.span, reading.clone());
                    if let Some((_, tree)) = meanings.remove(&key) {
                        parsed.alternatives.insert(key, tree);
                    }
                }
            }
        }
        self.add_angle_menus(q, &mut parsed);
        parsed.ambiguous_words.sort_by_key(|word| word.span);
        Ok(parsed)
    }
}

// Prefer errors that account for the complete expression. For syntax
// mistakes, highlight the first token beyond the longest valid prefix.
struct Diagnosis {
    error: ParseError,
    rank: (u8, usize, i32),
}

impl Diagnosis {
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
        if !complete
            && error.reason == IncompatibleUnits
            && let Some(next) = reader.word()
        {
            let operator = matches!(next.token.text.as_str(), "+" | "-" | "*" | "/" | "^" | "→")
                || next
                    .alt
                    .has(|r| matches!(r, Production::Infix(..) | Production::Target));
            // An operator ends the expression that failed. The user may
            // still be writing its other operand.
            if operator {
                complete = true;
                if reader.get(1).is_none() {
                    error = ParseError {
                        reason: Incomplete,
                        span: next.token.span,
                    };
                }
            } else if next.token.text == ")" {
                complete = true;
            } else if next.alt.zone.is_some() {
                error = ParseError {
                    reason: UnknownWord,
                    span: next.token.span,
                };
            }
        }
        let priority = match error.reason {
            Incomplete if complete => 0,
            InvalidNumber => 1,
            IncompatibleUnits if complete => 2,
            MissingOperator => 3,
            TooComplex if complete => 3,
            _ => 4,
        };
        Self {
            error,
            rank: (
                priority,
                if priority >= 3 {
                    end.saturating_sub(error.span.start)
                } else {
                    0
                },
                cost,
            ),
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
    fn new(parser: &Parser, s: &Sentence, q: &Query) -> Result<Self> {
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
            q.check_cancelled()?;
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
            q.check_cancelled()?;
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
                    // One reading may be written on either side of its
                    // amount. Promote the choice in every applicable group.
                    if pick
                        .and_then(|i| term.options.get(i))
                        .is_some_and(|wanted| wanted.reading == option.reading)
                    {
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
                    q.check_cancelled()?;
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
            // Vary phrase boundaries before spending the budget on
            // spellings of words those phrases may already cover.
            order.sort_by_key(|(_, (term, _))| term.first_word.is_some());
            for (position, (term, slot)) in order {
                q.check_cancelled()?;
                if slot.groups.len() == 1 {
                    continue;
                }
                // Identical text can cover different numbers of words.
                // Sharing the choice would also force the same boundaries.
                let separate = term.first_word.is_some()
                    || short && term.options.iter().any(|a| !a.uses.is_empty());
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
        Ok(Self {
            slots,
            radices,
            limit,
        })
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

// A direct product can resolve a written power or cancel a denominator.
// Keep the independent choices inside more complex expressions.
fn written_product(tree: &Tree) -> bool {
    let Some(Expr::Binary(Operator::Multiply, left, right)) = tree.calculation() else {
        return false;
    };
    fn direct(node: &Node) -> bool {
        match &node.kind {
            Expr::Number(..) | Expr::Quantity(..) | Expr::PerUnit(..) => true,
            Expr::Binary(Operator::Multiply | Operator::Divide, a, b) => direct(a) && direct(b),
            _ => false,
        }
    }
    (written_rate_or_power(left) || written_rate_or_power(right)) && direct(left) && direct(right)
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
    fn options(&self, parser: &Parser, selected: &Reading, tree: &Tree) -> Vec<Reading> {
        // After a complete amount, a choice of numeral or article
        // does not disable a compatible conversion in another language.
        let converting = matches!(tree.target, Some(Target::Unit(_) | Target::Units(_)))
            && self.options.iter().any(|a| {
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
                        if converting
                            && !option.list_member
                            && option.languages.is_subset(&word_languages)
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
        // Keep the lengths of one unit together in their original
        // order, even when another language knows a different unit.
        if unit_languages.len() > 1 && list.len() > 2 {
            let family = |r: &Reading| {
                let Reading::Unit(u) = r else { return None };
                let [(id, 1)] = u.factors.as_slice() else {
                    return None;
                };
                let entry = parser.data.units.get(id)?;
                Some(entry.usual.as_ref().unwrap_or(&entry.id))
            };
            let mut first = BTreeMap::new();
            for (position, option) in list.iter().enumerate() {
                first.entry(family(option)).or_insert(position);
            }
            if !first.contains_key(&None) {
                list.sort_by_key(|r| first.get(&family(r)));
            }
        }
        list
    }
}
