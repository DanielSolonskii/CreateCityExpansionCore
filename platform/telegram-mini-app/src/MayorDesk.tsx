import {useEffect,useRef,useState} from 'react';
import {ArrowLeft,Bell,ChevronRight,Coins,Handshake,Hammer,History,Inbox,Landmark,LayoutGrid,
  MapPinned,Megaphone,RefreshCw,TrainFront,Users,type LucideIcon} from 'lucide-react';
import {when} from './CityCommunity';
import {Gazette,Journal,Logistics,Notifications,tasks,Territory,Treasury,WorkList} from './MayorPanels';
import {CityError,mayorApi,message,outcome,type Decision,type Destination,type MayorView,
  type Preferences,type Section} from './mayorApi';

const directory: {section:Section; icon:LucideIcon; title:string}[]=[
  {section:'residents',icon:Users,title:'Жители'},
  {section:'projects',icon:Hammer,title:'Проекты'},
  {section:'diplomacy',icon:Handshake,title:'Дипломатия'},
  {section:'treasury',icon:Coins,title:'Казна'},
  {section:'logistics',icon:TrainFront,title:'Логистика'},
  {section:'territory',icon:MapPinned,title:'Территория'},
  {section:'announcements',icon:Megaphone,title:'Объявления'},
  {section:'preferences',icon:Bell,title:'Уведомления'},
];
type Screen=Section|'menu';
const tabs=[
  ['overview',Inbox,'Дела'],['menu',LayoutGrid,'Разделы'],['history',History,'Журнал'],
] as const;

function DecisionDialog({action,onCancel,onConfirm}:{action:Decision;onCancel:()=>void;onConfirm:()=>void}) {
  const ref=useRef<HTMLDialogElement>(null);
  useEffect(()=>{
    const dialog=ref.current!;
    if(typeof dialog.showModal==='function') dialog.showModal();
    else dialog.setAttribute('open','');
    return ()=>dialog.close?.();
  },[]);
  return <dialog ref={ref} aria-labelledby="confirm-title" className="decision-dialog" onCancel={onCancel}>
    <span className="eyebrow"><Landmark size={17}/>Кабинет мэра</span>
    <h2 id="confirm-title">{action.title}</h2>
    <p>{action.detail}</p>
    <div className="action-row">
      <button onClick={onCancel}>Отмена</button>
      <button className="city-primary" onClick={onConfirm}>{action.submit}</button>
    </div>
  </dialog>;
}

function menuHint(section:Section,view:MayorView) {
  const desk=view.desk;
  switch(section){
    case 'residents':return 'Заявок · '+(view.applications?.length??0);
    case 'projects':return 'Проектов · '+(desk?.projects?.length??'—');
    case 'diplomacy':return desk?.allianceName || 'Государства и голосования';
    case 'treasury':return typeof desk?.treasury?.balance==='number' ? desk.treasury.balance.toLocaleString('ru-RU')+' CR':'Операции';
    case 'logistics':return 'Маршрутов · '+(desk?.logistics?.routes?.length??'—');
    case 'territory':return 'Участков · '+(desk?.territory?.plots??view.city.plots);
    case 'announcements':return 'Газета города';
    case 'preferences':return 'События в боте';
  }
}

