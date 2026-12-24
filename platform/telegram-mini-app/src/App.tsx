import {useCallback,useEffect,useState} from 'react';
import {Activity,ArrowLeft,ArrowUpRight,Building2,Clock,Home,Monitor,Newspaper,RefreshCw,Server,ShieldCheck,User,Users,Zap} from 'lucide-react';
import {mayorLink,type Destination} from './mayorApi';
import MayorEntry from './MayorEntry';
import {dashboard,hours,type Dashboard,type News} from './api';import {demo} from './demo';
import PlayerSummary from './PlayerSummary';
import PersonalHub from './PersonalHub';
import NewsPhoto from './NewsPhoto';
import AdminHub from './AdminHub';import {adminRequest} from './adminApi';
type Page='home'|'server'|'news'|'profile'|'admin'|'city'|'reports'|'settings';
const date=(value:string)=>new Date(value).toLocaleDateString('ru-RU',{day:'numeric',month:'long'});
export default function App(){
  const [mayor,setMayor]=useState<Destination|null>(()=>mayorLink(window.location.search));
  const [page,setPage]=useState<Page>(mayor?'city':'home'),[selected,setSelected]=useState<News|null>(null);
  const [data,setData]=useState<Dashboard|null>(null),[error,setError]=useState(''),[busy,setBusy]=useState(false),[attempt,setAttempt]=useState(0);
  const isDemo=import.meta.env.DEV && import.meta.env.VITE_MINI_APP_DEMO==='true';
  const proof=window.Telegram?.WebApp.initData;
  const [admin,setAdmin]=useState(false);
  useEffect(()=>{setAdmin(false);if(!proof||!data)return;const controller=new AbortController();void adminRequest<{admin:boolean}>(proof,'/access',undefined,controller.signal).then(r=>setAdmin(r.admin===true)).catch(()=>{});return()=>controller.abort();},[proof,Boolean(data)]);
  const back=useCallback(()=>{
    if(!window.dispatchEvent(new Event('atlas-back',{cancelable:true})))return;
    if(!window.dispatchEvent(new Event('city-back',{cancelable:true})))return;
    if(mayor)setMayor(null);
    else if(selected)setSelected(null);
    else setPage('home');
  },[selected,mayor]);
  useEffect(()=>{document.documentElement.scrollTop=0;},[page,selected,mayor]);
  useEffect(()=>{const app=window.Telegram?.WebApp;app?.ready();app?.expand();},[]);
  useEffect(()=>{const button=window.Telegram?.WebApp.BackButton;button?.onClick(back);if(page!=='home'||selected)button?.show();else button?.hide();return()=>button?.offClick(back);},[back,page,selected]);
  useEffect(()=>{
    if(isDemo){setData(demo);return;}
    if(!proof)return;
    let active=true;let controller:AbortController|null=null;
    async function load(){
      if(controller || document.visibilityState==='hidden')return;
      controller=new AbortController();const timer=setTimeout(()=>controller?.abort(),10000);setBusy(true);
      try{const result=await dashboard(proof!,controller.signal);if(active){setData(result);setError('');}}
      catch(failure){if(active)setError(failure instanceof Error&&failure.name!=='AbortError'?failure.message:'Соединение прервано. Попробуйте ещё раз.');}
      finally{clearTimeout(timer);controller=null;if(active)setBusy(false);}
    }
    void load();const interval=setInterval(()=>void load(),45000);document.addEventListener('visibilitychange',load);
    return()=>{active=false;clearInterval(interval);document.removeEventListener('visibilitychange',load);controller?.abort();};
  },[proof,attempt,isDemo]);
  if(!proof&&!isDemo)return <div className="gate"><div className="brand-stamp">R:R</div><span className="eyebrow">RE:CREATED COMPANION</span><h1>Ваш мир.<br/>Всегда рядом.</h1><p>Откройте приложение кнопкой «Приложение» в Telegram-боте.</p><p className="muted">Авторизация доступна только через Telegram. Пароль здесь не нужен.</p></div>;
  const online=data?.server.state==='ONLINE';
  const navigate=(next:Page)=>{setPage(next);setSelected(null);setMayor(null);};
  const openMayor=(city:string)=>{setPage('city');setMayor({city,section:'overview'});};
  const status=data?.server.state==='ONLINE'?'Сервер онлайн':data?.server.state==='OFFLINE'?'Сервер выключен':'Нет свежих данных';
  const active=data?.profile?.status==='ACTIVE';
  function article(n:News){return <button className="news-card" key={n.id} onClick={()=>{setSelected(n);setPage('news');}}><div className="news-art"><Zap size={56}/><span>{n.releaseVersion?`UPDATE / ${n.releaseVersion}`:'RE:CREATED JOURNAL'}</span></div><div className="card-body"><div className="row muted"><span>{n.releaseVersion?'ОБНОВЛЕНИЕ':'НОВОСТИ'}</span><time>{date(n.publishedAt)}</time></div><h3>{n.title}</h3><p>{n.body.slice(0,150)}</p><span className="text-link">Читать публикацию <ArrowUpRight size={16}/></span></div></button>;}
  return <div className="shell">
    <header><button className="brand" aria-label="На главную" onClick={()=>navigate('home')}><span className="brand-stamp">R:R</span><span><strong>RE:CREATED</strong><small>COMPANION</small></span></button><button className="icon-button" aria-label="Обновить данные" disabled={busy} onClick={()=>setAttempt(a=>a+1)}><RefreshCw size={20} className={busy?'spin':''}/></button></header>
    <main>{admin&&page!=='admin'&&<button className="admin-entry" onClick={()=>navigate('admin')}><ShieldCheck size={18}/>Панель администратора<ArrowUpRight size={17}/></button>}{isDemo&&<div className="notice">Демонстрация · тестовые данные</div>}{error&&<div className="error" role="alert">{error} {data&&'Показанные ниже данные могут быть устаревшими.'}<button onClick={()=>setAttempt(a=>a+1)} disabled={busy}>Повторить</button></div>}
    {!data?<div className="empty" role="status"><Activity className="spin"/><h2>{error?'Нет соединения':'Соединяем миры…'}</h2><p>Получаем данные RE:CREATED</p></div>:mayor&&proof&&active?
      <MayorEntry proof={proof} link={mayor} onClose={()=>setMayor(null)} revision={attempt}/>:
      <div className="screen-enter" key={page+':'+(selected?.id??'')}>
    {(['city','reports','settings','admin'] as Page[]).includes(page)&&<button className="back" onClick={back}><ArrowLeft size={17}/>На главную</button>}
    {page==='home'&&<>
      <div className="city-sky home-banner">
        <span className="eyebrow">Личный кабинет</span>
        <h1 className="cabinet-name">{data.profile?.username??'RE:CREATED'}</h1>
        <button className={'pill '+(online?'online':'')} onClick={()=>navigate('server')}><i/>{status}{online&&` · ${data.server.playerCount} / ${data.server.maxPlayers}`} <ArrowUpRight size={15}/></button>
      </div>
      {active&&proof&&<PlayerSummary proof={proof} revision={attempt}/>}
      <div className="quick-grid">{([['city',Building2,'Мои города'],['reports',Monitor,'Игровые репорты'],['news',Newspaper,'Новости'],['settings',ShieldCheck,'Настройки']] as const).map(([id,Icon,label])=><button key={id} className="quick" onClick={()=>navigate(id)}><div className="row"><Icon/><ArrowUpRight size={16}/></div><strong>{label}</strong></button>)}</div>
      <a className="support-link" href="https://t.me/recreating_bot?text=%2Fsupport">Написать в поддержку в Telegram ↗</a>
      {data.news.length>0&&<><h2>Последняя публикация</h2>{article(data.news[0])}</>}
    </>}
    {(['city','reports','settings'] as Page[]).includes(page)&&(active&&proof?<PersonalHub key={page} proof={proof} revisionHint={attempt} openMayor={openMayor} section={page as 'city'|'reports'|'settings'}/>:<div className="panel">Для этого раздела нужен активный аккаунт. Открой «Профиль», чтобы проверить привязку к Telegram.</div>)}
    {page==='server'&&<><span className="eyebrow">LIVE / SERVER BRIDGE</span><h1>Мир<br/><em>RE:CREATED.</em></h1><div className="panel"><span className={`pill ${online?'online':''}`}><i/>{status}</span><div className="stats"><div><Users/><strong>{online?`${data.server.playerCount} / ${data.server.maxPlayers}`:'—'}</strong><small>Игроков онлайн</small></div><div><Clock/><strong>{online?hours(data.server.uptimeSeconds):'—'}</strong><small>Время работы</small></div></div><p className="muted">{data.server.observedAt?`Последние данные: ${new Date(data.server.observedAt).toLocaleTimeString('ru-RU')}`:'Ожидаем данные сервера'}</p></div><h2>Сейчас в мире</h2><div className="panel">{online?(data.server.players.length?data.server.players.map((name,i)=><div className="player" key={`${name}-${i}`}><span className="avatar">{name.slice(0,2).toUpperCase()}</span><strong>{name}</strong><i className="dot"/></div>):<p className="muted">Сервер ждёт первых игроков.</p>):<p className="muted">Список недоступен без свежего состояния сервера.</p>}</div><div className="panel muted">Minecraft {data.server.minecraftVersion||'—'}<br/>CCEC {data.server.ccecVersion||'—'}</div></>}
    {page==='news'&&(selected?<><button className="back" onClick={back}><ArrowLeft size={17}/>К новостям</button><span className="eyebrow">{date(selected.publishedAt)}</span><h1 className="article-title">{selected.title}</h1>{selected.releaseVersion&&<span className="pill">Обновление {selected.releaseVersion}</span>}{selected.hasPhoto&&proof&&<NewsPhoto id={selected.id} proof={proof}/>}<article className="panel article-body">{selected.body}</article></>:<><span className="eyebrow">THE RE:CREATED JOURNAL</span><h1>Новости<br/><em>и обновления.</em></h1>{data.news.length?data.news.map(article):<div className="panel">Новости появятся после публикации командой сервера.</div>}</>)}
    {page==='profile'&&<><span className="eyebrow">ЛИЧНЫЙ КАБИНЕТ</span><h1>Мой<br/><em>RE:CREATED.</em></h1>{data.profile?<>{active&&proof&&<PlayerSummary proof={proof} revision={attempt}/>}{data.profile.status!=='ACTIVE'&&<div className="notice">Аккаунт сейчас недоступен.</div>}</>:<div className="panel"><h2>Твоя история начинается здесь.</h2>
      <p>Создай аккаунт на <a className="text-link" href="https://recreated.ru/">recreated.ru</a> или в лаунчере для Windows. На Mac используй сайт.</p>
      <p>Открой ссылку, отсканируй QR или отправь код в этот бот. Подтверди регистрацию и вернись в окно, где её начал.</p>
      <p className="muted">Mini App не создаёт аккаунты и не запрашивает пароль.</p></div>}</>}
    {page==='profile'&&data.profile?.status==='ACTIVE'&&proof&&<PersonalHub proof={proof} revisionHint={attempt} openMayor={openMayor}/>}
    {page==='admin'&&admin&&proof&&<AdminHub proof={proof}/>}
    </div>}
    <footer className="caption">RE:CREATED · INDUSTRIAL SURVIVAL</footer></main>
    <nav aria-label="Основная навигация">{([['home',Home,'Главная'],['server',Server,'Сервер'],['news',Newspaper,'Новости'],['profile',User,'Профиль']] as const).map(([id,Icon,label])=><button key={id} className={page===id?'active':''} aria-current={page===id?'page':undefined} onClick={()=>navigate(id)}><Icon size={21}/><span>{label}</span></button>)}</nav>
  </div>;
}
