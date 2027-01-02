//! Formula rendering. Offsets in the output are counted as the text is
//! appended so a segment can be renamed without reparsing the formula.
use crate::*;
use jiff::civil::{Date, Time};
use unitcast_number::{One, finite_decimal};

impl ParsedLine {
    pub fn segment_of(&self, word: Span) -> Option<Segment> {
        self.segments
            .iter()
            .filter(|s| {
                s.source.start <= word.start
                    && word.end <= s.source.end
                    && s.printed.start < s.printed.end
            })
            .min_by_key(|s| s.source.end.saturating_sub(s.source.start))
            .copied()
    }
    pub fn place_of(&self, word: Span) -> Option<Span> {
        if let Some(s) = self.segment_of(word) {
            return Some(s.printed);
        }
        let before = self
            .segments
            .iter()
            .filter(|s| s.source.end <= word.start)
            .max_by_key(|s| s.source.end)
            .map(|s| s.printed);
        let after = self
            .segments
            .iter()
            .filter(|s| s.source.start >= word.end)
            .min_by_key(|s| s.source.start)
            .map(|s| s.printed);
        if let (Some(a), Some(b)) = (before, after) {
            let (first, last) = if a.start < b.start { (a, b) } else { (b, a) };
            let gap = Span {
                start: first.end,
                end: last.start,
            };
            let mut pos = gap.start;
            let mut sign = None;
            for ch in gap.text(&self.text).unwrap_or_default().chars() {
                let start = pos;
                pos = pos.saturating_add(ch.len_utf16());
                if !ch.is_alphanumeric() && !ch.is_whitespace() && !matches!(ch, '(' | ')') {
                    sign = Some(Span { start, end: pos })
                }
            }
            if sign.is_some() {
                return sign;
            }
        }
        before.or(after)
    }
    pub fn renamed(&self, word: Span, name: &str, power: u32) -> Self {
        let mut own = self.segments.iter().filter(|s| s.source == word);
        let Some(first) = own.next() else {
            return self.clone();
        };
        let last = own.next_back().unwrap_or(first);
        let end = last.printed.end;
        let start = first.printed.start;
        // Numerators are printed together. Another unit may thus lie
        // between the numerator and denominator of one abbreviation.
        // Remove the later pieces of that abbreviation only.
        let mut between = String::new();
        let mut kept = vec![];
        let mut cursor = first.printed.end;
        let mut offset = start.saturating_add(name.encode_utf16().count());
        for part in self
            .segments
            .iter()
            .filter(|s| s.printed.start >= first.printed.end && s.printed.end <= end)
        {
            if part.source != word {
                let chunk = Span {
                    start: cursor,
                    end: part.printed.end,
                }
                .text(&self.text)
                .unwrap_or_default();
                between.push_str(chunk);
                offset = offset.saturating_add(chunk.encode_utf16().count());
                let length = part.printed.end.saturating_sub(part.printed.start);
                kept.push(Segment {
                    source: part.source,
                    printed: Span {
                        start: offset.saturating_sub(length),
                        end: offset,
                    },
                });
            }
            cursor = part.printed.end;
        }
        let tail = Span {
            start: end,
            end: self.text.encode_utf16().count(),
        }
        .text(&self.text)
        .unwrap_or_default();
        let head = Span {
            start: 0,
            end: start,
        }
        .text(&self.text)
        .unwrap_or_default();
        let old = tail
            .strip_prefix('^')
            .and_then(|tail| {
                let digits = tail.strip_prefix('-').unwrap_or(tail);
                let n = digits.bytes().take_while(u8::is_ascii_digit).count();
                (n != 0).then_some(n.saturating_add(if digits == tail { 1 } else { 2 }))
            })
            .unwrap_or(0);
        let sign = if tail.starts_with("^-") { "-" } else { "" };
        let exponent = if power == 1 && sign.is_empty() {
            String::new()
        } else {
            format!("^{sign}{power}")
        };
        let prior_end = end.saturating_add(old);
        let name_end = start.saturating_add(name.encode_utf16().count());
        let replacement_end = offset.saturating_add(exponent.len());
        let mut segments: Vec<_> = self
            .segments
            .iter()
            .filter(|s| s.printed.end <= start)
            .copied()
            .collect();
        segments.push(Segment {
            source: word,
            printed: Span {
                start,
                end: name_end,
            },
        });
        segments.extend(kept);
        let shift = |n: usize| n.saturating_sub(prior_end).saturating_add(replacement_end);
        segments.extend(
            self.segments
                .iter()
                .filter(|s| s.printed.start >= prior_end)
                .map(|s| Segment {
                    source: s.source,
                    printed: Span {
                        start: shift(s.printed.start),
                        end: shift(s.printed.end),
                    },
                }),
        );
        Self {
            text: format!(
                "{head}{name}{between}{exponent}{}",
                tail.get(old..).unwrap_or(tail)
            ),
            segments,
        }
    }
}

