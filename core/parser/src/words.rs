//! Prepare a bounded list of lexical alternatives before looking at dimensions.
use crate::weights;
use crate::{
    lexicon::{Sense, Weights, Word},
    tokens::{begins_phrase, key},
    *,
};
use std::collections::{BTreeMap, BTreeSet};
use unitcast_number::One;

const MAX_OPTIONS: usize = 12_000;

#[derive(Clone, Debug, Default)]
pub(crate) struct Alternative {
    pub unit: Option<usize>,
    // A pick teaches only languages where that meaning is preferred.
    pub primary: BTreeSet<String>,
    pub adjacent_rank: Option<i32>,
    pub uses: Vec<Sense>,
    pub zone: Option<NamedZone>,
    pub reading: Option<Reading>,
    pub cost: i32,
    pub shifted: bool,
    pub splits_power: bool,
    pub multiple: bool,
    pub shared_join: bool,
    pub rate_article: bool,
    pub list_member: bool,
    pub weaker_word: bool,
    // Marks an hour and has the spelling of a place.
    pub or_place: bool,
    pub requires_conversion: bool,
    // A number suffix only competes with a unit in its own language.
    pub scale_language: Option<usize>,
    pub languages: BTreeSet<String>,
}

#[derive(Debug)]
pub(crate) struct Term {
    pub token: Token,
    // The competing grammatical word can be shorter than the menu span.
    pub first_word: Option<Box<Token>>,
    pub rate_factor: bool,
    pub options: Vec<Alternative>,
    pub languages: BTreeSet<String>,
}
pub(crate) struct Sentence {
    pub terms: Vec<Term>,
    pub compound: bool,
    pub language_count: usize,
}

impl Sentence {
    /// Splitting a recognized clock phrase into unrelated shorter words
    /// must not reinterpret a failed date calculation into ordinary arithmetic.
    pub fn has_complete_time_phrase(&self) -> bool {
        let has =
            |term: &Term, role: fn(Production) -> bool| term.options.iter().any(|a| a.has(role));
        // A written calendar date remains a date even in an invalid
        // expression. Splitting the numbered month could otherwise
        // reinterpret its three components as elapsed amounts.
        if self.terms.windows(5).any(|window| {
            matches!(window,[year,mark,month,day,end]
                if year.token.text.len() == 4 && year.token.value().is_some()
                    && has(mark, |p| matches!(p, Production::YearMark))
                    && month.options.iter().any(|o| o.uses.iter().any(|s| matches!(s, Sense::Month(_))))
                    && day.token.value().is_some()
                    && has(end, |p| matches!(p, Production::Ordinal)))
        }) {
            return true;
        }
        self.terms.last().is_some_and(|end| {
            end.token.text.contains(' ')
                && has(end, |p| matches!(p, Production::RangeEndSuffix))
                && self
                    .terms
                    .iter()
                    .any(|w| has(w, |p| matches!(p, Production::RangeStartSuffix)))
        }) || self.terms.windows(3).enumerate().any(|(index, group)| {
            matches!(group, [day, marker, hour]
                if marker.token.text.contains(' ')
                    && has(day, |p| matches!(p, Production::RelativeDay))
                    && has(marker, |p| matches!(p, Production::ClockPrefix))
                    // With explicit clock fields an optional article
                    // can follow a range connector instead.
                    && !((has(marker, |p| matches!(p, Production::RangeEnd))
                        || has(day, |p| matches!(p, Production::Meridiem(_))))
                        && self.terms.get(index.saturating_add(3)).is_some_and(|t|t.token.text==":"))
                    && hour.token.value().is_some())
        })
    }
}
struct Phrase {
    token: Token,
    rate_factor: bool,
    languages: BTreeSet<String>,
    recorded: Option<BTreeSet<String>>,
    zones: Vec<NamedZone>,
}
fn capital(phrase: &str) -> bool {
    let mut letters = phrase.chars();
    letters.next().is_some_and(char::is_uppercase) && letters.next().is_none()
}
impl Parser {
    // At spaces a longer spelling must have the whole previous phrase as
    // a registered beginning. Within a word punctuation and powers can also
    // belong to the spelling, so keep searching up to the phrase limit.
    fn phrase_limit(&self, rest: &[Token], numbered: bool) -> usize {
        let limit = rest.len().min(9);
        if numbered {
            return limit;
        }
        for (i, token) in rest.iter().take(limit).enumerate().skip(1) {
            if token.space
                && let Some(prefix) = rest.get(..i)
            {
                let phrase = key(prefix);
                if phrase.contains(',') {
                    continue;
                }
                if !begins_phrase(&phrase, &self.beginnings)
                    && !self.data.zones.can_continue(&phrase)
                {
                    return i;
                }
            }
        }
        limit
    }
    pub(crate) fn has_sense(&self, name: &str, accepts: impl Fn(&Sense) -> bool) -> bool {
        self.words
            .get(name)
            .is_some_and(|words| words.iter().any(|w| accepts(&w.sense)))
    }

    pub(crate) fn role_in(&self, name: &str, accepts: impl Fn(Production) -> bool) -> bool {
        self.has_sense(name, |s| matches!(s, Sense::Role(role,_) if accepts(*role)))
    }

    /// In some languages a question about a number with the word for a day or
    /// an hour also asks for the date or the time. Then a phrase for the
    /// present day or moment ends with the same words.
    pub(crate) fn asks_when(&self, question: &str, unit: &str) -> bool {
        let joined = format!("{question}{unit}");
        let spaced = format!("{question} {unit}");
        self.words.iter().any(|(phrase, words)| {
            (phrase.ends_with(&joined)
                || phrase
                    .strip_suffix(&spaced)
                    .is_some_and(|rest| rest.is_empty() || rest.ends_with(' ')))
                && words.iter().any(|w| {
                    matches!(
                        w.sense,
                        Sense::Role(Production::CurrentMoment | Production::RelativeDay, None)
                    )
                })
        })
    }

    // Resolve a written divisor in the language of the catalog phrase.
    // As with separate words, the longest connector includes its particles.
    fn shared_rate(&self, spelling: &UnitSpelling) -> bool {
        let name = spelling.text.as_str();
        let factors = &spelling.reading.factors;
        if !name.contains(' ') || !factors.iter().any(|(_, n)| *n < 0) {
            return false;
        }
        let lang = self
            .active_languages
            .iter()
            .position(|code| Some(code) == spelling.language.as_ref());
        for (space, _) in name.match_indices(' ') {
            let Some(tail) = name.get(space.saturating_add(1)..) else {
                continue;
            };
            for (end, _) in tail.char_indices().rev().take_while(|&(i, _)| i > 0) {
                let (marker, _) = tail.split_at(end);
                let key = if let Some(word) = marker.strip_suffix(' ') {
                    folded_key(word)
                } else {
                    folded_key(&format!("{marker}_"))
                };
                let Some(words) = self.words.get(&key) else {
                    continue;
                };
                let mut roles =
                    words
                        .iter()
                        .filter(|w| w.lang == lang)
                        .filter_map(|w| match w.sense {
                            Sense::Role(role, _) => Some(role),
                            _ => None,
                        });
                if !roles.clone().any(|r| matches!(r, Production::JoinUnits)) {
                    continue;
                }
                // The connector already identifies the division. Its
                // object may have a dependent form or include a power.
                return roles.any(|r| matches!(r, Production::Target));
            }
        }
        false
    }

    fn joins_units(&self, key: &str) -> bool {
        self.role_in(key, |r| {
            matches!(r, Production::JoinUnits | Production::Target)
        })
    }

    // A longer expression for the current time or a place may span a
    // complete unit and the next connector, in either order. Keep the
    // connector when neighboring amounts already call for a quotient.
    fn crosses_join(
        &self,
        group: &[Token],
        following: Option<&Token>,
        key: &str,
        phrases: &[Phrase],
    ) -> bool {
        use Production::*;
        let previous = phrases.last();
        let has = |word: &str, test: fn(Production) -> bool| self.role_in(&folded_key(word), test);
        // When a notation phrase already contains a conversion word,
        // keep the connector explicit, including inside parentheses.
        let notation = |role| matches!(role, Production::RomanFormat | Production::RationalFormat);
        if has(key, notation)
            && key.match_indices(' ').any(|(index, _)| {
                key.split_at_checked(index).is_some_and(|(head, tail)| {
                    has(head, |r| matches!(r, Production::Target))
                        && has(tail.trim_start(), notation)
                })
            })
        {
            return true;
        }
        // An article may also mean division. Keep that reading between
        // an amount and a fraction even when both words name the fraction.
        if previous.is_some_and(|p| p.token.value().is_some())
            && let Some((article, part)) = key.rsplit_once(' ')
        {
            // A fractional suffix extends the preceding amount even
            // when the suffix and unit also have a collective name.
            if self.role_in(article, |r| matches!(r, PartSuffix))
                && self.entries(part).next().is_some()
                && self
                    .entries(key)
                    .any(|(_, unit)| !unit.reading.count.is_integer())
            {
                return true;
            }
            let fraction = |name: &str| {
                self.has_sense(
                    name,
                    |s| matches!(s,Sense::Number(num) if num.kind==NumberWordKind::Fraction),
                )
            };
            if self.role_in(article, |r| matches!(r, UnitQuestion))
                && fraction(key)
                && fraction(part)
            {
                return true;
            }
        }
        let [first, next] = group else { return false };
        if previous.is_none() || self.joins_units(key) {
            return false;
        }
        let numbered = following.is_some_and(|t| t.value().is_some());
        if next.space
            && previous.is_some_and(|p| !p.zones.is_empty())
            && has(&first.text, |p| matches!(p, ZoneLast))
        {
            // A complete zone suffix belongs to the place. Otherwise
            // the second word can introduce a destination or endpoint.
            if self.role_in(key, |p| matches!(p, ZoneLast)) {
                return false;
            }
            if !numbered && has(&next.text, |p| matches!(p, Target))
                || self.role_in(key, |p| matches!(p, RangeMiddle))
                    && has(&next.text, |p| matches!(p, RangeMiddle))
            {
                return true;
            }
        }
        if numbered {
            return false;
        }
        if !next.space {
            // A written power may follow a unit which also connects
            // two amounts. Keep the separate readings of that symbol.
            return next.value().is_some()
                && self.joins_units(&folded_key(&first.text))
                && self.entries(&folded_key(&first.text)).next().is_some()
                && self
                    .entries(key)
                    .any(|(_, u)| u.reading.factors.iter().any(|(_, n)| *n > 1));
        }
        // Keep a range ending outside the target span when the unit is
        // identical with and without it.
        if previous.is_some_and(|p| has(&p.token.text, |r| matches!(r, Production::UnitQuestion)))
            && has(&next.text, |r| matches!(r, Production::RangeEndSuffix))
            // Only at the end of the input can the complete spelling
            // of the unit already include the closing word.
            && (following.is_some()
                || !matches!(phrases,[..,deadline,_] if has(&deadline.token.text, |r|matches!(r,Production::RangeEndSuffix)))
                    && !phrases.iter().any(|p| p.token.text == "-" || has(&p.token.text,|r|matches!(r,Production::RangeMiddle))))
            && self.entries(key).any(|(_, unit)| {
                self.entries(&folded_key(&first.text))
                    .any(|(_, short)| short.reading == unit.reading)
            })
        {
            return true;
        }
        let role = self.role_in(key, |r| {
            matches!(
                r,
                CurrentMoment | ClockPrefix | ZoneFirst | RelativeDay | LeadingRate
            )
        });
        if !role
            && !self
                .entries(key)
                .any(|(_, u)| u.reading.factors.iter().all(|(_, p)| *p < 0))
        {
            return false;
        }
        let left = folded_key(&first.text);
        let right = folded_key(&next.text);
        if self.joins_units(&left)
            && self.entries(&right).next().is_some()
            && previous.is_some_and(|p| self.entries(&folded_key(&p.token.text)).next().is_some())
        {
            return true;
        }
        self.entries(&left).next().is_some()
            && self.joins_units(&right)
            && following.is_some_and(|after| {
                let key = folded_key(&after.text);
                self.entries(&key).next().is_some() || self.joins_units(&key)
            })
    }
    fn known_languages(&self, text: &str, after_number: bool) -> BTreeSet<String> {
        let folded = folded_key(text);
        let mut codes: BTreeSet<_> = self
            .entries(&folded)
            .filter_map(|(_, s)| s.language.clone())
            .collect();
        for word in self.words.get(&folded).into_iter().flatten() {
            if word.exact.as_deref().is_some_and(|s| s != text)
                || matches!(&word.sense, Sense::Scale(scale) if !after_number || scale.text.to_lowercase() != text.to_lowercase())
            {
                continue;
            }
            if let Some(lang) = word.lang.and_then(|i| self.active_languages.get(i)) {
                codes.insert(lang.clone());
            }
        }
        codes
    }

