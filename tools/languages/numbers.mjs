// Number words from the rules that CLDR has for spelling numbers (RBNF).

import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';

/** Rule sets by name: for each the rules { base, text } from the smallest base to the largest. `%%` marks private ones. */
function ruleSets(path) {
  const sets = {};
  let rules;
  for (const line of readFileSync(path, 'utf8').split('\n')) {
    const name = line.match(/^(%%?[\w-]+):/);
    const rule = line.match(/^(\d+)(?:\/(\d+))?(>*): ?(.*);$/);
    if (name) {
      rules = sets[name[1].replace(/^%+/, '')] = [];
      rules.isPrivate = name[1].startsWith('%%');
    }
    else if (rule) {
      const base = Number(rule[1]);
      const radix = Number(rule[2] ?? 10);
      let divisor = 1;
      while (divisor * radix <= base) divisor *= radix;
      for (const _ of rule[3]) divisor /= radix;
      rules.push({ base, divisor, text: rule[4].replace(/^'/, '') });
    }
  }
  return sets;
}

function spell(sets, name, number, depth = 0) {
  const rules = sets[name];
  const rule = rules?.findLast((it) => it.base <= number);
  if (!rule || depth > 9) return null;
  const quotient = Math.floor(number / rule.divisor);
  const rest = number % rule.divisor;
  let failed = false;
  const part = (set, value) => {
    const text = spell(sets, set ? set.replace(/^%+/, '') : name, value, depth + 1);
    if (text === null) failed = true;
    return text;
  };
  const text = rule.text
    .replace(/\[([^\]|]*)(?:\|([^\]]*))?\]/g, (_, some, none) => (rest === 0 ? none ?? '' : some))
    .replace(/<(%%?[\w-]+)?</g, (_, set) => part(set, quotient))
    .replace(/>(%%?[\w-]+)?>>?/g, (_, set) => part(set, rest))
    .replace(/=(%%?[\w-]+)=/g, (_, set) => part(set, number));
  return failed || /[<>=$#]/.test(text) ? null : text.replace(/[\u00ad\u200b]/g, '');
}

/** Lines `number n: words` up to 900. Numbers that are only a ten and a one next to each other are left out. */
export function numberLines(folder, language) {
  // CLDR has the rules for Bokmål under the code of both Norwegian languages.
  const path = join(folder, 'cldr-rbnf', 'rbnf', `${language === 'nb' ? 'no' : language}-SpelloutRules.txt`);
  if (!existsSync(path)) return [];
  const sets = ruleSets(path);
  const cardinals = Object.keys(sets).filter((it) => it.startsWith('spellout-cardinal') && !sets[it].isPrivate && !/financial/.test(it));
  const usual = ['spellout-numbering', ...cardinals].filter((it) => sets[it]);
  // Some rules for Lao are still those for Thai.
  const isOwn = (words) => language === 'th' || !/\p{Script=Thai}/u.test(words);
  const wordsFor = (number, names) => [...new Set(names.map((it) => spell(sets, it, number)).filter(Boolean))].filter(isOwn);
  const known = new Map();
  const lines = [];
  const add = (number, words) => {
    if (words.length > 0) lines.push(`number ${number}: ${words.join(', ')}`);
    known.set(number, words);
  };
  for (let number = 0; number < 100; number++) {
    const isSimple = number < 20 || number % 10 === 0;
    const words = wordsFor(number, isSimple ? usual : usual.slice(0, 1));
    const parts = isSimple ? [] : known.get(number - (number % 10))
      .flatMap((ten) => known.get(number % 10).flatMap((one) => [`${ten} ${one}`, `${ten}-${one}`]));
    add(number, words.filter((it) => !parts.includes(it)));
  }
  for (let number = 100; number < 1000; number += 100) {
    const parts = known.get(number / 100).flatMap((one) => known.get(100)?.map((hundred) => `${one} ${hundred}`) ?? []);
    add(number, wordsFor(number, usual).filter((it) => !parts.includes(it)));
  }
  return lines;
}
