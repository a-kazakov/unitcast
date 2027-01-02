use super::*;
use unitcast_catalog::{Catalog, key};
use unitcast_parser::score;

#[derive(Clone, Debug)]
pub struct Form {
    pub key: String,
    pub units: Vec<Expression>,
    pub dimension: Dimension,
}

fn words(line: &str) -> impl Iterator<Item = &str> {
    line.split(',').map(str::trim).filter(|s| !s.is_empty())
}

pub(crate) fn single(id: &str) -> &str {
    id.split_once(' ').map_or(id, |(_, u)| u)
}

impl Form {
    pub(crate) fn from(c: &Catalog, units: Vec<Expression>) -> Option<Self> {
        let dimension = c.dimension(units.first()?)?;
        let mut names = vec![];
        for expr in &units {
            let usual = expr
                .iter()
                .map(|(id, n)| {
                    let unit = c.unit(single(id))?;
                    let key = match id.split_once(' ') {
                        Some((count, _)) => format!("{count} {}", unit.usual_id()),
                        None => unit.usual_id().to_owned(),
                    };
                    Some((key, *n))
                })
                .collect::<Option<Vec<_>>>()?;
            if usual.is_empty() {
                return None;
            }
            names.push(key(&usual));
        }
        Some(Self {
            key: names.join("+"),
            units,
            dimension,
        })
    }
    /// Whether the two differ, and only in what they divide by.
    pub(crate) fn differs_in_divisor(&self, other: &Self) -> bool {
        let side = |form: &Self, above| {
            let mut side = form.first().to_vec();
            side.retain(|(_, n)| (*n > 0) == above);
            side.sort();
            side
        };
        side(self, true) == side(other, true) && side(self, false) != side(other, false)
    }
    pub(crate) fn parse(c: &Catalog, name: &str) -> Option<Self> {
        if name.len() > 4096 {
            return None;
        }
        let units = name
            .split('+')
            .map(|part| c.expression(part))
            .collect::<Option<_>>()?;
        Self::from(c, units)
    }
    pub(crate) fn first(&self) -> &[Factor] {
        self.units.first().map_or(&[], Vec::as_slice)
    }
    pub(crate) fn simple(&self) -> bool {
        self.units.len() == 1 && self.first().len() == 1
    }
    pub(crate) fn shape(&self) -> (usize, usize) {
        (
            self.first().len(),
            self.first().iter().filter(|(_, power)| *power > 0).count(),
        )
    }
}

#[derive(Debug)]
pub(crate) struct Family {
    pub special: bool,
    pub columns: Vec<Vec<Form>>,
}
impl Family {
    pub fn members(&self) -> impl Iterator<Item = &Form> {
        self.columns.iter().flatten()
    }
    fn lists(&self, key: &str) -> bool {
        self.members().any(|m| m.key == key)
    }
}

pub struct Families {
    pub(crate) all: Vec<Family>,
    starters: Vec<(Vec<&'static str>, Vec<Form>)>,
    pub(crate) listed: BTreeSet<String>,
}

fn lines(text: &str) -> impl Iterator<Item = &str> {
    text.lines()
        .map(str::trim)
        .filter(|s| !s.is_empty() && !s.starts_with('#'))
}

impl Families {
    pub fn load(c: &Catalog) -> Option<Self> {
        let forms = |s: &str| {
            words(s)
                .map(|name| Form::parse(c, name))
                .collect::<Option<Vec<_>>>()
        };
        let mut all = vec![];
        for row in lines(include_str!("../../data/converter/families.txt")) {
            let mut fields = row.split('|').map(str::trim);
            let special = fields.next()?.ends_with('*');
            let columns = fields.map(forms).collect::<Option<Vec<_>>>()?;
            all.push(Family { special, columns });
        }
        let mut starters = vec![];
        for row in lines(include_str!("../../data/converter/starters.txt")) {
            let (regions, keys) = row.split_once('|')?;
            starters.push((words(regions).collect(), forms(keys)?));
        }
        let listed = all
            .iter()
            .flat_map(Family::members)
            .map(|m| m.key.clone())
            .collect();
        Some(Self {
            all,
            starters,
            listed,
        })
    }

    pub(crate) fn family(&self, form: Option<&Form>, dimension: &Dimension) -> Option<&Family> {
        if let Some(f) = form
            && let Some(found) = self.all.iter().find(|family| family.lists(&f.key))
        {
            return Some(found);
        }
        let mut default = None;
        for family in &self.all {
            if !family.members().any(|m| m.dimension == *dimension) {
                continue;
            }
            if let Some(f) = form
                && family.members().any(|m| {
                    m.first().len() == f.first().len()
                        && (m.dimension == f.dimension || m.dimension == f.dimension.inverse())
                })
            {
                return Some(family);
            }
            if !family.special {
                default.get_or_insert(family);
            }
        }
        default
    }

    pub fn related(&self, c: &Catalog, source: &[Factor]) -> impl Iterator<Item = &Form> {
        let family =
            Form::from(c, vec![source.to_vec()]).and_then(|f| self.family(Some(&f), &f.dimension));
        family.into_iter().flat_map(Family::members)
    }

    pub(crate) fn system(&self, f: &Form) -> Option<usize> {
        self.family(Some(f), &f.dimension)?
            .columns
            .iter()
            .take(2)
            .position(|column| column.iter().any(|m| m.key == f.key))
    }

