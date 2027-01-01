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
  if (name === '/api/website/gazette') return route.fulfill({ json: { current:false,observedAt:null,stories:[] } });
  if (name === '/api/website/cities') {
    assert.equal(request.method(), 'GET');
    assert.equal(request.headers().authorization, undefined);
    return route.fulfill({ json: state.board || {current:true,cities:[]} });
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
    assert.equal(request.postDataJSON().rulesAccepted, true);
    assert.equal(request.postDataJSON().visitId, state.visitId);
    assert.equal(request.postDataJSON().starterRoute, state.expectedRoute);
    assert.equal(request.postDataJSON().starterCity, state.expectedCity);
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

async function assertInSignup(page, selector) {
  const element = page.locator('#signup ' + selector);
  await element.waitFor();
  assert(await element.evaluate(el => {
    const box = el.getBoundingClientRect();
    const view = el.closest('dialog').getBoundingClientRect();
    return box.top >= view.top && box.bottom <= view.bottom && box.left >= view.left && box.right <= view.right;
  }), selector + ' is clipped by the registration dialog');
}

async function exerciseSignup(page, state) {
  const field = selector => page.locator('#signup ' + selector);
  await page.setViewportSize({ width: 320, height: 568 });
  await page.click('.actions [data-play]');
  await page.waitForSelector('#signup[open]');
  await assertInSignup(page, '[type=submit]');
  assert.equal(await page.locator('#start[open]').count(), 0);
  await field('[name=password]').fill('discard-if-leaving');
  await field('.existing-account').click();
  await page.waitForURL('**/#launcher');
  assert.equal(await page.locator('dialog[open]').count(), 0);
  await page.click('#launcher [data-play]');
  assert.equal(await field('[name=password]').inputValue(), '');
  const links = page.locator('[data-mac-download]');
  assert.equal(await links.count(), 2);
  const fallback = await links.first().getAttribute('href');
  assert.match(fallback, /^https:\/\/api\.recreated\.ru\/launcher\/macos-aarch64\/versions\/\d+\.\d+\.\d+\/RE-CREATED-Launcher-aarch64\.app\.zip$/);
  assert.equal(await links.last().getAttribute('href'), fallback);
  state.release();
  await page.waitForFunction(url => document.querySelectorAll('[data-mac-download][href="' + url + '"]').length === 2, mac);
  await field('[name=username]').fill('RailPilot');
  await field('[name=password]').fill('offline-test-only');
  await field('[type=submit]').click();
  assert.equal(state.signups, 0);
  assert.match(await field('[name=rulesAccepted]').evaluate(el => el.validationMessage), /принять правила сервера/);
  await page.route('**/server-rules.md', route => route.fulfill({
    contentType: 'text/html', body: '<html>gateway error</html>'
  }), { times: 1 });
  await field('.rules-agreement button').click();
  const rules = page.locator('#server-rules');
  await rules.getByRole('button', { name: 'Повторить' }).waitFor();
  assert.doesNotMatch(await rules.innerText(), /gateway|html/i);
  await page.keyboard.press('Enter');
  await page.locator('#server-rules h3').first().waitFor();
  assert.equal(await page.locator('#server-rules article').count(), 20);
  await page.keyboard.press('Escape');
  assert(await field('.rules-agreement button:focus').isVisible());
  await field('[name=rulesAccepted]').check();
  await page.setViewportSize({ width: 320, height: 480 });
  await field('[name=password]').fill('я'.repeat(37));
  await field('[type=submit]').click();
  await assertInSignup(page, '[role=alert]');
  const validation = await field('[role=alert]').innerText();
  assert.match(validation, /Пароль слишком длинный/);
  assert.doesNotMatch(validation, /байт|UTF-8|INVALID_PASSWORD/i);
  assert.equal(state.signups, 0);
  for (const login of ['AlreadyTaken', 'RailPilot']) {
    await field('[name=username]').fill(login);
    await field('[name=password]').fill('offline-test-only');
    await field('[type=submit]').click();
    if (login === 'AlreadyTaken') {
      await assertInSignup(page, '[role=alert]');
      await assertInSignup(page, '[name=username]');
      assert.match(await field('[role=alert]').innerText(), /занят/);
      assert.equal(await field('[name=password]').inputValue(), '');
      assert.equal(await field('[name=username]:focus').getAttribute('aria-errormessage'), 'signup-error');
    }
  }
  await assertInSignup(page, '.verification a');
  assert.equal(await field('[aria-invalid]').count(), 0);
  assert.equal(await field('.verification a').getAttribute('href'), registration.telegramDeepLink);
  assert(await page.locator('#signup').evaluate(el => el.scrollWidth <= el.clientWidth), 'Signup overflows');
  await field('canvas').waitFor();
  await page.setViewportSize({ width: 568, height: 320 });
  await assertInSignup(page, '.verification a');
  await assertInSignup(page, '[role=status]');
  await page.setViewportSize({ width: 390, height: 844 });
  await field('.verification summary').click();
  assert.equal(await field('.verification code').innerText(), registration.verificationCode);
  await page.evaluate(() => {
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true, value: { writeText: async value => { window.copiedCode = value; } }
    });
  });
  await field('.copy-command').click();
  assert.equal(await page.evaluate(() => window.copiedCode), registration.verificationCode);
  assert.match(await field('.copy-command').innerText(), /Код скопирован/);
  await page.evaluate(() => {
    navigator.clipboard.writeText = async () => { throw Error('denied'); };
  });
  await field('.copy-command').click();
  assert.match(await field('.copy-command').innerText(), /вручную/);
  await page.evaluate(() => { delete navigator.clipboard; delete window.copiedCode; });
  await field('.signup-close').click();
  state.confirmed = true;
  await page.click('.actions [data-play]');
  await page.waitForSelector('#start .account-ready');
  assert.equal(await page.locator('#signup[open]').count(), 0);
  assert(await page.locator('#start .launch-links').isVisible());
  await page.evaluate(() => {
    Object.defineProperty(navigator, 'share', { configurable: true, value: async data => { window.invite = data; } });
  });
  await page.click('#start .ready-invite button');
  assert.equal(await page.evaluate(() => window.invite.url), 'https://recreated.ru/#trip');
  await page.click('.start-close');
  await page.click('.actions [data-play]');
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

