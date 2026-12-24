import { createHmac } from 'node:crypto';
import { pathToFileURL } from 'node:url';
import { setTimeout as sleep } from 'node:timers/promises';
import pg from 'pg';
import { openStore, digest } from './store.mjs';

const zero = '00000000-0000-0000-0000-000000000000';
const queries = {
  session: ['SELECT id, minecraft_uuid, platform_user_id, started_at AS ts, duration_seconds, ended_at FROM telemetry_session',
    'started_at >= $1 OR ended_at >= $1 OR id IN (SELECT subject_id FROM telemetry_event WHERE received_at >= $1 AND type IN (\'SESSION_START\',\'SESSION_CHECKPOINT\',\'SESSION_END\'))'],
  launcher: ['SELECT id, platform_user_id, attempt_id, type, code, numeric_value, elapsed_ms, occurred_at AS ts, version FROM launcher_telemetry_event','received_at >= $1'],
  game: ['SELECT id, minecraft_uuid, platform_user_id, subject_id, type, detail, occurred_at AS ts, duration_seconds FROM telemetry_event','received_at >= $1'],
  boot: [`SELECT boot_id AS id, observed_at AS ts, online, dropped_events, ccec_version AS version,
    player_count FROM analytics_boot_status`, 'received_at >= $1']
};

export function mapper(secret) {
  if (!secret || secret.length < 32) throw Error('ANALYTICS_SALT requires at least 32 characters');
  const hash = (domain, value) => value ? createHmac('sha256',secret).update(domain+':'+value).digest('hex') : '';
  const sessionTypes = new Set(['SESSION_START','SESSION_END','SESSION_CHECKPOINT','SESSION_REASON','PLAYER_JOIN','PLAYER_LEAVE','CLIENT_CONTEXT',
    'CLIENT_QUALITY','CLIENT_PERF','UI_SURFACE','MAP_QUALITY','ACTIVITY_WINDOW','INTEREST_TIME','PLAYER_ACTIONS','MOD_USAGE','MILESTONE','CONTENT_USAGE']);
  function map(source, r) {
    const row = {source,id:hash(source,r.id),ts:r.ts.getTime(),player:r.minecraft_uuid===zero?'':hash('mc',r.minecraft_uuid),
      owner:hash('account',r.platform_user_id),subject:'',kind:r.type ?? '',detail:'',amount:0,elapsed:0,version:r.version ?? ''};
    switch(source) {
      case 'session':
        row.kind = r.ended_at ? 'CLOSED' : 'CHECKPOINT';
        row.amount = Number(r.duration_seconds);
        break;
      case 'game': {
        row.amount = Number(r.duration_seconds);
        row.subject = hash(sessionTypes.has(r.type)?'session':'object',r.subject_id);
        row.detail = r.type==='CLIENT_CONTEXT' ? hash('attempt',r.detail) : r.detail;
        if (r.type==='TRADE') { row.subject=''; row.owner=''; }
        if (['CITY_JOIN','CITY_CREATED'].includes(r.type)) row.detail=hash('session',r.detail);
        // Never export individual plot coordinates or link a map cell to a global player key.
        if (['CITY_PLOT_CLAIMED','CITY_PLOT_RELEASED'].includes(r.type)) row.detail='';
        if (r.type==='REGION_TIME') {
          row.subject=''; row.owner='';
          row.player=hash('cell:'+r.detail.split(':').slice(0,3).join(':'),r.minecraft_uuid);
          row.ts=Math.floor(row.ts/86400000)*86400000;
        }
        break;
      }
      case 'launcher':
        row.subject=hash('attempt',r.attempt_id);
        row.amount=Number(r.numeric_value);
        row.elapsed=Number(r.elapsed_ms);
        row.detail=r.code;
        break;
      case 'boot':
        row.kind=r.online?'ONLINE':'OFFLINE';
        row.amount=r.player_count;
        row.elapsed=Number(r.dropped_events);
        break;
    }
    return row;
  }
  return {map, fingerprint:hash('installation','analytics-v1')};
}

