//! State confined to one query. Only a successfully evaluated reading can
//! contribute to the list of answers or to the next history entry.
use super::*;
use crate::preferences::{code, signed};
use crate::render::Render;
use std::collections::BTreeSet;
use unitcast_catalog::{key, single_id};
use unitcast_converter::{Expression, Measured, Preferences};
use unitcast_evaluator::{Amount, Evaluation, Evaluator, Reason as Failure, factors};
use unitcast_parser::{
    AmbiguousWord, Analysis, Expr, Node, ParseError, Parsed, Query, Reading, Target, Tree,
    UnitFactor,
};

impl From<Failure> for Reason {
    fn from(e: Failure) -> Self {
        match e {
            Failure::Undefined => Self::Undefined,
            Failure::OutOfDomain => Self::OutOfDomain,
            Failure::TooLarge => Self::TooLarge,
            Failure::MissingRate => Self::MissingRate,
            Failure::TooComplex => Self::TooComplex,
        }
    }
}

pub(crate) struct Session<'a> {
    pub engine: &'a Engine,
    pub q: &'a Query,
    pub request: &'a Request,
    pub parsed: &'a Parsed,
    pub analysis: &'a Analysis<'a>,
    pub eval: Evaluator<'a>,
    pub source: Vec<&'a AmbiguousWord>,
    pub target: Vec<&'a AmbiguousWord>,
}

pub(crate) fn measured<'a>(eval: &'a Evaluator<'_>, amount: &'a Amount) -> Measured<'a> {
    Measured {
        conversion: &eval.conversion,
        value: &amount.value,
        dimension: &amount.dimension,
        unit: amount.unit(),
    }
}

/// The value of a query, if it has the form that the query asks for.
pub(crate) fn evaluate(eval: &Evaluator<'_>, tree: &Tree) -> Result<Evaluation, Error> {
    let error = |reason: Failure, span| Error {
        reason: reason.into(),
        span,
    };
    let value = eval
        .evaluate(&tree.value)
        .map_err(|e| error(e.reason, e.span))?;
    let shown = match (&value, &tree.target) {
        (_, None)
        | (Evaluation::PointInTime(_), Some(Target::Date | Target::Time | Target::Timestamp)) => {
            Ok(())
        }
        (Evaluation::Amount(a), Some(target)) => measured(eval, a)
            .number_for(target)
            .map(drop)
            .map_err(Failure::from),
        _ => Err(Failure::OutOfDomain),
    };
    shown.map_err(|reason| error(reason, tree.span))?;
    Ok(value)
}

/// Of all readings, the one that is answered. If none can be calculated, the best of the grammar.
pub(crate) fn calculable(
    analysis: &Analysis<'_>,
    eval: &Evaluator<'_>,
) -> Result<Parsed, ParseError> {
    analysis.read_matching(|tree| evaluate(eval, tree).is_ok())
}

pub(crate) fn target_units(tree: &Tree) -> impl Iterator<Item = &[UnitFactor]> {
    tree.target
        .iter()
        .flat_map(Target::units)
        .map(Vec::as_slice)
}

pub(crate) fn written(tree: &Tree) -> Vec<&[UnitFactor]> {
    let mut units = operands(&tree.value);
    units.extend(target_units(tree));
    units
}

fn operands(tree: &Node) -> Vec<&[UnitFactor]> {
    let mut units = vec![];
    let mut stack = vec![(tree, false)];
    while let Some((node, ready)) = stack.pop() {
        if ready {
            match &node.kind {
                Expr::Quantity(_, u) | Expr::PerUnit(_, u) => units.push(u.as_slice()),
                Expr::Angle(_, u, _) => units.push(std::slice::from_ref(u)),
                _ => {}
            }
        } else {
            stack.push((node, true));
            stack.extend(node.parts().into_iter().rev().map(|n| (n, false)));
        }
    }
    units
}

fn in_target(tree: &Tree, span: Span) -> bool {
    if tree.destination().is_some_and(|z| z.source == Some(span)) {
        return true;
    }
    let overlaps = |a: Span, b: Span| a.start < b.end && b.start < a.end;
    target_units(tree)
        .flatten()
        .any(|f| !overlaps(f.span, tree.value.span) && overlaps(f.span, span))
}

