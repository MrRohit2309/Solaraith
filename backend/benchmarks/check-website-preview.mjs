import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { mkdir, mkdtemp, readFile, readdir, rm, writeFile } from 'node:fs/promises';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { makeWebsitePreviewDocument, STORAGE_MESSAGE } from '../../src/components/dashboard/websitePreviewDocument.ts';

const chrome = process.argv[2];
assert.ok(chrome, 'Provide an installed Chromium executable.');
const eventFlowDist = process.argv[3];
let eventFlow;
if (eventFlowDist) {
  const assets = join(eventFlowDist, 'assets');
  const names = await readdir(assets);
  const script = names.filter(name => /^[\w-]+\.js$/.test(name));
  const stylesheet = names.filter(name => /^[\w-]+\.css$/.test(name));
  assert.equal(script.length, 1);
  assert.equal(stylesheet.length, 1);
  eventFlow = {
    script: await readFile(join(assets, script[0]), 'utf8'),
    stylesheet: await readFile(join(assets, stylesheet[0]), 'base64'),
  };
}
const profile = await mkdtemp(join(tmpdir(), 'solaraith-preview-chrome-'));
let blockedApiHits = 0;
let finish;
const result = new Promise(resolve => { finish = resolve; });
const server = createServer((request, response) => {
  if (request.url?.startsWith('/result?')) {
    finish(request.url.slice('/result?'.length));
    response.writeHead(204).end();
    return;
  }
  if (request.url !== '/') {
    if (request.url === '/privileged') blockedApiHits++;
    response.writeHead(404).end();
    return;
  }
  const origin = 'http://' + request.headers.host;
  const eventFlowCheck = eventFlow ? `
    const wait = () => new Promise(resolve => setTimeout(resolve, 50));
    const button = text => [...document.querySelectorAll('button')].find(b => b.textContent.trim() === text);
    await wait();
    // Two stored EventFlow revisions use different card markup and seed categories.
    const gridRevision = document.body.textContent.includes('Sonic Wave Music Festival');
    const cards = () => document.querySelectorAll(gridRevision ? 'main .grid > .group' : '.event-card');
    results.eventFlow = document.body.textContent.includes('EventFlow') && cards().length === 6;
    button('Music')?.click();
    await wait();
    results.filter = gridRevision
      ? cards().length === 1 && cards()[0].textContent.includes('Sonic Wave Music Festival')
      : cards().length === 2;
    if (gridRevision) cards()[0]?.click();
    else button('Register')?.click();
    await wait();
    const form = document.querySelector('form');
    form?.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    await wait();
    results.form = !!form && document.body.textContent.includes(gridRevision ? 'Please fill in all fields.' : 'Please enter your full name.');
  ` : '';
  const script = `
    const results = { saved: localStorage.getItem('registration') === 'fixture' };
    for (const [key, access] of Object.entries({
      parentStorage: () => parent.sessionStorage.getItem('fixture-token'),
      hostCookie: () => document.cookie,
      nativeSession: () => sessionStorage
    })) {
      try { access(); results[key] = false; } catch { results[key] = true; }
    }
    try { await fetch('/privileged'); results.csp = false; } catch { results.csp = true; }
    ${eventFlowCheck}
    localStorage.setItem('registration', 'updated');
    parent.postMessage({ fixtureResults: results }, ${JSON.stringify(origin)});
  `;
  const doc = makeWebsitePreviewDocument({
    script: Buffer.from((eventFlow ? eventFlow.script + '\n' : '') + script).toString('base64'),
    stylesheet: eventFlow?.stylesheet ?? Buffer.from('body { color: black; }').toString('base64'),
  }, '[["registration","fixture"]]', origin);
  const encoded = Buffer.from(doc).toString('base64');
  response.writeHead(200, { 'Content-Type': 'text/html', 'Set-Cookie': 'fixture-cookie=fixture; Path=/' }).end(`
    <!doctype html><html><body data-result="pending"><script>
      sessionStorage.setItem('fixture-token', 'fixture');
      const iframe = document.createElement('iframe');
      iframe.setAttribute('sandbox', 'allow-scripts');
      let stored = false;
      addEventListener('message', ({ origin, source, data }) => {
        if (origin !== 'null' || source !== iframe.contentWindow) return;
        if (data.type === ${JSON.stringify(STORAGE_MESSAGE)}) {
          stored ||= data.snapshot.includes('[["registration","updated"]');
        }
        if (data.fixtureResults) {
          const results = data.fixtureResults;
          const passed = stored && ['saved', 'parentStorage', 'hostCookie', 'nativeSession', 'csp',
              ...${JSON.stringify(eventFlow ? ['eventFlow', 'filter', 'form'] : [])}]
            .every(key => results[key] === true);
          void fetch('/result?' + (passed ? 'pass' : encodeURIComponent(JSON.stringify(results))));
        }
      });
      iframe.srcdoc = new TextDecoder().decode(Uint8Array.from(atob('${encoded}'), byte => byte.charCodeAt(0)));
      document.body.append(iframe);
    </script></body></html>
  `);
});

try {
  await new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(0, '127.0.0.1', resolve);
  });
  const defaultProfile = join(profile, 'Default');
  await mkdir(defaultProfile);
  await writeFile(join(defaultProfile, 'Preferences'), JSON.stringify({
    credentials_enable_service: false,
    profile: { password_manager_enabled: false },
    autofill: { profile_enabled: false, credit_card_enabled: false },
  }));
  const credentialFlags = process.platform === 'darwin' ? ['--use-mock-keychain']
    : process.platform === 'linux' ? ['--password-store=basic'] : [];
  const child = spawn(chrome, [
    ...credentialFlags, '--disable-sync', '--disable-extensions',
    '--headless', '--disable-gpu', '--disable-background-networking', '--disable-component-update',
    '--no-first-run', '--no-default-browser-check', '--no-proxy-server',
    '--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1', '--remote-debugging-port=0',
    '--user-data-dir=' + profile, 'http://127.0.0.1:' + server.address().port + '/',
  ], { env: { HOME: profile, TMPDIR: profile, PATH: '/usr/bin:/bin' } });
  let diagnostics = '';
  child.stderr.on('data', chunk => { diagnostics += chunk; });
  const timer = setTimeout(() => finish('timeout'), 30_000);
  const exit = new Promise(resolve => {
    child.once('error', error => resolve('Could not start Chromium: ' + error.message));
    child.once('close', code => resolve('Chromium exited: ' + code));
  });
  const outcome = await Promise.race([result, exit]);
  clearTimeout(timer);
  child.kill();
  await exit;
  assert.equal(outcome, 'pass', diagnostics.slice(0, 1800));
  assert.equal(blockedApiHits, 0);
  if (eventFlow) console.log('PASS: existing EventFlow bundle rendered, filtered events, and validated the registration form.');
  console.log('PASS: opaque iframe, blocked parent storage and cookies, blocked API access, scoped preview storage.');
} finally {
  server.close();
  await rm(profile, { recursive: true, force: true });
}
