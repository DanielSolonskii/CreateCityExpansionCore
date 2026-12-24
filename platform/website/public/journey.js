(() => {
 const hero=document.querySelector('#recreated-opening'), status=hero.querySelector('.departure span');
 let timer, request;
 const station=document.getElementById('station');
 const passengers=document.getElementById('passengers');
 const note=document.getElementById('roster-note');
 function renderRoster(data){
   const online=data?.state==='ONLINE' && Number.isSafeInteger(data.playersOnline) && data.playersOnline>=0;
   const count=online?data.playersOnline+(Number.isSafeInteger(data.playersMax)?' / '+data.playersMax:''):'—';
   const label=online?'Сервер онлайн':data?.state==='OFFLINE'?'Сервер офлайн':'Нет данных об онлайне';
   station.dataset.live=status.dataset.live=String(online);
   status.textContent=online?data.playersOnline+' в игре':data?.state==='OFFLINE'?'Офлайн':'Игроки';
   station.querySelector('.station-signal').textContent=label;
   document.getElementById('occupancy').textContent=count;
   const names=online && Array.isArray(data.names)
     ? [...new Set(data.names.filter(name => typeof name === 'string' && name.trim()))].slice(0, data.playersOnline)
     : [];
   const present=new Map(Array.from(passengers.children,li=>[li.textContent,li]));
   const keep=new Set(names);
   for(const [name,item] of present) if(!keep.has(name))item.remove();
   names.forEach((name,index)=>{
     let item=present.get(name);
     if(!item){
       item=document.createElement('li');
       item.textContent=name;
       item.dataset.initial=name[0].toUpperCase();
     }
     if(passengers.children[index]!==item)passengers.insertBefore(item,passengers.children[index]||null);
   });
   note.hidden=online && names.length>0 && names.length===data.playersOnline;
   note.textContent=!online?'Список появится, когда сервер снова передаст данные.':
     !data.playersOnline?'В мире пока тихо. Заходи первым!':'Доступны не все ники.';
 }
 async function refresh(){
   clearTimeout(timer);
   request?.abort();
   if(document.hidden){request=null;return;}
   const current=request=new AbortController();
   const timeout=setTimeout(()=>current.abort(),6500);
   try {
     const response=await fetch('/api/website/players',{signal:current.signal,cache:'no-store',credentials:'omit'});
     if(!response.ok)throw Error();
     const data=await response.json();
     if(current!==request)return;
     renderRoster(data);
   } catch {
     if(current===request)renderRoster(null);
   } finally {
     clearTimeout(timeout);
     if(current===request&&!document.hidden)timer=setTimeout(refresh,30000);
   }
 }
 document.addEventListener('visibilitychange',refresh);
 refresh();
})();
