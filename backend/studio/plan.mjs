import {readFileSync} from 'node:fs';
import {plan} from './spec.mjs';

try {
  const input=JSON.parse(readFileSync('input.json','utf8'));
  process.stdout.write(JSON.stringify(plan(input)));
} catch {
  process.exitCode=1;
}
