import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { mkdtemp, readFile, readdir, rm } from 'node:fs/promises';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { makeWebsitePreviewDocument, STORAGE_MESSAGE } from '../../src/components/dashboard/websitePreviewDocument.ts';

const [chrome, dist] = process.argv.slice(2);
assert.ok(chrome && dist, 'Supply a Chromium executable and the isolated EventFlow dist directory.');
const assets = join(dist, 'assets');
const names = await readdir(assets);
function asset(extension) {
  const matches = names.filter(name => name.endsWith(extension));
  assert.equal(matches.length, 1);
  return join(assets, matches[0]);
}
const source = await readFile(asset('.js'), 'utf8');
const stylesheet = await readFile(asset('.css'), 'base64');
const profile = await mkdtemp(join(tmpdir(), 'solaraith-local-preview-'));
let privilegedHits = 0;
let finish;
const result = new Promise(resolve => { finish = resolve; });

function checks(phase, origin) {
  return `
    void (async () => {
      const wait = (ms = 50) => new Promise(resolve => setTimeout(resolve, ms));
      const button = (text) => [...document.querySelectorAll('button')]
        .find(element => element.textContent.trim().startsWith(text));
      const text = () => document.body.textContent;
      const check = (value, label) => { if (!value) throw Error(label); };
      const cards = () => [...document.querySelectorAll('.grid > .group')];
      const input = (field, value) => {
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(field, value);
        field.dispatchEvent(new Event('input', { bubbles: true }));
      };
      const submit = () => document.querySelector('form').dispatchEvent(new Event('submit', {
        bubbles: true, cancelable: true
      }));
      const send = (payload) => parent.postMessage({ eventFlowTest: payload }, ${JSON.stringify(origin)});
      const phase = ${JSON.stringify(phase)};
      try {
        for (let retry = 0; retry < 50 && !button('Explore Events'); retry++) await wait();
        check(text().includes('EventFlow') && cards().length === 6, phase + ' renders six events');
        if (phase !== 'restore') {
          const grid = cards()[0].parentElement;
          const columns = getComputedStyle(grid).gridTemplateColumns.trim().split(/\\s+/).length;
          check(columns === (phase === 'mobile' ? 1 : phase === 'tablet' ? 2 : 3),
            phase + ' responsive column count was ' + columns);
          check(document.documentElement.scrollWidth <= innerWidth + 1, phase + ' horizontal overflow');
        }

        if (phase === 'desktop') {
          let blocked = 0;
          for (const access of [() => parent.sessionStorage.getItem('fixture-token'), () => document.cookie,
              () => sessionStorage, () => parent.document]) {
            try { access(); } catch { blocked++; }
          }
          check(blocked === 4, 'opaque preview blocks dashboard storage, cookies and DOM');
          try { await fetch('/privileged'); } catch { blocked++; }
          check(blocked === 5, 'preview CSP blocks API fetch');
          const search = document.querySelector('main input');
          input(search, 'Cloud Architecture'); await wait();
          check(cards().length === 1 && cards()[0].textContent.includes('Cloud Architecture'), 'event search');
          input(search, ''); await wait();
          button('Music').click(); await wait();
          check(cards().length === 1 && cards()[0].textContent.includes('Sonic Wave'), 'category filtering');
          cards()[0].click(); await wait();
          check(document.querySelector('.fixed h2')?.textContent.includes('Sonic Wave'), 'event details');
          submit(); await wait();
          check(text().includes('Please fill in all fields.'), 'empty registration validation');
          const fields = () => [...document.querySelectorAll('form input')];
          input(fields()[0], 'Offline Visitor'); input(fields()[1], 'invalid'); await wait();
          submit(); await wait();
          check(text().includes('Please enter a valid email address.'), 'email validation');
          input(fields()[1], 'offline@example.test'); await wait();
          check(document.querySelector('form').checkValidity(), 'valid form fields before submission');
          button('Confirm Registration').click(); await wait();
          check(text().includes('Successfully registered for the event!'),
            'registration confirmation: ' + document.querySelector('form')?.textContent.slice(0, 220));
          await wait(1700);
          check(localStorage.getItem('eventflow_registrations')?.includes('offline@example.test'), 'scoped localStorage write');
          cards()[0].click(); await wait();
          input(fields()[0], 'Offline Visitor'); input(fields()[1], 'offline@example.test'); await wait();
          fields()[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }));
          await wait();
          check(text().includes('This email is already registered for this event.'), 'duplicate registration prevention');
        }
        if (phase === 'restore') {
          button('My Registrations').click(); await wait();
          check(text().includes('offline@example.test'), 'registration persists after remount');
          button('Cancel Registration').click(); await wait();
          check(text().includes('No registrations yet'), 'registration cancellation');
          check(localStorage.getItem('eventflow_registrations') === '[]', 'cancellation updates storage');
        }
        send({ phase, passed: true });
      } catch (error) {
        send({ phase, passed: false, reason: error.message });
      }
    })();
  `;
}

