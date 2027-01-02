use crate::{Error, MalformedTable, Result, Scale, lines, list, scales};
use std::{
    collections::{BTreeMap, BTreeSet},
    ops::{Deref, Mul},
};
use unitcast_number::{Fraction, One, ToPrimitive, Zero, integer};
use unitcast_parser::{CatalogUnit, Dimension, RateShape};

pub type Factor = (String, i32);

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Turning {
    Angle,
    Cycle,
}

#[derive(Debug, Clone, Default)]
pub struct Traits {
    pub turning: Option<Turning>,
    pub days: Option<i32>,
    pub months: Option<i32>,
    pub logarithmic: bool,
}

#[derive(Debug, Clone)]
pub struct Length {
    pub days: Fraction,
    pub divisor: i32,
    pub decided_by: String,
}

#[derive(Debug, Clone)]
pub(crate) struct Prefix {
    pub id: &'static str,
    pub unlikely: bool,
    pub factor: Fraction,
}

#[derive(Debug, Clone)]
pub struct Unit {
    pub unit: CatalogUnit,
    pub scale: Scale,
    pub traits: Traits,
    pub length: Option<Length>,
    pub(crate) prefixes: Vec<Prefix>,
}
impl Deref for Unit {
    type Target = CatalogUnit;
    fn deref(&self) -> &CatalogUnit {
        &self.unit
    }
}
impl Unit {
    pub fn usual_id(&self) -> &str {
        self.usual.as_deref().unwrap_or(&self.id)
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct UnitSet {
    pub units: Vec<String>,
    pub key: String,
}

pub struct Catalog {
    pub(crate) circle: Fraction,
    pub units: Vec<Unit>,
    indexes: BTreeMap<String, usize>,
    variants: BTreeMap<String, Vec<usize>>,
    followers: BTreeMap<String, Vec<usize>>,
    affine: BTreeSet<Dimension>,
    bases: BTreeMap<String, String>,
    pub sets: Vec<UnitSet>,
    pub currencies: Vec<String>,
    pub base_currency: String,
    pub angles: Vec<String>,
    pub circular: String,
    pub day: String,
    pub month: String,
    pub clock: String,
}

pub(crate) fn role(key: &str) -> Result<&'static str> {
    lines(include_str!("../data/roles.txt"))
        .filter_map(|s| s.split_once(' '))
        .find(|(k, _)| *k == key)
        .map(|(_, v)| v)
        .ok_or(MalformedTable)
}

fn dimension(text: &str) -> Result<Dimension> {
    let mut map = BTreeMap::new();
    for power in text.split_ascii_whitespace().filter(|p| *p != "1") {
        let (name, n) = power.split_once('^').unwrap_or((power, "1"));
        map.insert(
            name.to_owned(),
            integer(n.parse().map_err(|_| MalformedTable)?),
        );
    }
    Ok(Dimension(map))
}

fn shape(text: &str) -> Result<(Dimension, Option<RateShape>)> {
    let Some((unit, rate)) = text.split_once(';') else {
        return Ok((dimension(text)?, None));
    };
    let (above, below) = rate
        .trim_start_matches('!')
        .split_once('/')
        .ok_or(MalformedTable)?;
    Ok((
        dimension(unit)?,
        Some(RateShape {
            numerator: dimension(above)?,
            denominator: dimension(below)?,
            written: rate.starts_with('!'),
        }),
    ))
}

struct Line {
    id: String,
    dimensions: &'static str,
    formula: String,
    marks: &'static str,
    usual: Option<String>,
    decided_by: Option<String>,
    divisor: i32,
}

/// The rows of the table of the units that belong together.
pub fn families() -> impl Iterator<Item = &'static str> {
    lines(include_str!("../../data/units/families.txt"))
}

fn sets() -> Vec<UnitSet> {
    families()
        .flat_map(|row| row.split(['|', ',']))
        .map(str::trim)
        .filter(|key| key.contains('+'))
        .map(|key| UnitSet {
            units: key.split('+').map(String::from).collect(),
            key: key.into(),
        })
        .collect()
}

