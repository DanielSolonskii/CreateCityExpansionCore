import test from 'node:test';
import assert from 'node:assert/strict';
import pg from 'pg';
import { randomUUID } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import { openStore } from '../store.mjs';
import { sync } from '../collector.mjs';
import { overview } from '../report.mjs';

// Run against an isolated, empty schema. No application schema is on search_path.
test('PostgreSQL v9/v14: backfill, restart, duplicate avoidance, late checkpoint, drift and repair',
  {skip:!process.env.TEST_ANALYTICS_PG_URL},async t=>{
  const db=new pg.Client({connectionString:process.env.TEST_ANALYTICS_PG_URL});
  await db.connect();
  const schema='test_'+randomUUID().replaceAll('-','');
  await db.query('CREATE SCHEMA '+schema);
  t.after(async()=>{await db.query('DROP SCHEMA '+schema+' CASCADE');await db.end();});
  await db.query('SET search_path TO '+schema);
  await db.query('CREATE TABLE platform_infrastructure(id integer,schema_version integer);CREATE TABLE platform_user(id uuid PRIMARY KEY)');
  await db.query('CREATE TABLE registration_session(created_at timestamptz, state text)');
  for (const migration of ['V9__server_bridge_telemetry','V14__experience_telemetry','V26__website_referrals','V27__referral_visit_id'])
    await db.query(await readFile(new URL('../../backend/src/main/resources/db/migration/'+migration+'.sql',import.meta.url),'utf8'));
  const [user,player,boot,id,attempt]=Array.from({length:5},()=>randomUUID());
  await db.query("CREATE TABLE companion_snapshot(payload text)");
  const permissions=await readFile(new URL('../reader.sql',import.meta.url),'utf8');
  await db.query(permissions.replaceAll('public.',schema+'.').replace('SCHEMA public','SCHEMA '+schema)
    .replaceAll(':"reader"','CURRENT_USER'));
  await db.query('INSERT INTO platform_user VALUES ($1)',[user]);
  await db.query(`INSERT INTO referral_visit(referral) VALUES ('post'),('post'),('blog');
    INSERT INTO registration_session VALUES (now(),'PENDING','post'),(now(),'COMPLETED',NULL)`);
  await db.query(`INSERT INTO server_bridge_boot VALUES ($1,'main',now()-interval '1 hour',2,now(),now(),true,3600,$2,100,'test','test','test',0)`,[boot,player]);
  await db.query(`INSERT INTO telemetry_session VALUES($1,$2,$3,$4,now()-interval '20 minutes',NULL,300)`,[id,boot,user,player]);
  await db.query(`INSERT INTO launcher_telemetry_event VALUES ($1,$2,$3,$4,'LAUNCH_CLICK','OK',0,0,now()-interval '30 minutes',now(),'old','hash')`,[randomUUID(),user,randomUUID(),attempt]);
  function event(type,detail,subject=id) {
    return db.query(`INSERT INTO telemetry_event VALUES ($1,$2,$3,$4,$5,$6,$7,now()-interval '5 minutes',now(),0,'hash')`,
      [randomUUID(),boot,user,player,type,subject,detail]);
  }
  await event('CLIENT_CONTEXT',attempt);
  await event('SERVER_QUALITY','mspt.42',null);
  const store=await openStore({ANALYTICS_SQLITE:':memory:'});
  t.after(()=>store.close());
  const run=options=>sync(db,store,{secret:'s'.repeat(48),batch:2,...options});
  const first=await run({full:true});
  assert.equal(first.rows,5);
  assert.equal((await run()).full,false);
  assert.deepEqual((await run({verify:true})).changed,{boot:0,session:0,launcher:0,game:0});
  const old=await overview(store,0);
  assert.deepEqual(old.tables.referrals,[
    {referral:'post',visits:2,started:1,confirmed:0},
    {referral:'blog',visits:1,started:0,confirmed:0}
  ]);
  await db.query("UPDATE registration_session SET state='COMPLETED' WHERE referral='post'");
  await run();
  assert.equal((await overview(store,1)).tables.referrals[0].confirmed,1);
  assert.equal(old.metrics.joins,1);
  assert.equal(old.metrics.onlineSeconds,300);
  assert.equal(old.metrics.activeSeconds,null);
  assert.equal(old.tables.server[0].mspt,42);
  assert.equal(old.online,1);
  assert.ok(!JSON.stringify(old).includes(player));
  await db.query('UPDATE telemetry_session SET ended_at=now(),duration_seconds=1200 WHERE id=$1',[id]);
  await event('SESSION_END','');
  await event('ACTIVITY_WINDOW','200:50:30:20');
  await event('REGION_TIME','overworld:1:2:200');
  await event('CITY_JOIN',id,randomUUID());
  const put=store.put.bind(store);
  const before=await store.state('sync');
  store.put=async values=>{await put(values);throw Error('interrupted after write');};
  await assert.rejects(run(),/interrupted/);
  const failed=await store.state('sync');
  assert.equal(failed.watermark,before.watermark);
  assert.equal(failed.failed,true);
  assert.equal((await overview(store,30)).sync.status,'error');
  store.put=put;
  const updated=await run();
  assert.equal(updated.changed.session,0);
  assert.equal(updated.changed.game,4);
  assert.equal((await overview(store,30)).sync.status,'ok');
  assert.equal(updated.rows,9);
  const view=await overview(store,30);
  assert.equal(view.metrics.onlineSeconds,1200);
  assert.equal(view.metrics.activeSeconds,200);
  assert.equal(view.tables.funnel.find(row=>row.step==='CITY').count,1);
  assert.equal(view.tables.regions.length,0);
  const game=store.db.prepare("SELECT * FROM facts WHERE source='game'").all();
  for(const raw of [player,user,attempt,id])assert.ok(!JSON.stringify(game).includes(raw));
  store.db.exec("UPDATE facts SET detail='drift' WHERE kind='CITY_JOIN'");
  await assert.rejects(run({verify:true}),/mismatch/);
  assert.equal((await run({full:true})).changed.game,1);
  await run({verify:true});
  await assert.rejects(run({secret:'x'.repeat(48)}),/Wrong ANALYTICS_SALT/);
  assert.equal((await db.query('SELECT count(*) FROM telemetry_event')).rows[0].count,'6');
});