    // Ranking uses the words alone. History records the languages that
    // recognize the entire spelling, including a separator or exponent.
    // A place with no lexical meaning can still contain familiar words.
    fn evidence(
        &self,
        group: &[Token],
        after_number: bool,
        codes: &mut BTreeSet<String>,
    ) -> Option<BTreeSet<String>> {
        if group.len() <= 1 || codes.len() == self.active_languages.len() {
            return None;
        }
        let mut after = after_number;
        let mut components = Vec::with_capacity(group.len());
        let mut words = None;
        let mut local = BTreeSet::new();
        for token in group {
            let known = self.known_languages(&token.text, after);
            if codes.is_empty() && known.len() < self.active_languages.len() {
                local.extend(known.iter().cloned());
                // A word inside a world name may also be a local place
                // name, even when the whole spelling is universal.
                if self.active_languages.len() > 1 && token.kind == TokenKind::Word {
                    local.extend(self.data.zones.languages_of(&token.text));
                }
            }
            let intersect = |all: &mut Option<BTreeSet<String>>| match all {
                Some(common) => common.retain(|l| known.contains(l)),
                None => *all = Some(known.clone()),
            };
            if token.kind == TokenKind::Word {
                intersect(&mut words);
            }
            components.push(known);
            after = token.value().is_some();
        }
        // A name may include a shorter name and punctuation. Evidence
        // for the whole spelling must cover every token in it.
        for width in 2..group.len() {
            for (i, part) in group.windows(width).enumerate() {
                let languages = self.known_languages(&key(part), false);
                if codes.is_empty() && languages.len() < self.active_languages.len() {
                    local.extend(languages.iter().cloned());
                }
                for component in components.iter_mut().skip(i).take(width) {
                    component.extend(languages.iter().cloned());
                }
            }
        }
        let mut recorded = codes.clone();
        if let Some((first, rest)) = components.split_first() {
            recorded.extend(
                first
                    .iter()
                    .filter(|lang| rest.iter().all(|set| set.contains(*lang)))
                    .cloned(),
            );
        }
        recorded.extend(local);
        codes.extend(words.into_iter().flatten());
        Some(recorded)
    }

    // The second number in a compact mixed quantity already names the
    // smaller part. A borrowed alias for it has less weight than a
    // conversion word in another language.
    fn implied_part(&self, terms: &[Term], name: &str) -> bool {
        terms.last().is_some_and(|amount| !amount.token.space)
            && self.part_spelling(terms, name, |entry| entry.fallback)
    }

    fn part_spelling(
        &self,
        terms: &[Term],
        name: &str,
        accept: impl Fn(&UnitSpelling) -> bool,
    ) -> bool {
        let [.., larger, _] = terms else {
            return false;
        };
        let key = folded_key(name);
        larger
            .options
            .iter()
            .filter_map(|o| self.data.spellings.get(o.unit?))
            .any(|entry| {
                let [(id, 1)] = entry.reading.factors.as_slice() else {
                    return false;
                };
                let Some(part) = self.data.units.get(id).and_then(|unit| unit.part.as_ref()) else {
                    return false;
                };
                self.entries(&key).any(|(_, other)| {
                    accept(other)
                        && matches!(other.reading.factors.as_slice(),[(id,1)] if id == part)
                })
            })
    }

    // A connector shared by languages may join amounts, list targets
    // or introduce a conversion.
    fn contested_connector(
        options: &mut [Alternative],
        phrase: &Phrase,
        prior: Option<&Term>,
        next: Option<&Phrase>,
    ) {
        let Some(target) = options
            .iter()
            .find(|o| o.has(|r| matches!(r, Production::Target)))
        else {
            // The shared rate reading has the same grammar in both
            // languages. A descending pair may take the extra conjunction
            // in one of them.
            let rate = |o: &Alternative| o.has(|r| matches!(r, Production::LeadingRate));
            if options.iter().any(|o| rate(o) && !o.multiple) {
                for option in options {
                    if option.multiple && option.has(|r| matches!(r, Production::TargetList)) {
                        // A descending sum keeps one dimension, while a
                        // quotient of like units has none. Prefer the join
                        // within the language that offers both.
                        option.cost = option.cost.saturating_sub(weights::SHARED_CONJUNCTION);
                    } else if option.multiple && rate(option) {
                        option.multiple = false;
                        option.cost = option.cost.saturating_add(weights::SHARED_RATE);
                    }
                }
            }
            return;
        };
        let conjunction = |a: &Alternative| a.has(|r| matches!(r, Production::TargetList));
        let repeated = |token: &Token| token.text == phrase.token.text;
        let list = !prior.is_some_and(|p| repeated(&p.token))
            && next.is_some_and(|p| !repeated(&p.token))
            && options.iter().any(conjunction);
        let prefer_list = list
            && options
                .iter()
                .any(|o| conjunction(o) && o.cost < target.cost)
            && next.is_none_or(|p| p.token.value().is_none());
        for option in options {
            if prefer_list && option.has(|r| matches!(r, Production::Target)) {
                option.cost = option.cost.saturating_add(weights::LANGUAGE_PREFERENCE);
            }
            option.list_member |= list && option.unit.is_some();
        }
    }

    // An attached denominator may consist of a grammatical particle
    // and a unit with several meanings. Keep the choice on the unit.
    fn divisor_parts(&self, token: &Token) -> Option<Span> {
        let name = &token.text;
        let (_, spelling) = self.entries(&folded_key(name)).next()?;
        let [(id, -1)] = spelling.reading.factors.as_slice() else {
            return None;
        };
        if spelling.written_after
            || name.encode_utf16().count() != token.span.end.saturating_sub(token.span.start)
        {
            return None;
        }
        let span = self.denominator_stem(name, id, token.span);
        (span != token.span).then_some(span)
    }
    fn split_divisor(&self, token: &mut Token, text: &str) -> Option<Phrase> {
        let span = self.divisor_parts(token)?;
        if span.end != token.span.end {
            return None;
        }
        let stem = span.text(text)?;
        let key = folded_key(stem);
        let mut entries = self.entries(&key).filter(|(_, s)| s.written_after);
        let (_, first) = entries.next()?;
        if !entries.any(|(_, s)| s.reading != first.reading) {
            return None;
        }
        let prefix = Span {
            start: token.span.start,
            end: span.start,
        };
        let marker = prefix.text(text)?;
        if !self.role_in(&folded_key(marker), |r| matches!(r, Production::JoinUnits)) {
            return None;
        }
        let mut first = token.clone();
        first.text = marker.to_owned();
        first.span = prefix;
        token.text = stem.to_owned();
        token.span = span;
        token.space = false;
        Some(Phrase {
            token: first,
            rate_factor: false,
            languages: self.known_languages(marker, false),
            recorded: None,
            zones: Vec::new(),
        })
    }
    // In a question the marked unit supplies a quantity. Keep its
    // grammatical form for parsing and its name for choices and history.
    fn question_unit(&self, token: &mut Token, options: &mut [Alternative]) {
        let Some(span) = self.divisor_parts(token) else {
            return;
        };
        let divisor = |a: &Alternative| matches!(&a.reading, Some(Reading::Unit(u)) if matches!(u.factors.as_slice(), [(_, -1)]));
        if span.start != token.span.start || !options.iter().all(divisor) {
            return;
        }
        token.span = span;
        for option in options {
            if let Some(Reading::Unit(unit)) = &mut option.reading
                && let [(.., power)] = unit.factors.as_mut_slice()
            {
                *power = 1;
            }
        }
    }
    pub(crate) fn prepare(
        &self,
        q: &Query,
        tokens: &[Token],
        short: bool,
    ) -> Result<Sentence, ParseError> {
        let (phrases, compound) = self.phrases(q, tokens, short)?;
        let mut terms = self.terms(q, tokens, &phrases, short)?;
        Self::paired_endings(&mut terms);
        disambiguate_connectors(&mut terms);
        self.independent_words(q, tokens, &mut terms)?;
        Ok(Sentence {
            terms,
            compound,
            language_count: self.active_languages.len(),
        })
    }

    // An undotted qualifier may also be a grammatical word.
    // Keep both spans in the same lexical choice when every part can
    // stand independently. Each occurrence uses its own search slot.
    fn independent_words(
        &self,
        q: &Query,
        tokens: &[Token],
        terms: &mut Vec<Term>,
    ) -> Result<(), ParseError> {
        let mut added = false;
        for index in (0..terms.len()).rev() {
            let Some(term) = terms.get_mut(index) else {
                continue;
            };
            let Some((first, _)) = term.token.text.split_once(' ') else {
                continue;
            };
            let span = term.token.span;
            if !term.options.iter().all(|a| {
                a.unit
                    .and_then(|i| self.data.spellings.get(i))
                    .is_some_and(|s| s.abbreviated && s.qualified)
            }) || !self.role_in(&folded_key(first), |_| true)
            {
                continue;
            }
            let start = tokens.partition_point(|t| t.span.start < span.start);
            let end = tokens.partition_point(|t| t.span.end <= span.end);
            let Some(group) = tokens.get(start..end) else {
                continue;
            };
            let Some((head, rest)) = group.split_first() else {
                continue;
            };
            // Only the boundary after the qualifier is disputed. The
            // remainder may itself name a unit in several words.
            let (mut phrases, _) = self.phrases(q, std::slice::from_ref(head), false)?;
            phrases.extend(self.phrases(q, rest, false)?.0);
            let Ok(mut parts) = self.terms(q, group, &phrases, false) else {
                q.check_cancelled()?;
                continue;
            };
            let Some(first) = parts.first_mut() else {
                continue;
            };
            first.options.retain(|a| a.unit.is_none());
            if first.options.is_empty() {
                continue;
            }
            for option in &mut first.options {
                option
                    .reading
                    .get_or_insert_with(|| Reading::Word(folded_key(&term.token.text)));
            }
            first.first_word = Some(Box::new(std::mem::replace(
                &mut first.token,
                term.token.clone(),
            )));
            first.options.append(&mut term.options);
            terms.splice(index..=index, parts);
            added = true;
        }
        if added && terms.iter().map(|t| t.options.len()).sum::<usize>() > MAX_OPTIONS {
            return Err(ParseError {
                span: Span {
                    start: 0,
                    end: q.text.encode_utf16().count(),
                },
                reason: Reason::TooComplex,
            });
        }
        Ok(())
    }

