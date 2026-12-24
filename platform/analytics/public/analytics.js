// No HTML from the report is interpreted as markup. Keep the key inside this module.
const byId = id => document.getElementById(id);
const content = byId("content");
const valid = Number.isFinite;
const format = new Intl.NumberFormat("ru-RU", { maximumFractionDigits: 2 });
const number = n => valid(n) ? format.format(n) : "—";
const unit = suffix => n => valid(n) ? number(n) + " " + suffix : "—";
const pct = unit("%");
const ms = unit("мс");
const duration = n => {
  if (!valid(n) || n < 0) return "—";
  if (n < 60) return unit("с")(n);
  const minutes = Math.floor(n / 60);
  if (minutes < 60) return unit("мин")(minutes);
  return number(Math.floor(minutes / 60)) + " ч" + (minutes % 60 ? " " + minutes % 60 + " мин" : "");
};
const date = value => {
  if (!value) return "—";
  const d = new Date(value);
  return valid(d.valueOf()) ? d.toLocaleDateString("ru-RU", { timeZone: "UTC" }) : "—";
};
function timestamp(value) {
  const d = value && new Date(value);
  return d && valid(d.valueOf()) ? date(d) + " " + d.toISOString().slice(11, 16) : "—";
}

const codes = new Map(Object.entries({
  building: "Строительство", engineering: "Инженерия", production: "Производство", rail: "Железные дороги",
  energy: "Энергетика", trade: "Торговля", city: "Города", logistics: "Логистика", exploration: "Исследования",
  mining: "Добыча", farming: "Фермерство", social: "Общение", learning: "Обучение", decor: "Декор", other: "Прочее",
  LAUNCH_CLICK: "Нажали «Играть»", AUTH_READY: "Вошли в аккаунт", UPDATE_READY: "Обновили сборку",
  PROCESS_START: "Запустили игру", JOIN: "Зашли на сервер", ACTIVE_10: "10 минут активности",
  ACTIVE_30: "30 минут активности", CITY: "Город", MECHANISM: "Механизмы",
  CITY_JOIN: "Вступление в город", CITY_CREATED: "Создание города", FRIEND_ACCEPTED: "Добавление друга",
  CITY_PLOT_CLAIMED: "Получение участка", PROJECT_ADDED: "Создание проекта", FIRST_CRAFT: "Первый крафт",
  FIRST_RESOURCE: "Первый ресурс", FIRST_DEATH: "Первая смерть", FIRST_MECHANISM: "Первый механизм", FIRST_TRADE: "Первая сделка",
  FIRST_PLACE: "Первая установка блока", FIRST_KILL: "Первая победа в бою",
  BREAK: "Добыча блоков", PLACE: "Установка блоков", CRAFT: "Крафт", USE: "Использование",
  KILL: "Победы в бою", DEATH: "Смерти", RESOURCE: "Добыча ресурсов",
  OPEN: "Открытие лаунчера", AUTH_START: "Начало входа", CHECK_START: "Проверка сборки",
  DOWNLOAD_START: "Начало загрузки", DOWNLOAD_END: "Конец загрузки", JAVA_START: "Запуск Java",
  NEOFORGE: "NeoForge", MODS_READY: "Моды загружены", RESOURCES: "Ресурсы", MAIN_MENU: "Главное меню",
  CONNECT: "Подключение", WORLD_READY: "Мир загружен",
  RAM_GB: "ОЗУ, ГБ", CPU_THREADS: "Потоки процессора", HEAP_GB: "Память игры, ГБ", HEIGHT: "Высота окна, px",
  DISABLED_MODS: "Отключённые моды", AUTO_START: "Автозапуск", FAST_START: "Быстрый запуск",
  RENDER_DISTANCE: "Дальность прорисовки", SHADERS: "Шейдеры", GPU_NVIDIA: "NVIDIA", GPU_AMD: "AMD",
  GPU_INTEL: "Intel", GPU_OTHER: "Другая видеокарта",
  WINDOWS_MAJOR: "Версия Windows", CPU_INTEL: "Процессор Intel", CPU_AMD: "Процессор AMD",
  GPU_FAMILY: "Семейство видеокарты", VRAM_GB: "Видеопамять",
  SURVEY_REASON: "Причина выхода", SURVEY_INTEREST: "Интерес к игре", GOOD: "Всё понравилось", LAGS: "Задержки",
  CONFUSING: "Сложно разобраться", NO_GOAL: "Нет цели", OTHER: "Другое", BUILD: "Строительство",
  INDUSTRY: "Промышленность", TRADE: "Торговля", RAIL: "Железные дороги", SOCIAL: "Общение",
  PROCESS_EXIT: "Завершение игры", LAUNCH_FAILED: "Ошибка запуска", ABNORMAL: "Аварийный выход",
  CRASH_REPORT: "Создан отчёт о сбое", LAUNCH_CONFIG: "Конфигурация запуска", GAME_BUILD: "Игровая сборка",
  SERVER_DISCONNECT: "Разрыв соединения", TIMEOUT: "Тайм-аут", KICK: "Исключение с сервера",
  SERVER_STOP: "Остановка сервера", QUIT: "Выход", NORMAL: "Штатное завершение",
  MAP: "Карта", PROFILE: "Профиль", COMMUNITY: "Сообщество", PYLON: "Пилон",
  SESSION_START: "Начало сессии", SESSION_END: "Конец сессии", SESSION_CHECKPOINT: "Промежуточный замер",
  PLAYER_JOIN: "Вход", PLAYER_LEAVE: "Выход", CITY_LEAVE: "Выход из города", CITY_STATE: "Срез города",
  CITY_TIME: "Активность в городах", CITY_PLOT_RELEASED: "Освобождение участка", CITY_LEVEL_CHANGED: "Изменение уровня города",
  PROJECT_REMOVED: "Удаление проекта", ACTIVITY_WINDOW: "Замер активности", PLAYER_ACTIONS: "Действия игроков",
  MILESTONE: "Достижения", MOD_USAGE: "Использование модов", REGION_TIME: "Активность в регионах",
  INTEREST_TIME: "Время по интересам", MARKET_STATE: "Срез рынка", ECONOMY_TOTALS: "Срез счетов",
  WEALTH_DISTRIBUTION: "Распределение средств",
  CLIENT_CONTEXT: "Связь с лаунчером", CLIENT_PERF: "Показатели клиента", CLIENT_QUALITY: "Качество игры",
  SERVER_PERF: "Показатели сервера", SERVER_LOAD: "Нагрузка мира и сети",
  SERVER_QUALITY: "Состояние сервера", CONTENT_USAGE: "Использование предметов",
  ONLINE: "В сети", OFFLINE: "Выключен", CLOSED: "Завершённые сессии", ACTIVITY: "Активность", MAP_QUALITY: "Качество карты",
  overworld: "Обычный мир", nether: "Нижний мир", end: "Край",
  FAILED: "Ошибка", OK: "Успешно", UNKNOWN: "Не определено", ECONOMY_ACTION: "Экономика",
  session: "Сессии", game: "Игра", launcher: "Лаунчер", boot: "Запуски сервера",
  UI_SURFACE: "Экраны", UI_ACTION: "Действия в интерфейсе", SESSION_REASON: "Причина завершения сессии",
  PROJECT_ACTION: "Проекты", RAILWAY_ACTION: "Железная дорога", LAUNCH_STAGE: "Этап запуска",
  "minecraft:overworld": "Обычный мир", "minecraft:the_nether": "Нижний мир", "minecraft:the_end": "Край"
}));
const label = key => codes.get(key) ?? (typeof key === "string" && key ? key : "—");

