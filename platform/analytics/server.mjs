import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import { createHash, timingSafeEqual } from 'node:crypto';
import { pathToFileURL } from 'node:url';
import { Worker, isMainThread, parentPort, workerData } from 'node:worker_threads';
import { openStore } from './store.mjs';
import { overview } from './report.mjs';

const assets=new Map([['/','text/html; charset=utf-8'],['/analytics.js','text/javascript; charset=utf-8'],
  ['/analytics.css','text/css; charset=utf-8'],['/industrial-city.jpg','image/jpeg'],['/favicon.png','image/png']]);

function authorized(header,key) {
  if (!key || key.length<32 || !header) return false;
  const a=Buffer.from(header), b=Buffer.from('Bearer '+key);
  return a.length===b.length && timingSafeEqual(a,b);
}

export function prometheus(report) {
  const values={online:report.online, sync_ok:Number(report.sync.status==='ok'),
    last_sync_seconds:report.sync.lastSuccess?Date.parse(report.sync.lastSuccess)/1000:0,warehouse_rows:report.sync.rows,
    ...report.metrics,...report.monitoring};
  const server=report.tables.server.at(-1), clients=report.tables.client.at(-1);
  for (const [prefix,row] of [['server',server],['client',clients]]) {
    for(const [k,v] of Object.entries(row??{}))if(Number.isFinite(v))values[prefix+'_'+k]=v;
  }
  return Object.entries(values).filter(([,v])=>Number.isFinite(v)).map(([k,v])=>{
    const name='recreated_'+k.replace(/[A-Z]/g,c=>'_'+c.toLowerCase());
    return '# TYPE '+name+' gauge\n'+name+' '+v+'\n';
  }).join('');
}

// Single-flight per period. Analytics reads never run on the HTTP event loop.
export function reader() {
  const cache=new Map();
  let queue=Promise.resolve(), pending=0;
  return days=>{
    const old=cache.get(days);
    if(old && (!old.expires || old.expires>Date.now()))return old.value;
    if(pending>=4)throw Error('Report queue full');
    pending++;
    const entry={};
    const run=()=>new Promise((resolve,reject)=>{
      const job=new Worker(new URL(import.meta.url),{workerData:days,resourceLimits:{maxOldGenerationSizeMb:1024}});
      const timer=setTimeout(()=>{job.terminate();reject(Error('Report timeout'));},240000);
      job.once('message',resolve);
      job.once('error',reject);
      job.once('exit',code=>{clearTimeout(timer);if(code)reject(Error('Report failed'));});
    });
    entry.value=queue.then(run).then(value=>{entry.expires=Date.now()+60000;return value;},
      err=>{cache.delete(days);throw err;}).finally(()=>pending--);
    queue=entry.value.catch(()=>{});
    cache.set(days,entry);
    for(const [key,r] of cache)if(r.expires && (r.expires<Date.now() || cache.size>12))cache.delete(key);
    return entry.value;
  };
}

const linkDigest = value => createHash('sha256').update(value,'utf8').digest();
const linkPeriods = new Set(['0','1','7','30','90','365']);

export function app({key=process.env.ANALYTICS_ADMIN_KEY,monitor=process.env.METRICS_KEY,
  shareHash=process.env.ANALYTICS_LINK_SHA256,read=reader()}={}) {
  if(!key || key.length<32 || key===monitor) throw Error('Configure distinct, long analytics keys');
  if(shareHash && (!/^[a-f0-9]{64}$/.test(shareHash) ||
    [key,monitor].some(k=>k && linkDigest(k).toString('hex')===shareHash))) {
    throw Error('Expected a separate SHA-256 digest for analytics link access');
  }
  const expected=shareHash && Buffer.from(shareHash,'hex');
  return createServer(async(req,res)=>{
    res.setHeader('Cache-Control','no-store');
    res.setHeader('X-Content-Type-Options','nosniff');
    res.setHeader('Referrer-Policy','no-referrer');
    res.setHeader('X-Robots-Tag','noindex, nofollow, nosnippet');
    res.setHeader('Content-Security-Policy',"default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
    function send(code,body='',type='text/plain; charset=utf-8') {res.writeHead(code,{'Content-Type':type});res.end(body);}
    try {
      if(req.method!=='GET')return send(405);
      const url=new URL(req.url,'http://localhost'), path=url.pathname;
      if(assets.has(path))return send(200,await readFile(new URL('./public'+(path==='/'?'/index.html':path),import.meta.url)),assets.get(path));
      // The website proxy always replaces the scope header, regardless of client input.
      if(path==='/api/shared-overview'){
        if(!expected)return send(404);
        const token=/^Bearer ([a-f0-9]{64})$/.exec(req.headers.authorization??'')?.[1];
        if(!token || !timingSafeEqual(linkDigest(token),expected))return send(401);
        const days=url.searchParams.get('days');
        if(!linkPeriods.has(days) || url.searchParams.size!==1)return send(400);
        return send(200,JSON.stringify(await read(+days)),'application/json');
      }
      if(req.headers['x-analytics-scope']==='link')return send(404);
      if(path==='/metrics'){
        if(!authorized(req.headers.authorization,monitor))return send(401);
        return send(200,prometheus(await read(1)),'text/plain; version=0.0.4; charset=utf-8');
      }
      if(path!=='/api/overview')return send(404);
      if(!authorized(req.headers.authorization,key))return send(401);
      const period=url.searchParams.get('days')??'30';
      if(!/^\d{1,4}$/.test(period)||+period>3650)return send(400);
      send(200,JSON.stringify(await read(+period)),'application/json');
    }catch(e){console.error('Report unavailable',e.code??e.name);send(503);}
  });
}

if(!isMainThread) {
  const store=await openStore(process.env,true);
  try { parentPort.postMessage(await overview(store,workerData)); }
  finally { store.close(); }
} else if(process.argv[1] && import.meta.url===pathToFileURL(process.argv[1]).href) {
  app().listen(Number(process.env.PORT??8787),process.env.HOST??'127.0.0.1');
}
