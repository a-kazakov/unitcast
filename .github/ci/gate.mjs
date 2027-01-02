// The result of ci. Every job has to be green, and only a job that plan.mjs did not ask for may be left out.
import { pathToFileURL } from 'node:url';
import { AREAS } from './plan.mjs';

/** What is wrong with the `needs` of the last job. */
export function problems(needs) {
  const { plan, ...jobs } = needs;
  if (plan?.result !== 'success') return [`plan: ${plan?.result}`];
  return AREAS.flatMap((area) => {
    const planned = plan.outputs[area];
    const result = jobs[area]?.result;
    const isRight = result === 'success' || (result === 'skipped' && planned === 'false');
    return isRight ? [] : [`${area}: ${result}, needed: ${planned}`];
  });
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  const found = problems(JSON.parse(process.env.NEEDS));
  found.forEach((problem) => console.log(`::error::${problem}`));
  process.exitCode = found.length ? 1 : 0;
}
