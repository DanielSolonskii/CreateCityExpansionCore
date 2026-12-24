// All day boundaries are UTC. A session's observed duration is never extended to "now".
const DAY = 86400000, HOUR = 3600000;
const day = t => Math.floor(t/DAY)*DAY;
const date = t => new Date(t).toISOString().slice(0,10);
const ratio = (a,b) => b ? Math.round(a*1000/b)/10 : null;
const total = a => a.reduce((x,y)=>x+y,0);
const interests = 'building engineering production rail energy trade city logistics exploration mining farming social learning decor other'.split(' ');
const actions = 'BREAK PLACE CRAFT USE KILL DEATH MECHANISM RESOURCE'.split(' ');
function group(map,key,init) {
  if (!map.has(key)) map.set(key,init());
  return map.get(key);
}
const rows = map => Array.from(map.values());
const top = (a,key,n=200) => a.sort((x,y)=>y[key]-x[key]).slice(0,n);
const countUsers = ({users,...data}) => ({...data,players:users.size});
function bump(map,key,n=1) { map.set(key,(map.get(key)??0)+n); }
function split(s) { return s.split(':').map(Number); }
function labelled(s) {
  return Object.fromEntries(s.split(':').map(item=>{
    const i=item.indexOf('.');
    return [item.slice(0,i), Number(item.slice(i+1))];
  }));
}
// Weighted histograms avoid retaining one JS object per measurement.
function sample(map,n) {
  if (Number.isFinite(n) && n>=0) bump(map,n);
}
function quantile(map,q=.5) {
  if (!map.size) return null;
  let rank=Math.ceil(total([...map.values()])*q);
  for (const [value,n] of [...map].sort(([a],[b])=>a-b)) if ((rank-=n)<=0) return value;
  return null;
}
function timeline(ts) {
  return {day:date(ts),users:new Set(),sessions:0,onlineSeconds:0,coveredSeconds:null,
    activeSeconds:null,afkSeconds:null,passiveSeconds:null,unknownSeconds:null};
}
function addWindow(row,parts) {
  for (const [i,key] of ['activeSeconds','afkSeconds','passiveSeconds','unknownSeconds'].entries())
    row[key]=(row[key]??0)+parts[i];
  row.coveredSeconds=(row.coveredSeconds??0)+total(parts);
}
function performanceRow() {
  return {fps:new Map(),low:new Map(),p95:new Map(),p99:new Map(),ping:new Map(),heap:new Map(),
    stalls:null,stalls500:null,stalls1000:null,samples:0};
}