function el(tag, cls, text) {
  const node = document.createElement(tag);
  if (cls) node.className = cls;
  if (text != null) node.textContent = text;
  return node;
}
function svg(tag, attrs) {
  const node = document.createElementNS("http://www.w3.org/2000/svg", tag);
  for (const [key, value] of Object.entries(attrs)) node.setAttribute(key, value);
  return node;
}
function icon(path) {
  const node = svg("svg", { viewBox: "0 0 24 24", width: 18, height: 18, fill: "none", stroke: "currentColor",
    "stroke-width": 1.7, "stroke-linecap": "round", "stroke-linejoin": "round", "aria-hidden": true });
  node.append(svg("path", { d: path }));
  return node;
}
function button(title, click) {
  const node = el("button", "", title);
  node.type = "button";
  node.addEventListener("click", click);
  return node;
}
function choice(title, entries, change) {
  const node = el("select");
  node.setAttribute("aria-label", title);
  for (const [key, title] of entries) node.append(new Option(title, key));
  node.addEventListener("change", () => change(node.value));
  return node;
}
function card(title, size = "", parent = content) {
  const block = el("section", "card " + size);
  const head = el("div", "card-head");
  head.append(el("h2", "", title));
  block.append(head);
  parent.append(block);
  return block;
}
const note = (node, text) => node.append(el("p", "caption", text));
const empty = (node, text = "За выбранный период данных нет.") => node.append(el("p", "empty", text));
function metrics(items) {
  const group = el("div", "metrics");
  for (const [title, value, hint] of items) {
    const item = el("div", "metric");
    item.append(el("span", "", title), el("strong", "", value));
    if (hint) item.append(el("small", "", hint));
    group.append(item);
  }
  content.append(group);
}
function scrollInto(node, child) {
  const scroll = el("div", "scroller");
  scroll.append(child);
  node.append(scroll);
}
function table(title, data, columns, hint, parent = content) {
  const block = card(title, "", parent);
  if (!data.length) return empty(block);
  const grid = el("table");
  grid.setAttribute("aria-label", title);
  const head = grid.createTHead().insertRow();
  const body = grid.createTBody();
  let selected = "", ascending = true, search = "", limit = 40;
  const more = button("Показать ещё", () => { limit += 100; draw(); });
  more.className = "more";
  function display(row, [key, , render = number]) { return render(row[key]); }
  function draw() {
    const filtered = search ? data.filter(row => columns.some(c =>
      display(row, c).toLowerCase().includes(search))) : data.slice();
    if (selected) filtered.sort((a,b) => {
      const x = a[selected], y = b[selected];
      if (x == null || y == null) return Number(x == null) - Number(y == null);
      const cmp = valid(x) && valid(y) ? x - y : String(x).localeCompare(String(y), "ru", { numeric: true });
      return ascending ? cmp : -cmp;
    });
    body.replaceChildren();
    for (const row of filtered.slice(0, limit)) {
      const tr = body.insertRow();
      for (const c of columns) {
        const cell = tr.insertCell();
        if (c.action) cell.append(button(display(row,c), () => c.action(row)));
        else cell.textContent = display(row,c);
      }
    }
    if (!filtered.length) {
      const cell = body.insertRow().insertCell();
      cell.colSpan = columns.length;
      cell.textContent = "Совпадений нет.";
    }
    more.hidden = limit >= filtered.length;
    more.textContent = "Показать ещё · " + number(filtered.length - limit);
  }
  for (const [key, name] of columns) {
    const th = el("th");
    th.scope = "col";
    th.append(button(name, () => {
      ascending = selected === key ? !ascending : typeof data.find(row => row[key] != null)?.[key] !== "number";
      selected = key;
      for (const entry of head.cells) entry.removeAttribute("aria-sort");
      th.setAttribute("aria-sort", ascending ? "ascending" : "descending");
      draw();
    }));
    head.append(th);
  }
  if (data.length > 8) {
    const filter = el("input");
    filter.type = "search";
    filter.autocomplete = "off";
    filter.placeholder = "Поиск по таблице";
    filter.setAttribute("aria-label", "Поиск · " + title);
    filter.addEventListener("input", () => {
      search = filter.value.trim().toLowerCase();
      limit = 40;
      draw();
    });
    block.firstChild.append(filter);
  }
  scrollInto(block, grid);
  block.append(more);
  draw();
  if (hint) note(block, hint);
}

function ranking(title, data, category, key, render = number, size = "", ordered = false) {
  const block = card(title, size);
  if (!data.length) return empty(block);
  const rows = ordered ? data : data.slice().sort((a,b) => (b[key] ?? -1) - (a[key] ?? -1)).slice(0, 10);
  const peak = Math.max(1, ...rows.map(r => valid(r[key]) ? r[key] : 0));
  for (const row of rows) {
    const caption = el("div", "bar-label");
    caption.append(el("span", "", label(row[category])), el("strong", "", render(row[key])));
    const track = el("div", "track" + (ordered ? "" : " mint"));
    const bar = el("span");
    bar.style.width = (valid(row[key]) ? Math.max(0, row[key]) / peak * 100 : 0) + "%";
    track.append(bar);
    block.append(caption, track);
  }
  if (!ordered && data.length > rows.length) note(block, "Показаны первые 10 позиций.");
}

