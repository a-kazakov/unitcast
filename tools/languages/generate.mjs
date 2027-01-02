// Writes the files of the languages that come from Unicode CLDR (https://cldr.unicode.org, Unicode License v3) and, for
// large cities that CLDR does not have, from GeoNames (https://www.geonames.org, CC BY 4.0). The variants of Chinese
// characters are from the Unihan database (https://www.unicode.org, Unicode License v3).
//
//   node tools/languages/generate.mjs <folder> <code>...
//
// The folder keeps the packages of cldr-json, 50 MB, and the files of GeoNames, 220 MB; what is already there is not
// downloaded again. Needs `tar` and `unzip`.
//
// calendar.txt: how numbers, dates and distances in time are written, months, days of the week and number words.
// units.txt: names and symbols of units in all cases and numbers, and names of currencies.
// places.txt: `English name|other names`, the first one for the parsed line.
// The headers in the folder `common` explain the lines. The words that CLDR does not have are in words.txt and names.txt,
// which people write; this script does not touch them.

import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { cityNames, prepareCities } from './cities.mjs';
import { numberLines } from './numbers.mjs';
import { DIVISORS, PREFIXES, UNITS } from './units.mjs';

const VERSION = '49.1.0';
const PACKAGES = ['core', 'dates-full', 'localenames-full', 'numbers-full', 'rbnf', 'units-full'];
const ROOT = new URL('../../', import.meta.url);
const DATA = new URL('core/data/language/', ROOT);
const CREDIT = `# From Unicode CLDR ${VERSION}, written by tools/languages/generate.mjs. Do not edit: write names.txt or words.txt.\n`;
/** Languages that people write in two ways. Both are read, and the first one is shown. */
const VARIANTS = { zh: ['zh', 'zh-Hant'], sr: ['sr', 'sr-Latn'] };
/** Languages with their own symbols in CLDR where people write the international ones as well. */
const LATIN = new Set(['zh']);
/** Languages in which people do not write km for kilometers, although the letters of all others know it. */
const NO_LATIN = new Set(['be', 'en', 'kk', 'ky', 'mn', 'ru', 'uk']);
/** Lines that CLDR has wrong or in an unusual form. */
const FIXED = {
  // A nanometre.
  af: { 'after-noon': 'nm., PM' },
  // July is also written like the joule.
  // Distances in time in words that are read again: after an ending the name alone is an amount.
  bn: {
    'month 7': 'জুলাই',
    'ahead year': '{0} বছরের মধ্যে',
    'ahead hour': '{0} ঘণ্টার মধ্যে',
    'ahead minute': '{0} মিনিটের মধ্যে',
    'ahead second': '{0} সেকেন্ডের মধ্যে',
  },
  kn: {
    'ahead year': 'one={0} ವರ್ಷದ ನಂತರ;{0} ವರ್ಷಗಳ ನಂತರ',
    'ahead day': 'one={0} ದಿನದ ನಂತರ;{0} ದಿನಗಳ ನಂತರ',
    'ahead hour': 'one={0} ಗಂಟೆಯ ನಂತರ;{0} ಗಂಟೆಗಳ ನಂತರ',
    'ahead minute': 'one={0} ನಿಮಿಷದ ನಂತರ;{0} ನಿಮಿಷಗಳ ನಂತರ',
    'ahead second': 'one={0} ಸೆಕೆಂಡ್ ನಂತರ;{0} ಸೆಕೆಂಡುಗಳ ನಂತರ',
  },
  mr: {
    'ahead hour': 'one=येत्या {0} तासामध्ये;येत्या {0} तासांमध्ये',
    'ahead minute': 'one=येत्या {0} मिनिटामध्ये;येत्या {0} मिनिटांमध्ये',
    'ahead second': 'one=येत्या {0} सेकंदामध्ये;येत्या {0} सेकंदांमध्ये',
  },
  ta: {
    'ahead year': 'one={0} ஆண்டு கழித்து;{0} ஆண்டுகள் கழித்து',
    'ahead day': 'one={0} நாள் கழித்து;{0} நாட்கள் கழித்து',
    'ahead hour': '{0} மணிநேரம் கழித்து',
    'ahead minute': 'one={0} நிமிடம் கழித்து;{0} நிமிடங்கள் கழித்து',
    'ahead second': 'one={0} விநாடி கழித்து;{0} விநாடிகள் கழித்து',
  },
  // People write 24-hour times.
  gl: { locale: 'ES , . day 24' },
  // CLDR has the names of the lunar months.
  si: Object.fromEntries(['ජනවාරි, ජන', 'පෙබරවාරි, පෙබ', 'මාර්තු, මාර්', 'අප්‍රේල්, අප්‍රේ', 'මැයි', 'ජූනි', 'ජූලි', 'අගෝස්තු, අගෝ', 'සැප්තැම්බර්, සැප්',
    'ඔක්තෝබර්, ඔක්', 'නොවැම්බර්, නොවැ', 'දෙසැම්බර්, දෙසැ'].map((it, index) => [`month ${index + 1}`, it])),
  // The short form of Friday is the number.
  sk: { 'weekday 5': 'piatok' },
  // Without the short form for the time before noon, which is "to" in English.
  uz: { 'before-noon': 'AM' },
  // The short form of March is a small angle.
  zu: { 'month 3': 'Mashi' },
  // The short forms are single letters, which are units: 30 L, 5 N.
  et: Object.fromEntries(['esmaspäev', 'teisipäev', 'kolmapäev', 'neljapäev', 'reede', 'laupäev', 'pühapäev'].map((it, index) => [`weekday ${index + 1}`, it])),
  // The same word means yesterday and tomorrow, and a query is more often about the future.
  ur: { 'from-today 1': 'کل, آئندہ کل', 'from-today -1': 'گزشتہ کل, کل' },
};
/** Where the noun of the name of a currency stands, or what the adjectives before it end in. */
const NOUNS = {
  af: 'last', am: 'last', ar: 'first', as: 'last', az: 'last', be: /(і|ы|ая|яя|ае|яе)$/, bg: 'last', bn: 'last',
  bs: 'last', ca: 'first', cs: 'last', da: 'last', de: 'last', el: /(ικό|ική|ιανό|ιανή|ιακό|ιακή|ινό|ινή|έζικο)$/,
  es: 'first', et: 'last', eu: 'first', fa: 'first', fi: 'last', fil: (words) => words.indexOf('ng') - 1, fr: 'first',
  gl: 'first', gu: 'last', he: 'first', hi: 'last', hr: 'last', hu: 'last', hy: 'last', id: 'first', is: 'last',
  it: 'first', ja: 'last', ka: 'last', kk: 'last', kn: 'last', ko: 'last', ky: 'last', lt: 'last', lv: 'last',
  mk: 'last', ml: 'last', mn: 'last', mr: 'last', ms: 'first', nb: 'last', ne: 'last', nl: 'last', or: 'last',
  pa: 'last', pl: 'first', pt: 'first', rm: 'first', ro: 'first', ru: /(ий|ый|ой|ая|яя|ое|ее)$/, si: 'last', sk: 'last',
  sl: 'last', sq: 'first', sr: 'last', sv: 'last', sw: 'first', ta: 'last', te: 'last', tr: 'last',
  uk: /(ий|ій|а|я|е|є)$/, ur: 'last', uz: 'last', zu: 'last',
};
/** A noun that would hide more common words: in Hebrew "to a kg" begins with the letters of a lek. */
const HIDING = { ca: ['nou', 'nous'], he: ['לק'] };
const DAYS = ['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun'];

