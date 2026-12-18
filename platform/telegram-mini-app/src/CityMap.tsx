import {useEffect,useLayoutEffect,useRef,useState} from 'react';

type MapData={id:string;size:number;x:number;z:number;step:number;png:string;plots:[number,number][]};

function perimeter(data:MapData){
  const claimed=new Set(data.plots.map(([x,z])=>x+','+z));
  const edges:string[]=[];
  for(const [x,z] of data.plots){
    const left=(x*50-data.x)/data.step,top=(z*50-data.z)/data.step,side=50/data.step;
    if(!claimed.has(x+','+(z-1)))edges.push(`M${left} ${top}h${side}`);
    if(!claimed.has(x+','+(z+1)))edges.push(`M${left} ${top+side}h${side}`);
    if(!claimed.has((x-1)+','+z))edges.push(`M${left} ${top}v${side}`);
    if(!claimed.has((x+1)+','+z))edges.push(`M${left+side} ${top}v${side}`);
  }
  return edges.join(' ');
}

export default function CityMap({id,name,proof}:{id:string;name:string;proof:string}){
  const [data,setData]=useState<MapData|null>(null),[error,setError]=useState(''),[revision,retry]=useState(0),[zoom,setZoom]=useState(1);
  const frame=useRef<HTMLDivElement>(null);
  useEffect(()=>{
    const controller=new AbortController();
    async function load(){
      try{
        const r=await fetch('/api/mini-app/city-map/'+encodeURIComponent(id),{headers:{Authorization:'tma '+proof},credentials:'omit',cache:'no-store',redirect:'error',signal:controller.signal});
        if(!r.ok)throw Error(r.status===404||r.status===403?'Карта города недоступна для этого аккаунта.':'Свежая карта пока недоступна.');
        const next:MapData=await r.json();
        if(next.id!==id||!Array.isArray(next.plots)||!next.png)throw Error('Не удалось прочитать карту.');
        if(!controller.signal.aborted){setData(next);setError('');}
      }catch(e){if(!controller.signal.aborted){setData(null);setError(e instanceof Error?e.message:'Не удалось загрузить карту.');}}
    }
    void load();const timer=setInterval(load,45000);
    return ()=>{controller.abort();clearInterval(timer);};
  },[id,proof,revision]);
  useLayoutEffect(()=>{const el=frame.current;if(el){el.scrollLeft=(el.scrollWidth-el.clientWidth)/2;el.scrollTop=(el.scrollHeight-el.clientHeight)/2;}},[zoom,Boolean(data)]);
  if(error)return <div role="alert">{error} <button onClick={()=>retry(r=>r+1)}>Повторить</button></div>;
  if(!data)return <p role="status">Загружаем карту…</p>;
  return <section aria-label={'Карта города '+name}>
    <div className="city-map-frame" ref={frame}><svg role="img" aria-label={'Территория города '+name} style={{width:zoom*100+'%'}} viewBox={`0 0 ${data.size} ${data.size}`}>
      <image width={data.size} height={data.size} href={'data:image/png;base64,'+data.png}/>
      <path d={perimeter(data)} fill="none" stroke="#181710" strokeWidth="5" vectorEffect="non-scaling-stroke"/>
      <path d={perimeter(data)} fill="none" stroke="#ffe59a" strokeWidth="2" vectorEffect="non-scaling-stroke"/>
    </svg></div>
    <div className="action-row"><button disabled={zoom===1} onClick={()=>setZoom(1)}>Весь город</button><button disabled={zoom===4} onClick={()=>setZoom(z=>z*2)}>Приблизить</button></div>
    <small>Золотая линия — граница города. Тёмные участки ещё не обследованы.</small>
  </section>;
}
