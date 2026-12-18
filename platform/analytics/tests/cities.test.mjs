import test from 'node:test';
import assert from 'node:assert/strict';
import {openStore} from '../store.mjs';
import {overview} from '../report.mjs';

test('city D7 uses distinct mature entrants, excludes late joins and measures only known time',async t=>{
  const store=await openStore({ANALYTICS_SQLITE:':memory:'});
  t.after(()=>store.close());
  const day=86400000,now=Date.parse('2026-11-18T12:00:00Z'),start=now-day*12;
  let index=0;
  const row=(player,kind,ts,detail='',data={})=>({id:String(++index),source:'game',owner:'',subject:'city123',
    player,ts,kind,detail,amount:0,version:'',elapsed:0,...data});
  const session=(player,ts)=>row(player,'CLOSED',ts,'',{source:'session',amount:1500});
  await store.save('towns',{city123:'Ладога'});
  await store.put([
    session('a',start),session('a',start+7*day),session('b',start),session('c',now-day),session('d',start),
    row('a','ACTIVITY_WINDOW',start+300000,'200:50:30:20',{subject:'session'}),
    row('a','CITY_JOIN',start+380000),row('a','CITY_JOIN',start+420000),row('a','CITY_LEAVE',start+400000),
    row('b','CITY_JOIN',start+1000),row('c','CITY_JOIN',now-2000),row('d','CITY_JOIN',start+8*day),
    row('a','CITY_TIME',start+600000,'200'),row('b','CITY_TIME',start+600000,'100'),
    row('','CITY_STATE',now-1000,'3:21:82:9')
  ]);
  const {tables:r}=await overview(store,30,now);
  assert.deepEqual(r.cities[0],{city:'Ладога',players:2,activeSeconds:300,joins:5,leaves:1,
    projects:9,level:3,residents:21,plots:82,newPlayers:4,eligibleD7:2,returnedD7:1,net:4,
    meanActiveSeconds:150,retentionD7:50});
  assert.equal(r.milestones[0].medianActiveSeconds,200);
  assert.deepEqual(r.frequency,[{activeDays:1,players:3},{activeDays:2,players:1}]);
});