function trend(title, data, fields, size = "", time = "day", groupBy = null) {
  const block = card(title, size);
  const hourly = time === "hour";
  const dateValue = row => Date.parse(String(row[time]).replace(" ", "T") + (hourly ? ":00Z" : "T00:00:00Z"));
  const series = data.filter(row => valid(dateValue(row))).sort((a,b) => dateValue(a) - dateValue(b));
  if (!series.length) return empty(block);
  const figure = el("figure");
  const available = fields.filter(([key]) => series.some(r => valid(r[key])));
  if (!available.length) return empty(block);
  const measure = choice("Показатель · " + title, available, draw);
  let group;
  if (groupBy) {
    const items = [...new Set(series.map(r => r[groupBy]))].sort();
    group = choice("Предмет · " + title, items.map(item => [item,label(item)]), () => draw(measure.value));
    block.firstChild.append(group);
  }
  if (available.length > 1) block.firstChild.append(measure);
  block.append(figure);
  function draw(field) {
    figure.replaceChildren();
    const rows = group ? series.filter(r => r[groupBy] === group.value) : series;
    const [, name, render = number] = fields.find(f => f[0] === field);
    const values = rows.map(r => r[field]);
    if (!values.some(valid)) return empty(figure);
    const max = values.reduce((n,x) => valid(x) ? Math.max(n,x) : n, 0);
    const min = values.reduce((n,x) => valid(x) ? Math.min(n,x) : n, 0);
    const timeLabel = index => hourly ? rows[index].hour : date(rows[index].day);
    const start = dateValue(rows[0]), span = dateValue(rows.at(-1)) - start;
    const x = i => span ? (dateValue(rows[i]) - start) / span * 800 : 400;
    const y = v => 188 - 172 * (v - min) / (max - min || 1);
    const caption = el("figcaption", "chart-label");
    const tick = el("span"), value = el("strong");
    caption.append(tick, value);
    const plot = el("div", "plot");
    const graph = svg("svg", { viewBox: "0 0 800 200", preserveAspectRatio: "none", "aria-hidden": true });
    const gridY = [16,59,102,145,188];
    for (const y of gridY) graph.append(svg("line", { x1: 0, x2: 800, y1: y, y2: y, stroke: "#323737", "stroke-dasharray": "4 5" }));
    const point = svg("circle", { r: 5, fill: "#91cfb0", stroke: "#14191a", "stroke-width": 2 });
    const line = svg("line", { y1: 0, y2: 200, stroke: "#91cfb0", opacity: .7 });
    // Preserve missing dates as gaps. An isolated observation is still visible.
    let path = "", first = 0;
    function finish(last) {
      if (!path) return;
      if (last === first) graph.append(svg("circle", { cx: x(first), cy: y(values[first]), r: 4, fill: "#91cfb0" }));
      else graph.append(
        svg("path", { d: path + "L" + x(last) + "," + y(0) + "L" + x(first) + "," + y(0) + "Z", fill: "#91cfb01c" }),
        svg("path", { d: path, stroke: "#91cfb0", fill: "none", "stroke-width": 2.4, "vector-effect": "non-scaling-stroke" }));
      path = "";
    }
    values.forEach((v,i) => {
      if (!valid(v) || (i && dateValue(rows[i]) - dateValue(rows[i-1]) > (hourly ? 3600000 : 86400000))) finish(i-1);
      if (!valid(v)) return;
      if (!path) first = i;
      path += (path ? "L" : "M") + x(i) + "," + y(v);
    });
    finish(rows.length - 1);
    graph.append(line, point);
    const cursor = el("input", "cursor");
    cursor.type = "range"; cursor.min = "0"; cursor.max = String(rows.length - 1); cursor.step = "1";
    cursor.setAttribute("aria-label", title + " · " + name);
    function show(i) {
      tick.textContent = timeLabel(i);
      value.textContent = name + " · " + render(values[i]);
      cursor.value = i;
      cursor.setAttribute("aria-valuetext", tick.textContent + ", " + value.textContent);
      line.setAttribute("x1", x(i)); line.setAttribute("x2", x(i));
      point.setAttribute("cx", x(i)); point.setAttribute("cy", valid(values[i]) ? y(values[i]) : 0);
      point.setAttribute("visibility", valid(values[i]) ? "visible" : "hidden");
    }
    cursor.addEventListener("input", () => show(Number(cursor.value)));
    cursor.addEventListener("pointermove", e => {
      const rect = cursor.getBoundingClientRect();
      if (!rect.width || e.pointerType === "touch") return;
      const pos = (e.clientX - rect.left) / rect.width * 800;
      let lo = 0, hi = rows.length - 1;
      while (lo < hi) {
        const mid = Math.floor((lo + hi) / 2);
        if (x(mid) < pos) lo = mid + 1; else hi = mid;
      }
      show(lo > 0 && pos - x(lo-1) < x(lo) - pos ? lo - 1 : lo);
    });
    show(values.findLastIndex(valid));
    plot.append(graph);
    for (const n of max === min ? [max] : [max, min]) {
      const scale = el("span", "scale", render(n));
      scale.style.top = y(n) / 2 + "%";
      plot.append(scale);
    }
    const labels = el("div", "labels");
    labels.append(el("span", "", timeLabel(0)));
    if (rows.length > 1) labels.append(el("span", "", timeLabel(rows.length - 1)));
    plot.append(cursor);
    figure.append(caption, plot, labels);
  }
  draw(measure.value);
}

function playtime(m) {
  const block = card("Игровое время", "side");
  const parts = [
    ["Активная игра", m.activeSeconds, "#91cfb0"], ["Пассивно", m.passiveSeconds, "#95bbdf"],
    ["AFK", m.afkSeconds, "#f3a85c"], ["Без оценки", m.unknownSeconds, "#747d7d"]
  ];
  const sum = parts.reduce((s,[,n]) => s + (valid(n) ? n : 0), 0);
  if (sum > 0) {
    const donut = el("div", "donut");
    const graph = svg("svg", { viewBox:"0 0 120 120", "aria-hidden":true });
    let offset = 0;
    for (const [,n,color] of parts) {
      if (!(n > 0)) continue;
      const length = n / sum * 100;
      graph.append(svg("circle", { cx:60, cy:60, r:51, fill:"none", stroke:color, "stroke-width":12,
        pathLength:100, "stroke-dasharray":length + " 100", "stroke-dashoffset":-offset }));
      offset += length;
    }
    const middle = el("span", "", "Активность");
    middle.prepend(el("strong", "", valid(m.activeSeconds) ? pct(Math.round(m.activeSeconds / sum * 100)) : "—"));
    donut.append(graph,middle);
    block.append(donut);
  } else empty(block, "Время по режимам пока не измерено.");
  for (const [title,n,color] of parts) {
    const row = el("div", "legend", title);
    row.style.setProperty("--tone", color);
    row.append(el("strong", "", duration(n)));
    block.append(row);
  }
  if (valid(m.coveredSeconds) && valid(m.onlineSeconds)) {
    note(block, "Измерено " + duration(m.coveredSeconds) + " из " + duration(m.onlineSeconds) + " онлайн. Доли рассчитаны по измеренному времени.");
  }
}