async function exerciseTickets(page, state) {
  state.confirmed = false;
  await page.setViewportSize({ width: 320, height: 568 });
  await page.goto(origin + '/?route=community&ref=Landing#trip');
  const trip = page.locator('#trip');
  const action = trip.locator('[data-play]');
  const signup = page.locator('#signup');
  const route = signup.locator('[name=starterRoute]');
  await trip.waitFor();
  assert.equal(await trip.locator('input:checked').inputValue(), 'community');
  assert.equal(await route.inputValue(), '', 'Viewing an invitation must not enroll the visitor');
  await action.click();
  await assertInSignup(page, '.signup-route');
  await assertInSignup(page, '[type=submit]');
  assert.equal(await route.inputValue(), 'community');
  await signup.locator('.signup-route button').click();
  assert.equal(await route.inputValue(), '');
  await page.keyboard.press('Escape');

  await page.evaluate(() => {
    Object.defineProperty(navigator, 'share', { configurable: true, writable: true, value: undefined });
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true, value: { writeText: async value => { window.invitation = value; } }
    });
  });
  for (const [id, key] of [['explore', 'F9'], ['city', 'F8'], ['community', 'O']]) {
    await trip.locator('label:has([value=' + id + '])').click();
    assert.equal(await trip.locator('kbd').textContent(), key);
    assert(await trip.evaluate(el => el.scrollWidth <= el.clientWidth));
    await trip.locator('.invite-copy').click();
    assert.equal(await page.evaluate(() => window.invitation), 'https://recreated.ru/?route=' + id + '#trip');
    const [download] = await Promise.all([page.waitForEvent('download'), trip.locator('.invite-image').click()]);
    assert.equal(download.suggestedFilename(), 'RECREATED-' + id + '.png');
    const chunks = [];
    for await (const chunk of await download.createReadStream()) chunks.push(chunk);
    const png = Buffer.concat(chunks);
    assert.equal(png.toString('hex', 0, 8), '89504e470d0a1a0a');
    assert.equal(png.readUInt32BE(16), 1296);
    assert.equal(png.readUInt32BE(20), 744);
  }
  await page.evaluate(() => { navigator.clipboard.writeText = async () => { throw Error('denied'); }; });
  await trip.locator('.invite-copy').click();
  await trip.locator('.trip-address').waitFor();
  assert.equal(await trip.locator('.trip-address').inputValue(), 'https://recreated.ru/?route=community#trip');
  await trip.locator('input:checked').focus();
  await page.keyboard.press('ArrowLeft');
  assert.equal(await trip.locator('input:checked').inputValue(), 'city');
  assert(await trip.locator('.trip-address').isHidden());
  state.expectedRoute = 'city';
  await action.click();
  await signup.locator('[name=username]').fill('TrackBuilder');
  await signup.locator('[name=password]').fill('offline-test-only');
  await signup.locator('[name=rulesAccepted]').check();
  await signup.locator('[type=submit]').click();
  await signup.locator('.verification a').waitFor();
  const started = state.signups;
  await page.keyboard.press('Escape');
  await trip.locator('label:has([value=explore])').click();
  state.confirmed = true;
  await action.click();
  await page.waitForSelector('#start .account-ready');
  assert.equal(await page.locator('#start .first-goal kbd').textContent(), 'F8');
  const ready = page.locator('#start .ready-invite');
  await ready.locator('button').click();
  await ready.locator('input').waitFor();
  assert.equal(await ready.locator('input').inputValue(), 'https://recreated.ru/?route=city#trip');
  await page.evaluate(() => {
    navigator.share = async data => { window.invite = data; };
  });
  await ready.locator('button').click();
  const invite = await page.evaluate(() => window.invite);
  assert.equal(invite.url, 'https://recreated.ru/?route=city#trip');
  assert.match(invite.text, /город/);
  assert.doesNotMatch(JSON.stringify(invite), /TrackBuilder|offline-test-only|ABC23|Landing|telegram|regist/i);
  assert(await ready.locator('input').isHidden());
  assert.equal(state.signups, started, 'Resuming a pending registration must keep the original ticket');
  state.expectedRoute = undefined;
  await page.goto(origin + '/?route=unknown#trip');
  await trip.waitFor();
  assert.equal(await trip.locator('input:checked').inputValue(), 'explore');
  assert.equal(await route.inputValue(), '');
}