export async function overview(store,days,now=Date.now()) {
  if (!Number.isInteger(days)||days<0||days>3650) throw Error('Invalid period');
  const today=day(now), from=days?today-(days-1)*DAY:0, end=now+1;
  const sync=await store.state('sync');
  const towns=await store.state('towns')??{};
  const tables={}, alerts=[];
  const referrals=await store.state('referrals');
  if (Array.isArray(referrals)) {
    const sources=new Map();
    for (const row of referrals) {
      const ts=Date.parse(row.day);
      if (!(ts>=from && ts<end) || !/^[a-z0-9][a-z0-9_-]{0,47}$/.test(row.referral)) continue;
      const item=sources.get(row.referral)??{referral:row.referral,visits:0,started:0,confirmed:0};
      for (const field of ['visits','started','confirmed']) item[field]+=Number(row[field]);
      sources.set(row.referral,item);
    }
    tables.referrals=[...sources.values()].sort((a,b)=>b.confirmed-a.confirmed || b.visits-a.visits);
  }
  const metrics={dau:0,wau:0,mau:0,sessions:0,players:0,newPlayers:0,returning:0,reactivated:0,churned:0,
    attempts:0,joins:0,failures:0,abnormal:0,activeSeconds:null,afkSeconds:null,passiveSeconds:null,unknownSeconds:null,
    onlineSeconds:0,coveredSeconds:null,medianSessionSeconds:null};
  const profiles=new Map(), daily=new Map(), hours=new Map(), history=new Map(), lengths=new Map();
  const lifecycle=new Map(), exits=new Map(), byDay=new Map();
  const dailyAt=t=>group(daily,day(t),()=>timeline(t));
  const hourAt=t=>{
    const d=new Date(t), weekday=d.getUTCDay()||7, hour=d.getUTCHours();
    return group(hours,weekday*24+hour,()=>({weekday,hour,users:new Set(),activeSeconds:null}));
  };
  function record(r) {
    const row=group(history,r.source+':'+r.kind,()=>({source:r.source,type:r.kind,count:0,first:date(r.ts)}));
    row.count++; row.last=date(r.ts);
  }
  let latest=null;
  for await(const r of store.read('boot',0,end)) {
    latest=r;
    if(r.ts>=from) record(r);
  }
  const online=latest?.kind==='ONLINE' && now-latest.ts<90000?latest.amount:latest?.kind==='OFFLINE'?0:null;
  if(latest?.elapsed>0) alerts.push({level:'warning',message:'Сервер сообщил о потере событий с момента запуска: '+latest.elapsed+'.'});
  for await (const r of store.read('session',0,end)) {
    const stop=Math.min(end,r.ts+r.amount*1000);
    const p=group(profiles,r.player,()=>({first:r.ts,visits:new Set(),last:-Infinity,flags:new Set(),milestones:new Set(),seen:false}));
    p.visits.add(day(r.ts));
    if(r.ts>=from) {
      const life=group(lifecycle,date(r.ts),()=>({users:new Set(),sessions:0,gaps:new Map(),first:new Map()}));
      life.sessions++;life.users.add(r.player);
      if(p.last>=0) sample(life.gaps,Math.max(0,Math.round((r.ts-p.last)/1000)));
      else if(r.kind==='CLOSED')sample(life.first,r.amount);
      record(r); metrics.sessions++;
      dailyAt(r.ts).sessions++;
      if (r.kind==='CLOSED') sample(lengths,r.amount);
      if (r.ts-p.last>=14*DAY && p.last>=0) p.reactivated=true;
    }
    if(stop>=p.last){p.lastSession=r.id;p.closed=r.kind==='CLOSED';}
    p.last=Math.max(p.last,stop);
    if(stop<=from && r.ts<from) continue;
    p.seen=true;
    const start=Math.max(r.ts,from);
    dailyAt(start).users.add(r.player);
    for(let t=start;t<stop;) {
      const next=Math.min(stop, Math.floor(t/HOUR)*HOUR+HOUR);
      const d=dailyAt(t);
      d.users.add(r.player);
      hourAt(t).users.add(r.player);
      d.onlineSeconds+=(next-t)/1000;
      metrics.onlineSeconds+=(next-t)/1000;
      t=next;
    }
  }
  metrics.medianSessionSeconds=quantile(lengths);
  for(const p of profiles.values()) {
    if(p.last>today||p.visits.has(today))metrics.dau++;
    if(p.last>today-6*DAY||p.visits.has(today-6*DAY))metrics.wau++;
    if(p.last>today-29*DAY||p.visits.has(today-29*DAY))metrics.mau++;
    if (p.seen) {
      metrics.players++;
      if(p.first>=from)metrics.newPlayers++;else metrics.returning++;
      if(p.reactivated)metrics.reactivated++;
    }
    if(p.last<now-14*DAY && p.last+14*DAY>=from)metrics.churned++;
  }

  const attempts=new Map(), problems=new Map(), surveys=new Map(), stages=new Map();
  function problem(type,code) {
    group(problems,type+':'+code,()=>({type,code,count:0})).count++;
  }
  const attemptKey=(owner,id)=>owner+':'+id;
  for await (const r of store.read('launcher',from,end)) {
    record(r);
    if(r.kind.startsWith('SURVEY_')) {
      group(surveys,r.kind+':'+r.detail,()=>({question:r.kind,answer:r.detail,count:0})).count++;
      continue;
    }
    const a=group(attempts,attemptKey(r.owner,r.subject),()=>({steps:new Map(),config:new Map(),linked:new Set()}));
    if(r.kind==='LAUNCH_CLICK') { a.click=r.ts; a.version=r.version; }
    else if(r.kind==='GAME_BUILD')a.build=r.version;
    else if(r.kind==='LAUNCH_FAILED') {a.failed=true; problem(r.kind,r.detail);}
    else if(r.kind==='PROCESS_EXIT') {if(r.detail==='ABNORMAL'){a.abnormal=true; problem(r.kind,'ABNORMAL');}}
    else if(r.kind==='LAUNCH_CONFIG')a.config.set(r.detail,r.amount);
    else if(r.kind==='LAUNCH_STAGE'){
      a.steps.set(r.detail,r.amount);
      if(r.detail==='CRASH_REPORT')problem('LAUNCH_STAGE','CRASH_REPORT');
    }
    else if(['PROCESS_START','AUTH_READY','UPDATE_READY'].includes(r.kind))a.steps.set(r.kind,r.elapsed);
  }
  const mapQuality=new Map(), firstActive=new Map();
  const sessions=new Map(), activity=new Map(), categories=new Map(), firsts=new Map(), mods=new Map(),
    content=new Map(), regions=new Map(), cities=new Map(), economy=new Map(), goods=new Map(), wealth=new Map(),
    client=new Map(), server=new Map(), outcomes=new Map(), prices=new Map();
  const city = id=>group(cities,id,()=>({city:towns[id]??id.slice(0,10),users:new Set(),activeSeconds:null,joins:0,leaves:0,
    joined:new Set(),eligibleD7:0,returnedD7:0,projects:null,level:null,residents:null,plots:null}));
  let hasWindows=false;
  for await (const r of store.read('game',from,end)) {
    record(r);
    const {ts,player,kind,detail,subject}=r, p=profiles.get(player), d=date(ts);
    const session=(id=subject)=>group(sessions,id,()=>({active:0,player,fps:new Map(),flags:new Set()}));
    function milestone(step) {
      if(!p||p.first<from||p.first>ts||p.milestones.has(step))return;
      p.milestones.add(step);
      sample(group(firsts,step,()=>new Map()),Math.floor((ts-p.first)/1000));
      if(p.measured!=null)sample(group(firstActive,step,()=>new Map()),p.measured);
    }
    if(['CITY_JOIN','CITY_CREATED','FRIEND_ACCEPTED','CITY_PLOT_CLAIMED','PROJECT_ADDED'].includes(kind)) milestone(kind);
    if(p && day(p.first)===day(ts)) {
      if(['CITY_JOIN','CITY_CREATED'].includes(kind))p.flags.add('city');
      if(kind==='FRIEND_ACCEPTED')p.flags.add('friend');
      if(kind==='SESSION_REASON' && !['UNKNOWN','NORMAL','SERVER_STOP','QUIT'].includes(detail))p.flags.add('error');
    }
    switch(kind) {
      case 'CLIENT_CONTEXT': {
        const a=attempts.get(attemptKey(r.owner,detail));
        if (r.owner && a && a.click!=null && ts>=a.click-60000) {
          const s=session();
          if (s.player===player) a.linked.add(s);
        }
        break;
      }
      case 'MILESTONE': {
        const step='FIRST_'+(detail==='MACHINE'?'MECHANISM':detail);
        milestone(step); session().flags.add(step); break;
      }
      case 'ACTIVITY_WINDOW': {
        const parts=split(detail);
        if(parts.length!==4 || !parts.every(Number.isFinite))break;
        hasWindows=true;
        // The server only knows totals for each window. Split at UTC hour boundaries
        // proportionally, rounding cumulative sums to keep full windows lossless.
        const span=total(parts)*1000, start=ts-span;
        for(let t=Math.max(from,start);t<ts;) {
          const next=Math.min(ts,Math.floor(t/HOUR)*HOUR+HOUR);
          const chunk=parts.map(n=>Math.round(n*(next-start)/span)-Math.round(n*(t-start)/span));
          session().active+=chunk[0];
          if(p)p.measured=(p.measured??0)+chunk[0];
          addWindow(metrics,chunk);addWindow(dailyAt(t),chunk);
          const h=hourAt(t);h.activeSeconds=(h.activeSeconds??0)+chunk[0];
          t=next;
        }
        break;
      }
      case 'INTEREST_TIME':
        split(detail).forEach((value,i)=>{
          bump(categories,interests[i],value);
          if(value>0 && p?.closed && subject===p.lastSession && p.last<=now-14*DAY &&
              ts>=p.last-1800000 && ts<=p.last+2000) {
            const row=group(exits,interests[i],()=>({category:interests[i],seconds:0,users:new Set()}));
            row.seconds+=value; row.users.add(player);
          }
        }); break;
      case 'PLAYER_ACTIONS':
        split(detail).forEach((n,i)=>{
          if (!n)return;
          const action=actions[i];
          const row=group(activity,action,()=>({action,count:0,users:new Set()}));
          row.count+=n;row.users.add(player);
        });break;
      case 'MOD_USAGE':case 'CONTENT_USAGE': {
        const sep=detail.lastIndexOf(':'), id=detail.slice(0,sep), isMod=kind==='MOD_USAGE';
        const row=group(isMod?mods:content,id,()=>({[isMod?'mod':'item']:id,users:new Set(),actions:0}));
        row.users.add(player);row.actions+=Number(detail.slice(sep+1));break;
      }
      case 'REGION_TIME': {
        const [dimension,x,z,n,topic,placed,deaths]=detail.split(':');
        const cell=group(regions,[dimension,x,z].join(':'),()=>({dimension,x:+x,z:+z,seconds:0,users:new Set(),topics:new Map()}));
        if(topic){
          bump(cell.topics,topic,+n);
          cell.placed=(cell.placed??0)+Number(placed);
          cell.deaths=(cell.deaths??0)+Number(deaths);
        }
        cell.users.add(player);cell.seconds+=Number(n);break;
      }
      case 'CITY_STATE': {
        const c=city(subject);[c.level,c.residents,c.plots,c.projects=null]=split(detail); break;
      }
      case 'CITY_CREATED':case 'CITY_JOIN':case 'CITY_LEAVE':case 'CITY_TIME': {
        if (!subject) break;
        const c=city(subject);
        if((kind==='CITY_JOIN'||kind==='CITY_CREATED') && detail && session(detail).player===player)
          session(detail).flags.add('CITY');
        if(kind==='CITY_TIME'){c.activeSeconds=(c.activeSeconds??0)+Number(detail);c.users.add(player);}
        if(kind==='CITY_JOIN') {
          c.joins++;
          if(p && p.first>=from && p.first<=ts && !c.joined.has(player)) {
            c.joined.add(player);
            const d7=day(p.first)+7*DAY;
            if(ts<d7 && d7<today) {
              c.eligibleD7++;
              if(p.visits.has(d7))c.returnedD7++;
            }
          }
        }
        if(kind==='CITY_LEAVE')c.leaves++;
        break;
      }
      case 'TRADE': {
        const [side,num,cost,ns,path]=detail.split(':'), item=ns+':'+path;
        const row=group(economy,d,()=>({day:d,trades:0,turnover:0,buyers:new Set(),sellers:new Set()}));
        if(player) {
          (side==='BUY'?row.buyers:row.sellers).add(player);
          milestone('FIRST_TRADE');
        }
        if(side==='BUY') {
          const g=group(goods,item,()=>({item,trades:0,quantity:0,turnover:0}));
          row.trades++; row.turnover+=Number(cost);
          g.trades++;g.quantity+=Number(num);g.turnover+=Number(cost);
          sample(group(prices,item,()=>new Map()),Math.round(+cost*100/+num)/100);
          const itemDay=group(group(byDay,d,()=>new Map()),item,()=>({quantity:0,prices:new Map()}));
          itemDay.quantity+=Number(num);
          sample(itemDay.prices,Math.round(+cost*100/+num)/100);
        }
        break;
      }
      case 'ECONOMY_TOTALS':case 'MARKET_STATE':case 'WEALTH_DISTRIBUTION': {
        const row=group(wealth,d,()=>({day:d}));
        if(kind==='ECONOMY_TOTALS')[row.wallets,row.treasuries,row.companies]=split(detail);
        else if(kind==='WEALTH_DISTRIBUTION'){
          const [fundedWallets,median,mean,bps]=split(detail);
          if(fundedWallets>=20)Object.assign(row,{fundedWallets,median,mean,top10Percent:bps/100});
        }
        else [row.walletCount,row.treasuryCount,row.companyCount,row.activeOffers,row.pendingOrders,row.cityCount,row.plots]=split(detail);
        break;
      }
      case 'SESSION_REASON':case 'UI_ACTION':case 'PROJECT_ACTION':case 'ECONOMY_ACTION':case 'RAILWAY_ACTION':case 'UI_SURFACE':
        group(outcomes,kind+':'+detail,()=>({type:kind,code:detail,count:0})).count++;
        if(kind==='SESSION_REASON' && !['NORMAL','QUIT','SERVER_STOP','UNKNOWN'].includes(detail))problem(kind,detail);
        break;
      case 'MAP_QUALITY': {
        const v=labelled(detail);
        const row=group(mapQuality,d,()=>({day:d,tiles:0,disk:0,wait:null}));
        if(Number.isFinite(v.tiles))row.tiles+=v.tiles;
        if(Number.isFinite(v.disk))row.disk+=v.disk;
        if(Number.isFinite(v.wait))row.wait=Math.max(v.wait,row.wait??0);
        break;
      }
      case 'CLIENT_QUALITY':case 'CLIENT_PERF': {
        const c=group(client,d,performanceRow), v=labelled(detail);
        if(kind==='CLIENT_QUALITY') {
          sample(c.fps,v.fps); sample(c.p95,v.p95); sample(c.ping,v.ping);
          if(Number.isFinite(v.stalls))c.stalls=(c.stalls??0)+v.stalls;
          c.samples++;
          if(subject)sample(session().fps,v.fps);
        } else {
          sample(c.low,v.l);sample(c.p99,v.p);sample(c.heap,v.h);
          c.stalls500=(c.stalls500??0)+v.s;c.stalls1000=(c.stalls1000??0)+v.t;
        }
        break;
      }
      case 'SERVER_PERF':case 'SERVER_QUALITY':case 'SERVER_LOAD': {
        const hour=new Date(ts).toISOString().slice(0,13).replace('T',' ')+':00';
        const s=group(server,hour,()=>({hour}));
        const keys=kind==='SERVER_LOAD'
          ? ['trains','trackNetworks','blockEntityTickers','kineticNetworks','newChunks','receivedPps','sentPps','saveMs','worldMiB']
          : kind==='SERVER_PERF'?['tps','p50','p95','p99','heap','cpu','gc','chunks','entities']:['mspt'];
        const values=kind==='SERVER_QUALITY'?[labelled(detail).mspt]:split(detail);
        keys.forEach((key,i)=>sample(s[key]??=new Map(),key==='tps'?values[i]/10:values[i]));
        break;
      }
    }
  }
  const cohorts=new Map();
  for (const p of profiles.values()) {
    if(p.first<from)continue;
    const groups=['all',...p.flags];
    if(!p.flags.has('city')&&!p.flags.has('friend'))groups.push('solo');
    for(const n of [1,3,7,14,30]) {
      const target=day(p.first)+n*DAY;
      if(target>=today)continue;
      for(const cohort of groups){
        const c=group(cohorts,cohort+n,()=>({cohort,day:n,eligible:0,returned:0}));
        c.eligible++;
        if(p.visits.has(target))c.returned++;
      }
    }
  }

  const releases=new Map(), configs=new Map(), funnel=new Map();
  const base=()=>({attempts:0,joins:0,failures:0,abnormal:0,time:new Map(),fps:new Map()});
  for (const a of attempts.values()) {
    if(a.click==null)continue;
    metrics.attempts++;
    if(a.failed)metrics.failures++;
    if(a.abnormal)metrics.abnormal++;
    const linked=[...a.linked];
    if(linked.length)metrics.joins++;
    for(const [name,value] of a.steps)sample(group(stages,name,()=>new Map()),value);
    for(const step of ['AUTH_READY','UPDATE_READY','PROCESS_START'])if(a.steps.has(step))bump(funnel,step);
    const fps=new Map();
    if(linked.length) {
      const active=total(linked.map(s=>s.active));
      if(active>=600)bump(funnel,'ACTIVE_10');
      if(active>=1800)bump(funnel,'ACTIVE_30');
      if(linked.some(s=>s.flags.has('CITY')))bump(funnel,'CITY');
      if(linked.some(s=>s.flags.has('FIRST_MECHANISM')))bump(funnel,'MECHANISM');
      for(const s of linked)for(const [v,n] of s.fps)bump(fps,v,n);
    }
    const groups=[group(releases,'launcher:'+a.version,()=>({...base(),version:'Лаунчер '+a.version}))];
    if(a.build)groups.push(group(releases,'game:'+a.build,()=>({...base(),version:'Сборка '+a.build})));
    const medianFps=quantile(fps);
    for(const [setting,value] of a.config)
      groups.push(group(configs,setting+':'+value,()=>({...base(),setting,value})));
    for(const row of groups) {
      row.attempts++;
      if(linked.length)row.joins++;
      if(a.failed)row.failures++;
      if(a.abnormal)row.abnormal++;
      sample(row.time,a.steps.get('WORLD_READY'));
      sample(row.fps,medianFps);
    }
  }
  const stats=({time,fps,...row})=>({...row,medianMs:quantile(time),fps:quantile(fps)});
  tables.funnel=[{step:'LAUNCH_CLICK',count:metrics.attempts},
    ...['AUTH_READY','UPDATE_READY','PROCESS_START'].map(step=>({step,count:funnel.get(step)??0})),
    {step:'JOIN',count:metrics.joins},...['ACTIVE_10','ACTIVE_30','CITY','MECHANISM'].map(step=>({step,count:hasWindows?funnel.get(step)??0:null}))];
  tables.milestones=[...firsts].map(([step,m])=>({step,players:total([...m.values()]),medianSeconds:quantile(m),
    medianActiveSeconds:firstActive.has(step)?quantile(firstActive.get(step)):null}));
  tables.stages=[...stages].map(([stage,m])=>({stage,samples:total([...m.values()]),medianMs:quantile(m),p95Ms:quantile(m,.95)}));
  tables.mapQuality=rows(mapQuality);
  tables.releases=rows(releases).map(stats);
  tables.config=rows(configs).map(stats);
  tables.client=[...client].map(([day,c])=>({day,...Object.fromEntries(Object.entries(c).map(([k,v])=>[k,v instanceof Map?quantile(v):v]))}));
  tables.server=rows(server).slice(-168).map(s=>Object.fromEntries(Object.entries(s).map(([k,v])=>[k,v instanceof Map?quantile(v):v])));
  tables.retention=rows(cohorts).map(c=>({...c,percent:ratio(c.returned,c.eligible)}));
  const visitDays=new Map(),frequency=new Map();
  for(const d of daily.values())for(const player of d.users)bump(visitDays,player);
  for(const n of visitDays.values())bump(frequency,n);
  tables.frequency=[...frequency].map(([activeDays,players])=>({activeDays,players})).sort((a,b)=>a.activeDays-b.activeDays);
  tables.daily=rows(daily).map(countUsers).sort((a,b)=>a.day.localeCompare(b.day));
  tables.hours=rows(hours).map(countUsers);
  tables.interests=[...categories].map(([category,seconds])=>({category,seconds}));
  tables.actions=rows(activity).map(countUsers);
  tables.mods=top(rows(mods).map(countUsers),'actions');
  tables.content=top(rows(content).map(countUsers),'actions');
  tables.regions=top(rows(regions).filter(c=>c.users.size>=3).map(({topics,...cell})=>{
    const region=countUsers(cell);
    if(topics.size)region.topic=[...topics].sort((a,b)=>b[1]-a[1])[0][0];
    return region;
  }),'seconds',1000);
  tables.cities=top(rows(cities).map(({joined,...c})=>({...countUsers(c),newPlayers:joined.size,
    meanActiveSeconds:c.users.size?Math.round(c.activeSeconds/c.users.size):null,
    net:c.joins-c.leaves,retentionD7:ratio(c.returnedD7,c.eligibleD7)})),'activeSeconds');
  tables.economy=rows(economy).map(r=>({...r,buyers:r.buyers.size,sellers:r.sellers.size}));
  tables.lifecycle=[...lifecycle].map(([day,x])=>({day,sessionsPerPlayer:Math.round(100*x.sessions/x.users.size)/100,
    medianGapSeconds:quantile(x.gaps),medianFirstSessionSeconds:quantile(x.first)}));
  tables.exitActivity=rows(exits).map(countUsers);
  const basket=new Map();
  tables.prices=[];
  for(const row of tables.economy) {
    const observed=byDay.get(row.day)??new Map();
    for (const [item,itemDay] of observed) {
      const medianPrice=quantile(itemDay.prices);
      tables.prices.push({day:row.day,item,medianPrice,quantity:itemDay.quantity});
      if(row===tables.economy[0] && medianPrice>0)basket.set(item,{medianPrice,quantity:itemDay.quantity});
    }
    row.basketSize=basket.size;
    let reference=0,cost=0;
    for(const [item,base] of basket) {
      if(!observed.has(item)){cost=null;break;}
      reference+=base.quantity*base.medianPrice;
      cost+=base.quantity*quantile(observed.get(item).prices);
    }
    row.priceIndex=cost===null?null:ratio(cost,reference);
  }
  tables.prices=tables.prices.slice(-2000);
  tables.goods=top(rows(goods).map(r=>({...r,medianPrice:quantile(prices.get(r.item))})),'turnover');
  tables.wealth=rows(wealth);
  let previousBalance=null;
  for(const row of tables.wealth) {
    if(row.wallets==null) continue;
    const balance=row.wallets+row.treasuries+row.companies;
    row.change=previousBalance===null?null:balance-previousBalance;
    previousBalance=balance;
  }
  tables.surveys=rows(surveys);
  tables.outcomes=top(rows(outcomes),'count');
  tables.problems=top(rows(problems),'count');
  tables.history=rows(history);
  const stale=!sync?.watermark || sync.failed || now-sync.watermark>300000;
  const monitoring={dropped:latest?.elapsed??null};
  for (const n of [1,7]) {
    const compare=[0,7].map(offset=>{
      let eligible=0,returned=0;
      for (const p of profiles.values()) {
        const target=day(p.first)+n*DAY;
        if(target>=today-offset*DAY || target<today-(offset+7)*DAY)continue;
        eligible++;
        if(p.visits.has(target))returned++;
      }
      return {eligible,rate:ratio(returned,eligible)};
    });
    const [current,previous]=compare;
    monitoring['d'+n+'_percent']=current.rate;
    monitoring['d'+n+'_eligible']=current.eligible;
    monitoring['d'+n+'_drop_pp']=current.eligible>=30 && previous.eligible>=30? previous.rate-current.rate:null;
    if(current.eligible>=30 && previous.eligible>=30 && previous.rate-current.rate>=10)
      alerts.push({level:'warning',message:'D'+n+' за последние 7 завершённых дней снизился с '+previous.rate+
        '% до '+current.rate+'%. Размеры когорт: '+previous.eligible+' и '+current.eligible+'.'});
  }
  const recent=tables.releases.filter(r=>r.version.startsWith('Сборка ') && r.attempts>=30).slice(-2);
  if(recent.length===2) {
    const [prev,next]=recent;
    const delta=ratio(next.abnormal,next.attempts)-ratio(prev.abnormal,prev.attempts);
    if(delta>=3)alerts.push({level:'warning',message:next.version+' — доля нештатных завершений выше на '+
      delta.toFixed(1)+' п. п. по сравнению с '+prev.version+' ('+next.attempts+' попыток против '+prev.attempts+').'});
  }
  if(stale)alerts.push({level:'warning',message:'Нет свежей синхронизации с PostgreSQL. Отчёт может быть неполным.'});
  if(!hasWindows)alerts.push({level:'info',message:'За период нет замеров активности. Исторический онлайн включает время бездействия.'});
  if(metrics.attempts>=30 && metrics.abnormal/metrics.attempts>=.05)
    alerts.push({level:'warning',message:'Нештатные завершения процессов: '+metrics.abnormal+' из '+metrics.attempts+' попыток. Требуется проверка причин.'});
  const slow=tables.server.slice(-3);
  if(slow.length===3 && slow.every(s=>s.p95>50))
    alerts.push({level:'warning',message:'В последних трёх часовых сводках медиана p95 тика превысила 50 мс.'});
  return {generatedAt:new Date(now).toISOString(),from:from?new Date(from).toISOString():null,days,
    sync:{lastSuccess:sync?.lastSuccess??null,status:!sync?'syncing':stale?'error':'ok',rows:sync?.rows??0},
    online,alerts,metrics,tables,monitoring};
}
