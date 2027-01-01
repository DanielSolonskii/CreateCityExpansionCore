// The registration dialog and this page both use the same published Markdown.
const main = document.querySelector('.charter');
const query = main.querySelector('#charter-query');
const reset = main.querySelector('#charter-reset');
const retry = main.querySelector('#charter-retry');
const status = main.querySelector('#charter-status');
const empty = main.querySelector('#charter-empty');
const layout = main.querySelector('.charter-layout');
const index = main.querySelector('#charter-chapters');
const toggle = main.querySelector('[aria-controls="charter-chapters"]');
const book = main.querySelector('#charter-text');
const manual = main.querySelector('#charter-manual');
const toast = main.querySelector('.charter-toast');
const mobile = matchMedia('(max-width: 930px)');
const canonical = location.pathname;
let chapters = [];
let noticeTimer;

function append(parent, tag, text = '') {
  const child = document.createElement(tag);
  if (text) child.textContent = text;
  parent.append(child);
  return child;
}

function ruleLink(parent, id, label) {
  const link = append(parent, 'a', label);
  link.href = canonical + '#' + id;
  return link;
}

function richText(parent, line) {
  line.split('**').forEach((part, i) => {
    const node = i % 2 ? append(parent, 'strong') : parent;
    let start = 0;
    for (const match of part.matchAll(/стать[а-яё]+ \d+(?:(?:, | и |-)\d+)*/gi)) {
      node.append(part.slice(start, match.index));
      const references = match[0].split(/(, | и |-)/);
      references.forEach((text, index) => {
        if (index % 2) node.append(text);
        else {
          const number = text.match(/\d+/)[0];
          ruleLink(node, 'article-' + number, text).setAttribute('aria-label', 'Статья ' + number);
        }
      });
      start = match.index + match[0].length;
    }
    node.append(part.slice(start));
  });
}

function renderRule(article, number, text) {
  const rule = append(article, 'div');
  rule.className = 'charter-rule';
  rule.id = 'rule-' + number.replace('.', '-');
  rule.tabIndex = -1;
  const content = append(rule, 'div');
  const paragraph = append(content, 'p');
  const anchor = ruleLink(append(paragraph, 'strong'), rule.id, number + '.');
  anchor.setAttribute('aria-label', 'Перейти к пункту ' + number);
  paragraph.append(' ');
  richText(paragraph, text);
  const button = append(rule, 'button');
  button.type = 'button';
  button.title = 'Скопировать ссылку на пункт ' + number;
  button.setAttribute('aria-label', button.title);
  button.innerHTML = '<svg aria-hidden="true"><use href="#charter-chain"/></svg>';
  button.addEventListener('click', () => copyRule(anchor.href, number));
  return { rule, number, content };
}

