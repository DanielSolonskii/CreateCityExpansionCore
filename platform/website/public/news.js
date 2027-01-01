import { articleId, loadArticles, loadNews, newsHref, newsImage } from './news-data.js?v=2';

const index = document.querySelector('#news-index');
const reader = document.querySelector('#news-reader');
const results = document.querySelector('#news-results');
const notice = document.querySelector('#news-notice');
const search = index.querySelector('input');
const filters = index.querySelectorAll('[data-filter]');
const date = new Intl.DateTimeFormat('ru-RU', {
  day: 'numeric', month: 'long', year: 'numeric', timeZone: 'Europe/Minsk',
});
const timeOfDay = new Intl.DateTimeFormat('ru-RU', {
  hour: '2-digit', minute: '2-digit', timeZone: 'Europe/Moscow',
});
const siteTitle = document.title;
const readKey = 'recreated.gazette.read.v1';
const seen = new Set();
let news = [];
let articles = [];
const state = { server: 'loading', editorial: 'loading' };
const pending = new Set();
let filter = 'all';
let returnTo;

function node(tag, className, text) {
  const el = document.createElement(tag);
  if (className) el.className = className;
  if (text) el.textContent = text;
  return el;
}

function restoreSeen() {
  try {
    const saved = JSON.parse(localStorage.getItem(readKey) || '[]');
    if (Array.isArray(saved)) {
      seen.clear();
      for (const id of saved.slice(-100)) if (typeof id === 'string') seen.add(id);
    }
  } catch { /* Reading still works with storage disabled. */ }
}

function remember(id) {
  if (seen.has(id)) return;
  seen.add(id);
  try { localStorage.setItem(readKey, JSON.stringify([...seen].slice(-100))); }
  catch { /* Keep marks for this tab. */ }
}

// Existing marks on the original four stories still apply to their first revision.
const readId = item => item.revision > 1 ? item.id + ':' + item.revision : item.id;

function metadata(item, showUnread) {
  const meta = node('div', 'gazette-meta');
  if (showUnread && !seen.has(readId(item))) {
    const dot = node('span', 'gazette-unread');
    dot.title = 'Не прочитано';
    dot.append(node('span', 'gazette-live', dot.title));
    meta.append(dot);
  }
  if (item.sections) {
    meta.append(node('strong', '', 'Редакция'), node('span', '', item.topic));
  } else {
    meta.append(node('strong', '', item.releaseVersion ? 'Обновление' : 'Новости сервера'));
  }
  if (!item.sections || !showUnread) {
    const time = node('time', '', date.format(new Date(item.publishedAt)));
    time.dateTime = item.publishedAt;
    meta.append(time);
    if (!showUnread) meta.append(node('span', '', timeOfDay.format(new Date(item.publishedAt)) + ' мск'));
  }
  return meta;
}

function illustration(item, thumbnail = false) {
  const img = node('img');
  const fallback = item.releaseVersion ? 'assets/rail-yard.jpg' : 'assets/viaduct.jpg';
  const source = item.image || newsImage(item);
  if (thumbnail && !source) return calendar(item);
  if (source) img.addEventListener('error', () => {
    if (thumbnail) img.replaceWith(calendar(item));
    else img.src = fallback;
  }, { once: true });
  img.src = source || fallback;
  img.alt = '';
  return img;
}

function calendar(item) {
  const marker = node('span', 'gazette-calendar');
  marker.setAttribute('aria-hidden', 'true');
  for (const part of date.formatToParts(new Date(item.publishedAt))) {
    if (part.type === 'day' || part.type === 'month') marker.append(node('span', '', part.value));
  }
  return marker;
}

function storyLink(item, layout) {
  const link = node('a', 'gazette-' + layout);
  link.href = newsHref(item.id);
  link.setAttribute('aria-label', (!seen.has(readId(item)) ? 'Не прочитано. ' : '') + item.title);
  const copy = node('div', 'gazette-copy');
  copy.append(metadata(item, true), node('h2', '', item.title));
  const summary = item.summary || Array.from(item.body).slice(0, 200).join('');
  if (summary && layout !== 'short') copy.append(node('p', '', summary));
  if (layout === 'cover') {
    const image = illustration(item);
    image.fetchPriority = 'high';
    link.append(image);
    copy.append(node('span', 'gazette-read', item.sections ? 'Читать статью →' : 'Читать выпуск →'));
  } else {
    const image = illustration(item, true);
    if (layout === 'row' && image.tagName === 'IMG') image.loading = 'lazy';
    link.append(image);
  }
  link.append(copy);
  return link;
}

function moreStories(items, heading) {
  const group = node('div', 'gazette-side');
  group.append(node('p', 'gazette-label', heading));
  for (const item of items) group.append(storyLink(item, 'short'));
  return group;
}

function retryButton(source) {
  const retry = node('button', '', 'Обновить');
  retry.setAttribute('aria-label', source === 'server' ? 'Обновить новости сервера' : 'Обновить статьи');
  retry.addEventListener('click', () => refresh(source));
  return retry;
}

