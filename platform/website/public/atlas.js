import {uuid, topics, openCities, valid, art, invitationUrl} from './city-data.js?v=1';

const find = selector => document.querySelector(selector);
const catalog = find('#atlas-results'), count = find('#atlas-count'), empty = find('#atlas-empty');
const order = find('#atlas-order'), search = find('#atlas-search'), more = find('#atlas-more');
const refresh = find('#atlas-update'), share = find('#atlas-share'), reset = find('#atlas-reset');
const address = find('#atlas-address'), feedback = find('#atlas-feedback');
const modes = document.querySelectorAll('[data-mode]'), filters = document.querySelectorAll('[data-topic]');
const activity = find('#atlas-occupation');
for (const btn of filters) activity.add(new Option(btn.textContent,btn.dataset.topic));
activity.onchange = () => { topic = activity.value; size = step; draw(); };
const limit = 5, step = 24;
const storageKey = 'recreated.atlas.v1';
const saved = new Set();
const raw = new URLSearchParams(location.search).get('list');
const shared = new Set((raw || '').slice(0,200).split(',').filter(id => uuid.test(id)).slice(0,limit));
let stored = true;
try {
  const values = JSON.parse(localStorage.getItem(storageKey) || '[]');
  if (Array.isArray(values)) for (const id of values.slice(0,limit)) {
    if (typeof id === 'string' && uuid.test(id)) saved.add(id);
  }
} catch { stored = false; }

const demo = document.documentElement.hasAttribute('data-demo');
if (demo) find('.atlas-mast .eyebrow').textContent = 'Предпросмотр · Вымышленные города';
const date = new Intl.DateTimeFormat('ru-RU',{day:'numeric', month:'long',hour:'2-digit',minute:'2-digit'});
const norm = value => value.toLocaleLowerCase('ru').replaceAll('ё','е');
let cities = [], mode = shared.size ? 'list' : 'all', topic = '', size = step;
let unavailable = false, expiration, lastLoad = 0;
const sort = {
  small:(a,b) => a.residents-b.residents,
  big:(a,b) => b.residents-a.residents,
  level:(a,b) => b.level-a.level,
  expires:(a,b) => a.expiresAt-b.expiresAt
};