fn table(day: &str) -> Result<Vec<Line>> {
    let mut lengths = BTreeMap::new();
    let mut rows = Vec::new();
    let mut definitions = Vec::new();
    for line in lines(include_str!("../../data/units/units.txt")) {
        if let Some(variants) = line.strip_prefix('%') {
            let (name, values) = variants.split_once('|').ok_or(MalformedTable)?;
            lengths.insert(name, values);
        } else {
            definitions.push(line);
        }
    }
    for definition in definitions {
        let mut parts = definition.split('|');
        let id = parts.next().ok_or(MalformedTable)?;
        let dimensions = parts.next().ok_or(MalformedTable)?;
        let formula = parts.next().ok_or(MalformedTable)?;
        let marks = parts.next().ok_or(MalformedTable)?;
        let open = std::iter::once(id)
            .chain(formula.split(['*', '/', '+']))
            .find(|k| lengths.contains_key(k));
        rows.push(Line {
            id: id.to_owned(),
            dimensions,
            formula: formula.to_owned(),
            marks,
            usual: None,
            decided_by: open.map(String::from),
            divisor: 1,
        });
        if let Some(base) = open
            && let Some(values) = lengths.get(base)
        {
            for variant in list(values) {
                let (number, suffix) = variant.split_once('=').unwrap_or((variant, variant));
                let decided_by = format!("{base}-{suffix}");
                let (formula, divisor) = if base == id {
                    let divisor = number
                        .split_once('/')
                        .map_or(Ok(1), |(_, n)| n.parse())
                        .map_err(|_| MalformedTable)?;
                    (format!("{number}*{day}"), divisor)
                } else {
                    (formula.replace(base, &decided_by), 1)
                };
                rows.push(Line {
                    id: format!("{id}-{suffix}"),
                    dimensions,
                    formula,
                    marks,
                    usual: Some(id.into()),
                    decided_by: Some(decided_by),
                    divisor,
                });
            }
        }
    }
    Ok(rows)
}

fn prefixes() -> Result<BTreeMap<&'static str, Vec<Prefix>>> {
    let mut table = BTreeMap::<_, Vec<_>>::new();
    for row in lines(include_str!("../data/prefixes.txt")) {
        let mut parts = row.split('|');
        let id = parts.next().ok_or(MalformedTable)?;
        let base = parts
            .next()
            .and_then(|s| s.parse().ok())
            .ok_or(MalformedTable)?;
        let power = parts
            .next()
            .and_then(|s| s.parse().ok())
            .ok_or(MalformedTable)?;
        let groups = parts.next().ok_or(MalformedTable)?;
        let rare = parts.next().unwrap_or_default();
        for group in list(groups) {
            table.entry(group).or_default().push(Prefix {
                id,
                factor: integer(base).pow(power),
                unlikely: list(rare).any(|s| s == group),
            });
        }
    }
    Ok(table)
}

fn rank_units(units: &mut [Unit], by_id: &BTreeMap<String, usize>) -> Result<()> {
    let mut ordered = units.iter_mut().collect::<Vec<_>>();
    // Exact cross products compare the bounded table values without
    // repeated division for pairs with different denominators.
    ordered.sort_by(|a, b| {
        let (x, y) = (&a.scale.factor, &b.scale.factor);
        if x.denom() == y.denom() {
            x.numer().cmp(y.numer())
        } else {
            x.numer().mul(y.denom()).cmp(&y.numer().mul(x.denom()))
        }
    });
    for (position, unit) in ordered.into_iter().enumerate() {
        unit.unit.size_rank = i32::try_from(position).map_err(|_| MalformedTable)?;
    }
    // A chosen length retains the position of its usual expression.
    for i in 0..units.len() {
        let Some(usual) = units.get(i).and_then(|u| u.usual.as_ref()) else {
            continue;
        };
        let rank = by_id
            .get(usual)
            .and_then(|&index| units.get(index))
            .ok_or(MalformedTable)?
            .size_rank;
        units.get_mut(i).ok_or(MalformedTable)?.unit.size_rank = rank;
    }
    Ok(())
}

