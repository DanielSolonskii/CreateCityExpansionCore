// The public invitation contains one of these three keys, never registration data.
const routes = new Map([
  ['explore', {
    number: '01', key: 'F9', title: 'Первая отметка на карте',
    before: 'Открой журнал клавишей ', after: '. Выбери точку и нажми «Идти к месту».',
    invite: 'Пойдём исследовать Моржеград?',
    together: 'Выберем одно место в журнале и встретимся у метки.'
  }],
  ['city', {
    number: '02', key: 'F8', title: 'Город с первого блока',
    before: 'Нажми ', after: ' и открой «Первые шаги». Собери материалы для пилона и выбери участок.',
    invite: 'Давай построим свой город?',
    together: 'Я найду место, а ты поможешь собрать материалы для пилона.'
  }],
  ['community', {
    number: '03', key: 'O', title: 'Свои люди на сервере',
    before: 'Нажми ', after: ' и открой «Мой город» → «Города приглашают».',
    invite: 'Найдём команду вместе?',
    together: 'Заглянем на стену сообщества и выберем общую стройку.'
  }]
]);
const trip = document.querySelector('#trip');
const picture = trip.querySelector('img');
const action = trip.querySelector('[data-play]');
const feedback = trip.querySelector('.trip-feedback');
const address = trip.querySelector('.trip-address');
const download = trip.querySelector('.invite-image');
const signup = document.querySelector('#signup');
const form = signup.querySelector('form');
const selected = form.elements.starterRoute;
const cityAction = document.querySelector('#cities [data-play]');
const selection = form.querySelector('.signup-route');
const register = document.querySelector('#start button.signup-link');
const ready = document.querySelector('#start .ready-invite');
const requested = new URLSearchParams(location.search).get('route');
const invitation = routes.has(requested);
let current;
let destination;

function publicUrl(id) {
  return 'https://recreated.ru/?route=' + id + '#trip';
}

function instruction(el, route) {
  const key = document.createElement('kbd');
  key.textContent = route.key;
  el.replaceChildren(route.before, key, route.after);
}

function showRoute(id) {
  const route = routes.get(id);
  if (!route) return;
  current = id;
  picture.src = 'assets/route-' + id + '.png';
  trip.querySelector('.ticket-number').textContent = '№ ' + route.number;
  trip.querySelector('.ticket-stub b').textContent = route.key;
  trip.querySelector('h3').textContent = route.title;
  instruction(trip.querySelector('.ticket-step'), route);
  const cities = trip.querySelector('.ticket-cities');
  if (cities) cities.hidden = id !== 'community' || document.querySelector('#cities').hidden;
  feedback.textContent = '';
  address.hidden = true;
  address.value = publicUrl(id);
  if (!matchMedia('(prefers-reduced-motion: reduce)').matches) {
    trip.querySelector('.ticket-copy').animate?.([
      { transform: 'translateY(4px)', opacity: .6 }, { transform: 'translateY(0)', opacity: 1 }
    ], { duration: 190, easing: 'ease-out' });
  }
}

// Changing the preview or opening a friend's link alone never modifies an account.
function chooseRoute(id, city) {
  const route = routes.get(id);
  destination = city;
  if (form.elements.starterCity) form.elements.starterCity.value = city?.id || '';
  selected.value = route ? id : '';
  selection.hidden = !route;
  form.querySelector('p').hidden = !!route;
  selection.querySelector('span').textContent = city ? 'Город · ' + city.name : route ? route.title : '';
}