    // Test a recognized multiword spelling before combining its tokens.
    // Keep separate roles when a boundary is required by the surrounding expression.
    fn separates_words(
        &self,
        phrases: &[Phrase],
        group: &[Token],
        next: Option<&Token>,
        name: &str,
        numbered: bool,
    ) -> bool {
        use Production::*;
        let [first, second, ..] = group else {
            return false;
        };
        let start = folded_key(&first.text);
        let rest = || folded_key(&key(group.get(1..).unwrap_or_default()));
        if phrases.is_empty()
            && first.text == "-"
            && self.has_sense(&folded_key(&second.text), |s| {
                matches!(s, Sense::Constant(_))
            })
        {
            return true;
        }
        // A longer connector can consume the first word of a target.
        if !phrases.is_empty()
            && group.len() == 2
            && let Some(next) = next
            && self.role_in(&start, |r| matches!(r, Target))
            && self
                .entries(&folded_key(&key(&[second.clone(), next.clone()])))
                .next()
                .is_some()
        {
            return true;
        }
        // Keep the question separate from its unit unless a particle
        // following a clock already introduces the complete target.
        if self.role_in(&start, |r| matches!(r, UnitQuestion))
            && self.entries(&folded_key(&second.text)).next().is_some()
            && (self.role_in(name, |r| {
                matches!(r, RangeStart)
                    || !phrases.is_empty()
                        && matches!(r, TargetForm)
                        && next.is_none_or(|t| t.value().is_none())
                        && !matches!(phrases,[.., colon, minute, particle]
                        if colon.token.text==":" && minute.token.value().is_some()
                        && !particle.token.space && particle.token.kind == TokenKind::Word)
            }) || phrases.last().is_some_and(|p| {
                self.role_in(&folded_key(&p.token.text), |r| matches!(r, RangeEndSuffix))
            }))
        {
            return true;
        }
        // After a bare number the mark of the hour belongs to the number.
        let marks_hour = || {
            phrases.last().is_some_and(|p| p.token.value().is_some())
                && !matches!(phrases, [.., colon, _] if colon.token.text == ":")
                && self.role_in(&start, |r| matches!(r, ClockSuffix))
                && self.role_in(&rest(), |r| matches!(r, Target))
        };
        if self.role_in(name, |r| matches!(r, ZoneFirst)) && marks_hour() {
            return true;
        }
        if self.role_in(name, |r| matches!(r, ZoneFirst))
            && !self.role_in(name, |r| matches!(r, LeadingRate))
            && (phrases.is_empty()
                && self.role_in(&start, |r| matches!(r, CurrentMoment))
                && self.role_in(&rest(), |r| matches!(r, Target))
                || next.is_some_and(|t| {
                    !self.data.zones.is_beginning(&t.text)
                        && self
                            .data
                            .zones
                            .meanings_of(&t.text, &self.active_languages)
                            .is_empty()
                }))
        {
            return true;
        }
        if self.has_sense(name, |s| matches!(s, Sense::Operator(Operator::Subtract)))
            && self.role_in(&start, |r| matches!(r, ScalePart))
            && self.role_in(&rest(), |r| matches!(r, DecreasePrefix))
        {
            return true;
        }
        // A written or spelled number can supply the count of a denomination.
        if numbered
            || phrases.last().is_some_and(|p| {
                p.token.value().is_some()
                    || !first.space
                        && self.has_sense(&folded_key(&p.token.text), |s| {
                            matches!(s, Sense::Number(_))
                        })
            })
            || !self.entries(name).any(|(_, s)| !s.reading.count.is_one())
        {
            return false;
        }
        if group.last().is_some_and(|t| self.entries(&folded_key(&t.text)).next().is_some())
            && (1..group.len()).any(|width| group.get(..width).is_some_and(|head|
                self.has_sense(&folded_key(&key(head)),|s|matches!(s,Sense::Number(number) if number.kind==NumberWordKind::Fraction)))) {
            return true;
        }
        second.space
            && !next.is_some_and(|t| {
                self.role_in(&folded_key(&t.text), |r| matches!(r, RelativeSuffix(_)))
            })
            && self.has_sense(&start, |s| {
                matches!(s, Sense::Number(_) | Sense::Role(ImpliedOne, _))
            })
            && self.entries(&rest()).next().is_some()
    }

    // An expression ending in a written power may already be complete.
    // Try the connector as a boundary before using the whole unit name.
    fn separates_target(
        &self,
        phrases: &[Phrase],
        group: &[Token],
        next: Option<&Token>,
        name: &str,
    ) -> bool {
        let [first, tail @ ..] = group else {
            return false;
        };
        // The arrow already is the connector, and only a target follows it.
        if phrases.last().is_some_and(|p| p.token.text == "→") {
            return false;
        }
        if tail.first().is_some_and(|t| t.space)
            && phrases
                .last()
                .is_some_and(|p| p.token.value().is_none() || phrases.len() > 1)
            && self
                .words
                .get(&folded_key(&first.text))
                .is_some_and(|words| {
                    words.iter().any(|word| {
                        matches!(word.sense, Sense::Role(Production::Target, _))
                            && (word.lang == Some(0)
                                || matches!(phrases, [.., previous, power]
                        if !power.token.space && power.token.value().is_some()
                        && self.entries(&folded_key(&previous.token.text)).next().is_some())
                                || !phrases.last().is_some_and(|p| p.token.value().is_some())
                                || !self.entries(name).any(|(_, u)| {
                                    !u.fallback
                                        && u.language.as_ref() == self.active_languages.first()
                                }))
                    })
                })
            && self.entries(&folded_key(&key(tail))).next().is_some()
        {
            return true;
        }
        let target =
            |t: &Token| self.role_in(&folded_key(&t.text), |r| matches!(r, Production::Target));
        // Splitting off the connector must leave a readable unit before it.
        group.last().is_some_and(target)
            && self.entries(&folded_key(&first.text)).next().is_some()
            && next.is_some_and(|t| {
                let key = folded_key(&t.text);
                (self.entries(&key).next().is_some() || self.beginnings.contains(&key))
                    && !target(t)
            })
    }

    // A retry keeps a multiword target intact, but separates the
    // ambiguous name in the amount from its surrounding tokens.
    fn short_limit(&self, rest: &[Token], numbered: bool, previous: Option<&Phrase>) -> usize {
        let [first, second, ..] = rest else {
            return rest.len();
        };
        if let Some(p) = previous {
            let prior = folded_key(&p.token.text);
            if self.role_in(&prior, |r| matches!(r, Production::Target)) {
                return self.phrase_limit(rest, numbered);
            }
            if p.token.text == "/" || self.entries(&prior).next().is_some() {
                let limit = self.phrase_limit(rest, numbered);
                if (2..=limit).any(|width| {
                    rest.get(..width).is_some_and(|tokens| {
                        let name = folded_key(&key(tokens));
                        !self.words.contains_key(&name)
                            && self.entries(&name).any(|(_, s)| {
                                s.written_after && s.reading.factors.iter().all(|(_, p)| *p > 0)
                            })
                    })
                }) {
                    return limit;
                }
            }
        }
        if !second.space {
            return if matches!(second.text.as_str(), "'" | "’" | "-")
                || first.text == "-" && !first.space && second.kind == TokenKind::Word
            {
                2
            } else {
                1
            };
        }
        let pair = folded_key(&key(rest.get(..2).unwrap_or_default()));
        let joined_unit = previous
            .is_some_and(|p| p.token.value().is_some() || p.token.text == "/")
            && (self.joins_units(&folded_key(&first.text))
                || self.joins_units(&folded_key(&second.text)))
            && self.entries(&pair).next().is_some();
        // A discount may end in a word that also introduces a rate.
        if joined_unit
            || self.has_sense(&pair, |s| {
                matches!(
                    s,
                    Sense::Role(Production::DecreaseSuffix | Production::OptionalDecrease, _)
                        | Sense::Function(_)
                        | Sense::Operator(_)
                )
            })
        {
            2
        } else {
            1
        }
    }

    // History can recognize a written power or a calendar length as a
    // localized spelling even when the parser reads each part separately.
    fn joined_languages(
        &self,
        previous: Option<&Phrase>,
        token: &Token,
        unknown: bool,
    ) -> Option<BTreeSet<String>> {
        let left = &previous?.token;
        if unknown
            && !token.space
            && left.text == "-"
            && self.has_sense(&folded_key(&token.text), |s| {
                matches!(s, Sense::Constant(_))
            })
        {
            return Some(self.known_languages(&format!("-{}", token.text), false));
        }
        if self.active_languages.len() < 2 {
            return None;
        }
        let power =
            !token.space && token.value().is_some() && self.joins_units(&folded_key(&left.text));
        if !power && !(token.space && token.kind == TokenKind::Word && left.value().is_some()) {
            return None;
        }
        let separator = if power { "" } else { " " };
        let name = folded_key(&format!("{}{separator}{}", left.text, token.text));
        let names: BTreeSet<_> = self
            .entries(&name)
            .filter(|(_, spelling)| {
                if power {
                    spelling.reading.factors.iter().any(|(_, n)| *n > 1)
                } else {
                    spelling.name
                }
            })
            .filter_map(|(_, s)| s.language.clone())
            .collect();
        (!names.is_empty()).then_some(names)
    }

    // Split only a rate whose factors have the same preferred readings in
    // isolation, and its other meanings among their readings. Otherwise the
    // language of the full spelling can decide between competing meanings.
    fn same_rate(&self, q: &Query, name: &str, numerator: &Token, denominator: &Token) -> bool {
        let rates = self.spellings(name, q);
        let above = self.spellings(&numerator.text, q);
        let below = self.spellings(&denominator.text, q);
        let single = |unit: &UnitSpelling, id: &str| matches!(unit.reading.factors.as_slice(), [(unit, 1)] if unit == id);
        !rates.is_empty()
            && rates.iter().enumerate().all(|(i, rate)| {
                let limit = if i == 0 { 1 } else { usize::MAX };
                rate.reading.factors.len() == 2
                    && [(&above, true), (&below, false)]
                        .iter()
                        .all(|(units, above)| {
                            units.iter().take(limit).any(|unit| {
                                rate.reading
                                    .factors
                                    .iter()
                                    .any(|(id, power)| single(unit, id) && (*power > 0) == *above)
                            })
                        })
            })
    }