const [folder, ...codes] = process.argv.slice(2);
if (codes.length === 0) throw new Error('usage: node tools/languages/generate.mjs <folder> <code>...');
for (const name of PACKAGES.map((it) => `cldr-${it}`).filter((it) => !existsSync(join(folder, it)))) {
  const archive = join(folder, `${name}.tgz`);
  const response = await fetch(`https://registry.npmjs.org/${name}/-/${name}-${VERSION}.tgz`);
  if (!response.ok) throw new Error(`${name}: ${response.status}`);
  writeFileSync(archive, Buffer.from(await response.arrayBuffer()));
  mkdirSync(join(folder, name));
  execFileSync('tar', ['xzf', archive, '-C', join(folder, name), '--strip-components=1']);
}

await prepareCities(folder);

const json = (...path) => JSON.parse(readFileSync(join(folder, ...path), 'utf8'));
const main = (name, language, file) => json(`cldr-${name}-full`, 'main', language, `${file}.json`).main[language];
const own = (path) => readFileSync(new URL(path, ROOT), 'utf8').split('\n').filter((it) => it && !it.startsWith('#'));
const unique = (list) => [...new Set(list.filter(Boolean))];
/** Without the marks that only change the direction or the width of the text around them. */
/** Digits of all scripts have blocks of ten, and the first of each is zero. */
const asciiDigit = (digit) => {
  let zero = digit.codePointAt(0);
  while (/\p{Nd}/u.test(String.fromCodePoint(zero - 1)) && digit.codePointAt(0) - zero < 9) zero--;
  return String(digit.codePointAt(0) - zero);
};
/** Some names have a Latin letter that looks like the Cyrillic one. */
const LOOKALIKES = Object.fromEntries([...'aceikopxyjABCEHKMOPTXIJ'].map((it, index) => [it, [...'асеікорхујАВСЕНКМОРТХІЈ'][index]]));
const cyrillic = (word) => (/\p{Script=Cyrillic}/u.test(word) ?
  word.replace(/\p{Script=Latin}/gu, (it) => LOOKALIKES[it] ?? it) : word);
