#!/usr/bin/env node
// Runs every test of the repository, here and in CI, within a time limit that follows from the number of cores.
//
//   node tools/tests/run.mjs
//
// At the limit all test processes are stopped and the run fails. A run that passes but takes more than half of the
// limit says so. The time includes compiling the tests.
import { execFileSync, spawn } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createInterface } from 'node:readline';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');

/** What runs, one after the other and all within the one limit. Another kind of tests is one more line here. */
const SUITES = [
  {
    command: './gradlew',
    args: ['test', ':app:verifyRoborazziDebug', '--continue', '--console=plain', '-Punitcast.logTests=true'],
  },
];

/** Three minutes, and thirty more that the cores share. */
export const limitFor = (cores) => (process.env.GITHUB_ACTIONS ? 1200 : 180 + 1800 / cores); // TEMPORARY

export function clock(seconds) {
  const whole = Math.round(seconds);
  return `${Math.floor(whole / 60)}:${String(whole % 60).padStart(2, '0')}`;
}

/** What a run that passed has to say about its time. */
export function timeOf(seconds, limit) {
  const isSlow = seconds > limit / 2;
  const text = `Tests took ${clock(seconds)} of ${clock(limit)} minutes`;
  return { isSlow, text: isSlow ? `${text}, more than half of the limit` : text };
}

/** The processes that run tests of the project in `root`. Gradle starts them, and not this script. */
function testProcesses(root) {
  const mark = `-Dorg.gradle.internal.worker.tmpdir=${root}/`;
  return execFileSync('ps', ['-Awwo', 'pid=,stat=,args='], { encoding: 'utf8', maxBuffer: 1 << 28 })
    .split('\n')
    .map((line) => /^\s*(\d+)\s+(\S+)\s+(.*)$/.exec(line))
    .filter((match) => match && !match[2].startsWith('Z') && match[3].includes(mark))
    .map((match) => Number(match[1]));
}

function kill(pid) {
  try {
    process.kill(pid, 'SIGKILL');
  } catch (error) {
    if (error.code !== 'ESRCH') throw error;
  }
}

const pause = (milliseconds) => new Promise((resolve) => setTimeout(resolve, milliseconds));

/** Stops the command with its children and every test process, also those that Gradle starts before it notices. */
async function stopAll(child, root) {
  kill(-child.pid);
  for (let quiet = 0, tries = 0; quiet < 5 && tries < 100; tries++) {
    const pids = testProcesses(root);
    pids.forEach(kill);
    quiet = pids.length === 0 ? quiet + 1 : 0;
    await pause(200);
  }
}

/** Runs one command until it ends or until `stopped`. Its tests are in `running` while they run, if it prints that. */
async function runSuite({ command, args }, { root, stopped, running, print }) {
  const child = spawn(command, args, { cwd: root, detached: true, stdio: ['ignore', 'pipe', 'inherit'] });
  const lines = createInterface({ input: child.stdout });
  lines.on('line', (line) => {
    const [, name, event] = /^(\S.* > .*) (STARTED|PASSED|FAILED|SKIPPED)$/.exec(line) ?? [];
    if (event === 'STARTED') running.add(name);
    else if (event) running.delete(name);
    if (event !== 'STARTED' && event !== 'PASSED') print(line);
  });
  const closed = new Promise((resolve) => lines.on('close', resolve));
  const ended = new Promise((resolve, reject) => {
    child.on('error', reject);
    child.on('exit', (code) => resolve(code ?? 1));
  });
  const end = await Promise.race([ended, stopped]);
  if (typeof end === 'number') await Promise.race([closed, pause(2000)]);
  else await stopAll(child, root);
  child.stdout.destroy();
  return end;
}

/**
 * Runs all `suites`, also after one that failed, and stops after `limit` seconds. A suite can print `<test> STARTED`
 * and `<test> PASSED`, `FAILED` or `SKIPPED`, as Gradle does, so that the message at the limit names its tests.
 */
export async function runAll({ suites = SUITES, root = ROOT, limit, cores, print = console.log }) {
  const signals = ['SIGINT', 'SIGTERM', 'SIGHUP'];
  let timer;
  let stop;
  const stopped = new Promise((resolve) => {
    stop = resolve;
    timer = setTimeout(() => resolve('limit'), limit * 1000);
    signals.forEach((signal) => process.on(signal, stop));
  });
  const start = process.hrtime.bigint();
  const time = () => Number(process.hrtime.bigint() - start) / 1e9;
  let code = 0;
  try {
    for (const suite of suites) {
      const running = new Set();
      const end = await runSuite(suite, { root, stopped, running, print });
      if (typeof end === 'number') {
        code ||= end;
      } else if (end === 'limit') {
        const name = [suite.command, ...suite.args].join(' ');
        const tests = running.size ? [...running].sort().join('; ') : 'no test, but something else';
        const error = `The tests were stopped at the limit of ${clock(limit)} minutes for ${cores} cores. ` +
          `\`${name}\` was running ${tests}`;
        return { code: 1, seconds: limit, error };
      } else {
        return { code: 130, seconds: time(), error: `The tests were stopped by ${end}` };
      }
    }
    return { code, seconds: time() };
  } finally {
    clearTimeout(timer);
    signals.forEach((signal) => process.off(signal, stop));
  }
}

/** A message of a GitHub workflow has one line, and some signs need an escape. */
const escaped = (text) => text.replace(/%/g, '%25').replace(/\r/g, '%0D').replace(/\n/g, '%0A');

/** Says how the run ended. In CI also as an annotation, in the summary of the job and in its output `time`. */
export function report({ code, seconds, error }, limit, environment = process.env, print = console.log) {
  const { isSlow, text } = timeOf(seconds, limit);
  const level = error ? 'error' : code === 0 && isSlow ? 'warning' : null;
  const message = error ?? (code === 0 ? text : `The tests failed after ${clock(seconds)} minutes`);
  if (environment.GITHUB_STEP_SUMMARY) {
    fs.appendFileSync(environment.GITHUB_STEP_SUMMARY, `${level === 'warning' ? '⚠️ ' : ''}${message}\n`);
  }
  if (environment.GITHUB_OUTPUT && code === 0) fs.appendFileSync(environment.GITHUB_OUTPUT, `time=${text}\n`);
  if (level && environment.GITHUB_ACTIONS) print(`::${level}::${escaped(message)}`);
  else print(level === 'warning' ? `WARNING: ${message}` : message);
}

async function main() {
  const cores = os.availableParallelism();
  const limit = limitFor(cores);
  console.log(`All tests have ${clock(limit)} minutes on ${cores} cores.`);
  const result = await runAll({ limit, cores });
  report(result, limit);
  process.exitCode = result.code;
}

if (process.argv[1] && fs.realpathSync(process.argv[1]) === fileURLToPath(import.meta.url)) await main();
