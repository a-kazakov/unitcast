//! Calendar phrases, ISO dates and local day ordering.
use crate::{algebra::*, grammar::Reader, lexicon::Sense, search::Result, *};
use Production::*;
use jiff::civil::Date;
use unitcast_number::ToPrimitive;

fn civil(year: i32, month: i32, day: i32) -> Option<Date> {
    Date::new(
        year.try_into().ok()?,
        month.try_into().ok()?,
        day.try_into().ok()?,
    )
    .ok()
}
impl Reader<'_> {
    pub fn whole_at(&self, n: usize) -> Option<i32> {
        let word = self.get(n)?;
        let value = word
            .token
            .value()
            .or_else(|| word.alt.number_word().map(|v| &v.value))?;
        if value.is_integer() {
            value.to_integer().to_i32()
        } else {
            None
        }
    }
    fn month(&self, n: usize) -> Option<i32> {
        self.get(n)?.alt.uses.iter().find_map(|s| {
            if let Sense::Month(m) = s {
                Some(*m)
            } else {
                None
            }
        })
    }
    /// Adjacent marks are part of the date, even when the same spelling is
    /// also a unit that could follow the entire expression as its target.
    fn date_mark(&self, accept: impl Fn(Production) -> bool) -> bool {
        let Some(word) = self.word().filter(|w| !w.space) else {
            return false;
        };
        word.alt.has(&accept)
            || word.alt.unit.is_some()
                && self
                    .parser
                    .words
                    .get(&folded_key(&word.token.text))
                    .is_some_and(|meanings| {
                        meanings.iter().any(|m| {
                            m.exact.as_ref().is_none_or(|s| *s == word.token.text)
                                && matches!(m.sense, Sense::Role(r,_) if accept(r))
                        })
                    })
    }
    fn calendar_digits(&self, at: usize, lengths: std::ops::RangeInclusive<usize>) -> Option<i32> {
        let token = self.get(at)?.token;
        let digits = token.text.trim_end_matches('.');
        if token.value().is_some()
            && lengths.contains(&digits.len())
            && digits.bytes().all(|c| c.is_ascii_digit())
        {
            digits.parse().ok()
        } else {
            None
        }
    }
    fn calendar_error(&self, start: Span) -> ParseError {
        let mut span = self.from(start);
        for word in self.words.iter().skip(self.at).take(12) {
            if word.space || matches!(word.token.text.as_str(), "/" | "*" | "^" | ")") {
                break;
            }
            span = span.union(word.token.span);
        }
        error(Reason::InvalidNumber, span)
    }
    fn date_value(&self, start: Span, year: Option<i32>, month: i32, day: i32) -> Result<Value> {
        let current = self.now_at(&self.home())?.date();
        let from = year.unwrap_or(i32::from(current.year()));
        for delta in 0..=8 {
            if let Some(d) = civil(from.saturating_add(delta), month, day)
                && (year.is_some() || d >= current)
            {
                let mut value = Value::new(Expr::Date(d), self.from(start), Shape::of(Kind::Date));
                value.inferred = year.is_none().then_some(Inferred::Year);
                return Ok(value);
            }
            if year.is_some() {
                break;
            }
        }
        Err(self.calendar_error(start))
    }
    pub(super) fn numeric_date(&mut self) -> Result<Option<Value>> {
        use DateOrder::*;
        let locale = self.query.locale.date_order;
        let start = self.span();
        if locale == DayFirst
            && [1, 3]
                .into_iter()
                .all(|i| self.get(i).is_some_and(|w| !w.space && w.token.text == "."))
            && let (Some(day), Some(month)) = (
                self.calendar_digits(0, 1..=2),
                self.calendar_digits(2, 1..=2),
            )
            && self.calendar_digits(4, 4..=4).is_none()
        {
            self.at = self.at.saturating_add(4);
            return self.date_value(start, None, month, day).map(Some);
        }
        let (Some(a), Some(b), Some(c), Some(sign)) = (
            self.whole_at(0),
            self.whole_at(2),
            self.whole_at(4),
            self.get(1),
        ) else {
            return Ok(None);
        };
        let mark = sign.token.text.as_str();
        if !matches!(mark, "." | "/" | "-")
            || self.get(3).is_none_or(|x| x.token.text != mark)
            || mark != "." && (1..=4).any(|i| self.get(i).is_none_or(|w| w.space))
        {
            return Ok(None);
        }
        let len = |n| self.get(n).map_or(0, |w| w.token.text.len());
        let order = if mark == "/" {
            locale
        } else if len(0) == 4 {
            YearFirst
        } else if mark == "-" && locale == MonthFirst && a <= 12 {
            MonthFirst
        } else {
            DayFirst
        };
        let (year, month, day, year_index, other) = match order {
            YearFirst => (a, b, c, 0, 4),
            DayFirst => (c, b, a, 4, 0),
            MonthFirst => (c, a, b, 4, 0),
        };
        let digits = if mark == "-" && !(order == DayFirst && locale == DayFirst) {
            2..=2
        } else {
            1..=2
        };
        if len(year_index) != 4 || !digits.contains(&len(2)) || !digits.contains(&len(other)) {
            return Ok(None);
        }
        self.at = self.at.saturating_add(5);
        if mark == "." {
            self.take(".");
        }
        let date = self.date_value(start, Some(year), month, day)?;
        if self.date_mark(|p| matches!(p, TimeSeparator)) {
            let mark = self.has(|p| matches!(p, TimeSeparator));
            self.step();
            let time = self
                .clock_value(true)
                .and_then(|v| v.ok_or_else(|| self.calendar_error(start)))
                .map_err(|_| self.calendar_error(start))?;
            if !mark {
                // The separator belongs to the timestamp. It cannot be
                // chosen as a freestanding unit in the reading menu.
                return Err(error(Reason::Syntax, self.from(start)));
            }
            return self.combine_moment(date, time).map(Some);
        }
        Ok(Some(date))
    }
    pub fn calendar(&mut self) -> Result<Option<Value>> {
        let saved = self.at;
        let start = self.span();
        let leading = self.weekday_name();
        if leading.is_some() {
            self.step();
            self.take(",");
        }
        if let Some(mut value) = self.written_date()? {
            let trailing = if leading.is_none() {
                let comma = self.take(",");
                let day = self.weekday_name();
                if day.is_some() {
                    self.step();
                } else if comma {
                    self.at = self.at.saturating_sub(1);
                }
                day
            } else {
                None
            };
            if let Some(day) = leading.or(trailing) {
                let span = self.from(start);
                if !matches!(&value.node.kind, Expr::Date(d) if d.weekday() as i32 == day) {
                    // A conflicting weekday invalidates the complete
                    // date and time, including a written clock prefix.
                    let clock = self.at;
                    self.take(",");
                    if let Ok(Some(time)) = self.clock_value(true) {
                        return Err(error(Reason::InvalidNumber, span.union(time.span())));
                    }
                    self.at = clock;
                    return Err(error(Reason::InvalidNumber, span));
                }
                value.node.span = span;
            }
            return Ok(Some(value));
        }
        self.at = saved;
        let Some(first) = self.word() else {
            return Ok(None);
        };
        let start = self.span();
        let shift = first.alt.roles().find_map(|(r, n)| match r {
            WeekOffset(offset) => Some((offset, None)),
            WeekdayShift(offset) => Some((offset, n)),
            _ => None,
        });
        let whole = shift.and_then(|(_, day)| day);
        if let Some(day) = whole.or_else(|| {
            self.get(usize::from(shift.is_some())).and_then(|w| {
                w.alt.uses.iter().find_map(|s| {
                    if let Sense::Weekday(d) = s {
                        Some(*d)
                    } else {
                        None
                    }
                })
            })
        }) {
            if shift.is_some() && whole.is_none() {
                self.step()
            }
            self.step();
            let mut offset = shift.map(|(n, _)| n);
            if offset.is_none()
                && let Some(n) = self.word().and_then(|w| {
                    w.alt
                        .roles()
                        .find_map(|(r, _)| if let WeekOffset(n) = r { Some(n) } else { None })
                })
            {
                self.step();
                offset = Some(n)
            }
            let now = self.now_at(&self.home())?.date();
            let delta = day.saturating_sub(now.weekday() as i32);
            let days = match offset {
                Some(n) => delta.saturating_add(i32::from(n).saturating_mul(7)),
                None if delta < 0 => delta.saturating_add(7),
                _ => delta,
            };
            let d = now
                .checked_add(
                    jiff::Span::new()
                        .try_days(days)
                        .map_err(|_| incompatible(start))?,
                )
                .map_err(|_| incompatible(start))?;
            let mut value = Value::new(Expr::Date(d), self.from(start), Shape::of(Kind::Date));
            value.inferred = offset.is_none().then_some(Inferred::Week);
            return Ok(Some(value));
        }
        Ok(None)
    }
    fn weekday_name(&self) -> Option<i32> {
        self.word()?.alt.uses.iter().find_map(|s| match s {
            Sense::Weekday(day) => Some(*day),
            _ => None,
        })
    }
    fn written_date(&mut self) -> Result<Option<Value>> {
        let start = self.span();
        if self.token().is_some_and(|t| t.value().is_some())
            && let Some(v) = self.numeric_date()?
        {
            return Ok(Some(v));
        }
        let saved = self.at;
        let mut year = None;
        if let Some(y) = self.calendar_digits(0, 4..=4)
            && (self
                .get(1)
                .is_some_and(|w| w.alt.has(|r| matches!(r, YearMark)))
                || self.month(1).is_some())
        {
            year = Some(y);
            self.step();
            if self.has(|r| matches!(r, YearMark)) {
                self.step();
            }
        }
        let mut date_end = None;
        let (month, day) = if let Some(m) = self.month(0) {
            self.step();
            if self.has(|p| matches!(p, DateJoin)) {
                self.step();
            }
            let Some(d) = self.calendar_digits(0, 1..=2) else {
                self.at = saved;
                return if self.word().is_some_and(|w| w.alt.number_word().is_some()) {
                    Ok(None)
                } else {
                    Err(error(Reason::Syntax, start))
                };
            };
            self.step();
            if self.date_mark(|r| matches!(r, Ordinal))
                || self.is(".")
                || year.is_some()
                    && self.has(|r| matches!(r, Ordinal))
                    && self.token().is_some_and(|t| t.text.ends_with('.'))
            {
                if self
                    .word()
                    .is_some_and(|w| w.space && w.alt.has(|p| matches!(p, Ordinal)))
                {
                    date_end = Some(self.previous());
                }
                self.step()
            }
            (m, d)
        } else if let Some(d) = self.calendar_digits(0, 1..=2) {
            self.step();
            if self.date_mark(|r| matches!(r, Ordinal)) || self.is(".") {
                self.step()
            }
            if self.has(|r| matches!(r, DateJoin)) && self.month(1).is_some() {
                self.step()
            }
            let Some(m) = self.month(0) else {
                self.at = saved;
                return Ok(None);
            };
            self.step();
            (m, d)
        } else {
            self.at = saved;
            return Ok(None);
        };
        if year.is_none() {
            let before = self.at;
            if self.is(",") || self.has(|p| matches!(p, DateJoin)) {
                self.step();
            }
            year = self.calendar_digits(0, 4..=4);
            if year.is_some() {
                self.step();
                if self.has(|r| matches!(r, YearMark)) {
                    self.step();
                }
                self.take(".");
            } else {
                self.at = before
            }
        }
        let mut date = self.date_value(start, year, month, day)?;
        // A directly attached day ending remains a part of the
        // calendar literal even when it also spells a duration.
        self.literal_units.extend(
            self.words
                .get(saved..self.at)
                .into_iter()
                .flatten()
                .filter(|w| {
                    !w.space && (w.alt.unit.is_some() || w.alt.has(|r| matches!(r, Ordinal)))
                })
                .map(|w| w.token.span),
        );
        if let Some(end) = date_end {
            date.node.span = start.union(end);
        }
        Ok(Some(date))
    }
}
