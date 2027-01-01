// Run only with the isolated H2 NewsroomPreview fixture. Real UI and HTTP, no live publications.
const {chromium} = require('playwright-core');
const assert = require('node:assert/strict');
const path = require('node:path');
const origin = 'http://127.0.0.1:4188';
const issue = 'Экскурсия по набережной '+Date.now();
const errors = [];

async function runEditorChecks() {
  const browser = await chromium.launch(process.env.CHROME_PATH ? {executablePath:process.env.CHROME_PATH} : {channel:'chrome'});
  try {
    const context = await browser.newContext({reducedMotion:'reduce',viewport:{width:1440,height:940}});
    context.setDefaultTimeout(6500);
    const step = data => console.log('✓',data);
    context.on('page',page => page.on('pageerror',e=>errors.push(e.message)));
    await context.route('**/*', route => {
      const url = new URL(route.request().url());
      if (url.protocol==='blob:') return route.continue();
      if (url.origin!==origin || /\/api\/newsroom\/posts\/[^/]+\/publish/.test(url.pathname)) {
        errors.push('Unexpected request: '+url.pathname);
        return route.abort();
      }
      return route.continue();
    });
    const feed = async () => (await context.request.get(origin+'/api/website/articles')).json();
    const editor = async () => {
      const page = await context.newPage();
      await page.goto(origin+'/preview');
      await page.waitForSelector('#art-fields:enabled');
      assert(!page.url().includes('ticket'));
      assert(await page.locator('#workspace').isHidden());
      return page;
    };
    const persist = async (page,action,status=200) => {
      const [response] = await Promise.all([page.waitForResponse(r=>r.url().includes('/api/newsroom/articles') && r.request().method()!=='GET'),action()]);
      assert.equal(response.status(),status);
      await page.waitForFunction(()=>document.querySelector('#art-save-time')?.textContent!=='Подождите…');
      return status===204 ? null : response.json();
    };
    const yes = page => page.click('#art-yes');
    const command = async (page,action) => {
      await page.click('#art-menu summary');
      await page.click('#art-'+action);
    };
    const remove = async page => {
      await command(page,'delete');
      await persist(page,()=>yes(page),204);
    };
    const initial = await feed();
    assert.equal((await context.request.get(origin+'/api/newsroom/articles')).status(),401);
    const page = await editor();
    for (const width of [320,375,390,720,860,861,1024,1111,1280,1440]) {
      await page.setViewportSize({width,height:840});
      const overflow = await page.evaluate(()=>[document.documentElement,...document.querySelectorAll('.art-work,.art-ctas,.art-bar,.art-library')].some(n=>n.scrollWidth>n.clientWidth+1));
      assert(!overflow,'layout overflow at '+width);
    }
    await page.click('#news-switch');
    await page.waitForSelector('#post-title');
    await page.click('#article-switch');
    await page.click('#art-new');
    await page.click('#art-publish');
    assert(await page.locator('#art-alert').isVisible());
    await page.fill('#art-title',issue);
    await page.fill('#art-topic','Городские прогулки');
    await page.fill('#art-summary','Гуляем по городу и рассматриваем фасады.');
    await page.fill('#art-blocks input','Пристань');
    await page.fill('#art-blocks textarea','Встретимся у воды.\n\nС собой возьмём карты.');
    await page.click('#art-add');
    await page.locator('#art-blocks input').last().fill('Вокзал');
    await page.locator('#art-blocks textarea').last().fill('Садимся на поезд.');
    await page.locator('#art-blocks button[title="Переместить выше"]').last().click();
    await page.selectOption('#art-target','/atlas.html');
    await page.fill('#art-caption','Выбрать город');
    await page.setInputFiles('#art-upload',path.join(__dirname,'../public/assets/post-rail.png'));
    await page.waitForSelector('#art-gallery button[title="Загруженная обложка"][aria-pressed=true]');
    await page.click('#art-full');
    await page.click('#art-narrow');
    assert.equal(await page.locator('#art-modal h3').first().textContent(),'Вокзал');
    await page.keyboard.press('Escape');
    await page.click('#news-switch');
    await page.click('#article-switch');
    assert.equal(await page.inputValue('#art-title'),issue);
    const entry = await persist(page,()=>page.keyboard.press('Control+s'));
    assert.equal(entry.draft.title,issue);
    assert.deepEqual(entry.draft.sections[1],['Пристань','Встретимся у воды.','С собой возьмём карты.']);
    assert.equal(entry.published,null);
    assert.deepEqual(await feed(),initial);
    step('Ten widths, tab switching, sections, PNG, preview and private draft');
    await page.click('#art-publish');
    await page.click('#art-no');
    assert.deepEqual(await feed(),initial);
    await page.click('#art-publish');
    await persist(page,()=>yes(page));
    const story = (await feed()).find(x=>x.id===entry.id);
    assert.equal(story.title,issue);
    assert.equal((await context.request.get(origin+story.image)).status(),200);
    const reader = await context.newPage();
    await reader.goto(origin+'/news.html#'+entry.id);
    await reader.waitForSelector('.reader-body');
    assert.equal(await reader.locator('.reader-next').first().getAttribute('href'),'/atlas.html');
    await reader.waitForFunction(()=>document.querySelector('.reader-body img')?.naturalWidth>0);
    const other = await editor();
    await other.click('#art-list [data-id="'+entry.id+'"]');
    await persist(page,()=>page.fill('#art-title',issue+' · Новая редакция'));
    assert.deepEqual((await feed()).find(x=>x.id===entry.id),story);
    await page.click('#art-online');
    assert.equal(await page.locator('#art-reader h2').textContent(),issue);
    await page.click('#art-current');
    assert.match(await page.locator('#art-reader h2').textContent(),/Новая редакция/);
    await command(page,'discard');
    await persist(page,()=>yes(page));
    assert.equal(await page.inputValue('#art-title'),issue);
    await other.fill('#art-title','Вариант коллеги');
    await persist(other,()=>other.click('#art-save'),409);
    await other.waitForSelector('#art-rescue');
    const rescued = await persist(other,()=>other.click('#art-rescue'));
    assert.notEqual(rescued.id,entry.id);
    assert.equal(rescued.published,null);
    await remove(other);
    step('Published photo, independent reader, autosave, discard, conflicting edits and recovery');
    await page.fill('#art-title',issue+' · Второе издание');
    await page.click('#art-gallery button[title="Лунная ночь"]');
    await persist(page,()=>page.click('#art-save'));
    await page.click('#art-publish');
    await persist(page,()=>yes(page));
    assert.equal((await context.request.get(origin+story.image)).status(),404);
    await reader.reload();
    await reader.waitForSelector('.reader-body');
    assert.match(await reader.locator('h1:visible').first().textContent(),/Второе издание/);
    await command(page,'unpublish');
    await persist(page,()=>yes(page));
    assert.deepEqual(await feed(),initial);
    await reader.reload();
    await reader.waitForLoadState('networkidle');
    assert(!(await reader.locator('body').innerText()).includes(issue));
    await remove(page);
    await page.click('#exit-button');
    await page.waitForSelector('#gate');
    assert.equal(await page.locator('#art-title').count(),0);
    assert.deepEqual(errors,[]);
    step('Reissue, removal, deleted draft and sign-out. Seed articles unchanged.');
  } finally { await browser.close(); }
}

runEditorChecks().catch(error=>{console.error(error);process.exitCode=1;});
