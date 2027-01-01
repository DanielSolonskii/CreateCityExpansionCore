// Run from the repository with the same NODE_PATH and installed Chrome as landing.cjs.
const { chromium } = require('playwright-core');
const fs = require('node:fs/promises');
const assert = require('node:assert/strict');
const path = require('node:path');
const root = path.resolve(__dirname,'../public');
const origin = 'http://localhost';
const id = n => '11111111-2222-4333-8444-'+String(n).padStart(12,'0');
const city = n => ({
  id:id(n), name:'Станция '+n, specialty:['rail','community','industry','build'][n%4],
  level:30-n, residents:n+1, expiresAt:Date.now()+86400000+n*3000, colorRgb:0x234567
});
const post = {id:id(70),title:'Запуск депо',body:'Встречаем поезд',publishedAt:'2026-03-01T10:00:00Z',hasPhoto:true};
const names = ['','atlas.html','studio.html','guide.html','rules.html','news.html','vestnik.html'];
const errors = [];
let board = {current:true,cities:[city(1),city(2),city(3),city(4)]};
async function serve(route) {
  const request = route.request(), url = new URL(request.url());
  const name = url.pathname;
  if (request.method()!=='GET' || url.origin!==origin) {
    errors.push(name);
    return route.abort();
  }
  if (name==='/api/website/cities') return route.fulfill({json:board});
  if (name==='/api/website/gazette') return route.fulfill({json:{current:true,observedAt:Date.now(),stories:[
    {kind:'FOUNDED',subject:'Alex',place:'Паровозный',detail:'',time:1700000000000}
  ]}});
  if (name==='/api/website/articles') return route.fulfill({json:require('./fixtures/articles.json')});
  if (name==='/api/website/players') return route.fulfill({json:{state:'ONLINE',playersOnline:1,playersMax:100,names:['Test']}});
  if (name==='/api/launcher/news') return route.fulfill({json:[post]});
  if (name==='/api/launcher/news/'+post.id+'/image') return route.fulfill({path:path.join(root,'assets','workshop.jpg')});
  if (name==='/downloads/macos.json') return route.fulfill({json:{}});
  const file = path.resolve(root,name==='/'?'index.html':'.'+name);
  assert(file.startsWith(root+path.sep));
  return route.fulfill({path:file,headers:{'Content-Security-Policy':"default-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'"}});
}
async function checkPages(page) {
  for (const name of names) {
    await page.goto(origin+'/'+name);
    await page.waitForSelector('.portal-find');
    if(name==='studio.html') await page.waitForSelector('#studio-print');
    if(name==='atlas.html') await page.waitForSelector('.atlas-tile');
    for (const width of [320,360,390,640,768,860,961,1032,1191,1280,1440]) {
      await page.setViewportSize({width,height:810});
      await page.evaluate(()=>document.fonts.ready);
      assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth-innerWidth),0,name+' width '+width);
    }
    await page.setViewportSize({width:350,height:640});
    const menu = page.locator(name?'.portal-toggle':'.menu-toggle');
    await menu.click();
    assert.equal(await menu.getAttribute('aria-expanded'),'true');
    await page.keyboard.press('Escape');
    assert.equal(await menu.getAttribute('aria-expanded'),'false');
    await page.keyboard.press('/');
    await page.waitForSelector('.site-search[open]');
    await page.keyboard.press('Escape');
    await page.waitForSelector('.site-search',{state:'hidden'});
    const links = await page.locator('a[href]').evaluateAll(rows=>rows.map(a=>new URL(a.href)).filter(url=>url.origin===location.origin).map(url=>url.pathname));
    for (const url of links) assert(names.includes(url.slice(1))||url.startsWith('/assets/'), 'broken path '+url);
  }
}
async function checkSearch(page) {
  await page.goto(origin+'/');
  await page.waitForSelector('.press-feature[href="/news.html#'+post.id+'"]');
  assert.match(await page.locator('.press-feature img').getAttribute('src'),/\/image$/);
  await page.click('.portal-find');
  const input = page.locator('.site-search input');
  for(const [text,href] of [
    ['Станция 3','/?city='+id(3)+'#cities'],['запуск депо','/news.html#'+post.id],
    ['фотографа','/news.html#walk'],['2.1','/rules.html#rule-2-1'],['Новости','/news.html'],['Как сделать пилон','/guide.html#recipe']
  ]) {
    await input.fill(text);
    await page.waitForSelector('.site-search a[href="'+href+'"]');
  }
  await input.press('ArrowDown');
  await page.keyboard.press('Enter');
  await page.waitForSelector('#recipe[open]');
  await page.locator('footer a[href="#main"]').click();
  assert.equal(new URL(page.url()).hash,'#recipe');
  await page.keyboard.press('Control+k');
  await input.fill('Паровозный');
  await page.waitForSelector('.site-search a[href^="/vestnik.html#"]');
  await input.fill('Станция 2');
  await page.click('.site-search a[href="/?city='+id(2)+'#cities"]');
  await page.waitForFunction(()=>document.querySelector('.city-post h3')?.textContent==='Станция 2');
  assert.equal(await page.locator('dialog[open]').count(),0);
}
async function checkAtlas(page) {
  board = {current:true,cities:[...Array.from({length:26},(_,i)=>city(i)),city(0),
    {...city(30),expiresAt:0},{...city(31),specialty:'bad'},{...city(32),id:'any'}]};
  await page.goto(origin+'/atlas.html?ref=NotForSharing');
  await page.waitForSelector('.atlas-tile');
  const cards = page.locator('.atlas-tile');
  assert.equal(await cards.count(),24);
  await page.click('#atlas-more');
  assert.equal(await cards.count(),26);
  await page.selectOption('#atlas-order','big');
  assert.equal(await cards.first().locator('h2').textContent(),'Станция 25');
  await page.selectOption('#atlas-occupation','rail');
  assert.equal(await cards.count(),7);
  await page.fill('#atlas-search','Станция 12');
  assert.equal(await cards.count(),1);
  await page.click('.atlas-pin');
  await page.click('#atlas-reset');
  await page.click('.atlas-pin:first-of-type');
  await page.reload();
  await page.waitForSelector('.atlas-tile');
  await page.click('[data-mode="saved"]');
  assert.equal(await cards.count(),2);
  await page.click('#atlas-share');
  const link = await page.inputValue('#atlas-address');
  assert.equal(link,'https://recreated.ru/atlas.html?list='+id(12)+','+id(25));
  await page.evaluate(()=>localStorage.removeItem('recreated.atlas.v1'));
  await page.goto(origin+'/atlas.html'+new URL(link).search);
  await page.waitForSelector('.atlas-tile');
  assert.equal(await cards.count(),2);
  assert.equal(await page.locator('.atlas-pin[aria-pressed=true]').count(),0);
  board={current:false,cities:[city(12)]};
  await page.click('#atlas-update');
  await page.waitForSelector('#atlas-empty');
  assert.equal(await cards.count(),0);
  board={current:true,cities:[{...city(12),expiresAt:Date.now()+1700}]};
  await page.click('#atlas-update');
  await page.waitForSelector('.atlas-tile');
  await page.waitForSelector('.atlas-tile',{state:'detached'});
  assert.equal(await page.locator('#atlas-share').isVisible(),false);
}
async function checkStudio(page) {
  // The issuer's line is drawn on canvas at 700, not the title's 800 weight.
  await page.route('**/manrope-cyrillic-700.woff2',async route=>{
    await new Promise(resolve=>setTimeout(resolve,300));
    await route.fallback();
  });
  await page.goto(origin+'/studio.html?secret=hidden#color=99&symbol=123');
  await page.waitForSelector('#studio-print');
  assert(await page.evaluate(()=>document.fonts.check('700 23px Manrope','Городская почта')));
  await page.fill('#place-name','Янтарный');
  await page.click('#crest-kind button:nth-of-type(2)');
  await page.click('#crest-color button:nth-of-type(5)');
  await page.click('#crest-scene button:nth-of-type(4)');
  const sketch = ()=>page.locator('#studio-print').evaluate(canvas=>canvas.toDataURL());
  const expected = await sketch();
  await page.click('#send-badge');
  const href = await page.inputValue('#studio-url');
  assert(!href.includes('hidden'));
  await page.goto(origin+'/studio.html'+new URL(href).hash);
  await page.reload();
  await page.waitForSelector('#studio-print');
  assert.equal(await page.inputValue('#place-name'),'Янтарный');
  assert((await sketch())===expected,'Shared postcard did not match');
  for (const [button,w,h] of [['#get-print',1440,864],['#get-badge',512,512]]) {
    const [download] = await Promise.all([page.waitForEvent('download',{timeout:15000}),page.click(button)]);
    const png = await fs.readFile(await download.path());
    assert.equal(png.readUInt32BE(16),w);
    assert.equal(png.readUInt32BE(20),h);
  }
}
(async () => {
  const browser = await chromium.launch(process.env.CHROME_PATH ? {executablePath:process.env.CHROME_PATH} : {channel:'chrome'});
  try {
    const page = await browser.newPage({reducedMotion:'reduce',offline:true,serviceWorkers:'block'});
    page.setDefaultTimeout(5000);
    page.on('pageerror',e=>errors.push(e.message));
    await page.addInitScript(()=>Object.defineProperty(navigator,'clipboard',{value:undefined}));
    await page.route('**/*',serve);
    await checkPages(page);
    await checkSearch(page);
    await checkAtlas(page);
    await checkStudio(page);
    assert.deepEqual(errors,[]);
    console.log('Portal passed. Seven pages, 11 widths, search, shared selection, expiry, postcard and crest exports.');
  } finally { await browser.close(); }
})().catch(error=>{console.error(error);process.exitCode=1;});