const clean = (text) => text.replace(/[\p{Script=Cyrillic}\p{Script=Latin}]+/gu, cyrillic).replace(/\p{Nd}/gu, asciiDigit).replace(/[\u200e\u200f\u061c\u202a-\u202e\u200b]/g, '').replace(/[\u00a0\u202f\u2009]/g, ' ').trim();
/** Commas separate phrases, and the parser joins no more than seven words and signs to one. */
const isPhrase = (text) => text && !/[,;|{}]/.test(text) && text.split(/\s+|(?=[-.'’])|(?<=[-.'’])/).length <= 7;
const withoutDots = (text) => text.replace(/\.(?=\s|$)/g, '');
const spoken = (list) => unique(list.map(clean).flatMap((it) => [it, withoutDots(it)])).filter(isPhrase);

/** `one=a;b`: the forms by plural category, those that differ from the last one, `other`, or are not a number. */
function forms(byCategory) {
  const { other, ...rest } = byCategory;
  const usual = other ?? Object.values(rest).at(-1);
  return [...Object.entries(rest).filter(([, it]) => it && it !== usual).map(([name, it]) => `${name}=${it}`), usual]
    .join(';');
}

// --- calendar.txt

/** On which side of a date its day of the week stands, and what separates them. */
function dayPattern(pattern) {
  const [, before, after] = pattern.match(/^(?:.*[dMy']([^dMy']*))?[Ec]+([^dMy']*)/);
  const gap = before ?? after;
  const separator = gap.match(/[,،]/)?.[0].concat(' ') ?? (/\s/.test(gap) ? ' ' : '');
  return before === undefined ? `{weekday}${separator}{date}` : `{date}${separator}{weekday}`;
}

const writesLatin = (units) => units.short['length-kilometer'].displayName === 'km';
const RELATIONS = /@.*$/;
function calendarLines(code, languages) {
  const [language] = languages;
  const dates = languages.map((it) => main('dates', it, 'ca-gregorian').dates.calendars.gregorian);
  const fields = languages.map((it) => main('dates', it, 'dateFields').dates.fields);
  const numbers = main('numbers', language, 'numbers').numbers['symbols-numberSystem-latn'];
  const region = json('cldr-core', 'supplemental', 'likelySubtags.json').supplemental.likelySubtags[code].split('-').at(-1);
  const short = dates[0].dateFormats.short;
  const order = { d: 'day', M: 'month', y: 'year', L: 'month' }[(short._value ?? short).match(/[dMLy]/)[0]];
  const time = dates[0].timeFormats.short;
  const clock = /[ahB]/.test(time._value ?? time) ? 12 : 24;
  const group = numbers.group.replace(/\s/, '_');
  const pairs = main('numbers', language, 'numbers').numbers['decimalFormats-numberSystem-latn'].standard.includes('#,##,##0') ? ' pairs' : '';
  const lines = [`locale: ${region} ${numbers.decimal} ${group} ${order} ${clock}${pairs}`];
  if (!NO_LATIN.has(code)) lines.push('latin: yes');

  const plurals = json('cldr-core', 'supplemental', 'plurals.json').supplemental['plurals-type-cardinal'][code];
  for (const [name, rule] of Object.entries(plurals)) {
    const category = name.replace('pluralRule-count-', '');
    if (category !== 'other') lines.push(`plural ${category}: ${rule.replace(RELATIONS, '').trim()}`);
  }

  const names = (kind, key, widths) => dates.flatMap((it) => widths.map(([context, width]) => it[kind][context][width][key]));
  const all = [['format', 'wide'], ['stand-alone', 'wide'], ['format', 'abbreviated'], ['stand-alone', 'abbreviated']];
  for (let month = 1; month <= 12; month++) lines.push(`month ${month}: ${spoken(names('months', month, all)).join(', ')}`);
  DAYS.forEach((day, index) => {
    const usual = names('days', day, [all[1], all[0], all[2]]);
    const relative = [-1, 0, 1].map((week) => fields.map((it) => it[day][`relative-type-${week}`]));
    // "in the next week": the last word is the day in the form that it has in a sentence.
    const last = relative.flat().map((it) => it.split(' ').at(-1)).filter((it) => it.slice(0, 3) === usual[0].slice(0, 3));
    lines.push(`weekday ${index + 1}: ${spoken([...usual, ...last]).join(', ')}`);
    ['last', 'this', 'next'].forEach((week, position) => {
      // The same phrase for this week and the next one is only a word such as "on" before the day.
      const other = { this: relative[2], next: relative[1] }[week] ?? [];
      const phrases = spoken(relative[position]).filter((it) => !usual.includes(it) && !other.includes(it));
      if (phrases.length > 0) lines.push(`${week}-weekday ${index + 1}: ${phrases.join(', ')}`);
    });
  });
  // Hindi has one word for tomorrow and yesterday. A query is more often about the future.
  for (const day of [0, 1, 2, -1, -2]) {
    // Lao says the same for a distance: the day before yesterday is "days ago".
    const passed = Object.values(fields[0].day['relativeTime-type-past']).map((it) => clean(it.replace('{0}', '')));
    const phrases = spoken(fields.map((it) => it.day[`relative-type-${day}`] ?? '')).filter((it) => !passed.includes(it));
    if (phrases.length > 0) lines.push(`from-today ${day}: ${phrases.join(', ')}`);
  }
  for (const half of ['am', 'pm']) {
    const words = dates.flatMap((it) => ['abbreviated', 'wide'].map((width) => it.dayPeriods.format[width][half])).map(clean);
    // Everybody understands `3 pm`, and nobody means picometers.
    const international = words.some((it) => it.toLowerCase() === half) ? [] : [half.toUpperCase()];
    lines.push(`${half === 'am' ? 'before' : 'after'}-noon: ${spoken([...words, ...international]).join(', ')}`);
  }

  const long = dates[0].dateFormats.long;
  lines.push(`date: ${clean(long._value ?? long).replace(/G+ /, '').replace(/'([^']*)'|d+|M+|L+|y+/g, (part, literal) => literal ??
    (part[0] === 'd' ? '{day}' : part[0] === 'y' ? '{year}' : part.length > 2 ? '{month}' : '{number}')).replace(/(^\{year\}[^,{]*), /, '$1 ')}`);
  const full = dates[0].dateFormats.full;
  lines.push(`day: ${dayPattern(clean(full._value ?? full).replace(/G+ /, ''))}`);
  const half = dates[0].dateTimeFormats.availableFormats.hm;
  lines.push(`time: ${clean(half).replace(/[hK]+[^a-zA-Z]mm/, '{time}').replace(/[aB]+/, '{half}')}`);
  for (const [key, type] of [['ahead', 'future'], ['passed', 'past']]) {
    for (const unit of ['year', 'day', 'hour', 'minute', 'second']) {
      const patterns = Object.entries(fields[0][unit][`relativeTime-type-${type}`]);
      const text = forms(Object.fromEntries(patterns.map(([name, it]) => [name.split('-').at(-1), clean(it.replace(' ({0})', ''))])));
      lines.push(`${key} ${unit}: ${text}`);
    }
  }
  const fixed = lines.map((it) => it.split(':')[0]).map((key, index) => (FIXED[code]?.[key] ? `${key}: ${FIXED[code][key]}` : lines[index]));
  return [...fixed, ...languages.flatMap((it) => numberLines(folder, it).map(clean))];
}

// --- units.txt

const file = 'core/data/units/';
const unitLines = own(`${file}units.txt`).filter((it) => !it.startsWith('&')).map((it) => it.split('|'));
const prefixed = new Set(unitLines.filter((it) => it[3].split('+').includes('si')).map((it) => it[0]));
const order = unitLines.map((it) => it[0]);
const inUse = own(`${file}currencies.txt`).join(' ').match(/\b[A-Z]{3}\b/g);
const latin = Object.fromEntries(own(`${DATA.pathname}common/latin.txt`.replace(ROOT.pathname, ''))
  .map((it) => it.split('|')).map(([id, , symbol]) => [id, symbol]));

/** The text around the number of a pattern; `null` if the pattern has no number. */
const around = (pattern) => (pattern.includes('{0}') ? pattern.split('{0}').map(clean) : null);

/** What CLDR says about a unit: names by category, all other forms, the short name, and what comes before a number. */
function described(units, key) {
  const patterns = (width) => Object.entries(units[width][key] ?? {})
    .filter(([name]) => name.includes('-count-')).map(([name, it]) => [name, clean(it)]);
  const nameIn = (pattern) => {
    const sides = around(pattern);
    return sides === null ? null : sides.filter(Boolean).join(' ');
  };
  const byCategory = (width) => Object.fromEntries(patterns(width)
    .filter(([name]) => name.startsWith('unitPattern-count-')).map(([name, it]) => [name.split('-').at(-1), nameIn(it)]));
  const long = patterns('long');
  // Arabic, for example, has one word for two hours.
  const pairs = [...long, ...patterns('short')].filter(([name, it]) => name.endsWith('-two') && !around(it)).map(([, it]) => it);
  const isSplit = long.some(([, it]) => around(it)?.every(Boolean));
  const usual = clean(units.long[key]?.displayName ?? '');
  // A symbol of one letter is not a name.
  const isSymbol = /^\p{Script=Latin}$/u.test(byCategory('long').other ?? '');
  const names = isSplit || isSymbol ? { other: usual } : { ...byCategory('long'), alone: usual };
  return {
    name: names,
    symbol: byCategory('short'),
    pairs: unique(pairs),
    others: unique([...[...long, ...patterns('short')].filter(([, it]) => !around(it)?.every(Boolean))
      .map(([, it]) => nameIn(it) ?? it), usual, clean(units.short[key]?.displayName ?? '')]).filter((it) => !pairs.includes(it)),
  };
}

/** Letters of all scripts but Latin. */
const ownLetters = /(?!\p{Script=Latin})\p{L}/u;
const hasOwnScript = (units) => ownLetters.test(units.long['length-meter'].displayName);
/** Scripts without spaces between words. */
const dense = /[\p{Script=Han}\p{Script=Katakana}\p{Script=Hiragana}\p{Script=Thai}\p{Script=Lao}\p{Script=Khmer}\p{Script=Myanmar}]/u;
const isGood = (names) => Object.values(names).every((it) => it === null || isPhrase(it));

/** The names of a currency without the country: the word of each form that is the noun in the first one. */
function nounsOf(code, currency, names) {
  // The gold of Zimbabwe is not what people mean by gold.
  const rule = currency === 'ZWG' ? undefined : NOUNS[code];
  const words = names.map((it) => it.split(/ |(?<=\p{L})-(?=\p{L})/u));
  if (rule === undefined || words.length === 0 || words[0].length < 2) return [];
  const index = typeof rule === 'function' ? Math.max(rule(words[0]), -1) : rule === 'first' ? 0 : rule === 'last' ? -1 : words[0].findIndex((it) => !rule.test(it));
  return unique(words.filter((it) => it.length === words[0].length).map((it) => it.at(index))).filter((it) => it.length > (ownLetters.test(it) ? 1 : 2) && !HIDING[code]?.includes(it));
}

function unitFile(code, languages) {
  const all = languages.map((it) => main('units', it, 'units').units);
  const isLatin = LATIN.has(code) || writesLatin(all[0]);
  const entries = new Map();
  const taken = new Map();
  const said = [];
  const lines = [];
  const pairLines = [];

  const prefixLines = Object.entries(PREFIXES).flatMap(([id, key]) => {
    const [word, symbol] = ['long', 'short'].map((width) => clean(all[0][width][key].unitPrefixPattern).replace('{0}', ''));
    const others = all.slice(1).map((it) => clean(it.long[key].unitPrefixPattern).replace('{0}', '')).filter((it) => it !== word);
    // A script without short prefixes has whole words instead.
    const symbols = symbol === word || symbol === latin[`^${id}`] ? '' : symbol;
    entries.set(`^${id}`, { word, symbol: symbols || (symbol === word ? '' : latin[`^${id}`]) });
    return [`^${[id, [word, ...others].join(','), symbols].join('|')}`];
  });

  for (const [key, id] of Object.entries(UNITS)) {
    const found = all.map((it) => described(it, key));
    const product = id.startsWith('>');
    const { name, symbol } = found[0];
    if (!name.other || !isGood(name)) continue;
    // CLDR has the English name where nobody has translated it.
    if (hasOwnScript(all[0]) && !ownLetters.test(name.other)) continue;
    // A name that already belongs to another unit would not mean this one.
    const texts = unique(Object.values(name)).map((it) => it.toLowerCase());
    const owner = texts.map((it) => taken.get(it)).find(Boolean);
    if (owner && !product) {
      said.push(`${code}: ${name.other} is ${owner}, so ${id} stays English`);
      continue;
    }
    if (!product) texts.forEach((it) => taken.set(it, id));
    entries.set(id, { name, symbol, others: unique(found.flatMap((it) => it.others)) });
    const pairs = unique(found.flatMap((it) => it.pairs)).filter(isPhrase);
    if (pairs.length > 0) pairLines.push(`>2 ${id.replace('>', '')}|${pairs.join(',')}`);
  }

  const symbolLine = (id, symbol) => (isGood(symbol) && symbol.other && !/^\d/.test(symbol.other) && symbol.other !== latin[id] ? forms(symbol) : '');
  const base = (id) => {
    const { name, symbol, others } = entries.get(id);
    const shown = symbolLine(id, symbol);
    const named = new Set(Object.values(name));
    const isSymbol = (it) => Object.values(symbol).includes(it);
    const more = others.filter(isPhrase).filter((it) => !named.has(it) && it !== latin[id]);
    const marked = more.map((it) => {
      if (!prefixed.has(id)) return it;
      if (!isSymbol(it)) return `+${it}`;
      return isLatin || /[\s.]/.test(it) ? it : `~${it}`;
    });
    return [id, forms(name), shown, marked.join(',')].join('|');
  };
  const known = order.filter((it) => entries.has(it));
  lines.push(...known.map(base));

  // With a prefix: only what does not follow from the prefix and the unit.
  const small = (word, text) => (word && word[0] !== word[0].toLowerCase() ? word + text[0].toLowerCase() + text.slice(1) : word + text);
  for (const id of [...entries.keys()].filter((it) => !order.includes(it) && !/^[>^]/.test(it))) {
    const prefix = Object.keys(PREFIXES).find((it) => id.startsWith(it));
    const single = entries.get(id.slice(prefix.length));
    const { word, symbol } = entries.get(`^${prefix}`);
    const entry = entries.get(id);
    const isNameDerived = single && forms(entry.name) ===
      forms(Object.fromEntries(Object.entries(single.name).map(([name, it]) => [name, it && small(word, it)])));
    const isSymbolDerived = isLatin || (single && symbol && forms(entry.symbol) ===
      forms(Object.fromEntries(Object.entries(single.symbol).map(([name, it]) => [name, it && symbol + it]))));
    if (!isNameDerived || !isSymbolDerived) {
      const named = new Set(Object.values(entry.name));
      lines.push([id, forms(entry.name), isGood(entry.symbol) ? forms(entry.symbol) : '',
        entry.others.filter((it) => isPhrase(it) && !named.has(it)).join(',')].join('|'));
    }
  }
  for (const id of [...entries.keys()].filter((it) => it.startsWith('>'))) {
    const { symbol, others, name } = entries.get(id);
    const [above, below] = id.slice(1).split('/');
    const parts = [above, below].map((it) => entries.get(it)?.symbol?.other);
    const isUsual = below === undefined || !symbol.other || !isPhrase(symbol.other) || symbol.other === parts.join('/');
    const texts = unique([...Object.values(name), ...others]).filter(isPhrase);
    lines.push(`${id}|${texts.map((it) => (!isUsual && it === symbol.other ? `=${it}` : it)).join(',')}`);
  }
  for (const [key, id] of Object.entries(DIVISORS)) {
    const patterns = all.flatMap((it) => ['long', 'short'].map((width) => clean(it[width][key]?.perUnitPattern ?? '')));
    const before = unique(patterns.filter((it) => it.endsWith('{0}')).map((it) => clean(it.replace('{0}', ''))));
    if (before.length > 0) lines.push(`>/${id}|${before.map((it) => `<${it}`).join(',')}`);
  }

  const money = languages.map((it) => main('numbers', it, 'currencies').numbers.currencies);
  const english = main('numbers', 'en', 'currencies').numbers.currencies;
  const ownSigns = new Set(own(`${DATA.pathname}common/units.txt`.replace(ROOT.pathname, ''))
    .filter((it) => it.startsWith('=')).flatMap((it) => it.split('|')[1].split(',').map((sign) => sign.replace(/^[!<$]+|@.*/g, ''))));
  for (const currency of inUse) {
    const names = unique(money.flatMap((it) => Object.entries(it[currency] ?? {})
      .filter(([name]) => name.startsWith('displayName')).map(([, text]) => clean(text.replace(/[[\]]/g, ''))))).filter((it) => isPhrase(it) && !/[()\d]/.test(it));
    names.push(...nounsOf(code, currency, names).filter((it) => !names.includes(it)));
    const signs = unique(money.flatMap((it) => [it[currency]?.symbol, it[currency]?.['symbol-alt-narrow']]).map((it) => clean(it ?? '')))
      .filter((it) => it !== currency && isPhrase(it) && !ownSigns.has(it) && /[^\x00-\x7f]/.test(it) && /\p{L}/u.test(it));
    const isEnglish = hasOwnScript(all[0]) && names.every((it) => it === english[currency]?.displayName);
    if (isEnglish) names.length = 0;
    // Where people leave out the spaces between words, they do so here.
    names.push(...names.filter((it) => dense.test(it) && it.includes(' ')).map((it) => it.replaceAll(' ', '')));
    if (names.length > 0 || signs.length > 0) lines.push(`=${currency}|${signs.join(',')}|${names.join(',')}`);
  }
  said.forEach((it) => console.log(it));
  return [...prefixLines, ...lines, ...pairLines];
}

// --- places.txt

const curated = own('core/catalog/data/zones.txt').map((line) => line.split('|'));
const known = new Map(curated.flatMap(([, name, ...others]) => [name, ...others].map((it) => [it.toLowerCase(), name])));
const plain = (name) => name.normalize('NFD').replace(/(?![\u0900-\u1cff\u3099\u309a])[\p{M}\u200c\u200d]/gu, '').toLowerCase().replace(/[.'’]/g, '').replace(/-/g, ' ')
  .replace(/\bsaint\b/g, 'st').replace(/ı/g, 'i');
/** The places with a name, the best known one first. */
const world = new Map();
const zones = new Map(curated.flatMap(([zone, ...others]) => others.map((it) => [it, zone])));
for (const line of own(`${DATA.pathname}world-places.txt`.replace(ROOT.pathname, ''))) {
  const [key, name, zone, region, offered] = line.split('|');
  zones.set(name, zone);
  if (!world.has(key)) world.set(key, []);
  world.get(key).push({ name, country: region.split('-')[0], isOffered: offered === '+' });
}
/** What the clocks of the place with this English name show in winter and in summer, or nothing for an unknown one. */
function clockOf(name) {
  const timeZone = zones.get(name);
  return timeZone && ['2027-01-01', '2027-07-01'].map((it) => new Date(it).toLocaleString('en', { timeZone })).join();
}
/** The name that the English parsed line has for a place, in the `country` if there is one with this name. */
function canonical(name, country) {
  const places = world.get(plain(name)) ?? [];
  const place = places.find((it) => it.country === country) ?? places[0];
  const isAmbiguous = places.slice(1).some((it) => it.isOffered);
  return isAmbiguous ? place.name : known.get(name.toLowerCase()) ?? place?.name ?? name;
}

const territories = json('cldr-core', 'supplemental', 'territoryInfo.json').supplemental.territoryInfo;
/** The countries where the language is an official one. */
const homeOf = (code) => Object.keys(territories)
  .filter((it) => /^(de_facto_)?official$/.test(territories[it].languagePopulation?.[code]?._officialStatus));

function placeLines(code, languages) {
  const names = new Map();
  const add = (english, local, country) => {
    const text = clean(local);
    if (!isPhrase(text) || text === english) return;
    const shown = canonical(english, country);
    const entry = names.get(shown) ?? names.set(shown, { own: [], others: [] }).get(shown);
    // Other names are those of the country, for example, that has the same time.
    (plain(shown.replace(/,.*/, '')) === plain(english) ? entry.own : entry.others).push(text);
  };
  for (const language of languages) {
    const zones = main('dates', language, 'timeZoneNames').dates.timeZoneNames.zone;
    const walk = (tree, path) => Object.entries(tree).forEach(([name, it]) => {
      if (typeof it.exemplarCity === 'string') add(name.replace(/_/g, ' '), it.exemplarCity);
      else if (typeof it === 'object') walk(it, [...path, name]);
    });
    ['Africa', 'America', 'Asia', 'Atlantic', 'Australia', 'Europe', 'Indian', 'Pacific'].forEach((it) => walk(zones[it] ?? {}, [it]));
    const territories = main('localenames', language, 'territories').localeDisplayNames.territories;
    const english = main('localenames', 'en', 'territories').localeDisplayNames.territories;
    for (const [region, name] of Object.entries(english)) {
      if (/^[A-Z]{2}(-alt-short)?$/.test(region) && territories[region]) add(name.replace(/ \(.*/, ''), territories[region], region.slice(0, 2));
    }
    for (const { english: possible, country, local } of cityNames(folder, language, homeOf(code))) {
      // Another city may be the usual one with this name.
      const name = possible.find((it) => world.get(plain(it))?.[0].country === country);
      if (name) add(name, local);
      else if (process.env.VERBOSE) console.log(`${language}: ${possible[0]} is not known`);
    }
  }
  // The usual names of these zones are not places, so the city of the zone stands for them.
  for (const [zone, city] of [['Pacific', 'Los Angeles'], ['Mountain', 'Denver'], ['US Central', 'Chicago'], ['Eastern', 'New York']]) {
    if (names.has(city)) names.set(zone, { own: names.get(city).own.slice(0, 1), others: [] });
  }
  const taken = new Map(own(`${DATA.pathname}${code}/words.txt`.replace(ROOT.pathname, ''))
    .map((it) => /^place ([^:]+): (.*)/.exec(it)).filter((it) => it && clockOf(it[1]))
    .flatMap(([, english, forms]) => forms.split(', ').map((it) => [it.toLowerCase(), clockOf(english)])));
  // Zones whose city the parser does not know go last.
  const [found, others] = [true, false].map((isKnown) => [...names].filter(([english]) => !!clockOf(english) === isKnown));
  return [...found, ...others].map(([english, { own, others }]) => {
    const city = names.get(english.replace(/,.*/, ''))?.own ?? [];
    const local = unique([...(own.length > 0 ? own : city.length > 0 ? city : [english]), ...others]);
    // Without accents it is the English name, which the parser knows anyway.
    return [english, ...local.filter((it, index) => index === 0 || plain(it) !== plain(english))];
  }).map(([english, ...local]) => {
    // Another place that is better known and has another clock keeps its name.
    const clock = clockOf(english);
    const free = local.filter((it) => (taken.get(it.toLowerCase()) ?? clock) === clock);
    if (process.env.VERBOSE && free.length < local.length) console.log(`${code}: ${english} is not ${local.filter((it) => !free.includes(it))}`);
    // And without its best name it would have one that nobody expects.
    if (local.length > 0 && !free.includes(local[0])) return [english];
    if (clock) free.forEach((it) => taken.set(it.toLowerCase(), clock));
    return [english, ...free];
  }).filter((it) => it.length > 2 || (it.length > 1 && it[0] !== it[1])).map((it) => it.join('|'));
}

for (const code of codes) {
  const languages = VARIANTS[code] ?? [code];
  const target = new URL(`${code}/`, DATA);
  mkdirSync(target, { recursive: true });
  const write = (name, lines) => writeFileSync(new URL(name, target), `${CREDIT}${lines.join('\n')}\n`);
  write('calendar.txt', calendarLines(code, languages));
  write('units.txt', unitFile(code, languages));
  write('places.txt', placeLines(code, languages));
}
