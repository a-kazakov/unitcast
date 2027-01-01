// Runs the script with short limits and with processes that stand for Gradle and its test processes.
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { after, test } from 'node:test';
import { clock, limitFor, report, runAll, timeOf } from './run.mjs';

const root = fs.realpathSync(fs.mkdtempSync(path.join(os.tmpdir(), 'unitcast-tests-')));
after(() => fs.rmSync(root, { recursive: true }));

const processesOfRoot = () =>
  spawnSync('ps', ['-Awwo', 'pid=,stat=,args='], { encoding: 'utf8' })
    .stdout.split('\n')
    .filter((line) => line.includes(root) && !/^\s*\d+\s+Z/.test(line));

/** Runs shell scripts as the suites, and returns the result, what they printed and what was reported. */
async function run(scripts, limit) {
  const suites = scripts.map((script, index) => {
    const file = path.join(root, `suite${index}.sh`);
    fs.writeFileSync(file, script);
    return { command: 'bash', args: [file] };
  });
  const printed = [];
  const print = (line) => printed.push(line);
  const result = await runAll({ suites, root, limit, cores: 4, print });
  report(result, limit, {}, print);
  return { code: result.code, printed };
}

/** A process in a session of its own, like those of the Gradle daemon. */
const testProcess = `setsid bash -c "while true; do sleep 0.1; done" -Dorg.gradle.internal.worker.tmpdir=${root}/x/build &`;

test('the limit follows from the cores', { skip: true }, () => {
  assert.equal(clock(limitFor(24)), '4:15');
  assert.equal(clock(limitFor(4)), '10:30');
});

test('a run is slow above half of the limit', () => {
  assert.deepEqual(timeOf(315, 630), { isSlow: false, text: 'Tests took 5:15 of 10:30 minutes' });
  assert.deepEqual(timeOf(370, 630), {
    isSlow: true,
    text: 'Tests took 6:10 of 10:30 minutes, more than half of the limit',
  });
});

test('below half of the limit there is no warning', async () => {
  const { code, printed } = await run(['echo "A > b STARTED"; echo "A > b PASSED"; echo done'], 20);
  assert.equal(code, 0);
  assert.deepEqual(printed, ['done', 'Tests took 0:00 of 0:20 minutes']);
});

test('above half of the limit the last line is a warning, and the run still passes', async () => {
  const { code, printed } = await run(['sleep 1.1', 'sleep 1.1'], 4);
  assert.equal(code, 0);
  assert.equal(printed.at(-1), 'WARNING: Tests took 0:02 of 0:04 minutes, more than half of the limit');
});

test('at the limit everything stops, and the message names the running tests', async () => {
  const start = Date.now();
  const script = `${testProcess}
    echo "A > ended STARTED"; echo "A > ended PASSED"; echo "A > slow STARTED"; echo "B > slower() STARTED"
    sleep 60`;
  const { code, printed } = await run([script, 'echo never'], 1);
  assert.equal(code, 1);
  assert.ok(Date.now() - start < 15_000);
  assert.deepEqual(printed, [
    'The tests were stopped at the limit of 0:01 minutes for 4 cores. ' +
      `\`bash ${root}/suite0.sh\` was running A > slow; B > slower()`,
  ]);
  assert.deepEqual(processesOfRoot(), []);
});

test('a test process that starts after the limit is stopped too', async () => {
  const { code } = await run([`setsid bash -c 'sleep 1.5; ${testProcess}' & sleep 60`], 1);
  assert.equal(code, 1);
  assert.deepEqual(processesOfRoot(), []);
});

test('a failed suite fails the run, and the others still run', async () => {
  const { code, printed } = await run(['echo "A > b STARTED"; echo "A > b FAILED"; exit 3', 'echo next'], 20);
  assert.equal(code, 3);
  assert.deepEqual(printed, ['A > b FAILED', 'next', 'The tests failed after 0:00 minutes']);
});

test('in CI the warning is an annotation, a line of the summary and an output', () => {
  const environment = {
    GITHUB_ACTIONS: 'true',
    GITHUB_OUTPUT: path.join(root, 'output'),
    GITHUB_STEP_SUMMARY: path.join(root, 'summary'),
  };
  const printed = [];
  const text = 'Tests took 6:10 of 10:30 minutes, more than half of the limit';
  report({ code: 0, seconds: 370 }, 630, environment, (line) => printed.push(line));
  assert.deepEqual(printed, [`::warning::${text}`]);
  assert.equal(fs.readFileSync(environment.GITHUB_STEP_SUMMARY, 'utf8'), `⚠️ ${text}\n`);
  assert.equal(fs.readFileSync(environment.GITHUB_OUTPUT, 'utf8'), `time=${text}\n`);
});
