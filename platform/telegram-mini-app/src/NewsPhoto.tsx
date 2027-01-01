import {useEffect,useState} from 'react';

const limit=8*1024*1024;

export default function NewsPhoto({id,proof}:{id:string;proof:string}){
  const [url,setUrl]=useState<string|null>(null);
  const [failed,setFailed]=useState(false);
  const [attempt,setAttempt]=useState(0);
  useEffect(()=>{
    const controller=new AbortController();
    const timer=setTimeout(()=>controller.abort(),15000);
    let object:string|undefined;
    let active=true;
    setUrl(null);
    setFailed(false);
    void fetch('/api/mini-app/media/'+encodeURIComponent(id),{
      headers:{Authorization:'tma '+proof},credentials:'omit',cache:'no-store',redirect:'error',signal:controller.signal
    }).then(async response=>{
      const type=response.headers.get('content-type')?.split(';')[0];
      if(!response.ok || (type!=='image/jpeg'&&type!=='image/png') || Number(response.headers.get('content-length'))>limit)throw Error();
      const blob=await response.blob();
      if(!active)return;
      if(!blob.size||blob.size>limit)throw Error();
      object=URL.createObjectURL(blob);
      setUrl(object);
    }).catch(()=>{if(active)setFailed(true);}).finally(()=>clearTimeout(timer));
    return()=>{
      active=false;
      clearTimeout(timer);
      controller.abort();
      if(object)URL.revokeObjectURL(object);
    };
  },[id,proof,attempt]);
  if(failed)return <div role="status" className="muted">Фото не загрузилось.
    <button className="text-link" onClick={()=>setAttempt(a=>a+1)}>Загрузить ещё раз</button>
  </div>;
  return url?<img src={url} alt="Фото публикации RE:CREATED" onError={()=>setFailed(true)}/>
    :<p className="muted" role="status">Загружаем фото…</p>;
}