impl Catalog {
    pub fn load() -> Result<Self> {
        let day = role("calendar-day")?;
        let mut rows = table(day)?;
        let sets = sets();
        let currency = role("currency-dimension")?;
        // What a number without a unit has after each unit.
        let mut parts = BTreeMap::new();
        for pair in sets.iter().flat_map(|set| set.units.windows(2)) {
            if let [unit, next] = pair {
                parts.entry(unit.clone()).or_insert_with(|| next.clone());
            }
        }
        for (code, size) in currency_parts() {
            let formula = format!("1/{size}*{code}");
            let named = rows.iter().find(|row| row.formula == formula);
            let id = named.map_or_else(|| format!("{code}-cent"), |row| row.id.clone());
            if named.is_none() {
                rows.push(Line {
                    id: id.clone(),
                    dimensions: currency,
                    formula,
                    marks: "",
                    usual: None,
                    decided_by: None,
                    divisor: 1,
                });
            }
            parts.insert(code.into(), id);
        }
        let currencies = currency_codes().map(String::from).collect::<Vec<_>>();
        let circle = unitcast_number::pi();
        let scales = scales::resolve(
            rows.iter()
                .map(|row| (row.id.as_str(), row.formula.as_str())),
            &currencies,
            &circle,
        )?;
        rows.extend(currencies.iter().map(|id| Line {
            id: id.clone(),
            dimensions: currency,
            formula: String::new(),
            marks: "",
            usual: None,
            decided_by: None,
            divisor: 1,
        }));
        let day_size = &scales.get(day).ok_or(MalformedTable)?.factor;
        let mut units = Vec::new();
        let mut expanded = Vec::new();
        let mut angles = Vec::new();
        let prefixes = prefixes()?;
        for row in rows {
            let scale = scales.get(&row.id).ok_or(Error::UnknownUnit)?.clone();
            let (dimension, rate) = shape(row.dimensions)?;
            let mut traits = Traits::default();
            let mut receives_share = false;
            let mut available = Vec::new();
            for mark in row.marks.split('+') {
                let (key, arg) = mark.split_once(':').unwrap_or((mark, ""));
                match key {
                    "days" => traits.days = Some(arg.parse().map_err(|_| MalformedTable)?),
                    "months" => traits.months = Some(arg.parse().map_err(|_| MalformedTable)?),
                    "log" => traits.logarithmic = true,
                    "cycle" => traits.turning = Some(Turning::Cycle),
                    "angle" => {
                        traits.turning = Some(Turning::Angle);
                        angles.push(row.id.clone());
                    }
                    "share" => receives_share = true,
                    "" | "-" => {}
                    group => {
                        available.extend(prefixes.get(group).ok_or(MalformedTable)?.iter().cloned())
                    }
                }
            }
            let unit = CatalogUnit {
                // Each kind of thing counted names its own base dimension.
                counted: dimension == Dimension::base(&row.id),
                id: row.id,
                dimension,
                size_rank: 0,
                angle_group: None,
                rate,
                standard: scale.currency.clone(),
                receives_share,
                part: None,
                arbitrary_zero: !scale.shift.is_zero(),
                usual: row.usual,
            };
            let length = row.decided_by.map(|decided_by| Length {
                days: std::ops::Div::div(&scale.factor, day_size),
                divisor: row.divisor,
                decided_by,
            });
            for prefix in &available {
                let mut prefixed = unit.clone();
                prefixed.id = format!("{}{}", prefix.id, unit.id);
                prefixed.usual = unit.usual.as_ref().map(|id| format!("{}{id}", prefix.id));
                prefixed.counted = false;
                let mut length = length.clone();
                if let Some(info) = &mut length {
                    info.days = (&info.days).mul(&prefix.factor);
                }
                expanded.push(Unit {
                    unit: prefixed,
                    scale: scale.prefixed(&prefix.factor)?,
                    traits: Traits {
                        days: None,
                        months: None,
                        ..traits
                    },
                    prefixes: vec![],
                    length,
                });
            }
            units.push(Unit {
                unit,
                scale,
                traits,
                prefixes: available,
                length,
            });
        }
        let circular = angles
            .iter()
            .find(|id| scales.get(*id).is_some_and(|s| s.factor.is_one()))
            .ok_or(MalformedTable)?
            .clone();
        units.extend(expanded);
        // A prefixed spelling can coincide with an explicit row. Preserve the
        // row's original position, as that determines ties in the catalog.
        let mut distinct: Vec<Unit> = Vec::new();
        let mut indexes = BTreeMap::new();
        for unit in units {
            if let Some(previous) = indexes.get(&unit.id) {
                *distinct.get_mut(*previous).ok_or(MalformedTable)? = unit;
            } else {
                indexes.insert(unit.id.clone(), distinct.len());
                distinct.push(unit);
            }
        }
        rank_units(&mut distinct, &indexes)?;
        let mut groups = BTreeMap::new();
        let mut variants = BTreeMap::<String, Vec<usize>>::new();
        let mut followers = BTreeMap::<String, Vec<usize>>::new();
        let mut affine = BTreeSet::new();
        let mut bases = BTreeMap::new();
        for (i, u) in distinct.iter_mut().enumerate() {
            u.unit.part = parts.remove(&u.id);
            if let Some(length) = &u.length {
                variants.entry(u.usual_id().into()).or_default().push(i);
                followers.entry(u.id.clone()).or_default().push(i);
                if u.id != length.decided_by {
                    followers
                        .entry(length.decided_by.clone())
                        .or_default()
                        .push(i);
                }
            }
            if u.arbitrary_zero {
                affine.insert(u.dimension.clone());
            }
            if u.dimension.0.len() == 1
                && let Some((dimension, power)) = u.dimension.0.first_key_value()
                && power.is_one()
                && u.scale.factor.is_one()
                && u.scale.shift.is_zero()
            {
                bases
                    .entry(dimension.clone())
                    .or_insert_with(|| u.id.clone());
            }
            if u.traits.turning == Some(Turning::Angle) {
                let next = groups.len();
                u.unit.angle_group = Some(*groups.entry(u.scale.factor.clone()).or_insert(next));
            }
        }
        Ok(Self {
            units: distinct,
            circle,
            indexes,
            variants,
            followers,
            affine,
            bases,
            sets,
            currencies,
            angles,
            circular,
            base_currency: role("base-currency")?.into(),
            day: day.into(),
            month: role("calendar-month")?.into(),
            clock: role("clock")?.into(),
        })
    }
    pub fn unit(&self, id: &str) -> Option<&Unit> {
        self.units.get(*self.indexes.get(id)?)
    }
    /// Prefixed units whose abbreviation is rarely used in a query.
    pub fn rare_prefixes(&self) -> impl Iterator<Item = String> {
        self.units.iter().flat_map(|unit| {
            unit.prefixes
                .iter()
                .filter(|p| p.unlikely)
                .map(|p| format!("{}{}", p.id, unit.id))
        })
    }
    pub fn unit_set_of(&self, keys: &[String]) -> Option<&UnitSet> {
        self.sets
            .iter()
            .find(|s| keys.len() > 1 && keys.iter().all(|key| s.units.contains(key)))
    }
    pub fn has_absolute_zero(&self, dimension: &Dimension) -> bool {
        self.affine.contains(dimension)
    }
    pub fn variants(&self, id: &str) -> impl Iterator<Item = &Unit> {
        let unit = self.unit(id);
        unit.filter(|u| u.length.is_none()).into_iter().chain(
            unit.and_then(|u| self.variants.get(u.usual_id()))
                .into_iter()
                .flatten()
                .filter_map(|&i| self.units.get(i)),
        )
    }
    pub fn followers(&self, id: &str) -> impl Iterator<Item = &Unit> {
        self.followers
            .get(id)
            .into_iter()
            .flatten()
            .filter_map(|&i| self.units.get(i))
    }
    pub fn base_units(&self, dimension: &Dimension) -> Option<Vec<Factor>> {
        let mut factors = Vec::new();
        for (id, n) in &dimension.0 {
            if !n.is_integer() {
                return None;
            }
            factors.push((self.bases.get(id)?.clone(), n.to_integer().to_i32()?));
        }
        factors.sort_by_key(|(_, n)| std::cmp::Reverse(*n));
        Some(factors)
    }
    pub fn dimension(&self, factors: &[Factor]) -> Option<Dimension> {
        if let [(id, 1)] = factors {
            return Some(self.unit(single_id(id)?)?.dimension.clone());
        }
        let mut map = BTreeMap::<String, Fraction>::new();
        for (id, power) in factors {
            for (name, n) in &self.unit(single_id(id)?)?.dimension.0 {
                let term = match power {
                    1 => n.clone(),
                    -1 => std::ops::Neg::neg(n),
                    _ => n.mul(integer(i64::from(*power))),
                };
                map.entry(name.clone())
                    .and_modify(|v| *v = std::ops::Add::add(&*v, &term))
                    .or_insert(term);
            }
        }
        map.retain(|_, v| !v.is_zero());
        Some(Dimension(map))
    }
    pub fn expression(&self, text: &str) -> Option<Vec<Factor>> {
        let factors = factors_of(text)?;
        factors
            .iter()
            .all(|(id, _)| single_id(id).and_then(|one| self.unit(one)).is_some())
            .then_some(factors)
    }
}

