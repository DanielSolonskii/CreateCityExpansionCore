(() => {
  const root = document.getElementById('freight');
  const trackLayer = root.querySelector('.rails');
  const { width, height } = trackLayer.viewBox.baseVal;
  // Narrow maps have extra vertical space for station names. Keep the tracks,
  // car positions and headings in the same projection.
  trackLayer.setAttribute('preserveAspectRatio', 'none');
  const pause = root.querySelector('.pause');
  const phase = root.querySelector('.phase');
  const dispatch = root.querySelector('.dispatch');
  const action = dispatch.querySelector('.dispatch-action');
  const next = dispatch.querySelector('.dispatch-next');
  const notice = dispatch.querySelector('#dispatch-status');
  const steps = dispatch.querySelectorAll('.dispatch-route li');
  const stations = new Map(Array.from(root.querySelectorAll('[data-station]'),
    button => [button.dataset.station, button]));
  const routes = [
    { id: 'ore', stops: ['mine', 'mill'], offset: 3, speed: 28,
      detail: 'Поезд забирает железную руду в карьере и доставляет её к плавильным печам завода.' },
    { id: 'steel', stops: ['mill', 'town'], offset: 6, speed: 32, wait: 4,
      detail: 'Стальные балки едут на стройку вокзала. Поставка засчитывается, когда груз принимают в Моржеграде.' },
    { id: 'wood', stops: ['forest', 'town'], offset: 22, speed: 33, clearance: 82,
      detail: 'Лесопилка отправляет доски для новых домов. После разгрузки состав возвращается за следующей партией.' },
    { id: 'local', stops: ['north', 'river', 'town'], offset: 3, speed: 43, passenger: true, clearance: 92,
      detail: 'Садись на Северной или Речной. Электричка останавливается на каждой станции по пути в Моржеград.' },
    { id: 'coast', stops: ['south', 'port', 'town'], offset: 10, speed: 63, passenger: true, clearance: 102,
      detail: 'Прибрежный экспресс идёт из Лесного в Моржеград с одной остановкой в Порту.' },
    { id: 'yard', stops: ['yard', 'mill'], offset: 19, speed: 24, wait: 6,
      detail: 'Пустые вагоны ждут на боковых путях. Маневровый локомотив подаёт их к заводу, освобождая основную линию.' },
    { id: 'depot', stops: ['depot', 'town'], offset: 5, speed: 21, wait: 8, clearance: 95,
      detail: 'Между рейсами электрички уходят в депо. К следующей посадке резервный состав выходит на линию.' }
  ];
  const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
  const deliveries = ['ore', 'steel'].map(id => routes.find(route => route.id === id));
  const travelSeconds = 3;
  const nextStops = [
    { action: action.textContent, text: notice.textContent, moving: 'Поезд везёт руду к печам завода.' },
    { action: 'Отправить сталь →', text: 'Руда на заводе. Стальные балки готовы к отправке.', moving: 'Состав со сталью идёт в Моржеград.' },
    { action: 'Ещё раз ↺', text: 'Балки на стройке! Помоги Сане собрать крышу вокзала.' }
  ];
  let step = 0;
  let departedAt = null;
  let playing = !reducedMotion.matches;
  let visible = false;
  let elapsed = 0;
  let lastFrame;
  let frame;
  let selected;

  function select(id) {
    selected = routes.find(route => route.id === id);
    const names = selected.stops.map(key => stations.get(key).textContent);
    root.style.setProperty('--selection', getComputedStyle(selected.track).getPropertyValue('--line'));
    root.querySelector('.summary h3').textContent = names.join(' → ');
    root.querySelector('.summary p').textContent = selected.detail;
    for (const [key, station] of stations) {
      station.classList.toggle('served', selected.stops.includes(key));
    }
    for (const route of routes) {
      const active = route === selected;
      route.track.classList.toggle('active', active);
      route.train.classList.toggle('active', active);
      route.tab.setAttribute('aria-pressed', String(active));
    }
    draw();
  }

  function place(element, x, y) {
    element.style.left = x * 100 / width + '%';
    element.style.top = y * 100 / height + '%';
  }

  for (const station of stations.values()) {
    place(station, Number(station.dataset.x), Number(station.dataset.y));
  }

  // Cache only the rail segments the cars actually visit. Interpolation keeps
  // movements smooth without sampling the entire map during page load.
  function sample(path) {
    const points = [];
    const stride = 4;
    return distance => {
      const position = distance / stride;
      const i = Math.floor(position);
      const a = points[i] ??= path.getPointAtLength(i * stride);
      const b = points[i + 1] ??= path.getPointAtLength((i + 1) * stride);
      const x = a.x + (b.x - a.x) * (position - i);
      const y = a.y + (b.y - a.y) * (position - i);
      return { x, y, angle: Math.atan2(b.y - a.y, b.x - a.x) };
    };
  }

  function buildSchedule(route, path) {
    let duration = 0;
    const legs = [];
    const main = sample(path);
    const mainLength = path.getTotalLength();
    for (const direction of [1, -1]) {
      let position = main;
      let length = mainLength;
      if (direction === -1 && route.track.dataset.return) {
        const branch = path.cloneNode();
        branch.setAttribute('d', route.track.dataset.return);
        position = sample(branch);
        length = branch.getTotalLength();
      }
      const stops = [50];
      if (route.passenger) {
        // After the intermediate stop both tracks share the same geometry.
        const [start, via] = route.stops.map(key => stations.get(key).dataset);
        stops.push(via.x - start.x + length - mainLength);
      }
      stops.push(length - (route.clearance || 50));
      if (direction === -1) stops.reverse();
      for (let i = 1; i < stops.length; i++) {
        const from = stops[i - 1];
        const to = stops[i];
        const travel = Math.abs(to - from) / route.speed;
        const last = i === stops.length - 1;
        const wait = !last ? 3.2 : route.wait || 2.6;
        const stopIndex = direction === 1 ? i : stops.length - 1 - i;
        const station = stations.get(route.stops[stopIndex]).textContent;
        legs.push({ from, to, direction, station, position, start: duration, travel, end: duration + travel + wait });
        duration += travel + wait;
      }
    }
    return { legs, duration };
  }

  function makeCar(parent, className) {
    const car = document.createElement('span');
    car.className = 'car ' + className;
    car.setAttribute('aria-hidden', 'true');
    parent.append(car);
    return car;
  }

  for (const route of routes) {
    const selector = '[data-line="' + route.id + '"]';
    route.tab = root.querySelector('.cargo ' + selector);
    route.track = trackLayer.querySelector(selector);
    const path = route.track.querySelector('path');
    route.schedule = buildSchedule(route, path);
    for (const rail of [...route.track.querySelectorAll('path')]) {
      for (const cls of ['line', 'hit']) {
        const copy = rail.cloneNode();
        copy.classList.add(cls);
        route.track.append(copy);
      }
    }
    route.train = document.createElement('div');
    route.train.className = 'train';
    route.train.dataset.line = route.id;
    const coaches = route.passenger || route.id === 'depot';
    route.cars = Array.from({length: route.passenger ? 4 : 3}, () =>
      makeCar(route.train, coaches ? 'coach' : 'wagon'));
    // Stable rakes occupy the sidings while a separate train shunts on the lead.
    if (route.id === 'yard' || route.id === 'depot') {
      for (const rail of route.track.querySelectorAll('path.siding:not(.line):not(.hit)')) {
        const count = route.id === 'yard' ? 4 : 2;
        for (let i = 0; i < count; i++) {
          const p = rail.getPointAtLength(13 + i * 21);
          const car = makeCar(route.train, coaches ? 'parked coach' : 'parked wagon');
          place(car, p.x, p.y);
        }
      }
    }
    route.hit = document.createElement('button');
    route.hit.type = 'button';
    route.hit.setAttribute('aria-label', 'Состав · ' + route.tab.textContent);
    route.train.append(route.hit);
    root.querySelector('.trains').append(route.train);
  }
  root.addEventListener('click', event => {
    const item = event.target.closest('[data-line]');
    if (item) select(item.dataset.line);
  });

  function updateDispatch() {
    const moving = departedAt !== null;
    const stop = nextStops[step];
    const complete = step === deliveries.length;
    dispatch.classList.toggle('complete', complete);
    next.hidden = !complete;
    dispatch.querySelector('.dispatch-label').textContent = complete ? 'Груз принят ✓' : 'Грузовая накладная';
    notice.textContent = moving ? stop.moving : stop.text;
    action.textContent = moving ? 'Доставить сразу' : stop.action;
    steps.forEach((item, index) => {
      if (index === step) item.setAttribute('aria-current', 'step');
      else item.removeAttribute('aria-current');
      item.classList.toggle('delivered', complete || index < step);
      item.style.removeProperty('--progress');
    });
    for (const route of deliveries) {
      route.train.classList.toggle('sending', moving && route === deliveries[step]);
    }
  }

  function arrive() {
    // Resume the normal schedule at the start of unloading, without teleporting.
    const route = deliveries[step];
    route.offset = route.schedule.legs[0].travel - elapsed;
    departedAt = null;
    step++;
    updateDispatch();
    if (step === deliveries.length) {
      if (document.activeElement === action) next.focus({ preventScroll: true });
      root.dispatchEvent(new Event('demo-complete'));
    }
  }

  action.addEventListener('click', () => {
    if (step === deliveries.length) {
      step = 0;
      updateDispatch();
      select('ore');
    } else if (departedAt !== null) {
      arrive();
      draw();
    } else {
      departedAt = elapsed;
      const route = deliveries[step];
      if (playing && !reducedMotion.matches) updateDispatch();
      else arrive();
      select(route.id);
    }
  });

  function statusFor(route, leg, stopped) {
    const outbound = leg.direction === 1;
    if (route.passenger) return (stopped ? 'Посадка · ' : 'Далее · ') + leg.station;
    if (route.id === 'yard') {
      if (stopped) return outbound ? 'Сцепка' : 'Отстой';
      return outbound ? 'Подача вагонов' : 'В парк';
    }
    if (route.id === 'depot') {
      if (stopped) return outbound ? 'У платформы' : 'Отстой';
      return outbound ? 'На линию' : 'В депо';
    }
    if (stopped) return outbound ? 'Разгрузка' : 'Погрузка';
    return outbound ? 'В пути' : 'Едет за грузом';
  }

  function draw() {
    const fraction = departedAt === null ? 0 : (elapsed - departedAt) / travelSeconds;
    if (fraction >= 1) arrive();
    for (const route of routes) {
      // The two task trains wait at their origins until the player dispatches them.
      const waiting = deliveries.indexOf(route) >= step;
      const sending = route === deliveries[step] && departedAt !== null;
      const time = sending ? fraction * route.schedule.legs[0].travel :
        waiting ? 0 : (elapsed + route.offset) % route.schedule.duration;
      const leg = route.schedule.legs.find(item => time < item.end);
      const t = Math.min(1, (time - leg.start) / leg.travel);
      const progress = t * t * (3 - 2 * t);
      if (sending) steps[step].style.setProperty('--progress', progress);
      const distance = leg.from + (leg.to - leg.from) * progress;
      if (route === selected) {
        const status = waiting && !sending ? (route === deliveries[step] ? 'К отправке' : 'Ждём руду') :
          statusFor(route, leg, t === 1);
        if (phase.textContent !== status) phase.textContent = status;
      }
      if (route.lastLeg === leg && route.lastDistance === distance) continue;
      route.lastLeg = leg;
      route.lastDistance = distance;
      const middle = leg.position(distance);
      place(route.hit, middle.x, middle.y);
      const returning = leg.direction < 0;
      route.cars.forEach((car, index) => {
        const offset = (index - (route.cars.length - 1) / 2) * 23;
        const point = leg.position(distance + offset);
        car.classList.toggle('engine', index === (returning ? 0 : route.cars.length - 1));
        place(car, point.x, point.y);
        car.style.transform = 'translate(-50%, -50%) scaleY(var(--projection, 1)) rotate(' +
          (point.angle + (returning ? Math.PI : 0)) + 'rad)';
      });
    }
  }

  function animate(now) {
    frame = requestAnimationFrame(animate);
    if (now - lastFrame < 32) return;
    elapsed += Math.min(100, now - lastFrame) / 1000;
    lastFrame = now;
    draw();
  }

  function sync() {
    cancelAnimationFrame(frame);
    pause.textContent = playing ? 'Пауза' : 'Запустить';
    pause.setAttribute('aria-label', playing ? 'Приостановить движение поездов' : 'Запустить движение поездов');
    pause.classList.toggle('paused', !playing);
    if (visible && playing && !document.hidden) {
      lastFrame = performance.now();
      frame = requestAnimationFrame(animate);
    }
  }
  pause.addEventListener('click', () => {
    playing = !playing;
    sync();
  });
  reducedMotion.addEventListener('change', () => {
    playing = !reducedMotion.matches;
    if (!playing && departedAt !== null) {
      arrive();
      draw();
    }
    sync();
  });
  document.addEventListener('visibilitychange', sync);
  new IntersectionObserver(([entry]) => {
    visible = entry.isIntersecting;
    sync();
  }).observe(root.querySelector('.network'));
  dispatch.hidden = false;
  updateDispatch();
  select('ore');
  sync();
})();
