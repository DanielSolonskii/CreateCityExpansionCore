import test from 'node:test';
import assert from 'node:assert/strict';
import { openStore } from '../store.mjs';
import { overview } from '../report.mjs';

test('UTC period clipping, linked reconnects, launcher and build both retained',async t=>{
  const db=await openStore({ANALYTICS_SQLITE:':memory:'});
  t.after(()=>db.close());
  const midnight=Date.parse('2026-11-18T00:00:00Z');
  let i=0;
  const row=(kind,detail,subject='s1',ts=midnight+60000,overrides={})=>({
    source:'game',id:String(++i),ts,player:'p',owner:'u',subject,kind,detail,amount:0,elapsed:0,version:'1.0',...overrides
  });
  await db.put([
    row('LAUNCH_CLICK','OK','a',midnight,{source:'launcher'}),
    row('GAME_BUILD','OK','a',midnight+100,{source:'launcher',version:'alpha-3'}),
    row('CLIENT_CONTEXT','a'),row('CLIENT_CONTEXT','a','s2',midnight+650000),
    row('MILESTONE','MACHINE'),
    row('ACTIVITY_WINDOW','300:0:0:0'),
    row('ACTIVITY_WINDOW','300:0:0:0','s1',midnight+360000),
    row('ACTIVITY_WINDOW','300:0:0:0','s2',midnight+950000),
    row('WEALTH_DISTRIBUTION','20:50:60:3300')
  ]);
  const report=await overview(db,1,midnight+3600000);
  assert.equal(report.metrics.activeSeconds,660);
  assert.equal(report.tables.daily[0].activeSeconds,660);
  assert.equal(report.tables.releases.length,2);
  assert.equal(report.tables.funnel.find(r=>r.step==='ACTIVE_10').count,1);
  assert.equal(report.tables.funnel.find(r=>r.step==='MECHANISM').count,1);
  assert.equal(report.tables.wealth[0].top10Percent,33);
  const all=await overview(db,0,midnight+3600000);
  assert.equal(all.metrics.activeSeconds,900);
  assert.equal(all.tables.daily[0].activeSeconds,240);
});