function sourceNotice(source) {
  const loading = state[source] === 'loading';
  const failed = state[source] === 'failed';
  const message = source === 'editorial'
    ? loading ? 'Загружаем статьи…' : failed ? 'Не удалось загрузить статьи.' : 'Опубликованных статей пока нет.'
    : loading ? 'Загружаем новости сервера…' : failed ? 'Не удалось загрузить новости сервера.' : 'Новостей сервера пока нет.';
  const line = node('p', '', message);
  if (!loading) line.append(' ', retryButton(source));
  notice.append(line);
}

const fold = value => value.toLowerCase().replaceAll('ё', 'е');
function matches(item, words) {
  const text = fold([item.title, item.topic, item.summary, item.releaseVersion, item.body,
    item.sections?.flat().join(' ')].join(' '));
  return words.every(word => text.includes(word));
}

function showIndex() {
  const all = [...news, ...articles];
  const unread = all.filter(item => !seen.has(readId(item)));
  const sources = { all, unread, server: news, editorial: articles };
  const query = search.value.trim();
  const words = fold(query).split(/\s+/);
  const items = query ? sources[filter].filter(item => matches(item, words)) : sources[filter];
  document.querySelector('#news-count').textContent = unread.length;
  document.querySelector('#news-count-live').textContent = 'Публикаций в подборке — ' + items.length;
  for (const tab of filters) tab.setAttribute('aria-pressed', tab.dataset.filter === filter);
  notice.replaceChildren();
  if (filter !== 'editorial' && !news.length) sourceNotice('server');
  if (filter !== 'server' && !articles.length) sourceNotice('editorial');
  results.replaceChildren();
  if (!items.length) {
    if (!all.length) return;
    const empty = node('div', 'gazette-empty');
    if (query && sources[filter].length) empty.append(node('h2', '', 'Ничего не нашлось'));
    else if (filter === 'unread' && Object.values(state).every(s => s === 'ready')) {
      empty.append(node('h2', '', 'Ты всё прочитал'));
    }
    const reset = node('button', '', 'Показать все выпуски');
    reset.addEventListener('click', () => {
      search.value = '';
      filter = 'all';
      showIndex();
      filters[0].focus();
    });
    empty.append(reset);
    results.append(empty);
    return;
  }
  let rest = items;
  if (!query && (filter === 'all' || filter === 'editorial')) {
    const front = node('div', 'gazette-front');
    front.append(storyLink(items[0], 'cover'));
    const side = articles.filter(article => article !== items[0]).slice(0, 3);
    if (side.length) front.append(moreStories(side, 'Статьи редакции'));
    results.append(front);
    rest = items.slice(1).filter(item => !side.includes(item));
  }
  if (rest.length) {
    const list = node('div', 'gazette-list');
    if (items !== rest) list.append(node('p', 'gazette-label', 'Ещё в газете'));
    for (const item of rest) list.append(storyLink(item, 'row'));
    results.append(list);
  }
}

function bindShare(article, item) {
  const url = new URL(newsHref(item.id), location.origin).href;
  const manual = article.querySelector('input');
  const note = article.querySelector('[role="status"]');
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(url);
      manual.hidden = true;
      note.textContent = 'Ссылка скопирована';
    } catch {
      note.textContent = 'Скопируй выделенную ссылку';
      manual.value = url;
      manual.hidden = false;
      manual.select();
    }
  };
  article.querySelector('.copy-url').addEventListener('click', copy);
  if (navigator.share) {
    const share = article.querySelector('.share-native');
    share.hidden = false;
    share.addEventListener('click', async () => {
      try { await navigator.share({ title: item.title, url }); }
      catch (error) { if (error.name !== 'AbortError') await copy(); }
    });
  }
}

function postText(text) {
  const paragraph = node('p', 'reader-post');
  let end = 0;
  for (const match of text.matchAll(/https:\/\/[^\s<>"«»]+/gi)) {
    const raw = match[0].replace(/[.,!?:;)\]]+$/, '');
    let url;
    try { url = new URL(raw); } catch { continue; }
    if (url.protocol !== 'https:' || url.username || url.password) continue;
    const link = node('a', '', raw);
    link.href = url.href;
    link.target = '_blank';
    link.rel = 'noopener noreferrer';
    paragraph.append(text.slice(end, match.index), link);
    end = match.index + raw.length;
  }
  paragraph.append(text.slice(end));
  return paragraph;
}

function relatedStories(container, item) {
  const other = [...news, ...articles].filter(story => story.id !== item.id);
  container.hidden = !other.length;
  container.replaceChildren();
  if (other.length) container.append(moreStories(other.slice(0, 3), 'Читайте также'));
}

