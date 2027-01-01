// Select an item without moving focus out of the hotbar.
const slots = Array.from(document.querySelectorAll('#world [role="tab"]'));

function selectItem(index) {
  slots.forEach((slot, i) => {
    const active = i === index;
    slot.tabIndex = active ? 0 : -1;
    slot.setAttribute('aria-selected', String(active));
    document.getElementById(slot.getAttribute('aria-controls')).hidden = !active;
  });
}

slots.forEach((slot, index) => {
  slot.addEventListener('click', () => selectItem(index));
  slot.addEventListener('keydown', event => {
    const next = {
      ArrowLeft: (index + slots.length - 1) % slots.length,
      ArrowRight: (index + 1) % slots.length,
      Home: 0,
      End: slots.length - 1
    }[event.key];
    if (next === undefined) return;
    event.preventDefault();
    selectItem(next);
    slots[next].focus();
  });
});

const root = document.getElementById('recreated-opening');
const canvas = root.querySelector('.panorama canvas');
let ctx;
try { ctx = canvas.getContext('2d'); } catch { /* The static panorama is still usable. */ }
const nightView = root.querySelector('.moonrise');
const light = root.querySelector('.light-switch');
const motion = root.querySelector('.motion-switch');
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');

// The canvas and both renders share a 16:10 projection. The face of the rotor
// is parallel to the camera plane and centred at (19.5, 30.5, 48) in valley.cjs.
const focal = canvas.width / 1.52;
const shaftX = canvas.width / 2 + 19.5 * focal / 48;
const shaftY = canvas.height / 2 + (1 / 48 - .045) * focal;

function rect(color, x, y, width, height) {
  ctx.fillStyle = color;
  ctx.fillRect(x, y, width, height);
}

function rotor(angle, night) {
  ctx.save();
  ctx.translate(shaftX, shaftY);
  ctx.rotate(angle);
  const timber = night ? '#432c31' : '#794024';
  const trim = night ? '#986a4c' : '#dfa058';
  const fabric = night ? ['#637291', '#8f9abe', '#aab7cb'] : ['#d9a360', '#ffdb91', '#fff2c9'];
  for (let i = 0; i < 4; i++) {
    // Spar, stepped sail, woven seams and reinforced tip.
    rect('#31191a', -10, -232, 19, 236);
    rect(timber, -8, -231, 12, 226);
    rect(trim, -7, -231, 3, 226);
    rect('#482529', 4, -225, 44, 132);
    rect('#482529', 4, -95, 25, 29);
    rect(fabric[0], 4, -222, 41, 125);
    rect(fabric[0], 4, -98, 22, 29);
    for (let panel = 0; panel < 6; panel++) {
      const y = -221 + panel * 25;
      rect(fabric[1], 5, y, panel === 5 ? 19 : 39, 22);
      rect(fabric[2], 7, y, panel === 5 ? 15 : 35, 18);
      rect(fabric[1], 14, y, 2, 18);
      if (panel !== 5) rect(fabric[0], 30, y, 1, 19);
    }
    rect(night ? '#853333' : '#bd4329', 5, -215, 39, 10);
    rect(timber, -12, -225, 65, 5);
    rect(timber, -12, -99, 65, 5);
    rect(trim, -10, -101, 62, 2);
    rect('#3c2323', -11, -61, 22, 8);
    rect(trim, -10, -60, 18, 4);
    ctx.rotate(Math.PI / 2);
  }
  rect('#291d24', -25, -25, 50, 50);
  rect(timber, -22, -22, 44, 44);
  rect(trim, -20, -20, 40, 4);
  rect(trim, -20, -16, 4, 32);
  rect('#452729', -14, -14, 28, 28);
  rect('#cb7733', -10, -10, 20, 20);
  rect('#ffe18a', -8, -8, 15, 13);
  ctx.restore();
}

function smoke(x, y, t, size, night) {
  for (let i = 0; i < 9; i++) {
    const age = (t * .12 + i / 9) % 1;
    const w = Math.round(size * (.4 + age));
    const left = x + Math.round((age * age * 1.7 + .12 * Math.sin(i + age * 9)) * size);
    const top = y - Math.round(age * size * 4.4);
    ctx.globalAlpha = (1 - age) * (night ? .21 : .55);
    rect(night ? '#bac1e4' : '#fff0ce', left - w / 2, top - w, w, w);
  }
  ctx.globalAlpha = 1;
}

