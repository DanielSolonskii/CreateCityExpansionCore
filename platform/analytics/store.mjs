import { createHash } from 'node:crypto';
import { mkdirSync } from 'node:fs';
import { dirname } from 'node:path';
import { createInterface } from 'node:readline';
import { Readable } from 'node:stream';

const fields = 'source,id,ts,player,owner,subject,kind,detail,amount,elapsed,version';
const columns = fields.split(',');
export function digest(row) {
  return createHash('sha256').update(JSON.stringify(columns.map(c => String(row[c])))).digest('hex');
}
function spec(source, from, until) {
  if (!['session','game','launcher','boot'].includes(source) || ![from, until].every(Number.isSafeInteger)) throw Error('Bad range');
  return "source='" + source + "' AND ts >= " + from + " AND ts < " + until;
}

class Local {
  async init(path,readOnly) {
    const { DatabaseSync } = await import('node:sqlite');
    mkdirSync(dirname(path), {recursive:true, mode:0o700});
    this.db = new DatabaseSync(path,{readOnly});
    if(readOnly)return this;
    this.db.exec(`PRAGMA journal_mode=WAL; PRAGMA busy_timeout=10000;
      CREATE TABLE IF NOT EXISTS facts (
        source TEXT, id TEXT, ts INTEGER, player TEXT, owner TEXT, subject TEXT, kind TEXT,
        detail TEXT, amount INTEGER, elapsed INTEGER, version TEXT, PRIMARY KEY(source,id));
      CREATE INDEX IF NOT EXISTS fact_time ON facts(source,ts);
      CREATE TABLE IF NOT EXISTS states (name TEXT PRIMARY KEY, payload TEXT);`);
    return this;
  }
  async state(name) {
    return JSON.parse(this.db.prepare('SELECT payload FROM states WHERE name=?').get(name)?.payload ?? 'null');
  }
  async save(name, value) {
    this.db.prepare('INSERT OR REPLACE INTO states VALUES (?,?)').run(name,JSON.stringify(value));
  }
  async put(rows) {
    const insert = this.db.prepare('INSERT OR REPLACE INTO facts ('+fields+') VALUES (?,?,?,?,?,?,?,?,?,?,?)');
    this.db.exec('BEGIN IMMEDIATE');
    try {
      for (const row of rows) insert.run(...columns.map(c=>row[c]));
      this.db.exec('COMMIT');
    } catch (e) { this.db.exec('ROLLBACK'); throw e; }
  }
  async existing(rows) {
    const get = this.db.prepare('SELECT '+fields+' FROM facts WHERE source=? AND id=?');
    const found = new Map();
    for (const r of rows) {
      const row = get.get(r.source,r.id);
      if (row) found.set(row.id,digest(row));
    }
    return found;
  }
  async count(source) {
    return this.db.prepare('SELECT count(*) n FROM facts WHERE source=?').get(source).n;
  }
  async *read(source, from, until) {
    yield* this.db.prepare('SELECT '+fields+' FROM facts WHERE '+spec(source,from,until)+' ORDER BY ts').iterate();
  }
  close() { this.db.close(); }
}

class Warehouse {
  async init(env,readOnly) {
    this.url = new URL(env.CLICKHOUSE_URL);
    if (!env.CLICKHOUSE_PASSWORD || !env.CLICKHOUSE_USER) throw Error('ClickHouse credentials missing');
    this.headers = {'X-ClickHouse-User':env.CLICKHOUSE_USER,'X-ClickHouse-Key':env.CLICKHOUSE_PASSWORD};
    this.url.searchParams.set('database', 'analytics');
    this.url.searchParams.set('output_format_json_quote_64bit_integers','0');
    if(readOnly)return this;
    await this.exec(`CREATE TABLE IF NOT EXISTS facts (
      source LowCardinality(String), id String, ts Int64, player String, owner String,
      subject String, kind LowCardinality(String), detail String, amount Int64, elapsed Int64,
      version LowCardinality(String), revision UInt64
    ) ENGINE=ReplacingMergeTree(revision) ORDER BY (source,id)`);
    await this.exec(`CREATE TABLE IF NOT EXISTS states (name String,payload String,revision UInt64)
      ENGINE=ReplacingMergeTree(revision) ORDER BY name`);
    return this;
  }
  async request(body) {
    const response = await fetch(this.url, {method:'POST',headers:this.headers,body,
      signal:AbortSignal.timeout(180000),redirect:'error'});
    if (!response.ok) {
      await response.body?.cancel();
      throw Error('ClickHouse HTTP '+response.status);
    }
    return response;
  }
  async exec(sql) {
    const text = await (await this.request(sql)).text();
    if (text.trim()) throw Error('Unexpected ClickHouse response');
  }
  async *query(sql) {
    const res = await this.request(sql+' FORMAT JSONEachRow');
    const stream = Readable.fromWeb(res.body);
    const lines = createInterface({input:stream,crlfDelay:Infinity});
    try { for await (const line of lines) if (line) yield JSON.parse(line); }
    finally { lines.close(); stream.destroy(); }
  }
  async state(name) {
    if (!/^[a-z]+$/.test(name)) throw Error('Bad state');
    for await (const row of this.query("SELECT payload FROM states FINAL WHERE name='"+name+"'")) return JSON.parse(row.payload);
    return null;
  }
  async save(name,value) {
    await this.exec('INSERT INTO states FORMAT JSONEachRow\n'+JSON.stringify({name,payload:JSON.stringify(value),revision:Date.now()}));
  }
  async put(rows) {
    const revision = Date.now();
    await this.exec('INSERT INTO facts FORMAT JSONEachRow\n'+rows.map(row=>JSON.stringify({...row,revision})).join('\n'));
  }
  async existing(rows) {
    const ids = rows.map(r => {
      if (!/^[a-f0-9]{64}$/.test(r.id)) throw Error('Invalid internal id');
      return "'"+r.id+"'";
    });
    const sql = "SELECT "+fields+" FROM facts FINAL WHERE source='"+rows[0].source+"' AND id IN ("+ids.join(',')+")";
    const found = new Map();
    for await (const row of this.query(sql)) found.set(row.id,digest(row));
    return found;
  }
  async count(source) {
    for await (const row of this.query("SELECT count() AS n FROM facts FINAL WHERE source='"+source+"'")) return Number(row.n);
    throw Error('Missing ClickHouse count');
  }
  async *read(source, from, until) {
    yield* this.query('SELECT '+fields+' FROM facts FINAL WHERE '+spec(source,from,until)+
      ' ORDER BY ts SETTINGS max_bytes_before_external_sort=134217728');
  }
  close() {}
}

export async function openStore(env=process.env,readOnly=false) {
  if (env.CLICKHOUSE_URL) return new Warehouse().init(env,readOnly);
  if (!env.ANALYTICS_SQLITE) throw Error('Set CLICKHOUSE_URL or ANALYTICS_SQLITE explicitly');
  return new Local().init(env.ANALYTICS_SQLITE,readOnly);
}
