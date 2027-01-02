//! Dimensional checks are performed before any numeric evaluation. Keep
//! the written sides of a quotient even when its dimension cancels.
use crate::{grammar::Reader, search::Result, *};
use std::ops::Mul;
use unitcast_number::{One, Signed, Zero, integer};

#[derive(Clone, Copy, PartialEq, Eq, Debug, Default)]
pub(crate) enum Kind {
    #[default]
    Number,
    Percent,
    Quantity,
    Part,
    Angle,
    Date,
    Time,
    Moment,
}
#[derive(Clone, Default, Debug)]
pub(crate) struct Shape {
    pub kind: Kind,
    pub dim: Dimension,
    pub above: Vec<Dimension>,
    pub below: Vec<Dimension>,
    pub hidden: Option<Box<RateShape>>,
    pub point: bool,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum Article {
    Measure,
    Rate,
}

// Resolve only ties between complete, compatible readings. A written
// denominator supplied in its own unit precedes an inferred rate.
#[derive(Clone, Copy, Default, PartialEq, Eq, PartialOrd, Ord)]
pub(crate) enum Attachment {
    #[default]
    Written,
    Directed,
    Measure,
    Count,
    ReversedCount,
    PartitiveRate,
}

#[derive(Clone, Debug)]
pub(crate) struct Value {
    pub node: Box<Node>,
    pub shape: Shape,
    pub units: Vec<UnitFactor>,
    pub decimal: bool,
    pub article: Option<Article>,
    pub grouped: bool,
    pub mixed_tail: Option<Box<UnitFactor>>,
    pub each: bool,
    pub height: usize,
    pub weight: usize,
    pub shifted: bool,
    pub discount: Option<Span>,
    pub reversed: bool,
    pub shifted_prefix: bool,
    pub whole_day: bool,
    pub undated: bool,
    pub explicit_half: bool,
    pub year_inferred: bool,
}
/// What the start symbol reads: a value and the requested form.
#[derive(Debug)]
pub(crate) struct Request {
    pub value: Value,
    pub target: Option<Target>,
    /// The shape of the answer. A reciprocal target does not have that of the value.
    pub shape: Shape,
    pub span: Span,
}
impl From<Value> for Request {
    fn from(value: Value) -> Self {
        Self {
            span: value.span(),
            shape: value.shape.clone(),
            target: None,
            value,
        }
    }
}
pub(crate) fn error(reason: Reason, span: Span) -> ParseError {
    ParseError { reason, span }
}
pub(crate) fn incompatible(span: Span) -> ParseError {
    error(Reason::IncompatibleUnits, span)
}
impl Value {
    pub fn new(kind: Expr, span: Span, shape: Shape) -> Self {
        Self {
            node: Box::new(Node::new(kind, span)),
            shape,
            units: vec![],
            decimal: false,
            article: None,
            grouped: false,
            mixed_tail: None,
            each: false,
            height: 1,
            weight: 1,
            shifted: false,
            discount: None,
            reversed: false,
            shifted_prefix: false,
            whole_day: false,
            undated: false,
            explicit_half: false,
            year_inferred: false,
        }
    }
    pub fn number(n: Fraction, span: Span) -> Self {
        Self::new(Expr::Number(n, None), span, Shape::default())
    }
    pub fn span(&self) -> Span {
        self.node.span
    }
    pub fn kind(&self) -> Kind {
        self.shape.kind
    }
    pub fn plain(&self) -> bool {
        matches!(self.kind(), Kind::Number | Kind::Percent)
    }
    pub fn moment(&self) -> bool {
        matches!(self.kind(), Kind::Date | Kind::Time | Kind::Moment)
    }
    pub fn angle(&self) -> bool {
        self.kind() == Kind::Angle || self.shape.stated_angle()
    }
    // A measured quotient has a single denominator. Dividing two
    // rates or collecting a sum over one unit is a compound expression.
    pub fn single_amount(&self) -> bool {
        let measured = |n: &Node| {
            matches!(&n.kind, Expr::Quantity(_, units)
            if units.iter().all(|u| u.exponent > 0))
        };
        matches!(self.node.kind, Expr::Quantity(..))
            || matches!(&self.node.kind, Expr::Binary(Operator::Divide, a, b)
                if measured(a) && measured(b))
    }
    fn last_component(&self) -> Option<&UnitFactor> {
        self.mixed_tail.as_deref().or_else(|| self.units.last())
    }
    pub fn fractional_component(&self) -> bool {
        self.decimal && matches!(self.node.kind, Expr::Number(..)) || self.written_fraction()
    }
    // Division supplies the numerator of a stated rate. Multiplication
    // supplies its denominator, possibly from a factor of another rate.
    fn supplied_by(&self, amount: &Value, action: Action) -> Option<Attachment> {
        if !self.shape.rate() {
            return None;
        }
        let (above, below) = self.shape.sides();
        let denominator = below.iter().fold(Dimension::default(), |d, a| d.product(a));
        let fills =
            amount.shape.dim == denominator || matches_side(&amount.shape.sides().0, &denominator);
        if action == Action::ReverseDivide {
            return (self.article != Some(Article::Rate)
                && matches_side(&above, &amount.shape.dim))
            .then_some(Attachment::Measure);
        }
        if !fills
            || !matches!(
                action,
                Action::ApplyLeftRate
                    | Action::ApplyRightRate
                    | Action::ApplyRate
                    | Action::Multiply
            )
        {
            return None;
        }
        let exact = self
            .units
            .iter()
            .any(|a| a.exponent < 0 && amount.units.iter().any(|b| b.exponent > 0 && a.id == b.id));
        if self.article != Some(Article::Rate) {
            return Some(if exact {
                Attachment::Written
            } else {
                Attachment::Measure
            });
        }
        // An article supplies a denominator only by inference. A measure
        // that fills it confirms a decimal count. A partitive measures its
        // noun, unless the partner has a count or rate of its own.
        let counted = amount.shape.rate() || amount.article.is_some();
        match (self.decimal, action) {
            (false, Action::Multiply) => None,
            (_, Action::ApplyRate) if !counted => None,
            (false, _) => counted.then_some(Attachment::PartitiveRate),
            (true, Action::ApplyLeftRate) => Some(Attachment::Directed),
            (true, Action::ApplyRightRate) if amount.article == Some(Article::Measure) => {
                Some(Attachment::ReversedCount)
            }
            (true, _) if exact => Some(Attachment::Directed),
            (true, _) => Some(Attachment::Count),
        }
    }
    pub fn part(&self) -> bool {
        self.kind() == Kind::Percent || self.written_fraction()
    }
    // The numerator and denominator of a single numeral share its source
    // span. Division of independent operands has two distinct spans.
    fn written_fraction(&self) -> bool {
        matches!(&self.node.kind, Expr::Binary(Operator::Divide, a, b)
                if a.span == b.span && matches!(a.kind, Expr::Number(..)) && matches!(b.kind, Expr::Number(..)))
    }
    pub fn join(self, operator: Operator, rhs: Self, shape: Shape) -> Result<Self> {
        let span = self.span().union(rhs.span());
        let mut result = Self::new(Expr::Binary(operator, self.node, rhs.node), span, shape);
        if result.moment() {
            result.undated = self.undated;
            result.year_inferred = self.year_inferred;
            result.explicit_half = self.explicit_half;
        }
        result.sized(
            self.height.max(rhs.height),
            self.weight.saturating_add(rhs.weight),
        )
    }
    pub fn sized(mut self, height: usize, weight: usize) -> Result<Self> {
        self.height = height.saturating_add(1);
        self.weight = weight.saturating_add(1);
        if self.weight > 4096 || self.height > 512 {
            return Err(error(Reason::TooComplex, self.span()));
        }
        Ok(self)
    }
    pub fn wrap(mut self, make: impl FnOnce(Box<Node>) -> Expr, span: Span) -> Result<Self> {
        self.node = Box::new(Node::new(make(self.node), span));
        let (height, weight) = (self.height, self.weight);
        self.grouped = false;
        self.sized(height, weight)
    }
    pub fn negate(mut self, sign: Span) -> Result<Self> {
        let span = sign.union(self.span());
        let incompatible_sign = self.moment() || self.shape.point;
        match &mut self.node.kind {
            Expr::Quantity(n, _) | Expr::Timestamp(n) => {
                let inner = sign.union(n.span);
                let prev = std::mem::replace(n, Box::new(Node::number(Fraction::zero(), inner)));
                **n = Node::new(Expr::Negate(prev), inner);
                self.node.span = span;
                let (height, weight) = (self.height, self.weight);
                self.sized(height, weight)
            }
            _ if incompatible_sign => Err(incompatible(span)),
            _ => self.wrap(Expr::Negate, span),
        }
    }
}
impl Shape {
    pub fn of(kind: Kind) -> Self {
        Self {
            kind,
            above: if kind == Kind::Angle {
                vec![Dimension::default()]
            } else {
                vec![]
            },
            ..Default::default()
        }
    }
    pub fn quantity(dim: Dimension) -> Self {
        Self {
            above: vec![dim.clone()],
            dim,
            kind: Kind::Quantity,
            ..Default::default()
        }
    }
    pub fn stated_angle(&self) -> bool {
        self.kind == Kind::Quantity && self.dim.is_none() && self.below.is_empty()
    }
    // Dividing two quantities can produce a bare number even when
    // the written numerator and denominator are kept for display.
    pub fn measured_rate(&self) -> bool {
        self.kind == Kind::Quantity && self.rate()
    }
    pub fn rate(&self) -> bool {
        !self.below.is_empty() || self.hidden.is_some()
    }
    pub fn raised(&self, n: &Fraction) -> Self {
        if n.is_zero() {
            return Self::default();
        }
        let (above, below) = if n.is_negative() {
            (&self.below, &self.above)
        } else {
            (&self.above, &self.below)
        };
        let raised = |list: &[Dimension]| list.iter().map(|d| d.power(&n.abs())).collect();
        Self {
            dim: self.dim.power(n),
            above: raised(above),
            below: raised(below),
            kind: self.kind,
            ..Default::default()
        }
    }
    fn product(&self, other: &Self, divide: bool) -> Self {
        let rhs = if divide {
            other.raised(&integer(-1))
        } else {
            other.clone()
        };
        let dim = self.dim.product(&rhs.dim);
        if rhs.dim.is_none() && self.hidden.is_some() {
            return self.clone();
        }
        if self.dim.is_none() && rhs.hidden.is_some() {
            return rhs;
        }
        let mut above = self.above.clone();
        let mut below = self.below.clone();
        let remaining = |new: &[Dimension], old: &mut Vec<Dimension>| {
            let mut added = Vec::new();
            for d in new {
                if let Some(index) = old.iter().position(|v| v == d) {
                    old.remove(index);
                } else {
                    added.push(d.clone())
                }
            }
            added
        };
        let more = remaining(&rhs.above, &mut below);
        let less = remaining(&rhs.below, &mut above);
        above.extend(more);
        below.extend(less);
        if divide && other.below.is_empty() {
            for d in other
                .above
                .iter()
                .filter(|d| !d.is_none() && self.above.contains(d))
            {
                above.push(d.clone());
                below.push(d.clone());
            }
        }
        if above.len().saturating_add(below.len()) > 8 {
            return if dim.is_none() {
                Self::default()
            } else {
                Self::quantity(dim)
            };
        }
        let kind = if dim.is_none() && !above.iter().chain(&below).any(Dimension::is_none) {
            Kind::Number
        } else {
            Kind::Quantity
        };
        Self {
            dim,
            above,
            below,
            kind,
            ..Default::default()
        }
    }
    fn sides(&self) -> (Vec<Dimension>, Vec<Dimension>) {
        if let Some(rate) = &self.hidden {
            return (vec![rate.numerator.clone()], vec![rate.denominator.clone()]);
        }
        if self.below.is_empty() {
            (vec![self.dim.clone()], vec![Dimension::default()])
        } else {
            (self.above.clone(), self.below.clone())
        }
    }
}
impl Parser {
    pub(crate) fn shape(&self, factors: &[UnitFactor]) -> Shape {
        let mut shape = Shape::of(Kind::Quantity);
        for factor in factors {
            let Some(u) = self.data.units.get(&factor.id) else {
                continue;
            };
            let power = integer(i64::from(factor.exponent));
            shape.dim = shape.dim.product(&u.dimension.power(&power));
            let (above, below) = if factor.exponent > 0 {
                (&mut shape.above, &mut shape.below)
            } else {
                (&mut shape.below, &mut shape.above)
            };
            if let Some(r) = u.rate.as_ref().filter(|r| r.written) {
                above.push(r.numerator.power(&power.abs()));
                below.push(r.denominator.power(&power.abs()))
            } else {
                above.push(u.dimension.power(&power.abs()))
            }
            if factors.len() == 1 && factor.exponent == 1 {
                shape.point = u.arbitrary_zero;
                shape.hidden = u
                    .rate
                    .as_ref()
                    .filter(|r| !r.written)
                    .cloned()
                    .map(Box::new);
            }
        }
        shape
    }
}
fn matches_side(side: &[Dimension], dim: &Dimension) -> bool {
    !side.is_empty()
        && (side.contains(dim)
            || side.iter().fold(Dimension::default(), |d, a| d.product(a)) == *dim)
}
impl Reader<'_> {
    // Direction comes from the grammatical role of the connector.
    // The same two operands may occur in either surface order.
    pub fn score_articles(&mut self, left: &Value, right: &Value, action: Action) {
        use crate::weights;
        let reversed = match action {
            Action::ApplyLeftRate => Action::ApplyRightRate,
            Action::ApplyRightRate => Action::ApplyLeftRate,
            Action::Divide => Action::ReverseDivide,
            Action::ReverseDivide => Action::Divide,
            role => role,
        };
        let parser = self.parser;
        let query = self.query;
        // An inferred denominator keeps the first meaning of its unit.
        let usual = |v: &Value| {
            v.article != Some(Article::Rate)
                || v.units.iter().filter(|u| u.exponent < 0).all(|u| {
                    u.span.text(&query.text).is_none_or(|name| {
                        parser
                            .spellings(name, query)
                            .first()
                            .is_none_or(|s| s.reading.factors.iter().any(|(id, _)| *id == u.id))
                    })
                })
        };
        if let Some(best) = left
            .supplied_by(right, action)
            .filter(|_| usual(left))
            .into_iter()
            .chain(right.supplied_by(left, reversed).filter(|_| usual(right)))
            .min()
        {
            self.penalty = self.penalty.saturating_sub(weights::SINGLE_RATE);
            self.attachment = best;
        } else {
            for v in [left, right] {
                if v.article == Some(Article::Rate) {
                    self.penalty = self.penalty.saturating_add(weights::IMPLIED_COUNT);
                }
            }
        }
    }
    pub fn facts(&self, l: &Value, r: &Value) -> Facts {
        let left = &l.shape;
        let right = &r.shape;
        let (left_above, left_below) = left.sides();
        let (right_above, right_below) = right.sides();
        let sides = |d: &Dimension| (matches_side(&right_above, d), matches_side(&right_below, d));
        let whole = sides(&left.dim);
        let factors = (
            left.above.iter().any(|d| right_above.contains(d)),
            left.above.iter().any(|d| right_below.contains(d)),
        );
        let (numerator, denominator) =
            if factors == (false, false) || left.below.is_empty() && whole != (false, false) {
                whole
            } else {
                factors
            };
        let same_id = |above: bool| {
            l.units.iter().any(|a| {
                a.exponent > 0
                    && r.units
                        .iter()
                        .any(|b| b.id == a.id && (b.exponent > 0) == above)
            })
        };
        let left_unit = l
            .last_component()
            .and_then(|u| self.parser.data.units.get(&u.id));
        let right_unit = r
            .units
            .first()
            .and_then(|u| self.parser.data.units.get(&u.id));
        let size = |factor: &UnitFactor, unit: &CatalogUnit| {
            self.words
                .iter()
                .find(|w| w.token.span == factor.span)
                .and_then(|w| w.alt.adjacent_rank)
                .unwrap_or(unit.size_rank)
        };
        let descending = !l.grouped
            && left_unit.zip(right_unit).is_some_and(|(a, b)| {
                a.dimension == b.dimension
                    && a.standard == b.standard
                    && a.size_rank > b.size_rank
                    && l.last_component()
                        .zip(r.units.first())
                        .is_some_and(|(x, y)| size(x, a) > size(y, b))
            })
            && r.units.first().is_some_and(|f| f.exponent == 1)
            && r.units.iter().skip(1).all(|f| f.exponent < 0);
        Facts {
            left_quantity: l.kind() == Kind::Quantity,
            right_quantity: r.kind() == Kind::Quantity,
            left_plain: l.plain(),
            right_plain: r.plain(),
            left_part: l.part(),
            left_percent: l.kind() == Kind::Percent,
            right_part: r.part(),
            right_fraction: r.fractional_component(),
            left_moment: l.moment(),
            right_moment: r.moment(),
            left_day: l.kind() == Kind::Date,
            right_clock: r.kind() == Kind::Time,
            left_rate: left.rate(),
            divisor_first: matches!(&l.node.kind, Expr::Quantity(n, units) if units.iter().any(|u| u.exponent < 0 && u.span.end <= n.span.start)),
            right_rate: right.rate(),
            right_implied: matches!(&r.node.kind, Expr::Quantity(n, units)
                if units.iter().any(|u| u.span == n.span)),
            right_written: !right.below.is_empty(),
            cancels: left.rate()
                && r.kind() == Kind::Quantity
                && (left_below.contains(&right.dim)
                    || left.dim != right.dim && right.above.iter().any(|d| left_below.contains(d))),
            reverse_cancels: right.rate()
                && l.kind() == Kind::Quantity
                && (right_below.contains(&left.dim)
                    || left.dim != right.dim && left.above.iter().any(|d| right_below.contains(d))),
            counts_right: left.rate()
                && r.kind() == Kind::Quantity
                && left_above.len() == 1
                && left_above.contains(&right.dim),
            numerator,
            denominator,
            exact_above: same_id(true),
            exact_below: same_id(false),
            reverse_numerator: matches_side(&left_above, &right.dim),
            reverse_exact_above: matches!(r.units.as_slice(), [unit] if
                l.units.iter().any(|a| a.exponent > 0 && unit.id == a.id) &&
                !l.units.iter().any(|a| a.exponent < 0 && unit.id == a.id)),
            same: left.dim == right.dim,
            side: !r.plain()
                && self
                    .parser
                    .dimensions
                    .contains(&right.dim.product(&right.dim)),
            descending: descending
                && matches!(
                    l.node.kind,
                    Expr::Quantity(..) | Expr::Binary(Operator::Add, ..)
                ),
            part_available: !l.grouped
                && matches!(l.units.as_slice(), [unit] if unit.exponent == 1)
                && matches!(
                    l.node.kind,
                    Expr::Quantity(..) | Expr::Binary(Operator::Add, ..)
                )
                && left_unit.is_some_and(|u| u.part.is_some()),
        }
    }
    pub fn calendar_unit(&self, id: &str) -> bool {
        self.parser
            .data
            .units
            .get(id)
            .is_some_and(|u| u.calendar_step)
    }
    pub fn attach(
        &mut self,
        mut value: Value,
        units: Vec<UnitFactor>,
        part: bool,
        count: &Fraction,
    ) -> Result<Value> {
        let span = units.iter().fold(value.span(), |s, f| s.union(f.span));
        // An implied numeral belongs to the opening word of a counted
        // name. It does not include a divisor following that name.
        if let Some(first) = units.first() {
            if first.span == value.span() {
                if let Some(text) = first.span.text(&self.query.text)
                    && (!count.is_one()
                        || text
                            .split_once(['\'', '’'])
                            .is_some_and(|(_, rest)| !rest.is_empty()))
                    && let Some(head) = text
                        .split([' ', '\'', '’'])
                        .next()
                        .filter(|s| !s.is_empty())
                {
                    value.node.span.end =
                        first.span.start.saturating_add(head.encode_utf16().count());
                } else {
                    value.node.span = span;
                }
            } else if value.span().start < first.span.start
                && value.span().end > first.span.end
                && let Some(text) = value.span().text(&self.query.text)
                && let Some((head, _)) = text.split_once(' ')
            {
                value.node.span.end = value
                    .span()
                    .start
                    .saturating_add(head.encode_utf16().count());
            }
        }
        if value.kind() == Kind::Angle {
            let shape = self.parser.shape(&units);
            let [unit] = units.as_slice() else {
                return Err(incompatible(span));
            };
            if !shape.stated_angle() || !count.is_one() {
                return Err(incompatible(span));
            }
            let unit = unit.clone();
            value.units = units;
            value.shape = Shape::of(Kind::Angle);
            return value.wrap(|n| Expr::Angle(n, unit, false), span);
        }
        if !value.plain() || value.moment() {
            return Err(incompatible(span));
        }
        if !count.is_one() {
            let Some(n) = value.node.folded() else {
                return Err(incompatible(span));
            };
            value = Value::number(n.mul(count), value.span());
        }
        value.whole_day = matches!(units.as_slice(), [u] if self.calendar_unit(&u.id))
            && value.node.folded().is_some_and(|n| n.is_integer());
        value.shifted = self
            .words
            .iter()
            .any(|w| w.alt.shifted && units.iter().any(|f| f.span == w.token.span));
        value.shape = self.parser.shape(&units);
        if part {
            value.shape.kind = Kind::Part
        }
        value.units = units.clone();
        value.wrap(|n| Expr::Quantity(n, units), span)
    }
    pub fn per_unit(&mut self, mut value: Value, units: Vec<UnitFactor>) -> Result<Value> {
        let span = units.iter().fold(value.span(), |s, f| s.union(f.span));
        if value.moment()
            || value.kind() == Kind::Part
            || units.iter().any(|f| f.exponent > 0)
            || value.shape.point && !matches!(value.node.kind, Expr::Quantity(..))
        {
            return Err(incompatible(span));
        }
        if value.plain() {
            return self.attach(value, units, false, &Fraction::one());
        }
        let shape = self.parser.shape(&units);
        value.shape = value.shape.product(&shape.raised(&integer(-1)), true);
        // Keep a written rate, but allow a cancelled angle to become a number.
        if !value.shape.below.is_empty() {
            value.shape.kind = Kind::Quantity;
        }
        value.units.extend(units.clone());
        if let Expr::Quantity(_, u) | Expr::PerUnit(_, u) = &mut value.node.kind {
            u.extend(units);
            value.node.span = span;
            Ok(value)
        } else {
            value.wrap(|n| Expr::PerUnit(n, units), span)
        }
    }
    pub(crate) fn combined_factors<'b>(
        sides: impl IntoIterator<Item = (&'b Vec<UnitFactor>, i32)>,
    ) -> Option<Vec<UnitFactor>> {
        let mut factors = Vec::<UnitFactor>::new();
        for (side, sign) in sides {
            for unit in side {
                let power = unit.exponent.checked_mul(sign)?;
                if let Some(prior) = factors.iter_mut().find(|f| f.id == unit.id) {
                    prior.exponent = prior.exponent.checked_add(power)?;
                } else {
                    let mut factor = unit.clone();
                    factor.exponent = power;
                    factors.push(factor);
                }
            }
        }
        factors.retain(|f| f.exponent != 0);
        Some(factors)
    }
    /// If each side cancels part of the other, the remaining written
    /// quotient can still measure a later factor. Combine identical units
    /// before cancelling across dimensions.
    fn crossed(
        &self,
        left: &Value,
        right: &Value,
        divide: bool,
    ) -> Option<(Shape, Vec<UnitFactor>)> {
        let (above, below) = if divide {
            (&right.shape.below, &right.shape.above)
        } else {
            (&right.shape.above, &right.shape.below)
        };
        if !left.shape.above.iter().any(|d| below.contains(d))
            || !left.shape.below.iter().any(|d| above.contains(d))
            || left.units.len().saturating_add(right.units.len()) > 16
        {
            return None;
        }
        let factors = Self::combined_factors([
            (&left.units, 1),
            (&right.units, if divide { -1 } else { 1 }),
        ])?;
        let mut written = self.parser.shape(&factors);
        let required = if divide {
            left.shape.dim.product(&right.shape.dim.inverse())
        } else {
            left.shape.dim.product(&right.shape.dim)
        };
        if written.dim != required || written.above.len().saturating_add(written.below.len()) > 8 {
            return None;
        }
        written.hidden = None;
        if required.is_none()
            && !written
                .above
                .iter()
                .chain(&written.below)
                .any(Dimension::is_none)
        {
            written.kind = Kind::Number;
        }
        Some((written, factors))
    }
    pub fn binary(&mut self, operator: Operator, mut l: Value, mut r: Value) -> Result<Value> {
        let span = l.span().union(r.span());
        if l.each || r.each {
            return if operator == Operator::Multiply {
                self.total_each(l, r)
            } else {
                Err(incompatible(span))
            };
        }
        if l.moment() || r.moment() {
            return self.moment_operation(operator, l, r);
        }
        let add = matches!(operator, Operator::Add | Operator::Subtract);
        if operator == Operator::Subtract && (l.shifted || r.shifted) {
            // A shifted clock cannot be an endpoint. Two ordinary
            // written durations may still use the same ambiguous name.
            let written = |value: &Value| {
                let span = value.span();
                self.words.iter().any(|w| {
                    w.alt.unit.is_some()
                        && w.token.span.start >= span.start
                        && w.token.span.end <= span.end
                })
            };
            if (l.shifted_prefix && r.shifted_prefix) || !written(&l) || !written(&r) {
                return Err(incompatible(span));
            }
        }
        if !add
            && (l.shape.point || r.shape.point || l.kind() == Kind::Part || r.kind() == Kind::Part)
        {
            return Err(incompatible(span));
        }
        if add && r.kind() == Kind::Percent && l.kind() != Kind::Percent {
            if l.weight.saturating_mul(2) > 4096 {
                return Err(error(Reason::TooComplex, span));
            }
            if l.shape.point {
                return Err(incompatible(span));
            }
            r = self.binary(Operator::Multiply, r, l.clone())?;
        }
        // A written rate can have cancelling dimensions. That does not
        // give it the same meaning as an angle in a sum.
        if add
            && (l.shape.measured_rate() && r.shape.stated_angle()
                || r.shape.measured_rate() && l.shape.stated_angle())
        {
            return Err(incompatible(span));
        }
        self.adjust_angles(operator, &mut l, &mut r)?;
        let mut crossed = None;
        let shape = match operator {
            Operator::Add | Operator::Subtract => {
                if l.shape.dim != r.shape.dim {
                    return Err(incompatible(span));
                }
                if l.kind() == Kind::Part || r.kind() == Kind::Part {
                    let (piece, whole) = if l.kind() == Kind::Part {
                        (&l, &r)
                    } else {
                        (&r, &l)
                    };
                    if whole.plain() || whole.shape.rate() {
                        return Err(incompatible(span));
                    }
                    if whole.kind() == Kind::Angle {
                        Shape::quantity(piece.shape.dim.clone())
                    } else {
                        whole.shape.clone()
                    }
                } else if l.kind() == Kind::Angle {
                    r.shape.clone()
                } else if l.kind() == Kind::Percent && r.kind() != Kind::Percent {
                    Shape::default()
                } else {
                    l.shape.clone()
                }
            }
            Operator::Power => {
                if !r.plain() {
                    return Err(incompatible(span));
                }
                if l.plain() {
                    Shape::default()
                } else {
                    l.shape
                        .raised(&r.node.folded().ok_or_else(|| incompatible(span))?)
                }
            }
            Operator::Multiply | Operator::Divide => {
                if let Some((shape, factors)) = self.crossed(&l, &r, operator == Operator::Divide) {
                    crossed = Some(factors);
                    shape
                } else if r.plain()
                    && (l.kind() == Kind::Angle || l.kind() == Kind::Quantity && r.units.is_empty())
                {
                    // Scaling a written quotient cannot cancel its units.
                    l.shape.clone()
                } else if r.kind() == Kind::Angle && l.plain() && operator == Operator::Multiply {
                    r.shape.clone()
                } else {
                    l.shape.product(&r.shape, operator == Operator::Divide)
                }
            }
        };
        let mut units = l.units;
        if let Some(factors) = crossed {
            units = factors;
        } else if !add && operator != Operator::Power {
            if operator == Operator::Divide {
                units.extend(r.units.into_iter().map(|mut f| {
                    f.exponent = f.exponent.saturating_neg();
                    f
                }));
            } else {
                // A product may cancel across the two operands. Keep quotients
                // written within one operand intact until the other side is known.
                let mut positive = Vec::new();
                for factor in r.units {
                    let dim = self.parser.data.units.get(&factor.id).map(|u| &u.dimension);
                    let matching = |a: &UnitFactor| {
                        a.exponent == factor.exponent.saturating_neg()
                            && self.parser.data.units.get(&a.id).map(|u| &u.dimension) == dim
                    };
                    if let Some(i) = units
                        .iter()
                        .position(|a| a.id == factor.id && matching(a))
                        .or_else(|| units.iter().position(matching))
                    {
                        units.remove(i);
                    } else {
                        positive.push(factor)
                    }
                }
                units.extend(positive);
            }
        }
        let whole_day = if operator == Operator::Multiply {
            l.whole_day && r.node.folded().is_some_and(|v| v.is_integer())
                || r.whole_day && l.node.folded().is_some_and(|v| v.is_integer())
        } else {
            add && l.whole_day && r.whole_day
        };
        let mut result = Value::new(Expr::Binary(operator, l.node, r.node), span, shape)
            .sized(l.height.max(r.height), l.weight.saturating_add(r.weight))?;
        result.units = units;
        result.whole_day = whole_day;
        Ok(result)
    }
    /// A distributive suffix supplies a denominator from the other operand.
    pub fn total_each(&mut self, left: Value, right: Value) -> Result<Value> {
        let (mut amount, count) = if left.each {
            (left, right)
        } else {
            (right, left)
        };
        if count.each
            || amount.units.iter().any(|f| {
                self.parser
                    .data
                    .units
                    .get(&f.id)
                    .is_some_and(|u| u.dimension == count.shape.dim)
            })
        {
            return Err(incompatible(
                amount.span().union(count.span()).union(self.previous()),
            ));
        }
        amount.each = false;
        self.total(count, amount)
    }
    fn total(&mut self, count: Value, mut amount: Value) -> Result<Value> {
        if count.plain() {
            return self.binary(Operator::Multiply, count, amount);
        }
        let span = count.span().union(amount.span());
        let below = Self::combined_factors([(&count.units, -1)])
            .ok_or_else(|| error(Reason::TooComplex, span))?;
        if below.is_empty() || count.units.iter().any(|u| u.exponent < 0) {
            return Err(incompatible(span));
        }
        let original = amount.shape.clone();
        let keep_amount = amount.kind() != Kind::Angle;
        amount = self.per_unit(amount, below)?;
        let mut total = self.binary(Operator::Multiply, count, amount)?;
        if keep_amount {
            total.shape = original;
        }
        Ok(total)
    }

