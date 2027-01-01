import {useEffect,useRef,useState} from 'react';
import {ShieldCheck,User,Building2,Inbox,Monitor,Bell} from 'lucide-react';
import {account,mutate,PersonalAccessError,validPreferences,type Personal} from './personalApi';
import './personal.css';
import {CityCommunity} from './CityCommunity';
import {DiscordLink} from './DiscordLink';

type Tab='profile'|'city'|'reports'|'devices'|'preferences';
type Change={device:string}|{field:keyof Personal['preferences'];enabled:boolean};
const tabs=[
  ['profile',User,'Профиль'],['city',Building2,'Мои города'],['reports',Inbox,'Репорты'],
  ['devices',Monitor,'Устройства'],['preferences',Bell,'Уведомления']
] as const;
const channels=[
  ['news','Новости и обновления'],['maintenance','Технические работы'],['reports','Статус игровых репортов']
] as const;
const time=(value:string|null)=>value && Number.isFinite(Date.parse(value))
  ? new Date(value).toLocaleString('ru-RU',{dateStyle:'medium',timeStyle:'short',timeZone:'Europe/Moscow'})+' МСК'
  : 'Пока нет данных';
const status:Record<string,string>={
  OPEN:'Получен',IN_PROGRESS:'В работе',CLOSED:'Закрыт',REJECTED:'Отклонён',
  OWNER:'Основатель',ADMIN:'Администратор',BUILDER:'Строитель',RESIDENT:'Житель',
  ENGINEER:'Инженер',TREASURER:'Казначей',OPERATOR_MANAGER:'Управляющий операторами'
};

