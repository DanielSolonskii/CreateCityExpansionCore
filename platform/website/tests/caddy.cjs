// Optional integration smoke. CADDY_BIN must point to a local Caddy v2 executable.
// Both listeners are ephemeral and restricted to loopback. No site or account traffic.
const assert = require('node:assert/strict');
const fs = require('node:fs/promises');
const http = require('node:http');
const { spawn } = require('node:child_process');
const { once } = require('node:events');
const { setTimeout: delay } = require('node:timers/promises');
const path = require('node:path');
const host = '127.0.0.1';

async function smoke() {
  const mock = http.createServer((req,res) => {
    res.setHeader('X-Preview-Route',req.url);
    res.end('ok');
  });
  const unused = http.createServer();
  mock.listen(0,host);
  await once(mock,'listening');
  let run;
  try {
    unused.listen(0,host);
    await once(unused,'listening');
    const address = 'http://'+host+':'+unused.address().port;
    unused.close();
    const source = await fs.readFile(path.join(__dirname,'../recreated.caddy'),'utf8');
    const main = source.split('www.recreated.ru {')[0];
    assert(main.startsWith('recreated.ru {'));
    const conf = '{\n admin off\n persist_config off\n}\n'+main.replace('recreated.ru {',address+' {\n bind '+host)
      .replaceAll('/srv/recreated-site/current','./public')
      .replaceAll(/127\.0\.0\.1:(8080|8787)/g,host+':'+mock.address().port);
    run = spawn(process.env.CADDY_BIN || 'caddy',['run','--config','-','--adapter','caddyfile'],{
      cwd:path.resolve(__dirname,'..'),windowsHide:true,stdio:['pipe','ignore','pipe']
    });
    let log = '';
    run.stderr.on('data',data=>{log+=data;});
    const started = once(run,'spawn');
    await started;
    run.stdin.end(conf);
    for(let i=0;i<80;i++) {
      if(run.exitCode!==null) throw Error(log);
      if(await fetch(address).then(r=>r.ok,()=>false)) break;
      await delay(50);
    }
    const get = (url,accept='text/html',method='GET') =>
      fetch(address+url,{headers:{Accept:accept},method,redirect:'manual',signal:AbortSignal.timeout(3000)});
    for(const url of ['/','/atlas.html','/guide.html','/news.html','/vestnik.html','/rules.html','/studio.html','/sitemap.xml','/robots.txt','/server-rules.md']) {
      const r=await get(url);
      assert.equal(r.status,200,url);
      assert(!r.headers.has('X-Preview-Route'));
      assert((await r.text()).length>40,url);
    }
    const missing = await get('/archived/links');
    assert.equal(missing.status,404);
    assert.match(await missing.text(),/Станция 404/);
    const photo = '/api/launcher/news/12345678-1000-4600-8800-100000000002/image';
    const cover = '/api/website/articles/a-12345678-1000-4600-8800-100000000002/image?v=7';
    for(const url of ['/api/launcher/news','/api/website/players','/api/website/cities','/api/website/gazette',photo,
      '/api/website/articles',cover,'/api/website/articles/rail/image?v=2']) {
      const r = await get(url);
      assert.equal(r.headers.get('X-Preview-Route'),url);
    }
    for(const [url,accept,method] of [['/missing.js','*/*'],['/api/launcher/news/not-a-post/image'],
      [photo+'/extra'],[photo,'image/png','POST'],['/api/mini-app/media/12345678-1000-4600-8800-100000000002'],
      ['/api/internal/game/city-application'],['/downloads/nope'],['/analytics/nope'],
      ['/api/internal/game/companion'],['/api/website/gazette/internal'],['/api/website/gazette','application/json','POST'],
      ['/api/website/articles/unknown/image'],['/api/newsroom/articles'],['/api/internal/newsroom/link'],
      ['/api/website/articles','application/json','POST'],[cover,'image/jpeg','PUT']]) {
      const r=await get(url,accept,method);
      assert(r.status>=400 && r.status<500,url+' unexpected status '+r.status);
      assert(!r.headers.has('X-Preview-Route'));
      assert.doesNotMatch(await r.text(),/Станция 404/);
    }
    console.log('Caddy passed. Public pages, sitemap, public photos, routing boundaries and 404 responses.');
  } finally {
    if(run?.pid && run.exitCode===null) run.kill();
    if(unused.listening) unused.close();
    mock.closeAllConnections();
    mock.close();
  }
}
smoke().catch(error=>{console.error(error);process.exitCode=1;});
