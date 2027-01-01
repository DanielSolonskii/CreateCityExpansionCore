import { useEffect, useRef, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import { Bell, Check, MessageCircle, UserPlus, Users } from "lucide-react";

type Contact = { id: string; name: string; online: boolean; relation: "FRIEND" | "INCOMING" | "OUTGOING" };
type Notice = { id: string; name: string; kind: string; time: number; read: boolean };
type View = {
  owner: string;
  snapshot: { revision: number; contacts: Contact[]; events: Notice[] } | null;
  pending: boolean;
  result: string | null;
  reports: { status: string; time: number }[];
};

function validView(view: View, owner: string) {
  if (view?.owner !== owner || !Array.isArray(view.reports) ||
      !view.reports.every(report => typeof report?.status === "string" && Number.isFinite(report.time))) return false;
  const snapshot = view.snapshot;
  return snapshot === null || (Number.isSafeInteger(snapshot?.revision) &&
    Array.isArray(snapshot.contacts) && snapshot.contacts.every(c =>
      typeof c?.id === "string" && typeof c.name === "string" &&
      typeof c.online === "boolean" && ["FRIEND", "INCOMING", "OUTGOING"].includes(c.relation)) &&
    Array.isArray(snapshot.events) && snapshot.events.every(e =>
      typeof e?.id === "string" && typeof e.name === "string" && typeof e.kind === "string" &&
      typeof e.read === "boolean" && Number.isFinite(e.time)));
}

export function useSocial(owner: string) {
  const [view, setView] = useState<View>();
  const [unavailable, setUnavailable] = useState(false);
  const [attempt, refresh] = useState(0);
  const [sending, setSending] = useState(false);
  const [error, setError] = useState("");
  const session = useRef(0);
  const current = view?.owner === owner ? view : undefined;
  useEffect(() => {
    setView(undefined);
    setUnavailable(false);
    setError("");
    setSending(false);
    return () => { session.current++; };
  }, [owner]);
  useEffect(() => {
    if (!owner || sending) return;
    let active = true;
    let timer: number;
    async function load() {
      let delay = 12000;
      try {
        const result = await invoke<View>("social_view");
        if (!active) return;
        if (!validView(result, owner)) throw new Error();
        setUnavailable(false);
        setView(result);
        if (result.pending || (!result.snapshot && result.result !== "timeout")) delay = 2500;
      } catch {
        if (active) { setView(undefined); setUnavailable(true); }
      } finally {
        if (active) timer = window.setTimeout(load, delay);
      }
    }
    void load();
    return () => { active = false; window.clearTimeout(timer); };
  }, [owner, attempt, sending]);

  const snapshot = current?.snapshot;
  const busy = sending || !!current?.pending;
  async function act(kind: string, target: string) {
    if (!snapshot || busy) return;
    const started = session.current;
    setSending(true);
    setError("");
    try {
      await invoke("social_action", { owner, kind, target, revision: snapshot.revision });
      if (started !== session.current) return;
      setView(prev => prev?.owner === owner ? { ...prev, pending: true, result: null } : prev);
    } catch (e) {
      if (started !== session.current) return;
      setError(String(e) === "STALE" ? "Список изменился. Попробуйте ещё раз." :
        String(e) === "BUSY" ? "Подождите пару секунд." : "Не удалось сохранить изменения. Попробуйте снова.");
    } finally {
      if (started === session.current) {
        setSending(false);
        refresh(n => n + 1);
      }
    }
  }
  const status = error || (busy ? "Обновляем список…" : current?.result === "timeout" ?
    "Проверьте, появились ли изменения в списке, прежде чем повторить попытку." : current?.result === "full" ?
    "Список контактов заполнен." : current?.result && current.result !== "ok" ?
    "Не удалось сохранить изменения. Проверьте обновлённый список." : !owner ? "Профиль игрока пока недоступен." :
    unavailable ? "Не удалось получить список друзей. Повторим попытку автоматически." :
    !snapshot ? "Загружаем друзей и уведомления…" : "");
  return { owner, snapshot, reports: current?.reports ?? [], act, busy, status,
    unread: snapshot?.events.filter(e => !e.read).length ?? 0 };
}
export type Social = Omit<ReturnType<typeof useSocial>, "owner"> & {owner?: string};
export type Tab = "online" | "friends" | "chats" | "inbox";

export function SocialTabs({ tab, change, social }: { tab: Tab; change: (t: Tab) => void; social: Social }) {
  return <div className="social-tabs">
    <button aria-pressed={tab==="online"} onClick={()=>change("online")}>Онлайн</button>
    <button aria-pressed={tab==="chats"} onClick={()=>change("chats")}><MessageCircle size={16}/>Чаты</button>
    <button aria-pressed={tab==="friends"} onClick={()=>change("friends")}><Users size={16}/>Друзья
      {social.snapshot?.contacts.some(c=>c.relation==="INCOMING") && <i/>}</button>
    <button aria-pressed={tab==="inbox"} onClick={()=>change("inbox")}><Bell size={16}/>Уведомления
      {social.unread > 0 && <b>{social.unread}</b>}</button>
  </div>;
}

export function FriendActions({ social, id }: { social: Social; id: string }) {
  const [confirm, ask] = useState(false);
  const relation = social.snapshot?.contacts.find(c => c.id === id)?.relation;
  if (!social.snapshot) return null;
  const action = (kind: string, label: string) =>
    <button disabled={social.busy} onClick={()=>{ ask(false); void social.act(kind,id); }}>
      {kind==="REQUEST" && <UserPlus size={16}/>}{label}
    </button>;
  return <div className="social-actions">
    {relation==="INCOMING" ? <>{action("ACCEPT","Принять")}{action("DECLINE","Отклонить")}</> :
      relation==="OUTGOING" ? action("CANCEL","Отменить заявку") :
      relation==="FRIEND" ? confirm ? <>{action("REMOVE","Подтвердить удаление")}<button onClick={()=>ask(false)}>Назад</button></> :
      <button onClick={()=>ask(true)}>Удалить из друзей</button> : action("REQUEST","Добавить в друзья")}
  </div>;
}

const labels: Record<string,string> = {
  friend_request: "Заявка в друзья", friend_accepted: "Заявка принята", friend_request_closed: "Заявка закрыта",
  message: "Новое сообщение", group_message: "Сообщение в группе", city_invite: "Приглашение в город", city_joined: "Вступление в город",
  city_declined: "Приглашение отклонено", alliance_message: "Сообщение в общем чате городов", project_return: "Проект возвращён",
  project_update: "Обновление проекта", IN_PROGRESS: "Обращение в работе", CLOSED: "Обращение закрыто",
  REJECTED: "Обращение отклонено"
};

export function SocialPanel({ social, tab, open, write }: { social: Social; tab: Tab; open: (id: string)=>void; write?: (id: string)=>void }) {
  const contacts = social.snapshot?.contacts ?? [];
  const notices = [...(social.snapshot?.events ?? []), ...social.reports.map((r,i) => ({
    ...r, id: "report"+i, kind: r.status, read: true, name: "Администрация"
  }))].sort((a,b)=>b.time-a.time);
  return <div className="social-panel">
    {social.status && <p role="status">{social.status}</p>}
    {tab==="friends" ? <>
      {social.snapshot && !contacts.length && <p>Добавьте друга из карточки игрока в разделе «Онлайн».</p>}
      {(["INCOMING","FRIEND","OUTGOING"] as const).map(relation => {
        const rows = contacts.filter(c=>c.relation===relation).sort((a,b)=>Number(b.online)-Number(a.online));
        return rows.length ? <section key={relation}>
          <h3>{{INCOMING:"Входящие заявки", FRIEND:"Мои друзья", OUTGOING:"Отправленные заявки"}[relation]} · {rows.length}</h3>
          {rows.map(c=><div className="social-row" key={c.id}>
            <div>{c.online ? <button onClick={()=>open(c.id)}>{c.name}</button> : <strong>{c.name}</strong>}
            <small className={c.online?"live":""}>{c.online?"В сети":"Не в сети"}</small></div>
            {write && <button onClick={()=>write(c.id)}>Написать</button>}
            <FriendActions id={c.id} social={social}/>
          </div>)}
        </section> : null;
      })}
    </> : <>
      {social.snapshot && !notices.length && <p>Уведомлений пока нет</p>}
      {notices.map(e=><div className="social-row" key={e.id}>
        <div><strong>{labels[e.kind] ?? "Событие сервера"}</strong> {e.name}
          <small>{new Date(e.time).toLocaleString("ru-RU",{day:"numeric",month:"long",hour:"2-digit",minute:"2-digit"})}</small></div>
        {!e.read && <button disabled={social.busy} onClick={()=>void social.act("READ",e.id)}><Check size={15}/>Прочитано</button>}
      </div>)}
    </>}
  </div>;
}
