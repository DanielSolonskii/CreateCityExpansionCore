const key = 'recreated.referral';
const lifetime = 30 * 86400000;
const valid = value => typeof value === 'string' && /^[a-zA-Z0-9][a-zA-Z0-9_-]{0,47}$/.test(value);
let pending;

// Keep an in-page copy for signup even when localStorage is disabled.
export function pendingVisitId(tag) {
  if (pending && pending.tag === tag && pending.until > Date.now() &&
      typeof pending.pendingId === 'string' && pending.pendingId.length === 36) return pending.pendingId;
}

function stored(browser) {
  try { return JSON.parse(browser.localStorage.getItem(key)); }
  catch { return null; }
}

function save(browser, entry) {
  try { browser.localStorage.setItem(key, JSON.stringify(entry)); }
  catch { /* The current page can still attribute the registration. */ }
}

async function deliver(browser, entry, attempt = 0) {
  const { tag, until, pendingId } = entry;
  if (until <= Date.now()) return;
  if (attempt === 0) pending = entry;
  let response;
  try {
    response = await browser.fetch('/api/website/referrals', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ referral: tag, visitId: pendingId }), keepalive: true, credentials: 'omit',
      referrerPolicy: 'no-referrer'
    });
  } catch { /* A lost response can mean the server already recorded this visit. */ }
  if (!pendingId) return; // A legacy browser without randomUUID can only send once.
  const current = stored(browser);
  if (current && current.pendingId !== pendingId) return;
  if (response?.ok) {
    if (pending === entry) pending = undefined;
    if (current) save(browser, { tag, until });
  } else if (attempt < 2) {
    const delay = response?.status === 429 ? 60000 : attempt === 0 ? 5000 : 30000;
    browser.setTimeout?.(() => deliver(browser, entry, attempt + 1), delay);
  }
}

export function captureReferral(browser) {
  pending = undefined;
  const now = Date.now();
  const saved = stored(browser);
  if (valid(saved?.tag) && saved.until > now && saved.until <= now + lifetime) {
    // Entries saved by the previous site have no delivery ID. Don't recount them.
    if (saved.pendingId) void deliver(browser, saved);
    return saved.tag;
  }
  try { browser.localStorage.removeItem(key); }
  catch { /* Storage may be disabled. */ }
  const params = new URLSearchParams(browser.location.search);
  const tag = [params.get('ref'), params.get('utm_source')].find(valid)?.toLowerCase();
  if (!tag) return;
  const entry = { tag, until: now + lifetime, pendingId: globalThis.crypto?.randomUUID?.() };
  save(browser, entry);
  void deliver(browser, entry);
  return tag;
}
