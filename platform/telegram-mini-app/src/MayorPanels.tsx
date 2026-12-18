import {useState,type ReactNode} from 'react';
import {BadgeCheck, Check, ChevronDown, CircleDollarSign, Hammer, Handshake, Mail, MapPinned, Megaphone,
  Send, ShieldCheck, UserPlus, Vote as VoteIcon, type LucideIcon} from 'lucide-react';
import {Announcements,when} from './CityCommunity';
import FullscreenAtlas from './FullscreenAtlas';
import {outcome,type Alliance,type Application,type Decision,type Desk,type MayorView,
  type Member,type Preferences,type Project,type Section,type Vote} from './mayorApi';

const roles:Record<string,string>={OWNER:'Мэр',ADMIN:'Администратор',ENGINEER:'Инженер',BUILDER:'Строитель',
  TREASURER:'Казначей',RESIDENT:'Житель',OPERATOR_MANAGER:'Управляющий операторами'};
const assignable=['RESIDENT','BUILDER','ENGINEER','TREASURER','ADMIN'];
const projectStates:Record<string,string>={DRAFT:'Черновик',PENDING_FUNDING:'Ожидает финансирования',OPEN:'Приём заявок',
  BUILDING:'Строительство',REVIEW:'На проверке',REWORK:'На доработке',INDUSTRIAL_MINE:'Промышленная шахта',
  BOARD_OPEN:'Доска открыта',BOARD_PAUSED:'Доска приостановлена'};
const cr=(value?:number)=>typeof value==='number'?value.toLocaleString('ru-RU')+' CR':'—';
const validNote=(text:string)=>Boolean(text.trim()) && !/[§\u0000-\u001f]/.test(text);
const plural=(n:number,one:string,few:string,many:string)=>n+' '+(n%100>=11 && n%100<=14?many:n%10===1?one:n%10>=2 && n%10<=4?few:many);

type Controls={ask:(decision:Decision)=>void; locked:boolean};
type CardProps={icon:LucideIcon; title:string; subtitle:string; open?:boolean; id?:string; children?:ReactNode};
function Card({icon:Icon,title,subtitle,open,id,children}:CardProps) {
  const [expanded,setExpanded]=useState(Boolean(open));
  const content=<>
    <span className="task-icon"><Icon size={19}/></span>
    <span><small>{subtitle}</small><strong>{title}</strong></span>
  </>;
  return <section className={'task'+(expanded?' expanded':'')} id={id?'item-'+id:undefined}>
    {children ? <button className="task-head" aria-expanded={expanded} onClick={()=>setExpanded(!expanded)}>
      {content}<ChevronDown size={18}/></button> : <div className="task-head">{content}</div>}
    {expanded && children && <div className="task-content city-form">{children}</div>}
  </section>;
}

function ProjectCard({project:p,open,ask,locked}:{project:Project;open:boolean}&Controls) {
  const [id,select]=useState('');
  const [note,setNote]=useState('');
  const applicants=p.applicants??[];
  const candidate=applicants.find(a=>a.id===id);
  const state=projectStates[p.status]??p.status;
  const detail=p.description;
  const canAssign=p.canAssign===true && applicants.length>0;
  return <Card id={p.id} icon={Hammer} title={p.title} open={open}
    subtitle={applicants.length?'Городской проект · '+plural(applicants.length,'заявка','заявки','заявок'):state}>
    {detail && <p>{detail}</p>}
    <small>{state}{p.executor && ' · Исполнитель '+p.executor}{typeof p.reward==='number' && ' · '+cr(p.reward)}</small>
    {canAssign && <>
      <p>Кому поручить проект?</p>
      <div className="candidates">
        {applicants.map(a=><button type="button" disabled={locked} key={a.id} aria-pressed={candidate?.id===a.id}
          onClick={()=>select(a.id)}>
          <span aria-hidden="true" className="avatar">{a.name.slice(0,2).toUpperCase()}</span>{a.name}
          {candidate?.id===a.id && <Check size={16}/>}
        </button>)}
      </div>
      <small>Приёмка проекта и оплата проходят в игре.</small>
      <button className="city-primary" disabled={locked || !candidate} onClick={()=>candidate && ask({
        kind:'ASSIGN',args:{project:p.id,revision:p.revision,target:candidate.id},title:'Назначить исполнителя?',
        detail:p.title+' · '+candidate.name,submit:'Назначить',
      })}>{candidate?'Назначить '+candidate.name:'Выберите исполнителя'}</button>
    </>}
    {!canAssign && applicants.length>0 && <small>Кандидаты · {applicants.map(a=>a.name).join(', ')}</small>}
    {p.canReturn && <>
      <label>Что нужно доработать?<input type="text" maxLength={160} value={note} onChange={e=>setNote(e.target.value)}/></label>
      <button className="city-primary" disabled={locked || !validNote(note)} onClick={()=>ask({
        kind:'RETURN',args:{project:p.id,revision:p.revision,note:note.trim()},title:'Вернуть на доработку?',
        detail:p.title+' · '+note.trim(),submit:'Вернуть',
      })}>Вернуть на доработку</button>
    </>}
  </Card>;
}

