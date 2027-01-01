// The front page keeps its own menu and account flow. All other pages share this shell.
const sections = [
  ['atlas','Города','Атлас городов'], ['news','Газета','Газета Моржеграда'],
  ['vestnik','Вестник','Вестник Моржеграда'],
  ['guide','Путеводитель'], ['studio','Гербы','Мастерская гербов'], ['rules','Правила','Правила сервера']
];
const shell = document.querySelector('header[data-portal]');
const searchIcon = '<svg aria-hidden="true" viewBox="0 0 20 20"><path fill-rule="evenodd" d="M5 1h8v2h2v2h2v8h-2v2h2v2h2v2h-4v-2h-2v-2H5v-2H3v-2H1V5h2V3h2Zm1 3v1H4v6h2v1h6v-1h2V5h-2V4Z"/></svg>';
if (shell) {
  const links = sections.map(([id,text]) => '<a href="/'+id+'.html"'+(location.pathname==='/'+id+'.html'?' aria-current="page"':'')+'>'+text+'</a>').join('');
  shell.innerHTML = '<div class="wrap portal-bar"><a class="brand" href="/" aria-label="RE:CREATED, главная"><img src="/assets/walrus.png" width="38" height="38" alt=""><span>RE<b>:</b>CREATED</span></a>'+
    '<nav aria-label="На сайте" id="portal-nav">'+links+'</nav>'+
    '<button type="button" class="portal-find" aria-label="Поиск по сайту" aria-haspopup="dialog"></button>'+
    '<a class="portal-play" href="/#launcher">Играть</a>'+
    '<button type="button" class="portal-toggle" aria-label="Меню" aria-controls="portal-nav" aria-expanded="false"><svg aria-hidden="true" viewBox="0 0 20 20"><path d="M1 3h18v2H1zm0 6h18v2H1zm0 6h18v2H1z"/></svg></button></div>';
  const footer = document.querySelector('footer[data-portal]');
  footer.innerHTML = '<div class="wrap"><nav class="portal-links" aria-label="На главной"><a href="/">Главная</a><a href="/#trip">Первый рейс</a><a href="/#station">Кто в игре</a><a href="/#launcher">Скачать лаунчер</a><a href="/#help">Помощь</a><a href="/#follow">Сообщество</a></nav>'+
    '<div class="portal-foot"><span>© 2026 RE:CREATED</span><a href="https://t.me/servercp42" target="_blank" rel="noopener noreferrer">Telegram ↗</a><a href="https://discord.gg/Qcks6wsBUX" target="_blank" rel="noopener noreferrer">Discord ↗</a><a href="#main">Наверх ↑</a></div></div>';
  footer.querySelector('a[href="#main"]').onclick = event => {
    if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    window.scrollTo({top:0});
    shell.querySelector('.brand').focus({preventScroll:true});
  };
  const toggle = shell.querySelector('.portal-toggle');
  const menu = document.getElementById('portal-nav');
  const closeMenu = () => toggle.setAttribute('aria-expanded','false');
  toggle.onclick = () => {
    if (toggle.getAttribute('aria-expanded') === 'true') return closeMenu();
    toggle.setAttribute('aria-expanded','true');
    menu.firstElementChild.focus({preventScroll:true});
  };
  shell.addEventListener('keydown', event => {
    if (event.key === 'Escape' && toggle.getAttribute('aria-expanded') === 'true') {
      closeMenu();
      toggle.focus();
    }
  });
  document.addEventListener('click', event => { if (!toggle.contains(event.target)) closeMenu(); });
  document.addEventListener('focusin', event => { if (!shell.contains(event.target)) closeMenu(); });
  matchMedia('(max-width: 960px)').addEventListener('change',closeMenu);
} else {
  document.addEventListener('news-feature', async event => {
    const item = event.detail;
    if (!/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/.test(item.id) || !item.title.trim()) return;
    try {
      const {newsImage,newsHref} = await import('./news-data.js?v=2');
      const feature = document.querySelector('.press-feature');
      feature.href = newsHref(item.id);
      feature.querySelector('strong').textContent = item.title;
      feature.querySelector('small').textContent = 'Газета · '+new Intl.DateTimeFormat('ru-RU',{day:'numeric',month:'long',timeZone:'Europe/Minsk'}).format(new Date(item.publishedAt));
      const photo = newsImage(item);
      const img = feature.querySelector('img');
      if (photo) {
        img.addEventListener('error', () => { img.src = '/assets/post-rail.png'; }, {once:true});
        img.src = photo;
      }
    } catch { /* The editorial pick stays available. */ }
  });
}

