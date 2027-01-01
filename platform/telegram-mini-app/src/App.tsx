import {useCallback,useEffect,useState} from 'react';
import {ArrowLeft,ArrowRight,ArrowUpRight,Building2,ChevronRight,Home,Inbox,LifeBuoy,
  Newspaper,RefreshCw,Server,Settings,ShieldCheck,User} from 'lucide-react';
import {mayorLink,type Destination} from './mayorApi';
import MayorEntry from './MayorEntry';
import {dashboard,RateLimited,SessionExpired,type Dashboard} from './api';
import {demo} from './demo';
import PlayerSummary from './PlayerSummary';
import PersonalHub from './PersonalHub';
import AdminHub from './AdminHub';
import {adminRequest} from './adminApi';
import {NewsFeed,Story,ServerStatus,ServerPage} from './World';

const tabs = [
  ['home',Home,'Главная'],['server',Server,'Сервер'],['news',Newspaper,'Новости'],['profile',User,'Профиль']
] as const;
type Page = typeof tabs[number][0] | 'admin' | 'city' | 'reports' | 'settings';
const bot = 'https://t.me/recreating_bot';

function Brand() {
  return <><span className="brand-stamp" aria-hidden="true">R:</span><span>RE:CREATED</span></>;
}

function Launch() {
  return <main className="gate">
    <div className="brand"><Brand/></div>
    <section>
      <h1>Личный кабинет</h1>
      <p>Откройте приложение кнопкой «Приложение» в Telegram-боте. Там вы увидите свои города, игроков на сервере и последние новости.</p>
      <a className="primary" href={bot}>Открыть Telegram-бота <ArrowUpRight size={19}/></a>
      <small><ShieldCheck size={17}/>Вход через Telegram. Пароль не нужен.</small>
    </section>
  </main>;
}

function Registration() {
  return <section className="panel registration">
    <h2>Как начать играть</h2>
    <ol>
      <li>Создайте аккаунт на <a href="https://recreated.ru/">recreated.ru</a> или в лаунчере для Windows. На Mac используйте сайт.</li>
      <li>Откройте ссылку, отсканируйте QR или отправьте код в бот.</li>
      <li>Подтвердите аккаунт и вернитесь в окно регистрации.</li>
    </ol>
    <a className="primary" href={bot}>Перейти в бот <ArrowUpRight size={18}/></a>
  </section>;
}

