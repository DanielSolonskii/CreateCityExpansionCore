import { createContext, useContext, useEffect, useRef, useState, type ReactNode } from "react";
import { invoke } from "@tauri-apps/api/core";
import { Ban, Check, ChevronLeft, ChevronRight, LogOut, MessageCircle, Search, Send, Shield, Smile, Users, X } from "lucide-react";
import type { Social } from "./SocialPanel";
import "./community-chat.css";

type Kind = "direct" | "group" | "alliance";
type Room = { type: Kind; id: string; name: string; preview: string; time: number; unread: number; blocked: boolean };
type Line = { id: string; author: string; name: string; text: string; time: number;
  reactions: { emoji: string; count: number; mine: boolean }[] };
type Reply = { actor: string; result: string; rooms: Room[]; messages: Line[]; selected?: string; older: boolean };
type Command = { op: string; type: Kind; target: string | null; page: number;
  text?: string; message?: string; members?: string[] };
const quick = ["👍","❤","🔥","😂","😮","😢","👎","🎉"];
const emojis = [...quick,"😀","😁","🤣","🥰","😎","🤔","🙃","😭","🥹","😅","😡","🤯","👋","🤝","👏","💪","👌","🙏","👀","✨","💯","💎","🏗️","🚂"];
const labels = { direct:"Личный чат", group:"Группа", alliance:"Общий чат городов" };
const key = (room: Pick<Room,"type"|"id">) => room.type + ":" + room.id;
const clock = (time:number) => new Date(time).toLocaleTimeString("ru",{hour:"2-digit",minute:"2-digit"});
const date = (time:number) => new Date(time).toLocaleDateString("ru",{day:"numeric",month:"long",year:"numeric"});

type Drafts = Record<string, string>;
const DraftContext = createContext<[Drafts, React.Dispatch<React.SetStateAction<Drafts>>] | null>(null);

// The account-scoped provider survives page changes, without storing messages on disk.
export function ChatDrafts({ children }: { children: ReactNode }) {
  const state = useState<Drafts>({});
  return <DraftContext.Provider value={state}>{children}</DraftContext.Provider>;
}

function Avatar({room}:{room:Room}) {
  return <span className={"cc-avatar "+room.type}>{room.type==="group"?<Users size={18}/>:room.type==="alliance"?
    <Shield size={18}/>:Array.from(room.name)[0]?.toUpperCase()}</span>;
}