function heatCell(n, peak, text, hint) {
  const node = el("span", "cell", text);
  if (valid(n)) {
    const intensity = Math.min(1, Math.max(0, n / (peak || 1)));
    node.classList.add("hot");
    node.style.setProperty("--heat", .09 + .91 * intensity);
    node.style.setProperty("--heat-ink", intensity > .5 ? "#211709" : "#f7e9d8");
  }
  node.title = hint;
  return node;
}
function cohorts(rows) {
  const block = card("Возвращаемость по группам");
  if (!rows.length) return empty(block);
  const groups = [["all","Все игроки"],["city","С городом"],["friend","С друзьями"],["solo","Одиночки"],["error","С ошибкой"]];
  const days = [1,3,7,14,30];
  const grid = el("table", "matrix");
  const head = grid.createTHead().insertRow();
  head.append(el("th", "", "Группа"));
  for (const day of days) head.append(el("th", "", "D" + day));
  const body = grid.createTBody();
  for (const [code,title] of groups) {
    const tr = body.insertRow();
    tr.insertCell().textContent = title;
    for (const day of days) {
      const row = rows.find(r => r.cohort === code && r.day === day);
      const n = row?.eligible > 0 ? row.percent : null;
      const hint = valid(n) ? number(row.returned) + " из " + number(row.eligible) : "Недостаточно данных";
      const td = tr.insertCell();
      td.append(heatCell(n, 100, pct(n), hint));
      if (valid(n)) td.append(el("small", "", hint));
    }
  }
  scrollInto(block,grid);
  note(block, "Группы определены по первому дню игры и могут пересекаться. D7 — доля тех, кто начал сессию на седьмой день после первого входа. Учитываются только игроки, для которых этот день прошёл.");
}
function hours(rows) {
  const block = card("Активность по часам · UTC");
  if (!rows.length) return empty(block);
  const grid = el("div","heat"), info = el("p","heat-info","Выберите ячейку, чтобы посмотреть значение.");
  const days = ["Пн","Вт","Ср","Чт","Пт","Сб","Вс"];
  const fields = [["players","Игроки",number],["activeSeconds","Активное время",duration]];
  block.firstChild.append(choice("Значения по часам",fields,draw));
  scrollInto(block,grid);
  block.append(info);
  function draw(key) {
    const peak = rows.reduce((max,r) => Math.max(max, r[key] ?? 0),0);
    const render = fields.find(f => f[0] === key)[2];
    grid.replaceChildren(el("span"));
    for (let h=0;h<24;h++) grid.append(el("span","",String(h).padStart(2,"0")));
    for (const [i,day] of days.entries()) {
      grid.append(el("span","",day));
      for (let h=0;h<24;h++) {
        const n = rows.find(r => r.weekday === i+1 && r.hour === h)?.[key];
        const text = day + " · " + String(h).padStart(2,"0") + ":00 UTC · " + render(n);
        const cell = heatCell(n,peak, valid(n) && key === "players" && n < 1000 ? number(n) : "", text);
        cell.setAttribute("aria-label",text);
        if (valid(n)) {
          cell.tabIndex = 0;
          for (const event of ["pointerenter","click","focus"]) cell.addEventListener(event,() => { info.textContent = text; });
        }
        grid.append(cell);
      }
    }
    info.textContent = "Шкала от 0 до " + render(peak) + ". Выберите час для подробностей.";
  }
  draw("players");
}
function mapView(rows) {
  const block = card("Карта активности");
  const areas = rows.filter(r => valid(r.players) && r.players >= 3 && valid(r.x) && valid(r.z) && typeof r.dimension === "string");
  if (!areas.length) return empty(block,"Для карты нужны регионы с тремя и более уникальными игроками.");
  const dimensions = [...new Set(areas.map(r => r.dimension))];
  const layers = [
    ["players","Игроки",number,"#f3a85c"],["seconds","Активное время",duration,"#91cfb0"],
    ["placed","Постройки",number,"#95bbdf"],["deaths","Смерти",number,"#f39d91"]
  ];
  const panel = el("div"), list = el("div"), controls = el("div","map-controls");
  function filter(title, items, change) {
    const node = el("label","",title);
    const picker = choice(title,items,change);
    node.append(picker);
    controls.append(node);
    return picker;
  }
  const dimension = filter("Измерение", dimensions.map(d => [d,label(d)]), changeDimension);
  const layer = filter("Слой карты",layers,draw);
  const topic = filter("Преобладающая активность",[],draw);
  block.append(controls,panel);
  content.append(list);
  function changeDimension() {
    const topics = new Set(areas.filter(r => r.dimension === dimension.value && r.topic).map(r => r.topic));
    topic.replaceChildren(new Option("Все занятия",""));
    for (const key of topics) topic.append(new Option(label(key),key));
    topic.disabled = !topics.size;
    draw();
  }
  function draw() {
    const [key,name,render,color] = layers.find(([k]) => k === layer.value);
    const data = areas.filter(r => r.dimension === dimension.value && (!topic.value || topic.value === r.topic));
    list.replaceChildren();
    table("Регионы",data,[["x","X"],["z","Z"],["topic","Активность",label],...layers],null,list);
    panel.replaceChildren();
    if (!data.some(r => valid(r[key]))) return empty(panel,"Для этого слоя пока нет замеров.");
    const [x,z,maxX,maxZ,peak] = data.reduce((b,r) => [Math.min(b[0],r.x), Math.min(b[1],r.z),
      Math.max(b[2],r.x), Math.max(b[3],r.z), Math.max(b[4],r[key] ?? 0)], [Infinity,Infinity,-Infinity,-Infinity,0]);
    const graph = svg("svg", {class:"regions",viewBox:[x-1,z-1,maxX-x+3,maxZ-z+3].join(" "),
      "aria-label":name + " · " + label(dimension.value)});
    const info = el("p","heat-info","Выберите регион для подробностей.");
    const legend = el("div","map-key");
    const ramp = el("i");
    ramp.style.setProperty("--color",color);
    if (peak) legend.append(render(0), ramp, render(peak));
    else legend.textContent = "Зафиксировано событий · 0";
    for (const r of data) {
      if (!valid(r[key])) continue;
      const text = "X " + r.x + " · Z " + r.z + " · " + name + " " + render(r[key]) +
        (r.topic ? " · " + label(r.topic) : "");
      const region = svg("rect", { x:r.x, y:r.z, width:.96, height:.96, rx:.07,
        fill:color, opacity:.15 + .85 * r[key] / (peak || 1), tabindex:0, "aria-label":text });
      const title = svg("title",{});
      title.textContent = text;
      region.append(title);
      for (const evt of ["pointerenter","click","focus"]) region.addEventListener(evt,() => { info.textContent = text; });
      graph.append(region);
    }
    panel.append(graph,legend,info);
  }
  changeDimension();
  note(block,"Показаны регионы с тремя и более уникальными игроками. Чем ярче ячейка, тем выше значение. Ось X направлена вправо, Z — вниз.");
  note(block,"В каждом интервале наблюдения учитываются до трёх ведущих регионов. Слои «Постройки» и «Смерти» показывают часть событий установки блоков и гибели игроков. Фильтр отбирает регионы по основному занятию.");
}
function alerts(rows) {
  const block = card("Сигналы");
  if (!rows.length) return empty(block, "За период нет зарегистрированных сигналов.");
  for (const alert of rows) block.append(el("p","alert" + (alert.level === "warning" ? " warning" : ""),alert.message));
}

const players = ["players","Игроки"], active = ["activeSeconds","Активность",duration],
  day = ["day","Дата",date], sessions = ["sessions","Сессии"], afk = ["afkSeconds","AFK",duration],
  totalTime = ["onlineSeconds","Онлайн",duration], launched = ["attempts","Запуски"], fps = ["fps","FPS"],
  abnormal = ["abnormal","Аварийные выходы"], median = ["medianMs","Медиана",ms],
  trades = ["trades","Сделки"], turnover = ["turnover","Оборот"], item = ["item","Предмет",label],
  action = ["actions","Действия"], count = ["count","Количество"], step = ["step","Этап",label],
  heap = ["heap","Память, МиБ"], p95 = ["p95","P95",ms], p99 = ["p99","P99",ms];