export function ProjectSummary({project:p}:{project:Project}) {
  return <Card id={p.id} icon={Hammer} title={p.title} subtitle={projectStates[p.status]??p.status}>
    {p.description && <p>{p.description}</p>}
    <small>{p.executor?'Исполнитель · '+p.executor:'Исполнитель не указан'}</small>
    {typeof p.reward==='number' && <strong>Награда · {cr(p.reward)}</strong>}
  </Card>;
}

function ApplicationCard({row,open,ask,locked}:{row:Application;open:boolean}&Controls) {
  const decide=(yes:boolean)=>ask({
    kind:yes?'APPROVE_APPLICATION':'DECLINE_APPLICATION',args:{application:row.id},
    title:yes?'Одобрить заявку?':'Отклонить заявку?',detail:row.name,submit:yes?'Одобрить':'Отклонить',
  });
  return <Card icon={UserPlus} id={row.id} title={row.name} subtitle={'Заявка на вступление · '+when(row.at)} open={open}>
    <p>{row.text}</p>
    <div className="action-row">
      <button className="city-primary" disabled={locked} onClick={()=>decide(true)}>Одобрить</button>
      <button disabled={locked} onClick={()=>decide(false)}>Отклонить</button>
    </div>
  </Card>;
}

function VoteCard({row,open,ask,locked}:{row:Vote;open:boolean}&Controls) {
  const expired=row.expires<=Date.now();
  const decide=(yes:boolean)=>ask({
    kind:yes?'YES':'NO',args:{vote:row.id,alliance:row.alliance,revision:row.revision},
    title:yes?'Проголосовать за?':'Проголосовать против?',detail:row.title,submit:'Подтвердить голос',
  });
  return <Card icon={VoteIcon} id={row.id} title={row.title} subtitle={'Голосование · до '+when(row.expires)} open={open}>
    {expired ? <small>Голосование завершено</small> : <div className="action-row">
      <button className="city-primary" disabled={locked} onClick={()=>decide(true)}>За</button>
      <button disabled={locked} onClick={()=>decide(false)}>Против</button>
    </div>}
  </Card>;
}

function AllianceCard({row,open,ask,locked}:{row:Alliance;open:boolean}&Controls) {
  const decide=(yes:boolean)=>ask({
    kind:yes?'ALLIANCE_ACCEPT':'ALLIANCE_DECLINE',args:{alliance:row.id,revision:row.revision},
    title:yes?'Принять приглашение от имени города?':'Отклонить приглашение?',detail:row.name,submit:yes?'Вступить':'Отклонить',
  });
  return <Card icon={Handshake} id={row.id} title={row.name} subtitle="Приглашение для города" open={open}>
    <div className="action-row">
      <button className="city-primary" disabled={locked} onClick={()=>decide(true)}>Вступить</button>
      <button disabled={locked} onClick={()=>decide(false)}>Отклонить</button>
    </div>
  </Card>;
}

function ResidentCard({row,open,ask,locked}:{row:Member;open:boolean}&Controls) {
  const [role,setRole]=useState(row.role);
  return <Card icon={row.role==='OWNER'?BadgeCheck:ShieldCheck} id={row.id} title={row.name} open={open}
    subtitle={(roles[row.role]??row.role)+(row.online?' · В игре':' · Не в игре')}>
    {row.role!=='OWNER' && <>
      <label>Роль в городе<select disabled={locked} value={role} onChange={e=>setRole(e.target.value)}>
        {!assignable.includes(row.role) && <option value={row.role} disabled>{roles[row.role]??row.role}</option>}
        {assignable.map(r=><option key={r} value={r}>{roles[r]}</option>)}
      </select></label>
      <button className="city-primary" disabled={locked||role===row.role} onClick={()=>ask({
        kind:'ROLE',args:{target:row.id,role,previousRole:row.role},
        title:'Изменить роль?',detail:row.name+' · '+roles[row.role]+' → '+roles[role],submit:'Изменить роль',
      })}>Изменить роль</button>
    </>}
  </Card>;
}

