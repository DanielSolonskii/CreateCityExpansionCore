import { useEffect, useRef, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import { RotateCw, Shirt, Upload, X } from "lucide-react";
import "./skin-editor.css";

type Draft = { url: string; pixels: string; legacy: boolean; slim: boolean };
const invalid = "Выберите PNG размером 64 × 64 или 64 × 32 пикселя.";
class SkinFormatError extends Error {}

// A slim arm has two unused columns at the end of its back face.
function hasSlimArms(pixels: Uint8ClampedArray): boolean {
  const alpha = (x:number,y:number) => pixels[(y*64+x)*4+3];
  return [[54,20],[46,52]].every(([x,y]) => {
    let painted = false;
    for (let row=y; row<y+12; row++) {
      if (alpha(x,row) || alpha(x+1,row)) return false;
      if (alpha(x-1,row)) painted = true;
    }
    return painted;
  });
}

export async function decodeSkin(file: File): Promise<Draft> {
  if (file.size > 131072) throw new SkinFormatError("Размер файла не должен превышать 128 КБ.");
  const bytes = new Uint8Array(await file.arrayBuffer());
  const view = new DataView(bytes.buffer);
  if (bytes.length < 33 || view.getUint32(0) !== 0x89504e47 || view.getUint32(4) !== 0x0d0a1a0a ||
      view.getUint32(12) !== 0x49484452 || view.getUint32(16) !== 64 || ![32,64].includes(view.getUint32(20)))
    throw new SkinFormatError(invalid);
  const canvas = document.createElement("canvas");
  canvas.width = canvas.height = 64;
  const ctx = canvas.getContext("2d", { willReadFrequently: true });
  if (!ctx) throw new SkinFormatError("Не удалось открыть редактор скинов. Перезапустите лаунчер.");
  const image = await createImageBitmap(file).catch(() => { throw new SkinFormatError(invalid); });
  const legacy = image.height === 32;
  try {
    if (image.width !== 64 || image.height !== view.getUint32(20)) throw new SkinFormatError(invalid);
    ctx.drawImage(image, 0, 0);
    if (legacy) {
      // The old layout reuses mirrored right limbs for the left side.
      ctx.save();
      ctx.scale(-1,1);
      for (const [from,to] of [[0,16],[40,32]]) {
        for (const [sx,sy,dx,w,h] of [[4,0,4,4,4],[8,0,8,4,4],[0,4,8,4,12],
          [4,4,4,4,12],[8,4,0,4,12],[12,4,12,4,12]]) {
          ctx.drawImage(image,from+sx,16+sy,w,h,-to-dx-w,48+sy,w,h);
        }
      }
      ctx.restore();
      const hat = ctx.getImageData(32,0,32,16).data;
      if (hat.every((v,i)=>i%4!==3 || v>=128)) ctx.clearRect(32,0,32,16);
    }
  } finally { image.close(); }
  const pixels=ctx.getImageData(0,0,64,64);
  const slim = !legacy && hasSlimArms(pixels.data);
  let visible=false;
  for (let i=0;i<pixels.data.length;i+=4) {
    const x=i/4%64, y=Math.floor(i/256);
    if ((y<16 && x<32) || (y>=16 && y<32) || (y>=48 && x>=16 && x<48)) {
      if (pixels.data[i+3]) visible=true;
      pixels.data[i+3]=255;
    }
  }
  if (!visible) throw new SkinFormatError("Основной слой скина пуст.");
  ctx.putImageData(pixels,0,0);
  return { url:canvas.toDataURL(), pixels:btoa(String.fromCharCode(...pixels.data)), slim, legacy };
}

function Preview({ url, slim, back }: { url?: string | null; slim: boolean; back: boolean }) {
  const ref = useRef<HTMLCanvasElement>(null);
  useEffect(()=>{
    const canvas=ref.current;
    if (!canvas || !url) return;
    const ctx=canvas.getContext("2d")!;
    ctx.clearRect(0,0,16,32);
    const image=new Image();
    image.onload=()=>{
      const arm=slim?3:4;
      function part(x:number,y:number,w:number,h:number,u:number,v:number,depth:number,ox:number,oy:number) {
        const shift=back?w+depth:0;
        const dest=back?16-x-w:x;
        ctx.drawImage(image,u+shift,v,w,h,dest,y,w,h);
        if (image.height===64 || y===0) ctx.drawImage(image,ox+shift,oy,w,h,dest,y,w,h);
      }
      part(4,0,8,8,8,8,8,40,8);
      part(4,8,8,12,20,20,4,20,36);
      part(4-arm,8,arm,12,44,20,4,44,36);
      part(4,20,4,12,4,20,4,4,36);
      if (image.height===32) {
        ctx.save(); ctx.translate(16,0); ctx.scale(-1,1);
        part(4-arm,8,arm,12,44,20,4,44,36);
        part(4,20,4,12,4,20,4,4,36);
        ctx.restore();
      } else {
        part(12,8,arm,12,36,52,4,52,52);
        part(8,20,4,12,20,52,4,4,52);
      }
    };
    image.src=url;
    return ()=>{ image.onload=null; };
  },[url,slim,back]);
  return url ? <canvas key={String(back)} ref={ref} width={16} height={32} aria-label={back?"Вид сзади":"Вид спереди"}/> :
    <Shirt size={64} strokeWidth={1}/>;
}

type Props = { owner:string; character:string; skin?:string|null; custom?:{slim:boolean}|null; onRefresh:()=>void };
export function SkinEditor({owner,character,skin,custom,onRefresh}:Props) {
  const dialog=useRef<HTMLDialogElement>(null);
  const input=useRef<HTMLInputElement>(null);
  const [draft,setDraft]=useState<Draft>();
  const [back,turn]=useState(false);
  const [choice,setSlim]=useState<boolean>();
  const [detected,setDetected]=useState({url:"",slim:false,legacy:false});
  useEffect(()=>{
    if (!skin || custom) return;
    const image=new Image();
    image.onload=()=>{
      const canvas=document.createElement("canvas");
      canvas.width=canvas.height=64;
      const ctx=canvas.getContext("2d");
      if (!ctx) return;
      ctx.drawImage(image,0,0);
      setDetected({url:skin,legacy:image.height===32,slim:image.height===64 && hasSlimArms(ctx.getImageData(0,0,64,64).data)});
    };
    image.src=skin;
    return ()=>{image.onload=null;};
  },[skin,custom]);
  const slim=choice ?? draft?.slim ?? custom?.slim ?? (detected.url===skin && detected.slim);
  const legacy=draft?.legacy ?? (detected.url===skin && detected.legacy);
  const [busy,lock]=useState(false);
  const [reset,confirmReset]=useState(false);
  const [error,fail]=useState("");
  const [done,finish]=useState(false);

  async function pick(file:File) {
    lock(true); fail(""); confirmReset(false);
    setDraft(undefined); setSlim(undefined); turn(false);
    try {
      const next=await decodeSkin(file);
      setDraft(next);
    } catch (e) {
      fail(e instanceof SkinFormatError ? e.message : "Не удалось прочитать файл скина. Выберите другой PNG.");
    }
    finally { lock(false); }
  }
  async function save() {
    if (busy || (!reset && !draft)) return;
    lock(true); fail("");
    try {
      await invoke("skin_change",{owner, character, pixels:reset?null:draft!.pixels, slim:!reset && slim, reset});
      finish(true); onRefresh();
    } catch (e) {
      const messages:Record<string,string>={INVALID_DEVICE:"Войдите в аккаунт заново.",INVALID_SKIN:invalid,
        UPDATE_REQUIRED:"Для загрузки скинов нужно обновление сервера.", RATE_LIMITED:"Подождите немного и повторите."};
      fail(messages[String(e)] ?? "Не удалось сохранить скин. Проверьте соединение и повторите.");
    } finally { lock(false); }
  }

  return <>
    <button onClick={()=>{setDraft(undefined); turn(false); setSlim(undefined); confirmReset(false);
      finish(false); fail(""); dialog.current?.showModal();}}><Shirt size={16}/>Скин</button>
    <dialog className="skin-editor" ref={dialog} aria-label="Скин персонажа" onCancel={e=>{if(busy)e.preventDefault();}}>
      <header><h2>Скин персонажа</h2><button aria-label="Закрыть" disabled={busy} onClick={()=>dialog.current?.close()}><X size={17}/></button></header>
      {done ? <div role="status"><p>{reset?"Загруженный скин удалён.":"Скин сохранён."} Изменения появятся в игре при следующем входе на сервер.</p>
        <button onClick={()=>dialog.current?.close()}>Готово</button></div> :
      <div className="skin-body">
        <div className="skin-preview">
          <Preview url={draft?.url ?? skin} slim={slim} back={back}/>
          {(draft || skin) && <button onClick={()=>turn(!back)}><RotateCw size={15}/>{back?"Спереди":"Сзади"}</button>}
        </div>
        <div className="skin-controls">
          {reset ? <><strong>Вернуть игровой скин?</strong><p>Загруженный файл будет удалён из профиля.</p>
            <button disabled={busy} onClick={()=>confirmReset(false)}>Отмена</button></> :
          <>
            <input ref={input} hidden type="file" accept=".png,image/png" aria-label="Файл скина" onChange={e=>{
              const file=e.target.files?.[0]; e.target.value=""; if(file) void pick(file);
            }}/>
            <button disabled={busy} onClick={()=>input.current?.click()}><Upload size={16}/>{draft?"Выбрать другой":"Выбрать PNG"}</button>
            <small>64 × 64 или 64 × 32 · до 128 КБ</small>
            <strong>Модель рук</strong>
            <div className="skin-model">{["Steve","Alex"].map((name,i)=>
              <button key={name} disabled={busy || !draft || legacy} aria-pressed={slim===!!i}
                onClick={()=>setSlim(!!i)}>{name}</button>)}</div>
            <small>{legacy?"Для 64 × 32 доступна только модель Steve.":"Steve — обычные, Alex — узкие."}</small>
            {custom && <button disabled={busy} onClick={()=>{confirmReset(true);fail("");}}>Вернуть игровой скин</button>}
          </>}
          {error && <p role="alert">{error}</p>}
          <button className="skin-save" disabled={busy || (!draft && !reset)} onClick={save}>
            {busy?"Обработка…":reset?"Удалить скин":"Сохранить скин"}</button>
        </div>
      </div>}
    </dialog>
  </>;
}
