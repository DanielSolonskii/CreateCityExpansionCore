(() => {
  const root = document.getElementById('city-story');
  const find = selector => root.querySelector(selector);
  const all = selector => Array.from(root.querySelectorAll(selector));
  const pages = all('.ct-page');
  const field = find('#ct-input');
  const atlas = find('.ct-atlas');
  const invite = find('.ct-invite');
  const forward = find('.ct-next');
  const steps = all('.ct-route li');
  const status = find('.ct-status');
  const template = {"tower":["00000000000000000000000000000000","00000000000000000000000000000000","00000000000000000000000000000000","00001111111111111111111111110000","00001111111111111111111111110000","00001111111111111111111111110000","00001111111111111111111111110000","00001111111111111111111111110000","00001111111112222221111111110000","00001111112112222222112111110000","00001111111112222221111111110000","00001111111112222221111111110000","00001111111112222221111111110000","00001111111112222221111111110000","00001111111112222221111111110000","00001111111112222221111111110000","00001111112222222222221111110000","00001111112222222222221111110000","00001111112222222222221111110000","00001111112222222222221111110000","00001111112222222222221111110000","00000111112222222222221111100000","00000011112222222222221111000000","00000001111111111111111110000000","00000000111111111111111100000000","00000000011111111111111000000000","00000000001111111111110000000000","00000000000111111111100000000000","00000000000011111111000000000000","00000000000000000000000000000000","00000000000000000000000000000000","00000000000000000000000000000000"],"gear":["00000000000000000000000000000000","00000000000000000000000000000000","00000000000000000000000000000000","00001111111111111111111111110000","00001111111111111111111111110000","00001111111111111111111111110000","00001111111111111111111111110000","00001111111111111111111111110000","00001111111111111111111111110000","00001111111111112111111111110000","00001111111111122211111111110000","00001111111111222221111111110000","00001111111112222222111111110000","00001111111122111122211111110000","00001111111222111122221111110000","00001111112222111122222111110000","00001111111222111122221111110000","00001111111122111122211111110000","00001111111112222222111111110000","00001111111111222221111111110000","00001111111111122211111111110000","00000111111111112111111111100000","00000011111111111111111111000000","00000001111111111111111110000000","00000000111111111111111100000000","00000000011111111111111000000000","00000000001111111111110000000000","00000000000111111111100000000000","00000000000011111111000000000000","00000000000000000000000000000000","00000000000000000000000000000000","00000000000000000000000000000000"],"industry":["00000000000000000000000000000000","00000000000000000000000000000000","00000000000000000000000000000000","00001111111111111111111111110000","00001111111111111111111111110000","00001111111111111111111111110000","00001111111111111111111111110000","00001111111111111111111111110000","00001111111111111122211111110000","00001111111111111122211111110000","00001111111111111122211111110000","00001111111222111122211111110000","00001111111222111122211111110000","00001111111222111122211111110000","00001111111222111122211111110000","00001111122222222222222111110000","00001111122222222222222111110000","00001111122222222222222111110000","00001111122222222222222111110000","00001111122222222222222111110000","00001111122222222222222111110000","00000111122222222222222111100000","00000011111222111122211111000000","00000001111111111111111110000000","00000000111111111111111100000000","00000000011111111111111000000000","00000000001111111111110000000000","00000000000111111111100000000000","00000000000011111111000000000000","00000000000000000000000000000000","00000000000000000000000000000000","00000000000000000000000000000000"],"palette":["#D0483C","#D0793A","#D6B23C","#9BB53F","#4FA845","#2FA37C","#2E9BB5","#3A78C4","#4A5CC0","#6B4FB5","#9346A8","#C0437E","#8C5A3C","#5C7C99","#4C7F6B","#B08A3E"],"ink":["transparent","city","#E7E8DB","#182022","#D3A363","#D0483C","#D0793A","#D6B23C","#4FA845","#2FA37C","#2E9BB5","#3A78C4","#6B4FB5","#C0437E","#8C5A3C","#5C7C99"]};
  const patterns = ['tower', 'gear', 'industry'];
  const symbols = ['Башня', 'Шестерня', 'Завод'];
  const colors = ['Красный', 'Оранжевый', 'Жёлтый', 'Бирюзовый', 'Голубой', 'Синий', 'Фиолетовый', 'Розовый'];
  const palette = [0, 1, 2, 5, 6, 7, 9, 11].map(n => template.palette[n]);
  const friends = ['Dimon_163', 'Sanya_52'];
  const ranks = ['Житель', 'Строитель', 'Заместитель'];
  const origin = 10, platform = 19, columns = 6, limit = 25;
  let state;

  function makeButton(parent, label, action) {
    const node = document.createElement('button');
    node.type = 'button';
    node.textContent = label;
    node.addEventListener('click', action);
    parent.append(node);
    return node;
  }
  const cityKey = 'recreated:demo-city:v1';
  function remember() {
    try {
      sessionStorage.setItem(cityKey, JSON.stringify({ ...state, city: field.value }));
    } catch {
      // Private browsing may disable storage. The current demo still works in memory.
    }
  }
  function selected(buttons, index) {
    buttons.forEach((button, i) => button.setAttribute('aria-pressed', String(i === index)));
  }
  function draw(canvas, index) {
    const ctx = canvas.getContext('2d');
    ctx.clearRect(0,0,32,32);
    template[patterns[index]].forEach((line, y) => {
      Array.from(line).forEach((pixel, x) => {
        if (pixel === '0') return;
        ctx.fillStyle = pixel === '1' ? palette[state.color] : template.ink[parseInt(pixel, 16)];
        ctx.fillRect(x, y, 1, 1);
      });
    });
  }
  const designs = symbols.map((name, i) => {
    const button = makeButton(find('.ct-designs'), name, () => {
      state.symbol = i;
      identity();
      remember();
    });
    const icon = document.createElement('canvas');
    icon.width = icon.height = 32;
    icon.setAttribute('aria-hidden', 'true');
    button.prepend(icon);
    return button;
  });
  const paints = palette.map((color, i) => {
    const button = makeButton(find('.ct-paints'), '', () => {
      state.color = i;
      identity();
      remember();
    });
    button.style.setProperty('--paint', color);
    button.setAttribute('aria-label', colors[i]);
    button.title = colors[i];
    return button;
  });
  function updateName() {
    const name = field.value.trim();
    const size = Math.min(8.1, 84 / Math.max(Array.from(name).length, 1));
    root.style.setProperty('--letters', 'clamp(14px,' + size + 'cqw,54px)');
    all('.ct-name').forEach(elem => elem.textContent = name || '…');
    field.setAttribute('aria-invalid', String(!name));
    find('.ct-form .ct-action').disabled = !name;
  }
  function identity() {
    updateName();
    root.style.setProperty('--city', palette[state.color]);
    root.style.setProperty('--contour', 'color-mix(in srgb, var(--city) 58%, #fff)');
    selected(designs, state.symbol);
    selected(paints, state.color);
    all('canvas').forEach(elem => {
      const sample = designs.indexOf(elem.parentElement);
      draw(elem, sample < 0 ? state.symbol : sample);
    });
    find('.ct-sign canvas').setAttribute('aria-label', symbols[state.symbol] + ', цвет — ' + colors[state.color].toLowerCase());
  }
  const examples = ['Стальногорск', 'Тихая Пристань', 'Медный Бор', 'Рельсово', 'Северозёрск', 'Клёпкино'];
  let example = 0;
  const suggest = makeButton(find('.ct-naming'), '↻ Подобрать', () => {
    if (examples[example] === field.value.trim()) example = (example + 1) % examples.length;
    field.value = examples[example];
    example = (example + 1) % examples.length;
    updateName();
    status.textContent = 'Название города — ' + field.value;
    remember();
  });
  suggest.className = 'ct-suggest';
  suggest.setAttribute('aria-label', 'Подобрать название города');
  field.before(suggest);
  field.addEventListener('input', () => { updateName(); remember(); });
  find('.ct-form .ct-action').addEventListener('click', () => {
    if (field.value.trim()) go(1);
  });
  field.addEventListener('keydown', event => {
    if (event.key !== 'Enter' || event.isComposing || !field.value.trim()) return;
    // The next page focuses a plot. Do not let the same Enter also claim it.
    event.preventDefault();
    go(1);
  });
  function distance(i, j) {
    return Math.abs(i % columns - j % columns) + Math.abs(Math.floor(i / columns) - Math.floor(j / columns));
  }
  function touches(i, j) {
    return distance(i, j) === 1;
  }
  function canAdd(land, i) {
    return Number.isInteger(i) && i >= 0 && i < 30 && land.length < limit &&
      !land.includes(platform) && !land.includes(i) && land.some(j => touches(i,j));
  }
  const plots = Array.from({ length: 30 }, (_, i) => {
    const cell = makeButton(atlas, '', event => {
      if (state.land.includes(platform)) return;
      if (!canAdd(state.land, i)) {
        const message = state.land.includes(i) ? 'Участок уже твой. Выбери соседний «+».' :
          'Выбери «+» рядом с границей. По диагонали присоединить участок нельзя.';
        territory(state.land.length < limit ? message : '');
        return;
      }
      state.land.push(i);
      territory();
      remember();
      const next = invite.hidden ? find('.ct-suggested') || find('.ct-undo') : invite;
      if (event.detail === 0) next.focus({preventScroll: true});
      if (!invite.hidden || event.detail === 0) next.scrollIntoView({block: 'nearest'});
    });
    if (i === origin) {
      const flag = document.createElement('canvas');
      flag.width = flag.height = 32;
      flag.setAttribute('aria-hidden', 'true');
      cell.append(flag);
    } else {
      const mark = document.createElement('span');
      mark.className = i === platform ? 'ct-goal' : 'ct-plus';
      mark.textContent = i === platform ? '02' : '+';
      cell.append(mark);
    }
    return cell;
  });
  function territory(note) {
    const land = state.land;
    const connected = land.includes(platform);
    // Every orthogonal neighbour can be claimed, so the closest plot gives an exact distance.
    const remaining = Math.min(...land.map(i => distance(i, platform)));
    let suggested = false;
    plots.forEach((cell, i) => {
      const owned = land.includes(i);
      const free = canAdd(land, i);
      const guide = !suggested && free && distance(i, platform) === remaining - 1;
      if (guide) suggested = true;
      const coord = 'АБВГДЕ'[i % columns] + (Math.floor(i / columns) + 1);
      const kind = i === origin ? 'Пилон' : i === platform ? 'Перрон 02' : 'Участок';
      cell.classList.toggle('ct-owned', owned);
      cell.classList.toggle('ct-free', free);
      cell.classList.toggle('ct-suggested', guide);
      cell.tabIndex = free ? 0 : -1;
      cell.setAttribute('aria-label', kind + ' ' + coord + (owned ? ', в городе' : free ? ', присоединить' : ', вне границ') +
        (guide ? ', по пути к перрону' : ''));
      if (i !== origin && i !== platform) cell.firstChild.hidden = !free;
      if (!owned) return;
      for (const [edge, delta] of [['l', -1], ['r', 1], ['t', -columns], ['b', columns]]) {
        const inside = land.includes(i + delta) && touches(i, i + delta);
        cell.style.setProperty('--' + edge, inside ? '0px' : delta < 0 ? '2px' : '-2px');
      }
    });
    find('.ct-measure strong').textContent = 'Участки ' + land.length + ' / ' + limit;
    find('.ct-undo').disabled = land.length === 1;
    const unit = remaining === 1 ? 'ход' : remaining < 5 ? 'хода' : 'ходов';
    find('.ct-land-title').textContent = connected ? 'Перрон в городе!' : 'До перрона ' + remaining + ' ' + unit;
    find('.ct-prompt').textContent = connected
      ? (state.invited ? 'Димон и Саня уже здесь. Можешь изменить их роли.'
        : 'До первой электрички надо повесить фонари. Позови друзей на помощь.')
      : 'Расширь границы до платформы «02». Нажимай на «+» рядом с городом.';
    find('.ct-tip').hidden = connected;
    find('.ct-tip').textContent = note || (connected ? ''
      : land.length >= limit ? 'Все 25 участков заняты. Отмени последние ходы и сверни к перрону.'
      : remaining === 1 ? 'Остался один ход! Нажми на «02».'
      : 'Золотой «+» подсказывает короткий путь. Можно выбрать и свой.');
    invite.hidden = !connected;
    status.textContent = find('.ct-land-title').textContent;
  }
  find('.ct-undo').onclick = () => {
    if (state.land.length > 1) state.land.pop();
    territory();
    remember();
  };
  find('.ct-rename').onclick = () => go(0);
  invite.onclick = () => {
    if (!state.land.includes(platform)) return;
    state.invited = true;
    go(2);
  };
  const buttons = ranks.map((name, i) => makeButton(find('.ct-roles'), name, () => {
    state.jobs[state.person] = i;
    state.tried = true;
    team();
    remember();
    if (!forward.hidden) forward.scrollIntoView({block: 'nearest'});
  }));
  function team() {
    const person = state.person;
    const role = state.jobs[person];
    const solved = person === 0 ? role > 0 : role === 2;
    const prompts = ['Фонари принёс, а ставить не даёт. Откроешь мне доступ к стройке?',
      'У путей есть место под склад. Можно я присоединю эти участки к городу?'];
    const replies = ['Готово! Смотри, как светится перрон.', 'Отлично, займусь складом. Слышу гудок, бегу к вам!'];
    const advice = ['Житель не может ставить блоки. Назначь Димона строителем.',
      'Границы города могут расширять глава и его заместитель.'];
    const roster = all('.ct-roster dl div');
    friends.forEach((friend, i) => {
      roster[i + 1].classList.toggle('ct-speaking', i === person);
      roster[i + 1].querySelector('dd').textContent = ranks[state.jobs[i]];
    });
    find('.ct-chat b').textContent = friends[person];
    find('.ct-chat p').textContent = solved ? replies[person] : prompts[person];
    find('.ct-hint').textContent = solved ? (person ? 'Саня может расширять город. Склад будет у путей.'
      : role === 2 ? 'Заместитель может и строить, и расширять город. Для фонарей хватит строителя.' : 'Димон может строить. Осталось найти место для склада.')
      : state.tried ? advice[person] : (person ? 'Кто может расширять границы города?' : 'Выбери роль для Димона.');
    selected(buttons, role);
    forward.hidden = !solved;
    forward.textContent = person ? 'Получить билет →' : 'Ответить Сане →';
    find('.ct-return').textContent = person ? '← К Димону' : '← К карте';
  }
  forward.onclick = () => {
    if (state.person === 1) return go(3);
    state.person = 1;
    state.tried = false;
    go(2);
  };
  find('.ct-return').onclick = () => {
    if (state.person === 0) return go(1);
    state.person = 0;
    state.tried = false;
    go(2);
  };
  function showPage() {
    pages.forEach((page, index) => page.hidden = index !== state.page);
    steps.forEach((step, i) => {
      step.classList.toggle('ct-done', i < state.page);
      step.firstChild.textContent = i < state.page ? '✓' : String(i + 1);
      if (i === state.page) step.setAttribute('aria-current', 'step');
      else step.removeAttribute('aria-current');
    });
    if (state.page === 1) {
      territory();
      if (state.invited) invite.textContent = 'К жителям →';
    }
    if (state.page === 2) team();
    status.textContent = pages[state.page].querySelector('h3').textContent;
  }
  function go(index) {
    state.page = index;
    showPage();
    remember();
    if (index === 3) root.dispatchEvent(new Event('demo-complete'));
    const book = find('.ct-book');
    const bounds = book.getBoundingClientRect();
    const inset = parseFloat(getComputedStyle(book).scrollMarginTop);
    if (bounds.top < inset || bounds.bottom > window.innerHeight) book.scrollIntoView({ block: 'start' });
    const target = [
      field,
      invite.hidden ? find('.ct-suggested') || find('.ct-undo') : invite,
      buttons[state.jobs[state.person]],
      find('#save-ticket')
    ][index];
    target.focus({preventScroll:true});
  }
  function restore(saved = {}) {
    const valid = (index, length) => Number.isInteger(index) && index >= 0 && index < length ? index : 0;
    const name = saved.city;
    const value = typeof name === 'string' ? name.slice(0,32) : 'Моржеград';
    if (field.value !== value) field.value = value;
    state = {
      page:valid(saved.page, 4), symbol:valid(saved.symbol ?? 2, patterns.length),
      color:valid(saved.color, palette.length), land:[origin], person:valid(saved.person, 2),
      tried:!!saved.tried, invited:!!saved.invited, jobs:[valid(saved.jobs?.[0], 3), valid(saved.jobs?.[1], 3)]
    };
    if (Array.isArray(saved.land)) {
      for (const i of saved.land.slice(1, limit)) {
        if (!canAdd(state.land, i)) break;
        state.land.push(i);
      }
    }
    if (state.page > 1 && !state.land.includes(platform)) state.page = 1;
    if (!field.value.trim()) state.page = 0;
    invite.textContent = 'Позвать Димона и Саню →';
    identity();
    showPage();
  }
  find('.ct-replay').onclick = () => { restore(); go(0); };
  let saved;
  try {
    saved = JSON.parse(sessionStorage.getItem(cityKey));
  } catch {
    // Missing or malformed snapshots start at the sign.
  }
  restore(saved ?? {});
  if (state.page === 3) {
    // Other deferred scripts install the invitation and progress handlers after this file.
    document.addEventListener('DOMContentLoaded', () => root.dispatchEvent(new Event('demo-complete')), {once:true});
  }
})();
