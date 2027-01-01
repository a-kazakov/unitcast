//! Select the unit of an open angle before evaluation. A function can
//! either retain that unit or use the number alone in further arithmetic.
use crate::{algebra::*, grammar::Reader, search::Result, *};
use Function::*;
use unitcast_number::{CheckedDiv, One, integer};

fn returns_angle(f: Function) -> bool {
    matches!(
        f,
        ArcSine | ArcCosine | ArcTangent | ArcCotangent | ArcSecant | ArcCosecant | Argument
    )
}

fn written_unit(node: &Node) -> Option<&str> {
    match &node.kind {
        Expr::Quantity(_, u) | Expr::Convert(_, Target::Unit(u), false) if u.len() == 1 => {
            u.first().map(|f| f.id.as_str())
        }
        Expr::Negate(x) => written_unit(x),
        Expr::Binary(_, l, r) => written_unit(l).or_else(|| written_unit(r)),
        _ => None,
    }
}

fn same_dimension(f: Function) -> bool {
    matches!(
        f,
        Absolute
            | Re
            | Im
            | Conjugate
            | Truncate
            | Floor
            | Ceiling
            | Round
            | Average
            | Median
            | Sum
            | Minimum
            | Maximum
            | StandardDeviation
            | Hypotenuse
            | Modulo
    )
}

impl Parser {
    fn ranked_angles(&self, q: &Query) -> Vec<&str> {
        let mut ids: Vec<_> = self.data.angles.iter().enumerate().collect();
        let rank = |(i, id): &(usize, &String)| {
            score(Some(*i), q.uses(&Reading::Unit(UnitReading::single(id))))
        };
        ids.sort_by(|a, b| rank(b).total_cmp(&rank(a)));
        ids.into_iter().map(|(_, id)| id.as_str()).collect()
    }

    fn same_size(&self, left: &str, right: &str) -> bool {
        let units = &self.data.units;
        left == right
            || units
                .get(left)
                .zip(units.get(right))
                .is_some_and(|(a, b)| a.angle_group.is_some() && a.angle_group == b.angle_group)
    }

    /// Search probes may put different units on the same inverse
    /// function. Only open factors of the winning tree have a menu.
    pub(crate) fn add_angle_menus(&self, q: &Query, parsed: &mut Parsed) {
        let mut stack = vec![&parsed.tree];
        let mut visited = std::collections::BTreeSet::new();
        while let Some(node) = stack.pop() {
            stack.extend(node.parts().into_iter().rev());
            let (Expr::Quantity(_, units) | Expr::Convert(_, Target::Unit(units), _)) = &node.kind
            else {
                continue;
            };
            for unit in units
                .iter()
                .filter(|unit| unit.open && visited.insert(unit.span))
            {
                let mut seen = vec![unit.id.as_str()];
                let mut options = Vec::new();
                for key in self.ranked_angles(q) {
                    if key == unit.id || !seen.iter().any(|prev| self.same_size(prev, key)) {
                        seen.push(key);
                        options.push(Reading::Unit(UnitReading::single(key)));
                    }
                }
                if options.len() > 1 {
                    parsed.ambiguous_words.push(AmbiguousWord {
                        span: unit.span,
                        selected: Reading::Unit(UnitReading::single(&unit.id)),
                        options,
                    });
                }
            }
        }
    }
}