// Read-only repeatable snapshot. A failed transfer never advances the watermark.
// Each batch is compared by keyed ID and every normalized field, including corrections.
export async function sync(db, store, {secret,full=false,verify=false,batch=2048}={}) {
  if (!Number.isInteger(batch) || batch<1 || batch>2048) throw Error('Invalid batch size');
  const {map,fingerprint}=mapper(secret);
  const known=await store.state('identity');
  if (known && known!==fingerprint) throw Error('Wrong ANALYTICS_SALT for this warehouse');
  if (!known && !verify) await store.save('identity',fingerprint);
  const last=await store.state('sync');
  full ||= verify || !last?.watermark || Date.now()-Number(last.fullAt)>86400000;
  const counts={}, changed={};
  await db.query('BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY');
  try {
    const {rows:[{at}]}=await db.query('SELECT transaction_timestamp() AS at');
    for (const [source,[base,predicate]] of Object.entries(queries)) {
      counts[source]=0;
      changed[source]=0;
      const sql=base+(full?'':' WHERE '+predicate);
      await db.query('DECLARE events NO SCROLL CURSOR FOR '+sql,full?[]:[new Date(last.watermark-600000)]);
      for (;;) {
        const {rows}=await db.query('FETCH FORWARD '+Number(batch)+' FROM events');
        if (!rows.length) break;
        const values=rows.map(r=>map(source,r));
        counts[source]+=values.length;
        const prior=await store.existing(values);
        const diff=values.filter(r=>prior.get(r.id)!==digest(r));
        if (diff.length) {
          if (verify) throw Error('Verification mismatch in '+source);
          await store.put(diff);
          const after=await store.existing(diff);
          if (diff.some(r=>after.get(r.id)!==digest(r))) throw Error('Read-back mismatch in '+source);
          changed[source]+=diff.length;
        }
      }
      await db.query('CLOSE events');
      const total=await store.count(source);
      if (full && total!==counts[source]) throw Error('Unexpected extra records in '+source+'; preserved for review');
      counts[source]=total;
    }
    // Optional view projects only IDs and public town names from the companion snapshot.
    // Never read the underlying profile/member list with the collector role.
    const {rows:[{available}]}=await db.query("SELECT to_regclass('analytics_city_names') IS NOT NULL AS available");
    const towns={};
    if(available)for(const {id,name} of (await db.query('SELECT id,name FROM analytics_city_names LIMIT 10000')).rows) {
      if(typeof name==='string' && name.trim() && name.length<=96) {
        const key=map('game',{id,subject_id:id,type:'CITY_JOIN',ts:at,duration_seconds:0,detail:''}).subject;
        towns[key]=name;
      }
    }
    const {rows:[{enabled}]}=await db.query(
      "SELECT to_regclass('analytics_referrals') IS NOT NULL AS enabled");
    const referrals=enabled ? (await db.query(
      "SELECT referral, to_char(day,'YYYY-MM-DD') AS day, visits, started, confirmed FROM analytics_referrals"
    )).rows : null;
    await db.query('COMMIT');
    const result={full,counts,changed,rows:Object.values(counts).reduce((a,b)=>a+b,0),
      watermark:at.getTime(),fullAt:full?at.getTime():last.fullAt,lastSuccess:new Date().toISOString()};
    if (!verify) {
      if(available)await store.save('towns',towns);
      if(enabled || await store.state('referrals') != null)await store.save('referrals',referrals);
      await store.save('sync',result);
    }
    return result;
  } catch(e) {
    await db.query('ROLLBACK').catch(()=>{});
    if(!verify)await store.save('sync',{...last,failed:true}).catch(()=>{});
    throw e;
  }
}

export async function collect(options={}) {
  if (!process.env.ANALYTICS_PG_URL) throw Error('Missing ANALYTICS_PG_URL');
  const db=new pg.Client({connectionString:process.env.ANALYTICS_PG_URL,application_name:'recreated-analytics',
    connectionTimeoutMillis:10000,statement_timeout:120000});
  const store=await openStore();
  try {
    await db.connect();
    // Connection-scoped, automatically released on process exit. Never block game writers.
    const {rows:[{locked}]}=await db.query('SELECT pg_try_advisory_lock(724632192) AS locked');
    if (!locked) throw Error('Another collector is running');
    return await sync(db,store,{secret:process.env.ANALYTICS_SALT,...options});
  } finally { await db.end(); store.close(); }
}

if (process.argv[1] && import.meta.url===pathToFileURL(process.argv[1]).href) {
  const verify=process.argv.includes('--verify');
  const full=process.argv.includes('--full');
  do {
    try { console.log(JSON.stringify(await collect({verify,full}))); }
    catch (e) {
      console.error('Collection failed',e.code ?? e.name, /mismatch|preserved|ANALYTICS_SALT|collector is running/.test(e.message)?e.message:'');
      if (verify || full) process.exitCode=1;
    }
    if (!verify && !full) await sleep(60000);
  } while (!verify && !full);
}
