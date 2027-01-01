// The link contains the design only. It never uses account data or the page query.
const $ = selector => document.querySelector(selector);
const name = $('#place-name'), print = $('#studio-print'), message = $('#studio-notice');
const kinds = ['tower','gear','industry'], symbols = ['Башня','Шестерня','Завод'];
const landscapes = ['build','rail','industry','community'];
const captions = ['Закат над площадью','Поезд в горах','Огни завода','Ночная гавань'];
const colors = ['Красный','Оранжевый','Жёлтый','Салатовый','Зелёный','Мятный','Бирюзовый','Синий',
  'Индиго','Фиолетовый','Сиреневый','Розовый','Коричневый','Стальной','Хвойный','Охра'];
const patterns = new Map(), camera = new Map();
const address = $('#studio-url'), retry = $('#studio-retry'), loading = $('#studio-loading');
let design, templates;
const clean = text => Array.from(text.normalize('NFC').replace(/[\p{Cc}\p{Cf}]/gu,'').replace(/\s+/gu,' ').trim()).slice(0,28).join('');
function fromLink() {
  const values = new URLSearchParams(location.hash.slice(1));
  const read = (key,choices,fallback) => {
    const n = values.get(key);
    return /^\d{1,2}$/.test(n) && Number(n) < choices.length ? Number(n) : fallback;
  };
  return {kind:read('symbol',kinds,0),color:read('color',colors,7),scene:read('scene',landscapes,0)};
}
function readSketch() {
  design = fromLink();
  name.value = clean((new URLSearchParams(location.hash.slice(1)).get('name') || '').slice(0,120));
  paint();
}
function shareUrl() {
  const values = new URLSearchParams({symbol:design.kind,color:design.color,scene:design.scene});
  if (clean(name.value)) values.set('name',clean(name.value));
  const origin = location.hostname==='127.0.0.1' || location.hostname==='localhost' ? location.origin : 'https://recreated.ru';
  return origin+'/studio.html#'+values;
}
function makeBadge(kind,color) {
  const badge = document.createElement('canvas');
  badge.width = badge.height = 32;
  const ctx = badge.getContext('2d');
  const mask = templates[kinds[kind]];
  mask.forEach((row,y) => {
    for (const [x,pixel] of [...row].entries()) {
      if (pixel==='0') continue;
      const edge = mask[y+1][x]==='0' || row[x+1]==='0';
      ctx.fillStyle = templates.palette[color];
      ctx.fillRect(x,y,1,1);
      if (edge || y===3 || x===4) {
        ctx.fillStyle = edge ? '#0c102950' : '#ffffff45';
        ctx.fillRect(x,y,1,1);
      }
    }
  });
  // Keep the 32-pixel shield outline. The three emblems get their own engraved details.
  const ink = '#202738', light = '#fff2ce', shade = '#d1ae77';
  const mark = (fill,x,y,w,h) => { ctx.fillStyle = fill; ctx.fillRect(x,y,w,h); };
  if (kind===0) {
    mark(ink,10,10,13,5);
    mark(ink,12,15,9,8);
    mark(light,10,10,12,4);
    for (const x of [10,15,20]) mark(light,x,8,2,3);
    mark(shade,11,13,10,2);
    mark(light,12,15,8,7);
    mark(shade,18,15,2,7);
    mark(light,10,21,12,2);
    mark(ink,15,18,2,5);
    mark(ink,14,19,4,4);
    mark(ink,15,11,2,2);
  } else if (kind===1) {
    for (const [fill,offset] of [[ink,1],[light,0]]) {
      for (const [x,y,w,h] of [[14,7,4,16],[8,13,16,4],[12,9,8,12],[10,11,12,8],
        [10,9,3,3],[19,9,3,3],[10,18,3,3],[19,18,3,3]]) mark(fill,x+offset,y+offset,w,h);
    }
    mark(shade,13,11,6,8);
    mark(ink,13,13,6,4);
    mark(ink,14,12,4,6);
  } else {
    mark(ink,10,15,14,8);
    mark(light,9,15,14,7);
    for (const x of [9,14]) {
      mark(light,x,12,2,4);
      mark(light,x,13,4,3);
      mark(light,x,14,5,2);
    }
    mark(light,20,8,3,8);
    mark(shade,19,8,5,2);
    mark(shade,9,20,14,2);
    for (const x of [11,15,19]) mark(ink,x,17,2,2);
  }
  return badge;
}
function field(key,choices) {
  const group = $('#crest-'+key);
  for (const [i,label] of choices.entries()) {
    const button = document.createElement('button');
    button.title = label;
    button.setAttribute('aria-label',label);
    if (key==='kind') {
      button.append(makeBadge(i,design.color),label);
    } else if (key==='color') {
      const sample = document.createElement('canvas');
      sample.width = sample.height = 8;
      const ctx = sample.getContext('2d');
      ctx.fillStyle = templates.palette[i];
      ctx.fillRect(0,0,8,8);
      button.append(sample);
    } else {
      const img = document.createElement('img');
      img.alt = '';
      img.src = camera.get(i).src;
      button.append(img);
    }
    button.onclick = () => {
      design[key] = i;
      paint();
    };
    group.append(button);
  }
  patterns.set(key,[...group.querySelectorAll('button')]);
}
function paint() {
  const {kind,color,scene} = design;
  const badge = makeBadge(kind,color);
  const title = clean(name.value) || 'Наш город';
  address.hidden = true;
  message.textContent = '';
  for (const [key,buttons] of patterns) buttons.forEach((button,i) => {
    button.setAttribute('aria-pressed',String(i===design[key]));
    if (key === 'kind') button.firstElementChild.replaceWith(makeBadge(i,color));
  });
  $('#crest-color legend span').textContent = colors[color];
  print.setAttribute('aria-label',[title,symbols[kind],colors[color],captions[scene]].join(' · '));
  const ctx = print.getContext('2d');
  ctx.imageSmoothingEnabled = false;
  const rect = (ink,x,y,w,h) => { ctx.fillStyle = ink; ctx.fillRect(x,y,w,h); };
  const accent = templates.palette[color], dark = '#1c2738', gold = '#ffce72', paper = '#ffedca';
  // A folded pennant on a brass rod. Each step is aligned to the landscape pixels.
  rect(paper,0,0,1440,864);
  ctx.drawImage(camera.get(scene),24,24,1392,642);
  rect('#10172c50',24,24,1392,74);
  const point = (ink,x,y,width,offset) => {
    rect(ink,x,y,width,339-offset);
    for(let i=0;i<13;i++) rect(ink,x+i*12,y+339-offset+i*6,width-i*24,6);
  };
  point('#130e2099',120,114,372,0);
  point(dark,108,102,372,0);
  point(gold,120,114,348,18);
  point('#243044',126,120,336,30);
  rect('#151622',54,69,480,30);
  rect('#af6024',54,69,480,21);
  rect(gold,54,69,480,9);
  for (const x of [54,510]) {
    rect('#77492b',x,54,24,51);
    rect(gold,x,54,24,36);
    rect('#fff4c4',x,54,12,12);
  }
  for(const x of [138,264,390]) {
    rect(dark,x,60,60,54);
    rect(accent,x+6,60,48,42);
    rect('#ffffff33',x+6,60,48,9);
  }
  ctx.drawImage(badge,102,120,384,384);
  rect(dark,24,666,1392,9);
  rect(accent,24,675,1392,9);
  for (const [x,y] of [[15,15],[1401,15],[15,825],[1401,825]]) {
    rect(dark,x,y,24,24);
    rect(gold,x+6,y+6,12,12);
  }
  ctx.fillStyle = dark;
  ctx.font = '800 88px Manrope, sans-serif';
  let size = 88;
  while (ctx.measureText(title).width>932 && size > 24) {
    size -= 2;
    ctx.font = '800 '+size+'px Manrope, sans-serif';
  }
  ctx.textBaseline = 'middle';
  ctx.fillText(title,66,771,932);
  rect('#cdb88e',1050,726,3,90);
  ctx.font = '800 35px Manrope, sans-serif';
  ctx.fillStyle = dark;
  ctx.fillText('RE:CREATED',1101,753);
  ctx.font = '700 23px Manrope, sans-serif';
  ctx.fillStyle = '#795135';
  ctx.fillText('Городская почта',1101,795);
}
function download(crestOnly) {
  const filename = clean(name.value).replace(/[^\p{L}\p{N}_ -]/gu,'') || 'RECREATED';
  let output = print;
  if (crestOnly) {
    output = document.createElement('canvas');
    output.width = output.height = 512;
    const ctx = output.getContext('2d');
    ctx.imageSmoothingEnabled = false;
    ctx.drawImage(makeBadge(design.kind,design.color),0,0,512,512);
  }
  address.hidden = true;
  const control = $(crestOnly ? '#get-badge' : '#get-print');
  control.disabled = true;
  message.textContent = crestOnly ? 'Готовим герб…' : 'Готовим открытку…';
  output.toBlob(blob => {
    control.disabled = false;
    if (!blob) { message.textContent = 'Не удалось сохранить рисунок. Попробуй скопировать ссылку.'; return; }
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = (crestOnly?'Герб-':'Открытка-')+filename+'.png';
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href),30000);
    message.textContent = crestOnly ? 'Герб готов. Его можно поставить на аватарку.' : 'Открытка готова.';
  },'image/png');
}
async function start() {
  retry.hidden = true;
  loading.textContent = 'Готовим краски…';
  try {
    await Promise.all([
      fetch('/assets/city-crests.json',{signal:AbortSignal.timeout(7000)})
        .then(response => response.json()).then(data => { templates = data; }),
      document.fonts.load('800 64px Manrope','Город RE:CREATED'),
      document.fonts.load('700 23px Manrope','Городская почта'),
      ...landscapes.map(async (scene,i) => {
        const image = new Image();
        image.src = '/assets/post-'+scene+'.png';
        await image.decode();
        camera.set(i,image);
      })
    ]);
    design = fromLink();
    field('kind',symbols);
    field('color',colors);
    field('scene',captions);
    readSketch();
    window.addEventListener('hashchange',readSketch);
    loading.hidden = true;
    $('.studio-grid').hidden = false;
  } catch {
    loading.textContent = 'Не удалось открыть мастерскую. Проверь соединение и попробуй ещё раз.';
    retry.hidden = false;
    for (const button of document.querySelectorAll('.studio-settings button')) button.remove();
  }
}
name.addEventListener('input',paint);
$('#get-print').onclick = () => download(false);
$('#get-badge').onclick = () => download(true);
$('#send-badge').onclick = async () => {
  const url = shareUrl();
  try {
    await navigator.clipboard.writeText(url);
    if (url===shareUrl()) message.textContent = 'Ссылка на эскиз скопирована.';
  } catch {
    if (url!==shareUrl()) return;
    message.textContent = 'Скопируй ссылку на эскиз.';
    address.value = url;
    address.hidden = false;
    address.select();
  }
};
retry.onclick = start;
void start();
