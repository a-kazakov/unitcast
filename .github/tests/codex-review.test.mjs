// Runs the script of .github/workflows/codex-review.yml against a fake `gh` that answers from prepared data
// with the real jq filters. Needs bash and jq.
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { after, test } from 'node:test';

const REVIEWER = 'a-kazakov-doppelganger[bot]';
const APPROVE = 'CODEX-VERDICT: APPROVE';
const CHANGES = 'CODEX-VERDICT: CHANGES';

const workflow = fs.readFileSync(new URL('../workflows/codex-review.yml', import.meta.url), 'utf8').split('\n');
const start = workflow.findIndex((line) => /^\s+run: \|$/.test(line)) + 1;
const indent = workflow[start].search(/\S/);
const script = workflow.slice(start).map((line) => line.slice(indent)).join('\n');

const directory = fs.mkdtempSync(path.join(os.tmpdir(), 'codex-review-'));
after(() => fs.rmSync(directory, { recursive: true }));
fs.mkdirSync(path.join(directory, 'bin'));
fs.writeFileSync(
  path.join(directory, 'bin/gh'),
  `#!/bin/bash
# Publishing a status appends "commit state url" to the log.
if [[ "$*" == *"/statuses/"* ]]; then
  [[ "$*" =~ /statuses/([^ ]+) ]] && commit=\${BASH_REMATCH[1]}
  [[ "$*" =~ state=([a-z]+) ]] && state=\${BASH_REMATCH[1]}
  [[ "$*" =~ target_url=([^ ]+) ]] && url=\${BASH_REMATCH[1]}
  echo "$commit $state $url" >> log
  exit
fi
for argument in "$@"; do [[ "$argument" == repos/* ]] && file=\${argument%%\\?*}; done
file=\${file#repos/o/r/}
jq -r "\${@: -1}" "\${file//\\//-}.json"
`,
  { mode: 0o755 },
);

const review = (body, changes = {}) => ({
  body,
  commit_id: 'head',
  html_url: `https://review/${body?.includes(APPROVE) ? 'approve' : 'changes'}`,
  state: 'COMMENTED',
  submitted_at: '2026-12-30T12:00:00Z',
  user: { type: 'Bot', login: REVIEWER },
  ...changes,
});
const pull = (reviews, changes = {}) => ({ head: 'head', open: true, base: 'main', baseChanges: [], reviews, ...changes });

function prepare(target, pulls) {
  fs.mkdirSync(target, { recursive: true });
  // Without a file, the request for it fails.
  const write = (name, value) => value && fs.writeFileSync(path.join(target, `${name}.json`), JSON.stringify(value));
  const entries = Object.entries(pulls).map(([number, it]) => ({ number: Number(number), head: { sha: it.head }, it }));
  write('pulls', entries.filter(({ it }) => it.open && it.base === 'main'));
  for (const { number, head, it } of entries) {
    write(`pulls-${number}`, { number, head });
    write(`pulls-${number}-reviews`, it.reviews);
    write(`issues-${number}-events`, it.baseChanges?.map((created_at) => ({ event: 'base_ref_changed', created_at })));
  }
}

/** Runs the script for one event and returns the published statuses. */
function run(pulls, { pr = '7', previousHead = '' } = {}) {
  const data = fs.mkdtempSync(path.join(directory, 'run-'));
  prepare(data, pulls);
  const result = spawnSync('bash', ['--noprofile', '--norc', '-eo', 'pipefail', '-c', script], {
    cwd: data,
    encoding: 'utf8',
    timeout: 20_000,
    env: {
      PATH: `${directory}/bin:${process.env.PATH}`,
      PREVIOUS_HEAD: previousHead,
      PULL_REQUEST: pr,
      REPOSITORY: 'o/r',
      REVIEWER,
    },
  });
  const log = path.join(data, 'log');
  return {
    failed: result.status !== 0,
    files: fs.readdirSync(data),
    statuses: fs.existsSync(log) ? fs.readFileSync(log, 'utf8').trim().split('\n').map((line) => line.trim()) : [],
  };
}

const PENDING = 'head pending';
const SUCCESS = 'head success https://review/approve';
const FAILURE = 'head failure https://review/changes';