impl Reader<'_> {
    fn circular(&self, node: &Node) -> bool {
        match &node.kind {
            Expr::Constant(c) => self
                .parser
                .data
                .constants
                .iter()
                .any(|v| v.constant == *c && v.circular),
            Expr::Negate(a) => self.circular(a),
            Expr::Binary(_, a, b) => self.circular(a) || self.circular(b),
            _ => false,
        }
    }

    fn preferred_angle(
        &self,
        span: Span,
        beside: Option<&str>,
        exclude: &[&str],
        circular: bool,
    ) -> String {
        let ranked = self.parser.ranked_angles(self.query);
        let choice = |list: &[ReadingChoice]| {
            let reading = &list.iter().find(|c| c.span == span)?.reading;
            ranked
                .iter()
                .copied()
                .find(|id| *reading == Reading::Unit(UnitReading::single(id)))
        };
        if let Some(id) = choice(&self.query.choices) {
            return id.into();
        }
        if circular {
            return self.parser.data.circular.clone();
        }
        beside
            .filter(|id| ranked.contains(id))
            .into_iter()
            .chain(choice(&self.query.seen))
            .chain(ranked.iter().copied())
            .find(|id| {
                exclude
                    .iter()
                    .all(|avoid| !self.parser.same_size(id, avoid))
            })
            .or_else(|| ranked.first().copied())
            .unwrap_or_default()
            .into()
    }

    pub fn open_angle(
        &mut self,
        v: &mut Value,
        span: Span,
        beside: Option<&str>,
        exclude: &[&str],
    ) -> Result<()> {
        let id = self.preferred_angle(span, beside, exclude, self.circular(&v.node));
        let mut unit = UnitFactor::new(&id, 1, span);
        unit.open = true;
        let old = std::mem::replace(v, Value::number(Fraction::one(), span));
        *v = if old.kind() == Kind::Percent {
            let quantity = self.attach(
                Value::number(Fraction::one(), old.span()),
                vec![unit],
                false,
                &Fraction::one(),
            )?;
            self.binary(Operator::Multiply, old, quantity)?
        } else {
            self.attach(old, vec![unit], false, &Fraction::one())?
        };
        Ok(())
    }

    pub fn numeric(&mut self, v: &mut Value, circular: bool) -> Result<()> {
        if v.kind() != Kind::Angle {
            return Ok(());
        }
        if v.weight >= 4096 {
            return Err(error(Reason::TooComplex, v.span()));
        }
        self.state_unit(&mut v.node, circular, true, None);
        v.shape = Shape::default();
        v.units.clear();
        Ok(())
    }

    fn state_unit(
        &mut self,
        node: &mut Node,
        circular: bool,
        count_only: bool,
        beside: Option<&str>,
    ) {
        let span = node.span;
        match &mut node.kind {
            Expr::Convert(_, Target::Unit(_) | Target::Units(_), numeric) => *numeric |= count_only,
            Expr::Negate(v) | Expr::PerUnit(v, _) => {
                self.state_unit(v, circular, count_only, beside)
            }
            Expr::Binary(_, l, r) => {
                self.state_unit(l, circular, count_only, beside);
                self.state_unit(r, circular, count_only, beside);
            }
            Expr::Call(function, args, _) if same_dimension(*function) => {
                for arg in args {
                    self.state_unit(arg, circular, count_only, beside);
                }
            }
            Expr::Call(function, _, unit) if returns_angle(*function) => {
                let name = unit.as_ref().map_or(span, |u| u.span);
                let id = self.preferred_angle(name, beside, &[], circular);
                let mut chosen = UnitFactor::new(&id, 1, name);
                chosen.open = true;
                let old = std::mem::replace(node, Node::number(Fraction::one(), span));
                *node = Node::new(
                    Expr::Convert(Box::new(old), Target::Unit(vec![chosen]), count_only),
                    span,
                )
            }
            _ => {}
        }
    }

    fn alike(&mut self, values: &mut [&mut Value]) -> Result<()> {
        if values
            .iter()
            .any(|a| a.angle() && a.kind() == Kind::Quantity)
        {
            let unit = values
                .iter()
                .find_map(|v| written_unit(&v.node))
                .map(str::to_owned);
            for v in values.iter_mut().filter(|v| v.plain()) {
                let end = v.span().end;
                self.open_angle(v, Span { start: end, end }, unit.as_deref(), &[])?;
            }
        } else if values.iter().any(|v| v.plain()) {
            let circle = values.iter().any(|v| v.plain() && self.circular(&v.node));
            for v in values {
                self.numeric(v, circle)?
            }
        }
        Ok(())
    }

    pub fn adjust_angles(
        &mut self,
        operator: Operator,
        l: &mut Value,
        r: &mut Value,
    ) -> Result<()> {
        if matches!(operator, Operator::Add | Operator::Subtract) {
            return self.alike(&mut [l, r]);
        }
        let a = l.kind() == Kind::Angle;
        let b = r.kind() == Kind::Angle;
        if !a && !b {
            return Ok(());
        }
        let lc = l.plain() && self.circular(&l.node);
        let rc = r.plain() && self.circular(&r.node);
        let keep = match operator {
            Operator::Multiply => a != b && !lc && !rc,
            Operator::Divide if a => !rc,
            Operator::Divide => !l.plain(),
            _ => false,
        };
        if !keep {
            self.numeric(l, rc)?;
            self.numeric(r, lc)?;
        }
        Ok(())
    }

    pub fn call(
        &mut self,
        function: Function,
        mut args: Vec<Value>,
        span: Span,
        name: Span,
    ) -> Result<Value> {
        if args.is_empty() || function.arity().is_some_and(|n| args.len() != n) {
            return Err(error(Reason::Syntax, span));
        }
        if args
            .iter()
            .any(|a| a.each || a.moment() || a.kind() == Kind::Part)
        {
            return Err(incompatible(span));
        }
        match function {
            Sine | Cosine | Tangent | Cotangent | Secant | Cosecant => {
                let a = args.first_mut().ok_or_else(|| incompatible(span))?;
                if a.plain() {
                    self.open_angle(a, name, None, &[])?
                }
            }
            Truncate | Floor | Ceiling | Round => {
                for v in args.iter_mut().filter(|v| !v.plain()) {
                    let beside = written_unit(&v.node).map(str::to_owned);
                    self.state_unit(&mut v.node, false, false, beside.as_deref());
                }
            }
            _ if same_dimension(function) || function == Variance => {
                self.alike(&mut args.iter_mut().collect::<Vec<_>>())?
            }
            _ => {
                for v in &mut args {
                    self.numeric(v, false)?
                }
            }
        }
        let mut angle = None;
        let first = args.first().ok_or_else(|| incompatible(span))?;
        let shape = match function {
            SquareRoot | CubeRoot | Power | AnyRoot => {
                if first.shape.point || args.get(1).is_some_and(|exponent| !exponent.plain()) {
                    return Err(incompatible(span));
                }
                let shape = first.shape.clone();
                if shape.kind == Kind::Number {
                    Shape::default()
                } else {
                    let power = match function {
                        SquareRoot => integer(2),
                        CubeRoot => integer(3),
                        _ => args
                            .get(1)
                            .filter(|a| a.plain())
                            .and_then(|a| a.node.folded())
                            .ok_or_else(|| incompatible(span))?,
                    };
                    let raised = if function == Power {
                        power
                    } else {
                        Fraction::one()
                            .checked_div(&power)
                            .ok_or_else(|| incompatible(span))?
                    };
                    shape.raised(&raised)
                }
            }
            _ if same_dimension(function) || function == Variance => {
                if args.iter().any(|v| v.shape.dim != first.shape.dim) {
                    return Err(incompatible(span));
                }
                let v = if args.iter().all(|a| a.kind() == first.kind()) {
                    first
                } else if args.iter().any(Value::plain) {
                    args.iter().find(|a| a.plain()).unwrap_or(first)
                } else {
                    args.iter()
                        .find(|a| a.kind() != Kind::Angle)
                        .unwrap_or(first)
                };
                if function == Variance && !v.plain() {
                    v.shape.raised(&integer(2))
                } else {
                    v.shape.clone()
                }
            }
            _ => {
                if args.iter().any(|v| !v.shape.dim.is_none()) {
                    return Err(incompatible(span));
                }
                if returns_angle(function) {
                    let id = self.preferred_angle(name, None, &[], false);
                    angle = Some(UnitFactor::new(&id, 1, name));
                    Shape::of(Kind::Angle)
                } else {
                    Shape::default()
                }
            }
        };
        let weight = args.iter().map(|a| a.weight).sum();
        let height = args.iter().map(|a| a.height).max().unwrap_or_default();
        let v = Value::new(
            Expr::Call(function, args.into_iter().map(|v| *v.node).collect(), angle),
            span,
            shape,
        )
        .sized(height, weight)?;
        Ok(v)
    }
}
