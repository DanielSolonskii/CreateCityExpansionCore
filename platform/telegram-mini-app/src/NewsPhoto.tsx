import {useEffect,useState} from 'react';
export default function NewsPhoto({id,proof}:{id:string;proof:string}){
 const [url,setUrl]=useState<string|null>(null);
 useEffect(()=>{const abort=new AbortController();let object:string|null=null,active=true;
 void fetch(`/api/mini-app/media/${encodeURIComponent(id)}`,{headers:{Authorization:`tma ${proof}`},credentials:'omit',cache:'no-store',redirect:'error',signal:abort.signal}).then(async r=>{if(!r.ok||!['image/jpeg','image/png'].includes(r.headers.get('content-type')??''))return;const blob=await r.blob();if(active&&blob.size<=8*1024*1024){object=URL.createObjectURL(blob);setUrl(object);}}).catch(()=>{});
 return()=>{active=false;abort.abort();if(object)URL.revokeObjectURL(object);};},[id,proof]);
 return url?<img style={{width:'100%',borderRadius:18,height:'auto'}} src={url} alt="Фото публикации RE:CREATED"/>:<p className="muted">Фото доступно в публикации бота; здесь оно появится после загрузки.</p>;
}
