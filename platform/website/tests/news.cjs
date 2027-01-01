// Use the same NODE_PATH and Chrome as landing.cjs. Optional NEWS_PREVIEW can
// point at a running local preview. Feed, photos and sharing stay isolated.
const assert = require('node:assert/strict');
const path = require('node:path');
const { chromium } = require('playwright-core');
const fixture = require('./fixtures/articles.json');
const root = path.resolve(__dirname, '../public');
const origin = process.env.NEWS_PREVIEW || 'http://localhost';
assert.match(origin, /^http:\/\/(?:localhost|127\.0\.0\.1)(?::\d+)?$/);

const latest = {
  id: '00000000-1111-2222-3333-444444444444', title: 'Ветки железной дороги',
  body: 'Ветки железной дороги\n\nПосмотри https://example.org/train. <img onerror=alert()>',
  publishedAt: '2025-01-10T00:00:00Z', hasPhoto: true, imageUrl: 'https://other.invalid/image',
};
const update = {
  id: '00000000-1111-2222-3333-555555555555', title: 'Новый сезон',
  body: 'Для путешественников и строителей', releaseVersion: '1.2.3', publishedAt: '2025-01-09T00:00:00Z',
};
const feed = [update, latest, latest, { ...latest, id: '../other' }, { ...update, id: null }];
const publishId = 'a-' + latest.id;
const uploaded = '/api/website/articles/' + publishId + '/image?v=2';
const publication = {
  id: publishId, title: 'День открытых ворот', topic: 'Репортаж',
  image: uploaded, revision: 2, publishedAt: '2026-01-02T03:04:05Z',
  sections: [['У входа', 'Перед тобой <a href="javascript:alert(1)">кнопка</a>.']],
  summary: 'Знакомимся с жителями', action: ['Города', '/atlas.html'],
};