    fn phrases(
        &self,
        q: &Query,
        tokens: &[Token],
        short: bool,
    ) -> Result<(Vec<Phrase>, bool), ParseError> {
        let mut phrases = Vec::new();
        let mut compound = false;
        let languages = &self.active_languages;
        let mut rate_end = 0;
        let mut rest = tokens;
        while let Some(first) = rest.first() {
            q.check_cancelled()?;
            let mut token = first.clone();
            let mut ratio = None;
            let mut length = 1;
            let mut zones = Vec::new();
            // A fraction followed by a unit measures that unit. Even a
            // grouped denominator after a scalar keeps its own magnitude.
            let numbered = first.value().is_some() && {
                let mut before = phrases.iter().rev().map(|p: &Phrase| &p.token);
                let join = before.next().and_then(|t| {
                    if t.text == "(" {
                        before.next()
                    } else {
                        Some(t)
                    }
                });
                join.is_some_and(|t| {
                    if t.text == "/" {
                        // A power belongs to the preceding unit.
                        let scalar = before.next().is_some_and(|n| n.value().is_some())
                            && !before.next().is_some_and(|p| p.text == "^");
                        !t.space && !first.space && !scalar
                    } else {
                        self.role_in(&folded_key(&t.text), |r| matches!(r, Production::JoinUnits))
                    }
                })
            };
            let calendar = first.value().is_some()
                && rest
                    .get(1)
                    .is_some_and(|t| t.kind == TokenKind::Word || t.text == "-");
            if numbered || calendar || matches!(first.kind, TokenKind::Word | TokenKind::Sign) {
                let limit = if short {
                    self.short_limit(rest, numbered, phrases.last())
                } else {
                    self.phrase_limit(rest, numbered)
                };
                for n in (1..=limit).rev() {
                    let Some(group) = rest.get(..n) else { continue };
                    let text = key(group);
                    let folded = folded_key(&text);
                    if calendar
                        && !numbered
                        && !(rest.get(n).is_some_and(|next| next.value().is_some())
                            && !phrases.last().is_some_and(|previous| {
                                self.has_sense(&folded_key(&previous.token.text), |s| {
                                    matches!(s, Sense::Month(_))
                                })
                            })
                            && self.entries(&folded).any(|(_, entry)| {
                                entry.written_before
                                    && entry.reading.factors.iter().all(|(_, power)| *power < 0)
                            }))
                        && !self.has_sense(&folded, |s| {
                            matches!(
                                s,
                                Sense::Month(_)
                                    | Sense::Role(
                                        Production::ClockHour(_)
                                            | Production::HalfClock
                                            | Production::RadixLiteral,
                                        _
                                    )
                            )
                        })
                    {
                        continue;
                    }
                    let after_number = phrases
                        .last()
                        .is_some_and(|p: &Phrase| p.token.value().is_some());
                    let known = self.known(&folded)
                        && !(n > 1 && after_number && self.derived_before(&folded));
                    let possible_zone =
                        (first.kind == TokenKind::Word || first.text == "'" || first.text == "’")
                            && text.len() > 1;
                    let found = if possible_zone {
                        self.data.zones.meanings_of(&text, languages)
                    } else {
                        vec![]
                    };
                    if known || !found.is_empty() {
                        // A localized rate can have independently ambiguous
                        // factors. Search those together with the other units.
                        if languages.len() > 1
                            && let [numerator, join, denominator, tail @ ..] = group
                            && join.text == "/"
                            && (tail.is_empty() || matches!(tail, [power,_] if power.text=="^"))
                            && self.same_rate(q, &text, numerator, denominator)
                        {
                            rate_end = denominator.span.end;
                            ratio.get_or_insert_with(|| self.known_languages(&text, false));
                            continue;
                        }
                        if n > 1 {
                            let next = rest.get(n);
                            // Prefer two complete phrases to a longer first
                            // phrase that would strand its neighbour.
                            let boundary = n.saturating_sub(1);
                            let tail = rest.get(boundary..).unwrap_or_default();
                            if next.is_some_and(|t| {
                                t.kind == TokenKind::Word && !self.known(&folded_key(&t.text))
                            }) && group
                                .get(..boundary)
                                .is_some_and(|p| self.known(&folded_key(&key(p))))
                                && (2..=self.phrase_limit(tail, false))
                                    .filter_map(|i| tail.get(..i))
                                    .any(|p| self.known(&folded_key(&key(p))))
                            {
                                continue;
                            }
                            if self.crosses_join(group, next, &folded, &phrases)
                                || self.separates_words(&phrases, group, next, &folded, numbered)
                            {
                                continue;
                            }
                            if found.is_empty() && !self.words.contains_key(&folded) {
                                if !short && self.separates_target(&phrases, group, next, &folded) {
                                    compound = true;
                                    continue;
                                }
                                if !self.entries(&folded).any(|(_, spelling)| {
                                    (!spelling.case_sensitive || phrase_key(&spelling.text) == text)
                                        && (spelling.written_after
                                            || spelling
                                                .reading
                                                .factors
                                                .iter()
                                                .all(|(_, power)| *power < 0)
                                            || next.is_some_and(|t| t.value().is_some()))
                                }) {
                                    continue;
                                }
                            }
                        }
                        if numbered || calendar {
                            token.kind = TokenKind::Word;
                        }
                        token.text = text;
                        if let Some(last) = group.last() {
                            token.span = token.span.union(last.span)
                        }
                        zones = found;
                        length = n;
                        break;
                    }
                }
            }
            let after = phrases
                .last()
                .is_some_and(|p: &Phrase| p.token.value().is_some());
            let mut codes = self.known_languages(&token.text, after);
            if codes.is_empty() && !zones.is_empty() {
                codes.extend(self.data.zones.languages_of(&token.text))
            }
            let compound_languages =
                self.evidence(rest.get(..length).unwrap_or_default(), after, &mut codes);
            let recorded = self
                .joined_languages(phrases.last(), &token, codes.is_empty())
                .or(compound_languages)
                .or(ratio);
            if token.kind == TokenKind::Word
                && !token.space
                && !phrases.is_empty()
                && zones.is_empty()
                && let Some(prefix) = self.split_divisor(&mut token, &q.text)
            {
                phrases.push(prefix);
            }
            phrases.push(Phrase {
                rate_factor: token.span.start < rate_end,
                token,
                zones,
                languages: codes,
                recorded,
            });
            rest = rest.get(length..).unwrap_or_default();
        }
        // If a word has no lexical meaning it may be part of a place.
        // Include local place names in the evidence for overlapping words.
        if phrases
            .iter()
            .any(|p| p.token.kind == TokenKind::Word && p.languages.is_empty())
        {
            for phrase in &mut phrases {
                if !phrase.zones.is_empty()
                    && !phrase.languages.is_empty()
                    && phrase.languages.len() < languages.len()
                {
                    let names = self.data.zones.languages_of(&phrase.token.text);
                    phrase
                        .recorded
                        .get_or_insert_with(|| phrase.languages.clone())
                        .extend(names);
                }
            }
        }
        Ok((phrases, compound))
    }

    fn terms(
        &self,
        q: &Query,
        tokens: &[Token],
        phrases: &[Phrase],
        short: bool,
    ) -> Result<Vec<Term>, ParseError> {
        let whole = Span {
            start: 0,
            end: q.text.encode_utf16().count(),
        };
        let too_large = ParseError {
            span: whole,
            reason: Reason::TooComplex,
        };
        let mut terms = Vec::new();
        let base = self.language_weights(q);
        let mut size = 0usize;
        let mut adjacent_units = 0usize;
        for (i, phrase) in phrases.iter().enumerate() {
            q.check_cancelled()?;
            let mut weights = base.clone();
            self.context_weights(phrase, phrases, &mut weights);
            let before = terms
                .last()
                .is_some_and(|t: &Term| t.token.value().is_some());
            let next = phrases.get(i.saturating_add(1));
            // A repeated connector already leaves both positions
            // available. Rank the first one by the language order.
            if before
                && !next.is_some_and(|p| p.token.text == phrase.token.text)
                && !self.implied_part(&terms, &phrase.token.text)
            {
                self.local_evidence(phrase, phrases, &mut weights);
            }
            let mut options = self.alternatives(phrase, q, &weights, before, i > 0);
            self.resolve_scale(&mut options, &terms, phrase, next, q, &weights);
            let following = phrases.get(i.saturating_add(2));
            self.function_names(
                phrase,
                terms.last(),
                phrases.get(i.saturating_add(1)..).unwrap_or_default(),
                &mut options,
            );
            Self::clock_markers(phrase, terms.last(), next, following, short, &mut options);
            self.word_context(&terms, phrase, next, following, &mut options);
            self.rank_connectors(&terms, phrase, next, &mut options);
            Self::article_readings(&mut options);
            options.sort_by_key(|o| o.cost);
            // Units with a common measure can only form a descending
            // sum in their preferred sizes. A change of case must not
            // make the second term smaller to finish the expression.
            if before && options.len() > 1 && !q.choices.iter().any(|c| c.span == phrase.token.span)
            {
                let mut sizes = BTreeMap::new();
                for alt in &mut options {
                    if let Some(spelling) = alt.unit.and_then(|i| self.data.spellings.get(i))
                        && let [(id, 1)] = spelling.reading.factors.as_slice()
                        && let Some(unit) = self.data.units.get(id)
                    {
                        alt.adjacent_rank = Some(
                            *sizes
                                .entry((&unit.dimension, &unit.standard))
                                .or_insert(unit.size_rank),
                        );
                    }
                }
            }
            if options.is_empty() && phrase.token.kind == TokenKind::Word {
                let remainder = key(tokens
                    .iter()
                    .position(|t| t.span.start == phrase.token.span.start)
                    .and_then(|i| tokens.get(i..))
                    .unwrap_or_default());
                let incomplete = self.beginnings.contains(&folded_key(&remainder))
                    || self.data.zones.is_beginning(&remainder);
                let span = if incomplete {
                    phrase.token.span.union(
                        phrases
                            .last()
                            .map_or(phrase.token.span, |last| last.token.span),
                    )
                } else {
                    phrase.token.span
                };
                return Err(ParseError {
                    reason: if incomplete {
                        Reason::Incomplete
                    } else {
                        Reason::UnknownWord
                    },
                    span,
                });
            }
            if options.is_empty() {
                options.push(Alternative::default())
            }
            size = size.saturating_add(options.len());
            // A long run of names with no amounts or operators in
            // between leaves too many possible boundaries for targets.
            adjacent_units = if options.iter().any(|a| a.unit.is_some()) {
                adjacent_units.saturating_add(1)
            } else {
                0
            };
            if size > MAX_OPTIONS || adjacent_units > 128 {
                return Err(too_large);
            }
            // An optional ending after a complete interval adds no
            // language evidence. A lone endpoint still needs its suffix.
            let optional_end = options
                .iter()
                .any(|a| a.has(|r| matches!(r, Production::Ignore)))
                && options
                    .iter()
                    .any(|a| a.has(|r| matches!(r, Production::RangeEndSuffix)))
                && terms.iter().any(|t| {
                    t.options
                        .iter()
                        .any(|a| a.has(|r| matches!(r, Production::RangeMiddle)))
                })
                // A bare opening hour is identified by the pair of
                // markers. A clock already gives a complete endpoint.
                && !matches!(terms.as_slice(), [hour, marker, ..]
                    if hour.token.value().is_some()
                        && marker.options.iter().any(|a| a.has(|r| matches!(r, Production::RangeStartSuffix))));
            let mut token = phrase.token.clone();
            if options.len() > 1
                && next.is_some_and(|p| {
                    self.role_in(&folded_key(&p.token.text), |r| {
                        matches!(r, Production::UnitQuestion)
                    })
                })
            {
                self.question_unit(&mut token, &mut options);
            }
            terms.push(Term {
                first_word: None,
                rate_factor: phrase.rate_factor,
                token,
                options,
                languages: if optional_end {
                    BTreeSet::new()
                } else {
                    phrase
                        .recorded
                        .as_ref()
                        .unwrap_or(&phrase.languages)
                        .clone()
                },
            });
        }
        Ok(terms)
    }

