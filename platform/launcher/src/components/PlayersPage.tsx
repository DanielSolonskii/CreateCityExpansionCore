import { ProfileTabs } from "./ProfileTabs";
import { SocialPanel, SocialTabs, FriendActions, type Tab, type Social } from "./SocialPanel";
import { useEffect, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import { ArrowLeft, ChevronRight, RefreshCw, Search } from "lucide-react";
import { PlayerAvatar } from "./PlayerAvatar";
import { roleLabel } from "../services/profileGateway";
import "./players.css";
import { CommunityChat } from "./CommunityChat";

type Town = { name: string; colorRgb: number | null; role: string; level: number; residents: number };
type Player = { id: string; name: string; cities: Town[] };
type Result = { profile: { state: string; players: Player[]; achievements?: string[] }; skinData: string | null };

function validRoster(result: Result, target: string | null) {
  const profile = result?.profile;
  return typeof profile?.state === "string" && Array.isArray(profile.players) &&
    (result.skinData == null || typeof result.skinData === "string") &&
    (!target || profile.players.length <= 1) &&
    profile.players.every(player =>
      typeof player?.id === "string" && !!player.id && (!target || player.id === target) &&
      typeof player.name === "string" && Array.isArray(player.cities) &&
      player.cities.every(town => typeof town?.name === "string" && typeof town.role === "string" &&
        Number.isInteger(town.level) && Number.isInteger(town.residents) &&
        (town.colorRgb == null || Number.isInteger(town.colorRgb))));
}

function City({ town }: { town: Town }) {
  return <span className="roster-city"><i style={{ background: town.colorRgb == null ? "#aaa" :
    "#" + town.colorRgb.toString(16).padStart(6, "0") }} />{town.name}</span>;
}

export function PlayersPage({
  authenticated, login, social, self, initialTab = "online", initialPeer = null, myCities = [],
}: {
  authenticated: boolean;
  login: () => void;
  social?: Social;
  self?: string | null;
  initialTab?: Tab;
  initialPeer?: string | null;
  myCities?: string[];
}) {
  const [tab, setTab] = useState<Tab>(initialTab);
  const [peer, setPeer] = useState<string | null>(initialPeer);
  function write(id: string) { open(null); setPeer(id); setTab("chats"); }
  const [query, search] = useState("");
  const [filter, setFilter] = useState("all");
  const [target, select] = useState<string | null>(null);
  const [attempt, retry] = useState(0);
  const [busy, setBusy] = useState(false);
  const [data, update] = useState<Result | null>(null);
  const [error, fail] = useState("");
  useEffect(() => {
    if (!authenticated || (tab !== "online" && !target)) {
      update(null); fail(""); setBusy(false);
      return;
    }
    let active = true;
    let timer: number;
    async function load() {
      setBusy(true);
      try {
        const result = await invoke<Result>("online_players", { target });
        if (!validRoster(result, target)) throw new Error();
        if (active) { update(result); fail(""); }
      } catch (e) {
        if (active) {
          update(null);
          fail(String(e).includes("PROFILE_UNAUTHORIZED") ? "Войдите в аккаунт заново" : "Не удалось загрузить игроков");
        }
      } finally {
        if (active) {
          setBusy(false);
          timer = window.setTimeout(load, 30000);
        }
      }
    }
    void load();
    return () => { active = false; window.clearTimeout(timer); };
  }, [authenticated, target, attempt, tab]);

  function open(id: string | null) { update(null); fail(""); select(id); }
  const players = data?.profile.players ?? [];
  const term = query.trim().toLowerCase();
  const matches = players.filter(p => p.name.toLowerCase().includes(term) ||
    p.cities.some(city => city.name.toLowerCase().includes(term)));
  const friends = new Set(social?.snapshot?.contacts.filter(c => c.relation === "FRIEND").map(c => c.id));
  const cities = new Set(myCities.map(name => name.trim().toLowerCase()).filter(Boolean));
  const sharedCity = (city: Town) => cities.has(city.name.trim().toLowerCase());
  const filters = [{ id: "all", label: "Все", rows: matches }];
  if (friends.size) filters.push({
    id: "friends", label: "Друзья", rows: matches.filter(p => p.id !== self && friends.has(p.id)),
  });
  if (cities.size) filters.push({
    id: "cities", label: "Мои города", rows: matches.filter(p => p.id !== self && p.cities.some(sharedCity)),
  });
  const selected = filters.find(f => f.id === filter) ?? filters[0];
  const visible = selected.rows;
  const player = players[0];
  const state = data?.profile.state;
  const message = error || (!data ? "Загрузка…" : state === "OFFLINE" ? "Сервер выключен" :
    state !== "ONLINE" ? "Нет свежих данных с сервера" : !players.length ?
    (target ? "Игрок вышел с сервера" : "Сейчас на сервере никого нет") : "");
  return <section className="roster">
    <header>{target ? <button onClick={() => open(null)}><ArrowLeft size={17}/>{tab==="friends"?"К друзьям":"Все игроки"}</button> :
      <h1>Игроки {tab==="online" && state === "ONLINE" && <em>{players.length}</em>}</h1>}
      {authenticated && (tab==="online" || target) && <button aria-label="Обновить" disabled={busy} onClick={() => retry(n => n+1)}>
        <RefreshCw size={17}/></button>}
    </header>
    {authenticated && social && !target && <SocialTabs tab={tab} change={next => { setPeer(null); setTab(next); }} social={social}/>}
    {!authenticated ? <button onClick={login}>Войти, чтобы увидеть игроков</button> :
      social && !target && tab!=="online" ? self === null
        ? <p role="status">Друзья и уведомления появятся после первого входа в игру.</p>
        : tab === "chats" && self ? <CommunityChat key={self} self={self} social={social} peer={peer}/>
        : <SocialPanel tab={tab} social={social} open={open} write={write}/> :
      message ? <p role="status">{message}</p> : target ? <article>
        <div className="roster-face"><PlayerAvatar skin={data?.skinData} initials={player.name.slice(0,2)}/></div>
        <h2>{player.name}</h2><small>На сервере</small>
        {social && self && self!==player.id && <>
          <button onClick={() => write(player.id)}>Написать сообщение</button>
          <FriendActions id={player.id} social={social}/>
          {social.status && <p role="status">{social.status}</p>}
        </>}
        <ProfileTabs key={player.id} achievements={data?.profile.achievements}>
        {player.cities.map((town,i) => <div className="roster-town" key={i}>
          <City town={town}/><strong>{roleLabel(town.role)}</strong>
          <span>Уровень {town.level} · Жителей {town.residents}</span>
        </div>)}
        {!player.cities.length && <p>Нет данных о городе</p>}
        </ProfileTabs>
      </article> : <>
        <div className="roster-toolbar">
          <label><Search size={17}/><input aria-label="Поиск по нику или городу" placeholder="Ник или город" type="search"
            value={query} onChange={e => search(e.target.value)}/></label>
          {filters.length > 1 && <div className="roster-filters" role="group" aria-label="Фильтр игроков онлайн">
            {filters.map(f => <button key={f.id} aria-pressed={selected.id === f.id} onClick={() => setFilter(f.id)}>
              {f.label} <span>{f.rows.length}</span>
            </button>)}
          </div>}
        </div>
        {term ? <p role="status">{visible.length ? `Найдено игроков: ${visible.length} из ${players.length}` :
          matches.length ? "В выбранной группе совпадений нет" : "Среди игроков онлайн совпадений нет"}</p> :
          !visible.length && <p role="status">{selected.id === "friends" ?
            "Сейчас никого из друзей нет в игре" : "Сейчас в игре нет других жителей ваших городов"}</p>}
        {visible.map(p => {
          const town = (term ? p.cities.find(city => city.name.toLowerCase().includes(term)) : undefined)
            ?? (selected.id === "cities" ? p.cities.find(sharedCity) : undefined) ?? p.cities[0];
          return <button className="roster-row" key={p.id} onClick={() => open(p.id)}>
            <b>{p.name.slice(0,2)}</b><strong>{p.name}</strong>
            {town && <City town={town}/>}<ChevronRight size={16}/>
          </button>;
        })}
      </>}
  </section>;
}
