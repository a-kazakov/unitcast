// The names of large cities and capitals in the languages of the app, from GeoNames.

import { execFileSync, spawn } from 'node:child_process';
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { createInterface } from 'node:readline';

const SOURCE = 'https://download.geonames.org/export/dump/';
const LARGE = 1_000_000;
const CACHE = 'city-names.json';
/** The codes of GeoNames, if they are not ours. */
const CODES = { nb: ['nb', 'no'], fil: ['fil', 'tl'], 'zh-Hant': ['zh-Hant', 'zh-TW', 'zh-HK'], zh: ['zh-Hans', 'zh-CN', 'zh'] };

async function sourceFile(folder, name) {
  const path = join(folder, name);
  if (!existsSync(path)) {
    const response = await fetch(SOURCE + name);
    if (!response.ok) throw new Error(`${name}: ${response.status}`);
    writeFileSync(path, Buffer.from(await response.arrayBuffer()));
  }
  return path;
}

/** Reads the 220 MB once and keeps the few names that the languages need. */
export async function prepareCities(folder) {
  if (existsSync(join(folder, CACHE))) return;
  const towns = new Map(execFileSync('unzip', ['-p', await sourceFile(folder, 'cities15000.zip')], { maxBuffer: 1 << 28 })
    .toString().split('\n').map((line) => line.split('\t'))
    .filter((row) => row[7] === 'PPLC' || (+row[14] >= LARGE && row[7] !== 'PPLX'))
    .map((row) => [row[0], { name: row[1], country: row[8], people: +row[14], names: {} }]));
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

let cities;
/** The English name, the country and the name in the [language] of each city that has one. */
export function cityNames(folder, language) {
  cities ??= JSON.parse(readFileSync(join(folder, CACHE), 'utf8'));
  return cities.flatMap(({ name, country, names }) => {
    const local = (CODES[language] ?? [language]).map((it) => names[it]?.[0]).find(Boolean);
    return local ? [{ english: names.en?.[0] ?? name, country, local }] : [];
  });
}
