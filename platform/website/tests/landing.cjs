// From the repo root, use a temporary Playwright install and an installed Chrome.
// In PowerShell, set CHROME_PATH to use a specific Chromium executable.
//   $qa = Join-Path $env:TEMP 'recreated-site-tests'
//   npm install --prefix $qa --no-save --no-package-lock --ignore-scripts playwright-core@1.66.0
//   $env:NODE_PATH = Join-Path $qa 'node_modules'
//   node platform/website/tests/landing.cjs
// All requests are intercepted. No server, Telegram account or installer is needed.
const assert = require('node:assert/strict');
const path = require('node:path');
const { chromium } = require('playwright-core');

const publicDir = path.resolve(__dirname, '../public');
const origin = 'http://localhost';
const windows = 'https://api.recreated.ru/launcher/latest/RE-CREATED-Launcher-x64-setup.exe';
const version = '999.0.1';
const mac = 'https://api.recreated.ru/launcher/macos-aarch64/versions/' + version + '/RE-CREATED-Launcher-aarch64.app.zip';
const registration = {
  registrationId: '11111111-2222-3333-4444-555555555555',
  telegramDeepLink: 'https://t.me/testbot?start=' + 'a'.repeat(32),
  pollingToken: 'b'.repeat(32),
  verificationCode: 'ABC23-DEF45'
};

async function serveFixture(route, state) {
  const request = route.request();
  const url = new URL(request.url());
  const name = url.pathname;
  if ([windows, mac].includes(url.href)) {
    return route.fulfill({ body: 'Mock download', headers: { 'Content-Disposition': 'attachment; filename="mock.txt"' } });
  }
  if (url.origin !== origin) throw Error('Unexpected origin ' + url.origin);
  assert.doesNotMatch(name, /^\/(?:railway|city-story|community)\.(?:js|css)$/, 'Old demo requested');
  assert.doesNotMatch(name, /^\/assets\/(?:viaduct|morning-train|opening-day|rail-yard|depot)\.jpg$/, 'Old artwork requested');
  if (name === '/api/website/players') {
    return route.fulfill({ json: { state: 'ONLINE', playersOnline: 2, playersMax: 100, names: ['Ana', 'Max'] } });
  }
  if (name === '/api/launcher/news') {
    return route.fulfill({ json: [{ title: 'Пробный рейс', body: 'Маршрут открыт.', publishedAt: '2026-01-01T10:00:00Z' }] });
  }
  if (name === '/downloads/macos.json') {
    await state.manifest;
    return route.fulfill({ json: { manifest: { approved: true, version, installerUrl: mac } } });
  }
  if (name === '/api/website/referrals') {
    assert.equal(request.method(), 'POST');
    const visit = request.postDataJSON();
    assert.equal(visit.referral, 'landing');
    assert.match(visit.visitId, /^[0-9a-f-]{36}$/);
    if (state.visitId) assert.equal(visit.visitId, state.visitId);
    state.visitId = visit.visitId;
    return route.fulfill({ status: 503 });
  }
  if (name === '/api/registrations') {
    assert.equal(request.method(), 'POST');
    assert.ok(state.visitId);
    assert.equal(request.postDataJSON().referral, 'landing');
    assert.equal(request.postDataJSON().visitId, state.visitId);
    state.signups++;
    if (state.signups === 1) return route.fulfill({ status: 409, json: { code: 'USERNAME_UNAVAILABLE' } });
    return route.fulfill({ json: { ...registration, expiresAt: new Date(Date.now() + 900000).toISOString() } });
  }
  if (name === '/api/registrations/' + registration.registrationId) {
    assert.equal(request.method(), 'GET');
    assert.equal(request.headers().authorization, 'Bearer ' + registration.pollingToken);
    return route.fulfill({ json: { state: state.confirmed ? 'COMPLETED' : 'PENDING' } });
  }
  const file = path.resolve(publicDir, name === '/' ? 'index.html' : '.' + decodeURIComponent(name));
  assert(file.startsWith(publicDir + path.sep) && request.method() === 'GET', 'Unexpected request ' + name);
  return route.fulfill({ path: file, headers: {
    'Content-Security-Policy': "default-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'"
  } });
}

async function exerciseLayout(page) {
  await page.evaluate(async () => { await document.fonts.ready; });
  const missing = await page.locator('a[href^="#"]').evaluateAll(anchors =>
    anchors.map(a => a.hash.slice(1)).filter(id => !document.getElementById(id)));
  assert.deepEqual(missing, [], 'Broken internal links');
  assert.equal(await page.locator('#freight, #city-story, #routes').count(), 0);
  for (const [width, height] of [[320, 640], [768, 1024], [1024, 768], [1440, 900], [390, 844]]) {
    await page.setViewportSize({ width, height });
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
    assert(overflow <= 0, 'Horizontal overflow at ' + width + 'px');
    for (const selector of ['.actions [data-play]', '.actions [href="#launcher"]:not([data-play])', '.light-switch', '.motion-switch']) {
      const box = await page.locator(selector).boundingBox();
      assert(box && box.x >= -1 && box.x + box.width <= width + 1, selector + ' clipped at ' + width + 'px');
    }
  }
  await page.click('.light-switch');
  assert(await page.locator('#recreated-opening.night').isVisible());
  await page.click('.light-switch');
  assert.equal(await page.locator('#recreated-opening.night').count(), 0);
  const motion = page.locator('.motion-switch');
  assert.equal(await motion.getAttribute('aria-pressed'), 'false', 'Animation should respect reduced motion');
  await motion.click();
  assert.equal(await motion.getAttribute('aria-pressed'), 'true');
  await motion.click();
  assert.equal(await motion.getAttribute('aria-pressed'), 'false');
  await page.click('.menu-toggle');
  await page.click('#navigation [href="#bulletin"]');
  await page.waitForURL('**/#bulletin');
  assert.equal(await page.getAttribute('.menu-toggle', 'aria-expanded'), 'false');
  await page.click('#headlines summary');
  assert.equal(await page.locator('#headlines details[open] p').innerText(), 'Маршрут открыт.');
  assert.equal(await page.locator('#passengers li').count(), 2);
  await page.click('.menu-toggle');
  await page.click('#navigation [href="#help"]');
  await page.waitForURL('**/#help');
  const question = page.locator('#help details').filter({ has: page.locator('[data-play]') }).first();
  await question.locator('summary').click();
  await question.locator('[data-play]').click();
  await page.waitForSelector('#start[open]');
  await page.keyboard.press('Escape');
}