export default function PersonalHub({proof,section,openMayor,revisionHint=0}:{
  proof:string;section?:"settings"|"city"|"reports";openMayor?:(id:string)=>void;revisionHint?:number
}){
  const [data,setData]=useState<Personal|null>(null);
  const [tab,setTab]=useState<Tab>(section==='settings'?'devices':section??'profile');
  const [error,setError]=useState(''),[busy,setBusy]=useState(false),[notice,setNotice]=useState('');
  const [confirm,setConfirm]=useState<string|null>(null),[revision,refresh]=useState(0);
  const read=useRef<AbortController|null>(null),write=useRef<AbortController|null>(null);

  useEffect(()=>{
    setData(null); setConfirm(null); setError(''); setNotice(''); setBusy(false);
    return ()=>{write.current?.abort();write.current=null;};
  },[proof]);

  useEffect(()=>{
    async function load(){
      if (write.current || read.current || document.visibilityState==='hidden') return;
      const controller=new AbortController();
      read.current=controller;
      try {
        const value=await account(proof,controller.signal);
        if (!controller.signal.aborted) {
          setData(value);
          setError('');
          setConfirm(id=>value.devices.some(d=>d.deviceId===id)?id:null);
        }
      } catch (e) {
        if (controller.signal.aborted) return;
        if (e instanceof PersonalAccessError) setData(null);
        setError(e instanceof Error?e.message:'Не удалось загрузить личный кабинет.');
        setConfirm(null); setNotice('');
      } finally {
        if (read.current===controller) read.current=null;
      }
    }
    void load();
    const timer=setInterval(load,45000);
    document.addEventListener('visibilitychange',load);
    return ()=>{
      read.current?.abort();read.current=null;
      clearInterval(timer);document.removeEventListener('visibilitychange',load);
    };
  },[proof,revision,revisionHint]);

  useEffect(()=>{
    function back(event:Event) {
      if (confirm) setConfirm(null);
      else if (!section && tab!=='profile') {setTab('profile');setNotice('');}
      else return;
      event.preventDefault();
    }
    window.addEventListener('personal-back',back);
    return ()=>window.removeEventListener('personal-back',back);
  },[confirm,section,tab]);

  async function change(action:Change) {
    if (write.current || !data || error) return;
    const controller=new AbortController();
    const signal=controller.signal;
    write.current=controller;
    read.current?.abort();read.current=null;
    setBusy(true);setNotice('');setConfirm(null);
    let submitted=false;
    try {
      if ('device' in action) {
        submitted=true;
        const result=await mutate(proof,'/devices/'+encodeURIComponent(action.device)+'/revoke',undefined,signal);
        if (signal.aborted) return;
        if (result?.revoked!==true) throw new Error();
        setData({...data,devices:data.devices.filter(d=>d.deviceId!==action.device)});
        setNotice('Доступ с устройства отозван.');
      } else {
        // This endpoint replaces all channels. Include changes made in the bot since the last poll.
        const latest=await account(proof,signal);
        if (signal.aborted) return;
        if (!validPreferences(latest.preferences)) throw new Error('Не удалось прочитать настройки уведомлений.');
        const {news,maintenance,reports}=latest.preferences;
        const next={news,maintenance,reports,[action.field]:action.enabled};
        submitted=true;
        const saved=await mutate(proof,'/preferences',next,signal);
        if (signal.aborted) return;
        if (!validPreferences(saved) || saved[action.field]!==action.enabled) throw new Error();
        setData({...latest,preferences:saved});
        setNotice('Настройки уведомлений сохранены.');
      }
    } catch (e) {
      if (signal.aborted) return;
      if (e instanceof PersonalAccessError) {
        setData(null);setError(e.message);
      } else if (submitted) {
        setError('Изменение могло сохраниться. Обновите данные и проверьте результат.');
      } else {
        setError(e instanceof Error?e.message:'Не удалось проверить настройки. Обновите данные.');
      }
    } finally {
      if (write.current===controller) {write.current=null;setBusy(false);}
    }
  }

  const unavailable=tab==='preferences' && data && !validPreferences(data.preferences);
  const problem=error || (unavailable?'Не удалось прочитать настройки уведомлений.':'');
  const disabled=busy || Boolean(error);
  return <section aria-label="Личный кабинет">
    {section==='settings' && <h2>Настройки</h2>}
    {(!section || section==='settings') && <div className="personal-tabs">
      {tabs.filter(([id])=>!section || id==='devices' || id==='preferences').map(([id,Icon,label])=>
        <button key={id} className={tab===id?'selected':''} aria-pressed={tab===id}
          onClick={()=>{setTab(id);setConfirm(null);setNotice('');}}>
          <Icon size={17}/>{label}
        </button>)}
    </div>}
    {problem && <div role="alert" className="error">{problem}
      <button disabled={busy} onClick={()=>refresh(r=>r+1)}>Обновить кабинет</button>
    </div>}
    {!data && !error && <p className="muted" role="status">Загружаем личный кабинет…</p>}
    {busy && <p className="muted" role="status">Сохраняем изменения…</p>}
    {notice && <p className="positive" role="status">{notice}</p>}
    {data && <div className="screen-enter" key={tab}>
      {tab==='profile' && <>
        <div className="panel">
          <h2>{data.username}</h2>
          <div className="binding"><ShieldCheck size={19}/>Telegram привязан · аккаунт активен</div>
          <p className="muted">Последняя сессия · {time(data.lastSeen)}</p>
          <h3>Обо мне</h3>
          <p className="article-body">{data.about||'Добавьте описание в профиле в игре.'}</p>
          {data.profileObservedAt && <small>Из игрового профиля · {time(data.profileObservedAt)}</small>}
        </div>
        <DiscordLink proof={proof}/>
      </>}
      {tab==='city' && <CityCommunity proof={proof} data={data} roles={status} openMayor={openMayor}/>}
      {tab==='reports' && <>
        <h2>Игровые репорты</h2>
        <p className="muted">Чтобы отправить репорт, введите в игре <code>/report</code> и опишите проблему.</p>
        {data.reports.length ? data.reports.map(r=><div className="panel" key={r.id}>
          <div className="row"><strong>#{r.id.slice(0,8)}</strong><span className="pill">{status[r.status]??'Статус недоступен'}</span></div>
          <p className="article-body">{r.text}</p>
          <small>{time(r.createdAt)}{r.updatedAt!==r.createdAt && ' · обновлено '+time(r.updatedAt)}</small>
        </div>) : <div className="panel">Игровых репортов пока нет.</div>}
      </>}
      {tab==='devices' && <>
        <h2>Мои устройства</h2>
        <p className="muted">После отзыва доступа для нового входа понадобится подтверждение. Запущенная игра продолжит работать.</p>
        {data.devices.length ? data.devices.map(d=><div className="panel" key={d.deviceId}>
          <h3><Monitor size={18}/> {d.label}</h3>
          <p className="muted">{d.state==='TRUSTED'?'Доверенное':'Ожидает подтверждения'} · до {time(d.expiresAt)}</p>
          {confirm===d.deviceId ? <div className="action-row"><span>Отозвать доступ?</span>
            <button disabled={disabled} onClick={()=>void change({device:d.deviceId})}>Да, отозвать</button>
            <button onClick={()=>setConfirm(null)}>Отмена</button>
          </div> : <button className="personal-action danger" disabled={disabled} onClick={()=>setConfirm(d.deviceId)}>Отозвать устройство</button>}
        </div>) : <div className="panel">Активных устройств нет.</div>}
      </>}
      {tab==='preferences' && !unavailable && <>
        <h2>Уведомления</h2>
        <p className="muted">Выберите, что получать в Telegram. Настройки общие с ботом.</p>
        <div className="panel">{channels.map(([key,label])=>
          <label className="preference" key={key}><span>{label}</span>
            <input type="checkbox" checked={data.preferences[key]} disabled={disabled}
              onChange={e=>void change({field:key,enabled:e.target.checked})}/>
          </label>)}
        </div>
        <p className="muted">Подтверждения входа и ответы поддержки придут в любом случае. Новости можно читать в приложении.</p>
      </>}
    </div>}
  </section>;
}
