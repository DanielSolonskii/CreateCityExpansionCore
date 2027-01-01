import { useEffect, useRef, useState } from "react";
import { ArrowUpRight, Check, Copy, MapPin, RefreshCw, Search, Users } from "lucide-react";
import { invoke } from "@tauri-apps/api/core";
import {
  boardError, canRecruit, loadBoard, sendChange, specialties, validNote,
  type Board, type Change, type City, type CityRef, type Membership, type Specialty,
} from "../services/cityInvites";
import { roleLabel } from "../services/profileGateway";
import { CitySouvenir } from "./CitySouvenir";
import build from "../../../website/public/assets/post-build.png";
import rail from "../../../website/public/assets/post-rail.png";
import industry from "../../../website/public/assets/post-industry.png";
import community from "../../../website/public/assets/post-community.png";
import "./cities.css";

const themes = {
  build: { title: "Строим квартал", image: build },
  rail: { title: "Прокладываем железную дорогу", image: rail },
  industry: { title: "Запускаем производство", image: industry },
  community: { title: "Помогаем новичкам", image: community },
};

interface Props {
  authenticated: boolean; player: string; selected?: string; guestCity?: string;
  onLogin: (city: string) => void; onPick: (city: CityRef | null) => void;
}

type Pending = { specialty: Specialty | "closed"; previous?: number | null; since: number };
function waitingForServer(city: Membership, pending: Pending | undefined) {
  if (!pending || Date.now() - pending.since > 120000) return false;
  return pending.specialty === "closed" ? !!city.specialty
    : city.specialty !== pending.specialty || city.expiresAt === pending.previous;
}

function useCityBoard(personal: boolean) {
  const [board, setBoard] = useState<Board>();
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [attempt, retry] = useState(0);
  const refresh = () => retry(previous => previous + 1);
  useEffect(() => {
    let active = true;
    let pending = false;
    let timer: number;
    async function read() {
      if (pending || !active || document.hidden) return;
      clearTimeout(timer);
      pending = true;
      setLoading(true);
      try {
        const fresh = await loadBoard(personal);
        if (active) { setBoard(fresh); setError(""); }
      } catch (reason) {
        if (active) { setBoard(undefined); setError(boardError(reason)); }
      } finally {
        pending = false;
        if (active) { setLoading(false); timer = window.setTimeout(read, 30000); }
      }
    }
    void read();
    window.addEventListener("focus", read);
    window.addEventListener("online", read);
    document.addEventListener("visibilitychange", read);
    return () => {
      active = false;
      clearTimeout(timer);
      window.removeEventListener("focus", read);
      window.removeEventListener("online", read);
      document.removeEventListener("visibilitychange", read);
    };
  }, [personal, attempt]);
  return { board, loading, error, refresh };
}

function ShareCity({ city }: { city: City }) {
  const [notice, setNotice] = useState<"copied" | "manual">();
  const url = `https://recreated.ru/?city=${city.id}#cities`;
  async function share(copy: boolean) {
    try {
      if (copy) await navigator.clipboard.writeText(url);
      else await invoke("open_city_card", { city: city.id });
      setNotice(copy ? "copied" : undefined);
    } catch { setNotice("manual"); }
  }
  return <div className="city-share">
    <button type="button" onClick={() => void share(false)} title="Открыть приглашение на сайте">
      Открытка <ArrowUpRight size={15} aria-hidden="true"/>
    </button>
    <button type="button" aria-label={`Скопировать приглашение в ${city.name}`} title="Скопировать ссылку"
      onClick={() => void share(true)}><Copy size={15} aria-hidden="true"/></button>
    {notice && <small role="status">{notice === "copied" ? "Ссылка скопирована" : "Выделите и скопируйте ссылку"}</small>}
    {notice === "manual" && <input readOnly aria-label="Ссылка на приглашение" value={url}
      onFocus={e => e.currentTarget.select()}/>}
  </div>;
}

function CityPanel({ city, highlight, children }: { city: City; highlight?: string; children: React.ReactNode }) {
  const art = themes[city.specialty ?? "community"];
  return <article className="city-panel" data-featured={!!highlight} aria-label={city.name}>
    <div className="city-poster">
      <img alt="" src={art.image} loading="lazy"/>
      {highlight && <span><MapPin size={14} aria-hidden="true"/>{highlight}</span>}
      <strong>{city.specialty ? art.title : "Набор закрыт"}</strong>
    </div>
    <div className="city-copy">
      <h2>{city.colorRgb != null && <i style={{ backgroundColor: "#" + city.colorRgb.toString(16).padStart(6, "0") }}/>}
        {city.name}</h2>
      <div className="city-facts"><span>Уровень {city.level}</span><span><Users size={14} aria-hidden="true"/>Жителей {city.residents}</span></div>
      {city.specialty && city.expiresAt && <small>Набор до {new Date(city.expiresAt).toLocaleString("ru-RU", {
        day: "numeric", month: "long", hour: "2-digit", minute: "2-digit",
      })}</small>}
      <div className="city-actions">{children}</div>
      {city.specialty && <ShareCity city={city}/>}
    </div>
  </article>;
}