function Residents({desk,focus,ask,locked}:{desk:Desk;focus?:string}&Controls) {
  const [nick,setNick]=useState('');
  const [filter,setFilter]=useState('');
  const rows=(desk.members??[]).filter(row=>row.name.toLowerCase().includes(filter.trim().toLowerCase()));
  return <>
    <Card icon={Mail} title="Пригласить игрока" subtitle="Новое приглашение">
      <label>Ник в Minecraft<input type="text" value={nick} maxLength={16} autoCapitalize="none" spellCheck={false} onChange={e=>setNick(e.target.value)}/></label>
      <button className="city-primary" disabled={locked||!/^\w{3,16}$/.test(nick.trim())} onClick={()=>ask({
        kind:'INVITE',args:{name:nick.trim()},title:'Пригласить игрока?',detail:nick.trim(),submit:'Пригласить',
      })}>Пригласить</button>
    </Card>
    {desk.invites?.map(invite=><Card key={invite.token} id={invite.token} open={focus===invite.token} icon={Mail} title={invite.name} subtitle="Ждём ответа">
      <button disabled={locked} className="personal-action danger" onClick={()=>ask({
        kind:'REVOKE',args:{token:invite.token},title:'Отозвать приглашение?',detail:invite.name,submit:'Отозвать',
      })}>Отозвать приглашение</button>
    </Card>)}
    <h3>Жители · {desk.memberCount??desk.members?.length??'—'}</h3>
    {(desk.members?.length??0)>6 && <label className="city-form">
      <input type="search" aria-label="Поиск жителя" placeholder="Поиск по нику" value={filter} onChange={e=>setFilter(e.target.value)}/>
    </label>}
    {!rows.length && <p className="muted">{filter?'Нет совпадений':'Список жителей пока недоступен.'}</p>}
    {rows.map(row=><ResidentCard key={row.id+row.role} row={row} open={focus===row.id} ask={ask} locked={locked}/>)}
  </>;
}

export function tasks(view:MayorView,section:Section='overview') {
  const desk=view.desk;
  const show=(target:Section)=>section==='overview'||section===target;
  const projects=show('projects')?desk?.projects?.filter(p=>section==='projects'||p.canAssign||p.canReturn)??[]:[];
  const applications=show('residents')?view.applications??[]:[];
  const votes=show('diplomacy')?desk?.votes??[]:[];
  const alliances=show('diplomacy')?desk?.alliances??[]:[];
  const count=projects.length+applications.length+votes.length+alliances.length;
  return {projects,applications,votes,alliances,count};
}

export function WorkList({view,section,focus,ask,locked}:{view:MayorView;section:Section;focus?:string}&Controls) {
  const {projects,applications,votes,alliances,count}=tasks(view,section);
  const first=section==='overview'?(projects[0]??applications[0]??votes[0]??alliances[0])?.id:undefined;
  const open=focus??first;
  const controls={ask,locked};
  return <>
    {section==='overview' && count===0 && view.current && <div className="panel ready-note">
      <BadgeCheck size={24}/><div><strong>Все дела решены</strong><small>Новые заявки и голосования появятся здесь.</small></div>
    </div>}
    {section==='projects' && count===0 && <p className="panel muted">Городских проектов пока нет.</p>}
    {projects.map(p=><ProjectCard {...controls} key={p.id+':'+p.revision} project={p} open={p.id===open}/>)}
    {applications.map(row=><ApplicationCard {...controls} key={row.id} row={row} open={row.id===open}/>)}
    {votes.map(row=><VoteCard {...controls} key={row.id+':'+row.revision} row={row} open={row.id===open}/>)}
    {alliances.map(row=><AllianceCard {...controls} key={row.id+':'+row.revision} row={row} open={row.id===open}/>)}
    {section==='residents' && view.desk && <Residents {...controls} desk={view.desk} focus={focus}/>}
    {section==='diplomacy' && <div className="panel">
      <strong>{view.desk?.allianceName?'Участие в «'+view.desk.allianceName+'»':'Независимый город'}</strong>
      {view.desk?.relations?.map((row,i)=><div className="info-row" key={i}><span>{row.name}</span><small>{row.status}</small></div>)}
      {!view.desk?.relations?.length && <p className="muted">Отношений с другими городами пока нет.</p>}
    </div>}
  </>;
}

export function Treasury({data}:{data:Desk['treasury']}) {
  if(!data)return <p className="panel muted">Данные казны пока недоступны.</p>;
  return <>
    <section className="panel ledger">
      <span className="eyebrow"><CircleDollarSign size={17}/>Баланс города</span>
      <h2>{cr(data.balance)}</h2>
      <div className="stats">
        <div><small>Доходы</small><strong className="positive">{cr(data.income)}</strong></div>
        <div><small>Расходы</small><strong className="negative">{cr(data.expense)}</strong></div>
      </div>
      <small>Доходы и расходы по последним 50 операциям.</small>
    </section>
    <h3>Последние операции</h3>
    <div className="panel">
      {!data.transactions?.length && <p className="muted">Операций пока нет.</p>}
      {data.transactions?.map((row,i)=><div className="info-row" key={i}>
        <div>{row.title}<small>{when(row.at)}</small></div>
        <strong className={row.amount>0?'positive':row.amount<0?'negative':''}>{row.amount>0?'+':''}{cr(row.amount)}</strong>
      </div>)}
    </div>
  </>;
}

