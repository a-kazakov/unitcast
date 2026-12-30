// The names of large cities and capitals in the languages of the app, from GeoNames.

import { execFileSync, spawn } from 'node:child_process';
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { createInterface } from 'node:readline';

const SOURCE = 'https://download.geonames.org/export/dump/';
const LARGE = 1_000_000;
/** A smaller city is known in the world if it has names in many languages. */
const SMALL = 100_000;
const MANY_LANGUAGES = 40;
/** And one of this size is known where its language is spoken. */
const KNOWN_AT_HOME = 200_000;
const CACHE = 'city-names.json';
/** The codes of GeoNames, if they are not ours. */
const CODES = {
  nb: ['nb', 'no'], fil: ['fil', 'tl'],
  'zh-Hant': ['zh-Hant', 'zh-TW', 'zh-HK', 'zh', 'zh-CN'], zh: ['zh-Hans', 'zh-CN', 'zh', 'zh-Hant', 'zh-TW', 'zh-HK'],
};
/** GeoNames does not say which of its Chinese names is in which script, so each is written in both. */
const SCRIPTS = { zh: 'kSimplifiedVariant', 'zh-Hant': 'kTraditionalVariant' };
const UNIHAN = 'https://www.unicode.org/Public/UCD/latest/ucd/';

async function sourceFile(folder, name, source = SOURCE) {
  const path = join(folder, name);
  if (!existsSync(path)) {
    const response = await fetch(source + name);
    if (!response.ok) throw new Error(`${name}: ${response.status}`);
    writeFileSync(path, Buffer.from(await response.arrayBuffer()));
  }
  return path;
}

/** Reads the 220 MB once and keeps the names of the cities. */
export async function prepareCities(folder) {
  await sourceFile(folder, 'Unihan.zip', UNIHAN);
  if (existsSync(join(folder, CACHE))) return;
  const towns = new Map(execFileSync('unzip', ['-p', await sourceFile(folder, 'cities15000.zip')], { maxBuffer: 1 << 28 })
    .toString().split('\n').map((line) => line.split('\t'))
    .filter((row) => row[7] === 'PPLC' || (+row[14] >= SMALL && row[7] !== 'PPLX'))
    .map((row) => [row[0], { name: row[1], country: row[8], people: +row[14], isCapital: row[7] === 'PPLC', names: {} }]));
  const all = spawn('unzip', ['-p', await sourceFile(folder, 'alternateNamesV2.zip'), 'alternateNamesV2.txt']);
  for await (const line of createInterface({ input: all.stdout })) {
    const [, id, language, name, isPreferred, isShort, isColloquial, isHistoric] = line.split('\t');
    const town = towns.get(id);
    if (!town || !language || /^(link|post|iata|icao|faac|wkdt|unlc|abbr|phon|piny)$/.test(language)) continue;
    if (isShort || isColloquial || isHistoric) continue;
    const names = town.names[language] ??= [];
    names[isPreferred ? 'unshift' : 'push'](name);
  }
  writeFileSync(join(folder, CACHE), JSON.stringify([...towns.values()].sort((a, b) => b.people - a.people)));
}

const scripts = {};
/**
 * The Chinese [text] in the script of the [language]. A character that is also its own variant, or that has several
 * traditional ones, stays as it is.
 */
function inScript(folder, language, text) {
  const variant = SCRIPTS[language];
  if (!variant) return text;
  scripts[language] ??= new Map(execFileSync('unzip', ['-p', join(folder, 'Unihan.zip'), 'Unihan_Variants.txt'])
    .toString().split('\n').map((line) => line.split('\t')).filter((row) => row[1] === variant && row.length > 2)
    .map(([from, , to]) => [from, to.trim().split(' ')])
    .filter(([from, to]) => !to.includes(from) && (to.length === 1 || language === 'zh'))
    .map((pair) => pair.map((it) => String.fromCodePoint(parseInt([it].flat()[0].slice(2), 16)))));
  return [...text].map((it) => scripts[language].get(it) ?? it).join('');
}

let cities;
/** The English names, the country and the name in the [language], spoken in the [home] countries, of each city that has one. */
export function cityNames(folder, language, home) {
  cities ??= JSON.parse(readFileSync(join(folder, CACHE), 'utf8'));
  const known = cities.filter(({ people, isCapital, names, country }) => isCapital || people >= LARGE ||
    Object.keys(names).length >= MANY_LANGUAGES || (people >= KNOWN_AT_HOME && home.includes(country)));
  return known.flatMap(({ name, country, names }) => {
    // An abbreviation such as `NYC` is not a name to show.
    const local = (CODES[language] ?? [language]).flatMap((it) => names[it] ?? []).find((it) => !/\p{Lu}{2}|\p{Lu}\p{Ll}+\p{Lu}/u.test(it));
    return local ? [{ english: [...(names.en ?? []), name], country, local: inScript(folder, language, local) }] : [];
  });
}