const entries = [
  ['Начать играть', '/#launcher', 'Регистрация аккаунт войти установка скачать лаунчер windows mac macos telegram телеграм'],
  ['Выбрать цель на первый вечер', '/#trip', 'билет позвать друга путешествие первый рейс маршрут'],
  ['Найти приглашение города', '/#cities', 'открытка откликнуться жители набор'],
  ['Сейчас в игре', '/#station', 'онлайн игроки статус сервера'],
  ['Клавиши и команды', '/guide.html#controls', 'управление горячие кнопки клавиатура'],
  ['Первый вход и первые шаги', '/guide.html#start', 'f8 новичок начало помощь'],
  ['Как вступить в город', '/guide.html#cities', 'заявка подтверждение житель открытка'],
  ['Основание города', '/guide.html#founding', 'основать свой пилон территория границы'],
  ['Рецепт городского пилона', '/guide.html#recipe', 'создать материалы пресс крафт изготовить сделать скрафтить'],
  ['Карта и поездки', '/guide.html#travel', 'm маршрут пересадка транспорт'],
  ['Как найти платформу', '/guide.html#train', 'станция поезд железная дорога'],
  ['Места Моржеграда', '/guide.html#journal', 'журнал f9 метки исследование'],
  ['Как позвать игрока в город', '/guide.html#invite', 'пригласить глава заместитель строитель набор'],
  ['Работа и стройки', '/guide.html#projects', 'заказ подряд оплата проекты'],
  ['Команда и друзья', '/guide.html#community', 'o стена сообщество личные сообщения'],
  ['Герб своего города', '/studio.html', 'флаг эмблема символ цвета сохранить скачать картинка'],
  ['Помощь и частые вопросы', '/#help', 'ошибка пароль восстановление бот поддержка вход report'],
  ['Сообщество', '/#follow', 'discord дискорд telegram телеграм контакты команда'],
  ...sections.map(([key,short,name]) => [name||short,'/'+key+'.html',short+
    (key==='news'?' новости обновления статьи выпуски':key==='vestnik'?' индустриальный вестник события мира городской центр хроника городов государства новые игроки':'')])
];
const trigger = document.querySelector('.portal-find');
trigger.innerHTML = searchIcon+'<kbd aria-hidden="true">/</kbd>';
trigger.hidden = false;
const dialog = document.createElement('dialog');
dialog.className = 'site-search';
dialog.setAttribute('aria-label','Поиск по сайту');
dialog.innerHTML = '<div class="site-search-box">'+searchIcon+'<input autocomplete="off" type="search" maxlength="80" aria-label="Поиск по сайту" placeholder="Город, новость или вопрос" autofocus><button type="button" aria-label="Закрыть поиск">×</button></div>'+
  '<div class="site-search-list"></div><p role="status"></p>';