type Send = (command: Change) => Promise<void>;
function Application({ city, send }: { city: City; send: Send }) {
  const [open, setOpen] = useState(false);
  const [text, setText] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const locked = useRef(false);
  async function submit() {
    if (locked.current || !validNote(text)) return;
    locked.current = true;
    setBusy(true);
    setError("");
    try { await send({ kind: "apply", city: city.id, text: text.trim() }); }
    catch (reason) { setError(boardError(reason)); }
    finally { locked.current = false; setBusy(false); }
  }
  if (!open) return <button className="city-main" onClick={() => setOpen(true)}>Подать заявку</button>;
  return <form onSubmit={event => { event.preventDefault(); void submit(); }}>
    <label>Сообщение главе города
      <textarea autoFocus maxLength={160} rows={3} value={text} disabled={busy}
        placeholder="Например, хочу помочь со стройкой" onChange={event => setText(event.target.value)}/>
    </label>
    <small>{text.length} / 160</small>
    {text.trim() && !validNote(text) && <small role="alert">Уберите переносы строк и знаки форматирования.</small>}
    {error && <small role="alert">{error}</small>}
    <button className="city-main" disabled={busy || !validNote(text)}>{busy ? "Отправляем…" : "Отправить"}</button>
    <button type="button" disabled={busy} onClick={() => setOpen(false)}>Отмена</button>
  </form>;
}

function Recruitment({ city, pending, send }: { city: Membership; pending?: Pending; send: Send }) {
  const [editing, setEditing] = useState(false);
  const [specialty, setSpecialty] = useState<Specialty>(city.specialty ?? "build");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const locked = useRef(false);
  async function submit(next: Specialty | "closed") {
    if (locked.current) return;
    locked.current = true;
    setBusy(true);
    setError("");
    try {
      await send({ kind: "recruit", city: city.id, specialty: next });
      setEditing(false);
    } catch (reason) { setError(boardError(reason)); }
    finally { locked.current = false; setBusy(false); }
  }
  if (!canRecruit(city.role)) return null;
  if (waitingForServer(city, pending)) return <small role="status">Запрос отправлен. Ждём подтверждения из игры.</small>;
  if (!editing) return <button className="city-main" onClick={() => {
    setError(""); setSpecialty(city.specialty ?? "build"); setEditing(true);
  }}>{city.specialty ? "Управлять набором" : "Открыть набор"}</button>;
  return <form onSubmit={event => { event.preventDefault(); void submit(specialty); }}>
    <label>Чем займутся новички?
      <select value={specialty} disabled={busy} onChange={event => setSpecialty(event.target.value as Specialty)}>
        {specialties.map(id => <option value={id} key={id}>{themes[id].title}</option>)}
      </select>
    </label>
    {error && <small role="alert">{error}</small>}
    <button className="city-main" disabled={busy}>{city.specialty ? "Обновить на 7 дней" : "Открыть на 7 дней"}</button>
    {city.specialty && <button type="button" disabled={busy} onClick={() => void submit("closed")}>Закрыть набор</button>}
    <button type="button" disabled={busy} onClick={() => setEditing(false)}>Отмена</button>
  </form>;
}

