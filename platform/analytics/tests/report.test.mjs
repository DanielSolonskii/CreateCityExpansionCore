import test from 'node:test';
import assert from 'node:assert/strict';
import { once } from 'node:events';
import { openStore } from '../store.mjs';
import { overview } from '../report.mjs';
import { app } from '../server.mjs';

const day=86400000,now=Date.parse('2026-10-30T12:00:00Z');
async function fixture(t) {
  const store=await openStore({ANALYTICS_SQLITE:':memory:'});
  t.after(()=>store.close());
  await store.save('sync',{watermark:now,rows:42,lastSuccess:new Date(now).toISOString()});
  let id=0;
  const fact=(kind,detail='',overrides={})=>({source:'game',id:String(++id),kind,detail,ts:now-day*16,player:'A',owner:'user',subject:'s',amount:0,elapsed:0,version:'v2',...overrides});
  const launch=(kind,code,extra)=>fact(kind,code,{source:'launcher',subject:'attempt',...extra});
  const session=(id,ts,player='A',amount=1800)=>fact('CLOSED','',{source:'session',player,ts,id,amount});
  return {store,fact,session,launch};
}

test('mature cohorts, UTC midnight, recorded session lengths, AFK and distinct attempts',async t=>{
  const {store,fact,session,launch}=await fixture(t);
  const ts=now-day*16;
  await store.put([
    session('s',ts),session('s2',ts+day),session('s3',now-2000000),
    session('b',now-day/2-30000,'B',30),session('c',now-60000,'C',40),
    launch('LAUNCH_CLICK','OK'),launch('GAME_BUILD','OK',{version:'alpha-1'}),
    launch('LAUNCH_STAGE','WORLD_READY',{amount:32000}),
    launch('LAUNCH_CONFIG','FAST_START',{amount:1}),
    launch('PROCESS_EXIT','ABNORMAL'),
    fact('CLIENT_CONTEXT','attempt'),fact('CITY_JOIN','s',{subject:'city'}),
    fact('ACTIVITY_WINDOW','120:50:100:30'),fact('INTEREST_TIME','120:0:0:0:0:0:0:0:0:0:0:0:0:0:0'),
    fact('MILESTONE','CRAFT',{ts:ts+10000}),
    fact('CLIENT_QUALITY','fps.100:p95.12:stalls.1:ping.-1'),
    fact('CLIENT_PERF','l.20:p.60:s.2:t.1:h.512:m.4096:f.12345'),
    fact('SERVER_PERF','199:15:40:50:1024:-1:120:402:120'),
    fact('SESSION_REASON','SERVER_STOP')
  ]);
  const {metrics:m,tables:r}=await overview(store,30,now);
  assert.equal(m.dau,2);assert.equal(m.wau,3);assert.equal(m.reactivated,1);
  assert.equal(m.attempts,1);assert.equal(m.joins,1);assert.equal(m.abnormal,1);
  assert.equal(m.activeSeconds,120);assert.equal(m.coveredSeconds,300);
  assert.equal(m.onlineSeconds,5470);
  assert.equal(r.retention.find(x=>x.day===1 && x.cohort==='city').percent,100);
  assert.equal(r.retention.find(x=>x.day===1 && x.cohort==='all').eligible,1);
  assert.ok(!r.retention.some(x=>x.day===30));
  assert.equal(r.milestones.find(x=>x.step==='FIRST_CRAFT').medianSeconds,10);
  assert.equal(r.releases[0].medianMs,32000);assert.equal(r.releases[0].fps,100);
  assert.equal(r.client[0].ping,null);assert.equal(r.client[0].low,20);
  assert.equal(r.server[0].cpu,null);assert.equal(r.server[0].tps,19.9);
  assert.equal(r.problems.length,1);
  assert.equal((await overview(store,1,now)).metrics.onlineSeconds,1840);
});

test('owner mismatch never links, protected cells and single counting of cargo turnover',async t=>{
  const {store,launch,fact}=await fixture(t);
  await store.put([launch('LAUNCH_CLICK','OK'),fact('CLIENT_CONTEXT','attempt',{owner:'other'}),
    ...['A','B','C'].map(player=>fact('REGION_TIME','overworld:3:4:50',{player})),
    fact('REGION_TIME','end:3:4:20'),fact('REGION_TIME','end:3:4:30'),
    fact('TRADE','BUY:2:100:create:shaft'),fact('TRADE','SELL:2:100:create:shaft'),
    fact('TRADE','BUY:2:110:create:shaft',{ts:now-day}),
    fact('ECONOMY_TOTALS','500:200:100'),fact('MARKET_STATE','2:3:4:5:6:7:8')]);
  const {tables:r,metrics:m}=await overview(store,30,now);
  assert.equal(m.joins,0);
  assert.deepEqual(r.regions,[{dimension:'overworld',x:3,z:4,seconds:150,players:3}]);
  assert.equal(r.goods[0].turnover,210);assert.equal(r.goods[0].quantity,4);
  assert.equal(r.economy[1].priceIndex,110);
  assert.equal(r.wealth[0].wallets,500);assert.equal(r.wealth[0].plots,8);
});

test('dashboard and monitoring credentials are not interchangeable, no public data',async t=>{
  const {store}=await fixture(t);
  const key='a'.repeat(48), monitor='m'.repeat(48);
  const server=app({key,monitor,read:n=>overview(store,n,now)}).listen(0,'127.0.0.1');
  t.after(()=>server.close()); await once(server,'listening');
  const get=(path,token)=>fetch('http://127.0.0.1:'+server.address().port+path,
    {headers:token?{Authorization:'Bearer '+token}:{}});
  assert.equal((await get('/')).status,200);
  assert.equal((await get('/api/overview?key='+key)).status,401);
  assert.equal((await get('/api/overview',monitor)).status,401);
  assert.equal((await get('/metrics',key)).status,401);
  assert.equal((await get('/api/overview?days=-1',key)).status,400);
  const res=await get('/api/overview?days=0',key);
  assert.equal(res.headers.get('cache-control'),'no-store');
  assert.equal((await res.json()).days,0);
  assert.match(await (await get('/metrics',monitor)).text(),/recreated_sync_ok 1/);
});
