import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { test } from 'node:test';
import { problems } from '../ci/gate.mjs';
import { AREAS, areas, checkVersion, fallbacks, wasTested, withoutCache } from '../ci/plan.mjs';

const workflow = fs.readFileSync(new URL('../workflows/ci.yml', import.meta.url), 'utf8');
const job = (name) => workflow.split(`\n  ${name}:\n`)[1].split(/\n {2}\S/)[0];

for (const [file, expected] of [
  ['docs/SPEC.md', []],
  ['docs/GRAMMAR.md', ['core']],
  ['README.md', []],
  ['core/TESTS.md', []],
  ['android/version.properties', []],
  ['core/engine/src/answer.rs', ['core', 'device']],
  ['core/engine/tests/corpus.rs', ['core']],
  ['core/data/corpus/corpus.jsonl', ['core']],
  ['core/data/corpus/rates-usd.json', ['core', 'device']],
  ['core/data/language/ar/words.txt', ['core', 'device']],
  ['core/data/language/ko/units.txt', ['core', 'device']],
  ['core/data/language/es/names.txt', ['core', 'device']],
  ['core/data/language/languages.txt', ['core', 'app', 'device']],
  ['core/data/test/differences.txt', ['core', 'app']],
  ['core/bindings/src/output.rs', ['core', 'app', 'device']],
  ['core/deny.toml', ['advisories']],
  ['core/Cargo.lock', AREAS],
  ['core/engine/Cargo.toml', AREAS],
  ['android/app/src/main/kotlin/net/akazakov/unitcast/MainActivity.kt', ['core', 'app', 'device']],
  ['android/device-tests/src/main/kotlin/Something.kt', ['core', 'app', 'device']],
  ['android/architecture-tests/src/main/kotlin/Something.kt', ['core', 'app', 'device']],
  ['android/bindings/generated/net/akazakov/unitcast/bindings/unitcast_bindings.kt', ['core', 'app', 'device']],
  ['android/app/src/main/res/raw/shared_examples.txt', AREAS],
  ['android/app/src/main/AndroidManifest.xml', AREAS],
  ['android/app/src/test/screenshots/main.png', ['app']],
  ['android/app/src/test/resources/answers.json', ['app', 'device']],
  ['android/app/build.gradle.kts', AREAS],
  ['android/tools/native-libraries.sh', AREAS],
  ['.github/workflows/ci.yml', AREAS],
  ['.github/ci/plan.mjs', AREAS],
  ['something/new.txt', AREAS],
]) {
  test(`${file} needs ${expected.join(', ') || 'nothing'}`, () => assert.deepEqual(areas([file]), expected));
}