impl Engine {
    /// All timestamps, time-zone rules and stored preferences come from the
    /// request. An engine can be shared between independent UI sessions.
    pub fn answer(&self, text: &str, r: &Request) -> Response {
        let span = Span {
            start: 0,
            end: text.encode_utf16().count(),
        };
        if span.end > 20_000 {
            return Response::failure(Reason::TooComplex, span);
        }
        std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| self.read(text, r).0))
            .unwrap_or_else(|_| Response::failure(Reason::Internal, span))
    }

    pub(crate) fn evaluator<'a>(&'a self, r: &'a Request) -> Evaluator<'a> {
        let here = self.parser.data.zones.name_of(&r.zone);
        Evaluator::new(&self.catalog, &r.rates.values, here, r.zones.as_ref())
            .with_cancellation(r.cancelled.as_deref())
    }

    /// The response to a text and what it means.
    pub(crate) fn read(&self, text: &str, r: &Request) -> (Response, Option<Tree>) {
        let (q, mut prefs) = self.settings(text, r);
        let stopped = || q.is_cancelled();
        let interrupted = || {
            let span = Span {
                start: 0,
                end: text.encode_utf16().count(),
            };
            (Response::failure(Reason::TooComplex, span), None)
        };
        if stopped() {
            return interrupted();
        }

        let eval = self.evaluator(r);
        let parsed = self.parser.analyze(&q).and_then(|analysis| {
            let parsed = calculable(&analysis, &eval)?;
            Ok((analysis, parsed))
        });
        if stopped() {
            return interrupted();
        }
        self.versions(&q, &mut prefs);
        if stopped() {
            return interrupted();
        }
        let (analysis, parsed) = match parsed {
            Ok(p) => p,
            Err(e) => {
                let mut response = Response::failure(e.reason.into(), e.span);
                response.buttons = self.buttons(&q, &prefs, r, None, None, &response);
                return if stopped() {
                    interrupted()
                } else {
                    (response, None)
                };
            }
        };
        let mut parsed = parsed;
        let result = evaluate(&eval, &parsed.tree);
        // When a unit is written twice around its number, the explicit
        // spelling can already have resolved its generic suffix.
        let used_spans = written(&parsed.tree)
            .into_iter()
            .flatten()
            .map(|f| f.span)
            .collect::<BTreeSet<_>>();
        parsed.ambiguous_words.retain(|w| {
            !matches!(&w.selected, Reading::Unit(u) if u.factors.iter().any(|(id,_)|self.catalog.unit(id).is_some_and(|u|u.arbitrary_zero))) || used_spans.contains(&w.span)
        });
        let (target, source) = parsed
            .ambiguous_words
            .iter()
            .partition(|w| in_target(&parsed.tree, w.span));
        let session = Session {
            engine: self,
            q: &q,
            request: r,
            parsed: &parsed,
            analysis: &analysis,
            eval,
            source,
            target,
        };

        if stopped() {
            return interrupted();
        }
        let mut response = match &result {
            Ok(value) => session.success(value, &prefs),
            Err(e) => Response {
                parsed: Some(session.line(&parsed.tree)),
                menus: session.menus(None, &[]),
                ..Response::failure(e.reason, e.span)
            },
        };
        if stopped() {
            return interrupted();
        }
        response.buttons = self.buttons(
            &q,
            &prefs,
            r,
            Some(&parsed.tree),
            result.as_ref().ok(),
            &response,
        );
        if stopped() {
            interrupted()
        } else {
            (response, Some(parsed.tree.clone()))
        }
    }
}

impl Session<'_> {
    fn inputs(&self, many: bool) -> Vec<Expression> {
        let tree = &self.parsed.tree;
        let units = if many {
            operands(&tree.value)
        } else {
            written(tree)
        };
        units
            .into_iter()
            .filter(|u| {
                u.iter()
                    .all(|f| !f.open || self.q.choices.iter().any(|c| c.span == f.span))
            })
            .map(factors)
            .collect()
    }

    fn used(&self, inputs: &[Expression], many: bool) -> Vec<String> {
        let mut units = inputs.iter().map(|u| key(u)).collect::<Vec<_>>();
        if !many && let Some(Target::Units(us)) = &self.parsed.tree.target {
            units.extend(
                self.engine
                    .unit_keys(&us.iter().map(|u| factors(u)).collect::<Vec<_>>()),
            );
        }
        for w in &self.source {
            if matches!(w.selected, Reading::Zone(_))
                && !self
                    .q
                    .choices
                    .iter()
                    .any(|c| c.span == w.span && c.reading == w.selected)
            {
                continue;
            }
            units.extend(signed(&w.selected))
        }
        let mut seen = BTreeSet::new();
        units.retain(|k| seen.insert(k.clone()));
        units
    }

    fn success(&self, result: &Evaluation, prefs: &Preferences) -> Response {
        let tree = &self.parsed.tree;
        let targets = self.targets();
        let many = targets.len() > 1;
        let inputs = self.inputs(many);
        let mut line = self.line(tree);
        let names = self.variable_names(&targets);
        for word in &names {
            line = self.rename(&line, word);
        }
        let answers = if many {
            self.alternatives(&targets, &inputs, prefs)
        } else {
            Render::new(self.engine, self.request, tree, &inputs)
                .forms(result, &self.q.text, &self.eval, prefs)
                .unwrap_or_default()
        };
        if answers.is_empty() {
            return Response {
                parsed: Some(line),
                menus: self.menus(None, &[]),
                ..Response::failure(Reason::OutOfDomain, tree.span)
            };
        }
        Response {
            menus: self.menus(Some(&line), &names),
            parsed: Some(line),
            answers,
            many_targets: many,
            units: self.used(&inputs, many),
            uses_rates: inputs.iter().flatten().any(|(id, _)| {
                single_id(id)
                    .and_then(|id| self.engine.catalog.unit(id))
                    .is_some_and(|u| u.scale.currency.is_some())
            }),
            languages: self.parsed.languages.iter().cloned().collect(),
            readings: self
                .parsed
                .ambiguous_words
                .iter()
                .map(|w| Pick {
                    start: w.span.start,
                    end: w.span.end,
                    reading: code(&w.selected),
                    default: true,
                })
                .collect(),
            ..Response::default()
        }
    }
}