const server = createServer((request, response) => {
  const origin = 'http://' + request.headers.host;
  const url = new URL(request.url, origin);
  if (url.pathname === '/fixture' || url.pathname === '/report') {
    let body = '';
    request.on('data', chunk => { body += chunk; });
    request.on('end', () => {
      if (url.pathname === '/report') {
        finish(JSON.parse(body));
        response.writeHead(204).end();
        return;
      }
      const { phase, initial } = JSON.parse(body);
      const script = source + '\n' + checks(phase, origin);
      response.writeHead(200, { 'Content-Type': 'text/plain' }).end(
        makeWebsitePreviewDocument({ script: Buffer.from(script).toString('base64'), stylesheet }, initial, origin),
      );
    });
    return;
  }
  if (url.pathname === '/privileged') privilegedHits++;
  if (url.pathname !== '/') return response.writeHead(404).end();

  const visual = url.searchParams.get('visual');
  if (visual === 'desktop' || visual === 'mobile') {
    const doc = makeWebsitePreviewDocument({ script: Buffer.from(source).toString('base64'), stylesheet }, '[]', origin);
    const width = visual === 'desktop' ? 1180 : 390;
    return response.writeHead(200, { 'Content-Type': 'text/html' }).end(`<!doctype html>
      <body style="margin:0;background:#0b1020">
      <iframe title="Website preview" sandbox="allow-scripts" style="width:${width}px;height:880px;border:0"
        srcdoc="${doc.replaceAll('&', '&amp;').replaceAll('"', '&quot;')}"></iframe></body>`);
  }

  response.writeHead(200, {
    'Content-Type': 'text/html', 'Set-Cookie': 'fixture-cookie=fixture; Path=/',
  }).end(`<!doctype html><body><script>
    sessionStorage.setItem('fixture-token', 'fixture');
    let initial = '[]';
    let iframe;
    const phases = [['desktop', 1180], ['tablet', 820], ['mobile', 390], ['restore', 1180]];
    const passed = [];
    const report = payload => fetch('/report', { method: 'POST', body: JSON.stringify(payload) });
    async function next() {
      iframe?.remove();
      const [phase, width] = phases.shift();
      const doc = await fetch('/fixture', {
        method: 'POST', body: JSON.stringify({ phase, initial })
      }).then(response => response.text());
      iframe = document.createElement('iframe');
      iframe.setAttribute('sandbox', 'allow-scripts');
      iframe.style.cssText = 'width:' + width + 'px;height:850px;border:0';
      iframe.srcdoc = doc;
      document.body.append(iframe);
    }
    addEventListener('message', ({ origin, source, data }) => {
      if (origin !== 'null' || source !== iframe?.contentWindow) return;
      if (data.type === ${JSON.stringify(STORAGE_MESSAGE)}) initial = data.snapshot;
      if (!data.eventFlowTest) return;
      if (!data.eventFlowTest.passed) { void report(data.eventFlowTest); return; }
      passed.push(data.eventFlowTest.phase);
      if (phases.length) void next(); else void report({ passed });
    });
    void next();
  </script></body>`);
});

function browserArgs(dir) {
  const credentials = process.platform === 'darwin' ? '--use-mock-keychain' : '--password-store=basic';
  return [credentials, '--headless', '--disable-gpu', '--disable-sync', '--disable-extensions',
    '--disable-background-networking', '--disable-component-update', '--no-first-run', '--no-proxy-server',
    '--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1', '--user-data-dir=' + dir];
}
function launch(dir, args) {
  return spawn(chrome, [...browserArgs(dir), ...args], { env: { HOME: dir, TMPDIR: dir, PATH: '/usr/bin:/bin' } });
}

try {
  await new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(0, '127.0.0.1', resolve);
  });
  const origin = 'http://127.0.0.1:' + server.address().port;
  const browser = launch(profile, ['--remote-debugging-port=0', origin]);
  const exit = new Promise(resolve => {
    browser.once('error', error => resolve({ failed: error.message }));
    browser.once('close', code => resolve({ failed: 'Chrome exited: ' + code }));
  });
  const timer = setTimeout(() => finish({ failed: 'Browser test timed out' }), 40_000);
  const outcome = await Promise.race([exit, result]);
  clearTimeout(timer);
  browser.kill();
  await exit;
  assert.deepEqual(outcome, { passed: ['desktop', 'tablet', 'mobile', 'restore'] });
  assert.equal(privilegedHits, 0);
  console.log('PASS: desktop/tablet/mobile, search, filters, details, validation, confirmation, duplicates, remount persistence, cancellation and sandbox.');

  if (process.argv[4]) {
    for (const [label, width] of [['desktop', 1180], ['mobile', 390]]) {
      const pictureProfile = await mkdtemp(join(tmpdir(), 'solaraith-local-screenshot-'));
      try {
        const target = join(process.argv[4], label + '.png');
        const picture = launch(pictureProfile, ['--window-size=' + width + ',890',
          '--virtual-time-budget=2500', '--screenshot=' + target, origin + '/?visual=' + label]);
        const code = await new Promise((resolve, reject) => {
          picture.once('error', reject);
          picture.once('close', resolve);
        });
        assert.equal(code, 0);
        assert.ok((await readFile(target)).length > 5000);
        console.log(target);
      } finally {
        await rm(pictureProfile, { recursive: true, force: true });
      }
    }
  }
} finally {
  server.close();
  await rm(profile, { recursive: true, force: true });
}