async function exerciseCities(page, state) {
  const rows = ['build','rail','industry','community','build'].map((specialty, i) => ({
    id: '12345678-1000-4600-8800-10000000000' + i,
    name: ['Светлогорск','Заречье','Литейный','Тихая Гавань','Т'.repeat(128)][i],
    specialty, expiresAt: Date.now()+86400000, level:4, residents:12, colorRgb:0xa44332
  }));
  const city = rows[1];
  const url = '/?city=' + city.id;
  const section = page.locator('#cities');
  const input = page.locator('#signup [name=starterCity]');
  const option = id => section.locator('[data-city="' + id + '"]');
  const play = section.locator('[data-play]');
  const refresh = async data => {
    state.board = data;
    await Promise.all([page.waitForResponse('**/api/website/cities'),section.locator('.city-refresh').click()]);
    await section.locator('.city-refresh:enabled').waitFor();
  };
  state.board = {current:true,cities:[...rows, {...city, name:'Expired',expiresAt:0},
    {...city, id:'not-an-id'}, {...city, specialty:'unknown'}, {...city, name:'§cBad'}]};
  await page.setViewportSize({width:320,height:568});
  await page.goto(origin+url+'&ref=Landing#cities');
  await section.locator('.city-post').waitFor();
  assert.equal(await section.locator('h3').textContent(),city.name);
  assert.equal(await section.locator('.city-options button').count(),5);
  assert.equal(await input.inputValue(),'');
  assert(await play.evaluate(el => el.getBoundingClientRect().bottom <= innerHeight));
  await section.locator('input[type=search]').fill('тихая');
  assert.equal(await section.locator('.city-options button:visible').count(),1);
  await option(rows[3].id).click();
  assert.equal(await section.locator('h3').textContent(),rows[3].name);
  await section.locator('input[type=search]').fill('');
  await option(rows[4].id).click();
  assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
  await option(city.id).click();
  await page.evaluate(() => {
    Object.defineProperty(navigator,'share',{configurable:true,value:async data => { window.cityShare = data; }});
  });
  await section.locator('.city-share').click();
  assert.equal(await page.evaluate(() => window.cityShare.url),'https://recreated.ru'+url+'#cities');
  const [png] = await Promise.all([page.waitForEvent('download'),section.locator('.city-download').click()]);
  assert.equal(png.suggestedFilename(),'RECREATED-Заречье.png');
  const parts = [];
  for await (const part of await png.createReadStream()) parts.push(part);
  assert.equal(Buffer.concat(parts).readUInt32BE(16),1536);
  await play.click();
  assert.equal(await input.inputValue(),city.id);
  await page.keyboard.press('Escape');
  await page.click('#trip [data-play]');
  assert.equal(await input.inputValue(),'', 'A regular route must replace the city');
  await page.keyboard.press('Escape');
  await play.click();
  await page.click('#signup .signup-route button');
  assert.equal(await input.inputValue(),'');
  await page.keyboard.press('Escape');
  await play.click();
  state.expectedCity = city.id;
  state.expectedRoute = 'community';
  state.confirmed = false;
  await page.fill('#signup [name=username]','TrainGuest');
  await page.fill('#signup [name=password]','offline-only-test');
  await page.check('#signup [name=rulesAccepted]');
  await page.click('#signup [type=submit]');
  await page.waitForSelector('#signup .verification a');
  await page.keyboard.press('Escape');
  await option(rows[2].id).click();
  state.confirmed = true;
  await play.click();
  await page.waitForSelector('#start .account-ready');
  assert.match(await page.locator('#start .first-goal').textContent(),/Заречье/);
  await page.click('#start .ready-invite button');
  const share = await page.evaluate(() => window.cityShare);
  assert.equal(share.url,'https://recreated.ru'+url+'#cities');
  assert.doesNotMatch(JSON.stringify(share),/TrainGuest|Landing|ABC23|regist|token/i);
  state.expectedCity = state.expectedRoute = undefined;
  await page.goto(origin+url+'&card=welcome#cities');
  await section.locator('.city-post').waitFor();
  assert(await play.isHidden());
  assert.match(await section.locator('h2').textContent(),/На память/);
  await refresh({current:false,cities:rows});
  assert(await section.locator('.city-post').isHidden());
  assert.match(await section.locator('[role=status]').first().textContent(),/лаунчере/);
  await refresh({current:true,cities:[rows[3]]});
  assert(await play.isVisible());
  assert.equal(await section.locator('h3').textContent(),rows[3].name);
  await refresh({current:true,cities:[{...city,expiresAt:Date.now()+900}]});
  await section.locator('.city-post').waitFor({state:'hidden'});
  assert.match(await section.locator('.city-empty').textContent(),/завершён/);
  state.board = undefined;
}

