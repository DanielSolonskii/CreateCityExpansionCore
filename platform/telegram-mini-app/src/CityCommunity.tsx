import {lazy, Suspense, useEffect, useRef, useState} from 'react';
import {ArrowRight, BriefcaseBusiness, Building2, Landmark, MapPinned, Megaphone, Send} from 'lucide-react';
import type {Personal} from './personalApi';
import {mayorApi, message, type Bulletin, type ListedCity} from './mayorApi';
import FullscreenAtlas from './FullscreenAtlas';
const OfficePanel=lazy(()=>import('./OfficePanel'));

export function when(value:number|string|null|undefined) {
  if (!value) return 'Нет данных';
  return new Date(value).toLocaleString('ru-RU',{day:'numeric',month:'short',hour:'2-digit',minute:'2-digit'});
}

export function Announcements({city,proof,revision=0}:{city:string;proof:string;revision?:number|string}) {
  const [loaded,setLoaded]=useState<{city:string;proof:string;rows:Bulletin[]}|null>(null);
  const rows=loaded?.city===city && loaded.proof===proof ? loaded.rows : null;
  const [error,setError]=useState('');
  const [attempt,retry]=useState(0);
  useEffect(()=>{
    const controller=new AbortController();
    setError('');
    void mayorApi(proof).announcements(city,controller.signal).then(result=>{
      if(!controller.signal.aborted)setLoaded({city,proof,rows:result});
    }).catch(e=>{
      if(controller.signal.aborted)return;
      setLoaded(null);
      setError(message(e));
    });
    return ()=>controller.abort();
  },[proof,city,revision,attempt]);
  return <>
    {error && <div className="error" role="alert">{error}<button onClick={()=>retry(a=>a+1)}>Повторить</button></div>}
    {!error && !rows && <p className="muted" role="status">Загружаем объявления…</p>}
    {rows?.length===0 && <p className="muted">Объявлений пока нет.</p>}
    {rows?.map((row,i)=><div key={row.at+'-'+i} className="bulletin">
      <small>{row.author} · {when(row.at)}</small>
      <p className="article-body">{row.text}</p>
    </div>)}
  </>;
}

function JoinCity({proof}:{proof:string}) {
  const [cities,setCities]=useState<ListedCity[]|null>(null);
  const [selected,setSelected]=useState('');
  const [note,setNote]=useState('');
  const [error,setError]=useState('');
  const [success,setSuccess]=useState('');
  const [busy,setBusy]=useState(false);
  const [attempt,retry]=useState(0);
  const pending=useRef<AbortController|null>(null);
  useEffect(()=>{
    const controller=new AbortController();
    void mayorApi(proof).cities(controller.signal).then(result=>{
      if (!controller.signal.aborted) {setCities(result); setError('');}
    }).catch(e=>{if(!controller.signal.aborted)setError(message(e));});
    return ()=>{controller.abort(); pending.current?.abort();};
  },[proof,attempt]);
  const city=cities?.find(c=>c.id===selected);
  async function apply() {
    if(!city || city.applied || pending.current || !note.trim()) return;
    const controller=new AbortController();
    pending.current=controller;
    setBusy(true); setError(''); setSuccess('');
    try {
      await mayorApi(proof).apply(city.id,note.trim(),controller.signal);
      if(controller.signal.aborted) return;
      setSuccess('Заявка отправлена в город «'+city.name+'».');
      setCities(rows=>rows?.map(c=>c.id===city.id ? {...c,applied:true} : c) ?? null);
      setSelected(''); setNote('');
    } catch (e) {
      if(!controller.signal.aborted) setError(message(e));
    } finally {pending.current=null; setBusy(false);}
  }
  return <section className="panel city-form">
    <h3><Building2 size={20}/> Вступить в город</h3>
    <p className="muted">Вы пока не состоите в городе. Выберите город и напишите мэру, чем хотите заниматься.</p>
    {error && <div className="error" role="alert">{error}<button onClick={()=>retry(a=>a+1)}>Обновить список</button></div>}
    {success && <p className="positive" role="status">{success}</p>}
    {!cities && !error && <p role="status">Ищем города…</p>}
    {cities?.length===0 && <p className="muted">Города для вступления пока недоступны.</p>}
    {cities?.map(c=>c.applied && <small key={c.id}>{c.name} · заявка отправлена</small>)}
    {cities?.some(c=>!c.applied) && <>
      <label>Город<select disabled={busy} value={selected} onChange={e=>{setSelected(e.target.value); setError(''); setSuccess('');}}>
        <option value="">Выберите город</option>
        {cities.filter(c=>!c.applied).map(c=><option key={c.id} value={c.id}>{c.name}</option>)}
      </select></label>
      {city && !city.applied && <>
        <label>Сообщение мэру<textarea disabled={busy} maxLength={160} rows={3} value={note} onChange={e=>setNote(e.target.value.replace(/[\r\n\t]+/g,' '))}/></label>
        <small>{note.length} / 160</small>
        <button className="city-primary" disabled={busy || !note.trim()} onClick={()=>void apply()}><Send size={17}/>{busy?'Отправляем…':'Подать заявку'}</button>
      </>}
    </>}
  </section>;
}