export function CommunityChat({self, social, peer}:{self:string; social:Social; peer:string|null}) {
  const [view,setView] = useState<Reply>();
  const [query,search] = useState("");
  const [creating,create] = useState(false);
  const [title,rename] = useState("");
  const [people,choose] = useState<string[]>([]);
  const [page,setPage] = useState(0);
  const localDrafts = useState<Drafts>({});
  const [drafts,setDrafts] = useContext(DraftContext) ?? localDrafts;
  const [picker,pick] = useState("");
  const [confirm,ask] = useState("");
  const [error,warn] = useState("");
  const [busy,lock] = useState(true);
  const [kind,setKind] = useState<Kind>("direct");
  const input = useRef<HTMLInputElement>(null);
  const log = useRef<HTMLDivElement>(null);
  const serial = useRef(Promise.resolve());
  const generation = useRef(0);
  const bottom = useRef(true);
  const refreshing = useRef(false);
  const room = view?.rooms.find(r=>r.type===kind && r.id===view.selected);
  const current = room ? key(room) : "";
  const draftKey = self + ":" + current;
  const draft = drafts[draftKey] ?? "";
  const limit = kind==="direct"?500:256;
  const friends = social.snapshot?.contacts.filter(c=>c.relation==="FRIEND") ?? [];
  const rooms = view?.rooms.filter(r=>r.name.toLowerCase().includes(query.trim().toLowerCase())) ?? [];
  const last = view?.messages.at(-1);
  function edit(value:string) { setDrafts(prev=>({...prev,[draftKey]:value})); }

  // Serialise foreground actions behind an in-flight refresh. Ignore results from a closed panel.
  function request(cmd:Command, background=false) {
    const epoch = generation.current;
    if (background) refreshing.current = true;
    if (!background) { lock(true); pick(""); ask(""); warn(""); }
    serial.current = serial.current.then(async()=>{
      if (epoch!==generation.current) { if (background) refreshing.current=false; return; }
      try {
        const data = await invoke<Reply>("chat_request",{command:{...cmd,owner:social.owner}});
        if (data?.actor!==self || !Array.isArray(data.rooms) || !Array.isArray(data.messages)) throw "INVALID";
        // A send can finish after navigation. Never erase a newer draft in the same room.
        if (cmd.op === "SEND" && data.result === "ok") {
          setDrafts(previous => {
            if (previous[draftKey] !== draft) return previous;
            const next = { ...previous };
            delete next[draftKey];
            return next;
          });
        }
        if (epoch!==generation.current) return;
        if (data.result!=="ok") {
          if (data.result==="permission" && (cmd.op==="LIST" || cmd.op==="READ")) { setView(undefined); setPage(0); }
          warn(data.result==="permission"?"Нет доступа к этому чату.":
            data.result==="full"?"В чате больше нет места.":
            cmd.op==="SEND"?"Не удалось отправить сообщение. Попробуйте ещё раз.":
            cmd.op==="CREATE"?"Не удалось создать группу. Проверьте название и список участников.":
            "Не удалось обновить чат. Попробуйте ещё раз.");
          return;
        }
        if (!background || cmd.op==="LIST" || cmd.op==="READ") warn("");
        if (!background && (cmd.op==="LIST" || cmd.op==="FIND" || cmd.op==="CREATE")) bottom.current=true;
        if (cmd.op==="SEND") bottom.current=true;
        if (cmd.op==="CREATE" || cmd.op==="FIND") { create(false); rename(""); choose([]); search(""); }
        setKind(cmd.type); setPage(cmd.page); setView(data);
      } catch (reason) {
        if (epoch!==generation.current) return;
        warn(reason==="NOT_FOUND" && cmd.op==="FIND"?"Игрок не найден.": reason==="BUSY"?"Подождите секунду и повторите.":
          background || cmd.op==="LIST" ? "Нет связи с игровым сервером. Пробуем снова…" : "Проверьте чат, прежде чем повторить попытку.");
      } finally {
        if (background) refreshing.current = false;
        else if (epoch===generation.current) lock(false);
      }
    });
  }
  useEffect(()=>{
    request({op:"LIST",type:"direct",target:peer,page:0});
    return ()=>{ generation.current++; };
  },[self,peer,social.owner]);
  useEffect(()=>{
    if (busy || creating) return;
    const timer=window.setInterval(()=>{
      if (document.visibilityState==="hidden" || refreshing.current) return;
      const read=room && room.unread>0 && last && !page && bottom.current && document.hasFocus();
      request({op:read?"READ":"LIST",type:kind,target:room?.id??null,page,message:read?last?.id:undefined},true);
    },room?.unread && !page && bottom.current && document.hasFocus() ? 850:2500);
    return ()=>clearInterval(timer);
  },[view,busy,creating,kind,page,error]);
  useEffect(()=>{
    if (log.current && bottom.current) log.current.scrollTop=log.current.scrollHeight;
  },[current,last?.id,page]);
  useEffect(()=>{ if (!busy && current && !creating) input.current?.focus(); },[busy,current,creating]);

  function action(op:string,text="",message?:string) {
    if (!room || busy) return;
    request({op,type:kind,target:room.id,text,message,page:op==="REACT"?page:0});
  }
  function toggle(value:string) {
    pick(picker===value?"":value);
    if (value!=="emoji" && picker!==value) requestAnimationFrame(()=>
      log.current?.querySelector(".cc-pick")?.scrollIntoView?.({block:"nearest"}));
  }
  return <div className="cc-chat" onKeyDown={e=>{if(e.key==="Escape"){pick("");ask("");create(false);}}}>
    <div className="cc-side">
      <form className="cc-find" onSubmit={e=>{e.preventDefault();if(!busy && query.trim())
        request({op:"FIND",type:"direct",target:null,page:0,text:query.trim()});}}>
        <Search size={16}/><input aria-label="Поиск чатов или игроков" placeholder="Чат или точный ник" value={query} maxLength={32} onChange={e=>search(e.target.value)}/>
        {query && <button title="Найти игрока" disabled={busy}><ChevronRight size={17}/></button>}
      </form>
      <button className="cc-new" disabled={busy} onClick={()=>{create(true);warn("");pick("");ask("");}}><Users size={16}/>Новая группа</button>
      <div className="cc-rooms">{rooms.map(r=><button key={key(r)} disabled={busy} aria-pressed={!creating && current===key(r)}
        onClick={()=>{create(false);request({op:"LIST",type:r.type,target:r.id,page:0});}}>
        <Avatar room={r}/><span><strong>{r.name}</strong><small>{r.blocked?"Заблокирован":r.preview||labels[r.type]}</small></span>
        {r.unread>0 && <b>{r.unread}</b>}
      </button>)}
      {!rooms.length && view && <p>{query?"Нажмите Enter для поиска по нику":"Здесь появятся ваши диалоги"}</p>}</div>
    </div>
    <div className="cc-main">
      {error && <div role="alert">{error}</div>}
      {creating ? <div className="cc-create">
        <div className="cc-head"><strong>Новая группа</strong><button aria-label="Закрыть" onClick={()=>create(false)}><X size={17}/></button></div>
        <input placeholder="Название группы" maxLength={32} value={title} onChange={e=>rename(e.target.value)}/>
        <small>Выберите от 2 до 15 друзей · {people.length} выбрано</small>
        <div className="cc-rooms">{friends.map(f=><button key={f.id} aria-pressed={people.includes(f.id)}
          disabled={busy || people.length>=15&&!people.includes(f.id)}
          onClick={()=>choose(people.includes(f.id)?people.filter(id=>id!==f.id):[...people,f.id])}>{f.name}{people.includes(f.id)&&<Check size={16}/>}</button>)}</div>
        <button className="cc-new" disabled={busy||!title.trim()||people.length<2}
          onClick={()=>request({op:"CREATE",type:"group",target:null,members:people,text:title.trim(),page:0})}>Создать группу</button>
      </div> : !room ? <div className="cc-empty"><MessageCircle size={38}/><strong>{view?"Выберите чат":busy?"Загружаем чаты…":"Чаты сообщества"}</strong>
        <span>Введите ник, чтобы написать игроку, даже если его нет в друзьях.</span></div> : <>
        <div className="cc-head"><Avatar room={room}/><div><strong>{room.name}</strong><small>{labels[kind]}</small></div>
          {kind!=="alliance" && <button disabled={busy} title={kind==="group"?"Выйти из группы":room.blocked?"Разблокировать":"Заблокировать"}
            onClick={()=>ask(kind==="group"?"LEAVE":room.blocked?"UNBLOCK":"BLOCK")}>
            {kind==="group"?<LogOut size={17}/>:<Ban size={17}/>}</button>}
        </div>
        {confirm && <div className="cc-confirm">{confirm==="LEAVE"?"Выйти из группы?":confirm==="BLOCK"?"Заблокировать и удалить из друзей?":"Разблокировать игрока?"}
          <button onClick={()=>action(confirm)}>Да</button><button onClick={()=>ask("")}>Отмена</button></div>}
        {(view?.older || page>0) && <div className="cc-pages">{[[1,"Ранее"],[-1,"Новее"]].map(([d,label])=>
          <button key={label} disabled={busy || (d===1?!view?.older:!page)}
            onClick={()=>request({op:"LIST",type:kind,target:room.id,page:page+Number(d)})}>
            {d===1 && <ChevronLeft size={14}/>}{label}{d===-1 && <ChevronRight size={14}/>}</button>)}</div>}
        <div className="cc-log" ref={log} onScroll={e=>{const el=e.currentTarget;bottom.current=el.scrollHeight-el.scrollTop-el.clientHeight<45;}}>
          {!last && <div className="cc-empty">{room.blocked?"Игрок заблокирован":"Начните разговор"}</div>}
          {view?.messages.map((m,i,all)=><div key={m.id}>
            {(!i||date(all[i-1].time)!==date(m.time)) && <div className="cc-date">{date(m.time)}</div>}
            <div className={"cc-line"+(m.author===self?" own":"")}>
              {kind!=="direct" && m.author!==self && <strong>{m.name}</strong>}
              <div>{m.text}</div>
              <div className="cc-chips">{m.reactions.map(c=><button key={c.emoji} aria-pressed={c.mine} disabled={busy}
                onClick={()=>action("REACT",c.mine?"":c.emoji,m.id)}>{c.emoji} {c.count}</button>)}
                <button aria-label="Реакция" onClick={()=>toggle(m.id)}><Smile size={14}/></button><time>{clock(m.time)}</time></div>
              {picker===m.id && <div className="cc-pick">{quick.map(emoji=><button key={emoji} disabled={busy}
                onClick={()=>action("REACT",m.reactions.some(c=>c.mine&&c.emoji===emoji)?"":emoji,m.id)}>{emoji}</button>)}</div>}
            </div></div>)}
        </div>
        {!room.blocked && <form className="cc-send" onSubmit={e=>{e.preventDefault();if(draft.trim())action("SEND",draft.trim());}}>
          {picker==="emoji" && <div className="cc-pick">{emojis.map(emoji=><button type="button" key={emoji} disabled={busy || draft.length+emoji.length>limit}
            onClick={()=>{const el=input.current;const at=el?.selectionStart??draft.length;edit(draft.slice(0,at)+emoji+draft.slice(el?.selectionEnd??at));
              requestAnimationFrame(()=>{el?.focus();el?.setSelectionRange(at+emoji.length,at+emoji.length);});}}>{emoji}</button>)}</div>}
          <button type="button" aria-label="Эмодзи" disabled={busy} onClick={()=>toggle("emoji")}><Smile size={20}/></button>
          <input ref={input} placeholder="Сообщение…" maxLength={limit} value={draft} readOnly={busy} onChange={e=>edit(e.target.value)}/>
          <button aria-label="Отправить" disabled={busy||!draft.trim()}><Send size={18}/></button>
        </form>}
      </>}
    </div>
  </div>;
}
