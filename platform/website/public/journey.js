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

(() => {
  const panel = document.querySelector('.souvenir');
  const message = panel.querySelector('p');
  const invitation = 'https://recreated.ru/';
  const filename = 'RECREATED-ticket.png';
  let code;

  // This is a public invitation only. No account data, Telegram URL or city name goes into the QR.
  const city = document.getElementById('city-story');
  const loadInvitation = async () => {
    city.removeEventListener('click', loadInvitation);
    city.removeEventListener('demo-complete', loadInvitation);
    try {
      const { QrCode } = await import('./vendor/qrcodegen.js');
      code = QrCode.encodeText(invitation, QrCode.Ecc.MEDIUM);
    } catch {
      // The ticket also has a human-readable address.
    }
  };
  city.addEventListener('click', loadInvitation);
  city.addEventListener('demo-complete', loadInvitation);

  function ticket() {
    const canvas = document.createElement('canvas');
    canvas.width = 1500;
    canvas.height = 760;
    const g = canvas.getContext('2d');
    const paper = '#fff0d3';
    const ink = '#1e2426';
    g.fillStyle = '#111c23';
    g.fillRect(0, 0, canvas.width, canvas.height);
    g.fillStyle = paper;
    g.fillRect(50, 50, 1050, 660);
    g.fillStyle = '#ffae58';
    g.fillRect(1100, 50, 350, 660);

    const photo = document.querySelector('.panorama img');
    g.fillStyle = ink;
    g.fillRect(70, 70, 1010, 222);
    if (photo.naturalWidth) {
      const height = photo.naturalWidth * 222 / 1010;
      g.drawImage(photo, 0, (photo.naturalHeight - height) * .59,
        photo.naturalWidth, height, 70, 70, 1010, 222);
      const shade = g.createLinearGradient(70, 0, 980, 0);
      shade.addColorStop(0, '#101925ee');
      shade.addColorStop(.46, '#101925b8');
      shade.addColorStop(1, '#10192500');
      g.fillStyle = shade;
      g.fillRect(70, 70, 1010, 222);
    }
    g.fillStyle = '#ffba62';
    g.font = 'bold 28px monospace';
    g.fillText('RE:CREATED   /   MINECRAFT', 116, 135);
    g.fillStyle = paper;
    g.font = '100px Anton, Impact, sans-serif';
    g.fillText('BIG CITY LIFE', 112, 248, 525);

    g.fillStyle = ink;
    g.font = 'bold 28px monospace';
    g.fillText('ПРИГОРОДНЫЙ    /    ПЛАТФОРМА 02', 114, 364);
    g.fillRect(114, 391, 920, 2);
    g.font = '38px Arial';
    g.fillText('Северная  →', 114, 463);
    g.imageSmoothingEnabled = false;
    g.drawImage(document.querySelector('.ct-place canvas'), 92, 475, 184, 184);
    const name = document.querySelector('.ct-place .ct-name').textContent;
    let size = 94;
    do {
      g.font = 'bold ' + size-- + 'px Arial';
    } while (g.measureText(name).width > 735 && size > 23);
    g.textBaseline = 'middle';
    g.fillText(name, 285, 570, 735);
    g.textBaseline = 'alphabetic';

    g.textAlign = 'center';
    g.font = 'bold 28px monospace';
    g.fillText('ПРИГЛАШЕНИЕ', 1275, 151);
    g.font = 'bold 32px Arial';
    g.fillText('Поехали вместе!', 1275, 204);
    if (code) {
      const scale = Math.floor(269 / (code.size + 8));
      const side = (code.size + 8) * scale;
      const left = Math.round(1275 - side / 2);
      const top = Math.round(384 - side / 2);
      g.fillStyle = '#fff';
      g.fillRect(left, top, side, side);
      g.fillStyle = ink;
      for (let y = 0; y < code.size; y++) {
        for (let x = 0; x < code.size; x++) {
          if (code.getModule(x, y)) g.fillRect(left + (x + 4) * scale, top + (y + 4) * scale, scale, scale);
        }
      }
    } else {
      g.font = '164px Anton, Impact, sans-serif';
      g.fillText('02', 1275, 452);
    }
    g.font = 'bold 32px monospace';
    g.fillText('RECREATED.RU', 1275, 578);
    for (let x = 1153; x < 1397; x += 9) g.fillRect(x, 606, 2 + x % 7, 42);
    g.setLineDash([12, 10]);
    g.strokeStyle = ink;
    g.lineWidth = 3;
    g.beginPath();
    g.moveTo(1100, 50);
    g.lineTo(1100, 710);
    g.stroke();
    g.fillStyle = '#111c23';
    for (const [x, y] of [[50,380],[1450,380],[1100,50],[1100,710]]) {
      g.beginPath();
      g.arc(x, y, 22, 0, Math.PI * 2);
      g.fill();
    }
    return canvas;
  }

  function save() {
    // Keep the download in the click gesture even after previous installer downloads.
    try {
      const a = document.createElement('a');
      a.href = ticket().toDataURL('image/png');
      a.download = filename;
      a.click();
    } catch {
      message.textContent = 'Не удалось сохранить билет. Попробуй поделиться ссылкой.';
    }
  }

  panel.querySelector('#save-ticket').onclick = save;
  panel.querySelector('#share-ticket').onclick = async () => {
    message.textContent = '';
    try {
      if (navigator.canShare && navigator.share) {
        const image = await new Promise(resolve => ticket().toBlob(resolve, 'image/png'));
        if (image) {
          const files = [new File([image], filename, {type:'image/png'})];
          const payload = { files, text: 'Построим город вместе? RE:CREATED · ' + invitation };
          if (navigator.canShare(payload)) {
            await navigator.share(payload);
            return;
          }
        }
        await navigator.share({ title: 'RE:CREATED', url: invitation });
        return;
      }
      await navigator.clipboard.writeText(invitation);
      message.textContent = 'Ссылка скопирована. Сохрани билет, чтобы приложить его к сообщению.';
    } catch (error) {
      if (error.name !== 'AbortError') message.textContent = 'Сохрани билет и отправь его друзьям вместе со ссылкой recreated.ru.';
    }
  };
  document.querySelector('.ct-replay').addEventListener('click', () => { message.textContent = ''; });
})();
