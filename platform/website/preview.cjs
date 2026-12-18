// Run with Node 22+ from any directory. Only the public folder and three public GET feeds are served.
// Account creation is always handled by the real site. Never proxy credentials or simulate a successful login.
const http = require('node:http');
const fs = require('node:fs/promises');
const path = require('node:path');
const root = path.join(__dirname, 'public');
const port = Number(process.env.PREVIEW_PORT || 4173);
const host = '127.0.0.1';
const origin = 'http://' + host + ':' + port;
const feeds = new Set(['/api/website/players', '/api/launcher/news', '/downloads/macos.json']);
const types = {
  '.html': 'text/html; charset=utf-8', '.css': 'text/css; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8', '.json': 'application/json',
  '.png': 'image/png', '.jpg': 'image/jpeg', '.ico': 'image/x-icon', '.woff2': 'font/woff2',
  '.txt': 'text/plain; charset=utf-8'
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
  const fail = code => res.writeHead(code).end();
  if (req.headers.host !== host + ':' + port && req.headers.host !== 'localhost:' + port) return fail(400);
  if (!['GET', 'HEAD'].includes(req.method)) return fail(405);
  try {
    const url = new URL(req.url, origin);
    const route = url.pathname;
    if (feeds.has(route)) {
      const feed = await fetch('https://recreated.ru' + route, {
        redirect: 'error', signal: AbortSignal.timeout(5500)
      });
      if (!feed.ok) return fail(502);
      const data = await feed.json();
      res.setHeader('Content-Type', 'application/json');
      return res.end(JSON.stringify(data));
    }
    const filename = route === '/' ? 'index.html' : route.slice(1);
    if (!/^(?:(?:assets|vendor)\/(?:community\/)?)?[a-zA-Z0-9_-]+\.[a-z0-9]+$/.test(filename)) return fail(404);
    const type = types[path.extname(filename)];
    if (!type) return fail(404);
    const body = filename === 'signup.js' ? signupLink : await fs.readFile(path.join(root, filename));
    res.setHeader('Content-Type', type);
    res.end(body);
  } catch (error) {
    fail(error.code === 'ENOENT' ? 404 : 502);
  }
});
server.listen(port, host, () => console.log('RE:CREATED local preview ' + origin));