    fn word_context(
        &self,
        terms: &[Term],
        phrase: &Phrase,
        next: Option<&Phrase>,
        following: Option<&Phrase>,
        options: &mut Vec<Alternative>,
    ) {
        let before = terms.last().is_some_and(|t| t.token.value().is_some());
        // Before an explicit output format, a separate conversion
        // word does not multiply the input by a constant.
        if before
            && phrase.token.space
            && options
                .iter()
                .any(|o| o.has(|r| matches!(r, Production::Target)))
            && next.is_some_and(|p| {
                self.role_in(&folded_key(&p.token.text), |r| {
                    matches!(r, Production::RomanFormat)
                })
            })
        {
            options.retain(|a| !a.uses.iter().any(|s| matches!(s, Sense::Constant(_))));
        }
        if options.len() > 1
            && next.is_none_or(|p| {
                p.token.kind == TokenKind::Sign && !matches!(p.token.text.as_str(), "(" | "-" | "+")
                    || p.token.kind == TokenKind::Word
                        && self.joins_units(&folded_key(&p.token.text))
            })
        {
            // A spelling offered on both sides has only one usable
            // reading if the next token cannot start its amount.
            let afters: Vec<_> = options
                .iter()
                .filter_map(|a| self.data.spellings.get(a.unit?))
                .filter(|u| u.written_after)
                .map(|u| &u.reading)
                .collect();
            options.retain(|a| {
                a.unit
                    .and_then(|i| self.data.spellings.get(i))
                    .is_none_or(|u| u.written_after || !afters.contains(&&u.reading))
            });
        }
        // Dropping a question before a bare unit would change an
        // incompatible conversion into an unrelated quotient.
        let asks_unit = next
            .is_some_and(|p| self.entries(&folded_key(&p.token.text)).next().is_some())
            && following.is_none_or(|p| p.token.value().is_none());
        if asks_unit
            && options.iter().any(|o| {
                o.has(|p| matches!(p, Production::UnitQuestion))
                    && o.has(|p| matches!(p, Production::Target))
            })
        {
            if terms.is_empty() || terms.last().is_some_and(|t| t.token.text == "(") {
                options.retain(|o| !o.has(|p| matches!(p, Production::Ignore)));
            } else {
                for o in options.iter_mut() {
                    if o.has(|p| matches!(p, Production::Ignore)) {
                        o.requires_conversion = true;
                    }
                }
            }
        }
        // A written sign separates a sum. Prefer a compatible unit
        // over reading the preceding word as a second sign.
        let can_be_unit = options.iter().any(|a| a.unit.is_some());
        let before_sign =
            can_be_unit && next.is_some_and(|p| matches!(p.token.text.as_str(), "+" | "-"));
        if can_be_unit
            && terms.last().is_some_and(|t| {
                t.token.text == "/"
                    || before_sign
                        && t.options
                            .iter()
                            .any(|a| a.has(|p| matches!(p, Production::JoinUnits)))
            })
        {
            // A unit following a slash is a divisor. Treating it as
            // a sign would erase the unit and negate the next amount.
            options.retain(|a| {
                !a.uses
                    .iter()
                    .any(|s| matches!(s, Sense::Operator(Operator::Add | Operator::Subtract)))
            });
        }
        // An attached power cannot negate a quantity. A connector
        // reading is still available explicitly. Numeric scales
        // can take digits of their own.
        if options.len() > 1
            && next.is_some_and(|p| {
                phrase
                    .token
                    .takes_power(&p.token, following.map(|word| &word.token))
            })
            && options.iter().any(|a| a.unit.is_some())
        {
            options.retain(|a| {
                !a.uses
                    .iter()
                    .any(|s| matches!(s, Sense::Operator(Operator::Subtract)))
            });
            for option in options.iter_mut() {
                option.splits_power =
                    option.unit.is_none() && option.has(|r| matches!(r, Production::Target));
            }
        }
        Self::word_costs(phrase, next, before, before_sign, options);
    }

    // An article can also introduce an amount. Prefer a unit symbol after
    // the number to a place with the same code, even if a clock would fit.
    fn amount_after_article(&self, terms: &[Term], phrase: &Phrase, options: &mut [Alternative]) {
        let [.., article, number] = terms else {
            return;
        };
        let key = folded_key(&article.token.text);
        // Exclude words for the hour itself: they only introduce a clock.
        let hour = |unit: &UnitSpelling| matches!(unit.reading.factors.as_slice(), [(id, 1)] if *id == self.data.clock);
        if number.token.value().is_some()
            && self.role_in(&key, |r| matches!(r, Production::Ignore))
            && self.role_in(&key, |r| matches!(r, Production::ClockPrefix))
            && !self.entries(&key).any(|(_, unit)| hour(unit))
            && self
                .entries(&folded_key(&phrase.token.text))
                .any(|(_, unit)| unit.text == phrase.token.text)
        {
            for option in options.iter_mut().filter(|a| a.zone.is_some()) {
                option.cost = option.cost.saturating_add(weights::AMOUNT_AFTER_ARTICLE);
            }
        }
    }

    // Keep both grammatical uses of the same article. The complete
    // numeral determines whether it can take a unit through the article.
    fn article_readings(options: &mut Vec<Alternative>) {
        for i in 0..options.len() {
            if let Some(a) = options.get(i)
                && a.has(|p| matches!(p, Production::ImpliedOne))
                && a.has(|p| matches!(p, Production::JoinUnits))
            {
                options.push(Alternative {
                    rate_article: true,
                    ..a.clone()
                });
            }
        }
    }

    fn rank_connectors(
        &self,
        terms: &[Term],
        phrase: &Phrase,
        next: Option<&Phrase>,
        options: &mut Vec<Alternative>,
    ) {
        // Between unit names, prefer a written quotient over a
        // second amount with an inferred subunit.
        if terms
            .last()
            .is_some_and(|t| t.options.iter().any(|a| a.unit.is_some()))
            && next.is_some_and(|p| self.entries(&folded_key(&p.token.text)).next().is_some())
        {
            for option in options
                .iter_mut()
                .filter(|a| a.has(|p| matches!(p, Production::JoinUnits)))
            {
                option.cost = option.cost.saturating_sub(weights::WRITTEN_QUOTIENT);
            }
        }
        self.amount_after_article(terms, phrase, options);
        let before = terms.last().is_some_and(|t| t.token.value().is_some());
        if phrase.languages.len() > 1 {
            Self::contested_connector(options, phrase, terms.last(), next);
        }
        let Some(next) = next else { return };
        let converts = |o: &Alternative| o.has(|r| matches!(r, Production::Target));
        let weaker = |o: &Alternative| o.weaker_word && converts(o);
        if !before || !options.iter().any(converts) || !options.iter().any(|o| o.unit.is_some()) {
            return;
        }
        // The count of a smaller part needs its unit, so only the second of
        // two equal words converts it. Otherwise the whole query decides.
        let repeated = next.token.text == phrase.token.text;
        if repeated && self.part_spelling(terms, &phrase.token.text, |_| true) {
            options.retain(|o| !converts(o));
            return;
        }
        if !options.iter().any(weaker) {
            return;
        }
        // A numeric divisor of a constant, a scaled amount or the last count
        // of a mixed quantity can finish the value before the conversion word.
        let scaled = match terms {
            [.., number, operator, _] => match operator.token.text.as_str() {
                "/" => {
                    repeated
                        || number
                            .options
                            .iter()
                            .any(|a| a.uses.iter().any(|s| matches!(s, Sense::Constant(_))))
                }
                "*" => repeated,
                _ => false,
            },
            _ => false,
        };
        if scaled
            || self.implied_part(terms, &phrase.token.text)
                && self.entries(&folded_key(&next.token.text)).next().is_some()
        {
            for option in options.iter_mut().filter(|o| weaker(o)) {
                option.cost = option.cost.saturating_sub(weights::LANGUAGE_PREFERENCE);
            }
        } else if matches!(terms,[..,operator,_] if operator.token.text=="^") {
            for option in options {
                option.list_member |= option.unit.is_some();
            }
        }
    }

    fn paired_endings(terms: &mut Vec<Term>) {
        // With paired particles the first marks the end of the whole
        // expression, including any division before its final operand.
        if let [_, middle @ .., _, last] = terms.as_mut_slice()
            && last
                .options
                .iter()
                .any(|a| a.has(|r| matches!(r, Production::TargetEnd)))
            && let Some(after) = middle.iter_mut().rev().find(|t| {
                t.options
                    .iter()
                    .any(|a| a.has(|r| matches!(r, Production::SourceEnd)))
            })
        {
            after.options = vec![Alternative {
                uses: vec![Sense::Role(Production::Target, None)],
                ..Default::default()
            }];
            terms.pop();
        }
        // An explicit half-day mark after an hour establishes clock syntax
        // even where the chosen operator cannot accept a time of day.
        let mut hour = false;
        for term in terms.iter_mut() {
            if hour
                && term
                    .options
                    .iter()
                    .any(|a| a.has(|r| matches!(r, Production::Meridiem(_))))
            {
                term.options.retain(|a| a.unit.is_none());
            }
            hour = term.token.text.len() <= 2 && term.token.text.parse::<u8>().is_ok();
        }
        // A final question about the time left marks an endpoint. Treating
        // either of its words as optional could create a duration.
        let question = |a: &Alternative| a.has(|r| matches!(r, Production::UnitQuestion));
        let suffix = |a: &Alternative| a.has(|r| matches!(r, Production::RangeEndSuffix));
        if let Some(at) = terms.iter().rposition(|term| term.token.text == ":")
            && let Some([hour, _, minute, tail @ ..]) = terms.get_mut(at.saturating_sub(1)..)
            && let Some(index) = tail.iter().position(|term| term.options.iter().any(question))
            && let Some((middle, [ask, unit, end, ..])) = tail.split_at_mut_checked(index)
            && hour.token.value().is_some()
            && minute.token.value().is_some()
            // A first field beyond the clock can still introduce a
            // duration question, unless the endpoint is explicit.
            && (hour.token.value().is_some_and(|n| n < &unitcast_number::integer(24))
                || middle.iter().any(|t| {
                    t.options.iter().any(|a| a.has(|r| matches!(r, Production::UnitFirst)))
                        || !t.options.iter().any(|a| a.has(|r| matches!(r, Production::Ignore)))
                }))
            && middle.iter().all(|t| {
                t.options.iter().any(|a| {
                    a.has(|r| matches!(r, Production::UnitFirst | Production::RangeEndSuffix))
                })
            })
            && unit.options.iter().any(|o| o.unit.is_some())
            && end.options.iter().any(suffix)
        {
            ask.options.retain(question);
            end.options.retain(suffix);
        }
        // A pair of marked hours names a range. Dropping only the
        // closing particle could make the opening a multiplication.
        let start = |a: &Alternative| a.has(|p| matches!(p, Production::RangeStartSuffix));
        if let Some((end, earlier)) = terms.split_last_mut()
            && end.options.iter().any(suffix)
            && let Some(index) = earlier
                .iter()
                .rposition(|term| term.options.iter().any(start))
            && index
                .checked_sub(1)
                .and_then(|i| earlier.get(i))
                .is_some_and(|t| t.token.value().is_some())
            && let Some([marker, tail @ ..]) = earlier.get_mut(index..)
            && tail.iter().any(|t| t.token.value().is_some())
            && tail.iter().all(|t| {
                t.token.value().is_some()
                    || t.options.iter().any(|a| {
                        a.has(|p| matches!(p, Production::Meridiem(_) | Production::ClockSuffix))
                    })
            })
        {
            marker.options.retain(start);
            end.options.retain(suffix);
        }
    }

