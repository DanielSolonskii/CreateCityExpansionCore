import assert from 'node:assert/strict';
import test from 'node:test';
import { captureReferral, pendingVisitId } from '../public/referral.js';

test('first valid source survives repeat and direct visits until expiry', async () => {
  let saved;
  const calls = [];
  const browser = {
    location: {},
    localStorage: {
      getItem: () => saved ?? null,
      setItem: (_, value) => { saved = value; },
      removeItem: () => { saved = undefined; }
    },
    fetch: async (_, options) => {
      calls.push(JSON.parse(options.body));
      return new Response(null, {status:204});
    }
  };
  function visit(search) {
    browser.location.search = search;
    return captureReferral(browser);
  }
  assert.equal(visit('?ref=bad%20tag'), undefined);
  assert.equal(visit('?ref=TG-1&utm_source=ignored'), 'tg-1');
  await Promise.resolve();
  assert.equal(visit('?ref=other'), 'tg-1');
  assert.equal(visit(''), 'tg-1');
  assert.equal(calls.length, 1);
  assert.equal(calls[0].referral, 'tg-1');
  assert.match(calls[0].visitId, /^[0-9a-f-]{36}$/);
  saved = JSON.stringify({ tag: 'tg-1', until: Date.now() - 1 });
  assert.equal(visit('?utm_source=Video'), 'video');
  browser.localStorage = null;
  assert.equal(visit('?ref=post'), 'post');
  assert.equal(visit(''), undefined);
});

test('a failed visit is retried on reload with the same ID until acknowledged', async () => {
  let saved;
  const calls = [];
  const browser = {
    location: {search:'?ref=video_2'},
    localStorage: {getItem: () => saved, setItem: (_, value) => { saved = value; }},
    setTimeout() {}, // Navigation discards timers of the previous page.
    fetch: async (_, options) => {
      calls.push(JSON.parse(options.body));
      return new Response(null, {status:calls.length === 1 ? 503 : 200});
    }
  };
  assert.equal(captureReferral(browser), 'video_2');
  await Promise.resolve();
  assert.equal(pendingVisitId('video_2'), calls[0].visitId);
  assert.equal(pendingVisitId('other'), undefined);
  browser.location.search = '?ref=other';
  assert.equal(captureReferral(browser), 'video_2');
  await Promise.resolve();
  browser.location.search = '';
  assert.equal(captureReferral(browser), 'video_2');
  assert.equal(calls.length, 2);
  assert.ok(calls[0].visitId);
  assert.deepEqual(calls[1], calls[0]);
  assert.equal(JSON.parse(saved).pendingId, undefined);
  assert.equal(pendingVisitId('video_2'), undefined);
});

test('signup can recover a pending visit without browser storage', async () => {
  let visit;
  const browser = {
    location: {search:'?ref=mobile'},
    localStorage: null,
    fetch: async (_, options) => {
      visit = JSON.parse(options.body);
      return new Response(null, {status:503});
    }
  };
  const referral = captureReferral(browser);
  await Promise.resolve();
  assert.ok(visit.visitId);
  assert.deepEqual({referral, visitId:pendingVisitId(referral)}, visit);
});

test('lost response retries the same event on the open page without extending attribution', async () => {
  let saved, retry;
  const calls = [];
  const browser = {
    location: {search:'?ref=post'},
    localStorage: {getItem: () => saved, setItem: (_, value) => { saved = value; }},
    setTimeout(callback) { retry = callback; },
    fetch: async (_, options) => {
      calls.push(JSON.parse(options.body));
      if (calls.length === 1) throw Error('lost response');
      return new Response(null, {status:204});
    }
  };
  captureReferral(browser);
  const { until } = JSON.parse(saved);
  await Promise.resolve();
  await retry();
  assert.deepEqual(calls[1], calls[0]);
  assert.deepEqual(JSON.parse(saved), {tag:'post', until});
  assert.equal(captureReferral(browser), 'post'); // Also the format used by the old site.
  assert.equal(calls.length, 2);
});
