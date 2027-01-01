import {demo, loadEdition} from './vestnik-data.js?v=1';

const root = document.querySelector('.vestnik main');
const strip = document.querySelector('[data-vestnik]');
const clock = new Intl.DateTimeFormat('ru-RU',{hour:'2-digit',minute:'2-digit'});
const date = new Intl.DateTimeFormat('ru-RU',{day:'numeric',month:'long',year:'numeric'});
const groups = {
  rail:['Железные дороги','Как найти поезд','/guide.html#train'],
  city:['Города','Как основать город','/guide.html#founding'],
  player:['Новички','Первые шаги в игре','/guide.html#start'],
  union:['Государства','Выбрать город','/atlas.html']
};
const node = (tag, cls, text) => {
  const part = document.createElement(tag);
  if (cls) part.className = cls;
  if (text) part.textContent = text;
  return part;
};
let paper = root;
if (strip) {
  paper = node('dialog','v-drawer v-paper');
  paper.setAttribute('aria-labelledby','v-caption');
  paper.innerHTML = '<div class="v-imprint"><span>Из городского центра</span>'+
    '<button type="button" class="v-close" aria-label="Закрыть Вестник" autofocus>×</button></div>'+
    '<h2 class="v-title" id="v-caption">Вестник Моржеграда</h2>'+
    '<div class="v-imprint"><span class="v-status" role="status"></span>'+
    '<button type="button" class="v-refresh">Обновить</button></div>'+
    '<div class="v-notice" role="status"></div><div class="v-columns"></div>'+
    '<a class="v-expand" href="/vestnik.html">Открыть полный выпуск →</a>';
  document.body.append(paper);
  strip.setAttribute('aria-haspopup','dialog');
  strip.addEventListener('click', event => {
    if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey || event.button) return;
    event.preventDefault();
    paper.showModal();
    paper.scrollTop = 0;
    if (queued) apply(queued);
    if (Date.now() - checked > 15000 || failed) refresh(true);
  });
  paper.querySelector('.v-close').onclick = () => paper.close();
  paper.addEventListener('click', e => {
    if (e.target === paper && e.clientX < paper.getBoundingClientRect().left) paper.close();
  });
  if (demo) strip.querySelector('span').textContent = 'Пример выпуска';
}
const status = paper.querySelector('.v-status');
const columns = paper.querySelector('.v-columns');
const notice = paper.querySelector('.v-notice');
const update = paper.querySelector('.v-refresh');
const tools = paper.querySelector('.v-tools');
const input = tools?.querySelector('input');
const filters = tools?.querySelectorAll('[data-section]');
const normalize = s => s.toLowerCase().replaceAll('ё','е');
let issue, queued, busy = false, failed = false, checked = 0, filter = 'all';
if (demo) paper.querySelector('.v-imprint span').textContent = 'Пример выпуска';

function storyView(row, lead) {
  const [section,guide,href] = groups[row.section];
  const story = node('article','v-story');
  story.id = row.id;
  if (lead) {
    const figure = node('div','v-plate');
    const art = new Image(480,240);
    art.alt = '';
    art.src = '/assets/post-'+row.art+'.png';
    figure.append(art);
    story.append(figure);
  }
  const meta = node('div','v-meta');
  const stamp = node('time','',date.format(row.time)+' · '+clock.format(row.time));
  stamp.dateTime = new Date(row.time).toISOString();
  meta.append(node('b','',section),stamp);
  const title = node(root ? 'h2' : 'h3','',row.headline);
  story.append(meta,title,node('p','',row.body));
  if (strip) return story;

  story.tabIndex = -1;
  const actions = node('div','v-links');
  const link = node('a','',guide+' →');
  link.href = href;
  const copy = node('button','v-copy');
  copy.type = 'button';
  copy.title = 'Скопировать ссылку на событие';
  copy.setAttribute('aria-label',copy.title+' «'+row.headline+'»');
  copy.innerHTML = '<svg aria-hidden="true" viewBox="0 0 24 24"><path d="M9 15l6-6m-4-3 2-2a5 5 0 0 1 7 7l-4 4a5 5 0 0 1-7 0m4 3-2 2a5 5 0 0 1-7-7l4-4a5 5 0 0 1 7 0"/></svg>';
  const feedback = node('span','v-feedback');
  feedback.setAttribute('role','status');
  let timer;
  copy.onclick = async () => {
    const url = location.origin+'/vestnik.html#'+row.id;
    clearTimeout(timer);
    try {
      await navigator.clipboard.writeText(url);
      feedback.textContent = 'Ссылка скопирована';
      timer = setTimeout(() => feedback.replaceChildren(),2400);
    } catch {
      const field = node('input');
      field.setAttribute('aria-label','Ссылка на событие');
      field.readOnly = true;
      field.value = url;
      feedback.replaceChildren(field);
      field.select();
    }
  };
  actions.append(link,copy,feedback);
  story.append(actions);
  return story;
}

function clearFilters() {
  filter = 'all';
  input.value = '';
  filterChanged();
  input.focus();
}