    fn function_names(
        &self,
        phrase: &Phrase,
        previous: Option<&Term>,
        rest: &[Phrase],
        options: &mut Vec<Alternative>,
    ) {
        let prefix = |sense: &Sense| matches!(sense, Sense::Function(f) if !f.after);
        if options.iter().any(|a| a.uses.iter().any(prefix)) {
            // Numbers, divisors and conversion markers introduce a unit.
            // Only an explicit call can override that reading.
            let target = previous.is_some_and(|term| {
                term.options
                    .iter()
                    .any(|a| a.has(|p| matches!(p, Production::Target)))
            });
            let signed = rest
                .first()
                .is_some_and(|p| matches!(p.token.text.as_str(), "+" | "-"));
            let adjustment = signed && rest.get(2).is_some_and(|p| p.token.text == "%");
            let unit_position = target
                || previous.is_some_and(|term| {
                    !matches!(term.token.kind, TokenKind::Word | TokenKind::Sign)
                        || term.token.text == "/"
                        || adjustment && term.token.text == "*"
                        || term.options.iter().any(|a| {
                            a.has(|p| matches!(p, Production::JoinUnits | Production::Divisor))
                                || a.uses.iter().any(|sense| match sense {
                                    Sense::Operator(Operator::Divide)
                                    | Sense::Number(_)
                                    | Sense::Numeral(_)
                                    | Sense::Constant(_)
                                    | Sense::Scale(_) => true,
                                    Sense::Operator(Operator::Multiply) => adjustment,
                                    _ => false,
                                })
                        })
                });
            // A symbol written before an amount keeps that meaning
            // unless parentheses explicitly mark a function call.
            let mut spellings = options
                .iter()
                .filter_map(|a| self.data.spellings.get(a.unit?))
                .filter(|unit| {
                    let name = phrase_key(&unit.text);
                    name == phrase.token.text
                        || !unit.case_sensitive
                            && name.to_lowercase() == phrase.token.text.to_lowercase()
                });
            let shared = spellings.clone().next().is_some();
            let prefix_unit = spellings.any(|s| s.written_before);
            if rest.first().is_some_and(|p| p.token.text == "(") {
                // A call must keep its name even if another language can omit it.
                options.retain(|a| a.unit.is_none() && !a.has(|p| matches!(p, Production::Ignore)));
            } else if shared && (unit_position || prefix_unit) || target && signed {
                options.retain_mut(|a| {
                    let used = a.uses.is_empty();
                    a.uses.retain(|s| !prefix(s));
                    used || !a.uses.is_empty()
                });
            } else if previous.is_some_and(|t| t.token.text == "%")
                && options.iter().any(|o| o.roles().next().is_some())
            {
                // A word immediately after a percentage can introduce
                // its base. A bare function is the secondary reading.
                for o in options.iter_mut().filter(|o| o.uses.iter().any(prefix)) {
                    o.cost = o.cost.saturating_add(weights::POST_PERCENT_FUNCTION);
                }
            }
        }
        if phrase.token.kind == TokenKind::Word
            && let Some(n) = self.roman_literal(&phrase.token.text)
        {
            options.push(Alternative {
                uses: vec![Sense::Numeral(n)],
                cost: weights::ROMAN_LITERAL,
                ..Default::default()
            });
        }
    }

    fn clock_markers(
        phrase: &Phrase,
        previous: Option<&Term>,
        next: Option<&Phrase>,
        following: Option<&Phrase>,
        short: bool,
        options: &mut Vec<Alternative>,
    ) {
        use Production::*;
        let Some(previous) = previous else { return };
        let has = |role: fn(Production) -> bool| previous.options.iter().any(|a| a.has(role));
        let weekday = |a: &Alternative| a.uses.iter().any(|s| matches!(s, Sense::Weekday(_)));
        // A weekday initial may instead connect two places or name the
        // source of a conversion after a marked clock.
        if options.iter().any(weekday) {
            let target = |a: &&Alternative| a.has(|r| matches!(r, Target));
            let to_place = next.is_some_and(|p| !p.zones.is_empty());
            let marked = has(|r| matches!(r, Meridiem(_) | ClockSuffix));
            let zone = !phrase.zones.is_empty()
                && (phrase.token.text.chars().all(char::is_uppercase) || to_place);
            let between = to_place && previous.options.iter().any(|a| a.zone.is_some());
            let shared = options.iter().filter(target).any(|a| {
                previous.options.iter().any(|prefix| {
                    prefix.has(|r| matches!(r, Meridiem(_)))
                        && !prefix.languages.is_disjoint(&a.languages)
                })
            });
            let cost = options.iter().filter(target).map(|a| a.cost).min();
            options.retain(|a| {
                !weekday(a)
                    || !(between && cost.is_some()
                        || marked && (zone || shared || cost.is_some_and(|c| c < a.cost)))
            });
        }
        // An optional article after a range marker lies outside the
        // explicit clock fields on the shorter reading.
        if short
            && has(|p| matches!(p, RangeEnd | RangeMiddle))
            && following.is_some_and(|p| p.token.text == ":")
            && options.iter().any(|a| a.has(|r| matches!(r, Ignore)))
        {
            options.retain(|a| !a.has(|r| matches!(r, ClockPrefix)));
        }
    }

    fn word_costs(
        phrase: &Phrase,
        next: Option<&Phrase>,
        before: bool,
        before_sign: bool,
        options: &mut [Alternative],
    ) {
        let attached_constant = before
            && !phrase.token.space
            && options
                .iter()
                .any(|o| o.uses.iter().any(|s| matches!(s, Sense::Constant(_))))
            && next.is_some_and(|p| !p.token.space && p.token.text == "%");
        for option in options {
            if attached_constant && option.has(|r| matches!(r, Production::Target)) {
                option.cost = option.cost.saturating_add(weights::TARGET_BEFORE_PERCENT);
            }
            // A half-day mark completes a time, so a sign may follow it.
            // Every other word still waits for its operand.
            if before
                && before_sign
                && (option.has(|r| !matches!(r, Production::Meridiem(_)))
                    || option
                        .uses
                        .iter()
                        .any(|s| matches!(s, Sense::Operator(Operator::Add | Operator::Subtract))))
            {
                option.cost = option.cost.saturating_add(weights::WORD_BEFORE_SIGN);
            }
            if option.uses.iter().any(|s| matches!(s, Sense::Suffix(_)))
                && phrase.token.text.chars().count() > 3
                && before
            {
                option.cost = option.cost.saturating_sub(weights::LONG_SUFFIX);
            }
            if option
                .uses
                .iter()
                .any(|s| matches!(s, Sense::Operator(Operator::Subtract)))
                && phrase.token.text.chars().count() == 1
                && before
            {
                option.cost = option.cost.saturating_add(weights::SHORT_MINUS);
            }
            if option
                .uses
                .iter()
                .any(|s| matches!(s,Sense::Scale(n) if n.stands_alone && n.text==phrase.token.text))
                && (!phrase.token.space || next.is_none())
            {
                // An explicit conversion still wins an otherwise tied scale.
                option.cost = option.cost.saturating_sub(weights::ATTACHED_SCALE);
            }
        }
    }

    fn context_weights(&self, phrase: &Phrase, phrases: &[Phrase], weights: &mut Weights) {
        let local_zone = phrase.zones.len() > 1 && self.active_languages.len() > 1;
        if phrase.languages.len() > 1 || local_zone {
            for other in phrases {
                if other.token.kind != TokenKind::Word
                    && !(other.token.kind == TokenKind::Sign && other.token.text.contains(' '))
                    || other.token.span == phrase.token.span
                    || !local_zone && phrase.languages.is_subset(&other.languages)
                {
                    continue;
                }
                // Discarded filler cannot promote a competing language.
                let key = folded_key(&other.token.text);
                if self.words.get(&key).is_some_and(|words| {
                    (words.iter().any(|w| w.lang.is_none())
                        && !(other.token.space
                            && words
                                .iter()
                                .any(|w| matches!(w.sense, Sense::Role(Production::Target, _))))
                        || words
                            .iter()
                            .all(|w| matches!(w.sense, Sense::Role(Production::Ignore, _))))
                        && self.entries(&key).next().is_none()
                }) {
                    continue;
                }
                for code in other
                    .languages
                    .iter()
                    .filter(|c| local_zone || phrase.languages.contains(*c))
                {
                    if let Some(weight) = weights.get_mut(code) {
                        *weight = (*weight * weights::WORD_EVIDENCE).min(1e90)
                    }
                }
            }
        }
    }

