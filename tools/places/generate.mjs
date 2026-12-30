// Writes the data files of places from GeoNames (https://www.geonames.org, CC BY 4.0) and names.txt.
//
//   node tools/places/generate.mjs <folder>
//
// The folder keeps the downloaded files, 220 MB; what is already there is not downloaded again. Needs `unzip`.
//
// world-places.txt has one line for each meaning of a name: the name as the app looks it up, the name that the app shows,
// the time zone and the region. The lines are sorted by name; of the lines with one name, the first is the place that
// the name means alone. Those ending with a `+` are offered alongside it, and the others need a region after them.
// world-regions.txt has the names of the regions.

import { execFileSync, spawn } from 'node:child_process';
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { createInterface } from 'node:readline';

const SOURCE = 'https://download.geonames.org/export/dump/';
const TARGET = new URL(
  '../../language/src/main/resources/net/akazakov/unitcast/language/', import.meta.url);
/** Every town with that many people is a place. */
const LARGE = 100_000;
/** A smaller town is one too if it shares its name with another place: with the region after it, people mean it. */
const NAMESAKE = 15_000;
/** Next to a better known place, a name offers a town only if it has at least this share of that population. */
const NOTABLE = 0.04;
/** The towns that decide which time zone most people in a region have. */
const COUNTED = 5_000;
/** Countries whose states and provinces are places, and tell towns with the same name apart. */
const WITH_STATES = new Set(['US', 'CA', 'AU', 'BR', 'MX', 'RU', 'GB']);
/** The parser joins no more words, hyphens and commas than this into one name. */
const LONGEST = 7;
/** Districts of a town that is a place itself, and towns that do not exist any more. */
const NO_TOWNS = new Set(['PPLH', 'PPLQ', 'PPLW']);

/** The licence asks for it wherever the data goes. It sorts before every name. */
const CREDIT = '# From GeoNames, https://www.geonames.org, licensed under CC BY 4.0, selected and changed.';

const folder = process.argv[2];
if (!folder) throw new Error('usage: node tools/places/generate.mjs <folder>');