function filterChanged() {
  if (location.hash.startsWith('#event-')) history.replaceState(null,'',location.pathname+location.search);
  render();
  showStatus();
}

function render(jump = false) {
  notice.replaceChildren();
  const all = issue?.stories || [];
  const words = normalize(input?.value.trim() || '').split(/\s+/);
  const items = all.filter(s => (filter === 'all' || filter === s.section) &&
    words.every(word => normalize(s.headline+' '+s.body+' '+groups[s.section][0]).includes(word)));
  if (tools) {
    tools.hidden = !all.length;
    filters.forEach(btn => btn.setAttribute('aria-pressed',String(filter === btn.dataset.section)));
  }
  columns.replaceChildren();
  if (!items.length) {
    const empty = node('div','v-empty');
    if (!all.length) {
      empty.append(node('h'+(root?'2':'3'),'',failed ? 'Выпуск пока недоступен' : 'Ждём первых известий'),
        node('p','',failed ? 'Попробуй обновить выпуск чуть позже.' :
          'Здесь появятся первые рейсы, новые города и имена тех, кто впервые зашёл в игру.'));
    } else {
      const reset = node('button','','Сбросить фильтры');
      reset.type = 'button';
      reset.onclick = clearFilters;
      empty.append(node('p','','В этом выпуске совпадений нет.'),reset);
    }
    columns.append(empty);
  } else {
    columns.append(...items.map((s,i) => storyView(s,!!root && i === 0)));
  }
  if (root && /^#event-/.test(location.hash)) {
    const selected = document.getElementById(location.hash.slice(1));
    // The browser may resolve the fragment before the asynchronous issue is in the DOM.
    selected?.setAttribute('aria-current','location');
    if (selected && jump) {
      selected.focus({preventScroll:true});
      selected.scrollIntoView({block:'center'});
    } else if (!selected && !failed && filter === 'all' && !input.value) {
      notice.textContent = 'Этого события уже нет в выпуске. Вестник хранит до 24 последних заметок из игры.';
    }
  }
}

function showStatus() {
  const at = issue?.observedAt;
  status.textContent = !at ? failed ? 'Нет связи с городом' : 'Выпуск готовится' :
    failed || !issue.current ? 'Архив · '+date.format(at)+' · '+clock.format(at) :
    'Обновлено в '+clock.format(at);
  if (queued) {
    const show = node('button','','Показать обновлённый выпуск ↓');
    show.type = 'button';
    show.onclick = () => {
      apply(queued);
      if (root) paper.scrollIntoView({block:'start'});
      else paper.scrollTop = 0;
    };
    notice.replaceChildren(show);
  }
}

function apply(next, jump = false) {
  const first = !issue;
  const changed = first || (failed && !issue.stories.length) || !sameStories(issue,next);
  issue = next;
  queued = null;
  failed = false;
  if (changed) render(first || jump);
  else notice.querySelector('button')?.remove();
  showStatus();
}

function sameStories(a,b) {
  return a.stories.length === b.stories.length && a.stories.every((s,i) => s.id === b.stories[i].id);
}

async function refresh(manual = false) {
  if (busy) return;
  busy = true;
  update.setAttribute('aria-disabled','true');
  if (manual || !issue) status.textContent = 'Получаем выпуск…';
  try {
    const next = await loadEdition();
    if (strip) {
      const top = next.stories[0];
      strip.querySelector('span').textContent = (demo ? 'Пример · ' : '')+
        (top ? (!next.current ? 'Архив · ' : '')+top.headline : 'События из городского центра');
    }
    // Global search may have seen a newer edition than this tab. An explicit link takes priority.
    const target = location.hash.slice(1);
    const jump = root && target && !document.getElementById(target) && next.stories.some(s => s.id === target);
    // Never move the text under someone's eyes when a new story arrives.
    if (!jump && !manual && next.stories.length && issue?.stories.length && !sameStories(issue,next) &&
        (root ? scrollY > 100 || input.value || filter !== 'all' || location.hash || columns.contains(document.activeElement)
          : paper.open && paper.scrollTop > 80)) {
      queued = next;
      showStatus();
    } else apply(next,jump);
  } catch {
    failed = true;
    if (!issue?.stories.length) render();
    showStatus();
  } finally {
    busy = false;
    checked = Date.now();
    update.removeAttribute('aria-disabled');
  }
}

if (root) {
  input.addEventListener('input',filterChanged);
  for (const btn of filters) btn.onclick = () => {
    filter = btn.dataset.section;
    filterChanged();
  };
  window.addEventListener('hashchange', () => {
    if (!location.hash.startsWith('#event-')) {
      columns.querySelector('[aria-current]')?.removeAttribute('aria-current');
      if (!queued) notice.replaceChildren();
      return;
    }
    filter = 'all';
    input.value = '';
    if (queued) apply(queued);
    if (issue) render(true);
    refresh();
  });
}
update.hidden = false;
update.onclick = () => refresh(true);
refresh();
setInterval(() => { if (!document.hidden) refresh(); },60000);
document.addEventListener('visibilitychange', () => {
  if (!document.hidden && Date.now()-checked > 15000) refresh();
});