function referralPanel(data) {
  const block = card("Создать ссылку");
  const pattern = /^[a-z0-9][a-z0-9_-]{0,47}$/;
  const storageKey = "recreated.analytics.sources";
  const tags = new Set();
  try {
    const saved = JSON.parse(localStorage.getItem(storageKey));
    if (Array.isArray(saved)) for (const tag of saved) {
      if (typeof tag === "string" && pattern.test(tag)) tags.add(tag);
    }
  } catch { /* The generator also works without storage. */ }
  const tag = el("input");
  tag.placeholder = "Например, telegram_june";
  tag.setAttribute("aria-label","Метка источника");
  tag.autocomplete = "off";
  const output = el("input");
  output.readOnly = true;
  output.setAttribute("aria-label","Реферальная ссылка");
  output.addEventListener("click", () => output.select());
  const status = el("p","caption");
  status.setAttribute("role","status");
  const url = value => "https://recreated.ru/?ref=" + value;
  const copy = button("Скопировать", async () => {
    const value = output.value;
    try {
      await navigator.clipboard.writeText(value);
      if (output.value === value) status.textContent = "Ссылка скопирована.";
    } catch {
      output.focus();
      output.select();
      status.textContent = "Скопируйте выделенную ссылку вручную.";
    }
  });
  const result = el("div","ref-line");
  result.append(output,copy);
  result.hidden = true;
  function show(value) {
    output.value = url(value);
    result.hidden = false;
    status.textContent = "Ссылка готова к публикации.";
  }
  const list = el("div","ref-list");
  function draw() {
    list.replaceChildren();
    const rows = new Map((data ?? []).map(row => [row.referral,row]));
    for (const referral of tags) if (!rows.has(referral)) {
      rows.set(referral,{referral,visits:0,started:0,confirmed:0});
    }
    if (!data) {
      const warning = card("Статистика пока недоступна","",list);
      note(warning,"Проверьте подключение источника реферальных данных и обновите отчёт после синхронизации.");
    }
    const link = ["referral","Ссылка",() => "Скопировать"];
    link.action = row => { show(row.referral); copy.click(); };
    const columns = [["referral","Источник",String],["visits","Переходы"],["started","Регистрации"],
      ["confirmed","Подтвердили"],["rate","Подтверждено",pct],link];
    table("Источники за период",Array.from(rows.values(), row => ({
      ...row, rate:row.started ? 100 * row.confirmed / row.started : null
    })),data ? columns : [columns[0],link],
    "Учитываем первый переход за 30 дней в браузере. Регистрации и их подтверждения считаем по дате начала регистрации. Процент — доля подтверждённых среди начатых.",list);
  }
  const create = button("Создать ссылку", () => {
    const value = tag.value.trim().toLowerCase();
    if (!pattern.test(value)) {
      result.hidden = true;
      status.textContent = "Введите от 1 до 48 знаков. Начните с латинской буквы или цифры. Допустимы также дефис и подчёркивание.";
      return;
    }
    show(value);
    tags.add(value);
    try { localStorage.setItem(storageKey,JSON.stringify([...tags])); }
    catch { status.textContent += " Браузер не сохранил метку."; }
    draw();
  });
  tag.addEventListener("keydown", event => { if (event.key === "Enter") create.click(); });
  tag.addEventListener("input", () => { result.hidden = true; status.textContent = ""; });
  const line = el("div","ref-line");
  line.append(tag,create);
  block.append(line,result,status);
  note(block,"Используйте отдельную метку для каждого размещения. Созданные метки хранятся в этом браузере. После синхронизации все увидят источники с активностью за выбранный период.");
  content.append(list);
  draw();
}

const pages = [
  ["overview","Обзор","M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z","Аудитория"],
  ["players","Игровое время","M12 3a9 9 0 1 0 .1 0 M12 7v5l4 2"],
  ["path","Путь новичка","M3 5h18l-7 8v6l-4 2v-8z"],
  ["referrals","Реферальные ссылки","M10 13a5 5 0 0 0 7 0l3-3a5 5 0 0 0-7-7l-2 2 M14 11a5 5 0 0 0-7 0l-3 3a5 5 0 0 0 7 7l2-2"],
  ["cities","Города","M3 21V8h7v13m0-16V3h10v18H2m12-13h2m-2 4h2m-2 4h2M6 12h1m-1 4h1","Мир"],
  ["economy","Экономика","M3 8h17l-5-5m6 13H4l5 5"],
  ["mods","Механики","M12 2l9 5v10l-9 5-9-5V7z M3 7l9 5 9-5m-9 5v10"],
  ["maps","Карты","M3 6l6-3 6 3 6-3v15l-6 3-6-3-6 3z M9 3v15m6-12v15"],
  ["performance","Производительность","M2 12h5l3-9 4 18 3-9h5","Качество"],
  ["versions","Версии и запуск","M3 8l9-5 9 5-9 5-9-5m0 5 9 5 9-5m-18 5 9 5 9-5"],
  ["survey","Опросы","M4 4h16v13H9l-5 4zm4 5h8m-8 4h5"],
  ["issues","Аномалии","M12 3l10 18H2zm0 6v5m0 3v.1"],
  ["history","История данных","M3 5h18v5H3zm2 5v11h14V10m-9 4h4"]
];