// Only an explicit click on a current listing can attach a city to signup.
cityAction?.addEventListener('city-selected', event => {
  if (!register || register.hidden || form.hidden || form.elements.username.disabled) return;
  chooseRoute('community', event.detail);
});
trip.querySelector('fieldset').addEventListener('change', event => showRoute(event.target.value));
action.addEventListener('click', event => {
  if (event.ctrlKey || event.shiftKey || event.altKey || event.metaKey ||
      !register || register.hidden || form.hidden || form.elements.username.disabled) return;
  chooseRoute(current);
}, { capture: true });
selection.querySelector('button').addEventListener('click', () => {
  chooseRoute('');
  form.elements.username.focus();
});
const updateAction = () => {
  const pending = form.hidden || form.elements.username.disabled;
  selection.querySelector('button').disabled = pending;
  action.textContent = !register || register.hidden ? 'Как начать играть →'
    : pending ? 'Продолжить регистрацию →' : 'Выбрать и играть →';
  if (cityAction) cityAction.textContent = !register || register.hidden ? 'Как начать играть →'
    : pending ? 'Продолжить регистрацию →' : 'Выбрать город и играть →';
};
const observer = new MutationObserver(updateAction);
for (const el of [form, form.elements.username, register]) {
  if (el) observer.observe(el, { attributes: true, attributeFilter: ['hidden', 'disabled'] });
}
signup.addEventListener('signup-complete', () => {
  const id = selected.value;
  const route = routes.get(id);
  const goal = document.querySelector('#start .first-goal');
  if (destination) {
    goal.textContent = 'В игре нажми «Посмотреть приглашение» и отправь заявку в город «' + destination.name + '». В лаунчере он появится в разделе «Города».';
  } else if (route) instruction(goal, route);
  trip.querySelector('.trip-intro').textContent = 'Теперь можешь выбрать билет для друга и отправить ему приглашение.';
  ready.hidden = false;
  // Keep the confirmed route even when the visitor previews a different ticket afterwards.
  ready.querySelector('button').addEventListener('click', () => shareRoute(ready, id, destination));
});

async function shareRoute(container, id, city) {
  const message = container.querySelector('.trip-feedback');
  const link = container.querySelector('.trip-address');
  const active = () => container !== trip || id === current;
  const route = routes.get(id);
  const url = city ? 'https://recreated.ru/?city=' + city.id + '#cities' : route ? publicUrl(id) : 'https://recreated.ru/#trip';
  const text = city ? 'Пойдём вместе в город «' + city.name + '» на RE:CREATED?'
    : route ? route.invite + ' ' + route.together : 'Поиграем вместе на RE:CREATED? Выберем, с чего начать в Моржеграде.';
  link.hidden = true;
  message.textContent = '';
  if (navigator.share) {
    try {
      await navigator.share({ title: 'RE:CREATED', text, url });
      return;
    } catch (error) {
      if (error.name === 'AbortError' || !active()) return;
    }
  }
  try {
    await navigator.clipboard.writeText(url);
    if (active()) message.textContent = 'Ссылка скопирована. Отправь её другу.';
  } catch {
    if (!active()) return;
    message.textContent = 'Скопируй ссылку и отправь её другу.';
    link.value = url;
    link.hidden = false;
    link.select();
  }
}
trip.querySelector('.invite-copy').addEventListener('click', () => shareRoute(trip, current));

download.addEventListener('click', async () => {
  const id = current;
  download.disabled = true;
  feedback.textContent = 'Рисуем билет…';
  try {
    const { saveTicket } = await import('./ticket-image.js?v=1');
    await saveTicket(id, routes.get(id), publicUrl(id));
    if (id === current) feedback.textContent = 'Билет готов. Отправь картинку другу или открой ссылку по QR-коду.';
  } catch {
    if (id === current) {
      feedback.textContent = 'Не удалось сохранить картинку. Поделись ссылкой на маршрут.';
      address.hidden = false;
    }
  } finally { download.disabled = false; }
});

const initial = invitation ? requested : 'explore';
trip.querySelector('[value="' + initial + '"]').checked = true;
if (invitation) {
  trip.querySelector('.eyebrow').textContent = 'RE:CREATED · Minecraft × Create';
  trip.querySelector('.trip-intro').textContent = 'Друг зовёт тебя в Моржеград. Бери тот же маршрут или выбери свой.';
}
showRoute(initial);
updateAction();
trip.hidden = false;
const explore = document.querySelector('.hero-foot .explore');
explore.href = '#trip';
explore.querySelector('span').textContent = 'Выбрать путь';
if (location.hash === '#trip') trip.scrollIntoView({ block: 'start', behavior: 'instant' });
