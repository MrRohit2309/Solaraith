import {readFileSync} from 'node:fs';
import {plan} from './spec.mjs';
import {requirementCandidate,architectureCandidate} from './native-review.mjs';

try {
  const input=JSON.parse(readFileSync('input.json','utf8'));
  const result=input.reviewStage==='REQUIREMENT'?requirementCandidate(input)
    :input.reviewStage==='ARCHITECTURE'?architectureCandidate(input):plan(input);
  process.stdout.write(JSON.stringify(result));
} catch {
  process.exitCode=1;
}