function glow(x, y, radius, color) {
  const gradient = ctx.createRadialGradient(x, y, 0, x, y, radius);
  gradient.addColorStop(0, color);
  gradient.addColorStop(1, '#ffb03200');
  rect(gradient, x - radius, y - radius, radius * 2, radius * 2);
}

function paint(t) {
  if (!ctx) return;
  const night = root.classList.contains('night');
  ctx.clearRect(0, 0, canvas.width, canvas.height);
  smoke(1283, 323, t, 24, night);
  smoke(570, 508, t + 3, 24, night);
  smoke(889, 487, t, 13, night);
  ctx.globalCompositeOperation = 'lighter';
  for (const [x, y] of [[1110, 550], [1322, 550], [1155, 634], [1284, 634], [621, 613]]) {
    glow(x, y, 44 + Math.sin(t * 2 + x) * 5, night ? '#ff8d2740' : '#ff9c3025');
  }
  for (let i = 0; i < 28; i++) {
    const phase = i * 23.77;
    const y = 720 + (i * 83 % 250);
    const x = 761 + Math.cos(phase) * (y - 590) * .18;
    ctx.globalAlpha = .27 * (1 + Math.sin(t * 1.8 + phase));
    rect(night ? '#98b9ff' : '#ffe4a2', Math.round(x + Math.sin(t + phase) * 9), y, 8 + i % 12, 2);
  }
  ctx.globalAlpha = 1;
  ctx.globalCompositeOperation = 'source-over';
  rotor(t * .21 + .64, night);
  for (let i = 0; i < 48; i++) {
    const phase = i * 49.17;
    const x = Math.round((i * 317 % 1600) + 21 * Math.sin(t * .46 + phase));
    const y = Math.round(606 + (i * 127 % 346) + 34 * Math.cos(t * .57 + phase));
    const size = i % 4 + 2;
    ctx.globalAlpha = Math.max(0, Math.sin(t * .93 + phase)) * .94;
    glow(x, y, size * 4, '#ff9d1c9e');
    rect('#ffec8a', x - 1, y - 1, size, size);
  }
  ctx.globalAlpha = 1;
}

let elapsed = 0;
let visible = true;
let moving = !reducedMotion.matches;
let frame;
let previous;

function tick(now) {
  // Keep time frozen when paused or out of view. Cap painting at 30 fps.
  if (now - previous >= 1000 / 30 - 1) {
    elapsed += Math.min(now - previous, 100) / 1000;
    previous = now;
    paint(elapsed);
  }
  frame = requestAnimationFrame(tick);
}

function refreshMotion() {
  cancelAnimationFrame(frame);
  motion.setAttribute('aria-pressed', String(moving));
  motion.title = moving ? 'Остановить анимацию' : 'Включить анимацию';
  if (ctx && visible && moving && !document.hidden && !document.querySelector('dialog[open]')) {
    previous = performance.now();
    frame = requestAnimationFrame(tick);
  }
}

light.addEventListener('click', () => {
  if (!nightView.hasAttribute('src')) nightView.src = 'assets/moonrise.jpg';
  const night = root.classList.toggle('night');
  light.setAttribute('aria-pressed', String(night));
  light.title = night ? 'Вернуть закат' : 'Ночной вид';
  paint(elapsed);
});
nightView.addEventListener('error', () => {
  root.classList.remove('night');
  nightView.removeAttribute('src');
  light.setAttribute('aria-pressed', 'false');
  light.title = 'Не удалось загрузить ночной вид. Повторить';
  paint(elapsed);
});
motion.addEventListener('click', () => {
  moving = !moving;
  refreshMotion();
});
reducedMotion.addEventListener('change', () => {
  moving = !reducedMotion.matches;
  refreshMotion();
});
document.addEventListener('visibilitychange', refreshMotion);
// The registration and download dialogs cover the scene. Resume only if the
// player still wants motion and the panorama is in view.
const modalChanges = new MutationObserver(refreshMotion);
for (const dialog of document.querySelectorAll('dialog')) {
  modalChanges.observe(dialog, { attributes: true, attributeFilter: ['open'] });
}
if ('IntersectionObserver' in window) {
  new IntersectionObserver(([entry]) => {
    visible = entry.isIntersecting;
    refreshMotion();
  }).observe(canvas);
}
light.hidden = false;
motion.hidden = !ctx;
paint(elapsed);
refreshMotion();
