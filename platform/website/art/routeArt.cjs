// Original pixel scenery for the three starter tickets. Run with Node 22+.
const fs = require("node:fs");
const path = require("node:path");
const { crc32, deflateSync } = require("node:zlib");
const W = 320, H = 144;
const pixels = new Uint32Array(W * H);
let seed = 59;
const random = n => Math.floor(((seed = Math.imul(1664525, seed) + 1013904223 >>> 0) / 4294967296) * n);
const mix = (a, b, t) => [16, 8, 0].reduce((c, s) =>
  c | Math.round(((a >> s) & 255) * (1 - t) + ((b >> s) & 255) * t) << s, 0);

function rect(x, y, w, h, color) {
  const left = Math.max(0, Math.round(x)), right = Math.min(W, Math.round(x + w));
  if (right <= left) return;
  for (let j = Math.max(0, Math.round(y)); j < Math.min(H, Math.round(y + h)); j++) {
    pixels.fill(color, j * W + left, j * W + right);
  }
}
function glow(cx, cy, r, color, strength) {
  for (let i = 0; i < pixels.length; i++) {
    const t = 1 - Math.hypot(i % W - cx, Math.floor(i / W) - cy) / r;
    if (t > 0) pixels[i] = mix(pixels[i], color, strength * t * t);
  }
}
function peak(x, y, width, height, left, right) {
  for (let i = 0; i < height; i++) {
    const w = Math.round(width * i / height);
    rect(x - w, y + i, w + 1, 1, left);
    rect(x + 1, y + i, w, 1, right);
  }
}
function pine(x, y, h, color) {
  rect(x - 1, y - h + 2, 2, h, color);
  for (let j = 0; j < 4; j++) {
    peak(x, y - h + h * j * .17, h * (.09 + .033 * j), Math.ceil(h * .36),
      mix(color, 0x7dabb0, .09), color);
  }
}
function ridge(y, color, scale) {
  let noise = 0;
  for (let x = 0; x < W; x += 2) {
    noise = noise * .91 + random(5) - 2;
    const top = y + noise + scale * (Math.sin(x * .042 + y) + Math.cos(x * .087) * .28);
    rect(x, top, 2, H - top, color);
    if (random(5) === 0) pine(x, top + 3, 5 + random(11), color);
  }
}
function sky(top, horizon, x, night) {
  for (let y = 0; y < H; y++) rect(0, y, W, 1, mix(top, horizon, Math.min(1, Math.floor(y / 3) / 29)));
  glow(x, 37, 91, night ? 0x83a4ff : 0xffcb71, .58);
  if (night) {
    for (let i = 0; i < 114; i++) {
      const u = random(W), v = random(63);
      rect(u, v, 1, 1, 0xd8f7ff);
      if (i % 11 === 0) {
        rect(u - 1, v, 3, 1, 0x92abd7);
        rect(u, v - 1, 1, 3, 0xfff0cc);
      }
    }
  }
  rect(x - 12, 25, 24, 24, night ? 0xcaedff : 0xfff8d3);
  glow(x, 37, 43, 0xfff6d4, .44);
  for (let i = 0; i < 13; i++) {
    const u = random(W), v = 11 + random(43);
    const base = pixels[v * W + u];
    for (let j = 0; j < 6; j++) rect(u + random(33) - 14, v + random(5), 6 + random(28), 1 + random(3),
      mix(base, 0xffedc8, night ? .09 : .4));
  }
  if (!night) for (let i = 0; i < 5; i++) {
    const u = x + 24 + random(42), v = 12 + random(20);
    rect(u, v, 2, 1, 0x4a424a); rect(u + 2, v + 1, 2, 1, 0x4a424a); rect(u + 4, v, 2, 1, 0x4a424a);
  }
}
function reflection(line, tint) {
  for (let y = line; y < H; y++) {
    const offset = random(5) - 2;
    for (let x = 0; x < W; x++) pixels[y * W + x] = mix(
      pixels[(2 * line - 1 - y) * W + Math.max(0, Math.min(W - 1, x + offset))], tint, .58);
    for (let i = 0; i < 6; i++) rect(random(W), y, random(19), 1, mix(tint, 0xffdb9a, random(5) / 10));
  }
}
function train() {
  sky(0x386887, 0xffd69a, 146, false);
  for (const [x, y] of [[45, 28], [0, 40], [255, 24], [294, 39], [76, 52]]) {
    peak(x, y, 92, 83, 0x7a94a5, 0x536e87);
    peak(x, y, 18, 17, 0xfbe9c8, 0xb5c6cf);
  }
  ridge(83, 0x405e65, 14); ridge(94, 0x2a464c, 7);
  for (let x = 26; x < W; x += 40) {
    rect(x, 79, 10, 41, 0x343543);
    rect(x, 79, 3, 41, 0x775451);
    for (let y = 0; y < 10; y++) {
      rect(x - 12 + y, 82 + y, 12 - y, 1, 0x343543);
      rect(x + 10, 82 + y, 12 - y, 1, 0x343543);
    }
  }
  rect(0, 76, W, 9, 0x303443); rect(0, 77, W, 2, 0xf8b976);
  for (let x = 58; x < 203; x += 37) {
    rect(x, 61, 35, 14, 0x982e29); rect(x - 1, 60, 37, 3, 0x372f37);
    rect(x, 70, 35, 2, 0xff9951); rect(x + 2, 73, 31, 4, 0x261e28);
    for (let j = 0; j < 5; j++) rect(x + 3 + j * 6, 64, 4, 4, 0xffdb8a);
  }
  rect(205, 55, 17, 18, 0xb4412b); rect(203, 54, 21, 3, 0x262537);
  rect(209, 58, 9, 7, 0xffbd63); rect(214, 58, 1, 7, 0x5c342f);
  rect(220, 60, 26, 13, 0x222836); rect(221, 61, 24, 2, 0x626371);
  rect(235, 51, 6, 10, 0x282838); rect(233, 49, 10, 4, 0x382f37);
  rect(204, 70, 46, 3, 0xd5612d); rect(246, 64, 3, 4, 0xfff9c4);
  for (let j = 0; j < 5; j++) rect(207 + j * 9, 71, 6, 6, 0x212433);
  for (let j = 0; j < 66; j++) {
    const t = j / 65, x = 236 - 151 * t, y = 46 - 26 * Math.sqrt(t) + 4 * Math.sin(t * 11);
    rect(x, y - random(8), random(10) + 3, random(8) + 2, mix(0xffefd7, 0xe9dcc9, t));
  }
  glow(249, 66, 24, 0xffc054, .5);
  reflection(111, 0x376d76);
}
function house(x, y, w, h, tower = false) {
  const roof = tower ? 20 : 6 + random(6);
  const wall = [0xe19c66, 0xeac288, 0xba7456][random(3)];
  rect(x, y - h, w, h, wall); rect(x + w * .6, y - h, w * .4, h, 0x714450);
  rect(x, y - h, w, 3, 0x613a43);
  for (let j = 0; j < h - 9; j += 9) for (let i = 3; i < w - 3; i += 6) {
    rect(x + i, y - h + 5 + j, 3, 5, 0x462e40);
    if (random(3)) rect(x + i, y - h + 6 + j, 2, 3, 0xffdb78);
  }
  peak(x + w / 2, y - h - roof, w / 2 + 5, roof + 2,
    tower ? 0x365364 : 0xcd4b2c, tower ? 0x232e46 : 0x833040);
  if (tower) {
    rect(x + w / 2, y - h - roof - 10, 1, 12, 0x352538);
    rect(x + w / 2 + 1, y - h - roof - 10, 10, 5, 0xea5832);
  }
}
function city() {
  sky(0xb76672, 0xffc667, 112, false);
  ridge(73, 0xbd6b65, 10); ridge(85, 0x814453, 7);
  rect(92, 90, 215, 28, 0x463048);
  house(192, 88, 23, 53, true); house(247, 87, 19, 40, true);
  house(163, 91, 29, 34); house(213, 91, 38, 42);
  for (let x = 99; x < 295; x += 22) house(x, 101, 22 + random(7), 12 + random(18));
  rect(97, 99, 211, 13, 0x633947); rect(97, 99, 211, 2, 0xf2a36a);
  for (let x = 102; x < 307; x += 12) rect(x, 96, 7, 4, 0x633947);
  for (let x = 70; x < 305; x += 54) house(x, 111, 14, 23, true);
  glow(106, 76, 100, 0xffb156, .61);
  reflection(112, 0x874c57);
}
function camp() {
  sky(0x131734, 0x756096, 174, true);
  ridge(70, 0x414170, 9); ridge(86, 0x292c50, 9);
  for (let x = 0; x < W; x += 7) pine(x, 100, 12 + random(27), 0x202642);
  for (const x of [51, 80, 93, 262, 281]) pine(x, 105, 50 + random(36), 0x181b34);
  reflection(95, 0x313867);
  ridge(115, 0x161b2e, 3);
  for (const [x, y] of [[139, 107], [240, 104]]) {
    peak(x, y - 25, 27, 26, 0x854041, 0xc36a38);
    peak(x, y - 25, 18, 26, 0xffb950, 0xf98c3f);
    peak(x, y - 21, 11, 22, 0x48233b, 0x612f35);
    rect(x, y - 30, 2, 7, 0xb47245);
  }
  for (const x of [160, 219]) {
    rect(x, 92, 11, 11, 0x251a32); rect(x + 1, 102, 9, 16, 0x252033);
    rect(x + (x < 180 ? 8 : 0), 96, 3, 5, 0xe78952);
    rect(x + 1, 103, 9, 7, x < 180 ? 0x377675 : 0xa43d42);
  }
  rect(179, 118, 28, 5, 0x49293a);
  for (let j = 0; j < 17; j++) {
    const h = random(14) + 7;
    rect(184 + j, 118 - h, 2, h, 0xf7641c);
    rect(184 + j, 118 - h / 2, 2, h / 2, 0xffdb6e);
    rect(191 + random(13), 90 - random(22), 1, 2, 0xffbb4f);
  }
  glow(192, 111, 59, 0xff791c, .86);
  glow(192, 111, 17, 0xffee8e, .82);
}
function integer(n) {
  const bytes = Buffer.alloc(4);
  bytes.writeUInt32BE(n);
  return bytes;
}
function chunk(name, body) {
  const data = Buffer.concat([Buffer.from(name), body]);
  return Buffer.concat([integer(body.length), data, integer(crc32(data))]);
}
function save(slug) {
  const rgb = Buffer.alloc((W * 3 + 1) * H);
  for (let i = 0; i < pixels.length; i++) rgb.writeUIntBE(pixels[i], 1 + i * 3 + Math.floor(i / W), 3);
  const png = Buffer.concat([Buffer.from("89504e470d0a1a0a", "hex"),
    chunk("IHDR", Buffer.concat([integer(W), integer(H), Buffer.from([8, 2, 0, 0, 0])])),
    chunk("IDAT", deflateSync(rgb)), chunk("IEND", Buffer.alloc(0))]);
  fs.writeFileSync(path.join(__dirname, "../public/assets/route-" + slug + ".png"), png);
}
for (const [slug, draw] of Object.entries({ explore: train, city, community: camp })) {
  draw();
  for (const x of [0, 10, 23, 37, 60, 295, 308, 318]) pine(x, 149, 49 + random(86), 0x101a27);
  save(slug);
}
