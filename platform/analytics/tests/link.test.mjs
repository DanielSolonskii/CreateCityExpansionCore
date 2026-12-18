import test from 'node:test';
import assert from 'node:assert/strict';
import { createHash, randomBytes } from 'node:crypto';
import { once } from 'node:events';
import { readFileSync } from 'node:fs';
import { JSDOM } from 'jsdom';
import { app } from '../server.mjs';

const random = () => randomBytes(32).toString('hex');
const sha = value => createHash('sha256').update(value).digest('hex');
const html = readFileSync(new URL('../public/index.html',import.meta.url),'utf8');
const js = readFileSync(new URL('../public/analytics.js',import.meta.url),'utf8');
const flush = () => new Promise(resolve=>setImmediate(resolve));

test('separate read link only permits aggregate reports over the available periods',async t=>{
  const key=random(),monitor=random(),token=random();
  const options={key,monitor,read:async days=>({days})};
  for(const invalid of [sha(key),sha(monitor),'malformed']) {
    assert.throws(()=>app({...options,shareHash:invalid}),/separate/);
  }
  const shared='/api/shared-overview?days=30';
  for(const enabled of [false,true]) {
    const server=app({...options,shareHash:enabled?sha(token):''}).listen(0,'127.0.0.1');
    t.after(()=>server.close());
    await once(server,'listening');
    const get=(path,secret,web=false)=>fetch('http://127.0.0.1:'+server.address().port+path,{
      headers:{...(web?{'X-Analytics-Scope':'link'}:{}),...(secret?{Authorization:'Bearer '+secret}:{})}});
    if(!enabled) { assert.equal((await get(shared,token)).status,404);continue; }
    for (const other of [key,monitor,random(),undefined]) assert.equal((await get(shared,other,true)).status,401);
    assert.equal((await get(shared+'&view='+token)).status,401);
    for(const [path,privateKey] of [['/api/overview',key],['/metrics',monitor]]) {
      assert.equal((await get(path,token)).status,401);
      assert.equal((await get(path,privateKey,true)).status,404);
    }
    for(const suffix of ['','?days=2','?days=000','?days=1&days=7','?days=1&key=a']) {
      assert.equal((await get('/api/shared-overview'+suffix,token,true)).status,400);
    }
    for(const days of [0,1,7,30,90,365]) {
      const r=await get('/api/shared-overview?days='+days,token,true);
      assert.equal(r.status,200);
      assert.equal(r.headers.get('cache-control'),'no-store');
      assert.equal(r.headers.get('referrer-policy'),'no-referrer');
      assert.match(r.headers.get('x-robots-tag'),/noindex/);
      assert.deepEqual(await r.json(),{days});
    }
  }
});

test('web entry removes fragment before loading and keeps the link out of storage and markup',async t=>{
  const token=random();
  const base='https://recreated.ru/analytics/';
  const dom=new JSDOM(html,{url:base+'#view='+token,runScripts:'outside-only'});
  const {window:w}=dom;
  t.after(()=>w.close());
  const byId=id=>w.document.getElementById(id);
  const calls=[];
  w.fetch=async (url,options)=>{
    calls.push({url,options,href:w.location.href});
    if(options.headers.Authorization!=='Bearer '+token) return {status:401,ok:false};
    return {ok:true,status:200,json:async()=>({metrics:{},tables:{},days:30,alerts:[],
      generatedAt:'2026-12-01T12:00:00Z',from:'2026-11-02T00:00:00Z',sync:{status:'ok'}})};
  };
  w.eval(js);
  await flush();
  assert.equal(calls.length,1);
  assert.equal(calls[0].href,base);
  assert.equal(calls[0].url,'/analytics/api/shared-overview?days=30');
  assert.equal(calls[0].options.credentials,'omit');
  assert.equal(calls[0].options.redirect,'error');
  assert.equal(byId('dashboard').hidden,false);
  assert.equal(byId('admin-fields').hidden,true);
  assert.equal(w.document.documentElement.outerHTML.includes(token),false);
  assert.equal(w.history.state,null);
  assert.equal(w.sessionStorage.length+w.localStorage.length,0);
  byId('reload').click();await flush();
  assert.equal(calls.length,2);
  w.location.hash='view='+random();
  await new Promise(resolve=>w.addEventListener('hashchange',resolve,{once:true}));
  await flush();
  assert.equal(w.location.href,base);
  assert.equal(byId('dashboard').hidden,true);
  assert.equal(byId('content').childElementCount,0);
  assert.match(byId('auth-status').textContent,/недействительна/);
});

test('missing or malformed fragments and query strings never start a report',t=>{
  for(const suffix of ['', '#view=short', '?view='+random(), '#view='+random()+'&extra=1']) {
    const dom=new JSDOM(html,{url:'https://recreated.ru/analytics/'+suffix,runScripts:'outside-only'});
    t.after(()=>dom.window.close());
    let calls=0;
    dom.window.fetch=async()=>{calls++;return {status:401};};
    dom.window.eval(js);
    assert.equal(calls,0);
    assert.equal(dom.window.document.getElementById('dashboard').hidden,true);
    assert.equal(dom.window.document.getElementById('admin-fields').hidden,true);
    assert.equal(dom.window.location.href,'https://recreated.ru/analytics/');
  }
});

test('copy shares the current read link only after sign-in and clears feedback on sign-out',async t=>{
  const first=random(),second=random(),base='https://recreated.ru/analytics/';
  const dom=new JSDOM(html,{url:base+'#view='+first,runScripts:'outside-only'});
  const {window:w}=dom;
  t.after(()=>w.close());
  const copied=[];
  w.navigator.clipboard={writeText:async text=>{copied.push(text);}};
  w.fetch=async (url,options)=>[first,second].includes(options.headers.Authorization.slice(7))
    ? {ok:true,status:200,json:async()=>({metrics:{},tables:{},days:30,alerts:[],
        generatedAt:'2026-12-01T12:00:00Z',from:'2026-11-02T00:00:00Z',sync:{status:'ok'}})}
    : {ok:false,status:401};
  w.eval(js);
  const copy=w.document.getElementById('copy-link');
  const status=w.document.querySelector('.copy-status');
  copy.click();
  assert.equal(copied.length,0);
  await flush();
  copy.click();await flush();
  assert.deepEqual(copied,[base+'#view='+first]);
  assert.match(status.textContent,/скопирована/);
  assert.equal(w.location.href,base);
  assert.equal(w.document.documentElement.outerHTML.includes(first),false);
  const change=async key=>{
    w.location.hash='view='+key;
    await new Promise(resolve=>w.addEventListener('hashchange',resolve,{once:true}));
    await flush();
  };
  await change(second);
  assert.equal(status.textContent,'');
  copy.click();await flush();
  assert.equal(copied[1],base+'#view='+second);
  await change(random());
  copy.click();await flush();
  assert.equal(copied.length,2);
  await change(first);
  w.navigator.clipboard.writeText=async()=>{throw new Error('denied');};
  copy.click();await flush();
  assert.match(status.textContent,/не разрешил/);
  assert.equal(w.document.documentElement.outerHTML.includes(first),false);
  w.document.getElementById('leave').click();
  copy.click();await flush();
  assert.equal(status.textContent,'');
  assert.equal(w.sessionStorage.length+w.localStorage.length,0);
});

test('the local administrator interface offers no link sharing',t=>{
  const dom=new JSDOM(html,{url:'http://127.0.0.1:8787/',runScripts:'outside-only'});
  t.after(()=>dom.window.close());
  dom.window.eval(js);
  assert.equal(dom.window.document.getElementById('copy-link'),null);
});