// Keep the inferred date dependent on the clock in the editable range.
fn restore_clock(node: &mut Node) {
    match &mut node.kind {
        Expr::Moment(local, zone) => {
            let time = Node::new(Expr::Time(local.time()), node.span);
            node.kind = Expr::SourceZone(Box::new(time), zone.clone());
        }
        Expr::Binary(Operator::Add, day, clock) if matches!(day.kind, Expr::Date(_)) => {
            *node = *clock.clone()
        }
        Expr::Binary(_, n, _) | Expr::AtZone(n, _) | Expr::Day(n) => restore_clock(n),
        _ => {}
    }
}

fn level(kind: &Expr) -> u8 {
    match kind {
        Expr::Interval(..) => 1,
        Expr::Binary(Operator::Add | Operator::Subtract, ..) => 2,
        Expr::Binary(Operator::Multiply | Operator::Divide, ..) => 3,
        Expr::Negate(_) => 4,
        Expr::Binary(Operator::Power, ..) => 5,
        Expr::Quantity(n, _) | Expr::Timestamp(n) if matches!(n.kind, Expr::Negate(_)) => 4,
        Expr::Quantity(..)
        | Expr::Timestamp(_)
        | Expr::PerUnit(..)
        | Expr::Percent(_)
        | Expr::Angle(..)
        | Expr::AtZone(..) => 6,
        _ => 7,
    }
}
fn sign(operator: Operator) -> &'static str {
    match operator {
        Operator::Add => " + ",
        Operator::Subtract => " − ",
        Operator::Multiply => " × ",
        Operator::Divide => " ÷ ",
        Operator::Power => "^",
    }
}
impl LocaleData {
    fn number(&self, digits: &str, group: bool) -> String {
        let size = digits.bytes().take_while(u8::is_ascii_digit).count();
        let group = self
            .group_separator
            .filter(|_| group && size >= 5 && !digits.chars().any(char::is_alphabetic));
        let mut out = String::new();
        for (index, c) in digits.char_indices() {
            if let Some(separator) = group
                && index > 0
                && index < size
                && size.saturating_sub(index).is_multiple_of(3)
            {
                out.push(separator)
            }
            out.push(if c == '.' { self.decimal_separator } else { c })
        }
        out
    }
    pub fn with_numbers_of(&self, text: &str, group: bool) -> String {
        let mut out = String::new();
        let mut chars = text.chars().peekable();
        while let Some(c) = chars.next() {
            if !c.is_ascii_digit() {
                out.push(c);
                continue;
            }
            let mut digits = String::from(c);
            while chars
                .peek()
                .is_some_and(|c| c.is_ascii_digit() || *c == '.')
            {
                if let Some(c) = chars.next() {
                    digits.push(c)
                }
            }
            out.push_str(&self.number(&digits, group))
        }
        out
    }
}
struct Writer<'a> {
    parser: &'a Parser,
    words: &'a dyn PrintedWords,
    locale: &'a LocaleData,
    line: ParsedLine,
    pos: usize,
}
impl Parser {
    pub fn print(&self, tree: &Tree, locale: &LocaleData, words: &dyn PrintedWords) -> ParsedLine {
        let mut writer = Writer {
            parser: self,
            words,
            locale,
            line: ParsedLine::default(),
            pos: 0,
        };
        writer.node(&tree.value, false, false);
        if let Some(target) = &tree.target {
            writer.put(" → ");
            writer.target(target);
        }
        let arrow = arrow_in(&writer.line.text);
        writer.line.text = writer.line.text.replace('→', arrow);
        writer.line
    }
}

