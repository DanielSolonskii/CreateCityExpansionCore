import test from 'node:test';
import assert from 'node:assert/strict';
import {openStore} from '../store.mjs';
import {overview} from '../report.mjs';

test('legacy quality coexists with minute measurements, unavailable counters stay absent',async t=>{
  const db=await openStore({ANALYTICS_SQLITE:':memory:'});
  t.after(()=>db.close());
  const ts=Date.parse('2026-07-14T08:20:00Z');
  let id=0;
  const fact=(kind,detail,player='')=>({source:'game',id:String(++id),ts,player,owner:'',subject:'',kind,detail,
    amount:0,elapsed:0,version:''});
  await db.put([
    fact('SERVER_QUALITY','mspt.18'),fact('SERVER_PERF','200:18:21:30:4000:15:40:240:50'),
    fact('SERVER_LOAD','15:2:-1:-1:753:40:70:-1:-1'),fact('MAP_QUALITY','tiles.10:disk.6:wait.23','player'),
    fact('REGION_TIME','overworld:4:8:52:building:14:0','A'),
    fact('REGION_TIME','overworld:4:8:10:trade:0:1','B'),
    fact('REGION_TIME','overworld:4:8:4:other:0:1','C')
  ]);
  const {tables:r}=await overview(db,0,ts+10000);
  assert.equal(r.server[0].mspt,18);assert.equal(r.server[0].trains,15);
  assert.equal(r.server[0].sentPps,70);assert.equal(r.server[0].saveMs,null);
  assert.equal(r.server[0].blockEntityTickers,null);assert.equal(r.server[0].worldMiB,null);
  assert.equal(r.mapQuality[0].wait,23);
  assert.deepEqual(r.regions[0],{dimension:'overworld',x:4,z:8,seconds:66,players:3,placed:14,deaths:2,topic:'building'});
});
