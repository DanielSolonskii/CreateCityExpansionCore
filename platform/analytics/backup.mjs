// Run with a separate backup role via PGSERVICE / PGHOST / PGUSER / .pgpass.
// pg_dump reads all five source tables in one snapshot. Never restore over a live database.
import { createHash } from 'node:crypto';
import { spawn } from 'node:child_process';
import { createReadStream, createWriteStream } from 'node:fs';
import { mkdir, writeFile } from 'node:fs/promises';
import { join, resolve } from 'node:path';
import { pipeline } from 'node:stream/promises';
import { once } from 'node:events';

const tables=['telemetry_event','telemetry_session','launcher_telemetry_event','telemetry_batch','server_bridge_boot'];
const parent=process.argv[2];
if(!parent || !(process.env.PGDATABASE || process.env.PGSERVICE))throw Error('Specify PGDATABASE or PGSERVICE and a protected backup directory');
const dir=resolve(parent,'telemetry-'+new Date().toISOString().replaceAll(':','-'));
await mkdir(dir,{mode:0o700});
const file=join(dir,'history.dump');
const prog=name=>process.env.PG_BIN?join(process.env.PG_BIN,name):name;
const child=spawn(prog('pg_dump'),['-w','-Fc','--no-owner','--no-privileges',...tables.map(t=>'--table=public.'+t)],
  {stdio:['ignore','pipe','inherit'],windowsHide:true});
const [[code]]=await Promise.all([once(child,'close'),pipeline(child.stdout,createWriteStream(file,{flags:'wx',mode:0o600}))]);
if(code!==0) throw Error('pg_dump failed. Incomplete backup: '+dir);
const restore=spawn(prog('pg_restore'),['--list',file],{stdio:['ignore','pipe','inherit'],windowsHide:true});
let toc='';
restore.stdout.on('data',data=>{toc+=data;});
const [status]=await once(restore,'close');
if(status!==0 || !tables.every(t=>toc.includes('TABLE DATA public '+t+' '))) throw Error('Backup missing source tables');
const sha=createHash('sha256');
for await(const chunk of createReadStream(file)) sha.update(chunk);
await writeFile(join(dir,'SHA256SUMS'),sha.digest('hex')+'  history.dump\n',{flag:'wx',mode:0o600});
console.log('Archive and checksums:',dir);