function render(report, section) {
  const m = report.metrics;
  const rows = key => Array.isArray(report.tables[key]) ? report.tables[key] : [];
  const daily = rows("daily");
  const warnings = Array.isArray(report.alerts) ? report.alerts : [];
  const [id,title] = pages.find(([id]) => id === section);
  byId("heading").textContent = title;
  for (const link of byId("sections").querySelectorAll("button")) {
    if (link.dataset.id === id) link.setAttribute("aria-current","page");
    else link.removeAttribute("aria-current");
  }
  content.replaceChildren();
  switch (section) {
    case "referrals":
      referralPanel(report.tables.referrals);
      break;
    case "overview":
      metrics([
        ["Сейчас в игре",number(report.online),"Последний замер"],
        ["DAU",number(m.dau),"Были в сети сегодня, включая AFK"],
        ["WAU",number(m.wau),"Были в сети за 7 дней"],
        ["MAU",number(m.mau),"Были в сети за 30 дней"],
        ["DAU / MAU",pct(valid(m.dau) && valid(m.mau) && m.mau > 0 ? 100 * m.dau / m.mau : null),
          "Доля месячной аудитории за сегодня"]
      ]);
      trend("Аудитория",daily,[players,sessions,totalTime,active,afk],"wide");
      playtime(m);
      metrics([["Уникальные игроки",number(m.players)],["Новые",number(m.newPlayers)],
        ["Сессии",number(m.sessions)],["Медиана сессии",duration(m.medianSessionSeconds)]]);
      ranking("Интересы игроков",rows("interests"),"category","seconds",duration);
      if (warnings.length) alerts(warnings);
      break;
    case "players": {
      metrics([["В игре",duration(m.onlineSeconds)],["Активность",duration(m.activeSeconds)],
        ["Пассивно",duration(m.passiveSeconds)],["AFK",duration(m.afkSeconds)]]);
      const fields = [active,totalTime,afk,["passiveSeconds","Пассивно",duration],
        ["unknownSeconds","Без оценки",duration],["coveredSeconds","Измерено",duration]];
      trend("Время по дням",daily,fields);
      table("Активность по дням",daily,[day,players,sessions,...fields],"AFK — длительное отсутствие действий. Пассивное время включает поездки и короткие перерывы. При отсутствии замеров статус неизвестен.");
      const lifecycle = [["sessionsPerPlayer","Сессий на игрока"],["medianGapSeconds","Медиана перерыва",duration],
        ["medianFirstSessionSeconds","Медиана первой сессии",duration]];
      trend("Ритм игры",rows("lifecycle"),lifecycle);
      table("Частота игры",rows("lifecycle"),[day,...lifecycle]);
      const frequency = rows("frequency").map(row => ({
        ...row, share: m.players > 0 && valid(row.players) ? row.players * 100 / m.players : null
      }));
      table("Дни в сети",frequency,[["activeDays","Число дней"],players,["share","Доля игроков",pct]],
        "Каждый игрок учтён один раз по числу разных дней в сети за период, включая AFK. Несколько сессий в один день считаются одним днём.");
      table("Интересы",rows("interests"),[["category","Категория",label],["seconds","Время",duration]]);
      break;
    }
    case "path":
      metrics([["Новые",number(m.newPlayers),"Впервые вошли за период"],["Вернулись",number(m.returning),"Уже играли до периода"],
        ["Снова активны",number(m.reactivated),"Вернулись после 14 дней перерыва"],["Ушли",number(m.churned),"В периоде прошли 14 дней без игры"]]);
      ranking("Путь к первой игре",rows("funnel"),"step","count",number,"",true);
      note(content.lastChild,"Воронка начинается с нажатий «Играть» за период. Вход и активность учитываются по сессиям, связанным с конкретной попыткой запуска.");
      cohorts(rows("retention"));
      table("Первые достижения",rows("milestones"),[step,players,["medianSeconds","От первого входа",duration],
        ["medianActiveSeconds","Активная игра",duration]],
        "Показаны медианы для новых игроков. Время от первого входа включает перерывы между сессиями. Активная игра учитывает только завершённые интервалы измерений до достижения с точностью до 5 минут.");
      ranking("Последние 30 минут до перерыва",rows("exitActivity"),"category","seconds",duration);
      table("Занятия перед перерывом",rows("exitActivity"),[["category","Категория",label],players,["seconds","Время",duration]],
        "Учитываются последние полчаса сессий, после которых игроки отсутствовали не меньше 14 дней. Данные не объясняют причину ухода.");
      break;
    case "cities":
      trend("Развитие городов",rows("wealth"),[["cityCount","Города"],["plots","Участки"]]);
      ranking("Города по времени активности",rows("cities"),"city","activeSeconds",duration);
      table("Города",rows("cities"),[["city","Город",label],["level","Уровень"],["residents","Жители"],
        ["plots","Участки"],players,active,["meanActiveSeconds","На игрока",duration],["projects","Проекты"]],
        "Название берётся из последнего снимка мира. Если его нет, показан код города. Активность учитывает посетителей. Проекты и участки указаны на момент последнего замера за период.");
      table("Пополнение городов",rows("cities"),[["city","Город",label],["joins","Вступили"],["leaves","Вышли"],
        ["net","Прирост"],["newPlayers","Вступившие новички"]],
        "Прирост равен разнице между вступлениями и выходами. Новички впервые зашли в игру в выбранный период и вступили в город. В каждом городе один новичок учитывается один раз.");
      table("Возвращаемость новичков по городам",rows("cities"),[["city","Город",label],["eligibleD7","В выборке D7"],
        ["returnedD7","Вернулись в D7"],["retentionD7","Доля вернувшихся",pct]],
        "В выборку входят новички, вступившие в город до седьмого дня после первого входа. Учитываются только полностью завершённые дни D7. Возвращением считается новая игровая сессия в этот день.");
      break;
    case "economy": {
      const flow = [turnover,trades,["buyers","Покупатели"],["sellers","Продавцы"],
        ["priceIndex","Индекс цен"],["basketSize","Позиций в корзине"]];
      const prices = [["medianPrice","Медианная цена"],["quantity","Количество"]];
      const stocks = [["wallets","Кошельки"],["treasuries","Казна городов"],["companies","Счета компаний"],
        ["change","Изменение общей суммы"],["activeOffers","Предложения"],["pendingOrders","Заказы в ожидании"]];
      const distribution = [["fundedWallets","Кошельки с остатком"],["median","Медиана"],["mean","Среднее"],
        ["top10Percent","Доля верхних 10%",pct]];
      trend("Торговля по дням",rows("economy"),flow);
      trend("Остатки и заявки",rows("wealth"),stocks);
      trend("Распределение средств",rows("wealth"),distribution);
      trend("Динамика цен",rows("prices"),prices,"","day","item");
      table("Товары",rows("goods"),[item,trades,["quantity","Количество"],turnover,["medianPrice","Медианная цена"]]);
      table("Сделки",rows("economy"),[day,...flow],"Стоимость корзины первого торгового дня принята за 100. При отсутствии цены хотя бы одного товара индекс за день не рассчитывается.");
      table("Цены по дням",rows("prices"),[day,item,...prices],"Показаны до 2 000 последних записей за период.");
      table("Срезы экономики",rows("wealth"),[day,...stocks,["walletCount","Кошельков"],["treasuryCount","Казначейств"],
        ["companyCount","Компаний"],["cityCount","Городов"],["plots","Участков"]],
        "Изменение показывает разницу между суммарными остатками кошельков, казны и счетов компаний в двух последовательных срезах. По нему нельзя определить объём эмиссии.");
      table("Средства игроков",rows("wealth"),[day,...distribution],
        "Учитываются только кошельки с положительным остатком, если их не меньше 20. Последний столбец показывает долю средств, которая принадлежит верхним 10% таких кошельков. Число кошельков в группе округляется вверх.");
      break;
    }
    case "mods":
      ranking("Моды по охвату",rows("mods"),"mod","players");
      table("Моды",rows("mods"),[["mod","Мод",label],players,action]);
      table("Механики",rows("actions"),[["action","Действие",label],count,players]);
      table("Предметы и блоки",rows("content"),[item,action,players]);
      table("Действия и результаты",rows("outcomes"),[["type","Событие",label],["code","Результат",label],count]);
      break;
    case "maps":
      hours(rows("hours"));
      mapView(rows("regions"));
      break;
    case "performance": {
      const hourly = rows("server");
      const server = [["tps","TPS"],["mspt","MSPT",ms],["p50","P50",ms],p95,p99,heap,["cpu","CPU",pct],["gc","Сборка мусора, мс/мин"],
        ["chunks","Чанки"],["entities","Сущности"]].filter(([key]) => hourly.some(r => valid(r[key])));
      const load = [
        ["trains","Поезда"],["trackNetworks","ЖД-сети"],["newChunks","Новые чанки/мин"],
        ["receivedPps","Входящие пакеты/с"],["sentPps","Исходящие пакеты/с"],
        ["blockEntityTickers","Обновляемые блок-сущности"],["kineticNetworks","Кинетические сети"],
        ["saveMs","Сохранение",ms],["worldMiB","Мир, МиБ"]
      ].filter(([key]) => hourly.some(r => valid(r[key])));
      const client = [fps,["low","Низкий FPS"],p95,p99,["ping","Пинг",ms],["stalls","Зависания"],
        ["stalls500","От 500 мс"],["stalls1000","От 1 с"],heap,["samples","Замеры FPS"]];
      trend("Сервер по часам",hourly,[...server,...load],"","hour");
      trend("Клиент по дням",rows("client"),client);
      if (server.length) table("Сервер",hourly,[["hour","Час UTC",label],...server],
        "Показаны последние 168 часовых сводок. В сводке приведены медианы минутных замеров. MSPT — среднее время тика в замере, P95 — время, в которое укладываются 95% тиков.");
      if (load.length) table("Нагрузка мира и сети",hourly,[["hour","Час UTC",label],...load],
        "Для каждого часа показаны медианы минутных замеров. Скорость приёма и отправки пакетов приведена в сглаженных значениях.");
      table("Клиент",rows("client"),[day,...client],"Клиентские измерения доступны для игроков с включённой диагностикой.");
      table("Загрузка карты",rows("mapQuality"),[day,["tiles","Ответы"],["disk","Из кэша"],["wait","Пик ожидания",ms]]);
      break;
    }
    case "versions": {
      const worldTime = ["medianMs","До входа в мир, медиана",ms];
      const comparison = [launched,["joins","Входы"],["failures","Ошибки"],abnormal,worldTime,fps];
      metrics([["Попытки запуска",number(m.attempts)],["Входы",number(m.joins)],
        ["Ошибки запуска",number(m.failures)],["Аварийные выходы",number(m.abnormal)]]);
      const versions = rows("releases");
      const isGame = row => row.version?.startsWith("Сборка ");
      table("Версии лаунчера",versions.filter(row => !isGame(row)),[["version","Версия",label],...comparison],
        "При сравнении учитывайте число запусков, состав игроков и различия в оборудовании.");
      table("Игровые сборки",versions.filter(isGame),[["version","Версия",label],...comparison],
        "Один запуск может учитываться в обеих таблицах. Сборка указана, если лаунчер сообщил её версию.");
      ranking("Время этапов запуска",rows("stages"),"stage","medianMs",ms,"",true);
      table("Этапы",rows("stages"),[["stage","Этап",label],["samples","Замеры"],median,["p95Ms","P95",ms]],
        "Время отсчитывается от нажатия «Играть». Открытие лаунчера измеряется отдельно до появления его окна.");
      // Same bit order as disabled_mask in the native launcher.
      const mods = ["Iris", "Distant Horizons", "Particle Rain", "3D Skin Layers", "Sound Physics", "WorldEdit", "Replay"];
      const families = ["—","GeForce RTX","GeForce GTX","Radeon RX","Intel Arc","Intel Iris","Intel UHD"];
      const configs = rows("config").map(row => {
        let display = number(row.value);
        if (row.setting === "DISABLED_MODS" && valid(row.value)) {
          display = mods.filter((_,i) => row.value & (1 << i)).join(", ") || "Все включены";
        }
        if (row.setting === "GPU_FAMILY") display = families[row.value] ?? "—";
        if (row.setting === "VRAM_GB" && valid(row.value)) display = "До " + number(row.value) + " ГБ";
        if (row.setting === "WINDOWS_MAJOR" && valid(row.value)) display = "Windows " + number(row.value);
        if (/^(CPU|GPU)_(AMD|INTEL|NVIDIA|OTHER)$/.test(row.setting) && row.value === 1) display = "Есть";
        return {...row, display};
      });
      table("Параметры запуска",configs,[["setting","Параметр",label],["display","Значение",label],...comparison],
        "Для переключателей 1 означает «включено», 0 — «выключено». Для видеопамяти указана верхняя граница диапазона, для процессора — только производитель. Совпадение с ошибкой не доказывает её причину.");
      break;
    }
    case "survey": {
      const answers = rows("surveys");
      if (!answers.length) empty(card("Ответы игроков"));
      for (const q of new Set(answers.map(row => row.question))) {
        ranking(label(q),answers.filter(r => r.question === q),"answer","count",number,"",true);
      }
      note(content.lastChild, "Показано число ответов участников опросов. Оно не отражает мнение всех игроков.");
      break;
    }
    case "issues":
      alerts(warnings);
      table("Ошибки и отклонения",rows("problems"),[["type","Событие",label],["code","Причина",label],count]);
      break;
    case "history": {
      const sync = report.sync;
      metrics([["Записей при последней синхронизации",number(sync?.rows)],["Успешная синхронизация",timestamp(sync?.lastSuccess),"UTC"],
        ["Отчёт собран",timestamp(report.generatedAt),"UTC"]]);
      table("История измерений",rows("history"),[["source","Источник",label],["type","Тип",label],count,
        ["first","Начало",date],["last","Последний день",date]]);
      const help = card("Как читать отчёт");
      for (const text of [
        "Даты и часы указаны по UTC. Выберите период или всю историю. Наведите указатель на график или используйте стрелки на клавиатуре. Заголовки таблиц меняют сортировку.",
        "Если интервал измерения пересекает границу часа или дня, время распределяется пропорционально длительности частей этого интервала.",
        "Срезы городов и экономики показывают состояние мира в момент замера. Пустое поле или прочерк означает отсутствие данных, ноль — измеренное значение. Разрывы на графиках показывают пропуски.",
        "Карта показывает только регионы с тремя и более уникальными игроками. В отчёте нет точных маршрутов отдельных игроков.",
        "Кнопка скачивания сохраняет агрегированные данные всех разделов за выбранный период в формате JSON."
      ]) note(help,text);
      break;
    }
  }
}

