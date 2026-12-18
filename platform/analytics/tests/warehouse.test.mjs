import test from 'node:test';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { openStore, digest } from '../store.mjs';
import { mapper } from '../collector.mjs';
import { overview } from '../report.mjs';

// Explicit, disposable test host. Never write fixtures into the analytics database.
test('ClickHouse SQL, HTTP streaming, deduplication and replacing an in-progress session',
  {skip:!process.env.TEST_CLICKHOUSE_URL},async t=>{
  const env={CLICKHOUSE_URL:process.env.TEST_CLICKHOUSE_URL,
    CLICKHOUSE_USER:process.env.TEST_CLICKHOUSE_USER,CLICKHOUSE_PASSWORD:process.env.TEST_CLICKHOUSE_PASSWORD};
  const store=await openStore(env);
  t.after(()=>store.close());
  assert.equal(await store.count('session'),0,'Requires an empty disposable ClickHouse');
  const {map}=mapper('testing-'.repeat(5));
  const now=Date.now();
  const original=map('session',{id:randomUUID(),minecraft_uuid:randomUUID(),ts:new Date(now-300000),duration_seconds:30});
  const replacement={...original,kind:'CLOSED',amount:250};
  await store.put([original]);
  await new Promise(resolve=>setTimeout(resolve,10));
  await store.put([replacement,replacement]);
  assert.equal(await store.count('session'),1);
  assert.equal((await store.existing([replacement])).get(original.id),digest(replacement));
  await store.save('sync',{rows:1,watermark:now,lastSuccess:new Date(now).toISOString()});
  const result=await overview(store,0,now);
  assert.equal(result.metrics.onlineSeconds,250);
  assert.equal(result.sync.rows,1);
});
