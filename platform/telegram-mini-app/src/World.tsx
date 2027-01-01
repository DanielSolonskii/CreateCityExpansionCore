import {useState} from 'react';
import {ChevronRight,Clock,Search,Users,X} from 'lucide-react';
import {hours,type Dashboard,type News} from './api';
import NewsPhoto from './NewsPhoto';

type World = Dashboard['server'];
const date=(value:string)=>Number.isFinite(Date.parse(value))
  ?new Date(value).toLocaleDateString('ru-RU',{day:'numeric',month:'long',timeZone:'Europe/Moscow'})
  :'Дата неизвестна';

function SearchField({value,placeholder,change}:{value:string;placeholder:string;change:(s:string)=>void}){
  return <div className="search-field">
    <Search size={18}/>
    <input type="search" value={value} aria-label={placeholder} placeholder={placeholder} onChange={e=>change(e.target.value)}/>
    {value&&<button aria-label="Очистить поиск" onClick={()=>change('')}><X size={18}/></button>}
  </div>;
}

export function ServerStatus({server,stale}:{server:World;stale:boolean}){
  const {playerCount:count,maxPlayers:max}=server;
  const online=!stale && server.state==='ONLINE';
  const offline=!stale && server.state==='OFFLINE';
  const capacity=online && Number.isSafeInteger(count) && count>=0 && Number.isSafeInteger(max) && max>0 && count<=max;
  return <span className="server-status">
    <strong className={online?'positive':offline?'negative':'muted'}>
      <i aria-hidden="true"/>{online?'Сервер онлайн':offline?'Сервер выключен':'Нет свежих данных'}
    </strong>
    {capacity ? <>
      <span className="population"><Users size={16}/>Игроки <b>{count} / {max}</b></span>
      <span className="capacity" aria-hidden="true"><i style={{width:count/max*100+'%'}}/></span>
    </> : <small>{online?'Число игроков недоступно':offline?'Вход временно недоступен':'Статус сервера уточняется'}</small>}
  </span>;
}

export function ServerPage({server,stale}:{server:World;stale:boolean}){
  const [query,setQuery]=useState('');
  const online=server.state==='ONLINE'&&!stale;
  const names=server.players.filter(name=>name.toLowerCase().includes(query.trim().toLowerCase()));
  const observed=server.observedAt && Number.isFinite(Date.parse(server.observedAt))
    ?new Date(server.observedAt).toLocaleString('ru-RU',{day:'numeric',month:'short',hour:'2-digit',minute:'2-digit',timeZone:'Europe/Moscow'})
    :null;
  return <>
    <h1>Сервер</h1>
    <div className="panel server-details">
      <ServerStatus server={server} stale={stale}/>
      {online&&Number.isFinite(server.uptimeSeconds)&&server.uptimeSeconds>=0&&
        <span><Clock size={17}/>Время работы <strong>{hours(server.uptimeSeconds)}</strong></span>}
      <small>{[server.minecraftVersion&&'Minecraft '+server.minecraftVersion, server.ccecVersion&&'CCEC '+server.ccecVersion].filter(Boolean).join(' · ')}</small>
      {observed&&<small>Данные на {observed} МСК</small>}
    </div>
    <h2>Сейчас в игре</h2>
    {!online ? <p className="panel muted">Список появится, когда сервер передаст свежие данные.</p>
    : <>
      {(server.players.length>7||query)&&<SearchField value={query} change={setQuery} placeholder="Найти игрока"/>}
      <div className="panel roster">
        {names.length ? names.map((name,i)=><div className="player" key={name+i}>
          <span className="avatar" aria-hidden="true">{Array.from(name).slice(0,2).join('').toUpperCase()}</span>
          <strong>{name}</strong><i className="dot"/>
        </div>) : <p className="muted">{server.players.length?'Игрок не найден.':server.playerCount===0?'Пока никто не играет.':'Имена игроков пока недоступны.'}</p>}
      </div>
    </>}
  </>;
}

type Filter={query:string;setQuery:(s:string)=>void;updatesOnly:boolean;setUpdatesOnly:(value:boolean)=>void};
export function NewsFeed({news,open,filter}:{news:News[];open:(id:string)=>void;filter?:Filter}){
  const query=filter?.query.trim().toLowerCase()??'';
  const visible=news.filter(n=>(!filter?.updatesOnly||n.releaseVersion)&&
    [n.title,n.releaseVersion,n.body].some(part=>part?.toLowerCase().includes(query)));
  if(!news.length)return <p className="panel muted">Публикаций пока нет.</p>;
  return <>
    {filter&&<div className="feed-controls">
      <SearchField value={filter.query} change={filter.setQuery} placeholder="Поиск по новостям"/>
      <div className="filter-tabs">
        <button aria-pressed={!filter.updatesOnly} onClick={()=>filter.setUpdatesOnly(false)}>Все</button>
        <button aria-pressed={filter.updatesOnly} onClick={()=>filter.setUpdatesOnly(true)}>Обновления</button>
      </div>
    </div>}
    <div className="news-list">
      {visible.map(n=><button key={n.id} className="news-card" onClick={()=>open(n.id)}>
        <span className="news-meta">
          <time dateTime={n.publishedAt}>{date(n.publishedAt)}</time>
          {n.releaseVersion&&<span>Версия {n.releaseVersion}</span>}
        </span>
        <strong>{n.title}</strong>
        <span className="news-excerpt">{n.body}</span>
        <span className="sr-only">Читать публикацию</span>
        <ChevronRight size={19}/>
      </button>)}
      {!visible.length&&<p className="panel muted" role="status">Ничего не найдено. Измените запрос или выберите «Все».</p>}
    </div>
  </>;
}

export function Story({news,proof}:{news:News;proof?:string}){
  return <article>
    <div className="news-meta"><time dateTime={news.publishedAt}>{date(news.publishedAt)}</time>
      {news.releaseVersion&&<span>Версия {news.releaseVersion}</span>}</div>
    <h1 className="article-title">{news.title}</h1>
    {news.hasPhoto&&proof&&<NewsPhoto key={news.id} id={news.id} proof={proof}/>}
    <p className="article-body">{news.body}</p>
  </article>;
}
