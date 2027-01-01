// See landing.cjs for NODE_PATH and installed Chrome. All HTTP responses are local.
const {chromium} = require('playwright-core');
const assert = require('node:assert/strict');
const path = require('node:path');
const root = path.resolve(__dirname,'../public');
const origin = 'http://localhost';
const now = Date.now();
const event = (kind,subject,place='',detail='',time=now) => ({kind,subject,place,detail,time});
const stories = [
  event('FIRST_SERVICE','Северный ветер','Подъёмная','Остров'),
  event('NEWCOMER','Snow_5'),event('FOUNDED','Wood','Речная гавань'),
  event('ALLY','Маяк','Лига','2'),event('ALLIANCE','Лига','Северная'),
  event('FOUNDED','Игрок','Речной порт')
];
const edition = (stories,current=true) => ({current,observedAt:now,stories});
let answer = edition(stories);
const errors = [];
async function serve(route) {
  const request = route.request();
  const url = new URL(request.url());
  if (url.origin !== origin || request.method() !== 'GET') {
    errors.push(request.url());
    return route.abort();
  }
  if (url.pathname === '/api/website/gazette') {
    assert.equal(request.headers().cookie,undefined);
    assert.equal(request.headers().authorization,undefined);
    return answer ? route.fulfill({json:answer}) : route.fulfill({status:503});
  }
  if (url.pathname.startsWith('/api/')) return route.fulfill({json:[]});
  const file = path.resolve(root,'.'+url.pathname);
  assert(file.startsWith(root+path.sep));
  return route.fulfill({path:file,headers:{'Content-Security-Policy':"default-src 'self'; object-src 'none'; base-uri 'none'"}});
}