function showArticle(item) {
  if (reader.dataset.issue === readId(item)) {
    relatedStories(reader.querySelector('aside'), item);
    return;
  }
  reader.dataset.issue = readId(item);
  remember(readId(item));
  document.title = item.title + ' — Газета Моржеграда';
  const page = document.querySelector('#news-article').content.cloneNode(true);
  const heading = page.querySelector('h1');
  heading.before(metadata(item, false));
  heading.textContent = item.title;
  const body = page.querySelector('.reader-body');
  if (item.sections) {
    body.append(node('p', 'reader-intro', item.summary), illustration(item));
    for (const [title, ...paragraphs] of item.sections) {
      body.append(node('h2', '', title));
      for (const text of paragraphs) body.append(node('p', '', text));
    }
  } else {
    if (newsImage(item)) body.append(illustration(item));
    if (item.releaseVersion && !item.title.includes(item.releaseVersion)) {
      body.append(node('p', 'reader-intro', 'Версия ' + item.releaseVersion));
    }
    if (item.body) body.append(postText(item.body));
  }
  const action = item.action || (item.releaseVersion && ['Перейти к лаунчеру', '/#launcher']);
  if (action) {
    const link = node('a', 'reader-next', action[0] + ' →');
    link.href = action[1];
    body.append(link);
  }
  bindShare(page, item);
  relatedStories(page.querySelector('aside'), item);
  reader.replaceChildren(page);
}

function showMissing() {
  const source = articleId(currentId()) ? 'editorial' : 'server';
  const failed = state[source] === 'failed';
  delete reader.dataset.issue;
  document.title = siteTitle;
  const back = node('a', 'gazette-back', '← Все выпуски');
  back.href = '/news.html';
  const status = node('div', 'gazette-empty');
  status.setAttribute('role', 'status');
  if (state[source] === 'loading') status.textContent = 'Открываем выпуск…';
  else {
    const title = failed ? 'Не удалось загрузить выпуск'
      : source === 'editorial' ? 'Статья недоступна' : 'Выпуска нет в свежей ленте';
    document.title = title + ' — Газета Моржеграда';
    status.append(node('h1', '', title));
    if (failed) status.append(retryButton(source));
    else if (source === 'editorial') status.append(node('p', '', 'Возможно, редакция сняла статью с публикации.'));
    else status.append(node('p', '', 'В газете доступны последние 50 новостей сервера и статьи редакции.'));
  }
  reader.replaceChildren(back, status);
}

function currentId() {
  return location.hash === '#main' ? '' : location.hash.slice(1).toLowerCase();
}

function render() {
  const id = currentId();
  index.hidden = !!id;
  reader.hidden = !id;
  if (!id) {
    document.title = siteTitle;
    delete reader.dataset.issue;
    reader.replaceChildren();
    showIndex();
    return;
  }
  results.replaceChildren();
  const item = [...articles, ...news].find(story => story.id === id);
  if (item) showArticle(item);
  else showMissing();
}

async function refresh(source, background = false) {
  const editorial = source === 'editorial';
  if (!background) {
    state[source] = 'loading';
    if (editorial) articles = [];
    else news = [];
    render();
  }
  if (pending.has(source)) return;
  pending.add(source);
  try {
    if (editorial) {
      const next = await loadArticles();
      if (background && state.editorial === 'ready' && articles.length === next.length &&
          next.every((item, i) => readId(item) === readId(articles[i]))) return;
      articles = next;
    } else news = await loadNews();
    state[source] = 'ready';
  } catch {
    if (editorial) articles = [];
    else news = [];
    state[source] = 'failed';
  } finally {
    pending.delete(source);
  }
  render();
}

for (const tab of filters) tab.addEventListener('click', () => {
  filter = tab.dataset.filter;
  showIndex();
});
search.addEventListener('input', showIndex);
reader.addEventListener('click', event => {
  if (event.target.closest('.gazette-back') && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) {
    event.preventDefault();
    location.hash = '';
  }
});
index.addEventListener('click', event => {
  const link = event.target.closest('a');
  if (link) returnTo = { href: link.href, y: window.scrollY };
});
window.addEventListener('hashchange', () => {
  if (articleId(currentId())) refresh('editorial');
  else render();
  if (currentId()) {
    reader.querySelector('h1, a')?.focus({ preventScroll: true });
    window.scrollTo({ top: 0, behavior: 'instant' });
  } else {
    const link = returnTo && [...results.querySelectorAll('a')].find(el => el.href === returnTo.href);
    (link || index.querySelector('h1')).focus({ preventScroll: true });
    window.scrollTo({ top: returnTo?.y || 0, behavior: 'instant' });
  }
});
window.addEventListener('storage', event => {
  if (event.key === readKey || event.key === null) {
    restoreSeen();
    if (!currentId()) showIndex();
  }
});
restoreSeen();
refresh('server');
refresh('editorial');
window.addEventListener('pageshow', event => {
  if (event.persisted) refresh('editorial');
});
document.addEventListener('visibilitychange', () => {
  if (!document.hidden) refresh('editorial', true);
});
window.setInterval(() => {
  if (!document.hidden) refresh('editorial', true);
}, 60000);
