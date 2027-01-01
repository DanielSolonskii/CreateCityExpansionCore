import { QrCode } from './vendor/qrcodegen.js';

// Draw from the public route illustration. Nothing from the page, the
// account dialog or the user's own URL is captured in the exported image.
export async function saveTicket(id, route, url) {
  const image = new Image();
  image.src = 'assets/route-' + id + '.png';
  await Promise.all([image.decode(), document.fonts.ready]);
  const canvas = document.createElement('canvas');
  canvas.width = 1296;
  canvas.height = 744;
  const ctx = canvas.getContext('2d');
  if (!ctx) throw Error();
  const ink = '#23262e';
  function box(x, y, w, h, color) {
    ctx.fillStyle = color;
    ctx.fillRect(x, y, w, h);
  }
  function text(value, x, y, font, color, width, align = 'left') {
    ctx.font = font;
    ctx.fillStyle = color;
    ctx.textAlign = align;
    ctx.fillText(value, x, y, width);
  }
  box(0, 0, canvas.width, canvas.height, '#131c28');
  box(24, 24, 960, 696, '#ffedc8');
  box(984, 24, 288, 696, '#f5d898');
  ctx.imageSmoothingEnabled = false;
  ctx.drawImage(image, 24, 24, 960, 432);
  for (let y = 52; y < 702; y += 22) box(982, y, 4, 12, '#7b5d3c');
  for (const y of [24, 720]) {
    ctx.fillStyle = '#131c28';
    ctx.beginPath();
    ctx.arc(984, y, 22, 0, 2 * Math.PI);
    ctx.fill();
  }
  text('RE:CREATED   /   MINECRAFT × CREATE', 66, 514, 'bold 25px monospace', '#8e411e', 854);
  text(route.invite, 64, 583, '800 52px Manrope, Arial', ink, 870);
  text(route.together, 66, 644, '700 31px Manrope, Arial', ink, 865);
  text('Моржеград    •    В игре нажми ' + route.key, 66, 689, '700 24px Manrope, Arial', '#754b33', 860);
  const center = 1128;
  text('БИЛЕТ  № ' + route.number, center, 99, 'bold 30px monospace', ink, 240, 'center');
  text('В МОРЖЕГРАД', center, 141, 'bold 27px monospace', ink, 240, 'center');
  const qr = QrCode.encodeText(url, QrCode.Ecc.MEDIUM);
  const cell = Math.floor(248 / (qr.size + 8));
  const start = center - Math.floor(qr.size * cell / 2);
  box(center - 124, 234, 248, 248, '#fff');
  for (let y = 0; y < qr.size; y++) {
    for (let x = 0; x < qr.size; x++) {
      if (qr.getModule(x, y)) box(start + x * cell, 358 - Math.floor(qr.size * cell / 2) + y * cell, cell, cell, ink);
    }
  }
  text('Открыть маршрут', center, 528, '700 25px Manrope, Arial', ink, 246, 'center');
  text('recreated.ru', center, 666, 'bold 29px monospace', ink, 236, 'center');
  const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/png'));
  if (!blob) throw Error();
  const link = document.createElement('a');
  link.download = 'RECREATED-' + id + '.png';
  link.href = URL.createObjectURL(blob);
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 30000);
}