    // Prefer a local abbreviation to an international alias when
    // deciding whether a word scales, converts or measures a number.
    fn local_evidence(&self, phrase: &Phrase, phrases: &[Phrase], weights: &mut Weights) {
        if phrase.languages.len() < 2 {
            return;
        }
        let key = folded_key(&phrase.token.text);
        let ambiguous = self.words.get(&key).is_some_and(|words| {
            words.iter().any(|w| {
                matches!(&w.sense, Sense::Number(n) if n.kind == NumberWordKind::Scale)
                    || matches!(&w.sense, Sense::Role(Production::Target, _))
            })
        });
        // A shared spelling can stand for unrelated quantities. A second
        // symbol written in the same alphabet can distinguish them.
        let mut dimensions = self.entries(&key).filter_map(|(_, spelling)| {
            let [(id, _)] = spelling.reading.factors.as_slice() else {
                return None;
            };
            self.data.units.get(id).map(|u| &u.dimension)
        });
        if !ambiguous
            && !dimensions
                .next()
                .is_some_and(|first| dimensions.any(|d| d != first))
        {
            return;
        }
        for other in phrases {
            if other.token.text == phrase.token.text || other.token.kind != TokenKind::Word {
                continue;
            }
            let key = folded_key(&other.token.text);
            if self
                .entries(&key)
                .any(|(_, s)| s.international_alias || s.fallback)
            {
                for (code, weight) in weights.iter_mut() {
                    if self.entries(&key).any(|(_, s)| {
                        !s.international_alias && !s.fallback && s.language.as_ref() == Some(code)
                    }) {
                        *weight = (*weight * weights::WORD_EVIDENCE).min(1e90);
                    }
                }
            }
        }
    }
    // A scale extends the preceding number. It cannot replace a
    // bare denominator, except as part of the same repeated quantity.
    fn resolve_scale(
        &self,
        options: &mut Vec<Alternative>,
        terms: &[Term],
        phrase: &Phrase,
        next: Option<&Phrase>,
        q: &Query,
        weights: &Weights,
    ) {
        let scale = |a: &Alternative| {
            a.number_word()
                .is_some_and(|n| n.kind == NumberWordKind::Scale)
        };
        if options.iter().any(scale) && options.iter().any(|a| a.unit.is_some()) {
            let before = terms.last().is_some_and(|t| t.token.value().is_some());
            let clock = matches!(terms,[..,colon,_] if colon.token.text==":");
            // A repeated name can cancel the denominator of a rate.
            // Preserve the unit reading even when the language would
            // otherwise use this spelling as a scale.
            let denominator = terms.windows(2).any(|pair| {
                matches!(pair,[join,unit] if unit.token.text==phrase.token.text
                    && unit.options.iter().any(|a|a.unit.is_some())
                    && (join.token.text=="/" || join.options.iter().any(|a|a.has(|p|matches!(p,Production::JoinUnits)))))
            });
            let follows_number = before
                || terms
                    .last()
                    .is_some_and(|t| t.options.iter().any(|a| a.number_word().is_some()));
            if clock
                || denominator
                || !follows_number
                    && !terms.is_empty()
                    // A scale can be the amount after a fronted target.
                    && !matches!(terms, [unit, marker]
                       if unit.options.iter().any(|a| a.unit.is_some())
                       && marker.options.iter().any(|a| a.has(|p| matches!(p, Production::Target))))
                    // A scale may introduce the next measured amount.
                    && !next.is_some_and(|p| self.entries(&folded_key(&p.token.text)).next().is_some())
                    && !terms
                        .iter()
                        .any(|t| t.token.text == phrase.token.text && t.options.iter().any(scale))
            {
                options.retain(|a| !scale(a));
            } else if before && !q.choices.iter().any(|c| c.span == phrase.token.span) {
                let weight = |a: &Alternative| {
                    a.languages
                        .iter()
                        .filter_map(|l| weights.get(l))
                        .copied()
                        .fold(0., f64::max)
                };
                let best = options
                    .iter()
                    .filter(|a| a.unit.is_some())
                    .map(weight)
                    .fold(0., f64::max);
                // Prefer the scale in its own language, except when
                // the written unit names the smaller part of a pair.
                // A compatible alternative and any saved choice survive.
                let part = self.part_spelling(terms, &phrase.token.text, |_| true);
                let number = options.iter().any(|a| scale(a) && weight(a) >= best);
                for option in options {
                    if (part && scale(option) || !part && number && option.unit.is_some())
                        && !option.reading.as_ref().is_some_and(|r| q.uses(r) > 0.)
                    {
                        option.cost = option.cost.saturating_add(weights::LANGUAGE_PREFERENCE);
                    }
                }
            }
        }
    }
    fn alternatives(
        &self,
        p: &Phrase,
        q: &Query,
        weights: &Weights,
        after_number: bool,
        after: bool,
    ) -> Vec<Alternative> {
        let name = &p.token.text;
        let folded = folded_key(name);
        let mut out = Vec::new();
        let symbol = after_number
            && name.chars().any(char::is_uppercase)
            && self.entries(&folded).any(|(_, s)| s.text == *name);
        let mut groups: BTreeMap<Option<usize>, Vec<&Word>> = BTreeMap::new();
        for w in self.words.get(&folded).into_iter().flatten() {
            if w.exact.as_ref().is_some_and(|s| s != name)
                || after
                    && (capital(name)
                        || symbol
                            && (name.chars().any(char::is_lowercase)
                                || matches!(
                                    w.sense,
                                    Sense::Role(Production::Ignore | Production::ImpliedOne, _)
                                )))
                    && matches!(w.sense, Sense::Role(..))
                    && w.exact.is_none()
                || matches!(&w.sense, Sense::Scale(scale) if !after_number || scale.text.to_lowercase() != name.to_lowercase())
            {
                continue;
            }
            groups.entry(w.lang).or_default().push(w)
        }
        // Only the first meaning of a spelling in each language
        // identifies that language when the user selects a unit.
        let pick = q.choices.iter().find(|choice| choice.span == p.token.span);
        let mut evidence = BTreeMap::<_, BTreeSet<_>>::new();
        let ranked = self.ranked(name, q, weights, |language, unit| {
            evidence
                .entry(unit.clone())
                .or_default()
                .insert(language.to_owned());
        });
        let mut prior = 0f64;
        for &(index, points, usual) in &ranked {
            let Some(spelling) = self.data.spellings.get(index) else {
                continue;
            };
            prior = prior.max(usual);
            let reading = Reading::Unit(spelling.reading.clone());
            let primary = evidence.remove(&spelling.reading).unwrap_or_default();
            let langs = if pick.is_some_and(|c| c.reading == reading) {
                primary.clone()
            } else {
                self.entries(&folded)
                    .filter(|(_, s)| s.reading == spelling.reading)
                    .filter_map(|(_, s)| s.language.clone())
                    .collect()
            };
            out.push((
                points,
                Alternative {
                    unit: Some(index),
                    shared_join: self.shared_rate(spelling),
                    primary,
                    reading: Some(reading),
                    languages: langs,
                    ..Default::default()
                },
            ))
        }
        let unit_count = out.len();
        let mut choose_words = BTreeSet::new();
        for (lang, words) in groups {
            let ids: BTreeSet<_> = words.iter().map(|w| w.id.as_str()).collect();
            let id = Reading::Word(format!(
                "{folded}={}",
                ids.into_iter().collect::<Vec<_>>().join("+")
            ));
            let language = lang
                .and_then(|i| self.data.languages.get(i))
                .map(|l| &l.code);
            let weight = language.and_then(|l| weights.get(l)).copied().unwrap_or(1.);
            let exact_scale = words
                .iter()
                .any(|w| matches!(&w.sense,Sense::Scale(n) if n.text == *name));
            let points = score(Some(0), q.uses(&id)) * weight;
            let languages: BTreeSet<_> = language.cloned().into_iter().collect();
            if !choose_words.insert(id.clone()) {
                if let Some((old, alt)) = out
                    .iter_mut()
                    .find(|(_, a)| a.reading.as_ref() == Some(&id))
                {
                    alt.languages.extend(languages);
                    if points > *old && words.iter().any(|w| matches!(w.sense, Sense::Scale(_))) {
                        alt.scale_language = lang;
                    }
                    *old = old.max(points)
                }
                continue;
            }
            let mut uses: Vec<_> = words.iter().map(|w| w.sense.clone()).collect();
            if uses
                .iter()
                .any(|s| matches!(s, Sense::Role(Production::CountUnit, _)))
            {
                for (_, option) in out.iter_mut().take(unit_count) {
                    option.uses.push(Sense::Role(Production::CountUnit, None));
                }
            }
            if unit_count > 0
                && points >= prior
                && uses
                    .iter()
                    .any(|s| matches!(s, Sense::Role(Production::TargetForm, _)))
            {
                for (_, o) in out.iter_mut().take(unit_count) {
                    o.uses.push(Sense::Role(Production::TargetForm, None));
                }
            }
            // As part of a spelled rate a unit cannot shift a clock.
            if !p.rate_factor
                && unit_count > 0
                && uses.iter().any(|s| {
                    matches!(
                        s,
                        Sense::Role(
                            Production::ClockPrefix | Production::ClockSuffix,
                            Some(1..12)
                        )
                    )
                })
            {
                for (_, o) in out.iter_mut().take(unit_count) {
                    o.shifted = true;
                }
            }
            let all = uses.len();
            uses.retain(|s| !matches!(s, Sense::Role(Production::Ignore, _)));
            let ignored = all.saturating_sub(uses.len());
            if ignored != 0 {
                // Every question about the day can be left out, but a unit that
                // also asks for it only if it is a silent word too.
                let day = uses
                    .iter()
                    .any(|s| matches!(s, Sense::Role(Production::RelativeDay, _)));
                if unit_count == 0 || ignored > usize::from(day) {
                    out.push((
                        points,
                        Alternative {
                            uses: vec![Sense::Role(Production::Ignore, None)],
                            cost: if uses.is_empty() && unit_count == 0 {
                                0
                            } else {
                                weights::IGNORED_READING
                            },
                            ..Default::default()
                        },
                    ));
                }
            }
            if uses.is_empty() {
                continue;
            }
            let is_function = uses
                .iter()
                .any(|s| matches!(s, Sense::Function(_) | Sense::Suffix(_)));
            let is_word = uses
                .iter()
                .any(|s| matches!(s, Sense::Number(_) | Sense::Scale(_)));
            let cost = if unit_count > 0
                && uses.iter().any(|s| {
                    matches!(
                        s,
                        Sense::Role(Production::ClockPrefix | Production::ClockSuffix, _)
                    )
                }) {
                weights::CLOCK_OR_UNIT
            } else if unit_count > 0
                && is_function
                && (after_number
                    || out.iter().any(|(_, v)| {
                        v.unit
                            .and_then(|i| self.data.spellings.get(i))
                            .is_some_and(|s| s.written_before)
                    }))
            {
                weights::FUNCTION_OR_UNIT
            } else if unit_count > 0 && is_word && after_number {
                if uses.iter().any(|s| matches!(s, Sense::Scale(_))) {
                    if exact_scale && points > prior {
                        0
                    } else {
                        weights::SCALE_OR_UNIT
                    }
                } else {
                    weights::NUMBER_OR_UNIT
                }
            } else {
                0
            };
            // A word may give different rules their own infix meanings.
            // Keep each meaning with the other productions of the same
            // role, regardless of its position in the language table.
            let infix_roles: BTreeSet<_> = words
                .iter()
                .filter_map(|w| {
                    matches!(
                        w.sense,
                        Sense::Role(Production::Infix(..) | Production::JoinUnits, _)
                            | Sense::Operator(_)
                    )
                    .then_some(w.id.as_str())
                })
                .collect();
            let another_target = words.iter().any(|w| {
                matches!(w.sense, Sense::Role(Production::Target, _))
                    && !infix_roles.contains(w.id.as_str())
            });
            if infix_roles.len() > 1 || !infix_roles.is_empty() && another_target {
                let mut groups: Vec<Vec<Sense>> = Vec::new();
                let mut keys = Vec::new();
                let mut variants = Vec::new();
                for w in &words {
                    if let Sense::Role(Production::SharedInfix(other, row), value) = w.sense {
                        if infix_roles.contains(other) {
                            variants.push(vec![Sense::Role(Production::Infix(row), value)]);
                        }
                        continue;
                    }
                    if matches!(w.sense, Sense::Role(Production::Ignore, _)) {
                        continue;
                    }
                    let key = infix_roles.get(w.id.as_str());
                    if let Some(group) = keys
                        .iter()
                        .position(|k| k == &key)
                        .and_then(|i| groups.get_mut(i))
                    {
                        group.push(w.sense.clone())
                    } else {
                        keys.push(key);
                        groups.push(vec![w.sense.clone()])
                    }
                }
                // On equal scores a two-role match outranks a single role.
                for senses in variants.into_iter().chain(groups) {
                    let cost = if senses
                        .iter()
                        .any(|s| matches!(s, Sense::Operator(Operator::Multiply)))
                    {
                        weights::MULTIPLICATION_WORD
                    } else if senses.iter().any(|s| {
                        matches!(
                            s,
                            Sense::Role(Production::Sides | Production::LeadingRate, _)
                        )
                    }) {
                        weights::LEADING_INFIX
                    } else if senses
                        .iter()
                        .any(|s| matches!(s, Sense::Role(Production::JoinUnits, _)))
                    {
                        weights::DIVISOR_INFIX
                    } else {
                        0
                    };
                    out.push((
                        points,
                        Alternative {
                            shared_join: uses
                                .iter()
                                .any(|s| matches!(s, Sense::Role(Production::Target, _)))
                                && senses
                                    .iter()
                                    .any(|s| matches!(s, Sense::Role(Production::JoinUnits, _))),
                            uses: senses,
                            multiple: true,
                            reading: Some(id.clone()),
                            languages: languages.clone(),
                            cost,
                            ..Default::default()
                        },
                    ));
                }
            } else {
                out.push((
                    points,
                    Alternative {
                        scale_language: lang,
                        uses,
                        reading: Some(id),
                        languages,
                        cost,
                        ..Default::default()
                    },
                ));
            }
        }
        // An article can mark an hour and have the spelling of a place.
        if !p.zones.is_empty() && self.role_in(&folded, |r| matches!(r, Production::Ignore)) {
            for (_, alt) in &mut out {
                alt.or_place = alt.has(|r| matches!(r, Production::ClockPrefix));
            }
        }
        // An omitted stop or a difference in case can make a symbol
        // read as a constant or a scale. Keep both complete readings.
        for (_, alt) in out.iter_mut().skip(unit_count) {
            let distinct = unit_count > 0
                && alt.uses.iter().any(|s| match s {
                    Sense::Constant(_) | Sense::Scale(_) => true,
                    Sense::Number(n) => n.kind == NumberWordKind::Scale,
                    _ => false,
                });
            if !distinct
                && (alt.languages.is_empty()
                    || choose_words.len() == 1
                        && (p.languages.len() < 2 || unit_count == 0)
                        && !alt.or_place)
            {
                alt.reading = None;
            }
        }
        // In a run of adjacent quantities a word of a later language
        // gives way to an earlier language that uses it as a unit.
        if unit_count > 0 {
            let first_unit = out
                .iter()
                .take(unit_count)
                .flat_map(|(_, o)| o.languages.iter())
                .filter_map(|l| weights.get(l))
                .copied()
                .fold(0., f64::max);
            for (_, alt) in out.iter_mut().skip(unit_count) {
                if after_number
                    && alt.roles().next().is_some()
                    && !alt.languages.is_empty()
                    && alt
                        .languages
                        .iter()
                        .all(|l| weights.get(l).is_some_and(|w| *w < first_unit))
                {
                    alt.weaker_word = true;
                    alt.cost = alt.cost.saturating_add(weights::LANGUAGE_PREFERENCE);
                }
            }
            out.retain(|(_, a)| {
                !(a.weaker_word && a.has(|p| matches!(p, Production::ClockMinute)))
            });
        }
        let best = out.iter().map(|(points, _)| *points).fold(0f64, f64::max);
        let best_scale = out
            .iter()
            .filter(|(_, o)| o.uses.iter().any(|s| matches!(s, Sense::Scale(_))))
            .map(|(points, _)| *points)
            .fold(0f64, f64::max);
        for (points, alt) in &mut out {
            let ratio = best / points.max(f64::MIN_POSITIVE);
            let other = prior / points.max(f64::MIN_POSITIVE);
            let mut cost = if alt.reading.is_some() {
                weights::LEXICAL_STEP * ratio.log2()
            } else {
                0.
            };
            // A scale sharing a symbol with several units cannot rule
            // out the less common unit that fits the following target.
            if other >= weights::RARE_UNIT_RATIO
                && alt.unit.is_some()
                && !(p.languages.len() > 1 && after_number && best_scale > 0.)
            {
                cost += weights::RARE_UNIT_STEP * other.log2()
            }
            let learned = alt.reading.as_ref().is_some_and(|r| q.uses(r) > 0.);
            // Keep the language preference for operators and numeric
            // suffixes. A word beginning an amount can give a direct
            // quantity where a unit would need an implicit conversion.
            if !learned
                && self.active_languages.len() > 1
                && ratio > 1.
                && (after_number && alt.number_word().is_some()
                    || alt.unit.is_some()
                        && !after_number
                        && self.words.get(&folded).is_some_and(|ws| {
                            ws.iter().any(|w| matches!(w.sense, Sense::Constant(_)))
                        })
                    || alt.has(|r| matches!(r, Production::Infix(..))) && unit_count == 0)
            {
                cost += weights::OTHER_LANGUAGE;
            }
            alt.cost = alt.cost.saturating_add(cost as i32)
        }
        // A place can be both a local alias and a different world name.
        let reranked = if p.zones.len() > 1 && self.active_languages.len() > 1 {
            let mut active = self.active_languages.clone();
            active.sort_by(|a, b| {
                weights
                    .get(b)
                    .partial_cmp(&weights.get(a))
                    .unwrap_or(std::cmp::Ordering::Equal)
            });
            (active != self.active_languages)
                .then(|| self.data.zones.meanings_of(&p.token.text, &active))
        } else {
            None
        };
        let mut names: Vec<_> = reranked
            .as_ref()
            .unwrap_or(&p.zones)
            .iter()
            .enumerate()
            .map(|(rank, zone)| {
                let id = Reading::Zone(zone.name.clone());
                let mut value = zone.clone();
                if p.zones.len() > 1 {
                    value.source = Some(p.token.span)
                }
                (
                    score(Some(rank), q.uses(&id)),
                    Alternative {
                        zone: Some(value),
                        reading: Some(id),
                        ..Default::default()
                    },
                )
            })
            .collect();
        names.sort_by(|a, b| b.0.total_cmp(&a.0));
        for (rank, (_, alt)) in names.iter_mut().enumerate() {
            alt.cost = (rank as i32).saturating_mul(weights::ZONE_STEP)
        }
        // Past use decides between an article and a place. When it is
        // equal for both, capitals favor the place.
        let uses = |alt: &Alternative| alt.reading.as_ref().map_or(0., |r| q.uses(r));
        let place = names.iter().map(|(_, a)| uses(a)).fold(0., f64::max);
        let capitals = name.chars().nth(1).is_some() && name.chars().all(char::is_uppercase);
        for (_, alt) in out.iter_mut().filter(|(_, a)| a.or_place) {
            let known = uses(alt);
            if known < place || known <= place && capitals {
                alt.cost = alt.cost.saturating_add(weights::CLOCK_OR_PLACE);
            }
        }
        out.extend(names);
        // Sentence penalties are whole numbers. Within a tied class retain
        // the precise score so a small increase in uses can change the order.
        let order = |a: &Alternative| {
            (
                a.cost,
                a.unit.is_some(),
                a.uses.iter().any(|s| matches!(s, Sense::Function(_))),
            )
        };
        out.sort_by(|(x, a), (y, b)| order(a).cmp(&order(b)).then_with(|| y.total_cmp(x)));
        out.into_iter().map(|(_, alt)| alt).collect()
    }
}
// Between bare units a connector cannot introduce an amount, a clock
// reading, or the dimensions of a rectangle. Avoid their Cartesian
// product before searching the actual alternatives for joins and targets.
fn disambiguate_connectors(terms: &mut [Term]) {
    use Production::*;
    // With a single repeated spelling, alternate conversion words
    // and targets. A final unpaired name repeats the last target.
    if let Some(first) = terms.first()
        && terms.len() > 2
        && terms.iter().all(|term| {
            term.token.text == first.token.text
                && term.options.iter().any(|o| o.unit.is_some())
                && term.options.iter().any(|o| o.has(|p| matches!(p, Target)))
        })
    {
        let last = terms.len().saturating_sub(1);
        for (i, term) in terms.iter_mut().enumerate() {
            if i % 2 == 1 && i < last {
                term.options.retain(|o| o.has(|p| matches!(p, Target)));
            } else {
                term.options.retain(|o| o.unit.is_some());
            }
        }
        return;
    }
    for position in 1..terms.len() {
        let Some([prior, current, next, following @ ..]) =
            terms.get_mut(position.saturating_sub(1)..)
        else {
            continue;
        };
        // A fraction and a following scale or quantity can have an
        // intervening article. It is part of the number in that language.
        let article = |a: &Alternative| a.has(|p| matches!(p, ImpliedOne));
        if current.options.first().is_some_and(article)
            && prior.options.iter().any(|a| {
                a.number_word()
                    .is_some_and(|n| n.kind == NumberWordKind::Fraction)
            })
            && next
                .options
                .iter()
                .any(|a| a.unit.is_some() || a.number_word().is_some())
        {
            current.options.retain(article);
            continue;
        }
        if !current
            .options
            .iter()
            .any(|option| option.has(|r| matches!(r, Target)))
            || !prior.options.iter().any(|a| a.unit.is_some())
            || !next.options.iter().any(|a| a.unit.is_some())
            || following.first().is_some_and(|p| p.token.value().is_some())
        {
            continue;
        }
        let unit_only = |a: &Alternative| {
            a.unit.is_some() || a.has(|r| matches!(r, ClockMinute | ClockSuffix | Ordinal))
        };
        if !prior.options.iter().all(unit_only) || !next.options.iter().all(unit_only) {
            continue;
        }
        current.options.retain(|o| {
            !o.multiple
                || !o.has(|r| matches!(r, Infix(..)))
                || o.has(|r| matches!(r, JoinUnits | Target | ImpliedOne | UnitQuestion))
        });
    }
}

impl Alternative {
    pub fn relation(&self, position: Position) -> Option<&'static Relation> {
        relation(self.roles().map(|(p, _)| p), position)
    }
    pub fn roles(&self) -> impl Iterator<Item = (Production, Option<i32>)> + '_ {
        self.uses.iter().filter_map(|s| {
            if let Sense::Role(part, n) = s {
                Some((*part, *n))
            } else {
                None
            }
        })
    }
    pub fn has(&self, accept: impl Fn(Production) -> bool) -> bool {
        self.roles().any(|(part, _)| accept(part))
    }
    pub fn scale(&self) -> Option<&NumberSuffix> {
        self.uses.iter().find_map(|s| match s {
            Sense::Scale(n) => Some(n),
            _ => None,
        })
    }
    pub fn number_word(&self) -> Option<&NumberWord> {
        self.uses.iter().find_map(|s| {
            if let Sense::Number(n) = s {
                Some(n)
            } else {
                None
            }
        })
    }
}