document.body.append(dialog);
const input = dialog.querySelector('input');
const list = dialog.querySelector('.site-search-list');
const status = dialog.querySelector('p');
const norm = value => value.toLocaleLowerCase('ru').replaceAll('ё','е');
const ignore = new Set(['как','мне','на','в','где','и','у','для','что','это','с','к','из','или','не','до']);
let remote = [], generation = 0, loading = false;
function results() {
  const q = input.value.trim();
  const words = norm(q).split(/[^а-яa-z0-9.]+/).filter(t => t && !ignore.has(t));
  const tokens = words.length ? words.map(word => word.length>4 ? word.replace(/(иями|ами|ого|ему|ому|ыми|ить|ать|ах|ях|ов|ей|ом|ам|ая|ый|ое|ую|ы|а|и|е|у|я|о)$/,'') : word) : [norm(q)];
  const items = q ? [...entries,...remote].filter(([title,url,hints,,until]) => {
    if (until && until<=Date.now()) return false;
    const text = norm(title+' '+hints);
    return tokens.every(t => text.includes(t));
  })
    .sort(([a],[b]) => Number(norm(b).includes(norm(q))) - Number(norm(a).includes(norm(q)))).slice(0,12) : entries.slice(0,6);
  if (q) items.push(['Искать «'+q+'» в правилах','/rules.html?q='+encodeURIComponent(q),'','Правила']);
  const rows = items.map(([name,href,,type]) => {
    const a = document.createElement('a');
    a.href = href;
    const label = document.createElement('span');
    label.textContent = name.length > 120 ? name.slice(0,117)+'…' : name;
    const group = document.createElement('small');
    group.textContent = type || (href.startsWith('/guide') ? 'Путеводитель' : href.startsWith('/#') ? 'Главная' : 'Раздел');
    a.append(label,group);
    return a;
  });
  list.replaceChildren(...rows);
  list.scrollTop = 0;
  status.textContent = !q ? 'Быстрые ссылки' : loading ? 'Ищем в разделах сайта…' :
    rows.length === 1 ? 'Совпадений нет. Попробуй другое слово.' :
    matchMedia('(pointer:coarse)').matches ? 'Нажми на результат, чтобы открыть страницу' : '↑ ↓ Выбор   ·   Enter Открыть';
}
async function ruleEntries() {
  const response = await fetch('/server-rules.md',{credentials:'omit',signal:AbortSignal.timeout(6000)});
  if (!response.ok) return [];
  const body = await response.text();
  const rules = [];
  for (const match of body.matchAll(/^\*\*(\d+\.\d+)\.\*\*\s+(.+)$/gm)) {
    const [,id,text] = match;
    rules.push([id+'. '+text.replaceAll('**',''),'/rules.html#rule-'+id.replace('.','-'),'пункт правила','Правила']);
  }
  return rules;
}
async function liveResults(id) {
  const sources = [
    ruleEntries(),
    import('./news-data.js?v=2').then(async api => (await api.loadNews()).map(item =>
      [item.title,api.newsHref(item.id),item.body,'Газета'])),
    import('./news-data.js?v=2').then(async api => (await api.loadArticles()).map(item =>
      [item.title,api.newsHref(item.id),[item.topic,item.summary,...item.sections.flat()].join(' '),'Статья'])),
    import('./vestnik-data.js?v=1').then(async api => (await api.loadEdition()).stories.map(item =>
      [item.headline, '/vestnik.html#'+item.id, item.body, api.demo ? 'Вестник · пример' : 'Вестник'])),
    import('./city-data.js?v=1').then(async api => (await api.openCities()).map(city =>
      [city.name,api.invitationUrl(city),api.topics.get(city.specialty)[0],document.documentElement.hasAttribute('data-demo')?'Город · пример':'Город',city.expiresAt]))
  ];
  let remaining = sources.length;
  for (const request of sources) request.catch(() => []).then(rows => {
    if (generation !== id || !dialog.open) return;
    remote.push(...rows);
    loading = --remaining > 0;
    if (input.value && !list.contains(document.activeElement)) results();
  });
}
function openSearch() {
  if (document.querySelector('dialog[open]')) return;
  remote = [];
  loading = true;
  input.value = '';
  results();
  dialog.showModal();
  input.focus();
  void liveResults(++generation);
}
trigger.onclick = openSearch;
dialog.querySelector('button').onclick = () => dialog.close();
dialog.addEventListener('click', event => {
  if (event.target === dialog || event.target.closest('a')) dialog.close();
});
input.addEventListener('input',results);
dialog.addEventListener('keydown',event => {
  if (event.target === input && event.key === 'Enter' && !event.isComposing) {
    event.preventDefault();
    list.firstElementChild?.click();
  }
  if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return;
  event.preventDefault();
  const at = document.activeElement;
  const next = event.key === 'ArrowDown' ? at.nextElementSibling : at.previousElementSibling;
  if (list.contains(at)) (next || input).focus();
  else (event.key === 'ArrowDown' ? list.firstElementChild : list.lastElementChild)?.focus();
});
document.addEventListener('keydown',event => {
  if (event.defaultPrevented || event.isComposing || event.altKey || event.target.isContentEditable ||
    event.target.closest('input,textarea,select,dialog') || document.querySelector('dialog[open]')) return;
  if ((event.key === '/' && !event.ctrlKey && !event.metaKey) ||
      ((event.ctrlKey || event.metaKey) && event.code === 'KeyK')) {
    event.preventDefault();
    openSearch();
  }
});