const singlePull = {
  'no review': [[], PENDING],
  'an approval': [[review(`${APPROVE}\nfine`)], SUCCESS],
  'an approval with CRLF': [[review(`${APPROVE}\r\nfine`)], SUCCESS],
  'requested changes': [[review(CHANGES)], FAILURE],
  'changes after an approval, also when the old run is repeated': [[review(APPROVE), review(CHANGES)], FAILURE],
  'an approval after changes': [[review(CHANGES), review(APPROVE)], SUCCESS],
  'comments after a verdict': [[review(CHANGES), review('thanks'), review(''), review(null)], FAILURE],
  'an approval of an older commit': [[review(APPROVE, { commit_id: 'old' })], PENDING],
  'a dismissed approval': [[review(APPROVE, { state: 'DISMISSED' })], PENDING],
  'an approval by another user': [[review(APPROVE, { user: { type: 'User', login: 'x' } })], PENDING],
  'an approval by a user with the same login': [[review(APPROVE, { user: { type: 'User', login: REVIEWER } })], PENDING],
  'a verdict that is not on the first line': [[review(`hi\n${APPROVE}`)], PENDING],
  'a longer first line': [[review(`${APPROVE}D`)], PENDING],
};
for (const [name, [reviews, expected]] of Object.entries(singlePull)) {
  test(name, () => assert.deepEqual(run({ 7: pull(reviews) }).statuses, [expected]));
}

test('text of a review is never run', () => {
  const { files, statuses } = run({ 7: pull([review('$(touch pwned)`touch pwned`')]) });
  assert.deepEqual(statuses, [PENDING]);
  assert.ok(!files.includes('pwned'));
});

test('an approval cannot override another pull request with the same head', () => {
  const approved = pull([review(APPROVE)]);
  for (const pr of ['7', '8']) {
    assert.deepEqual(run({ 7: approved, 8: pull([review(CHANGES)]) }, { pr }).statuses, [FAILURE]);
    assert.deepEqual(run({ 7: approved, 8: pull([]) }, { pr }).statuses, [PENDING]);
    assert.deepEqual(run({ 8: approved, 7: pull([]) }, { pr }).statuses, [PENDING]);
  }
  assert.deepEqual(run({ 7: approved, 8: approved }).statuses, [SUCCESS]);
});

test('a pull request that is closed, moved on or has another base no longer counts', () => {
  const approved = pull([review(APPROVE)]);
  assert.deepEqual(run({ 7: approved, 8: pull([], { open: false }) }, { pr: '8' }).statuses, [SUCCESS]);
  assert.deepEqual(run({ 7: approved, 8: pull([], { base: 'other' }) }, { pr: '8' }).statuses, [SUCCESS]);
  assert.deepEqual(run({ 7: approved, 8: pull([], { head: 'new' }) }, { pr: '8', previousHead: 'head' }).statuses, [
    'new pending',
    SUCCESS,
  ]);
});

test('a commit without an open pull request to main keeps its status', () => {
  const { failed, statuses } = run({ 7: pull([review(APPROVE)], { open: false }) });
  assert.deepEqual([failed, statuses], [false, []]);
});

test('a verdict from before a change of the base does not count', () => {
  const changed = { baseChanges: ['2026-12-30T11:00:00Z', '2026-12-30T13:00:00Z'] };
  const newer = review(APPROVE, { submitted_at: '2026-12-30T14:00:00Z' });
  assert.deepEqual(run({ 7: pull([review(APPROVE)], changed) }).statuses, [PENDING]);
  assert.deepEqual(run({ 7: pull([review(APPROVE), newer], changed) }).statuses, [SUCCESS]);
});

test('runs never overlap: one group for all pull requests, and none is cancelled', () => {
  const key = workflow.indexOf('concurrency:');
  assert.deepEqual(workflow.slice(key + 1, key + 4), ['  group: codex-review', '  queue: max', '']);
});

test('nothing is published when a request fails or the input is wrong', () => {
  const pulls = { 7: pull([review(APPROVE)]) };
  for (const pr of ['8', '7;touch pwned', '../7', '']) {
    const { failed, statuses } = run(pulls, { pr });
    assert.deepEqual([failed, statuses], [true, []], pr);
  }
  for (const missing of ['reviews', 'baseChanges']) {
    const { failed, statuses } = run({ 7: pull([review(APPROVE)], { [missing]: undefined }) });
    assert.deepEqual([failed, statuses], [true, []], missing);
  }
});
