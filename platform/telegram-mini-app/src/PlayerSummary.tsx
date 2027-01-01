import {useEffect,useState} from 'react';
import {hours} from './api';

type Summary = {onlineState:string;minecraftLinked:boolean;playtimeSeconds:number|null;statsObservedAt:string|null};
const calendar=new Intl.DateTimeFormat('ru-RU',{timeZone:'Europe/Moscow',day:'2-digit',month:'2-digit',year:'numeric'});

export default function PlayerSummary({proof,revision}:{proof:string;revision:number}){
  const [data,setData]=useState<Summary|null>(null);
  useEffect(()=>{
    let controller:AbortController|null=null;
    let active=true;
    async function load(){
      if(controller||document.visibilityState==='hidden')return;
      controller=new AbortController();
      const timer=setTimeout(()=>controller?.abort(),10000);
      try{
        const response=await fetch('/api/mini-app/player-profile',{headers:{Authorization:'tma '+proof},
          signal:controller.signal,cache:'no-store',credentials:'omit',redirect:'error'});
        if(!response.ok)throw Error();
        const value=await response.json();
        if(active)setData(value);
      }catch{if(active)setData(null);}
      finally{clearTimeout(timer);controller=null;}
    }
    void load();
    const interval=setInterval(load,45000);
    document.addEventListener('visibilitychange',load);
    return ()=>{
      active=false;
      controller?.abort();
      document.removeEventListener('visibilitychange',load);
      clearInterval(interval);
    };
  },[proof,revision]);
  const online=data?.minecraftLinked && data.onlineState==='ONLINE';
  const state=data?.minecraftLinked===false?'Ещё нет игрового профиля':online?'Онлайн':data?.onlineState==='OFFLINE'?'Офлайн':'Нет свежих данных';
  const observed=data?.statsObservedAt && Number.isFinite(Date.parse(data.statsObservedAt))?calendar.format(new Date(data.statsObservedAt)):null;
  const seconds=data?.playtimeSeconds;
  return <span className="player-summary">
    <span className={online?'positive':''}>{state}</span>
    {data?.minecraftLinked&&<span>Время в игре · {typeof seconds==='number'&&Number.isFinite(seconds)&&seconds>=0?hours(seconds):'нет данных'}
      {observed&&observed!==calendar.format(new Date())?' (на '+observed+')':''}</span>}
  </span>;
}