async function exerciseRecovery(page, state) {
  state.confirmed = false;
  await page.route('**/vendor/qrcodegen.js', route => route.abort());
  await page.goto(origin + '/?ref=Landing');
  await page.setViewportSize({ width: 1024, height: 600 });
  await page.click('#trip .invite-image');
  await page.waitForSelector('#trip .trip-address');
  assert.equal(await page.locator('#trip .trip-address').inputValue(), 'https://recreated.ru/?route=explore#trip');
  const field = selector => page.locator('#signup ' + selector);
  const play = page.locator('.actions [data-play]');
  const reconnect = () => page.evaluate(() => window.dispatchEvent(new Event('online')));
  const sessionUrl = origin + '/api/registrations/' + registration.registrationId;
  const submit = async () => {
    await field('[name=password]').fill('offline-test-only');
    await field('[name=rulesAccepted]').check();
    await field('[type=submit]').click();
  };
  await play.click();
  await field('[name=username]').fill('NightTrain');
  await page.route('**/api/registrations', route => route.abort(), { times: 1 });
  await submit();
  await assertInSignup(page, '[role=alert]');
  assert.match(await field('[role=alert]').innerText(), /подключение/);
  await page.keyboard.press('Escape');
  await play.click();
  assert(await field('[role=alert]').isHidden());
  assert.equal(await field('[name=password]').inputValue(), '');
  assert.equal(await field('[name=rulesAccepted]').isChecked(), false);
  await submit();
  await field('.verification a').waitFor();
  assert(await field('canvas').isHidden());
  assert.match(await page.locator('#launcher [data-play]').innerText(), /Продолжить/);
  const started = state.signups;

  await page.route(sessionUrl, route => route.abort(), { times: 1 });
  await reconnect();
  await field('[role=status]').filter({ hasText: '15 секунд' }).waitFor();
  await assertInSignup(page, '[role=status]');
  await page.route(sessionUrl, route => route.fulfill({ json: { state: 'EXPIRED' } }), { times: 1 });
  await reconnect();
  await field('#signup-restart').waitFor();
  assert.equal(await field('.verification a').getAttribute('href'), null);
  assert.equal(await field('.verification code').textContent(), '');
  const freshLink = registration.telegramDeepLink.replace(/a{32}$/, 'c'.repeat(32));
  await page.route(sessionUrl + '/restart', route => route.fulfill({ json: {
    ...registration, telegramDeepLink: freshLink, verificationCode: '23456-ABCDE'
  } }), { times: 1 });
  await field('#signup-restart').click();
  await field('.verification a').waitFor();
  assert.equal(await field('.verification a').getAttribute('href'), freshLink);
  assert.equal(state.signups, started, 'A new code must not create another account');

  // The dialog closes while the last poll is still in flight.
  let release;
  const gate = new Promise(resolve => { release = resolve; });
  await page.route(sessionUrl, async route => {
    await gate;
    await route.fulfill({ status: 410, contentType: 'text/html', body: '<html>Gone</html>' });
  }, { times: 1 });
  const pending = page.waitForRequest(sessionUrl);
  await reconnect();
  await pending;
  await page.keyboard.press('Escape');
  release();
  await page.locator('#launcher [data-play]').filter({ hasText: 'Создать аккаунт' }).waitFor();
  assert.equal(await page.locator('dialog[open]').count(), 0);
  await play.click();
  await field('form').waitFor();
  assert.equal(await field('#signup-title').innerText(), 'Создать аккаунт');
  assert.equal(await field('[role=status]').innerText(), '');
  await page.keyboard.press('Escape');
}

