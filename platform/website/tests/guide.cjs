// Run with the local website on port 4175. Set GUIDE_URL to use another local preview.
const assert = require('node:assert/strict');
const { chromium } = require('playwright-core');
const url = process.env.GUIDE_URL || 'http://127.0.0.1:4175/guide.html';

async function verifyLayout(page, width) {
  await page.setViewportSize({ width, height: 844 });
  const overflow = await page.evaluate(() => ({
    page: document.documentElement.scrollWidth - innerWidth,
    elements: [...document.querySelectorAll('.guide-contents, .guide-recipe, .guide-list, .guide-cover h1')]
      .filter(el => el.scrollWidth > el.clientWidth + 1).map(el => el.className || el.tagName),
  }));
  assert.deepEqual(overflow, { page: 0, elements: [] }, 'no clipping at ' + width);
}

async function testGuide(browser, width) {
  const page = await browser.newPage({ viewport: { width, height: 844 }, reducedMotion: 'reduce', locale: 'ru-RU' });
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  page.on('response', response => {
    if (response.status() >= 400 && response.url().startsWith(new URL(url).origin)) errors.push(response.url());
  });
  page.on('requestfailed', request => errors.push(request.url()));
  await page.goto(url);
  await page.evaluate(() => document.fonts.ready);
  assert.equal(await page.locator('.guide-nav a').count(), 7);
  assert.equal(await page.locator('.guide-contents details').count(), 16);
  assert.deepEqual(await page.locator('.guide a[href^="#"]').evaluateAll(links =>
    links.filter(link => !document.getElementById(link.hash.slice(1))).map(link => link.hash)), []);
  await verifyLayout(page, width);

  const search = page.locator('#guide-search');
  for (const [query, id] of [
    ['как сделать пилон?', 'recipe'], ['Как пригласить друга', 'invite'], ['Где найти работу', 'delivery'],
    ['поезд', 'train'], ['/cities', 'join'], ['как получить открытку', 'postcard'], ['F9', 'journal'],
    ['счет', 'money'], ['первый день', 'journal'],
  ]) {
    await search.fill(query);
    assert.ok(await page.locator('#' + id + '[open]').isVisible(), query);
  }
  await search.fill('ниодногорезультата');
  assert.match(await page.locator('.guide-results').textContent(), /Совпадений нет/);
  assert.equal(await page.locator('.guide-contents section:visible').count(), 0);
  await search.press('Escape');
  assert.equal(await search.inputValue(), '');
  assert.equal(await page.locator('.guide-contents details[open]').count(), 1);
  await search.fill('рецепт пилона');
  await page.locator('#recipe a[href="#press"]').click();
  await page.waitForSelector('#press[open]');
  assert.equal(await search.inputValue(), '');
  assert.equal(await page.locator('.guide-contents section:visible').count(), 7);

  const list = page.locator('#guide-tasks');
  if (!await list.isVisible()) await page.locator('.guide-fold').click();
  await list.locator('input').first().check();
  await list.locator('input').last().check();
  assert.equal(await page.locator('#guide-count').textContent(), '2 из 4');
  await page.reload();
  if (!await list.isVisible()) await page.locator('.guide-fold').click();
  assert.equal(await list.locator('input:checked').count(), 2);
  await list.locator('input').first().uncheck();
  assert.equal(await page.locator('#guide-count').textContent(), '1 из 4');
  await list.locator('.guide-reset').click();
  assert.equal(await list.locator('input:checked').count(), 0);
  await page.goto(url + '#recipe');
  await page.waitForSelector('#recipe[open]');
  assert.equal(await page.locator('.guide-grid i').count(), 9);
  assert.equal(await page.locator('.guide-grid .iron').count(), 6);
  assert.equal(await page.locator('.guide-grid .dust').count(), 2);
  assert.equal(await page.locator('.guide-grid .quartz').count(), 1);
  await page.evaluate(() => document.querySelectorAll('.guide-contents details').forEach(el => { el.open = true; }));
  for (const size of [320, 390, 610, 700, 890, 900, 1024, 1151, 1280, 1440]) await verifyLayout(page, size);
  await page.close();
  assert.deepEqual(errors, []);
}

async function runGuideTests() {
  const browser = await chromium.launch(process.env.CHROME_PATH
    ? { executablePath: process.env.CHROME_PATH } : { channel: 'chrome' });
  try {
    await testGuide(browser, 1440);
    await testGuide(browser, 390);
    const page = await browser.newPage({ reducedMotion: 'reduce' });
    await page.addInitScript(() => Object.defineProperty(window, 'localStorage', {
      get() { throw new DOMException('Storage blocked', 'SecurityError'); },
    }));
    await page.goto(url + '#journal');
    await page.waitForSelector('#journal[open]');
    await page.locator('#guide-tasks input').first().check();
    assert.match(await page.locator('#guide-memory').textContent(), /закрытия страницы/);
    assert.equal(await page.locator('#guide-count').textContent(), '1 из 4');
    await page.close();
    console.log('Guide OK: desktop, mobile, 10 widths, search, anchors, crafting and local checklist');
  } finally {
    await browser.close();
  }
}

runGuideTests().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