// Keep the published numbers, including gaps. Continuation paragraphs and lists
// belong to the previous clause and must stay with it when filtering.
function renderCharter(source) {
  const [title, ...lines] = source.trim().split(/\r?\n/);
  if (!/^# Правила сервера(?: .+)?$/.test(title)) throw Error();
  if (/<\/?[a-z!]/i.test(source)) throw Error();
  const result = [];
  let chapter, article, current, list;
  for (const line of lines.map(s => s.trim()).filter(Boolean)) {
    const heading = line.match(/^(## Глава|### Статья) (\d+)\. (.+)$/);
    if (heading) {
      const [, kind, number, label] = heading;
      const isChapter = kind === '## Глава';
      const section = isChapter ? append(book, 'section') : append(chapter.section, 'article');
      section.id = (isChapter ? 'chapter-' : 'article-') + number;
      section.tabIndex = -1;
      const titleLink = ruleLink(append(section, isChapter ? 'h2' : 'h3'), section.id);
      append(titleLink, 'span', (isChapter ? 'Глава ' : 'Статья ') + number + '.');
      titleLink.append(' ' + label);
      if (isChapter) {
        const link = ruleLink(append(index, 'li'), section.id);
        append(link, 'span', number.padStart(2, '0'));
        link.append(' ' + label);
        chapter = { section, titleLink, link, articles: [] };
        result.push(chapter);
        article = null;
      } else {
        article = { section, titleLink, rules: [] };
        chapter.articles.push(article);
      }
      current = list = null;
      continue;
    }
    const clause = line.match(/^\*\*(\d+\.\d+)\.\*\* (.+)$/);
    if (clause) {
      current = renderRule(article.section, clause[1], clause[2]);
      article.rules.push(current);
      list = null;
      continue;
    }
    const marker = line.match(/^(-|\d+\)) /);
    const tag = marker?.[1] === '-' ? 'ul' : 'ol';
    if (marker && list?.localName !== tag) list = append(current.content, tag);
    if (!marker) list = null;
    richText(list ? append(list, 'li') : append(current.content, 'p'), line.slice(marker?.[0].length ?? 0));
  }
  if (!result.length || result.some(c => !c.articles.length || c.articles.some(a => !a.rules.length))) throw Error();
  return result;
}

function plural(count, one, few, many) {
  const last = count % 10;
  const word = count % 100 >= 11 && count % 100 <= 14 ? many : last === 1 ? one : last >= 2 && last <= 4 ? few : many;
  return count + ' ' + word;
}

function fold(text) {
  return text.toLowerCase().replaceAll('ё', 'е');
}

// Match common player vocabulary to the language used in the published rules.
function searchTerms(search) {
  const aliases = new Map([
    ['пвп', 'pvp'], ['бан', 'блокиров'], ['банят', 'блокиров'], ['забанили', 'блокиров'],
    ['украли', 'краж'], ['воровство', 'краж'], ['гриф', 'разруш'], ['грифер', 'разруш'],
    ['обжаловать', 'обжалован'], ['апелляция', 'обжалован'], ['строить', 'строительств'],
    ['убили', 'убийств'], ['пожаловаться', 'обращени'], ['жалоба', 'обращени']
  ]);
  const words = search.replace(/украли (?:вещи|ресурсы|предметы)/g, 'краж').match(/[\p{L}\d]+/gu) ?? [];
  const terms = words.filter(word => !/^(?:в|на|за|по|с|ли|как|можно|где|разрешено)$/.test(word));
  return (terms.length ? terms : words).map(word =>
    aliases.get(word) ?? word.replace(/^([а-я]{4,}?)(?:ами|ями|ому|ему|ого|его|ом|ем|ой|ый|ая|ые|ов|ах|ях|ие|а|е|у|ы|и)$/, '$1'));
}

function highlight(node, pattern) {
  const walker = document.createTreeWalker(node, NodeFilter.SHOW_TEXT);
  const parts = [];
  while (walker.nextNode()) parts.push(walker.currentNode);
  for (const part of parts) {
    const text = part.data;
    const fragment = document.createDocumentFragment();
    let start = 0;
    for (const match of fold(text).matchAll(pattern)) {
      fragment.append(text.slice(start, match.index));
      start = match.index + match[0].length;
      append(fragment, 'mark', text.slice(match.index, start));
    }
    if (start) part.replaceWith(fragment, text.slice(start));
  }
}

function filterCharter() {
  const search = fold(query.value.trim());
  const number = search.match(/^(?:(?:пункт|п\.)\s*)?(\d+\.\d+)\.?$/)?.[1];
  const articleNumber = search.match(/^(?:(?:статья|ст\.)\s*)?0*(\d+)\.?$/)?.[1];
  const chapterNumber = search.match(/^глава\s+0*(\d+)\.?$/)?.[1];
  const words = searchTerms(search);
  const pattern = words.length && !number && !articleNumber && !chapterNumber ? new RegExp(words.join('|'), 'gu') : null;
  for (const mark of book.querySelectorAll('mark')) mark.replaceWith(mark.textContent);
  book.normalize();
  let count = 0;
  for (const chapter of chapters) {
    const chapterStart = count;
    const chapterTitle = fold(chapter.titleLink.textContent);
    const titleMatch = words.length > 1 && words.every(word => chapterTitle.includes(word));
    for (const article of chapter.articles) {
      const articleStart = count;
      const context = article.titleLink.textContent;
      for (const { rule, content, number: id } of article.rules) {
        const text = fold(context + ' ' + content.textContent);
        const found = number ? id === number
          : articleNumber ? article.section.id === 'article-' + articleNumber
          : chapterNumber ? chapter.section.id === 'chapter-' + chapterNumber
          : !search || titleMatch || (words.length && words.every(word => text.includes(word)));
        rule.hidden = !found;
        if (!found) continue;
        count++;
        if (pattern) highlight(content, pattern);
      }
      article.section.hidden = count === articleStart;
      if (!article.section.hidden && pattern) highlight(article.titleLink, pattern);
    }
    chapter.link.parentElement.hidden = chapter.section.hidden = count === chapterStart;
    chapter.link.href = location.pathname + location.search + '#' + chapter.section.id;
    if (!chapter.section.hidden && pattern) highlight(chapter.titleLink, pattern);
  }
  layout.hidden = !count;
  empty.hidden = !!count;
  reset.hidden = !query.value;
  status.textContent = !search ? '' : count ? 'В правилах ' + plural(count, 'совпадение', 'совпадения', 'совпадений') : 'Совпадений нет';
  trackChapter();
}

function updateQuery() {
  const url = new URL(location.href);
  url.hash = '';
  if (query.value.trim()) url.searchParams.set('q', query.value.trim());
  else url.searchParams.delete('q');
  history.replaceState(history.state, '', url);
  filterCharter();
}

function resetQuery() {
  query.value = '';
  updateQuery();
  query.focus();
}

function showIndex(open) {
  index.hidden = !open;
  toggle.setAttribute('aria-expanded', String(open));
}

function trackChapter() {
  if (layout.hidden) return;
  const visible = chapters.filter(c => !c.section.hidden);
  const active = visible.findLast(c => c.section.getBoundingClientRect().top <= 110) ?? visible[0];
  for (const item of chapters) {
    if (item === active) item.link.setAttribute('aria-current', 'location');
    else item.link.removeAttribute('aria-current');
  }
}

async function copyRule(url, number) {
  clearTimeout(noticeTimer);
  toast.textContent = '';
  try {
    await navigator.clipboard.writeText(url);
    toast.textContent = 'Ссылка на пункт ' + number + ' скопирована';
    noticeTimer = setTimeout(() => { toast.textContent = ''; }, 3000);
  } catch {
    const field = manual.querySelector('input');
    field.value = url;
    manual.showModal();
    field.select();
  }
}

async function loadCharter() {
  status.textContent = 'Загружаем правила…';
  retry.hidden = true;
  try {
    const response = await fetch('server-rules.md', { cache: 'no-cache', signal: AbortSignal.timeout(12000) });
    if (!response.ok) throw Error();
    chapters = renderCharter(await response.text());
  } catch {
    book.replaceChildren();
    index.replaceChildren();
    status.textContent = 'Не удалось загрузить правила. Проверь подключение и попробуй снова.';
    retry.hidden = false;
    return;
  }
  const articles = chapters.flatMap(c => c.articles);
  main.querySelector('#charter-stats').textContent = [
    plural(chapters.length, 'глава', 'главы', 'глав'),
    plural(articles.length, 'статья', 'статьи', 'статей'),
    plural(articles.reduce((n, a) => n + a.rules.length, 0), 'пункт', 'пункта', 'пунктов')
  ].join(' · ');
  for (const link of main.querySelectorAll('.charter-topics a')) link.href = canonical + link.hash;
  query.disabled = false;
  showIndex(!mobile.matches);
  // Back and forward can switch between two searches without changing the hash.
  window.addEventListener('popstate', showLocation);
  await showLocation();
}

async function showLocation() {
  const target = document.getElementById(location.hash.slice(1));
  const direct = target && book.contains(target);
  query.value = (new URL(location.href).searchParams.get('q') ?? '').slice(0, query.maxLength);
  filterCharter();
  if (direct) {
    if (target.closest('[hidden]')) {
      query.value = '';
      history.replaceState(history.state, '', canonical + location.hash);
      filterCharter();
    }
    await document.fonts.ready;
    target.focus({ preventScroll: true });
    target.scrollIntoView();
  } else if (/^#(rule|chapter|article)-/.test(location.hash)) {
    status.textContent = 'Такого раздела нет. Найди нужный пункт по номеру или словам.';
    main.scrollIntoView();
  }
}

query.addEventListener('input', updateQuery);
query.addEventListener('keydown', event => {
  if (event.key === 'Enter' && !layout.hidden) {
    event.preventDefault();
    const first = book.querySelector('.charter-rule:not([hidden])');
    if (!first) return;
    first.focus({ preventScroll: true });
    first.scrollIntoView();
  }
});
reset.addEventListener('click', resetQuery);
empty.querySelector('button').addEventListener('click', resetQuery);
manual.querySelector('button').addEventListener('click', () => manual.close());
retry.addEventListener('click', loadCharter);
toggle.addEventListener('click', () => showIndex(index.hidden));
mobile.addEventListener('change', () => showIndex(!mobile.matches));
index.addEventListener('click', event => {
  if (mobile.matches && event.target.closest('a')) showIndex(false);
});
window.addEventListener('scroll', trackChapter, { passive: true });
loadCharter();