/// The arrow before a target, in the direction in which the `text` is read.
pub fn arrow_in(text: &str) -> &'static str {
    let right_to_left = |c: char| {
        c.is_alphabetic()
            && matches!(c as u32,0x590..=0x8ff|0xfb1d..=0xfdff|0xfe70..=0xfefc|0x10800..=0x10fff|0x1e800..=0x1eeff)
    };
    if text.chars().any(right_to_left) {
        "←"
    } else {
        "→"
    }
}

impl Writer<'_> {
    fn put(&mut self, text: &str) {
        self.pos = self.pos.saturating_add(text.encode_utf16().count());
        self.line.text.push_str(text);
    }
    fn segment(&mut self, text: &str, source: Span) {
        let start = self.pos;
        self.put(text);
        self.line.segments.push(Segment {
            printed: Span {
                start,
                end: self.pos,
            },
            source,
        });
    }
    fn zone(&mut self, zone: &NamedZone) {
        let name = self.parser.data.zones.text_of(&zone.name);
        if let Some(span) = zone.source {
            self.segment(&name, span)
        } else {
            self.put(&name)
        }
    }
    fn date(&self, date: Date) -> String {
        self.words.date(
            i32::from(date.year()),
            i32::from(date.month()),
            i32::from(date.day()),
        )
    }
    fn time(&self, time: Time) -> String {
        let rest = if time.second() == 0 {
            format!(":{:02}", time.minute())
        } else {
            format!(":{:02}:{:02}", time.minute(), time.second())
        };
        if self.locale.hour24 {
            return format!("{}{rest}", time.hour());
        }
        let hour = time
            .hour()
            .saturating_add(11)
            .rem_euclid(12)
            .saturating_add(1);
        self.words.time(&format!("{hour}{rest}"), time.hour() < 12)
    }
    fn decimal(&self, value: &Fraction) -> String {
        let digits = finite_decimal(value).unwrap_or_else(|| value.to_string());
        if digits.len() > 40 {
            let whole = digits.split('.').next().unwrap_or_default();
            let full = digits.replace('.', "");
            let mantissa = full.trim_end_matches('0');
            let power = (whole.len() as i32).saturating_sub(mantissa.len() as i32);
            if power != 0
                && let Some(mark) = self.parser.data.number_syntax.exponent_marks.first()
            {
                return format!("{}{mark}{power}", mantissa.trim_start_matches('0'));
            }
        }
        digits
    }
    fn units(
        &mut self,
        list: &[UnitFactor],
        place: UnitPlace<'_>,
        target: bool,
        after_number: bool,
        argument: bool,
    ) {
        let above = list.iter().filter(|f| f.exponent > 0);
        let n = above.clone().count();
        for (i, f) in above
            .chain(list.iter().filter(|f| f.exponent < 0))
            .enumerate()
        {
            let initial_inverse = target && i == 0 && n == 0;
            if f.exponent < 0 && !initial_inverse {
                self.put("/")
            } else if i > 0 {
                self.put("×")
            }
            let form = if i.saturating_add(1) == n {
                place
            } else {
                UnitPlace::Each
            };
            let name = if !f.count.is_one() {
                let count = Fraction::from_integer(f.count.clone());
                format!(
                    "{} {}",
                    f.count,
                    self.words.text_of(&f.id, UnitPlace::After(Some(&count)))
                )
            } else if target && !(f.stated && f.exponent < 0) {
                self.words.text_of(&f.id, form)
            } else if f.stated && f.exponent < 0 {
                self.words
                    .length_of(&f.id)
                    .unwrap_or_else(|| self.words.name_of(&f.id, form))
            } else {
                self.words.name_of(&f.id, form)
            };
            let grouped = f.stated
                && f.count.is_one()
                && f.exponent < 0
                && (after_number && i == 0 || name.contains('/') && f.exponent != 1);
            if grouped {
                self.put("(")
            }
            self.segment(&self.locale.with_numbers_of(&name, !argument), f.span);
            if grouped {
                self.put(")")
            }
            let power = if initial_inverse {
                f.exponent
            } else {
                f.exponent.saturating_abs()
            };
            if power != 1 {
                self.put(&format!("^{power}"))
            }
        }
    }
    fn target(&mut self, t: &Target) {
        match t {
            Target::Unit(list) => self.units(list, UnitPlace::Alone, true, false, false),
            Target::Units(list) => {
                for (i, u) in list.iter().enumerate() {
                    if i > 0 {
                        self.put(" + ")
                    }
                    self.units(u, UnitPlace::Alone, true, false, false)
                }
            }
            Target::Percent => self.put(self.words.percent()),
            Target::Timestamp => self.put(self.words.timestamp()),
            Target::Rational(phrase) => self.put(self.words.rational_format().unwrap_or(phrase)),
            Target::Roman(phrase) => self.put(self.words.roman_format().unwrap_or(phrase)),
            Target::NumberBase(n) => self.put(&format!("{} {n}", self.words.number_base())),
            Target::Date => self.put(self.words.temporal().date),
            Target::Time => self.put(self.words.temporal().time),
        }
    }
    fn magnitude(&mut self, n: &Node, arg: bool) {
        let plain = if let Expr::Negate(inner) = &n.kind {
            &inner.kind
        } else {
            &n.kind
        };
        let short = matches!(plain, Expr::Number(..) | Expr::Call(..))
            || matches!(n.kind, Expr::Constant(_));
        self.node(n, !short, arg)
    }
    fn node(&mut self, n: &Node, group: bool, arg: bool) {
        let arg = arg && !group;
        if group {
            self.put("(")
        }
        match &n.kind {
            Expr::Number(value, written) => {
                let digits = written.clone().unwrap_or_else(|| self.decimal(value));
                self.segment(&self.locale.number(&digits, !arg), n.span);
            }
            Expr::Constant(id) => {
                if let Some(c) = self
                    .parser
                    .data
                    .constants
                    .iter()
                    .find(|f| f.constant == *id)
                {
                    self.segment(&c.phrase, n.span)
                }
            }
            Expr::Interval(end, start, reference) => {
                use IntervalKind::*;
                let mut end = end.clone();
                let (a, sign, b) = match reference {
                    Next => {
                        restore_clock(&mut end);
                        (start, " … ", &end)
                    }
                    Distance => (&end, " − ", start),
                    Forward(_, half) if matches!(end.kind, Expr::Number(..)) => {
                        (start, if *half { " …₁₂ " } else { " …₂₄ " }, &end)
                    }
                    Forward(..) => (start, " … ", &end),
                };
                self.node(a, level(&a.kind) < 7, arg);
                self.put(sign);
                self.node(b, level(&b.kind) < 7, arg);
            }
            Expr::Now(_) => self.segment(self.words.temporal().now, n.span),
            Expr::AtZone(value, zone) => {
                self.node(value, level(&value.kind) < 6, arg);
                self.put(" ");
                self.put(self.words.temporal().at_zone);
                self.put(" ");
                self.zone(zone);
            }
            Expr::Date(day) => self.segment(&self.date(*day), n.span),
            Expr::Moment(moment, z) => {
                let text = self
                    .words
                    .moment(&self.date(moment.date()), &self.time(moment.time()));
                self.segment(&text, n.span);
                self.put(" ");
                self.zone(z);
            }
            Expr::Time(t) => self.segment(&self.time(*t), n.span),
            Expr::SourceZone(t, z) => {
                self.node(t, level(&t.kind) < 7, arg);
                self.put(" ");
                self.zone(z)
            }
            Expr::Negate(operand) => {
                self.put("−");
                self.node(operand, level(&operand.kind) < 6, arg)
            }
            Expr::Factorial(operand, step) => {
                self.node(
                    operand,
                    level(&operand.kind) != 7 || matches!(operand.kind, Expr::Factorial(..)),
                    arg,
                );
                self.put(&"!".repeat((*step).min(1000) as usize))
            }
            Expr::Percent(operand) => {
                self.node(operand, !matches!(operand.kind, Expr::Number(..)), arg);
                self.put(self.words.percent())
            }
            Expr::Timestamp(operand) => {
                self.magnitude(operand, true);
                self.put(" ");
                self.put(self.words.timestamp())
            }
            Expr::Quantity(number, units) => {
                let segment_start = self.line.segments.len();
                let above = units.iter().any(|f| f.exponent > 0);
                {
                    self.magnitude(number, arg);
                    if above {
                        self.put(" ")
                    }
                }
                let value = if let Expr::Number(v, _) = &number.kind {
                    Some(v)
                } else {
                    None
                };
                self.units(units, UnitPlace::After(value), false, !above, arg);
                if let [f] = units.as_slice()
                    && f.stated
                    && f.span == number.span
                    && f.span == n.span
                    && f.exponent == 1
                    && let Some(last) = self.line.segments.last().copied()
                    && let Some(first) = self.line.segments.get_mut(segment_start)
                {
                    first.printed.end = last.printed.end;
                    self.line.segments.truncate(segment_start.saturating_add(1))
                }
            }
            Expr::PerUnit(value, list) => {
                self.node(value, level(&value.kind) < 6, arg);
                // A compound unit modifying an expression must start with
                // its divisor. A positive factor belongs after that slash.
                if let Some((first, rest)) = list.split_first()
                    && first.exponent < 0
                    && rest.iter().any(|f| f.exponent > 0)
                {
                    self.units(
                        std::slice::from_ref(first),
                        UnitPlace::Each,
                        false,
                        false,
                        arg,
                    );
                    self.put("×");
                    self.units(rest, UnitPlace::Each, false, false, arg)
                } else {
                    self.units(list, UnitPlace::Each, false, false, arg)
                }
            }
            Expr::Binary(operator, l, r) => {
                let strength = level(&n.kind);
                let power = *operator == Operator::Power;
                self.node(l, level(&l.kind) < if power { 7 } else { strength }, arg);
                self.put(sign(*operator));
                let right = level(&r.kind);
                // A stated length following a product otherwise divides
                // the entire product on the next parse.
                let divided = matches!(&r.kind, Expr::Quantity(_, units)
                    if units.iter().all(|f| f.exponent < 0)
                        && (*operator == Operator::Divide
                            || units.first().is_some_and(|f| f.stated && f.count.is_one())));
                let wrap = right == 4
                    || right <= strength
                    || power && right < 7
                    || matches!(r.kind, Expr::PerUnit(..))
                    || divided;
                self.node(r, wrap, arg);
            }
            Expr::Call(function, args, _) => {
                let name = self
                    .parser
                    .data
                    .functions
                    .iter()
                    .chain(
                        self.parser
                            .data
                            .languages
                            .iter()
                            .flat_map(|l| l.functions.iter()),
                    )
                    .find(|f| f.function == *function);
                if let Some(name) = name {
                    self.put(&name.phrase)
                }
                let index = if name.is_some_and(|f| f.indexed) {
                    args.last().filter(|n| matches!(n.kind, Expr::Number(..)))
                } else {
                    None
                };
                if let Some(index) = index {
                    self.node(index, false, true)
                }
                self.put("(");
                for (i, sub) in args
                    .iter()
                    .take(args.len().saturating_sub(usize::from(index.is_some())))
                    .enumerate()
                {
                    if i > 0 {
                        self.put(if self.locale.decimal_separator == ',' {
                            "; "
                        } else {
                            ", "
                        })
                    }
                    self.node(sub, false, true)
                }
                self.put(")");
            }
            Expr::Day(value) => {
                self.put(self.words.temporal().date);
                self.node(value, true, arg);
            }
            Expr::Angle(value, unit, _) => {
                self.node(value, level(&value.kind) < 7, arg);
                self.put(" ");
                let unit = std::slice::from_ref(unit);
                self.units(unit, UnitPlace::After(None), false, false, arg);
            }
        }
        if group {
            self.put(")")
        }
    }
}
