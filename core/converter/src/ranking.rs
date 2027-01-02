use super::*;
use crate::families::{Family, Uses, single};
use std::ops::{Mul, Sub};
use unitcast_catalog::{Catalog, Conversion, Turning, key, policy};
use unitcast_number::{CheckedDiv, One, Precision, Signed, ToPrimitive};
use unitcast_parser::score;

/// A ratio can have the same physical dimension as a named quantity.
/// Only suggest an angular destination for a source with a turning convention.
pub fn may_suggest(c: &Catalog, source: Option<&[Factor]>, target: &[Factor]) -> bool {
    c.turning(target) != Some(Turning::Angle) || source.and_then(|u| c.turning(u)).is_some()
}

struct Place {
    form: Form,
    position: Option<usize>,
    system: Option<usize>,
}

struct Candidate {
    form: Form,
    fits: bool,
    base: f64,
    readability: f64,
    scale: Scale,
    shifted: bool,
}
/// Units with a fixed ratio: what they measure, their currencies and their zero.
type Scale = (Dimension, BTreeSet<(String, i32)>, Fraction);
impl Candidate {
    fn score(&self) -> f64 {
        self.base
            + self.readability
            + if self.shifted {
                policy::DECIMAL_SHIFT.ln()
            } else {
                0.
            }
    }
    fn within_group(&self) -> f64 {
        self.base + self.readability * (policy::WITHIN_GROUP_POWER / policy::READABILITY_POWER)
    }
}

struct Ranking<'a> {
    catalog: &'a Catalog,
    families: &'a Families,
    conversion: Conversion<'a>,
    amount: &'a Amount,
    prefs: &'a Preferences,
    uses: Uses,
    source: Option<Form>,
    calculated: Vec<Form>,
}

impl Families {
    pub fn rank(
        &self,
        c: &Catalog,
        rates: &BTreeMap<String, Fraction>,
        amount: &Amount,
        prefs: &Preferences,
        count: usize,
    ) -> Vec<Row> {
        let source = amount
            .source
            .as_ref()
            .and_then(|s| Form::from(c, vec![s.clone()]));
        let named = source.as_ref().and_then(|form| {
            let [(a, 1), (b, 1)] = form.first() else {
                return None;
            };
            let names = [format!("{a}-{b}"), format!("{b}-{a}")];
            self.family(Some(form), &amount.dimension)?
                .members()
                .find(|m| m.simple() && m.dimension == form.dimension && names.contains(&m.key))
        });
        let source = named.cloned().or(source);
        let mut calculated = vec![];
        if !amount.written {
            let factors = amount.inputs.iter().flatten().collect::<Vec<_>>();
            if let Some(form) = &source
                && amount
                    .source
                    .iter()
                    .flatten()
                    .all(|(id, _)| factors.iter().any(|(k, _)| id == k))
            {
                calculated.push(form.clone());
            }
            calculated.extend(
                amount
                    .inputs
                    .iter()
                    .filter_map(|u| Form::from(c, vec![u.clone()]))
                    .filter(|f| {
                        f.dimension == amount.dimension
                            && !f
                                .first()
                                .iter()
                                .any(|(k, _)| factors.iter().any(|(id, n)| id == k && *n < 0))
                    }),
            );
            calculated.extend(source.iter().cloned());
            let mut keys = BTreeSet::new();
            calculated.retain(|f| keys.insert(f.key.clone()));
        }
        let rank = Ranking {
            catalog: c,
            families: self,
            conversion: c.conversion(rates),
            amount,
            prefs,
            uses: Uses::new(self, c, prefs, false),
            source,
            calculated,
        };
        rank.rows(count)
    }
}

