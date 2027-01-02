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

const device = fs.readFileSync(new URL('../workflows/device.yml', import.meta.url), 'utf8');
const jobOf = (text, name) => text.split(`\n  ${name}:\n`)[1].split(/\n {2}\S/)[0];
const job = (name) => jobOf(workflow, name);
const deviceJob = (name) => jobOf(device, name);

test('the packages are published as a pre-release before the test, and only with the key of the releases', () => {
  assert.match(deviceJob('publish'), /\n {4}needs: build\n/);
  assert.match(deviceJob('publish'), /\n {4}if: inputs\.signed\n/);
  assert.match(deviceJob('publish'), /gh release create .* --prerelease /);
  assert.match(deviceJob('test'), /\n {4}needs: build\n/);
  // A run that waits for the test of an older version would publish late.
  assert.doesNotMatch(workflow, /\nconcurrency:/);
});

for (const [current, flag] of [
  ['v1.0.9', true],
  ['v1.0.10', true],
  ['v1.0.11', false],
]) {
  test(`v1.0.10 after the test, while ${current} is the latest release`, (t) => {
    const cwd = fs.mkdtempSync(path.join(os.tmpdir(), 'unitcast-latest-'));
    t.after(() => fs.rmSync(cwd, { recursive: true }));
    const gh = `#!/bin/sh\nif [ "$2" = view ]; then echo ${current}; else echo "$*" > calls; fi\n`;
    fs.writeFileSync(path.join(cwd, 'gh'), gh, { mode: 0o755 });
    const env = { ...process.env, PATH: `${cwd}:${process.env.PATH}`, GITHUB_REPOSITORY: 'a/b', TAG: 'v1.0.10' };
    execFileSync('bash', ['-eo', 'pipefail', '-c', job('latest').split('run: |\n')[1]], { cwd, env });
    const call = `release edit v1.0.10 --repo a/b --prerelease=false --latest=${flag}\n`;
    assert.equal(fs.readFileSync(path.join(cwd, 'calls'), 'utf8'), call);
  });
}

test('a release needs the tests on the devices', () => {
  assert.match(job('device'), /uses: \.\/\.github\/workflows\/device\.yml/);
  assert.match(job('latest'), /needs: \[version, device\]/);
  // With `if: always()` or the like, the job would run after a failure too.
  assert.doesNotMatch(job('latest'), /\n {4}if:|continue-on-error/);
  assert.doesNotMatch(deviceJob('test'), /continue-on-error/);
});

test('a release grants what the jobs on the devices ask for', () => {
  const permissions = (text) => [...text.matchAll(/^ *([a-z-]+): (read|write)$/gm)].map(([, name, access]) => [name, access]);
  const granted = new Map(permissions(job('device')));
  const asked = permissions(device);
  assert.ok(asked.length > 1);
  for (const [name, access] of asked) {
    assert.ok([access, 'write'].includes(granted.get(name)), `${name}: ${access}`);
  }
});

test('a release publishes only the files of the build, which are tested', (t) => {
  const publish = deviceJob('publish');
  assert.doesNotMatch(publish + job('latest'), /gradlew|checkout/);
  const check = publish.split('packages of the build\n        env:')[1].split('run: |\n')[1].split('\n\n')[0];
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