    pub(crate) fn version(&self, c: &Catalog, f: &Form, p: &Preferences) -> Form {
        let mut form = f.clone();
        if p.versions.is_empty() {
            return form;
        }
        for (id, _) in form.units.iter_mut().flatten() {
            if let Some(new) = p.versions.get(id)
                && !self.listed.contains(new)
            {
                id.clone_from(new);
            }
        }
        Form::from(c, form.units).unwrap_or_else(|| f.clone())
    }

    pub(crate) fn local(c: &Catalog, mut forms: Vec<Form>, p: &Preferences) -> Vec<Form> {
        for key in p.local.iter().rev() {
            if let Some(form) = Form::parse(c, key)
                && let Some(i) = forms
                    .iter()
                    .position(|other| other.dimension == form.dimension)
            {
                forms.retain(|other| other.key != form.key);
                forms.insert(i.min(forms.len()), form);
            }
        }
        forms
    }

    /// The plain units of all families, without currencies, in the order of the table.
    pub fn everyday<'a>(&'a self, c: &'a Catalog) -> impl Iterator<Item = &'a str> {
        let mut known = BTreeSet::new();
        self.all
            .iter()
            .flat_map(Family::members)
            .filter(|form| form.simple())
            .filter_map(|form| form.first().first())
            .filter(|(id, power)| {
                *power == 1 && c.unit(id).is_some_and(|u| u.scale.currency.is_none())
            })
            .map(|(id, _)| id.as_str())
            .filter(move |id| known.insert(*id))
    }

    pub fn starters(&self, c: &Catalog, region: &str, p: &Preferences) -> Vec<String> {
        let Some((_, list)) = self
            .starters
            .iter()
            .find(|(regions, _)| regions.contains(&region) || regions.contains(&"*"))
        else {
            return vec![];
        };
        let starters = Self::local(c, list.iter().map(|f| self.version(c, f, p)).collect(), p);
        let uses = Uses::new(self, c, p, true);
        let mut known = BTreeSet::new();
        let mut results = starters
            .iter()
            .chain(&uses.forms)
            .enumerate()
            .filter(|(_, f)| known.insert(&f.key))
            .map(|(index, f)| {
                (
                    f.key.clone(),
                    score(
                        (index < starters.len()).then_some(index),
                        uses.of(self, c, f),
                    ),
                )
            })
            .collect::<Vec<_>>();
        results.sort_by(|a, b| b.1.total_cmp(&a.1));
        results.into_iter().map(|(key, _)| key).collect()
    }
}

#[derive(Default)]
pub(crate) struct Uses {
    pub forms: Vec<Form>,
    counts: BTreeMap<String, f64>,
    lengths: BTreeMap<String, f64>,
}
impl Uses {
    fn keys(families: &Families, c: &Catalog, form: &Form) -> Vec<String> {
        if form.simple() || form.units.len() > 1 || families.listed.contains(&form.key) {
            return vec![form.key.clone()];
        }
        form.first()
            .iter()
            .filter_map(|(id, _)| c.unit(single(id)))
            .map(|u| u.usual_id().to_owned())
            .collect()
    }

    pub fn new(families: &Families, c: &Catalog, p: &Preferences, buttons: bool) -> Self {
        let mut result = Self::default();
        let mut keys = Vec::new();
        for (k, amount) in &p.uses {
            let Some(f) = Form::parse(c, k) else { continue };
            if buttons && f.units.len() > 1 {
                continue;
            }
            let mut count = |k: String, n: f64| {
                if !result.counts.contains_key(&k) {
                    keys.push(k.clone());
                }
                *result.counts.entry(k).or_default() += n;
            };
            for part in Self::keys(families, c, &f) {
                count(part, *amount);
            }
            if f.units.len() > 1 {
                for part in &f.units {
                    count(key(part), -amount);
                }
            }
            for (id, _) in f.units.iter().flatten() {
                *result.lengths.entry(id.clone()).or_default() += amount;
            }
        }
        let mut seen = BTreeSet::new();
        result.forms = keys
            .iter()
            .chain(p.uses.iter().map(|(k, _)| k))
            .filter(|k| seen.insert(*k))
            .filter_map(|k| Form::parse(c, k))
            .filter(|f| !buttons || f.units.len() == 1)
            .collect();
        result
    }

    pub fn of(&self, families: &Families, c: &Catalog, f: &Form) -> f64 {
        let keys = Self::keys(families, c, f);
        keys.iter()
            .map(|k| self.counts.get(k).copied().unwrap_or_default().max(0.))
            .sum::<f64>()
            / keys.len().max(1) as f64
    }

    pub fn choose_lengths(&self, c: &Catalog, f: &mut Form, written: &[Expression]) {
        for (id, _) in f.units.iter_mut().flatten() {
            let Some(unit) = c.unit(id).filter(|u| u.length.is_some()) else {
                continue;
            };
            let preferred = written
                .iter()
                .flatten()
                .filter_map(|(name, _)| c.unit(name))
                .find(|other| other.usual_id() == unit.usual_id())
                .or_else(|| {
                    c.variants(id).min_by(|a, b| {
                        let count =
                            |name: &str| self.lengths.get(name).copied().unwrap_or_default();
                        count(&b.id).total_cmp(&count(&a.id))
                    })
                });
            if let Some(chosen) = preferred {
                id.clone_from(&chosen.id);
            }
        }
    }
}