/// Stored compound keys include a positive integer for the denominator
/// of a price per a written number of units.
pub fn single_id(id: &str) -> Option<&str> {
    let Some((count, single)) = id.split_once(' ') else {
        return Some(id);
    };
    (count.len() <= 5000
        && count.bytes().all(|b| b.is_ascii_digit())
        && count.bytes().any(|b| b != b'0'))
    .then_some(single)
}

pub fn factors_of(text: &str) -> Option<Vec<Factor>> {
    if text.len() > 20_000 {
        return None;
    }
    let mut out = Vec::new();
    for (i, part) in text.split('/').enumerate() {
        for factor in part.split('*').filter(|v| !v.is_empty() || i > 0) {
            let (id, power) = factor.split_once('^').unwrap_or((factor, "1"));
            let power = power.parse::<i32>().ok()?;
            if power.unsigned_abs() > 10_000 || power == 0 || out.len() >= 16 {
                return None;
            }
            out.push((
                id.to_owned(),
                if i == 0 { power } else { power.checked_neg()? },
            ));
        }
    }
    Some(out)
}

/// A persistent history key. Combine powers first, then sort numerator
/// and denominator independently, regardless of the input order.
pub fn key(factors: &[Factor]) -> String {
    match factors {
        [(id, 1)] => return id.clone(),
        [(id, -1)] => return format!("/{id}"),
        _ => {}
    }
    let mut powers = BTreeMap::new();
    for (id, exponent) in factors {
        let total = powers.entry(id).or_insert(0i64);
        *total = total.saturating_add(i64::from(*exponent));
    }
    let mut above = Vec::new();
    let mut below = String::new();
    for (id, n) in powers {
        let size = n.unsigned_abs();
        let text = if size == 1 {
            id.clone()
        } else {
            format!("{id}^{size}")
        };
        if n > 0 {
            above.push(text)
        } else if n < 0 {
            below.push('/');
            below.push_str(&text);
        }
    }
    format!("{}{below}", above.join("*"))
}

