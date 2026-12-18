import {useEffect,useState} from 'react';
import {when} from './CityCommunity';
import {ProjectSummary,Treasury} from './MayorPanels';
import {CityError,mayorApi,message,type Office} from './mayorApi';

export default function OfficePanel({proof,role,city}:{proof:string;role:string;city:string}) {
  const [office,setOffice]=useState<Office|null>(null);
  const [error,setError]=useState('');
  const [attempt,retry]=useState(0);
  useEffect(()=>{
    const controller=new AbortController();
    let timer:ReturnType<typeof setTimeout>;
    let loading=false;
    const began=Date.now();
    async function readOffice() {
      if(loading || controller.signal.aborted || document.hidden)return;
      loading=true;
      clearTimeout(timer);
      try {
        const response=await mayorApi(proof).office(city,controller.signal);
        if(controller.signal.aborted)return;
        if(!response || typeof response.current!=='boolean')throw new CityError(404,'Рабочий кабинет пока недоступен.');
        if(response.desk && response.desk.officeRole!==role)throw new CityError(403,'Ваша роль изменилась. Обновите список городов.');
        setOffice(response);
        setError('');
        const quick=(!response.current || !response.desk) && Date.now()-began<20000;
        timer=setTimeout(readOffice,quick?5000:18000);
      } catch(e) {
        if(!controller.signal.aborted){setOffice(null);setError(message(e));}
      } finally {loading=false;}
    }
    void readOffice();
    document.addEventListener('visibilitychange',readOffice);
    return ()=>{clearTimeout(timer);controller.abort();document.removeEventListener('visibilitychange',readOffice);};
  },[city,proof,role,attempt]);
  if(error)return <div className="error" role="alert">{error}<button onClick={()=>retry(x=>x+1)}>Обновить</button></div>;
  if(!office?.current || !office.desk)return <p className="notice" role="status">Ждём сведения от игрового сервера. Кабинет обновится автоматически.</p>;
  const {projects,treasury,officeRole}=office.desk;
  return <section className="screen-enter" aria-label="Сведения по должности">
    <p className="muted">Только просмотр{office.observedAt && ' · '+when(office.observedAt)}</p>
    {(officeRole==='ADMIN'||officeRole==='TREASURER') && <><h3>Казна</h3><Treasury data={treasury}/></>}
    {(officeRole==='ADMIN'||officeRole==='ENGINEER') && <>
      <h3>Проекты</h3>
      {!projects?.length && <p className="muted">Проектов пока нет.</p>}
      {projects?.map(p=><ProjectSummary key={p.id} project={p}/>)}
    </>}
  </section>;
}