test('a file that the engine or its tests include needs the engine', () => {
  const sources = execFileSync('git', ['ls-files', 'core/*.rs'], { encoding: 'utf8' }).trim().split('\n');
  const included = sources.flatMap((source) =>
    [...fs.readFileSync(source, 'utf8').matchAll(/include_(?:str|bytes)!\(\s*"([^"]+)"/g)]
      .map(([, file]) => path.posix.join(path.posix.dirname(source), file)));
  assert.ok(included.includes('docs/GRAMMAR.md'));
  const missing = included.filter((file) => fs.existsSync(file) && !areas([file]).includes('core'));
  assert.deepEqual(missing, []);
});

test('several files need the areas of all of them, and unknown files everything', () => {
  assert.deepEqual(areas(['docs/SPEC.md', 'core/deny.toml', 'core/engine/tests/all.rs']), ['core', 'advisories']);
  assert.deepEqual(areas([]), AREAS);
});

test('a version has a name and a code that only go up', () => {
  const file = (name, code) => `versionName=${name}\nversionCode=${code}\n`;
  checkVersion(file('1.0.0', 1), file('1.0.1', 2));
  checkVersion(file('1.0.0', 1), file('1.0.0', 1));
  assert.throws(() => checkVersion(file('1.0.0', 1), file('1.0.1', 1)), /raise versionCode/);
  assert.throws(() => checkVersion(file('1.0.0', 2), file('1.0.1', 1)), /raise versionCode/);
  assert.throws(() => checkVersion(file('1.0.0', 1), file('1.0', 2)), /must look like/);
  assert.throws(() => checkVersion(file('1.0.0', 1), file('1.0.1', '')), /must look like/);
});

const note = (values) => ({ expired: false, workflow_run: { id: 7, repository_id: 1, head_repository_id: 1 }, ...values });
const run = (values) => ({ path: '.github/workflows/ci.yml@main', event: 'pull_request', conclusion: 'success', ...values });
for (const [what, artifacts, found, expected] of [
  ['a green run of a pull request', [note()], run(), true],
  ['no run', [], run(), false],
  ['a red run', [note()], run({ conclusion: 'failure' }), false],
  ['a run of another workflow', [note()], run({ path: '.github/workflows/other.yml' }), false],
  ['a run on a branch', [note()], run({ event: 'push' }), false],
  ['a run of a fork', [note({ workflow_run: { id: 7, repository_id: 1, head_repository_id: 2 } })], run(), false],
  ['a run whose note is gone', [note({ expired: true })], run(), false],
]) {
  test(`files are ${expected ? '' : 'not '}tested after ${what}`, async () => {
    const get = async (path) => (path.includes('/artifacts?name=tested-abc&') ? { artifacts } : found);
    assert.equal(await wasTested('abc', 'owner/name', get), expected);
  });
}

test('main runs what has no cache yet, even if its files are tested', async () => {
  const stored = ['core-1', 'app-1', 'device-1-longer', 'device-cargo-1'];
  const get = async (path) => {
    const key = new URLSearchParams(path.split('?')[1]).get('key');
    return { actions_caches: stored.filter((name) => name.startsWith(key)).map((name) => ({ key: name })) };
  };
  const keys = { core: 'core-1', app: 'app-1', device: 'device-1', 'device-cargo': 'device-cargo-1' };
  assert.deepEqual(await withoutCache(keys, 'owner/name', get), ['device']);
  assert.deepEqual(await withoutCache({ ...keys, device: 'device-1-longer' }, 'owner/name', get), []);
});

const results = (change = {}) => {
  const needs = { plan: { result: 'success', outputs: {} } };
  for (const area of AREAS) {
    needs.plan.outputs[area] = 'true';
    needs[area] = { result: 'success' };
  }
  return Object.assign(needs, change);
};

test('ci is green only if everything needed is green', () => {
  assert.deepEqual(problems(results()), []);
  for (const result of ['failure', 'cancelled', 'skipped']) {
    assert.deepEqual(problems(results({ app: { result } })), [`app: ${result}, needed: true`]);
    assert.deepEqual(problems(results({ plan: { result, outputs: {} } })), [`plan: ${result}`]);
  }
  const planned = { ...results().plan.outputs, app: 'false' };
  const plan = { result: 'success', outputs: planned };
  assert.deepEqual(problems(results({ plan, app: { result: 'skipped' } })), []);
  assert.deepEqual(problems(results({ plan, app: { result: 'failure' } })), ['app: failure, needed: false']);
  const { core, ...without } = results();
  assert.equal(core.result, 'success');
  assert.deepEqual(problems(without), ['core: undefined, needed: true']);
});

test('the required job waits for all others and runs in any case', () => {
  const last = `\n${job('ci')}`;
  assert.match(last, /\n {4}name: ci\n/);
  assert.match(last, /\n {4}needs: \[plan, core, app, device, advisories\]\n {4}if: \$\{\{ always\(\) \}\}\n/);
  for (const area of AREAS) assert.match(job(area), new RegExp(`if: needs\\.plan\\.outputs\\.${area} == 'true'`));
});

test('no job of a pull request gets a secret or may write to the repository', () => {
  assert.doesNotMatch(workflow, /secrets\.|contents: write|pull_request_target/);
});

test('a run without its cache takes the last one, and main none that has grown too large', async () => {
  const keys = { core: 'core-1-1.90.0-abc', app: 'gradle-app-1-abc', device: 'gradle-device-1-abc' };
  const sizes = { 'core-1-1.90.0-': 1e8, 'gradle-app-1-': 1e10 };
  const get = async (url) => {
    const size = sizes[new URL(url, 'https://example.com').searchParams.get('key')];
    return { actions_caches: size ? [{ size_in_bytes: size }] : [] };
  };
  const all = { core: 'core-1-1.90.0-', app: 'gradle-app-1-', device: 'gradle-device-1-' };
  assert.deepEqual(await fallbacks(keys, false, 'owner/name', get), all);
  assert.deepEqual(await fallbacks(keys, true, 'owner/name', get), { core: 'core-1-1.90.0-', app: '', device: '' });
});

test('the workflow restores what the plan names', () => {
  for (const name of ['core', 'app', 'device', 'device-cargo']) {
    assert.ok(workflow.includes(`restore-keys: \${{ needs.plan.outputs.${name}-fallback }}`), name);
    assert.ok(workflow.includes(`${name}-fallback: \${{ steps.plan.outputs.${name}-fallback }}`), name);
  }
});