impl Ranking<'_> {
    fn places(&self, family: &Family, old: Option<&Form>) -> Vec<Place> {
        let mut places = vec![];
        for (i, column) in family.columns.iter().enumerate() {
            let system = (i < 2).then_some(i);
            let local;
            let items = if system.is_none() {
                local = Families::local(self.catalog, column.clone(), self.prefs);
                &local
            } else {
                column
            };
            for (n, item) in items.iter().enumerate() {
                places.push(Place {
                    form: self.families.version(self.catalog, item, self.prefs),
                    position: Some(n),
                    system,
                });
            }
        }
        let mut known = self.prefs.local.clone();
        known.extend(places.iter().map(|p| p.form.key.clone()));
        for item in old
            .into_iter()
            .chain(&self.uses.forms)
            .chain(&self.calculated)
        {
            if known.contains(&item.key) || item.dimension.0.is_empty() {
                continue;
            }
            let belongs = self
                .families
                .family(Some(item), &item.dimension)
                .is_some_and(|f| std::ptr::eq(family, f));
            let readable = item.simple()
                || !family.members().any(Form::simple)
                || family.members().any(|m| m.shape() == item.shape());
            if belongs && readable {
                known.insert(item.key.clone());
                places.push(Place {
                    form: item.clone(),
                    position: None,
                    system: self.families.system(item),
                });
            }
        }
        places.sort_by_key(|p| !old.is_some_and(|o| o.key == p.form.key));
        places
    }

    fn number(&self, form: &Form) -> Option<Row> {
        let source = self.source.as_ref().map_or(&[][..], Form::first);
        let expr = form.first();
        let value = self
            .amount
            .value
            .clone()
            .mul(self.conversion.turn_factor(source, expr)?);
        if form.units.len() > 1 {
            return split(&self.conversion, &value, &form.units, |_, n| {
                Precision::Quantity.round(n)
            });
        }
        let factor = self.conversion.factor_of(expr)?;
        let value = if form.dimension == self.amount.dimension {
            value.sub(self.conversion.zero_of(expr))
        } else {
            Fraction::one().checked_div(&value)?
        }
        .checked_div(&factor)?;
        Some(Row {
            key: key(expr),
            negative: value.is_negative(),
            parts: vec![Part {
                unit: expr.to_vec(),
                value,
            }],
            rounded: false,
            unrounded: vec![],
        })
    }

    fn scale(&self, form: &Form) -> Scale {
        let currencies = form.first().iter().filter_map(|(k, n)| {
            let unit = self.catalog.unit(single(k))?;
            Some((unit.scale.currency.clone()?, *n))
        });
        let zero = self.conversion.zero_of(form.first());
        (form.dimension.clone(), currencies.collect(), zero)
    }

    fn ratio(&self, a: &Form, b: &Form) -> Option<Fraction> {
        if a.units.len() != 1 || b.units.len() != 1 || self.scale(a) != self.scale(b) {
            return None;
        }
        self.conversion
            .factor_of(a.first())?
            .checked_div(&self.conversion.factor_of(b.first())?)
    }
    /// Whether every number of `b` has only a different decimal point from that of `a`.
    fn shifted(&self, a: &Form, b: &Form) -> bool {
        fn power(s: &str) -> bool {
            s.strip_prefix('1')
                .is_some_and(|s| s.bytes().all(|b| b == b'0'))
        }
        b.units.iter().all(|unit| {
            Form::from(self.catalog, vec![unit.clone()])
                .and_then(|b| self.ratio(a, &b))
                .is_some_and(|r| power(&r.numer().to_string()) && power(&r.denom().to_string()))
        })
    }

    fn candidate(&self, p: Place, form: Form, old: Option<&Form>) -> Candidate {
        let fits = old.and_then(|f| self.families.system(f)).is_none_or(|s| {
            if self.amount.written {
                p.system.is_some_and(|x| x != s)
            } else {
                p.system == Some(s)
            }
        });
        let order = self
            .calculated
            .iter()
            .position(|c| c.key == form.key || self.ratio(c, &form).is_some_and(|n| n.is_one()));
        let n = self
            .number(&form)
            .and_then(|row| row.parts.first()?.value.to_f64())
            .unwrap_or_default()
            .abs();
        let readability = if n == 0. {
            0.
        } else {
            policy::READABILITY_POWER * 1_f64.min(n).min(policy::READABLE_LIMIT / n).ln()
        };
        let hints = if order.is_some() {
            policy::CALCULATED_FORM
        } else {
            1.
        } * if fits { 1. } else { policy::SYSTEM_MISMATCH };
        let base = (score(
            order.or(p.position),
            self.uses.of(self.families, self.catalog, &p.form),
        ) * hints)
            .ln();
        Candidate {
            scale: self.scale(&form),
            form,
            fits,
            base,
            readability,
            shifted: false,
        }
    }

    fn candidates(&self) -> Vec<Candidate> {
        let old = self.source.as_ref();
        if let Some(family) = self.families.family(old, &self.amount.dimension) {
            return self
                .places(family, old)
                .into_iter()
                .map(|p| {
                    let form = p.form.clone();
                    self.candidate(p, form, old)
                })
                .collect();
        }
        let Some(source) = old else { return vec![] };
        let first = Place {
            form: source.clone(),
            position: Some(0),
            system: self.families.system(source),
        };
        let mut result = vec![self.candidate(first, source.clone(), old)];
        for (index, (id, _)) in source.first().iter().enumerate() {
            let Some(part) = Form::from(self.catalog, vec![vec![(id.clone(), 1)]]) else {
                continue;
            };
            let Some(family) = self.families.family(Some(&part), &part.dimension) else {
                continue;
            };
            for p in self.places(family, Some(&part)) {
                if !p.form.simple() || p.form.key == part.key || p.form.dimension != part.dimension
                {
                    continue;
                }
                let Some((name, power)) = p.form.first().first() else {
                    continue;
                };
                let mut expr = source.first().to_vec();
                let Some((k, n)) = expr.get_mut(index) else {
                    continue;
                };
                let Some(exponent) = n.checked_mul(*power) else {
                    continue;
                };
                k.clone_from(name);
                *n = exponent;
                if let Some(form) = Form::from(self.catalog, vec![expr]) {
                    result.push(self.candidate(p, form, Some(&part)));
                }
            }
        }
        for f in &self.uses.forms {
            if f.units.len() == 1
                && f.dimension == source.dimension
                && self.families.family(Some(f), &f.dimension).is_none()
            {
                let p = Place {
                    form: f.clone(),
                    position: None,
                    system: None,
                };
                result.push(self.candidate(p, f.clone(), old));
            }
        }
        result
    }
    fn rows(&self, count: usize) -> Vec<Row> {
        let mut open = self.candidates();
        // A number that reads badly tells against its unit if another one of the same scale reads
        // better. For a result, a unit of another scale, such as another currency, is judged like
        // the unit of the result. An inverse, such as the pace of a speed, is compared with all.
        let mut best = BTreeMap::<Scale, f64>::new();
        for c in &open {
            let best = best.entry(c.scale.clone()).or_insert(c.readability);
            *best = best.max(c.readability);
        }
        for c in &mut open {
            c.readability -= if c.form.dimension == self.amount.dimension {
                best.get(&c.scale).copied().unwrap_or_default()
            } else {
                best.values().copied().fold(f64::NEG_INFINITY, f64::max)
            };
        }
        let source = self
            .source
            .as_ref()
            .filter(|_| !self.amount.written)
            .map(|form| (&form.key, self.scale(form)));
        if let Some((key, scale)) = source
            && let Some(own) = open
                .iter()
                .find(|c| c.form.key == *key)
                .map(|c| c.readability)
        {
            for c in open.iter_mut().filter(|c| c.scale != scale) {
                c.readability += own;
            }
        }
        open.sort_by(|a, b| {
            b.score()
                .total_cmp(&a.score())
                .then_with(|| b.fits.cmp(&a.fits))
        });
        let mut seen = BTreeSet::new();
        open.retain(|item| seen.insert(item.form.key.clone()));
        let written = self.amount.written && self.amount.parts.is_empty();
        // An unusual unit, such as a hectoliter, does not stand in for the usual ones.
        let mut known = self
            .source
            .clone()
            .filter(|form| written && self.families.listed.contains(&form.key));
        let mut rows = vec![];
        while rows.len() < count && !open.is_empty() {
            if let Some(f) = &known {
                for candidate in &mut open {
                    candidate.shifted |= self.shifted(f, &candidate.form);
                }
            }
            let Some(first) = open.iter().min_by(|a, b| b.score().total_cmp(&a.score())) else {
                break;
            };
            let Some((best, _)) = open
                .iter()
                .enumerate()
                .filter(|(_, c)| std::ptr::eq(*c, first) || self.shifted(&first.form, &c.form))
                .min_by(|(_, a), (_, b)| b.within_group().total_cmp(&a.within_group()))
            else {
                break;
            };
            let mut form = open.remove(best).form;
            known = Some(form.clone());
            if !may_suggest(
                self.catalog,
                self.source.as_ref().map(Form::first),
                form.first(),
            ) {
                continue;
            }
            self.uses
                .choose_lengths(self.catalog, &mut form, &self.amount.inputs);
            let Some(row) = self.number(&form) else {
                continue;
            };
            if form.units.len() > 1 {
                if row.parts.len() < 2
                    || row
                        .parts
                        .iter()
                        .map(|p| (key(&p.unit), p.value.clone()))
                        .eq(self.amount.parts.iter().cloned())
                {
                    continue;
                }
            } else if written
                && self
                    .source
                    .as_ref()
                    .is_some_and(|source| source.key == form.key)
            {
                continue;
            }
            rows.push(row);
        }
        if rows.is_empty() && count > 0 {
            let fallback = self.source.clone().or_else(|| {
                Form::from(
                    self.catalog,
                    vec![self.catalog.base_units(&self.amount.dimension)?],
                )
            });
            rows.extend(fallback.as_ref().and_then(|form| self.number(form)));
        }
        rows
    }
}