async function exerciseSignup(page, state) {
  const field = selector => page.locator('#signup ' + selector);
  await page.click('.actions [data-play]');
  await page.waitForSelector('#start[open]');
  const links = page.locator('[data-mac-download]');
  assert.equal(await links.count(), 2);
  const fallback = await links.first().getAttribute('href');
  assert.match(fallback, /^https:\/\/api\.recreated\.ru\/launcher\/macos-aarch64\/versions\/\d+\.\d+\.\d+\/RE-CREATED-Launcher-aarch64\.app\.zip$/);
  assert.equal(await links.last().getAttribute('href'), fallback);
  state.release();
  await page.waitForFunction(url => document.querySelectorAll('[data-mac-download][href="' + url + '"]').length === 2, mac);
  await page.click('.signup-link');
  for (const login of ['AlreadyTaken', 'RailPilot']) {
    await field('[name=username]').fill(login);
    await field('[name=password]').fill('offline-test-only');
    await field('[type=submit]').click();
    if (login === 'AlreadyTaken') {
      await field('[role=alert]').waitFor();
      assert.match(await field('[role=alert]').innerText(), /занят/);
      assert.equal(await field('[name=password]').inputValue(), '');
    }
  }
  await field('.verification a').waitFor();
  assert.equal(await field('.verification a').getAttribute('href'), registration.telegramDeepLink);
  assert(await page.locator('#signup').evaluate(el => el.scrollWidth <= el.clientWidth), 'Signup overflows');
  await field('.signup-close').click();
  state.confirmed = true;
  await page.click('.signup-link');
  await page.click('#signup-done');
  await page.waitForSelector('#start .account-ready');
  assert.equal(state.signups, 2, 'Resuming should poll the original request');
  assert(await page.locator('.signup-link').isHidden());
  await page.click('.start-close');
  await page.click('.actions [href="#launcher"]:not([data-play])');
  await page.waitForURL('**/#launcher');
  assert.equal(await page.locator('dialog[open]').count(), 0);
  for (const url of [windows, mac]) {
    const [download] = await Promise.all([
      page.waitForEvent('download'),
      page.locator('#launcher a').filter({ hasText: url === windows ? 'Windows' : 'macOS' }).click()
    ]);
    assert.equal(download.url(), url);
  }
}

async function exerciseWorld(page) {
  const tabs = page.locator('#world [role="tab"]');
  const panels = page.locator('#world [role="tabpanel"]');
  assert.equal(await tabs.count(), 5);
  assert.equal(await panels.count(), 5);
  const checkSelection = async index => {
    const selected = tabs.nth(index);
    assert.equal(await page.locator('#world [role="tab"][aria-selected="true"]').count(), 1);
    assert.equal(await selected.getAttribute('aria-selected'), 'true');
    const visible = page.locator('#world [role="tabpanel"]:not([hidden])');
    assert.equal(await visible.count(), 1);
    assert(await visible.isVisible());
    const panelId = await selected.getAttribute('aria-controls');
    assert(panelId && panelId === await visible.getAttribute('id'), 'Tab targets the wrong panel');
    return panelId;
  };
  const visited = new Set();
  for (let index = 0; index < 5; index++) {
    await tabs.nth(index).click();
    visited.add(await checkSelection(index));
  }
  assert.equal(visited.size, 5);
  await page.keyboard.press('ArrowLeft');
  await checkSelection(3);
  await page.keyboard.press('ArrowRight');
  await checkSelection(4);
}

async function smoke() {
  const browser = await chromium.launch(process.env.CHROME_PATH
    ? { executablePath: process.env.CHROME_PATH } : { channel: 'chrome' });
  const failures = [];
  const state = { signups: 0, confirmed: false };
  state.manifest = new Promise(resolve => { state.release = resolve; });
  try {
    const context = await browser.newContext({ offline: true, reducedMotion: 'reduce', serviceWorkers: 'block' });
    await context.route('**/*', route => serveFixture(route, state).catch(error => {
      failures.push(String(error));
      return route.abort();
    }));
    const page = await context.newPage();
    page.setDefaultTimeout(6000);
    page.on('pageerror', error => failures.push(String(error)));
    await page.goto(origin + '/?ref=Landing', { waitUntil: 'domcontentloaded' });
    await page.evaluate(() => history.replaceState(null, '', '/'));
    await exerciseLayout(page);
    await exerciseSignup(page, state);
    await exerciseWorld(page);
    assert.deepEqual(failures, []);
    console.log('Landing smoke passed: 5 viewports, scene controls, world tabs, menu, news, FAQ, referrals, signup and downloads.');
  } finally {
    state.release();
    await browser.close();
  }
}

smoke().catch(error => { console.error(error); process.exitCode = 1; });