    pub fn apply(&mut self, action: Action, mut left: Value, mut right: Value) -> Result<Value> {
        use Action::*;
        let span = left.span().union(right.span());
        if left.each || right.each {
            return Err(incompatible(span));
        }
        let operator = match action {
            Skip => return Err(error(Reason::MissingOperator, right.span())),
            Reject => return Err(incompatible(span)),
            Add => Operator::Add,
            Subtract => Operator::Subtract,
            ReverseAdd => return self.binary(Operator::Add, right, left),
            ReverseSubtract => return self.binary(Operator::Subtract, right, left),
            Divide => Operator::Divide,
            ReverseDivide => return self.binary(Operator::Divide, right, left),
            Multiply | ApplyLeftRate | ApplyRightRate | ApplyRate | CancelDivisor => {
                Operator::Multiply
            }
            Choose if right.kind() == Kind::Percent || left.kind() == Kind::Percent => {
                return Err(incompatible(span));
            }
            Choose | Modulo => {
                return self.call(
                    if action == Choose {
                        Function::Combinations
                    } else {
                        Function::Modulo
                    },
                    vec![left, right],
                    span,
                    span,
                );
            }
            UnitPrice => return self.total(left, right),
            Join => {
                if left.kind() == Kind::Part && right.kind() == Kind::Part {
                    return Err(incompatible(span));
                }
                let below = right.units.split_off(1.min(right.units.len()));
                if let Expr::Quantity(_, units) = &mut right.node.kind {
                    units.truncate(1)
                }
                right.shape = self.parser.shape(&right.units);
                let tail = right.units.pop();
                let mut sum = self.binary(Operator::Add, left, right)?;
                return if below.is_empty() {
                    // A following smaller amount must descend from the
                    // last unit. A divisor instead applies to the sum,
                    // which takes its unit from the first amount.
                    sum.mixed_tail = tail.map(Box::new);
                    Ok(sum)
                } else {
                    self.per_unit(sum, below)
                };
            }
            Smaller | FractionalPart => {
                let unit = left.last_component().ok_or_else(|| incompatible(span))?;
                let id = if action == Smaller {
                    self.parser
                        .data
                        .units
                        .get(&unit.id)
                        .and_then(|u| u.part.as_ref())
                        .ok_or_else(|| incompatible(span))?
                } else {
                    &unit.id
                };
                let factor = UnitFactor::new(id, 1, right.span());
                right = self.attach(right, vec![factor], false, &Fraction::one())?;
                return self.apply(Join, left, right);
            }
            EqualSides => {
                if !left.grouped {
                    left = self.attach(left, right.units.clone(), false, &Fraction::one())?
                }
                Operator::Multiply
            }
            Decrease | Increase | ReverseDecrease | ReverseIncrease => {
                if matches!(action, Decrease | Increase) {
                    std::mem::swap(&mut left, &mut right)
                }
                let sign = if matches!(action, Decrease | ReverseDecrease) {
                    Operator::Subtract
                } else {
                    Operator::Add
                };
                return self.adjust(sign, left, right);
            }
            Range => return self.range(left, right),
            CombineMoment => return self.combine_moment(left, right),
        };
        self.binary(operator, left, right)
    }
}