let report = null, key = "", section = "overview", request = null;
const linked = location.pathname === "/analytics/";
const form = byId("login"), gate = byId("gate"), dashboard = byId("dashboard"), notice = byId("notice");
const reload = byId("reload"), download = byId("download"), authStatus = byId("auth-status");
const controls = [form.querySelector("button"), byId("key"), reload, download];
const copyStatus = el("p", "copy-status");
let copyTimer;
function loading(active) {
  for (const control of controls) control.disabled = active;
  byId("cancel").hidden = !active || !!report;
  form.setAttribute("aria-busy", String(active));
  content.setAttribute("aria-busy", String(active));
}
function logout(message = "") {
  request?.abort();
  request = null;
  clearTimeout(copyTimer);
  copyStatus.textContent = "";
  key = "";
  report = null;
  section = "overview";
  form.reset();
  loading(false);
  dashboard.hidden = true;
  gate.hidden = false;
  content.replaceChildren();
  for (const id of ["stamp","range","heading","notice"]) byId(id).textContent = "";
  authStatus.textContent = message || (linked ? "Сеанс завершён. Откройте личную ссылку заново." : "");
  if (!linked) byId("key").focus();
}
function updateHeader() {
  const {generatedAt, from, days, sync} = report;
  byId("range").textContent = (days === 0 ? "Вся история" : date(from)) + " — " + date(generatedAt) + " · UTC";
  const stamp = byId("stamp");
  const states = {ok:"Данные обновлены",syncing:"Идёт синхронизация",error:"Ошибка синхронизации"};
  stamp.dataset.state = sync?.status ?? "";
  stamp.textContent = (states[sync?.status] || "Нет синхронизации") +
    (sync?.lastSuccess ? " · " + timestamp(sync.lastSuccess) + " UTC" : "");
  for (const btn of byId("period").children) btn.setAttribute("aria-pressed", String(Number(btn.dataset.days) === days));
}

