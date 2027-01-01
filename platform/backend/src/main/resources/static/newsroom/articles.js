'use strict';

// The existing newsroom owns the session. Article drafts never enter browser storage.
window.mountArticleEditor = function mountArticleEditor({api,request}) {
  const $ = id => document.getElementById(id);
  const el = (tag,text,cls) => {
    const node = document.createElement(tag);
    if (text !== undefined) node.textContent = text;
    if (cls) node.className = cls;
    return node;
  };
  const root = $('articles'), panel = root.querySelector('.art-panels');
  const menu = $('art-menu'), fields = $('art-fields'), library = root.querySelector('.art-library');
  const title = $('art-title'), topic = $('art-topic'), intro = $('art-summary');
  const blocks = $('art-blocks'), target = $('art-target'), caption = $('art-caption');
  const modal = $('art-modal'), confirmation = $('art-confirm'), gallery = $('art-gallery');
  const mobile = matchMedia('(max-width: 860px)');
  const site = ['localhost','127.0.0.1'].includes(location.hostname) ? location.origin : 'https://recreated.ru';
  const base = '/articles';
  const coverNames = new Map([
    ['assets/viaduct.jpg','Поезд над долиной'],['assets/opening-day.jpg','Жители сервера'],
    ['assets/workshop.jpg','Мастерская'],['assets/moonrise.jpg','Лунная ночь'],['assets/depot.jpg','Депо'],
    ['assets/sunset.jpg','Мельница'],['assets/post-rail.png','Железная дорога'],['assets/post-build.png','Стройка'],
    ['assets/post-community.png','Огни города'],['assets/post-industry.png','Производство']
  ]);
  const failText = {
    INVALID_IMAGE:'Проверьте изображение. Нужен PNG или JPEG размером до 8 МБ.',
    IMAGE_TOO_LARGE:'Изображение больше 8 МБ. Выберите файл поменьше.',
    MEDIA_LIMIT:'Слишком много загрузок. Попробуйте позже или выберите картинку из галереи.',
    MEDIA_UNAVAILABLE:'Не удалось получить обложку. Попробуйте позже или выберите другую.',
    INVALID_ARTICLE:'Проверьте текст разделов, обложку и кнопку в конце статьи.',
    NEWSROOM_LIMIT:'Слишком много обращений. Подождите минуту и попробуйте снова.'
  };
  const adminMedia = /^upload_([0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12})$/;
  const stamp = new Intl.DateTimeFormat('ru-RU',{hour:'2-digit',minute:'2-digit'});
  const fold = text => text.toLocaleLowerCase('ru').replaceAll('ё','е');
  const blank = () => ({title:'', topic:'', summary:'', image:'assets/post-build.png', sections:[['','']], action:null});
  const shortState = entry => !entry?.published ? 'Черновик' : entry.dirty ? 'Есть правки' : 'На сайте';
  const cache = new Map();
  let articles = [], current, image, baseline = '', changed = false, comparing = false;
  let initialized = false, expired = false, closed = false, conflict = false;
  let timer, pending = false, filter = 'all', shown = 30, lastMessage = '';
  $('art-journal').href = site+'/news.html';

  function stopAutosave() {
    clearTimeout(timer);
    timer = undefined;
  }
  function alertUser(text = '', type = '') {
    $('art-url').hidden = true;
    $('art-alert').hidden = !text;
    $('art-alert').dataset.kind = type;
    $('art-alert-text').textContent = text;
    $('art-fresh').hidden = !conflict || expired;
    $('art-rescue').hidden = !conflict || expired;
    $('art-backup').hidden = !text || (!expired && !conflict && type !== 'error');
  }
  function errorMessage(error) {
    if (expired || closed) return;
    if (error.status === 409 || error.status === 404) {
      conflict = true;
      stopAutosave();
      alertUser('Статью изменили или убрали в другом окне. Ваш текст остался здесь. Сохраните его отдельно или откройте свежую версию.','error');
      return;
    }
    const fallback = changed ? 'Не удалось сохранить изменения. Ваш текст остался в редакторе.' :
      'Не удалось выполнить действие. Обновите список, чтобы проверить состояние статьи.';
    alertUser(failText[error.code] || fallback,'error');
  }
  function ask(heading,body,verb,action) {
    stopAutosave();
    menu.open = false;
    $('art-ask-title').textContent = heading;
    $('art-ask-body').textContent = body;
    $('art-yes').textContent = verb;
    $('art-no').onclick = () => confirmation.close();
    $('art-yes').onclick = () => {
      confirmation.close();
      if (!pending) action();
    };
    confirmation.showModal();
  }
  function leaving(action) {
    if (pending) return;
    if (!changed) return action();
    ask('Оставить правки?','Этот текст ещё не сохранён. Если перейти дальше, последние изменения пропадут.','Перейти без сохранения',action);
  }
  function refreshControls() {
    const live = Boolean(current?.published);
    const blocked = pending || expired || conflict || closed;
    const edited = changed || current?.dirty;
    $('art-state-text').textContent = live ? edited ? 'Правки к статье' : 'Статья на сайте' : current ? 'Черновик' : 'Новая статья';
    $('art-save-time').textContent = expired ? 'Сеанс завершён' : pending ? 'Подождите…' : conflict ? 'Версия изменилась' :
      changed ? (timer ? 'Ожидает сохранения' : 'Не сохранено') : lastMessage || (live && current.dirty ? 'На сайте прежняя версия' : current ? 'Сохранено' : 'Пока видна только вам');
    $('art-save').disabled = blocked || (!changed && Boolean(current));
    $('art-publish').disabled = blocked || (live && !edited);
    $('art-publish').textContent = live ? 'Обновить на сайте' : 'Опубликовать';
    $('art-discard').hidden = !live || !edited || blocked;
    $('art-unpublish').hidden = !live || blocked;
    $('art-delete').hidden = live || !current || blocked;
    $('art-copy').hidden = blocked;
    $('art-new').disabled = $('art-reload').disabled = pending || expired;
    $('art-fresh').disabled = $('art-rescue').disabled = pending;
    $('art-pick').disabled = blocked;
    $('art-add').disabled = blocks.children.length >= 16;
    $('art-online').hidden = !live;
    $('art-open').hidden = !live;
    if (live) $('art-open').href = site+'/news.html#'+encodeURIComponent(current.id);
    else $('art-open').removeAttribute('href');
    $('art-current').setAttribute('aria-pressed',String(!comparing));
    $('art-online').setAttribute('aria-pressed',String(comparing));
    $('art-link').hidden = !live;
    $('art-compare').hidden = !live;
    $('art-compare').textContent = comparing ? 'К черновику' : 'На сайте';
    $('art-open-preview').textContent = comparing ? 'На сайте ↗' : 'Предпросмотр ↗';
    $('art-summary-count').textContent = intro.value.length+' / 420';
    $('article-switch').classList.toggle('has-unsaved',changed);
  }
  async function run(action, soft = false) {
    if (closed || pending || expired) return;
    pending = true;
    menu.open = false;
    stopAutosave();
    fields.disabled = !soft;
    refreshControls();
    let ok = false;
    try {
      await action();
      ok = true;
    } catch (error) {
      errorMessage(error);
    } finally {
      pending = false;
      fields.disabled = false;
      if (ok && soft && changed) schedule();
      refreshControls();
    }
  }

  function imageFor(key, label = '') {
    const photo = document.createElement('img');
    photo.alt = label;
    photo.addEventListener('error', () => {
      photo.removeAttribute('src');
      photo.alt = 'Обложка не загрузилась';
    },{once:true});
    if (coverNames.has(key)) {
      photo.src = './covers/'+key.slice(7);
      return photo;
    }
    const match = adminMedia.exec(key);
    if (!match || closed) return photo;
    if (!cache.has(key)) {
      const file = request('/media/'+match[1],{signal:AbortSignal.timeout(12000)}).then(r => r.blob()).then(blob => {
        if (closed || !['image/png','image/jpeg'].includes(blob.type)) return '';
        return URL.createObjectURL(blob);
      }).catch(() => '');
      cache.set(key,file);
    }
    cache.get(key).then(url => {
      if (url && !closed) photo.src = url;
      else photo.alt = 'Обложка недоступна';
    });
    return photo;
  }
  function covers() {
    const options = new Map(coverNames);
    if (adminMedia.test(image)) options.set(image,'Загруженная обложка');
    for (const key of [current?.draft.image,current?.published?.image]) {
      if (key && adminMedia.test(key) && !options.has(key)) options.set(key,'Прежняя обложка');
    }
    gallery.replaceChildren();
    for (const [key,label] of options) {
      const button = el('button');
      button.title = label;
      button.setAttribute('aria-label',label);
      button.setAttribute('aria-pressed',String(image===key));
      button.append(imageFor(key));
      button.onclick = () => {
        image = key;
        for (const b of gallery.children) b.setAttribute('aria-pressed',String(b===button));
        edit();
      };
      gallery.append(button);
    }
  }
  async function upload(file) {
    if (!file) return;
    if (!['image/jpeg','image/png'].includes(file.type) || !file.size || file.size>8388608) {
      alertUser(failText.INVALID_IMAGE,'error');
      return;
    }
    await run(async () => {
      const response = await request('/media',{method:'POST',headers:{'Content-Type':file.type},body:file,signal:AbortSignal.timeout(30000)});
      const data = await response.json();
      if (!adminMedia.test(data.photoFileId)) throw Error();
      image = data.photoFileId;
      cache.set(image,Promise.resolve(URL.createObjectURL(file)));
      covers();
      edit();
    });
  }
  function readForm() {
    const sections = [...blocks.children].map(section => [
      section.querySelector('input').value.trim(),
      ...section.querySelector('textarea').value.trim().split(/\n[ \t]*\n+/).map(s => s.trim()).filter(Boolean)
    ]);
    return {title:title.value.trim(),topic:topic.value.trim(),summary:intro.value.trim(),image,sections,
      action:target.value ? [caption.value.trim(),target.value] : null};
  }
  function lengthOf(data) {
    return [data.title,data.topic,data.summary,...data.sections.flat(),data.action?.[0]||''].join('').length;
  }
  function check(data, publish) {
    function problem(field,text) {
      alertUser(text,'error');
      field.focus();
      return false;
    }
    if (!data.title) return problem(title,'Введите заголовок, чтобы сохранить статью.');
    if (publish && !data.topic) return problem(topic,'Добавьте рубрику. Она появится над заголовком.');
    if (publish && !data.summary) return problem(intro,'Напишите короткое вступление для карточки в газете.');
    for (const [i,[heading,...parts]] of data.sections.entries()) {
      const section = blocks.children[i];
      const body = section.querySelector('textarea');
      if (publish && !heading) return problem(section.querySelector('input'),'Дайте название разделу '+(i+1)+'.');
      if (publish && !parts.length) return problem(body,'Напишите текст раздела '+(i+1)+' или удалите этот раздел.');
      if (parts.length>20) return problem(body,'В разделе '+(i+1)+' больше 20 абзацев. Перенесите часть текста в новый раздел.');
      if (parts.some(p => p.length>3000)) return problem(body,'Разбейте длинный абзац в разделе '+(i+1)+' пустой строкой. Предел — 3 000 знаков.');
    }
    if (lengthOf(data)>30000) return problem(title,'Сократите текст до 30 000 знаков.');
    if (data.action && !data.action[0]) return problem(caption,'Добавьте подпись или выберите вариант «Без кнопки».');
    return true;
  }
  function numberBlocks() {
    const count = blocks.children.length;
    Array.from(blocks.children).forEach((section,i) => {
      section.querySelector('strong').textContent = 'Раздел '+(i+1);
      section.querySelector('input').setAttribute('aria-label','Заголовок раздела '+(i+1));
      section.querySelector('textarea').setAttribute('aria-label','Текст раздела '+(i+1));
      const [up,down,remove] = section.querySelectorAll('button');
      up.disabled = i===0;
      down.disabled = i===count-1;
      remove.disabled = count===1;
    });
  }
  function section([heading,...parts]) {
    const box = el('div',undefined,'art-block');
    const bar = el('div',undefined,'art-row');
    const name = el('input'), body = el('textarea');
    name.placeholder = 'Заголовок раздела';
    name.maxLength = 120;
    name.value = heading || '';
    body.placeholder = 'Напишите первый абзац…';
    body.value = parts.join('\n\n');
    body.rows = 7;
    const move = direction => {
      const sibling = direction>0 ? box.nextElementSibling : box.previousElementSibling;
      if (!sibling) return;
      if (direction>0) sibling.after(box); else sibling.before(box);
      numberBlocks();
      edit();
      name.focus();
    };
    bar.append(el('strong'));
    for (const [sign,label,action] of [
      ['↑','Переместить выше',() => move(-1)],
      ['↓','Переместить ниже',() => move(1)],
      ['×','Удалить раздел',() => {
        const remove = () => {
          const neighbor = box.nextElementSibling || box.previousElementSibling;
          box.remove();
          numberBlocks();
          edit();
          neighbor?.querySelector('input').focus();
        };
        if (name.value || body.value) ask('Удалить раздел?',name.value || 'Его текст будет удалён из черновика.','Удалить раздел',remove);
        else remove();
      }]
    ]) {
      const button = el('button',sign);
      button.title = label;
      button.setAttribute('aria-label',label);
      button.onclick = action;
      bar.append(button);
    }
    box.append(bar,name,body);
    blocks.append(box);
    return name;
  }
  function preview() {
    const data = comparing && current?.published ? current.published : readForm();
    const length = lengthOf(readForm());
    $('art-length').textContent = length.toLocaleString('ru')+' / 30 000';
    const reader = $('art-reader');
    const keep = reader.scrollTop;
    const words = [data.summary,...data.sections.flat()].join(' ').split(/\s+/).filter(Boolean).length;
    const meta = el('div',undefined,'art-meta');
    meta.append(el('strong',data.topic || 'Рубрика'),el('span',Math.max(1,Math.ceil(words/180))+' мин чтения'));
    reader.replaceChildren(meta,el('h2',data.title || 'Здесь будет заголовок'),
      el('p',data.summary || 'Короткое вступление к вашей истории.','art-intro'),imageFor(data.image,'Обложка статьи'));
    for (const [heading,...parts] of data.sections) {
      if (heading) reader.append(el('h3',heading));
      for (const text of parts) reader.append(el('p',text));
    }
    if (data.action) reader.append(el('span',data.action[0]+' →','art-cta'));
    reader.scrollTop = keep;
  }
  function fullPreview() {
    const copy = modal.querySelector('.art-reader');
    copy.replaceChildren(...[...$('art-reader').children].map(node => node.cloneNode(true)));
    const cover = comparing ? current.published.image : image;
    copy.querySelector('img').replaceWith(imageFor(cover,'Обложка статьи'));
    if (!modal.open) modal.showModal();
    modal.scrollTop = 0;
  }
  function schedule() {
    stopAutosave();
    // Existing drafts only. The first save of a new article is always explicit.
    if (!current || !changed || expired || conflict || closed || !title.value.trim()) return;
    timer = setTimeout(() => {
      timer = undefined;
      if (!confirmation.open && !pending) void save(true);
    },2200);
  }
  function edit() {
    changed = baseline !== JSON.stringify(readForm());
    if (!expired && !conflict) alertUser();
    comparing = false;
    lastMessage = '';
    schedule();
    refreshControls();
    preview();
  }

  function renderLibrary() {
    const term = fold($('art-search').value.trim());
    const matches = articles.filter(entry => {
      if (filter==='live' && !entry.published) return false;
      if (filter==='draft' && entry.published && !entry.dirty) return false;
      const data = entry.draft;
      return !term || fold([data.title,data.topic,data.summary,...data.sections.flat()].join(' ')).includes(term);
    });
    $('art-total').textContent = String(articles.length);
    const list = $('art-list');
    list.replaceChildren();
    $('art-more').hidden = matches.length <= shown;
    if (!matches.length) list.append(el('p',!articles.length ? 'Пока нет статей. Напишите первую.' : 'Здесь нет подходящих статей.'));
    for (const entry of matches.slice(0,shown)) {
      const row = el('button');
      row.setAttribute('aria-pressed',String(current?.id === entry.id));
      row.dataset.id = entry.id;
      const info = el('span');
      const status = el('small',shortState(entry));
      status.dataset.live = String(Boolean(entry.published && !entry.dirty));
      info.append(status,el('strong',entry.draft.title));
      row.append(imageFor(entry.draft.image),info);
      row.onclick = () => {
        if (expired || pending) return;
        if (entry.id===current?.id) { library.classList.remove('is-open'); return; }
        leaving(() => openEntry(entry));
      };
      list.append(row);
    }
    for (const b of root.querySelectorAll('[data-art-filter]')) b.setAttribute('aria-pressed',String(b.dataset.artFilter===filter));
    const topics = new Set(articles.map(a => a.draft.topic).filter(Boolean));
    $('art-topics').replaceChildren(...Array.from(topics,text => new Option(text,text)));
  }
  function openEntry(entry, data = entry?.draft || blank(), copy = false) {
    stopAutosave();
    conflict = false;
    current = entry;
    lastMessage = '';
    comparing = false;
    image = data.image || 'assets/post-build.png';
    title.value = data.title;
    topic.value = data.topic;
    intro.value = data.summary;
    caption.value = data.action?.[0] || '';
    target.replaceChildren(...[...target.options].filter(o => !o.dataset.extra));
    for (const article of articles) {
      if (!article.published || entry?.id === article.id) continue;
      const option = new Option('Газета · '+article.published.title,'/news.html#'+article.id);
      option.dataset.extra = 'true';
      target.add(option);
    }
    const href = data.action?.[1] || '';
    if (href && ![...target.options].some(o => o.value===href)) {
      const option = new Option('Сохранённая ссылка · '+href,href);
      option.dataset.extra = 'true';
      target.add(option);
    }
    target.value = href;
    $('art-caption-row').hidden = !target.value;
    blocks.replaceChildren();
    for (const group of data.sections.length ? data.sections : [['']]) section(group);
    numberBlocks();
    covers();
    baseline = copy ? '' : JSON.stringify(readForm());
    changed = copy;
    library.classList.remove('is-open');
    $('art-initial').hidden = true;
    panel.hidden = false;
    alertUser();
    renderLibrary();
    refreshControls();
    preview();
    $('art-reader').scrollTop = 0;
    root.querySelector('.art-work').scrollTop = 0;
    if (mobile.matches && !root.hidden) root.scrollIntoView({block:'start'});
  }
  function record(entry) {
    current = entry;
    articles = [entry,...articles.filter(a => a.id!==entry.id)];
    initialized = true;
  }
  async function reload() {
    if (pending || expired) return;
    await run(async () => {
      const data = await api(base);
      if (!Array.isArray(data)) throw Error();
      const last = current?.id;
      articles = data;
      initialized = true;
      openEntry(articles.find(a => a.id===last) || articles[0] || null);
      if (last && last!==current?.id) alertUser('Этой статьи уже нет. Список обновлён.');
    });
    if (!initialized) {
      $('art-initial').textContent = 'Не удалось получить статьи. Нажмите «Обновить список статей» и попробуйте снова.';
      library.classList.add('is-open');
    }
  }
  async function write(data) {
    const existing = current;
    const saved = existing
      ? await api(base+'/'+existing.id, 'PUT', {revision:existing.revision,draft:data})
      : await api(base, 'POST', data);
    record(saved);
    conflict = false;
    baseline = JSON.stringify(data);
    // Do not replace the input the author is still typing into during an autosave.
    changed = baseline !== JSON.stringify(readForm());
    lastMessage = saved.published && saved.dirty ? 'Черновик сохранён · сайт без изменений' :
      'Сохранено в '+stamp.format(new Date(saved.updatedAt));
    alertUser();
    renderLibrary();
  }
  async function save(automatic = false) {
    stopAutosave();
    if (pending || expired || conflict || panel.hidden || (current && !changed)) return;
    const data = readForm();
    if (!check(data,false)) { refreshControls(); return; }
    await run(() => write(data),automatic);
  }
  function release(action) {
    const data = readForm();
    if (expired || pending || conflict) return;
    if (action==='publish' && !check(data,true)) return;
    if (action==='unpublish' && changed && !check(data,false)) return;
    const live = Boolean(current?.published);
    const copy = {
      publish:[live ? 'Обновить статью?' : 'Опубликовать статью?', '«'+data.title+'» появится в газете на сайте. Сообщения в Telegram и лаунчер не отправятся.',live?'Обновить':'Опубликовать'],
      unpublish:['Снять с публикации?','Статья исчезнет из газеты и поиска. Весь текущий текст останется в черновике.','Снять с сайта'],
      discard:['Вернуть текст с сайта?','Правки в черновике будут заменены последней опубликованной версией.','Вернуть текст'],
      delete:['Удалить черновик?','«'+data.title+'» будет удалён навсегда. Если текст нужен, сначала скачайте его.','Удалить навсегда']
    };
    ask(...copy[action],() => run(async () => {
      if (action==='delete') {
        await api(base+'/'+current.id+'?revision='+current.revision,'DELETE');
        articles = articles.filter(a => a.id!==current.id);
        openEntry(articles[0] || null);
        alertUser('Черновик удалён.');
        return;
      }
      if ((action==='publish' || action==='unpublish') && (!current || changed)) await write(data);
      const entry = await api(base+'/'+current.id+'/'+action,'POST',{revision:current.revision});
      record(entry);
      openEntry(entry);
      alertUser({publish:'Статья опубликована. Ссылка «Читать в газете» откроет страницу для игроков.',
        discard:'Черновик совпадает с версией на сайте.', unpublish:'Статья снята с сайта и сохранена в черновиках.'}[action],'success');
    }));
  }
  function backup() {
    menu.open = false;
    const data = readForm();
    const lines = [data.title,data.topic,data.summary,...data.sections.flat(),...(data.action||[])];
    const url = URL.createObjectURL(new Blob([lines.join('\n\n')],{type:'text/plain;charset=utf-8'}));
    const link = el('a');
    link.href = url;
    link.download = (data.title.replace(/[^\p{L}\p{N} _-]/gu,'').trim().slice(0,64)||'Статья')+'.txt';
    link.click();
    setTimeout(() => URL.revokeObjectURL(url),20000);
  }
  function switchTab(articlesVisible) {
    root.hidden = !articlesVisible;
    $('workspace').hidden = articlesVisible;
    $('article-switch').setAttribute('aria-pressed',String(articlesVisible));
    $('news-switch').setAttribute('aria-pressed',String(!articlesVisible));
    if (articlesVisible && !initialized) void reload();
    menu.open = false;
    window.scrollTo(0,0);
  }
  $('article-switch').onclick = () => switchTab(true);
  $('news-switch').onclick = () => switchTab(false);
  $('art-reload').onclick = () => leaving(reload);
  $('art-fresh').onclick = () => leaving(reload);
  $('art-save').onclick = () => void save();
  $('art-new').onclick = () => leaving(() => {
    openEntry(null);
    title.focus();
  });
  $('art-copy').onclick = () => {
    menu.open = false;
    if (pending || expired || conflict) return;
    const data = readForm();
    if (!check(data,false)) return;
    const draft = {...data,title:('Копия · '+data.title).slice(0,120)};
    leaving(() => { openEntry(null,draft,true); title.select(); });
  };
  $('art-rescue').onclick = () => {
    const data = readForm();
    if (!check(data,false)) return;
    void run(async () => {
      const saved = await api(base,'POST',{...data,title:('Копия · '+data.title).slice(0,120)});
      record(saved);
      openEntry(saved);
      alertUser('Сохранена отдельная копия. Исходная статья не менялась. Обновите список, чтобы увидеть версию коллеги.','success');
    });
  };
  $('art-library-btn').onclick = () => {
    const opened = library.classList.toggle('is-open');
    if (opened) library.scrollIntoView({block:'start'});
  };
  $('art-link').onclick = async () => {
    menu.open = false;
    if (!current?.published) return;
    const url = $('art-open').href;
    try {
      await navigator.clipboard.writeText(url);
      if (url === $('art-open').href) alertUser('Ссылка на опубликованную статью скопирована.');
    } catch {
      if (url !== $('art-open').href) return;
      alertUser('Скопируйте ссылку на опубликованную статью.');
      $('art-url').value = url;
      $('art-url').hidden = false;
      $('art-url').select();
    }
  };
  $('art-export').onclick = $('art-backup').onclick = backup;
  $('art-more').onclick = () => { shown += 30; renderLibrary(); };
  $('art-search').oninput = () => { shown=30; renderLibrary(); };
  for (const button of root.querySelectorAll('[data-art-filter]')) button.onclick = () => {
    filter=button.dataset.artFilter; shown=30; renderLibrary();
  };
  for (const action of ['publish','unpublish','discard','delete']) $('art-'+action).onclick = () => release(action);
  fields.addEventListener('input',event => {
    if (event.target===$('art-upload')) return;
    if (event.target===target) {
      $('art-caption-row').hidden = !target.value;
      caption.value = target.value ? target.selectedOptions[0].textContent.slice(0,64) : '';
    }
    edit();
  });
  $('art-add').onclick = () => {
    if (blocks.children.length>=16) return;
    const field = section(['']);
    numberBlocks();
    edit();
    field.focus();
  };
  $('art-pick').onclick = () => $('art-upload').click();
  $('art-upload').onchange = event => {
    const file = event.target.files[0];
    event.target.value = '';
    void upload(file);
  };
  $('art-current').onclick = () => { comparing = false; refreshControls(); preview(); };
  $('art-online').onclick = () => { comparing = true; refreshControls(); preview(); };
  $('art-open-preview').onclick = $('art-full').onclick = fullPreview;
  $('art-compare').onclick = () => {
    if (!current?.published) return;
    comparing = !comparing;
    refreshControls();
    preview();
    fullPreview();
  };
  $('art-close').onclick = () => modal.close();
  modal.onclose = () => {
    if (!comparing || closed) return;
    comparing = false;
    refreshControls();
    preview();
  };
  for (const view of ['wide','narrow']) $('art-'+view).onclick = () => {
    modal.classList.toggle('art-mobile',view==='narrow');
    for (const option of ['wide','narrow']) $('art-'+option).setAttribute('aria-pressed',String(view===option));
  };
  document.addEventListener('click',event => { if (!menu.contains(event.target)) menu.open = false; });
  menu.addEventListener('keydown',event => {
    if (event.key==='Escape') { menu.open=false; menu.querySelector('summary').focus(); }
  });
  confirmation.addEventListener('close',() => {
    if (changed && !pending && !conflict) { schedule(); refreshControls(); }
  });
  window.addEventListener('beforeunload',event => {
    if (!closed && (changed || pending)) { event.preventDefault(); event.returnValue=''; }
  });
  return {
    save,
    mayExit() {
      if (pending) {
        switchTab(true);
        alertUser('Дождитесь завершения операции перед выходом.');
        return false;
      }
      return !changed || window.confirm('В статье есть несохранённые правки. Выйти и потерять их?');
    },
    expired() {
      expired = true;
      stopAutosave();
      alertUser('Сеанс завершён. Скачайте текст и получите новую ссылку через редактор новостей в боте.','error');
      refreshControls();
    },
    destroy() {
      closed = true;
      stopAutosave();
      root.hidden = true;
      for (const promise of cache.values()) promise.then(url => { if(url) URL.revokeObjectURL(url); });
      cache.clear();
      current = null;
      articles = [];
      root.replaceChildren();
      modal.replaceChildren();
      confirmation.replaceChildren();
    }
  };
};