async function exerciseScriptFallback(page) {
  await page.route('**/signup.js*', route => route.abort(), { times: 1 });
  await page.goto(origin);
  await page.click('.actions [data-play]');
  assert(await page.locator('#start .signup-unavailable').isVisible());
  assert.equal(await page.locator('#start .launch-links a').count(), 2);
  await page.route('**/opening.js*', route => route.abort(), { times: 1 });
  await page.reload();
  await page.click('.actions [data-play]');
  await page.waitForURL('**/#launcher');
  assert(await page.locator('#launcher [data-play]').isHidden());
  assert(await page.locator('#launcher .signup-unavailable').isVisible());
  assert.equal(await page.locator('#launcher .launch-links a').count(), 2);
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

async function exerciseStaticPanorama(page) {
  await page.addInitScript(() => {
    HTMLCanvasElement.prototype.getContext = () => null;
  });
  await page.goto(origin);
  assert(await page.locator('.motion-switch').isHidden());
  await page.click('.light-switch');
  assert(await page.locator('#recreated-opening.night').isVisible());
  await page.click('.actions [data-play]');
  assert(await page.locator('#signup form').isVisible());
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
    await exerciseTickets(page, state);
    await exerciseCities(page, state);
    await exerciseRecovery(page, state);
    await exerciseScriptFallback(page);
    await exerciseStaticPanorama(page);
    assert.deepEqual(failures, []);
    console.log('Landing smoke passed: layout, world, menu, news, FAQ, referrals, tickets, invitations, signup, recovery, fallbacks and downloads.');
  } finally {
    state.release();
    await browser.close();
  }
}

smoke().catch(error => { console.error(error); process.exitCode = 1; });