async function load(days) {
  const initial = !report;
  request?.abort();
  const controller = new AbortController();
  request = controller;
  // The server allows up to four minutes to aggregate a long history.
  const timer = setTimeout(() => controller.abort(), 250000);
  loading(true);
  notice.hidden = initial;
  notice.className = "";
  notice.textContent = "Обновляем отчёт…";
  authStatus.textContent = initial ? "Проверяем доступ и собираем отчёт…" : "";
  try {
    const endpoint = linked ? "/analytics/api/shared-overview" : "/api/overview";
    const response = await fetch(endpoint + "?days=" + days, {
      method:"GET", cache:"no-store", credentials:"omit", redirect:"error", signal:controller.signal,
      headers: { Authorization:"Bearer " + key, Accept:"application/json" }
    });
    if (request !== controller) return;
    if (response.status === 401 || response.status === 403) return logout(linked ?
      "Ссылка недействительна. Откройте последнюю личную ссылку." : "Доступ отклонён. Проверьте ключ.");
    if (!response.ok) throw new Error();
    const next = await response.json();
    if (request !== controller) return;
    if (!next?.metrics || !next.tables || next.days !== days || !next.generatedAt) throw new Error();
    render(next, section);
    report = next;
    updateHeader();
    gate.hidden = true;
    dashboard.hidden = false;
    notice.hidden = true;
    if (initial) byId("heading").focus();
  } catch {
    if (request !== controller) return;
    if (initial) return logout("Не удалось получить отчёт. Проверьте соединение и повторите вход.");
    render(report, section);
    notice.hidden = false;
    notice.className = "error";
    notice.textContent = "Не удалось обновить отчёт. Показаны предыдущие данные. Повторите попытку.";
  } finally {
    clearTimeout(timer);
    if (request === controller) {
      request = null;
      loading(false);
    }
  }
}

form.addEventListener("submit", event => {
  event.preventDefault();
  if (linked) return;
  key = byId("key").value.trim();
  form.reset();
  if (!key) { authStatus.textContent = "Введите ключ доступа."; return; }
  void load(30);
});
byId("leave").prepend(icon("M10 3H4v18h6M10 12h11m-5-5 5 5-5 5"));
byId("leave").addEventListener("click", () => logout());
byId("cancel").addEventListener("click", () => logout());
window.addEventListener("pagehide", () => logout());
reload.append(icon("M20 5v6h-6M4 19v-6h6M20 11a8 8 0 0 0-15-3m-1 5a8 8 0 0 0 15 3"));
reload.addEventListener("click", () => load(report.days));
download.append(icon("M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5"));
download.addEventListener("click", () => {
  if (!report) return;
  const url = URL.createObjectURL(new Blob([JSON.stringify(report)], { type:"application/json" }));
  const link = el("a");
  link.download = "recreated-" + report.generatedAt.slice(0,10) + "-" + (report.days || "all") + ".json";
  link.href = url;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
});
for (const [days,title] of [[1,"День"],[7,"7 дн."],[30,"30 дн."],[90,"90 дн."],[365,"Год"],[0,"Всё"]]) {
  const btn = button(title, () => load(days));
  btn.dataset.days = days;
  byId("period").append(btn);
}
for (const [id,title,path,group] of pages) {
  if (group) byId("sections").append(el("h2","",group));
  const link = button(title, () => {
    if (!report) return;
    section = id;
    render(report,section);
    document.documentElement.scrollTop = 0;
    link.scrollIntoView?.({ block:"nearest", inline:"nearest" });
    byId("heading").focus({preventScroll:true});
  });
  link.dataset.id = id;
  link.prepend(icon(path));
  byId("sections").append(link);
}

if (linked) {
  byId("access-mode").textContent = "Просмотр по ссылке";
  const share = button("Скопировать ссылку", async () => {
    if (!report || dashboard.hidden || !/^[a-f0-9]{64}$/.test(key)) return;
    const current = key;
    let message;
    try {
      await navigator.clipboard.writeText(location.origin + "/analytics/#view=" + current);
      message = "Ссылка скопирована. Всем, у кого она есть, доступны все разделы отчёта.";
    } catch {
      message = "Браузер не разрешил копирование. Перешлите исходную ссылку из сообщения.";
    }
    if (key !== current || !report) return;
    clearTimeout(copyTimer);
    copyStatus.textContent = message;
    copyTimer = setTimeout(() => { copyStatus.textContent = ""; }, 5000);
  });
  share.id = "copy-link";
  share.title = "Открывает все разделы отчёта по ссылке";
  share.prepend(icon("M10 13a5 5 0 0 0 7.5.5l3-3a5 5 0 0 0-7-7L12 5M14 11a5 5 0 0 0-7.5-.5l-3 3a5 5 0 0 0 7 7L12 19"));
  const tools = el("div", "report-tools");
  reload.before(tools);
  tools.append(reload, download, share);
  copyStatus.setAttribute("role", "status");
  dashboard.append(copyStatus);
  function openLink() {
    const match = /^#view=([a-f0-9]{64})$/.exec(location.hash);
    history.replaceState(null, "", location.pathname);
    logout("Откройте полную ссылку из сообщения. Попросите коллегу нажать «Скопировать ссылку» в открытом отчёте.");
    if (!match) return;
    key = match[1];
    void load(30);
  }
  window.addEventListener("hashchange", () => {
    if (location.hash && location.hash !== "#heading") openLink();
  });
  openLink();
} else {
  byId("access-mode").textContent = "Панель администратора";
  byId("admin-fields").hidden = false;
}
