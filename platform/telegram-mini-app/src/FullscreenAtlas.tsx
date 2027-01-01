import {useEffect,useLayoutEffect,useRef,useState} from 'react';
import {createPortal} from 'react-dom';

type Plot=[number,number];
type Anchor={id:string;x:number;z:number;size:number;step:number;png:string;plots:Plot[]};
type Tile={x:number;z:number;span:number;png:string};
type City={id:string;name:string;x:number;z:number;color:number;plots:Plot[]};
type Mark={kind:string;label:string;x:number;z:number};
type Rail={x:number;z:number;toX:number;toZ:number};
type View={tiles:Tile[];cities:City[]};
type Camera={x:number;z:number;scale:number};
type Point={x:number;y:number};
const clamp=(v:number,a:number,b:number)=>Math.max(a,Math.min(v,b));
function outline(plots:Plot[]){
  const owned=new Set(plots.map(p=>p.join(','))),edges=[];
  for(const [x,z] of plots){
    const l=x*50,t=z*50;
    if(!owned.has(x+','+(z-1)))edges.push(`M${l} ${t}h50`);
    if(!owned.has(x+','+(z+1)))edges.push(`M${l} ${t+50}h50`);
    if(!owned.has((x-1)+','+z))edges.push(`M${l} ${t}v50`);
    if(!owned.has((x+1)+','+z))edges.push(`M${l+50} ${t}v50`);
  }
  return edges.join(' ');
}
const style:Record<string,[string,string]>={self:['●','#fff'],friend:['●','#88e4ae'],train:['◆','#ffc074'],station:['■','#a1c9ff']};
export default function FullscreenAtlas({id,name,proof,onClose}:{id:string;name:string;proof:string;onClose:()=>void}){
  const [loaded,setLoaded]=useState<{proof:string;anchor:Anchor}|null>(null);
  const anchor=loaded?.proof===proof && loaded.anchor.id===id ? loaded.anchor : null;
  const [view,setView]=useState<View>({tiles:[],cities:[]});
  const [live,setLive]=useState<{markers:Mark[];rails:Rail[]}|null>(null);
  const [error,setError]=useState(''),[viewError,setViewError]=useState(false),[revision,retry]=useState(0);
  const [camera,move]=useState<Camera|null>(null),[size,resize]=useState({w:320,h:500});
  const box=useRef<SVGSVGElement>(null),exitButton=useRef<HTMLButtonElement>(null);
  const points=useRef(new Map<number,Point>()),close=useRef(onClose);close.current=onClose;
  const [label,setLabel]=useState('');
  useEffect(()=>{
    const back=(e:Event)=>{e.preventDefault();close.current();};
    const esc=(e:KeyboardEvent)=>{if(e.key==='Escape')close.current();};
    const previous=document.activeElement as HTMLElement;const overflow=document.body.style.overflow;
    document.body.style.overflow='hidden';exitButton.current?.focus();
    window.addEventListener('atlas-back',back);window.addEventListener('keydown',esc);
    return ()=>{document.body.style.overflow=overflow;window.removeEventListener('atlas-back',back);window.removeEventListener('keydown',esc);previous?.focus();};
  },[]);
  useLayoutEffect(()=>{
    const measure=()=>{const r=box.current?.getBoundingClientRect();if(r&&r.width>0&&r.height>0)resize({w:r.width,h:r.height});};
    measure();window.addEventListener('resize',measure);return ()=>window.removeEventListener('resize',measure);
  },[]);
  const home=(a:Anchor)=>({x:a.x+a.size*a.step/2,z:a.z+a.size*a.step/2,scale:a.size*a.step/Math.min(size.w,size.h)});
  const cam=camera??(anchor?home(anchor):{x:0,z:0,scale:1});
  async function get<T>(suffix:string,signal:AbortSignal):Promise<T>{
    const res=await fetch('/api/mini-app/city-map/'+encodeURIComponent(id)+suffix,{headers:{Authorization:'tma '+proof},credentials:'omit',cache:'no-store',redirect:'error',signal:AbortSignal.any([signal,AbortSignal.timeout(6000)])});
    if(!res.ok){const failure=Object.assign(new Error('Карта временно недоступна.'),{status:res.status});throw failure;}
    return res.json();
  }
  function denied(e:unknown){const status=(e as {status?:number})?.status;return status===401||status===403||status===404;}
  function clearMap(reason:string){
    setLoaded(null);
    setView({tiles:[],cities:[]});
    setLive(null);
    setLabel('');
    move(null);
    setViewError(false);
    setError(reason);
  }
  useEffect(()=>{
    const c=new AbortController();
    clearMap('');
    get<Anchor>('',c.signal).then(a=>{
      if(c.signal.aborted)return;
      if(a?.id!==id){setError('Не удалось открыть карту этого города.');return;}
      setLoaded({proof,anchor:a});
    }).catch(e=>{
      if(!c.signal.aborted)setError(denied(e)?'Нет доступа к карте этого города.':'Не удалось открыть карту.');
    });
    return ()=>c.abort();
  },[id,proof,revision]);
  const radius=Math.min(8192,Math.max(32,Math.ceil(Math.max(size.w,size.h)*cam.scale*.56)));
  const x=Math.round(cam.x),z=Math.round(cam.z);
  useEffect(()=>{
    if(!anchor||error)return;const c=new AbortController();
    const timer=setTimeout(()=>{get<View>(`/view?x=${x}&z=${z}&radius=${radius}`,c.signal).then(v=>{
      if(!c.signal.aborted){setView(v);setViewError(false);}
    }).catch(e=>{
      if(c.signal.aborted)return;
      if(denied(e))clearMap('Нет доступа к карте этого города.');
      else setViewError(true);
    });},120);
    return ()=>{clearTimeout(timer);c.abort();};
  },[anchor,x,z,radius,proof,revision,error]);
  useEffect(()=>{
    if(!anchor||error)return;const c=new AbortController();let busy=false;
    const load=async()=>{if(busy)return;if(document.hidden){setLive(null);return;}busy=true;try{
      const data=await get<{markers:Mark[];rails:Rail[];time:number}>('/live',c.signal);
      if(!c.signal.aborted)setLive(data);
    }catch(e){
      if(c.signal.aborted)return;
      if(denied(e))clearMap('Нет доступа к карте этого города.');
      else {setLive(null);setLabel('');}
    }finally{busy=false;}};
    void load();const t=setInterval(load,3000);document.addEventListener('visibilitychange',load);
    return ()=>{clearInterval(t);c.abort();document.removeEventListener('visibilitychange',load);};
  },[anchor,proof,error]);
  const change=(old:Point,next:Point,ratio:number)=>{
    if(!anchor)return;
    move(c=>{const current=c??cam;const scale=clamp(current.scale*ratio,.12,15000/Math.max(size.w,size.h));
      return {x:clamp(current.x+(old.x-size.w/2)*current.scale-(next.x-size.w/2)*scale,-29999984,29999984),
        z:clamp(current.z+(old.y-size.h/2)*current.scale-(next.y-size.h/2)*scale,-29999984,29999984),scale};});
  };
  const zoom=(ratio:number)=>change({x:size.w/2,y:size.h/2},{x:size.w/2,y:size.h/2},ratio);
  const local=(cx:number,cy:number)=>{const r=box.current!.getBoundingClientRect();return {x:cx-r.left,y:cy-r.top};};
  const geometry=(ps:Point[])=>({center:{x:ps.reduce((s,p)=>s+p.x,0)/ps.length,y:ps.reduce((s,p)=>s+p.y,0)/ps.length},dist:ps.length===2?Math.hypot(ps[1].x-ps[0].x,ps[1].y-ps[0].y):1});
  const w=size.w*cam.scale,h=size.h*cam.scale;
  const drawCity=(c:City)=>{
    const own=c.id===id,color=own?'#ffe59a':'#'+c.color.toString(16).padStart(6,'0');
    return <g key={c.id}><path d={outline(c.plots)} fill="none" stroke={color} strokeWidth={own?3:2} vectorEffect="non-scaling-stroke"/>
      <circle cx={c.x} cy={c.z} r={4*cam.scale} fill={color}/><text x={c.x+7*cam.scale} y={c.z-6*cam.scale} fontSize={13*cam.scale} className="atlas-label">{c.name}</text></g>;
  };
  return createPortal(<div role="dialog" aria-modal="true" aria-label={'Карта города '+name} className="atlas-dialog">
    <div className="atlas-bar"><strong>{name}</strong><button ref={exitButton} onClick={onClose}>Закрыть</button></div>
    <svg ref={box} role="img" aria-label={'Территория города '+name} className="atlas-surface" viewBox={`${cam.x-w/2} ${cam.z-h/2} ${w} ${h}`} preserveAspectRatio="none"
      onPointerDown={e=>{if(points.current.size>=2)return;box.current!.setPointerCapture(e.pointerId);points.current.set(e.pointerId,local(e.clientX,e.clientY));}}
      onPointerMove={e=>{if(!points.current.has(e.pointerId))return;const before=geometry([...points.current.values()]);points.current.set(e.pointerId,local(e.clientX,e.clientY));const after=geometry([...points.current.values()]);change(before.center,after.center,before.dist>0&&after.dist>0?before.dist/after.dist:1);}}
      onLostPointerCapture={e=>{points.current.delete(e.pointerId);}} onPointerUp={e=>{points.current.delete(e.pointerId);}} onPointerCancel={e=>{points.current.delete(e.pointerId);}}
      onWheel={e=>{const p=local(e.clientX,e.clientY);change(p,p,Math.exp(clamp(e.deltaY,-250,250)*.002));}}>
      {!error&&anchor&&<>
        {view.tiles.map(t=><image key={t.x+','+t.z} x={t.x} y={t.z} width={t.span} height={t.span} href={'data:image/png;base64,'+t.png}/>)}
        <image x={anchor.x} y={anchor.z} width={anchor.size*anchor.step} height={anchor.size*anchor.step} href={'data:image/png;base64,'+anchor.png}/>
        {live&&<path d={live.rails.map(r=>`M${r.x} ${r.z}L${r.toX} ${r.toZ}`).join(' ')} fill="none" stroke="#adb9c8" strokeWidth="1.25" vectorEffect="non-scaling-stroke"/>}
        {view.cities.map(drawCity)}
        {!view.cities.length&&<path d={outline(anchor.plots)} fill="none" stroke="#ffe59a" strokeWidth="2" vectorEffect="non-scaling-stroke"/>}
        {live?.markers.map((m,i)=><g key={i} onPointerDown={()=>setLabel(m.label)}><circle cx={m.x} cy={m.z} r={7*cam.scale} fill={style[m.kind]?.[1]??'#ddd'} stroke="#191d20" strokeWidth={2*cam.scale}/><text x={m.x+9*cam.scale} y={m.z+4*cam.scale} fontSize={12*cam.scale} className="atlas-label">{m.label}</text></g>)}
      </>}
    </svg>
    {error?<div className="atlas-hint" role="alert">{error} <button onClick={()=>retry(r=>r+1)}>Повторить</button></div>:!anchor?<div className="atlas-hint">Загружаем карту…</div>:<div className="atlas-hint">{viewError?'Не удалось обновить местность':!live?'Нет свежих данных о движении':label||'Игроки · поезда · станции'}</div>}
    <div className="atlas-tools"><button aria-label="Отдалить" onClick={()=>zoom(1.6)}>−</button><button onClick={()=>{move(null);setLabel('');}}>Мой город</button><button aria-label="Приблизить" onClick={()=>zoom(.625)}>+</button></div>
  </div>,document.body);
}

