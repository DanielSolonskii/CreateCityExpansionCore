// Run with Node 22+ from any directory. Only the public folder and public GET feeds are served.
// Account creation is always handled by the real site. Never proxy credentials or simulate a successful login.
const http = require('node:http');
const fs = require('node:fs/promises');
const path = require('node:path');
const root = path.join(__dirname, 'public');
const port = Number(process.env.PREVIEW_PORT || 4173);
const host = '127.0.0.1';
const origin = 'http://' + host + ':' + port;
const feeds = new Set(['/api/website/players', '/api/website/cities', '/api/website/articles', '/api/launcher/news', '/downloads/macos.json']);
const photo = /^\/api\/(?:launcher\/news\/[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}|website\/articles\/(?:rail|neighbors|workshop|walk|a-[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}))\/image$/;
// Only this loopback preview can serve fixtures. Nothing under public/ contains sample cities or events.
const demo = process.argv.includes('--demo-cities');
const demoCities = demo && [
  ['build','Светлогорск',0xc35232],['industry','Литейный',0xec972c],
  ['community','Тихая Гавань',0x69b8c2],['rail','Заречье',0x3e939f]
].map(([specialty,name,colorRgb], i) => ({
  id:'12345678-1000-4600-8800-10000000000' + i, specialty, name, colorRgb,
  level:3+i, residents:12+i, expiresAt:Date.now()+(3+i)*86400000
}));
// Keep the event times stable across refreshes and shared links within a preview session.
const startedAt = Date.now();
const demoStories = demo && [
  [5, 'FIRST_SERVICE', 'Полярная стрела', 'Заречье', 'Тихая Гавань'],
  [44, 'NEWCOMER', 'CopperOwl'],
  [97, 'ALLY', 'Литейный', 'Северный союз', '3'],
  [189, 'FOUNDED', 'Liska', 'Светлогорск'],
  [494, 'FIRST_SERVICE', 'Рудный экспресс', 'Медные шахты', 'Литейный'],
  [1105, 'NEWCOMER', 'Sova_42'],
  [1590, 'ALLIANCE', 'Северный союз', 'Заречье'],
  [2982, 'FOUNDED', 'NorthWind', 'Тихая Гавань'],
  [4413, 'FOUNDED', 'Kedr', 'Заречье']
].map(([minutes, kind, subject, place = '', detail = '']) => ({
  kind, subject, place, detail, time:startedAt - minutes * 60000
}));
const types = {
  '.html': 'text/html; charset=utf-8', '.css': 'text/css; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8', '.json': 'application/json',
  '.png': 'image/png', '.jpg': 'image/jpeg', '.ico': 'image/x-icon', '.woff2': 'font/woff2',
  '.txt': 'text/plain; charset=utf-8', '.md': 'text/markdown; charset=utf-8', '.xml':'application/xml; charset=utf-8'
};
const signupLink = `
  const link = document.createElement('a');
  link.href = 'https://recreated.ru/';
  link.target = '_blank';
  link.rel = 'noopener noreferrer';
  link.textContent = 'Регистрация на recreated.ru ↗';
  link.className = 'signup-link';
  document.querySelector('.signup-link').replaceWith(link);
`;
const server = http.createServer(async (req, res) => {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('Referrer-Policy', 'no-referrer');
  res.setHeader('Cache-Control', 'no-store');
  res.setHeader('Content-Security-Policy', "default-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'");
  const fail = async code => {
    if (code === 404 && req.headers.accept?.includes('text/html') && !/^\/(?:api|analytics|downloads)\//.test(req.url)) {
      const body = await fs.readFile(path.join(root,'404.html')).catch(() => null);
      if (body) return res.writeHead(404,{'Content-Type':types['.html']}).end(body);
    }
    res.writeHead(code).end();
  };
  if (req.headers.host !== host + ':' + port && req.headers.host !== 'localhost:' + port) return fail(400);
  if (!['GET', 'HEAD'].includes(req.method)) return fail(405);
  try {
    const url = new URL(req.url, origin);
    const route = url.pathname;
    if (demo && route === '/api/website/articles') {
      res.setHeader('Content-Type','application/json; charset=utf-8');
      return res.end(await fs.readFile(path.join(__dirname,'tests/fixtures/articles.json')));
    }
    if (demo && route === '/api/website/cities') {
      res.setHeader('Content-Type','application/json; charset=utf-8');
      return res.end(JSON.stringify({current:true,cities:demoCities}));
    }
    if (route === '/api/website/gazette') {
      res.setHeader('Content-Type','application/json; charset=utf-8');
      return res.end(JSON.stringify({current:demo, observedAt:demo ? Date.now() : null, stories:demoStories || []}));
    }
    if (feeds.has(route) || photo.test(route)) {
      const version = photo.test(route) && /^\?v=\d{1,19}$/.test(url.search) ? url.search : '';
      const feed = await fetch('https://recreated.ru' + route + version, {
        redirect: 'error', signal: AbortSignal.timeout(5500)
      });
      if (!feed.ok) return fail(502);
      if (photo.test(route)) {
        const type = feed.headers.get('content-type');
        if (!['image/jpeg','image/png'].includes(type)) return fail(502);
        const bytes = await feed.arrayBuffer();
        if (bytes.byteLength > 8388608) return fail(502);
        res.setHeader('Content-Type', type);
        return res.end(Buffer.from(bytes));
      }
      const data = await feed.json();
      res.setHeader('Content-Type', 'application/json');
      return res.end(JSON.stringify(data));
    }
    const filename = route === '/' ? 'index.html' : route.slice(1);
    if (!/^(?:(?:assets|vendor)\/(?:community\/)?)?[a-zA-Z0-9_-]+\.[a-z0-9]+$/.test(filename)) return fail(404);
    const type = types[path.extname(filename)];
    if (!type) return fail(404);
    let body = filename === 'signup.js' ? signupLink : await fs.readFile(path.join(root, filename));
    if (demo && filename.endsWith('.html')) {
      body = body.toString().replace('<html lang="ru">','<html lang="ru" data-demo>')
        .replace('Почта Моржеграда','Предпросмотр · Вымышленные города');
    }
    res.setHeader('Content-Type', type);
    res.end(body);
  } catch (error) {
    fail(error.code === 'ENOENT' ? 404 : 502);
  }
});
server.listen(port, host, () => console.log('RE:CREATED local preview ' + origin));
