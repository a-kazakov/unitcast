import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { test } from 'node:test';

const workflow = fs.readFileSync(new URL('../workflows/release.yml', import.meta.url), 'utf8');
const script = workflow.split('Compare with the previous version')[1].split('run: |\n')[1].split(/\n {2}\S/)[0];

test('the version check runs even for a large move', () => {
  assert.doesNotMatch(workflow.split('workflow_dispatch:')[0], /paths:/);
});

for (const [file, previous, publish] of [
  ['version.properties', '1.0.0', true],
  ['android/version.properties', '1.0.0', true],
  ['android/version.properties', '1.0.1', false],
]) {
  test(`compare 1.0.1 with ${file} at ${previous}`, (t) => {
    const cwd = fs.mkdtempSync(path.join(os.tmpdir(), 'unitcast-release-'));
    t.after(() => fs.rmSync(cwd, { recursive: true }));
    const git = (...args) => execFileSync('git', args, { cwd });
    git('init', '--quiet');
    fs.mkdirSync(path.join(cwd, 'android'));
    fs.writeFileSync(path.join(cwd, file), `versionName=${previous}\n`);
    git('add', file);
    git('-c', 'user.name=Test', '-c', 'user.email=test@example.org', 'commit', '--quiet', '-m', 'Previous version');
    fs.writeFileSync(path.join(cwd, 'android/version.properties'), 'versionName=1.0.1\n');
    const output = path.join(cwd, 'output');
    execFileSync('bash', ['-eo', 'pipefail', '-c', script], {
      cwd,
      env: { ...process.env, BEFORE: 'HEAD', EVENT: 'push', GITHUB_OUTPUT: output },
    });
    assert.equal(fs.readFileSync(output, 'utf8'), `name=1.0.1\nrelease=${publish}\n`);
  });
}

const job = (name) => workflow.split(`\n  ${name}:\n`)[1].split(/\n {2}\S/)[0];

test('a release needs the tests on the devices', () => {
  assert.match(job('device'), /uses: \.\/\.github\/workflows\/device\.yml/);
  assert.match(job('publish'), /needs: \[version, device\]/);
  // With `if: always()` or the like, the job would run after a failure too.
  assert.doesNotMatch(job('publish'), /\n {4}if:|continue-on-error/);
});

test('a release lets the tests read what they ask for', () => {
  const called = fs.readFileSync(new URL('../workflows/device.yml', import.meta.url), 'utf8');
  const asked = called.split('\npermissions:\n')[1].split('\n\n')[0].trim().split('\n').map((line) => line.trim());
  const granted = job('device').split('\n    permissions:\n')[1].split(/\n {4}\S/)[0];
  for (const permission of asked) assert.ok(granted.split('\n').some((line) => line.trim() === permission), permission);
});

test('a release publishes only the files that were tested', (t) => {
  const publish = job('publish');
  assert.doesNotMatch(publish, /gradlew|checkout/);
  const check = publish.split('tested packages\n        env:')[1].split('run: |\n')[1].split('\n\n')[0];
  const cwd = fs.mkdtempSync(path.join(os.tmpdir(), 'unitcast-packages-'));
  t.after(() => fs.rmSync(cwd, { recursive: true }));
  const names = ['unitcast-mapping.txt.gz', 'unitcast.aab', 'unitcast.apk'];
  const run = () => {
    for (const name of names) fs.writeFileSync(path.join(cwd, name), name);
    const CHECKSUMS = execFileSync('sha256sum', names, { cwd, encoding: 'utf8' });
    return { ...process.env, CHECKSUMS, TAG: 'v1.0.1' };
  };
  const options = { cwd, stdio: 'pipe' };
  execFileSync('bash', ['-eo', 'pipefail', '-c', check], { ...options, env: run() });
  assert.deepEqual(fs.readdirSync(cwd).sort(), [
    'unitcast-v1.0.1-mapping.txt.gz',
    'unitcast-v1.0.1.aab',
    'unitcast-v1.0.1.apk',
  ]);
  const env = run();
  fs.appendFileSync(path.join(cwd, 'unitcast.apk'), 'changed');
  assert.throws(() => execFileSync('bash', ['-eo', 'pipefail', '-c', check], { ...options, env }));
});