type CityProps={proof:string;data:Personal;roles:Record<string,string>;openMayor?:(id:string)=>void};
export function CityCommunity({proof,data,roles,openMayor}:CityProps) {
  const [mapId,setMapId]=useState<string|null>(null);
  const [newsId,setNewsId]=useState<string|null>(null);
  const [officeId,setOfficeId]=useState<string|null>(null);
  return <>
    <h2>Мои города</h2>
    {data.cityState!=='CURRENT' && <div className="notice">
      {data.cityState==='STALE'?'Сохранённые данные города могут быть устаревшими.':'Ожидаем данные города от сервера.'}
      {data.cityObservedAt && ' Обновлено '+when(data.cityObservedAt)}
    </div>}
    {!data.cities.some(c=>c.role!=='OPERATOR_MANAGER') && data.cityState==='CURRENT' && <JoinCity proof={proof}/>}
    {data.cities.map((c,i)=><section className="panel city-panel" key={c.id||i}>
      <div className="city-sky">
        <span className="eyebrow"><Building2 size={15}/>{roles[c.role]??c.role}</span>
        <h2>{c.name}</h2>
        <small>Уровень {c.level} · Участков {c.plots} · {c.blocks.toLocaleString('ru-RU')} блоков²</small>
      </div>
      {c.id && <>
        {c.role==='OWNER' && openMayor && <button className="city-primary" onClick={()=>openMayor(c.id)}>
          <Landmark size={18}/>Кабинет мэра<ArrowRight size={17}/>
        </button>}
        {['ADMIN','TREASURER','ENGINEER'].includes(c.role) && <>
          <button className="city-primary" aria-expanded={officeId===c.id} onClick={()=>setOfficeId(officeId===c.id?null:c.id)}>
            <BriefcaseBusiness size={18}/>Рабочий кабинет
          </button>
          {officeId===c.id && <Suspense fallback={<p role="status">Загружаем кабинет…</p>}>
            <OfficePanel key={c.id+c.role} city={c.id} role={c.role} proof={proof}/>
          </Suspense>}
        </>}
        <div className="city-tools">
          <button className="personal-action" aria-expanded={mapId===c.id} onClick={()=>setMapId(c.id)}>
            <MapPinned size={17}/>Показать на карте
          </button>
          {c.role!=='OPERATOR_MANAGER' && <button className="personal-action" aria-expanded={newsId===c.id} onClick={()=>setNewsId(newsId===c.id?null:c.id)}>
            <Megaphone size={17}/>Объявления
          </button>}
        </div>
        {c.role!=='OPERATOR_MANAGER' && newsId===c.id && <Announcements city={c.id} proof={proof} revision={data.cityObservedAt??0}/>}
        {mapId===c.id && <FullscreenAtlas id={c.id} name={c.name} proof={proof} onClose={()=>setMapId(null)}/>}
      </>}
      <h3>Участники · {c.members.length}</h3>
      {c.members.map((name,n)=><div className="player" key={n}><span className="avatar">{name.slice(0,2).toUpperCase()}</span>{name}</div>)}
    </section>)}
  </>;
}