(async () => {
  const browser = await chromium.launch(process.env.CHROME_PATH ? {executablePath:process.env.CHROME_PATH} : {channel:'chrome'});
  try {
    const page = await browser.newPage({offline:true,reducedMotion:'reduce'});
    page.setDefaultTimeout(5000);
    page.on('pageerror', e => errors.push(e.message));
    await page.context().addCookies([{url:origin,name:'private',value:'not-for-feeds'}]);
    await page.route('**/*',serve);
    await page.addInitScript(() => {
      Object.defineProperty(navigator,'clipboard',{value:{writeText:async url=>{
        if (window.blocked) throw Error();
        window.copied = url;
      }}});
      const interval = window.setInterval;
      window.setInterval = (fn,delay,...args) => {
        if (delay === 60000) window.refreshIssue = fn;
        return interval(fn,delay,...args);
      };
    });
    const go = () => page.goto(origin+'/vestnik.html?ref=NoTracking');
    const items = page.locator('.v-story');
    const total = async n => page.waitForFunction(count => document.querySelectorAll('.v-story').length === count,n);
    const refresh = async () => {
      await page.click('.v-refresh');
      await page.waitForSelector('.v-refresh:not([aria-disabled])');
    };
    await page.goto(origin+'/news.html');
    await page.getByText('Первый рейс на линии «Северный ветер»',{exact:false}).first().waitFor();
    await page.click('[data-vestnik]');
    await page.waitForSelector('.v-drawer[open]');
    await total(6);
    await page.keyboard.press('Escape');
    assert(await page.locator('[data-vestnik]').evaluate(el=>document.activeElement===el));
    await page.click('[data-vestnik]');
    await page.click('.v-expand');
    await page.waitForSelector('main.v-paper');
    await total(6);
    await go();
    await total(6);
    assert.equal(await items.first().locator('.v-links a').getAttribute('href'),'/guide.html#train');
    for (const [section,n] of [['rail',1],['player',1],['city',2],['union',2],['all',6]]) {
      await page.click('[data-section="'+section+'"]');
      await total(n);
    }
    const query = page.locator('.v-tools input');
    for (const text of ['snow_5','подъемная остров','wood','Маяк']) {
      await query.fill(text);
      await total(1);
    }
    await query.fill('нетсовпадений');
    await page.click('.v-empty button');
    await total(6);
    await items.last().locator('.v-copy').click();
    const url = await page.evaluate(()=>window.copied);
    assert.match(url,/^http:\/\/localhost\/vestnik\.html#event-[a-z0-9-]+$/);
    answer = edition([event('NEWCOMER','Alex'),...stories]);
    await page.goto(url);
    await page.waitForSelector('.v-story[aria-current="location"]');
    assert.match(await page.innerText('.v-story[aria-current]'),/Речной порт/);
    assert.equal(await page.evaluate(()=>document.activeElement.id),new URL(url).hash.slice(1));
    await page.evaluate(()=>window.blocked=true);
    await page.click('.v-story[aria-current] .v-copy');
    assert.equal(await page.inputValue('.v-feedback input'),url);
    // Refresh while reading a linked event. The text must not move until the reader accepts.
    answer = edition(stories);
    await page.evaluate(()=>window.refreshIssue());
    await page.waitForSelector('.v-notice button');
    await total(7);
    await page.click('.v-notice button');
    await total(6);
    // A portal search can discover the next issue before the minute timer runs.
    answer = edition([event('NEWCOMER','Mira'),...stories]);
    await page.click('.portal-find');
    await page.fill('.site-search input','Mira');
    await page.click('.site-search a[href^="/vestnik.html#"]');
    await total(7);
    assert.match(await page.innerText('.v-story[aria-current]'),/Mira/);
    assert.equal(await page.evaluate(()=>document.activeElement.id),new URL(page.url()).hash.slice(1));
    answer = edition([stories[0]],false);
    await refresh();
    await total(1);
    assert.match(await page.innerText('.v-notice'),/уже нет/);
    assert.match(await page.innerText('.v-status'),/Архив/);
    answer = null;
    await refresh();
    await total(1);
    await go();
    await page.waitForSelector('.v-empty');
    assert.match(await page.innerText('.v-empty'),/недоступен/);
    answer = {current:false,observedAt:null,stories:[]};
    await refresh();
    assert.match(await page.innerText('.v-empty'),/Ждём/);
    answer = edition([...stories,stories[1],event('JOINED','Alex','Частное'),event('ANNOUNCE','Alex','Город','Секрет'),
      event('MANIFESTO','Союз','Берег','Секрет'),event('NEWCOMER','cs1234567890abcd'),event('FOUNDED','Anton','<img src=x>'),
      event('NEWCOMER','Alex','','',now+1),event('ALLY','Маяк','Лига','Тайна'),event('FIRST_SERVICE','\u202eX','A','B')]);
    await refresh();
    await total(6);
    assert.doesNotMatch(await page.innerText('main'),/Секрет|Частное|Тайна|cs123|<img/);
    answer = edition(Array.from({length:24},(_,i) => event('FIRST_SERVICE','Ц'.repeat(126)+i,'П'.repeat(128),'Т'.repeat(128))));
    await refresh();
    await total(24);
    for(const width of [320,360,390,510,511,760,761,960,961,980,981,1080,1100,1101,1440]) {
      await page.setViewportSize({width,height:800});
      await page.evaluate(()=>document.fonts.ready);
      assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth-innerWidth),0,'width '+width);
      // The rule between columns is a pseudo-element in the gutter. Measure the actual contents.
      assert(await page.locator('.v-story > *').evaluateAll(nodes=>nodes.every(n=>
        n.scrollWidth<=n.clientWidth+1 && n.clientWidth<=n.parentElement.clientWidth+1)), 'story width '+width);
    }
    answer.stories.push(stories[0]);
    await go();
    await page.waitForSelector('.v-empty');
    assert.deepEqual(errors,[]);
    console.log('Vestnik OK. Five event types, drawer, filters, sharing, stale/offline states, scope, refresh and 15 widths.');
  } finally { await browser.close(); }
})().catch(error=>{console.error(error);process.exitCode=1;});