type Props={proof:string;link:Destination;onClose:()=>void;revision:number};
export default function MayorDesk({proof,link,onClose,revision}:Props) {
  const city=link.city;
  const [section,go]=useState<Screen>(link.section);
  const [item,focus]=useState(link.item);
  const [view,setView]=useState<MayorView|null>(null);
  const [error,setError]=useState('');
  const [feedback,report]=useState<{text:string;bad?:boolean}|null>(null);
  const [attempt,reload]=useState(0);
  const [version,refresh]=useState(0);
  const [busy,setBusy]=useState(false);
  const [confirm,ask]=useState<Decision|null>(null);
  const [waiting,setWaiting]=useState(true);
  const [missing,setMissing]=useState(false);
  const pending=useRef<AbortController|null>(null);
  const positioned=useRef(false);
  const current=Boolean(view?.current && view?.desk && !error);
  const locked=busy || !current;
  const detail=directory.find(row=>row.section===section);

  useEffect(()=>()=>pending.current?.abort(),[]);
  useEffect(()=>{
    const controller=new AbortController();
    const started=Date.now();
    let timer:ReturnType<typeof setTimeout>;
    let loading=false;
    async function read() {
      if(loading || document.hidden || controller.signal.aborted)return;
      loading=true;
      clearTimeout(timer);
      let delay=18000;
      let stop=false;
      try{
        const result=await mayorApi(proof).view(city,controller.signal);
        if (controller.signal.aborted)return;
        setView(result);
        if(!result.current || !result.desk)ask(null);
        setError('');
        const quick=(!result.current || !result.desk) && Date.now()-started<18000;
        setWaiting(quick);
        if(quick) delay=4500;
      } catch(e) {
        if(controller.signal.aborted)return;
        stop=e instanceof CityError && [401,403,404].includes(e.http);
        ask(null);
        if(stop)setView(null);
        setWaiting(false);
        setError(message(e));
      } finally {
        loading=false;
        if(!controller.signal.aborted && !stop)timer=setTimeout(read,delay);
      }
    }
    void read();
    document.addEventListener('visibilitychange',read);
    return ()=>{clearTimeout(timer);controller.abort();document.removeEventListener('visibilitychange',read);};
  },[city,proof,revision,attempt]);

  function navigate(next:Screen) {
    focus(undefined); setMissing(false); go(next);
    document.documentElement.scrollTop=0;
  }
  useEffect(()=>{
    function back(event:Event) {
      if(confirm)ask(null);
      else if(detail)navigate('menu');
      else if(section!=='overview')navigate('overview');
      else return;
      event.preventDefault();
    }
    window.addEventListener('city-back',back);
    return ()=>window.removeEventListener('city-back',back);
  },[section,detail,confirm]);
  useEffect(()=>{
    if(!item || !current || positioned.current)return;
    const target=document.getElementById('item-'+item);
    setMissing(!target);
    if(target) {
      positioned.current=true;
      target.scrollIntoView?.({block:'center'});
    }
  },[item,view,current]);

  async function submit(action:Decision|Preferences) {
    if(pending.current || locked)return;
    const controller=new AbortController();
    pending.current=controller;
    setBusy(true); ask(null); report(null);
    const api=mayorApi(proof);
    try {
      if('kind' in action) {
        const result=await api.decide(city,action,controller.signal);
        if(controller.signal.aborted)return;
        const text=result.status==='PENDING'?'Сервер ещё обрабатывает запрос. Проверьте журнал.':outcome(result.status);
        report({text,bad:!['PENDING','OK'].includes(result.status)});
        if(result.status==='OK')refresh(v=>v+1);
      }else{
        const saved=await api.preferences(city,action,controller.signal);
        if(controller.signal.aborted)return;
        setView(v=>v && {...v,preferences:saved});
        report({text:'Настройки уведомлений сохранены.'});
      }
    } catch(e) {
      if(!controller.signal.aborted)report({text:message(e)+('kind' in action?' Проверьте журнал.':''),bad:true});
    } finally {
      pending.current=null;
      if(!controller.signal.aborted){setBusy(false);reload(n=>n+1);}
    }
  }

  const count=view?tasks(view).count:0;
  return <div className="mayor">
    <button className="back" onClick={onClose}><ArrowLeft size={17}/>Мои города</button>
    {error && <div role="alert" className="error">{error}<button onClick={()=>reload(v=>v+1)}>Обновить город</button></div>}
    {!view && !error && <div className="empty" role="status"><RefreshCw className="spin"/><p>Загружаем кабинет мэра…</p></div>}
    {view && <>
      <div className="city-sky desk-banner">
        <span className="eyebrow"><Landmark size={16}/>Кабинет мэра</span>
        <h1>{view.city.name}</h1>
        <small><i className={current?'live':''}/>{current?'Сервер в сети':waiting?'Получаем сводку':'Нет свежих данных'}</small>
      </div>
      <div className="desk-tabs">
        {tabs.map(([id,Icon,label])=><button key={id} aria-pressed={section===id || (id==='menu'&&Boolean(detail))}
          onClick={()=>navigate(id)}><Icon size={17}/>{label}{id==='overview' && count>0 && <span>{count}</span>}</button>)}
      </div>
      {!current && <div className="notice" role="status">
        {waiting?'Ожидаем сведения от игрового сервера. Кабинет обновится автоматически.':
          'Доступен только просмотр. Управление вернётся, когда игровой сервер пришлёт свежие данные.'}
        {view.observedAt && ' Последнее обновление '+when(view.observedAt)}
      </div>}
      {busy && <div className="action-feedback" role="status"><RefreshCw size={17} className="spin"/>Ждём ответ сервера…</div>}
      {feedback && <div role={feedback.bad?'alert':'status'} className={'action-feedback'+(feedback.bad?' failure':'')}>
        {feedback.text}<button onClick={()=>report(null)}>Закрыть</button>
      </div>}
      {missing && <p className="notice">Запись из уведомления больше недоступна.</p>}
      <div className="screen-enter" key={section}>
        {detail && <div className="row">
          <h2>{detail.title}</h2>
          <button className="back" onClick={()=>navigate('menu')}><ArrowLeft size={15}/>К разделам</button>
        </div>}
        {section==='menu' && <>
          <div className="city-brief">
            <strong>Уровень {view.city.level}</strong>
            <span>Жителей · {view.desk?.memberCount??view.desk?.members?.length??'—'}</span>
            <span>В игре · {view.desk?.online??'—'}</span>
          </div>
          {view.desk?.description && <p className="muted">{view.desk.description}</p>}
          <div className="quick-grid">
            {directory.map(({section:id,icon:Icon,title})=><button key={id} className="quick" onClick={()=>navigate(id)}>
              <div className="row"><Icon/><ChevronRight size={15}/></div>
              <strong>{title}</strong><small>{menuHint(id,view)}</small>
            </button>)}
          </div>
        </>}
        {section==='history' && <Journal view={view}/>}
        {(section==='overview'||section==='residents'||section==='projects'||section==='diplomacy') &&
          <WorkList view={view} section={section} focus={item} ask={ask} locked={locked}/>}
        {section==='treasury' && <Treasury data={view.desk?.treasury}/>}
        {section==='logistics' && <Logistics data={view.desk?.logistics}/>}
        {section==='territory' && <Territory proof={proof} view={view}/>}
        {section==='announcements' && <Gazette proof={proof} city={city} key={version} revision={attempt+revision} ask={ask} locked={locked}/>}
        {section==='preferences' && <Notifications value={view.preferences} save={value=>void submit(value)} busy={locked}/>}
      </div>
      {view.observedAt && <small className="updated">Данные города · {when(view.observedAt)}</small>}
      {confirm && <DecisionDialog action={confirm} onCancel={()=>ask(null)} onConfirm={()=>void submit(confirm)}/>}
    </>}
  </div>;
}