(async () => {
  const browser = await chromium.launch(process.env.CHROME_PATH
    ? { executablePath: process.env.CHROME_PATH } : { channel: 'chrome' });
  try {
    const errors = [];
    const photos = new Set();
    const covers = new Set();
    let rows = feed;
    let articles = fixture;
    let gate;
    let photo = true;
    const page = await browser.newPage({ reducedMotion: 'reduce', viewport: { width: 1440, height: 900 } });
    page.setDefaultTimeout(5000);
    page.on('pageerror', error => errors.push(error.message));
    await page.route('**/*', async route => {
      const request = route.request();
      const url = new URL(request.url());
      if (url.origin !== origin || request.method() !== 'GET') {
        errors.push(request.url());
        return route.abort();
      }
      if (url.pathname === '/api/launcher/news') {
        assert.equal(request.headers().cookie, undefined);
        return rows ? route.fulfill({ json: rows }) : route.fulfill({ status: 503 });
      }
      if (url.pathname === '/api/website/articles') {
        assert.equal(request.headers().cookie, undefined);
        if (gate) await gate;
        return articles ? route.fulfill({ json: articles }) : route.fulfill({ status: 503 });
      }
      if (url.pathname.startsWith('/api/website/articles/')) {
        covers.add(url.pathname + url.search);
        return photo ? route.fulfill({ path: path.join(root, 'assets/post-industry.png') })
          : route.fulfill({ status: 404 });
      }
      if (url.pathname.startsWith('/api/launcher/news/')) {
        photos.add(url.pathname);
        return photo ? route.fulfill({ path: path.join(root, 'assets/post-rail.png') })
          : route.fulfill({ status: 404 });
      }
      if (url.pathname.startsWith('/api/')) return route.fulfill({ json: { current: true, cities: [] } });
      return process.env.NEWS_PREVIEW ? route.continue()
        : route.fulfill({ path: path.join(root, url.pathname) });
    });
    await page.addInitScript(() => {
      Object.defineProperty(navigator, 'share', { value: data => { window.shared = data; } });
      Object.defineProperty(navigator, 'clipboard', { value: {
        writeText: async url => { if (window.blocked) throw Error(); window.copied = url; },
      } });
    });
    const go = (hash = '') => page.goto(origin + '/news.html' + hash);
    const count = async value => {
      await page.waitForFunction(n => document.querySelector('#news-count').textContent === n, String(value));
    };
    const widths = async () => {
      for (const width of [1440, 980, 768, 390, 320]) {
        await page.setViewportSize({ width, height: 820 });
        const overflow = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
        assert.equal(overflow, 0, 'Overflow at ' + width);
      }
    };
    await go();
    await count(6);
    const cover = page.locator('.gazette-cover');
    assert.equal(await cover.getAttribute('href'), '/news.html#' + latest.id);
    await cover.locator('img').evaluate(img => img.decode());
    assert.deepEqual([...photos], ['/api/launcher/news/' + latest.id + '/image']);
    await widths();
    await cover.click();
    const story = page.locator('.reader-story');
    await story.waitFor();
    assert.equal(await story.locator('h1').innerText(), latest.title);
    assert.equal(await story.locator('.reader-post').innerText(), latest.body.split('\n\n')[1]);
    assert.equal(await story.locator('.reader-post img').count(), 0);
    assert.equal(await story.locator('.reader-post a').getAttribute('href'), 'https://example.org/train');
    await widths();
    const link = origin + '/news.html#' + latest.id;
    await story.locator('.copy-url').click();
    assert.equal(await page.evaluate(() => window.copied), link);
    await story.locator('.share-native').click();
    assert.deepEqual(await page.evaluate(() => window.shared), { title: latest.title, url: link });
    await page.evaluate(() => { window.blocked = true; });
    await story.locator('.copy-url').click();
    assert.equal(await story.getByLabel('Ссылка на выпуск').inputValue(), link);
    await page.reload();
    await story.waitFor();
    const back = page.locator('.gazette-back');
    await back.click();
    await count(5);
    await page.locator('[data-filter=unread]').click();
    assert.equal(await page.locator('#news-results a').count(), 5);
    const search = page.getByLabel('Поиск по газете', { exact: true });
    await search.fill('путешественников');
    await page.locator('.gazette-row').click();
    assert.equal(await story.locator('.reader-next').getAttribute('href'), '/#launcher');
    await page.goBack();
    await page.locator('.gazette-empty').waitFor();
    assert.equal(await search.inputValue(), 'путешественников');
    await page.locator('.gazette-empty button').click();
    await page.locator('[data-filter=editorial]').click();
    await search.fill('шестерЁнки');
    await page.locator('.gazette-row').click();
    await story.waitFor();
    assert.ok(page.url().endsWith('#workshop'));
    await widths();

    photo = false;
    await go();
    await page.reload();
    await count(3);
    await cover.locator('img[src="assets/viaduct.jpg"]').waitFor();
    assert.equal(await cover.getAttribute('href'), '/news.html#' + latest.id);
    await go('#bad');
    await page.getByText('Выпуска нет в свежей ленте').waitFor();
    rows = null;
    await page.reload();
    await page.getByText('Не удалось загрузить выпуск').waitFor();
    await back.click();
    await page.getByRole('button', { name: 'Обновить новости сервера' }).waitFor();
    await count(3);
    assert.equal(await page.locator('#news-results a').count(), 4);
    rows = [];
    await page.locator('#news-notice button').click();
    await page.getByText(/Новостей сервера пока нет/).waitFor();
    await cover.click();
    await story.waitFor();
    assert.ok(page.url().endsWith('#rail'));
    await story.locator('.copy-url').click();
    assert.equal(await page.evaluate(() => window.copied), origin + '/news.html#rail');
    await page.addInitScript(() => {
      Object.defineProperty(window, 'localStorage', { get() { throw Error('unavailable'); } });
    });
    await page.reload();
    await story.waitFor();
    await back.click();
    await count(3);
    await widths();

    // Changes in an already open tab, including withdrawal during reading.
    const refresh = () => page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
    const revised = { ...fixture[0], revision: 2, title: 'Продлеваем ветку', action: null };
    articles = [revised];
    await refresh();
    await count(1);
    await cover.locator('h2').getByText(revised.title).waitFor();
    await cover.click();
    await story.waitFor();
    assert.equal(await story.locator('.reader-next').count(), 0);
    assert.equal(await story.locator('time').getAttribute('datetime'), revised.publishedAt);
    articles = [];
    await refresh();
    await page.getByText('Статья недоступна').waitFor();
    assert.equal(await page.getByText(revised.title).count(), 0);
    assert.equal(await page.getByText(fixture[0].title).count(), 0);
    assert.ok(!(await page.title()).includes(revised.title));
    await back.click();
    await page.getByText(/Опубликованных статей пока нет/).waitFor();
    assert.equal(await page.locator('#news-results a').count(), 0);

    // Entries from the two sources can arrive independently. Never show a
    // static edition, even if an article request takes longer than the news.
    rows = feed;
    photo = true;
    let release;
    gate = new Promise(resolve => { release = resolve; });
    await page.reload();
    await count(2);
    assert.equal(await cover.getAttribute('href'), '/news.html#' + latest.id);
    assert.equal(await page.getByText(fixture[0].title).count(), 0);
    articles = null;
    gate = undefined;
    release();
    await page.getByText(/Не удалось загрузить статьи/).waitFor();
    articles = [publication];
    await page.getByRole('button', {name:'Обновить статьи'}).click();
    await count(3);
    await page.locator('#news-results a[href="/news.html#' + publishId + '"]').click();
    await story.waitFor();
    await story.locator('img').evaluate(img => img.decode());
    assert.deepEqual([...covers], [uploaded]);
    assert.equal(await story.locator('.reader-next').getAttribute('href'), '/atlas.html');
    assert.equal(await story.locator('.reader-body a').count(), 1);
    assert.ok((await story.innerText()).includes(publication.sections[0][1]));
    await widths();
    await story.locator('.share-native').click();
    assert.equal((await page.evaluate(() => window.shared)).url, origin + '/news.html#' + publishId);
    articles = null;
    await refresh();
    await page.getByText('Не удалось загрузить выпуск').waitFor();
    assert.equal(await page.getByText(publication.title).count(), 0);
    assert.ok(!(await page.title()).includes(publication.title));
    const updatedCover = uploaded.replace('?v=2', '?v=3');
    articles = [{ ...publication, revision: 3, image: updatedCover }];
    photo = false;
    await page.getByRole('button', {name:'Обновить статьи'}).click();
    await story.locator('img[src="assets/viaduct.jpg"]').waitFor();
    await back.click();
    await count(2);
    await page.locator('[data-filter=editorial]').click();
    await search.fill('знакомимся');
    assert.equal(await page.locator('#news-results a').count(), 1);
    // The old link itself must revalidate before opening a withdrawn story.
    articles = [];
    await page.locator('#news-results a').click();
    await page.getByText('Статья недоступна').waitFor();
    await back.click();
    await page.getByText(/Опубликованных статей пока нет/).waitFor();
    assert.equal(await page.locator('#news-results a').count(), 0);

    // Invalid records are isolated. A public response cannot provide arbitrary
    // URLs, additional markup, or a stale cover from a previous revision.
    const invalid = [
      {id:'..'}, {id:latest.id}, {title:'x'.repeat(121)}, {summary:'x'.repeat(421)},
      {topic:'x'.repeat(49)}, {revision:0}, {publishedAt:'yesterday'},
      {image:'https://other.invalid/image'}, {image:'assets/../news.js'},
      {image:uploaded.replace('?v=2','?v=1')}, {image:uploaded.replace(publishId, 'rail')},
      ...['//remote', '/other.html', 'javascript:alert(1)', '/atlas.html#x', '/#../x',
        '/guide.html#' + 'x'.repeat(160)].map(path => ({action:['Ссылка', path]})),
      {action:['x'.repeat(65), '/atlas.html']}, {sections:[]}, {sections:[['Без текста']]},
      {sections:[['x'.repeat(121), 'Параграф']]}, {sections:[['Hi','x'.repeat(3001)]]},
      {sections:Array(17).fill(['Hi','ok'])}, {sections:[['Hi', ...Array(21).fill('ok')]]},
      {sections:[['Hi', ...Array(10).fill('x'.repeat(3000))]]},
    ];
    articles = [...invalid.map(fields => ({...publication, ...fields})), ...fixture];
    await refresh();
    await count(6);
    await search.fill('');
    assert.equal(await page.locator('#news-results a').count(), 4);
    assert.equal(await page.getByText(publication.title).count(), 0);
    assert.deepEqual([...covers], [uploaded, updatedCover]);
    await widths();
    assert.deepEqual(errors, []);
    console.log('News and editorial feeds, revisions, withdrawal, validation, photos, sharing, history, local marks, retries and five widths passed.');
  } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
