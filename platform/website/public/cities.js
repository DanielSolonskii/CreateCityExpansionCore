// Public, read-only invitations. Membership is confirmed by the player in game.
import {topics, uuid, valid, art, openCities} from './city-data.js?v=1';
const root = document.querySelector('#cities');
const get = selector => root.querySelector(selector);
const board = get('.city-board'), notice = get('.city-empty');
const refresh = get('.city-refresh'), search = get('.city-search'), list = get('.city-options');
const message = get('.city-response'), address = get('.city-link'), download = get('.city-download');
const date = new Intl.DateTimeFormat('ru-RU', { day:'numeric', month:'long', hour:'2-digit', minute:'2-digit' });
const params = new URLSearchParams(location.search);
const requested = params.get('city')?.toLowerCase();
const target = uuid.test(requested) ? requested : null;
const welcome = target && params.get('card') === 'welcome';
const invitations = new Map();
let displayed, chosen, timer, inView = false, updated = 0;
const publicLink = city => 'https://recreated.ru/?city=' + city.id + '#cities';
const isWelcome = city => welcome && target === city.id;
const same = (a,b) => a && b && a.id === b.id && a.name === b.name && a.specialty === b.specialty &&
  a.expiresAt === b.expiresAt && a.residents === b.residents && a.level === b.level && a.colorRgb === b.colorRgb;