function notice(text = '') {
  address.hidden = true;
  feedback.textContent = text;
}
function togglePin(id) {
  notice();
  if (saved.has(id)) saved.delete(id);
  else if (saved.size < limit) saved.add(id);
  else return notice('В избранном уже пять городов. Сними одну звёздочку, чтобы добавить новый город.');
  try { localStorage.setItem(storageKey,JSON.stringify([...saved])); stored = true; }
  catch { stored = false; }
  if (!stored) notice('Избранное останется в этой вкладке, пока она открыта.');
  draw();
}
function tile(city) {
  const card = find('#city-tile').content.firstElementChild.cloneNode(true);
  card.dataset.city = city.id;
  const pin = card.querySelector('button');
  pin.onclick = () => togglePin(city.id);
  const link = card.querySelector('a');
  link.href = invitationUrl(city);
  link.onclick = event => {
    if (card.city.expiresAt <= Date.now() || Date.now() - lastLoad > 90000) {
      event.preventDefault();
      notice('Проверяем приглашения. Когда список обновится, выбери город ещё раз.');
      void update();
    }
  };
  return card;
}
function paint(card, city) {
  const pin = card.querySelector('button');
  const star = saved.has(city.id);
  pin.textContent = star ? '★' : '☆';
  pin.setAttribute('aria-pressed',String(star));
  pin.setAttribute('aria-label','В избранном · '+city.name);
  pin.title = star ? 'Убрать из избранного' : 'Добавить в избранное';
  const picture = card.querySelector('img');
  if (picture.getAttribute('src') !== art(city)) picture.src = art(city);
  card.querySelector('h2').textContent = city.name;
  card.querySelector('.atlas-topic').textContent = topics.get(city.specialty)[0];
  const facts = card.querySelectorAll('b');
  facts[0].textContent = city.residents;
  facts[1].textContent = city.level;
  const time = card.querySelector('time');
  time.dateTime = new Date(city.expiresAt).toISOString();
  time.textContent = 'Набор до '+date.format(city.expiresAt);
  const link = card.querySelector('a');
  link.setAttribute('aria-label','К приглашению города «'+city.name+'»');
}
function selected() {
  const ids = mode === 'list' ? shared : saved;
  return cities.filter(city => ids.has(city.id) && valid(city));
}
function draw() {
  const all = cities.filter(valid);
  const group = mode === 'all' ? all : selected();
  const q = norm(search.value.trim());
  const rows = group.filter(city => (!topic || topic === city.specialty) && norm(city.name).includes(q));
  if (Object.hasOwn(sort, order.value)) rows.sort(sort[order.value]);
  const numbers = {all:unavailable?'—':all.length, saved:saved.size, list:shared.size};
  for (const btn of modes) {
    btn.hidden = !shared.size && btn.dataset.mode === 'list';
    btn.setAttribute('aria-pressed',String(btn.dataset.mode===mode));
    btn.querySelector('span').textContent = numbers[btn.dataset.mode];
  }
  for (const btn of filters) btn.setAttribute('aria-pressed',String(btn.dataset.topic===topic));
  activity.value = topic;
  share.hidden = mode === 'all' || !group.length;
  reset.hidden = !q && !topic;
  const missing = mode === 'all' || unavailable ? 0 : numbers[mode]-group.length;
  count.textContent = unavailable ? 'Нет свежих приглашений' :
    'Найдено городов · '+rows.length + (missing ? '   /   Без открытого набора · '+missing : '');
  empty.hidden = rows.length > 0;
  if (!rows.length) empty.textContent = unavailable ?
    'Сейчас не удаётся проверить набор. Обнови список чуть позже. Избранное сохранилось.' :
    mode === 'saved' && !saved.size ? 'Пока нет избранных городов. Перейди во «Все города» и нажми звёздочку на карточке.' :
    !group.length && missing ? 'В этой подборке сейчас нет действующих приглашений. Посмотри, кто ещё зовёт к себе.' :
    !all.length ? 'Пока никто не открыл набор. Найти соседей можно в игре на стене сообщества по клавише O.' :
    'Подходящих городов не нашлось. Выбери другое занятие или сбрось фильтры.';
  if (missing && mode==='saved') {
    // Let people remove unavailable entries explicitly, never prune saved choices on a network failure.
    const clear = document.createElement('button');
    clear.textContent = 'Убрать города без набора';
    clear.onclick = () => {
      for (const id of [...saved]) if (!group.some(c => c.id===id)) togglePin(id);
      find('[data-mode="saved"]').focus();
    };
    count.append(' ',clear);
  }
  const cards = new Map([...catalog.children].map(c => [c.dataset.city,c]));
  const focus = document.activeElement;
  const wasFocused = catalog.contains(focus);
  for (const [i,city] of rows.slice(0,size).entries()) {
    const card = cards.get(city.id) || tile(city);
    card.city = city;
    paint(card,city);
    if (catalog.children[i]!==card) catalog.insertBefore(card,catalog.children[i]||null);
  }
  while (catalog.children.length>Math.min(size,rows.length)) catalog.lastElementChild.remove();
  if (wasFocused && document.activeElement!==focus) {
    (focus.isConnected ? focus : find('[data-mode="'+mode+'"]')).focus({preventScroll:true});
  }
  more.hidden = rows.length <= size;
  clearTimeout(expiration);
  if (all.length) {
    const next = Math.min(...all.map(city => city.expiresAt));
    expiration = setTimeout(() => { notice(); draw(); }, Math.max(1,Math.min(2147483647,next-Date.now()+1)));
  }
}
function resetFilters() {
  topic = '';
  search.value = '';
  size = step;
  notice();
  draw();
}
for (const btn of modes) btn.onclick = () => {
  mode = btn.dataset.mode;
  resetFilters();
};
for (const btn of filters) btn.onclick = () => {
  topic = btn.dataset.topic;
  size = step;
  draw();
};
search.oninput = () => { size = step; draw(); };
order.onchange = draw;
reset.onclick = () => { resetFilters(); search.focus(); };
more.onclick = () => {
  const index = size;
  size += step;
  draw();
  catalog.children[index]?.querySelector('a').focus();
};
share.onclick = async () => {
  const rows = selected();
  if (!rows.length) return draw();
  const link = (demo ? location.origin : 'https://recreated.ru')+'/atlas.html?list='+rows.map(c=>c.id).join(',');
  const from = mode;
  notice();
  try {
    await navigator.clipboard.writeText(link);
    if (mode===from) notice('Ссылка на подборку скопирована. Отправь её друзьям.');
  } catch {
    if (mode!==from) return;
    notice('Скопируй ссылку на подборку.');
    address.value = link;
    address.hidden = false;
    address.select();
  }
};
async function update() {
  if (refresh.disabled) return;
  refresh.disabled = true;
  try {
    cities = await openCities();
    unavailable = false;
  } catch {
    cities = [];
    unavailable = true;
  } finally {
    lastLoad = Date.now();
    refresh.disabled = false;
    draw();
  }
}
refresh.onclick = update;
find('.atlas-panel').hidden = false;
void update();
function resume() {
  if (!document.hidden && Date.now()-lastLoad >= 30000) void update();
}
setInterval(resume,15000);
document.addEventListener('visibilitychange',resume);
window.addEventListener('pageshow',resume);
window.addEventListener('online',update);