fn currency_lines() -> impl Iterator<Item = (Option<&'static str>, &'static str)> {
    lines(include_str!("../../data/units/currencies.txt")).map(|line| {
        line.split_once('|')
            .map_or((None, line), |(size, codes)| (Some(size), codes))
    })
}

/// Rate feeds can be checked without constructing all the unit tables.
pub fn currency_codes() -> impl Iterator<Item = &'static str> {
    let mut known = BTreeSet::new();
    currency_lines()
        .flat_map(|(_, codes)| codes.split_ascii_whitespace())
        .filter(move |code| known.insert(*code))
}

/// The currencies with a part, and how many parts are one unit.
fn currency_parts() -> impl Iterator<Item = (&'static str, &'static str)> {
    let sizes = currency_lines()
        .filter_map(|(size, codes)| Some((size?, codes)))
        .flat_map(|(size, codes)| codes.split_ascii_whitespace().map(move |code| (code, size)))
        .collect::<BTreeMap<_, _>>();
    currency_codes()
        .map(move |code| (code, sizes.get(code).copied().unwrap_or("100")))
        .filter(|(_, size)| *size != "1")
}

pub fn main_currencies() -> impl Iterator<Item = &'static str> {
    let count = role("main-currencies")
        .ok()
        .and_then(|n| n.parse().ok())
        .unwrap_or_default();
    currency_codes().take(count)
}

pub fn excluded_rates() -> impl Iterator<Item = &'static str> {
    role("exclude-rates")
        .unwrap_or_default()
        .split_ascii_whitespace()
}

pub fn base_currency() -> &'static str {
    role("base-currency").unwrap_or_default()
}
