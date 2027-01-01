// The site passes a public QR matrix. The launcher passes the resident's name
// for a private keepsake. The renderer never reads the current URL or account.
export async function drawCityCard(city, imageUrl, player = '', qr = null) {
  const img = new Image();
  img.src = imageUrl;
  await Promise.all([img.decode(), document.fonts.ready]);
  const out = document.createElement('canvas');
  out.width = 1536;
  out.height = 1056;
  const c = out.getContext('2d');
  if (!c) throw Error();
  c.imageSmoothingEnabled = false;
  const paper = '#fff1d3', ink = '#182834', red = '#a5362d';
  const swatch = Number.isInteger(city.colorRgb) ? '#' + (city.colorRgb & 0xffffff).toString(16).padStart(6,'0') : '#ca6339';
  const box = (x,y,w,h,fill) => { c.fillStyle = fill; c.fillRect(x,y,w,h); };
  function words(value,x,y,font,color,width,align='left') {
    c.font = font;
    c.textAlign = align;
    c.fillStyle = color;
    c.fillText(value,x,y,width);
  }
  function ring(radius,width) {
    c.lineWidth = width;
    c.beginPath();
    c.arc(0,0,radius,0,Math.PI*2);
    c.stroke();
  }
  box(0,0,out.width,out.height,paper);
  for (let x = -24; x < out.width; x += 96) {
    for (let y=0;y<16;y++) {
      for (const edge of [y,1040+y]) {
        box(x-y,edge,23,1,'#be4d3e');
        box(x+48-y,edge,23,1,'#285579');
      }
    }
  }
  c.drawImage(img,48,48,1440,720);
  // A postal cancellation and a small shield in the actual city colour.
  c.save();
  c.translate(1342,188);
  c.rotate(.17);
  c.strokeStyle = paper;
  c.fillStyle = '#122036b5';
  ring(111,4);
  c.fill();
  ring(100,2);
  words('RE:CREATED',0,-55,'bold 24px monospace',paper,144,'center');
  const stamp = new Date().toLocaleDateString('ru-RU', {day:'2-digit', month:'2-digit', year:'numeric'});
  words(stamp,0,72,'bold 21px monospace',paper,125,'center');
  for(let i=0;i<15;i++) {
    const inset=Math.max(0,i-8)*5;
    box(-43+inset,-38+i*6,86-2*inset,7,paper);
  }
  for(let i=1;i<14;i++) {
    const inset=Math.max(0,i-8)*5;
    box(-37+inset,-38+i*6,74-2*inset,7,swatch);
  }
  for(const [x,y,size] of [[-21,-16,28],[-6,-26,45],[9,-16,28]]) {
    box(x,y,12,size,ink);
    box(x+3,y+3,6,9,paper);
  }
  c.restore();

  const messages = {
    build: 'Строим новый квартал. Поможешь спроектировать улицу?',
    rail: 'Строим железную дорогу. Пустим первый поезд вместе?',
    industry: 'Запускаем производство. Давай соберём первую линию вместе!',
    community: 'Знакомим новичков с городом. Покажем, с чего начать!'
  };
  const max = qr ? 1125 : 1380;
  words(player ? 'ЗДЕСЬ МОЙ ДОМ' : qr ? 'ГОРОД ПРИГЛАШАЕТ' : 'ПРИВЕТ ИЗ ГОРОДА',
    66,828,'bold 28px monospace',red,max);
  words(city.name,62,925,'800 92px Manrope, Arial, sans-serif',ink,max);
  words(player ? 'Житель города  ·  ' + player :
    qr ? messages[city.specialty] : 'У каждого дома своя история. Здесь начинается твоя.',
    66,992,'700 36px Manrope, Arial, sans-serif',ink,max);
  if (qr) {
    const cell = Math.floor(234/(qr.size+8));
    if (cell < 2) throw Error();
    const offset = Math.floor(qr.size*cell/2);
    box(1244,781,234,234,'#ffffff');
    for(let i=0;i<qr.size;i++) for(let j=0;j<qr.size;j++) {
      if(qr.getModule(i,j)) box(1361-offset+i*cell,898-offset+j*cell,cell,cell,ink);
    }
    words('recreated.ru',1200,828,'bold 28px monospace',red,215,'right');
  } else {
    words('RE:CREATED',1464,828,'bold 30px monospace',red,259,'right');
  }
  return out;
}