function tell(text) {
  notice.textContent = text;
  notice.hidden = !text;
}
function selectCity(city) {
  if (same(displayed, city)) return;
  displayed = city;
  message.textContent = '';
  address.hidden = true;
  const keepsake = isWelcome(city);
  get('h2').textContent = keepsake ? 'На память о городе' : 'Города приглашают';
  get('.city-art img').src = art(city);
  get('.city-meta span').textContent = 'Уровень ' + city.level + '   ·   Жителей ' + city.residents;
  const expires = get('time');
  expires.hidden = !!keepsake;
  expires.dateTime = new Date(city.expiresAt).toISOString();
  expires.textContent = 'Набор до ' + date.format(city.expiresAt);
  get('.city-post h3').textContent = city.name;
  get('.city-ink p').textContent = keepsake ? 'У каждого дома своя история. Здесь начинается твоя.' : topics.get(city.specialty)[1];
  get('.city-share').textContent = keepsake ? 'Позвать друга' : 'Поделиться';
  get('[data-play]').hidden = !!keepsake;
  get('.city-next').textContent = keepsake
    ? 'Открытка с твоим игровым именем ждёт в лаунчере. Открой «Города» и нажми «Моя открытка».'
    : 'Сохраним город при регистрации. Отправь заявку в игре или в разделе «Города» лаунчера. Когда тебя пригласят, подтверди вступление в игре.';
  for (const item of list.children) item.setAttribute('aria-pressed', String(item.dataset.city === city.id));
}
function directory() {
  const query = search.value.trim().toLocaleLowerCase('ru');
  let visible = 0;
  for (const item of list.children) {
    item.hidden = !item.querySelector('strong').textContent.toLocaleLowerCase('ru').includes(query);
    if (!item.hidden) visible++;
  }
  get('.city-no-match').hidden = visible > 0;
  get('.city-count').textContent = query ? visible + ' / ' + invitations.size : invitations.size;
}
function listCities() {
  // Retain keyboard focus and the list's scroll position between snapshots.
  const buttonById = new Map([...list.children].map(b => [b.dataset.city, b]));
  let i = 0;
  for (const city of invitations.values()) {
    let b = buttonById.get(city.id);
    if (!b) {
      b = document.createElement('button');
      b.type = 'button';
      b.dataset.city = city.id;
      const image = new Image(76,54);
      image.alt = '';
      image.loading = 'lazy';
      const text = document.createElement('span');
      text.append(document.createElement('strong'),document.createElement('small'));
      b.append(image,text);
    }
    if (b.querySelector('img').getAttribute('src') !== art(city)) b.querySelector('img').src = art(city);
    b.querySelector('strong').textContent = city.name;
    b.querySelector('small').textContent = topics.get(city.specialty)[0];
    b.setAttribute('aria-pressed',String(displayed?.id === city.id));
    if (list.children[i] !== b) list.insertBefore(b,list.children[i] || null);
    i++;
  }
  while (list.children.length > i) list.lastChild.remove();
  search.hidden = invitations.size < 5 && !search.value;
  directory();
}
function render() {
  clearTimeout(timer);
  for (const city of invitations.values()) if (city.expiresAt <= Date.now()) invitations.delete(city.id);
  const city = invitations.get(chosen || target);
  const missing = (chosen || params.has('city')) && !city;
  board.hidden = !invitations.size;
  if (!invitations.size) {
    displayed = undefined;
    tell(welcome ? 'Набор завершён. Твоя именная открытка доступна в лаунчере в разделе «Города».'
      : missing ? 'Это приглашение уже не действует. Сейчас открытых наборов нет.'
      : 'Пока нет открытых приглашений. Можно познакомиться с игроками на стене сообщества в игре.');
    return;
  }
  tell(missing ? welcome ? 'Именная открытка доступна в лаунчере. Ниже — другие города, которые сейчас зовут к себе.'
    : 'Это приглашение уже не действует. Можно выбрать другой город.' : '');
  selectCity(city || invitations.values().next().value);
  listCities();
  const next = Math.min(...[...invitations.values()].map(item => item.expiresAt));
  timer = setTimeout(render, Math.min(2147483647, Math.max(0, next - Date.now() + 1)));
}
async function cityFeed() {
  if (refresh.disabled) return;
  refresh.disabled = true;
  try {
    const rows = await openCities();
    invitations.clear();
    for (const city of rows) invitations.set(city.id,city);
    render();
  } catch {
    clearTimeout(timer);
    invitations.clear();
    displayed = undefined;
    board.hidden = true;
    tell(welcome ? 'Не удалось получить открытку. Свою можно сохранить в лаунчере в разделе «Города».'
      : 'Сейчас не удаётся проверить, где открыт набор. Попробуй обновить список чуть позже.');
  } finally {
    refresh.disabled = false;
    updated = Date.now();
  }
}
function currentCity() {
  if (displayed && valid(displayed) && Date.now() - updated < 90000) return displayed;
  void cityFeed();
  return undefined;
}
search.addEventListener('input',directory);
list.addEventListener('click', event => {
  const city = invitations.get(event.target.closest('button')?.dataset.city);
  if (!valid(city)) return;
  chosen = city.id;
  tell('');
  selectCity(city);
  if (matchMedia('(max-width: 860px)').matches) {
    get('.city-spotlight').scrollIntoView({block:'start'});
    get('.city-tools :not([hidden])').focus({preventScroll:true});
  }
});
get('[data-play]').addEventListener('click', event => {
  if (event.ctrlKey || event.shiftKey || event.metaKey || event.altKey) return;
  const city = currentCity();
  if (city) event.currentTarget.dispatchEvent(new CustomEvent('city-selected', {detail:city}));
  else {
    event.stopImmediatePropagation();
    event.preventDefault();
    tell('Проверяем приглашение. После обновления выбери город ещё раз.');
  }
}, {capture:true});
function manual(city, text) {
  if (city !== displayed) return;
  message.textContent = text;
  address.value = publicLink(city);
  address.hidden = false;
  address.select();
}
get('.city-share').addEventListener('click', async () => {
  const city = currentCity();
  if (!city) return;
  const url = publicLink(city);
  message.textContent = '';
  address.hidden = true;
  if (navigator.share) {
    try {
      await navigator.share({title:'RE:CREATED',text:'Город «' + city.name + '» ждёт новых жителей. Пойдём вместе?',url});
      return;
    } catch (error) {
      if (error.name === 'AbortError' || displayed !== city) return;
    }
  }
  try {
    await navigator.clipboard.writeText(url);
    if (displayed === city) message.textContent = 'Ссылка скопирована. Отправь её другу.';
  } catch { manual(city,'Скопируй ссылку и отправь её другу.'); }
});
async function saveCityCard() {
  const city = currentCity();
  if (!city) return;
  download.disabled = true;
  message.textContent = 'Рисуем открытку…';
  address.hidden = true;
  try {
    const { drawCityCard } = await import('./city-card.js?v=1');
    let qr = null;
    if (!isWelcome(city)) {
      const { QrCode } = await import('./vendor/qrcodegen.js');
      qr = QrCode.encodeText(publicLink(city),QrCode.Ecc.MEDIUM);
    }
    const canvas = await drawCityCard(city,art(city),'',qr);
    const blob = await new Promise(resolve => canvas.toBlob(resolve,'image/png'));
    if (!blob) throw Error();
    if (currentCity() !== city) return;
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = 'RECREATED-' + city.name.replace(/[^\p{L}\p{N}_ -]/gu,'').trim().slice(0,54) + '.png';
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href),30000);
    message.textContent = 'Открытка готова.';
  } catch {
    if (isWelcome(city)) message.textContent = 'Не удалось сохранить открытку. Попробуй в лаунчере.';
    else manual(city,'Не удалось сохранить открытку. Можно отправить ссылку на город.');
  } finally { download.disabled = false; }
}
download.addEventListener('click',saveCityCard);
refresh.addEventListener('click',cityFeed);
root.hidden = false;
if (document.querySelector('#trip [value="community"]:checked')) document.querySelector('.ticket-cities').hidden = false;
document.querySelector('#navigation a[href="#cities"]').hidden = false;
if (location.hash === '#cities') root.scrollIntoView({block:'start',behavior:'instant'});
function resume() {
  if (inView && !document.hidden && Date.now() - updated >= 30000) void cityFeed();
}
if ('IntersectionObserver' in window) {
  new IntersectionObserver(([entry]) => { inView = entry.isIntersecting; resume(); },
    {rootMargin:'320px 0px'}).observe(root);
} else inView = true;
document.addEventListener('visibilitychange',resume);
window.addEventListener('online',resume);
window.addEventListener('focus',resume);
setInterval(resume,15000);
void cityFeed();
