// Uses the same temporary playwright-core install as landing.cjs.
// node platform/website/tests/charter.cjs [loopback preview port]
// With no port the entire site is served from disk. No API calls or clipboard writes.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright-core');

const publicDir = path.resolve(__dirname, '../public');
const markdown = fs.readFileSync(path.join(publicDir, 'server-rules.md'), 'utf8');
const expected = markdown.trim().split(/\r?\n/).slice(1).filter(Boolean)
  .map(line => line.replace(/^(?:#{2,3}|-|\d+\)) /, '').replaceAll('**', ''));
const port = process.argv[2] ? Number(process.argv[2]) : null;
const origin = port ? 'http://127.0.0.1:' + port : 'http://localhost';
const url = origin + '/rules.html';

async function checkCharter(browser) {
  const page = await browser.newPage({ viewport: { width: 1440, height: 920 } });
  page.setDefaultTimeout(5000);
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  let fault = '';
  await page.route('**/*', request => {
    const target = new URL(request.request().url());
    if (target.origin !== origin || target.pathname.startsWith('/api/')) return request.abort();
    if (target.pathname === '/server-rules.md') {
      if (fault === 'offline') return request.abort();
      if (fault === 'fallback') return request.fulfill({ contentType: 'text/html', body: '<!doctype html><h1>Home</h1>' });
      if (!port || port === 4175) return request.fulfill({ contentType: 'text/markdown; charset=utf-8', body: markdown });
    }
    if (port) return request.continue();
    const file = path.resolve(publicDir, '.' + target.pathname);
    if (!file.startsWith(publicDir + path.sep) || !fs.existsSync(file)) return request.fulfill({ status: 404 });
    return request.fulfill({ path: file });
  });
  await page.addInitScript(() => {
    Object.defineProperty(navigator, 'clipboard', { value: {
      writeText: async value => {
        if (window.denyClipboard) throw Error('Clipboard disabled');
        window.copiedUrl = value;
      }
    } });
  });
  const ready = async suffix => {
    await page.goto(url + suffix);
    await page.waitForSelector('#charter-query:enabled');
    await page.evaluate(() => document.fonts.ready);
  };
  const query = page.locator('#charter-query');
  const visible = page.locator('.charter-rule:visible');
  const verifyText = async () => {
    const text = await page.locator('#charter-text :is(h2,h3,p,li)').allTextContents();
    assert.deepEqual(text, expected, 'Every line of the published rules must be preserved in order');
  };

  await ready('');
  await verifyText();
  assert.equal(await page.locator('#charter-chapters a').count(), 7);
  assert.equal(await page.locator('#charter-text article').count(), 20);
  assert.equal(await visible.count(), 84);
  assert.equal(await page.locator('#rule-11-4 p').count(), 2);
  assert.equal(await page.locator('#rule-12-2 ol li').count(), 6);
  assert.equal(await page.locator('#rule-8-1 ul li').count(), 4);
  assert.equal(await page.locator('#rule-8-4').count(), 0);
  assert.equal(await page.locator('#rule-8-5').count(), 1);
  assert.equal(await page.locator('#rule-14-2 a[href*="#article-"]').count(), 4);
  assert.deepEqual(await page.locator('.charter a[href*="#"]').evaluateAll(anchors =>
    anchors.map(a => a.hash.slice(1)).filter(id => !document.getElementById(id))), []);

  for (const width of [1440, 980, 768, 480, 390, 320]) {
    await page.setViewportSize({ width, height: 780 });
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), 'Overflow at ' + width);
    if (width <= 680) {
      const art = await page.locator('.charter-book').boundingBox();
      const field = await page.locator('.charter-search').boundingBox();
      assert.ok(art.y + art.height <= field.y, 'Book obscures search at ' + width);
    }
  }
  await page.locator('.charter-index button').click();
  await page.locator('#charter-chapters a[href$="#chapter-5"]').click();
  await page.waitForURL(url + '#chapter-5');
  assert.ok(await page.locator('#charter-chapters').isHidden());
  assert.ok((await page.locator('#chapter-5').boundingBox()).y < 160);
  await page.locator('.charter-index div a').click();
  assert.equal(await page.evaluate(() => document.activeElement.id), 'charter-query');
  await query.fill('дюп');
  assert.equal(await visible.count(), 1);
  await page.goBack();
  await page.waitForSelector('#chapter-5:visible');
  assert.equal(await visible.count(), 84);
  assert.equal(await query.inputValue(), '');
  await page.goForward();
  await page.waitForFunction(() => document.querySelector('#charter-query').value === 'дюп');
  assert.equal(await visible.count(), 1);

  for (const [phrase, id] of [
    ['пвп', '10-1'], ['PvP', '11-3'], ['кража в привате', '11-5'],
    ['украли вещи', '11-5'], ['ЧРЕЗМЕРНУЮ', '3-6'], ['обжаловать решение', '19-3'],
    ['разрешенный бой', '11-4'], ['не укрывать', '12-2']
  ]) {
    await query.fill(phrase);
    assert.ok(await page.locator('#rule-' + id).isVisible(), phrase);
    assert.equal(new URL(page.url()).searchParams.get('q'), phrase);
  }
  await query.fill('Статья 11');
  assert.equal(await visible.count(), 6);
  await query.fill('п. 1.1');
  assert.equal(await visible.count(), 1);
  assert.equal(await visible.first().getAttribute('id'), 'rule-1-1');
  await query.fill('такого_пункта_нет');
  assert.ok(await page.locator('#charter-empty').isVisible());
  await page.locator('#charter-empty button').click();
  assert.equal(await visible.count(), 84);
  assert.equal(await page.locator('#charter-text mark').count(), 0);
  assert.equal(page.url(), url);
  await verifyText();

  await ready('?q=11.4');
  assert.equal(await visible.count(), 1);
  await query.press('Enter');
  assert.equal(await page.evaluate(() => document.activeElement.id), 'rule-11-4');
  const share = page.getByRole('button', { name: 'Скопировать ссылку на пункт 11.4', exact: true });
  await share.click();
  const copied = await page.evaluate(() => window.copiedUrl);
  assert.equal(copied, url + '#rule-11-4');
  await page.evaluate(() => { window.denyClipboard = true; });
  await share.click();
  assert.equal(await page.locator('#charter-manual input').inputValue(), copied);
  await page.keyboard.press('Escape');
  assert.ok(await page.locator('#charter-manual').isHidden());
  await ready('#rule-11-4');
  const box = await page.locator('#rule-11-4').boundingBox();
  const menu = await page.locator('.charter-index').boundingBox();
  assert.ok(box.y >= menu.y + menu.height && box.y < 160, 'Clause must clear the sticky menu');
  assert.equal(await visible.count(), 84);
  await ready('?q=11.4#rule-2-4');
  assert.ok(await page.locator('#rule-2-4').isVisible());
  await ready('?q=11.4#chapter-4');
  assert.equal(await visible.count(), 1);
  await ready('#article-10');
  assert.equal(await page.evaluate(() => document.activeElement.id), 'article-10');
  await ready('#rule-999-999');
  assert.match(await page.locator('#charter-status').textContent(), /раздела нет/);

  fault = 'fallback';
  await page.goto(url);
  const retry = page.locator('#charter-retry');
  await retry.waitFor();
  assert.equal(await visible.count(), 0);
  fault = 'offline';
  await retry.click();
  await retry.waitFor();
  fault = '';
  await retry.click();
  await visible.first().waitFor();
  await verifyText();
  assert.deepEqual(errors, []);
  console.log('Rules OK. Full text, navigation, search, sharing, phone layout and recovery verified.');
}

(async () => {
  const browser = await chromium.launch(process.env.CHROME_PATH ? { executablePath: process.env.CHROME_PATH } : { channel: 'chrome' });
  try { await checkCharter(browser); }
  finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