export function Logistics({data}:{data:Desk['logistics']}) {
  if(!data)return <p className="panel muted">Данные логистики пока недоступны.</p>;
  return <>
    <h3>Маршруты</h3>
    <div className="panel">{!data.routes?.length && <p className="muted">Маршрутов пока нет.</p>}
      {data.routes?.map((row,i)=><div key={i} className="info-row">
        <span>{row.name}</span><small className={row.problem?'negative':''}>{row.status}</small>
      </div>)}
    </div>
    <h3>Склады</h3>
    <div className="panel">{!data.warehouses?.length && <p className="muted">Складов пока нет.</p>}
      {data.warehouses?.map((row,i)=><div key={i} className="info-row"><span>{row.name}</span><small>{row.detail}</small></div>)}
    </div>
    <h3>Доставки</h3>
    <div className="panel">{!data.deliveries?.length && <p className="muted">Доставок пока нет.</p>}
      {data.deliveries?.map((row,i)=><div key={i} className="info-row"><span>{row.name}</span><small>{row.status}</small></div>)}
    </div>
  </>;
}

export function Territory({view,proof}:{view:MayorView;proof:string}) {
  const [map,setMap]=useState(false);
  const city=view.city, data=view.desk?.territory;
  return <div className="panel">
    <div className="stats">
      <div><strong>{data?.plots??city.plots}</strong><small>Участков</small></div>
      <div><strong>{(data?.blocks??city.blocks)?.toLocaleString('ru-RU')}</strong><small>Блоков²</small></div>
    </div>
    <button className="city-primary" disabled={!view.current} onClick={()=>setMap(true)}><MapPinned size={18}/>Показать на карте</button>
    {map && <FullscreenAtlas id={city.id} name={city.name} proof={proof} onClose={()=>setMap(false)}/>}
    {data?.areas?.map((row,i)=><div className="info-row" key={i}><span>{row.name}</span><small>X {row.x} · Z {row.z}</small></div>)}
  </div>;
}

export function Journal({view}:{view:MayorView}) {
  const rows=[
    ...(view.history??[]).map(row=>({at:row.at,text:row.label,status:row.status})),
    ...(view.desk?.audit??[]).map(row=>({at:row.at,text:row.text,status:''})),
  ].sort((a,b)=>b.at-a.at);
  return <div className="panel journal">
    {!rows.length && <p className="muted">Событий пока нет.</p>}
    {rows.map((row,i)=><div key={i} className="bulletin">
      <small>{when(row.at)} · {row.status?'Кабинет мэра':'В игре'}</small>
      <strong>{row.text}</strong>
      {row.status && <small className={row.status==='OK'?'positive':row.status==='PENDING'?'':'negative'}>{outcome(row.status)}</small>}
    </div>)}
  </div>;
}

export function Gazette({proof,city,revision,ask,locked}:{proof:string;city:string;revision:number}&Controls) {
  const [text,setText]=useState('');
  return <>
    <div className="panel city-form">
      <label>Новое объявление<input type="text" maxLength={128} value={text} onChange={e=>setText(e.target.value)}/></label>
      <small>{text.length} / 128 · Будет видно жителям города</small>
      <button className="city-primary" disabled={locked || !validNote(text)} onClick={()=>ask({
        kind:'ANNOUNCE',args:{text:text.trim()},title:'Опубликовать объявление?',detail:text.trim(),submit:'Опубликовать',
      })}><Send size={17}/>Опубликовать</button>
    </div>
    <h3><Megaphone size={18}/> Объявления города</h3>
    <div className="panel"><Announcements proof={proof} city={city} revision={revision}/></div>
  </>;
}

const notices:Record<keyof Preferences,string>={
  residents:'Жители и заявки', projects:'Проекты', diplomacy:'Дипломатия',treasury:'Казна',
  logistics:'Логистика',offlineOnly:'Только когда я не в игре',
};
export function Notifications({value,save,busy}:{value?:Preferences;save:(prefs:Preferences)=>void;busy:boolean}) {
  if(!value) return <p className="panel muted">Настройки пока недоступны.</p>;
  return <>
    <p className="muted">Выберите, о каких событиях города бот напишет вам в Telegram.</p>
    <div className="panel">
      {(Object.keys(notices) as (keyof Preferences)[]).map(key=><label key={key} className="preference">
        <span>{notices[key]}</span>
        <input type="checkbox" disabled={busy} checked={value[key]} onChange={e=>save({...value,[key]:e.target.checked})}/>
      </label>)}
    </div>
  </>;
}
