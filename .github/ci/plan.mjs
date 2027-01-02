// Decides what a run of ci has to do, from the files that the change touches. This is the only place that decides it:
// the workflow starts the jobs by these areas, and gate.mjs turns red if a job was left out without this decision.
//
// - core: everything that Cargo checks and tests
// - app: analysis and tests of the app, which need neither the engine nor a device
// - device: the library for Kotlin and for Android, and the app on an emulator
// - advisories: sources, licences and known faults of the dependencies
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import { pathToFileURL } from 'node:url';

export const AREAS = ['core', 'app', 'device', 'advisories'];
const VERSION = 'android/version.properties';
const TESTS = ['core', 'app', 'device'];

/** The first rule that fits decides. A path without a rule needs everything. */
const RULES = [
  // Checked below. Nothing that is tested depends on the version.
  [/^android\/version\.properties$/, []],
  // Generated from the rules, and a test of them compares it.
  [/^docs\/GRAMMAR\.md$/, ['core']],
  [/^(docs|\.claude|\.agents)\/|^[^/]+\.md$|^(LICENSE|NOTICE)$|^core\/.*\.md$/, []],
  [/^core\/(Cargo\.lock|([^/]+\/)?Cargo\.toml)$/, AREAS],
  [/^core\/deny\.toml$/, ['advisories']],
  // The checks of the sources of the app read this list too.
  [/^core\/data\/test\/differences\.txt$/, ['core', 'app']],
  [/^core\/data\/(test|corpus\/(?!rates-usd\.json$))/, ['core']],
  [/^core\/[^/]+\/tests\//, ['core']],
  // The app is tested with the list of languages and places, and with the kinds of answers.
  [/^core\/(data\/language\/(languages|world-places)\.txt|bindings\/src\/output\.rs)$/, TESTS],
  [/^core\//, ['core', 'device']],
  // Prepared answers, which the engine has to give as well.
  [/^android\/app\/src\/test\/resources\//, ['app', 'device']],
  [/^android\/app\/src\/test\//, ['app']],
  // The architecture tests of the engine read the code of every Android module too.
  [/^android\/[^/]+\/(src\/main|generated)\/.*\.kt$/, TESTS],
  [/^android\/(app\/src\/androidTest|device-tests)\//, ['app', 'device']],
  [/^android\/(fastlane|architecture-tests)\//, ['app']],
];

/** The areas that a change of these files can affect. No files mean that they are not known. */
export function areas(files) {
  if (files.length === 0) return AREAS;
  const found = files.flatMap((file) => RULES.find(([path]) => path.test(file))?.[1] ?? AREAS);
  return AREAS.filter((area) => found.includes(area));
}

function version(text, where) {
  const name = /^versionName=(\d+\.\d+\.\d+)$/m.exec(text)?.[1];
  const code = /^versionCode=([1-9]\d*)$/m.exec(text)?.[1];
  if (!name || !code) throw new Error(`${where}: versionName must look like 1.2.3 and versionCode like 12`);
  return { name, code: Number(code) };
}

/** A new name needs a higher code, or Android refuses the update. */
export function checkVersion(before, after) {
  const [old, now] = [version(before, `${VERSION} before`), version(after, VERSION)];
  if (now.code < old.code || (now.name !== old.name && now.code === old.code)) {
    throw new Error(`${VERSION}: raise versionCode above ${old.code}`);
  }
}

const git = (...args) => execFileSync('git', args, { encoding: 'utf8' });

/** Whether ci was green for exactly these files, as the merge result of a pull request of this repository. */
export async function wasTested(tree, repository, get) {
  const { artifacts } = await get(`/repos/${repository}/actions/artifacts?name=tested-${tree}&per_page=10`);
  for (const { expired, workflow_run: { id, repository_id: own, head_repository_id: head } } of artifacts) {
    if (expired || own !== head) continue;
    const run = await get(`/repos/${repository}/actions/runs/${id}`);
    const isCi = run.path.split('@')[0] === '.github/workflows/ci.yml';
    if (isCi && run.event === 'pull_request' && run.conclusion === 'success') return true;
  }
  return false;
}

/** The areas without their cache on main. Only a run on main can store it for every pull request. */
export async function withoutCache(caches, repository, get) {
  const missing = await Promise.all(Object.entries(caches).map(async ([name, key]) => {
    const query = `key=${encodeURIComponent(key)}&ref=refs/heads/main`;
    const { actions_caches: found } = await get(`/repos/${repository}/actions/caches?${query}`);
    return found.some((cache) => cache.key === key) ? [] : [name.replace(/-cargo$/, '')];
  }));
  return AREAS.filter((area) => missing.flat().includes(area));
}

/** A cache keeps what the earlier ones had. Beyond this size, in megabytes, main starts with an empty one. */
const LARGEST = { core: 300, app: 3000, device: 2000, 'device-cargo': 500 };

/** What to restore if there is no cache for a key: the last one whose name differs only in its last part, the hash. */
export async function fallbacks(caches, isMain, repository, get) {
  return Object.fromEntries(await Promise.all(Object.entries(caches).map(async ([name, key]) => {
    const prefix = key.slice(0, key.lastIndexOf('-') + 1);
    if (!isMain) return [name, prefix];
    const query = `key=${encodeURIComponent(prefix)}&ref=refs/heads/main&sort=created_at&direction=desc&per_page=1`;
    const { actions_caches: [last] } = await get(`/repos/${repository}/actions/caches?${query}`);
    return [name, last && last.size_in_bytes <= LARGEST[name] * 1e6 ? prefix : ''];
  })));
}

async function api(path) {
  const response = await fetch(`${process.env.GITHUB_API_URL}${path}`, {
    headers: { authorization: `Bearer ${process.env.GH_TOKEN}`, accept: 'application/vnd.github+json' },
  });
  if (!response.ok) throw new Error(`${path}: ${response.status}`);
  return response.json();
}

async function main() {
  const tree = git('rev-parse', 'HEAD^{tree}').trim();
  const isMain = process.env.GITHUB_EVENT_NAME !== 'pull_request';
  const repository = process.env.GITHUB_REPOSITORY;
  const caches = JSON.parse(process.env.CACHES);
  let needed = AREAS;
  if (!isMain) {
    // HEAD is the merge result, and its first parent is the branch that it goes to.
    const files = git('diff', '--name-only', '--no-renames', '-z', 'HEAD^1', 'HEAD').split('\0').filter(Boolean);
    if (files.includes(VERSION)) checkVersion(git('show', `HEAD^1:${VERSION}`), fs.readFileSync(VERSION, 'utf8'));
    console.log(files.join('\n'));
    needed = areas(files);
  } else {
    const tested = await wasTested(tree, repository, api).catch((error) => {
      console.log(`Not known whether these files were tested: ${error.message}`);
      return false;
    });
    if (tested) needed = await withoutCache(caches, repository, api).catch(() => AREAS);
  }
  const fallback = await fallbacks(caches, isMain, repository, api).catch(() => ({}));
  console.log(`Needed: ${needed.join(', ') || 'nothing'}`);
  const output = [`tree=${tree}`, ...AREAS.map((area) => `${area}=${needed.includes(area)}`),
    ...Object.entries(fallback).map(([name, prefix]) => `${name}-fallback=${prefix}`)];
  fs.appendFileSync(process.env.GITHUB_OUTPUT, `${output.join('\n')}\n`);
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) await main();
