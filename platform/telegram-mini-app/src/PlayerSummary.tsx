import {useEffect,useState} from 'react';
import {hours} from './api';

type Summary = {onlineState:string;minecraftLinked:boolean;playtimeSeconds:number|null;statsObservedAt:string|null};
const calendar=new Intl.DateTimeFormat('ru-RU',{timeZone:'Europe/Moscow',day:'2-digit',month:'2-digit',year:'numeric'});

export default function PlayerSummary({proof,revision}:{proof:string;revision:number}){
  const [data,setData]=useState<Summary|null>(null);
  useEffect(()=>{
    const controller=new AbortController();
    async function load(){
      try{
        const response=await fetch('/api/mini-app/player-profile',{headers:{Authorization:'tma '+proof},signal:controller.signal,cache:'no-store',credentials:'omit',redirect:'error'});
        if(!response.ok)throw Error();
        const value=await response.json();
        if(!controller.signal.aborted)setData(value);
      }catch{if(!controller.signal.aborted)setData(null);}
    }
    void load();const timer=setInterval(load,45000);
    return ()=>{controller.abort();clearInterval(timer);};
  },[proof,revision]);
  const state=data?.minecraftLinked===false?'Ещё нет игрового профиля':data?.onlineState==='ONLINE'?'В игре':data?.onlineState==='OFFLINE'?'Не в игре':'Нет свежих данных';
  const observed=data?.statsObservedAt?calendar.format(new Date(data.statsObservedAt)):null;
  return <div className="panel player-summary"><strong>{state}</strong><span>Время в игре · {typeof data?.playtimeSeconds==='number'?hours(data.playtimeSeconds):'нет данных'}{observed&&observed!==calendar.format(new Date())?' (на '+observed+')':''}</span></div>;
}
