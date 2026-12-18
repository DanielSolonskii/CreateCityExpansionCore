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

export function PlayersPage({ authenticated, login, social, self }: { authenticated: boolean; login: () => void; social?: Social; self?: string | null }) {
  const [tab, setTab] = useState<Tab>("online");
  const [peer, setPeer] = useState<string | null>(null);
  function write(id: string) { open(null); setPeer(id); setTab("chats"); }
  const [query, search] = useState("");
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
  const visible = players.filter(p => p.name.toLowerCase().includes(query.trim().toLowerCase()));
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
        <label><Search size={17}/><input aria-label="Поиск по нику" placeholder="Поиск по нику" type="search"
          value={query} onChange={e => search(e.target.value)}/></label>
        {visible.map(p => <button className="roster-row" key={p.id} onClick={() => open(p.id)}>
          <b>{p.name.slice(0,2)}</b><strong>{p.name}</strong>
          {p.cities.length > 0 && <City town={p.cities[0]}/>}<ChevronRight size={16}/>
        </button>)}
        {!visible.length && <p>Игроков с таким ником нет в сети</p>}
      </>}
  </section>;
}