/** The same as `keyOf` in Places.kt, which a test compares with this file. */
const LETTERS = { ß: 'ss', æ: 'ae', œ: 'oe', ø: 'o', ł: 'l', đ: 'd', ð: 'd', þ: 'th', ı: 'i', ə: 'a' };
const keyOf = (name) => name.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase()
  .replace(/[ßæœøłđðþıə]/g, (letter) => LETTERS[letter])
  .replace(/\.|['’‘ʻ`](?=[\p{L}-])/gu, '').replace(/(?<=\p{L})(?:-|\s*,\s*|\s+)(?=[\p{L}\d])/gu, ' ').trim()
  .replace(/\bsaint\b/g, 'st').replace(/\bsainte\b/g, 'ste');
const isName = (name) => !name.includes(' - ') && /^[a-z][a-z0-9 ]+$/.test(keyOf(name)) &&
  name.split(/\s+|(?=[-,.'’])|(?<=[-,.'’])/).filter(Boolean).length <= LONGEST;

/** Some transliterations end with an apostrophe, which nobody types. */
const withoutEnd = (name) => name.replace(/['’‘ʻ`]+$/, '');
/** The long vowels of a transliteration, as in Hyderābād, which nobody types either. */
const hasLongVowel = (name) => /[aeiou]\u0304/i.test(name.normalize('NFD'));

async function sourceFile(name) {
  const path = join(folder, name);
  if (!existsSync(path)) {
    const response = await fetch(SOURCE + name);
    if (!response.ok) throw new Error(`${name}: ${response.status}`);
    writeFileSync(path, Buffer.from(await response.arrayBuffer()));
  }
  return path;
}
const rowsOf = (text) => text.split('\n').filter((line) => line && !line.startsWith('#')).map((line) => line.split('\t'));
const table = async (name) => rowsOf(readFileSync(await sourceFile(name), 'utf8'));

/** The sections of names.txt, each a list of lines. */
function readNames() {
  const sections = {};
  let section;
  for (const line of readFileSync(new URL('names.txt', import.meta.url), 'utf8').split('\n')) {
    const title = line.match(/^\[(.+)]$/)?.[1];
    if (title) section = sections[title] = [];
    else if (line && !line.startsWith('#')) section.push(line);
  }
  return sections;
}
const pair = (line, sign) => {
  const at = line.lastIndexOf(sign);
  return [line.slice(0, at).trim(), line.slice(at + sign.length).trim()];
};

// 1. The source.
const names = readNames();
const countries = new Map((await table('countryInfo.txt')).map((row) =>
  [row[0], { name: row[4], people: +row[7], language: row[15].split(',')[0].split('-')[0], id: row[16] }]));
const states = new Map((await table('admin1CodesASCII.txt'))
  .map(([code, , name, id]) => [code.replace('.', '-'), { name, id }])
  .filter(([code]) => WITH_STATES.has(code.slice(0, 2))));

const links = new Map(names.links.map((line) => pair(line, '=')));
const cityRows = execFileSync('unzip', ['-p', await sourceFile('cities500.zip')], { maxBuffer: 2 ** 28 }).toString();
const towns = rowsOf(cityRows).filter((row) => !NO_TOWNS.has(row[7])).map((row) => ({
  id: row[0],
  names: [row[1], row[2]].map(withoutEnd),
  otherNames: [],
  kind: row[7],
  country: row[8],
  region: WITH_STATES.has(row[8]) ? `${row[8]}-${row[10]}` : row[8],
  people: +row[14],
  zone: links.get(row[17]) ?? row[17],
}));

const byId = new Map(towns.map((town) => [town.id, town]));
for (const region of [...countries.values(), ...states.values()]) {
  region.otherNames = [];
  region.abbreviations = [];
  byId.set(region.id, region);
}
const alternates = spawn('unzip', ['-p', await sourceFile('alternateNamesV2.zip'), 'alternateNamesV2.txt']);
for await (const line of createInterface({ input: alternates.stdout })) {
  const [, id, language, written, isPreferred, , isColloquial] = line.split('\t', 8);
  const name = withoutEnd(written);
  if (language.length > 4 || isColloquial) continue;
  const place = byId.get(id);
  if (!place) continue;
  if (language === 'abbr' && place.abbreviations) place.abbreviations.push(name);
  if (language !== 'en' && language !== countries.get(place.country)?.language) continue;
  if (language === 'en' && isPreferred && isName(name)) place.english ??= name;
  place.otherNames.push(name);
}

// 2. The regions, with the zone of the capital or of most people.
const capitals = new Map(towns.filter((town) => town.kind === 'PPLC').map((town) => [town.country, town]));
const zoneNames = new Map(names.zones.map((line) => pair(line, '=')));
const shownNames = new Map(names.shown.map((line) => pair(line, '=')));
const offsetAt = (zone, date) =>
  new Intl.DateTimeFormat('en', { timeZone: zone, timeZoneName: 'longOffset' }).formatToParts(date)
    .find((part) => part.type === 'timeZoneName').value;
const clocks = new Map();
function clockOf(zone) {
  if (!clocks.has(zone)) clocks.set(zone, [0, 6].map((month) => offsetAt(zone, new Date(Date.UTC(2027, month)))).join());
  return clocks.get(zone);
}
const peopleByRegion = new Map();
for (const town of towns) {
  if (town.kind === 'PPLX' || (town.people < COUNTED && town.kind !== 'PPLC')) continue;
  for (const code of new Set([town.country, town.region])) {
    const zones = peopleByRegion.get(code) ?? peopleByRegion.set(code, new Map()).get(code);
    zones.set(town.zone, (zones.get(town.zone) ?? 0) + town.people);
  }
}
function regionPlace(code, region) {
  const zones = [...peopleByRegion.get(code) ?? []].sort((a, b) => b[1] - a[1]);
  const capital = capitals.get(code);
  const zone = capital?.zone ?? zones[0]?.[0];
  if (!zone) return null;
  const hasSeveral = new Set(zones.map(([id]) => clockOf(id))).size > 1;
  const zoneName = capital ? capital.english ?? capital.names[0]
    : zoneNames.get(zone) ?? zone.split('/').at(-1).replaceAll('_', ' ');
  return {
    names: [region.name],
    otherNames: region.otherNames,
    code,
    region: code.slice(0, 2),
    people: region.people ?? zones.reduce((sum, [, people]) => sum + people, 0),
    zone,
    // With several zones, the name of the region would hide which one it is.
    shown: hasSeveral ? zoneName
      : shownNames.get(code) ?? [region.name, ...region.otherNames].find((name) => isName(name)),
  };
}
const regions = [...countries, ...states].map(([code, region]) => regionPlace(code, region)).filter(Boolean);
for (const line of names.regions) {
  const [name, [zone, region]] = [pair(line, '=')[0], pair(line, '=')[1].split(', ')];
  regions.push({ names: [name], otherNames: [], region, people: Infinity, zone, shown: name });
}

// 3. The towns.
const isIn = (town, region) => town.region === region || town.country === region;
const allNames = (place) => [...place.names, ...place.otherNames, ...(place.english ? [place.english] : [])];
const townsByKey = new Map();
for (const town of towns) {
  for (const key of new Set(allNames(town).map(keyOf))) {
    if (!townsByKey.has(key)) townsByKey.set(key, []);
    townsByKey.get(key).push(town);
  }
}
const missing = [];
function townOf(name, region) {
  const found = (townsByKey.get(keyOf(name)) ?? []).filter((town) => isIn(town, region))
    .sort((a, b) => b.people - a.people)[0];
  if (!found) missing.push(`${name}, ${region}`);
  return found;
}
const chosen = new Set(towns.filter((town) => town.people >= LARGE || town.kind === 'PPLC' ||
  (town.kind === 'PPLA' && WITH_STATES.has(town.country))));
for (const line of names.destinations) {
  const [region, list] = line.split(': ');
  for (const name of list.split(', ')) {
    const town = townOf(name, region);
    chosen.add(town);
    if (town) town.isDestination = true;
  }
}
for (const line of names.aliases) {
  const [alias, [name, region]] = [pair(line, '=')[0], pair(pair(line, '=')[1], ',')];
  const state = regions.find((other) => other.region === region && other.names[0] === name);
  const place = state ?? townOf(name, region);
  if (place) (place.aliases ??= []).push(alias);
  if (place && !state) chosen.add(place);
}
const first = new Set(names.first.map((line) => {
  const [name, region] = pair(line, ',');
  const town = townOf(name, region);
  chosen.add(town);
  return town && `${keyOf(name)}|${town.id}`;
}));
if (missing.length) throw new Error(`not in GeoNames: ${missing.join('; ')}`);
const known = new Set([...regions, ...chosen].flatMap((place) => place.names.map(keyOf)));
for (const town of towns) {
  if (town.people >= NAMESAKE && town.kind !== 'PPLX' && known.has(keyOf(town.names[0]))) chosen.add(town);
}

// 4. The meanings of each name, best first: a choice in names.txt, a usual name, then the number of people.
const meanings = new Map();
function add(name, place, rank) {
  if (!isName(name)) return;
  const key = keyOf(name);
  const list = meanings.get(key) ?? meanings.set(key, []).get(key);
  const old = list.find((meaning) => meaning.place === place);
  if (old) old.rank = Math.min(old.rank, rank);
  else list.push({ place, rank });
}
for (const place of [...regions, ...chosen]) {
  for (const name of place.otherNames) add(name, place, 3);
  for (const name of place.names) add(name, place, 2);
  if (place.english) add(place.english, place, 2);
  for (const name of place.aliases ?? []) add(name, place, 1);
  for (const name of place.names) if (first.has(`${keyOf(name)}|${place.id}`)) add(name, place, 0);
}
for (const [key, list] of meanings) {
  list.sort((a, b) => a.rank - b.rank || b.place.people - a.place.people);
  const seen = new Set();
  meanings.set(key, list.filter(({ place }) => !seen.has(place.region) && seen.add(place.region)));
}
const countryOf = (place) => place.region.slice(0, 2);
const alone = new Set(names.alone.map(keyOf));
/** Whether one place contains the other and has the same time, like a state and the town with its name. */
const isWithin = (one, other) => clockOf(one.zone) === clockOf(other.zone) &&
  (one.region.startsWith(`${other.region}-`) || other.region.startsWith(`${one.region}-`));
/**
 * The meanings of a name that people may mean, the first of all included: places with a usual name that are
 * large next to the first one, or a destination. Nobody uses a country's or state's name to mean a town.
 */
function notable(key) {
  const list = meanings.get(key);
  const [first] = list;
  // A state with a town of the same name and time is no other meaning, and neither is that town.
  const towns = list.filter(({ place }) => !place.shown).map(({ place }) => place);
  const hasRegion = list.some(({ place }) => place.shown && !towns.some((town) => isWithin(town, place)));
  const found = [first.place];
  if (alone.has(key)) return found;
  for (const { place, rank } of list.slice(1)) {
    const isKnown = place.isDestination || place.shown ||
      (!hasRegion && place.people >= NOTABLE * first.place.people);
    if (rank < 3 && isKnown && !found.some((other) => isWithin(place, other))) found.push(place);
  }
  return found;
}
/**
 * The other meanings that the app offers. In one country with one time there is nothing to choose. Two countries can
 * change their clocks at any time, as British Columbia did in 2026.
 */
function offered(key) {
  const [first, ...others] = notable(key);
  const isOther = (place) => countryOf(place) !== countryOf(first) || clockOf(place.zone) !== clockOf(first.zone);
  return others.some(isOther) ? others : [];
}
function regionNames(code) {
  const region = states.get(code) ?? countries.get(code);
  return [region.name, ...region.otherNames];
}
/** What tells a town apart from others with its name: the country, or the state where that is usual or necessary. */
function placesAround(place, key) {
  const isUsual = ['US', 'CA', 'AU'].includes(countryOf(place));
  const isSame = (other) => countryOf(other) === countryOf(place);
  const first = meanings.get(key).find((meaning) => isSame(meaning.place)).place;
  const isEnough = (first === place || isWithin(first, place)) && notable(key).filter(isSame).length < 2;
  return [...(isUsual || !isEnough ? regionNames(place.region) : []), ...regionNames(countryOf(place))];
}
function shownRegion(place) {
  const key = keyOf(place.names[0]);
  if (!meanings.has(key) || notable(key).length === 1 || !notable(key).includes(place)) return place.shown;
  // A name of its own, such as that of the capital, says enough about a state, but not about a country.
  const isOwn = keyOf(place.shown) !== key;
  return isOwn && !countries.has(place.code) ? place.shown : `${place.shown}, ${countries.get(countryOf(place)).name}`;
}
function shownName(place) {
  if (place.shown) return shownRegion(place);
  const own = [place.english, ...place.names, ...place.otherNames].filter((name) => name && isName(name))
    .sort((a, b) => hasLongVowel(a) - hasLongVowel(b));
  // A larger town of the same region can have the first name.
  const name = own.find((other) => meanings.get(keyOf(other)).some((meaning) => meaning.place === place)) ?? own[0];
  const [best, ...others] = notable(keyOf(name));
  if ((best === place || isWithin(best, place)) && !others.length) return name;
  const full = own.flatMap((other) => placesAround(place, keyOf(name)).map((region) => `${other}, ${region}`))
    .filter(isName);
  return full[0] ?? null;
}
const byCodeUnits = (a, b) => (a < b ? -1 : a > b ? 1 : 0);
const lines = [...meanings.keys()].sort(byCodeUnits).flatMap((key) => {
  const others = offered(key);
  return meanings.get(key).map(({ place }) => [key, shownName(place), place.zone, place.region,
    ...(others.includes(place) ? ['+'] : [])]).filter(([, shown]) => shown).map((line) => line.join('|'));
});
writeFileSync(new URL('world-places.txt', TARGET), [CREDIT, ...lines, ''].join('\n'));

// 5. The names of the regions, as they appear after a town.
const regionLines = new Set();
for (const [code, region] of [...countries, ...states]) {
  for (const name of [region.name, ...region.otherNames, ...region.abbreviations]) {
    if (isName(name)) regionLines.add(`${keyOf(name)}|${code}`);
  }
}
for (const [code] of states) if (code.startsWith('US-')) regionLines.add(`${code.slice(3).toLowerCase()}|${code}`);
for (const line of names.states) {
  const [country, list] = line.split(': ');
  for (const [number, ...abbreviations] of list.split(', ').map((entry) => entry.split(' '))) {
    for (const name of abbreviations) regionLines.add(`${keyOf(name)}|${country}-${number}`);
  }
}
writeFileSync(new URL('world-regions.txt', TARGET), [...regionLines].sort(byCodeUnits).join('\n') + '\n');
console.log(`${chosen.size} towns, ${regions.length} regions, ${meanings.size} names, ${lines.length} lines`);