export default function App(){
  const [mayor,setMayor]=useState<Destination|null>(()=>mayorLink(window.location.search));
  const [page,setPage]=useState<Page>(mayor?'city':'home');
  const [selected,setSelected]=useState<string|null>(null);
  const [data,setData]=useState<Dashboard|null>(null);
  const [error,setError]=useState('');
  const [busy,setBusy]=useState(false);
  const [rateLimited,setRateLimited]=useState(false);
  const [attempt,setAttempt]=useState(0);
  const [admin,setAdmin]=useState(false);
  const [query,setQuery]=useState('');
  const [updatesOnly,setUpdatesOnly]=useState(false);
  const isDemo=import.meta.env.DEV && import.meta.env.VITE_MINI_APP_DEMO==='true';
  const proof=isDemo ? undefined : window.Telegram?.WebApp?.initData;
  const hasData=Boolean(data);
  const refresh=()=>setAttempt(a=>a+1);
  const active=data?.profile?.status==='ACTIVE';

  useEffect(()=>{
    setAdmin(false);
    if(!proof||!hasData)return;
    const controller=new AbortController();
    void adminRequest<{admin:boolean}>(proof,'/access',undefined,controller.signal)
      .then(r=>{if(!controller.signal.aborted)setAdmin(r.admin===true);}).catch(()=>{});
    return()=>controller.abort();
  },[proof,hasData]);

  const back=useCallback(()=>{
    for(const name of ['atlas-back','city-back','personal-back']){
      if(!window.dispatchEvent(new Event(name,{cancelable:true})))return;
    }
    if(mayor)setMayor(null);
    else if(selected!==null)setSelected(null);
    else setPage('home');
  },[selected,mayor]);
  useEffect(()=>{document.documentElement.scrollTop=0;},[page,selected,mayor]);
  useEffect(()=>{const app=window.Telegram?.WebApp;app?.ready();app?.expand();},[]);
  useEffect(()=>{
    const button=window.Telegram?.WebApp?.BackButton;
    button?.onClick(back);
    if(page!=='home')button?.show();else button?.hide();
    return()=>button?.offClick(back);
  },[back,page]);

  useEffect(()=>{
    if(isDemo){setData(demo);return;}
    if(!proof)return;
    let active=true,expired=false;
    let controller:AbortController|null=null;
    let retry:ReturnType<typeof setTimeout>|undefined;
    async function load(){
      if(controller || expired || retry!==undefined || document.visibilityState==='hidden')return;
      controller=new AbortController();
      const timer=setTimeout(()=>controller?.abort(),10000);
      setBusy(true);
      try{
        const result=await dashboard(proof!,controller.signal);
        if(active){setData(result);setError('');}
      }catch(failure){
        if(!active)return;
        if(failure instanceof SessionExpired){
          expired=true;
          setData(null);
          setSelected(null);
          setAdmin(false);
          setMayor(null);
          setQuery('');
          setUpdatesOnly(false);
          setPage('home');
        }else if(failure instanceof RateLimited){
          setRateLimited(true);
          retry=setTimeout(()=>{
            retry=undefined;
            setRateLimited(false);
            void load();
          },60000);
        }
        setError(failure instanceof Error && failure.name==='Error'
          ?failure.message:'Не удалось связаться с сервером. Проверьте подключение.');
      }finally{
        clearTimeout(timer);
        controller=null;
        if(active)setBusy(false);
      }
    }
    void load();
    const interval=setInterval(load,45000);
    document.addEventListener('visibilitychange',load);
    return()=>{
      active=false;
      clearInterval(interval);
      clearTimeout(retry);
      document.removeEventListener('visibilitychange',load);
      controller?.abort();
    };
  },[proof,attempt,isDemo]);

  if(!proof&&!isDemo)return <Launch/>;
  const navigate=(next:Page)=>{
    setPage(next);setSelected(null);setMayor(null);
    if(next!=='news'){setQuery('');setUpdatesOnly(false);}
  };
  const openMayor=(city:string)=>{setPage('city');setMayor({city,section:'overview'});};
  const openStory=(id:string)=>{setPage('news');setSelected(id);};
  const story=data?.news.find(n=>n.id===selected);
  const personal=page==='city'||page==='reports'||page==='settings';
  const current=personal?'home':page;
  const support=<a className="shortcut" href={bot+'?text=%2Fsupport'} title="Отправьте команду /support в чате с ботом">
    <LifeBuoy/><span>Поддержка</span><ArrowUpRight size={16}/>
  </a>;

  return <div className="shell">
    <header className="titlebar">
      <button className="brand" aria-label="На главную" onClick={()=>navigate('home')}><Brand/></button>
      {isDemo&&<span className="demo-label">Демо</span>}
      {admin&&<button className="icon-button" aria-label="Панель администратора" title="Панель администратора"
        onClick={()=>navigate('admin')}><ShieldCheck size={21}/></button>}
      <button className="icon-button" aria-label="Обновить данные" disabled={busy||rateLimited} onClick={refresh}>
        <RefreshCw size={19} className={busy?'spin':''}/>
      </button>
    </header>
    <nav className="navigation" aria-label="Основная навигация">
      {tabs.map(([id,Icon,label])=><button key={id} aria-current={current===id?'page':undefined} onClick={()=>navigate(id)}>
        <Icon size={20}/><span>{label}</span>
      </button>)}
    </nav>
    <main>
      {error&&<div className="error" role="alert">{error} {data&&'Показанные данные могут быть устаревшими.'}
        <button onClick={refresh} disabled={busy||rateLimited}>Повторить</button>
      </div>}
      {!data ? !error&&<div className="empty" role="status"><RefreshCw className="spin"/> Загружаем данные…</div>
      : mayor&&proof&&active ? <MayorEntry proof={proof} link={mayor} onClose={()=>setMayor(null)} revision={attempt}/>
      : <div className="screen-enter" key={page+':'+(selected??'')}>
        {(personal||page==='admin')&&<button className="back" onClick={()=>navigate('home')}><ArrowLeft size={17}/>На главную</button>}
        {page==='home'&&<>
          <div className="overview">
            <button className="identity" onClick={()=>navigate('profile')}>
              <span className="eyebrow">Личный кабинет</span>
              <strong>{data.profile?.username??'Начать играть'}</strong>
              {active&&proof?<PlayerSummary proof={proof} revision={attempt}/>
              :<span className="identity-detail">{active?'Демонстрационные данные':data.profile?'Аккаунт неактивен':'Как привязать Telegram'}</span>}
              <ChevronRight className="identity-next" size={20}/>
            </button>
            <button className="status-card" onClick={()=>navigate('server')}>
              <ServerStatus server={data.server} stale={Boolean(error)}/>
              <ChevronRight size={20}/>
            </button>
          </div>
          <div className="shortcuts">
            {active ? <>
              <button className="shortcut highlighted" onClick={()=>navigate('city')}><Building2/><span>Мои города</span><ChevronRight size={16}/></button>
              <button className="shortcut" onClick={()=>navigate('reports')}><Inbox/><span>Репорты</span><ChevronRight size={16}/></button>
              <button className="shortcut" onClick={()=>navigate('settings')}><Settings/><span>Настройки</span><ChevronRight size={16}/></button>
            </> : <button className="shortcut highlighted" onClick={()=>navigate('profile')}><User/><span>{data.profile?'Мой профиль':'Регистрация'}</span><ChevronRight size={16}/></button>}
            {support}
          </div>
          <div className="row section-heading"><h2>Новости</h2>
            <button className="text-link" onClick={()=>navigate('news')}>Все новости <ArrowRight size={16}/></button>
          </div>
          <NewsFeed news={data.news.slice(0,3)} open={openStory}/>
        </>}
        {personal&&(active&&proof
          ? <PersonalHub key={page} proof={proof} revisionHint={attempt} openMayor={openMayor} section={page}/>
          : <div className="panel">{isDemo?'Личные данные доступны в Telegram.':'Для раздела нужен активный аккаунт.'}
            <button className="text-link" onClick={()=>navigate('profile')}>Открыть профиль <ArrowRight size={16}/></button>
          </div>)}
        {page==='server'&&<ServerPage server={data.server} stale={Boolean(error)}/>}
        {page==='news'&&(selected!==null ? <>
          <button className="back" onClick={back}><ArrowLeft size={17}/>К новостям</button>
          {story?<Story news={story} proof={proof}/>:<p className="notice">Публикация больше недоступна.</p>}
        </> : <>
          <h1>Новости</h1>
          <NewsFeed news={data.news} open={openStory} filter={{query,setQuery,updatesOnly,setUpdatesOnly}}/>
        </>)}
        {page==='profile'&&<>
          <h1>Мой профиль</h1>
          {!data.profile ? <Registration/> : !active ? <>
            <p className="notice">Аккаунт пока неактивен. Проверьте его в лаунчере или напишите в поддержку.</p>{support}
          </> : proof ? <>
            <div className="panel"><PlayerSummary proof={proof} revision={attempt}/></div>
            <PersonalHub proof={proof} revisionHint={attempt} openMayor={openMayor}/>
          </> : <div className="panel">Демонстрация · {data.profile.username}. Откройте приложение в Telegram для доступа к своему профилю.</div>}
        </>}
        {page==='admin'&&admin&&proof&&<AdminHub proof={proof}/>}
      </div>}
    </main>
  </div>;
}
