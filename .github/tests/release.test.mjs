import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { test } from 'node:test';

const workflow = fs.readFileSync(new URL('../workflows/release.yml', import.meta.url), 'utf8');
const script = workflow.split('Compare with the previous version')[1].split('run: |\n')[1].split('\n  publish:')[0];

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
