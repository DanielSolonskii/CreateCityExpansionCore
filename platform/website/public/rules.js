// Both clients read the same local Markdown. Only the headings, lists and emphasis used here are supported.
function node(parent, tag, text) {
  const element = document.createElement(tag);
  if (text) element.textContent = text;
  parent.append(element);
  return element;
}

function articleBody(parent, source) {
  let list;
  for (const line of source.trim().split(/\r?\n/)) {
    if (!line.trim()) continue;
    const marker = line.match(/^(-|\d+\)) /);
    const tag = marker?.[1] === '-' ? 'ul' : 'ol';
    if (marker && list?.localName !== tag) list = node(parent, tag);
    if (!marker) list = null;
    const paragraph = list ? node(list, 'li') : node(parent, 'p');
    line.slice(marker?.[0].length ?? 0).split('**').forEach((part, i) => {
      if (i % 2) node(paragraph, 'strong', part);
      else paragraph.append(part);
    });
  }
}

export async function openRules(markdown) {
  if (document.getElementById('server-rules')) return;
  const dialog = node(document.body, 'dialog');
  dialog.id = 'server-rules';
  dialog.setAttribute('aria-labelledby', 'rules-title');
  const header = node(dialog, 'header');
  const title = node(header, 'h2', 'Правила сервера');
  title.id = 'rules-title';
  const close = node(header, 'button', '×');
  close.setAttribute('aria-label', 'Закрыть правила');
  close.onclick = () => dialog.close();
  dialog.addEventListener('close', () => dialog.remove(), { once: true });
  dialog.showModal();
  const loading = node(dialog, 'p', 'Загружаем правила…');
  loading.setAttribute('role', 'status');
  async function load() {
    const request = new AbortController();
    const cancel = () => request.abort();
    const timer = setTimeout(cancel, 12000);
    dialog.addEventListener('close', cancel, { once: true });
    try {
      const response = await fetch('./server-rules.md', { cache: 'no-cache', signal: request.signal });
      if (!response.ok) throw new Error();
      return await response.text();
    } catch {
      return '';
    } finally {
      clearTimeout(timer);
      dialog.removeEventListener('close', cancel);
    }
  }
  const online = markdown == null;
  const source = (online ? await load() : markdown).trim();
  if (!dialog.open) return;
  // A proxy or SPA fallback can serve an HTML page with status 200.
  const [heading, ...chapters] = source.split(/^## /m);
  if (!/^# Правила сервера[^\r\n]*$/.test(heading.trim()) || /<\/?[a-z!]/i.test(source) ||
      !chapters.length || chapters.some(chapter => !/^### .+/m.test(chapter))) {
    loading.textContent = 'Не удалось загрузить правила. Попробуйте ещё раз.';
    if (online) {
      const retry = node(loading, 'button', 'Повторить');
      retry.onclick = () => {
        dialog.addEventListener('close', () => void openRules(), { once: true });
        dialog.close();
      };
      retry.focus();
    }
    return;
  }
  loading.remove();
  title.textContent = heading.replace(/^# /, '').trim();
  const main = node(dialog, 'div');
  main.className = 'rulebook';
  const nav = node(main, 'nav');
  nav.setAttribute('aria-label', 'Главы правил');
  const search = node(nav, 'input');
  search.type = 'search';
  search.placeholder = 'Поиск по правилам';
  search.setAttribute('aria-label', search.placeholder);
  const contents = node(nav, 'div');
  const reader = node(main, 'div');
  reader.className = 'rule-pages';
  reader.tabIndex = 0;
  let selected = 0;
  const normalize = value => value.toLowerCase().replace(/ё/g, 'е').replace(/\s+/g, ' ').trim();
  const sections = chapters.map((chapter, i) => {
    const [label, ...articles] = chapter.split(/^### /m);
    const button = node(contents, 'button');
    node(button, 'b', String(i + 1).padStart(2, '0'));
    node(button, 'span', label.trim().replace(/^Глава \d+\. /, ''));
    const section = node(reader, 'section');
    node(section, 'h3', label.trim());
    const entries = articles.map(source => {
      const [name, ...lines] = source.trim().split(/\r?\n/);
      const article = node(section, 'article');
      node(article, 'h4', name);
      articleBody(article, lines.join('\n'));
      return { article, text: normalize(source.replaceAll('**', '')) };
    });
    button.onclick = () => {
      search.value = '';
      selected = i;
      display();
      reader.focus();
    };
    return { button, section, label: normalize(label), entries };
  });
  const empty = node(reader, 'p', 'Ничего не найдено. Попробуйте другое слово или номер пункта.');
  empty.setAttribute('role', 'status');
  function display() {
    const term = normalize(search.value);
    let matches = 0;
    sections.forEach(({ button, section, label, entries }, i) => {
      const chapterMatch = term && label.includes(term);
      let found = false;
      for (const { article, text } of entries) {
        article.hidden = term ? !chapterMatch && !text.includes(term) : i !== selected;
        if (!article.hidden) found = true;
      }
      button.setAttribute('aria-pressed', String(!term && i === selected));
      section.hidden = !found;
      if (found) matches++;
    });
    empty.hidden = matches > 0;
    reader.scrollTop = 0;
  }
  search.oninput = display;
  display();
}
