import {useEffect,useState} from 'react';
import {ShieldCheck,User,Building2,Inbox,Monitor,Bell} from 'lucide-react';
import {account,mutate,type Personal} from './personalApi';
import './personal.css';
import {CityCommunity} from './CityCommunity';
import {DiscordLink} from './DiscordLink';
type Tab='profile'|'city'|'reports'|'devices'|'preferences';
const time=(value:string|null)=>value?new Date(value).toLocaleString('ru-RU'):'Пока нет данных';
const status:Record<string,string>={OPEN:'Открыто',IN_PROGRESS:'В работе',CLOSED:'Закрыто',REJECTED:'Отклонено',OWNER:'Основатель',ADMIN:'Администратор',BUILDER:'Строитель',RESIDENT:'Житель',ENGINEER:'Инженер',TREASURER:'Казначей',OPERATOR_MANAGER:'Управляющий операторами'};
export default function PersonalHub({proof,section,openMayor,revisionHint=0}:{
  proof:string;section?:"settings"|"city"|"reports";openMayor?:(id:string)=>void;revisionHint?:number
}){
  const [data,setData]=useState<Personal|null>(null),[tab,setTab]=useState<Tab>(section==='settings'?'devices':section??'profile'),[error,setError]=useState(''),[busy,setBusy]=useState(false),[confirm,setConfirm]=useState<string|null>(null),[revision,refresh]=useState(0);
  useEffect(()=>{let active=true;const abort=new AbortController();void account(proof,abort.signal).then(value=>{if(active){setData(value);setError('');}}).catch(e=>{if(active)setError(e.message);});const timer=setInterval(()=>refresh(r=>r+1),45000);return()=>{active=false;abort.abort();clearInterval(timer);};},[proof,revision,revisionHint]);

  async function change(path:string,body?:unknown){setBusy(true);setError('');try{await mutate(proof,path,body);setConfirm(null);refresh(r=>r+1);}catch(e){setError(e instanceof Error?e.message:'Действие не выполнено');}finally{setBusy(false);}}
  return <section aria-label="Личный кабинет">{section==='settings'&&<h2>Настройки</h2>}<div className="personal-tabs" hidden={section==="city"||section==="reports"}>{([['profile',User,'Профиль'],['city',Building2,'Мои города'],['reports',Inbox,'Игровые репорты'],['devices',Monitor,'Устройства'],['preferences',Bell,'Уведомления']] as const).filter(([id])=>section==='settings'?id==='devices'||id==='preferences':!section||id===section).map(([id,Icon,label])=><button key={id} className={tab===id?'selected':''} onClick={()=>{setTab(id);setConfirm(null);}}><Icon size={17}/>{label}</button>)}</div>
    {error&&<div role="alert" className="error">{error}<button disabled={busy} onClick={()=>refresh(r=>r+1)}>Повторить</button></div>}
    {!data?<p className="muted">Загружаем личный кабинет…</p>:<div className="screen-enter" key={tab}>
      {tab==='profile'&&<div className="panel"><h2>{data.username}</h2><p className="muted">Последнее посещение: {time(data.lastSeen)}</p><div className="binding"><ShieldCheck size={19}/>Telegram привязан · аккаунт активен</div><h3>Обо мне</h3><p className="article-body">{data.about||'Описание можно заполнить в игровом профиле CCEC.'}</p>{data.profileObservedAt&&<small>Из игрового профиля · {time(data.profileObservedAt)}</small>}</div>}
      {tab==='profile'&&<DiscordLink proof={proof}/>}
      {tab==='city'&&<CityCommunity proof={proof} data={data} roles={status} openMayor={openMayor}/>} 
      {tab==='reports'&&<><h2>Игровые репорты</h2><p className="muted">Создавайте обращения в игре: /report текст</p>{data.reports.length?data.reports.map(r=><div className="panel" key={r.id}><div className="row"><strong>#{r.id.slice(0,8)}</strong><span className="pill">{status[r.status]??r.status}</span></div><p className="article-body">{r.text}</p><small>{time(r.createdAt)} · обновлено {time(r.updatedAt)}</small></div>):<div className="panel">Игровых репортов пока нет.</div>}</>}
      {tab==='devices'&&<><h2>Доверенные устройства</h2><p className="muted">Отзыв запретит дальнейший вход с этого устройства. Уже запущенная игра не отключается.</p>{data.devices.length?data.devices.map(d=><div className="panel" key={d.deviceId}><h3><Monitor size={18}/> {d.label}</h3><p className="muted">{d.state==='TRUSTED'?'Доверенное':'Ожидает подтверждения'} · до {time(d.expiresAt)}</p>{confirm===d.deviceId?<div className="action-row"><span>Отозвать доступ?</span><button disabled={busy} onClick={()=>void change(`/devices/${d.deviceId}/revoke`)}>Да, отозвать</button><button disabled={busy} onClick={()=>setConfirm(null)}>Отмена</button></div>:<button className="personal-action danger" disabled={busy} onClick={()=>setConfirm(d.deviceId)}>Отозвать устройство</button>}</div>):<div className="panel">Активных устройств нет.</div>}</>}
      {tab==='preferences'&&<><h2>Уведомления</h2><p className="muted">Выберите, что получать в Telegram. Подтверждения регистрации и безопасности остаются доступны всегда.</p><div className="panel">{([['news','Новости и обновления'],['maintenance','Технические работы'],['reports','Ответы по обращениям']] as const).map(([key,label])=><label className="preference" key={key}><span>{label}</span><input type="checkbox" checked={data.preferences[key]} disabled={busy} onChange={e=>void change('/preferences',{...data.preferences,[key]:e.target.checked})}/></label>)}</div><p className="muted">Новости остаются доступны в приложении, даже если рассылка отключена.</p></>}
    </div>}
  </section>;
}
