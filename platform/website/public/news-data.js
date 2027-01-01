export function newsHref(id) {
  return '/news.html#' + encodeURIComponent(id);
}

const uuid = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i;
const release = /^\d{1,5}\.\d{1,5}(?:\.\d{1,5}){1,2}(?:-[A-Za-z0-9.-]{1,32})?$/;
const namedArticles = new Set(['rail', 'neighbors', 'workshop', 'walk']);
const covers = new Set([
  'assets/viaduct.jpg', 'assets/opening-day.jpg', 'assets/workshop.jpg', 'assets/moonrise.jpg',
  'assets/depot.jpg', 'assets/sunset.jpg', 'assets/post-rail.png', 'assets/post-community.png',
  'assets/post-industry.png', 'assets/post-build.png',
]);
const localAction = /^\/(?:atlas\.html|studio\.html|(?:guide\.html|news\.html|rules\.html)?#[a-zA-Z0-9][a-zA-Z0-9_-]*)$/;
const timestamp = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/;

export function articleId(id) {
  return typeof id === 'string' && (namedArticles.has(id) ||
    (id.startsWith('a-') && uuid.test(id.slice(2)) && id === id.toLowerCase()));
}

function readArticle(row) {
  if (!row || !articleId(row.id) || !Number.isSafeInteger(row.revision) || row.revision < 1 ||
      typeof row.publishedAt !== 'string' || !timestamp.test(row.publishedAt) || !Number.isFinite(Date.parse(row.publishedAt)) ||
      !Array.isArray(row.sections) || !row.sections.length || row.sections.length > 16) throw Error();
  const { id, revision, publishedAt, image } = row;
  if (!covers.has(image) && image !== '/api/website/articles/' + id + '/image?v=' + revision) throw Error();
  let length = 0;
  function text(value, limit) {
    if (typeof value !== 'string' || !value.trim() || value.length > limit) throw Error();
    length += value.length;
    if (length > 30000) throw Error();
    return value;
  }
  const sections = row.sections.map(section => {
    if (!Array.isArray(section) || section.length < 2 || section.length > 21) throw Error();
    return section.map((part, index) => text(part, index ? 3000 : 120));
  });
  let action = null;
  if (row.action != null) {
    if (!Array.isArray(row.action) || row.action.length !== 2 || typeof row.action[1] !== 'string' ||
        row.action[1].length > 160 || !localAction.test(row.action[1])) throw Error();
    action = [text(row.action[0], 64), row.action[1]];
  }
  return { id, revision, publishedAt, image, sections, action,
    title: text(row.title, 120), topic: text(row.topic, 48), summary: text(row.summary, 420) };
}

function readArticles(rows) {
  if (!Array.isArray(rows)) throw Error();
  const valid = new Map();
  for (const row of rows) {
    let item;
    try { item = readArticle(row); }
    catch { continue; }
    if ((valid.get(item.id)?.revision ?? 0) < item.revision) valid.set(item.id, item);
  }
  if (rows.length && !valid.size) throw Error();
  return [...valid.values()].sort((a, b) => Date.parse(b.publishedAt) - Date.parse(a.publishedAt));
}

// Only concurrent readers share a request. Unpublished articles must not be
// restored from an old response when the server is unreachable.
let articlesPending;
export function loadArticles() {
  if (articlesPending) return articlesPending;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 8000);
  articlesPending = fetch('/api/website/articles', {
    credentials: 'omit', cache: 'no-store', redirect: 'error', signal: controller.signal,
  }).then(async response => {
    if (!response.ok) throw Error();
    return readArticles(await response.json());
  }).finally(() => { clearTimeout(timer); articlesPending = undefined; });
  return articlesPending;
}

export function newsImage(item) {
  return item?.hasPhoto === true && typeof item.id === 'string' && uuid.test(item.id)
    ? '/api/launcher/news/' + item.id.toLowerCase() + '/image' : null;
}

function readFeed(rows) {
  if (!Array.isArray(rows) || rows.length > 50) throw Error();
  const posts = new Map();
  for (const row of rows) {
    if (!row || typeof row.id !== 'string' || !uuid.test(row.id) ||
        typeof row.title !== 'string' || !row.title.trim() || row.title.length > 120 ||
        typeof row.body !== 'string' || row.body.length > 4000 ||
        typeof row.publishedAt !== 'string' || !Number.isFinite(Date.parse(row.publishedAt))) continue;
    const id = row.id.toLowerCase();
    if (posts.has(id)) continue;
    const title = row.title.trim();
    let body = row.body.trim();
    // Older posts used their first line as the headline as well.
    if (body.split('\n', 1)[0].trim() === title) body = body.slice(title.length).trim();
    const releaseVersion = typeof row.releaseVersion === 'string' && release.test(row.releaseVersion)
      ? row.releaseVersion : null;
    posts.set(id, { id, title, body, publishedAt: row.publishedAt, releaseVersion, hasPhoto: row.hasPhoto === true });
  }
  if (rows.length && !posts.size) throw Error();
  return [...posts.values()].sort((a, b) => Date.parse(b.publishedAt) - Date.parse(a.publishedAt));
}

let pending;
export function loadNews() {
  if (pending) return pending;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 8000);
  pending = fetch('/api/launcher/news', {
    credentials: 'omit', cache: 'no-store', redirect: 'error', signal: controller.signal,
  }).then(async response => {
    if (!response.ok) throw Error();
    return readFeed(await response.json());
  }).finally(() => { clearTimeout(timer); pending = undefined; });
  return pending;
}
