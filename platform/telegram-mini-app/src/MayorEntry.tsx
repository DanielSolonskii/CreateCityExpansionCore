import {useEffect,useState} from 'react';
import {ArrowLeft,Landmark} from 'lucide-react';
import {account,type Personal} from './personalApi';
import type {Destination} from './mayorApi';
import MayorDesk from './MayorDesk';

export default function MayorEntry({proof,link,onClose,revision}:{
  proof:string;link:Destination;onClose:()=>void;revision:number
}) {
  const [selected,select]=useState(link.city==='mine'?'':link.city);
  const [options,setOptions]=useState<Personal['cities']|null>(null);
  const [error,setError]=useState('');
  useEffect(()=>{
    if(selected)return;
    const controller=new AbortController();
    void account(proof,controller.signal).then(result=>{
      if(controller.signal.aborted)return;
      const cities=result.cities.filter(c=>c.id && c.role==='OWNER');
      setError('');
      if(cities.length===1)select(cities[0].id);
      else setOptions(cities);
    }).catch(e=>{if(!controller.signal.aborted)setError(e instanceof Error?e.message:'Не удалось получить города.');});
    return ()=>controller.abort();
  },[proof,revision,selected]);
  if(selected)return <MayorDesk proof={proof} link={{...link,city:selected}} onClose={onClose} revision={revision}/>;
  return <section className="screen-enter">
    <button className="back" onClick={onClose}><ArrowLeft size={17}/>Мои города</button>
    <h2>Кабинет мэра</h2>
    {error && <p className="error" role="alert">{error}</p>}
    {!options && !error && <p className="muted" role="status">Проверяем города…</p>}
    {options?.length===0 && <p className="notice">Кабинет доступен основателю города. В разделе «Мои города» можно посмотреть свои города или подать заявку на вступление.</p>}
    {options?.map(c=><button key={c.id} className="city-primary" onClick={()=>select(c.id)}><Landmark size={17}/>{c.name}</button>)}
  </section>;
}