export function CitiesPage({ authenticated, player, selected, guestCity, onLogin, onPick }: Props) {
  const { board, loading, error, refresh } = useCityBoard(authenticated);
  const [mine, setMine] = useState(false);
  const [query, search] = useState("");
  const [theme, filter] = useState("");
  const [limit, setLimit] = useState(24);
  const [pending, setPending] = useState<Record<string, Pending>>({});
  const [sent, setSent] = useState<string[]>([]);
  const focus = selected ?? guestCity ?? board?.starterCity;
  const owned = new Map(board?.mine.map(city => [city.id, city]));
  const applied = new Set([...(board?.applied ?? []), ...sent]);
  useEffect(() => {
    if (!board?.current) return;
    setSent(current => current.filter(id => !board.applied.includes(id)));
    setPending(current => Object.fromEntries(board.mine.filter(city =>
      waitingForServer(city, current[city.id])).map(city => [city.id, current[city.id]])));
  }, [board]);
  useEffect(() => {
    if (board?.current && selected && !board.cities.some(city => city.id === selected)) onPick(null);
  }, [board, selected, onPick]);
  const items = (mine ? board?.mine : board?.cities)?.filter(city =>
    (!theme || city.specialty === theme) && city.name.toLowerCase().includes(query.trim().toLowerCase())
  ).sort((a, b) => Number(b.id === focus) - Number(a.id === focus)) ?? [];

  async function send(command: Change) {
    await sendChange(command);
    if (command.kind === "apply") setSent(list => [...list, command.city]);
    else setPending(previous => ({ ...previous, [command.city]: {
      specialty: command.specialty, previous: owned.get(command.city)?.expiresAt, since: Date.now(),
    }}));
    refresh();
  }
  function show(personal: boolean) {
    setMine(personal); search(""); filter(""); setLimit(24);
  }
  return <section className="city-board">
    <header>
      <h1>Города</h1>
      <button aria-pressed={!mine} onClick={() => show(false)}>Приглашения{board?.current && ` · ${board.cities.length}`}</button>
      {authenticated && <button aria-pressed={mine} onClick={() => show(true)}>Мои города</button>}
      <button disabled={loading} onClick={refresh} aria-label="Обновить города" title="Обновить города">
        <RefreshCw size={17} aria-hidden="true"/></button>
    </header>
    {error ? <div className="city-empty" role="alert">{error} <button onClick={refresh}>Повторить</button></div>
      : !board ? <p role="status">Загружаем города…</p>
      : !board.current ? <div className="city-empty" role="status">Ждём свежих данных из игры. Попробуйте обновить список позже.</div>
      : !(mine ? board.mine : board.cities).length ? <div className="city-empty" role="status">
        {mine ? "Вы пока не вступили в город." : "Пока нет открытых приглашений. Загляните позже."}
        {mine && <button onClick={() => show(false)}>Посмотреть приглашения</button>}
      </div> : <>
        <div className="city-tools">
          <label><Search size={17} aria-hidden="true"/>
            <input type="search" aria-label="Найти город" placeholder="Найти город" value={query}
              onChange={event => { search(event.target.value); setLimit(24); }}/></label>
          {!mine && <select aria-label="Занятие" value={theme} onChange={event => { filter(event.target.value); setLimit(24); }}>
            <option value="">Все занятия</option>
            {specialties.map(id => <option value={id} key={id}>{themes[id].title}</option>)}
          </select>}
        </div>
        {!mine && authenticated && (owned.size > 0
          ? <p>Вы уже состоите в городе. Можно делиться приглашениями и сохранять открытки в разделе «Мои города».</p>
          : <p>{!board.hasCharacter && "Выберите город и нажмите «Играть». "}
            В игре можно откликнуться через <kbd>O</kbd> → «Мой город» → «Города приглашают» или командой <kbd>/cities</kbd>.
          </p>)}
        {!mine && !owned.size && board.starterCity && !board.cities.some(city => city.id === board.starterCity) &&
          <p>Город, выбранный на сайте, сейчас не набирает жителей. Можно выбрать другой.</p>}
        {!items.length && <div className="city-empty">По вашему запросу городов нет. <button onClick={() => show(mine)}>Сбросить фильтры</button></div>}
        <div className="city-grid">{items.slice(0, limit).map(city => {
          const own = owned.get(city.id);
          const highlight = !mine && !own && city.id === focus
            ? board.starterCity === city.id ? "Выбрано на сайте" : selected === city.id ? "Выбрано для игры" : "Ваш выбор"
            : undefined;
          return <CityPanel city={city} key={city.id} highlight={highlight}>
            {mine && own ? <>
              <span className="city-role">{roleLabel(own.role)}</span>
              <CitySouvenir city={own} player={player} imageUrl={themes[own.specialty ?? "community"].image}/>
              <Recruitment city={own} pending={pending[city.id]} send={send}/>
            </> : own ? <button onClick={() => show(true)}>Мой город</button>
              : !authenticated ? <button className="city-main" onClick={() => onLogin(city.id)}>Войти и откликнуться</button>
              : owned.size > 0 ? null
              : !board.hasCharacter ? <button className="city-main" aria-pressed={selected === city.id}
                onClick={() => onPick(selected === city.id ? null : { id: city.id, name: city.name })}>
                {selected === city.id ? <><Check size={16}/> Выбрано · Убрать</> : "Взять в игру"}</button>
              : applied.has(city.id) ? <small role="status">Заявка отправлена. После одобрения подтвердите вступление в игре.</small>
              : <Application city={city} send={send}/>}
          </CityPanel>;
        })}</div>
        {items.length > limit && <button className="city-more" onClick={() => setLimit(n => n + 24)}>Показать ещё</button>}
      </>}
  </section>;
}
