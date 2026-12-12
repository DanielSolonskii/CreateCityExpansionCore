import { ProfileTabs } from "./ProfileTabs";
import { SkinEditor } from "./SkinEditor";
import { useState } from "react";
import { Building2, CalendarDays, Check, Clock3, Copy, LogOut, Palette, RefreshCw } from "lucide-react";
import { roleLabel, type ServerProfile } from "../services/profileGateway";
import type { LauncherProfile } from "../types/launcher";
import { PlayerAvatar } from "./PlayerAvatar";
import { ProfileStudio } from "./ProfileStudio";
import { AccountChanges } from "./AccountChanges";
import "./player-cabinet.css";

function observed(value?: string | null) {
  return value ? new Date(value).toLocaleString("ru-RU", {
    day: "numeric", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit",
  }) : "";
}

function Identifier({ label, value }: { label: string; value: string }) {
  const [status, setStatus] = useState("");
  async function copy() {
    try {
      await navigator.clipboard.writeText(value);
      setStatus("Скопировано");
    } catch { setStatus("Выделите код и нажмите Ctrl+C"); }
  }
  return <div className="cabinet-id">
    <span>{label}</span><code>{value}</code>
    <button aria-label={`Скопировать ${label}`} onClick={copy}>
      {status === "Скопировано" ? <Check size={15}/> : <Copy size={15}/>}
    </button>
    {status && <small role="status">{status}</small>}
  </div>;
}

export function CompanionProfile({ profile, serverProfile: player, error, refreshing, onRefresh, onEdit, onLogout }: {
  profile: LauncherProfile;
  serverProfile?: ServerProfile;
  error?: "denied" | "offline";
  refreshing: boolean;
  onRefresh: () => void;
  onEdit: () => void;
  onLogout: () => void;
}) {
  const linked = Boolean(player?.minecraftUuid);
  const cities = player?.cities;
  const status = !player ? error ? "Профиль недоступен" : "Загрузка профиля…"
    : !linked ? "Персонаж ещё не привязан"
    : error ? "Последние полученные данные"
    : player.onlineState === "ONLINE" ? "На сервере"
    : player.onlineState === "OFFLINE" ? "Вне игры" : "Персонаж Minecraft";
  return <section className="player-cabinet" aria-label="Личный кабинет">
    <header className="cabinet-cover">
      <PlayerAvatar skin={profile.skinData} initials={profile.initials}/>
      <div className="cabinet-name"><h1>{profile.displayName}</h1>
        <span data-live={!error && linked && player?.onlineState === "ONLINE"} title={observed(player?.onlineObservedAt)}>{status}</span>
      </div>
      {player?.minecraftUuid && !error && <SkinEditor key={player.minecraftUuid} owner={profile.accountId}
        character={player.minecraftUuid} skin={profile.skinData} custom={player.customSkin} onRefresh={onRefresh}/>}
      <button onClick={onEdit}><Palette size={16}/>Обложка</button>
      <button title="Обновить профиль" aria-label="Обновить профиль" disabled={refreshing} onClick={onRefresh}><RefreshCw size={16}/></button>
    </header>
    {error && <div className="cabinet-warning" role="alert">
      {error === "denied" ? "Устройство потеряло доступ. Выйдите из аккаунта и войдите снова."
        : player ? "Связь прервалась. Данные могли измениться." : "Не удалось загрузить профиль. Проверьте соединение."}
      <button disabled={refreshing} onClick={onRefresh}>Повторить</button>
    </div>}
    {player && <ProfileTabs achievements={player.achievements}>
    <div className="cabinet-columns">
      <div>
        <div className="cabinet-facts">
          <div><span><Clock3 size={16}/>Время в игре</span><strong>{profile.playtime}</strong>
            {player.statsObservedAt && <small>{observed(player.statsObservedAt)}</small>}</div>
          <div><span><CalendarDays size={16}/>Регистрация</span><strong>{profile.joinedAt}</strong></div>
        </div>
        <div className="cabinet-box">
          <ProfileStudio profile={player}/>
          {player.profileObservedAt && <small>Обновлено {observed(player.profileObservedAt)}</small>}
        </div>
      </div>
      <div className="cabinet-box cabinet-cities">
        <h3><Building2 size={18}/>{cities && cities.length > 1 ? "Мои города" : "Мой город"}</h3>
        {linked && player.cityState === "STALE" && <p className="cabinet-stale">Сведения о городе и роли могут быть устаревшими.</p>}
        {linked && player.cityState !== "UNKNOWN" && cities?.length ? cities.map((city, index) =>
          <div className="cabinet-city" key={index}>
            <strong>{city.colorRgb != null && <span className="city-swatch"
              title={"#" + city.colorRgb.toString(16).padStart(6, "0").toUpperCase()}
              style={{ backgroundColor: "#" + city.colorRgb.toString(16).padStart(6, "0") }}/>}
              {city.name}</strong><span>{roleLabel(city.role)}</span>
            <dl>{[["Уровень", city.level], ["Жители", city.residents], ["Участки", city.plots], ["Блоки территории", city.blocks]].map(([name, value]) =>
              <div key={name}><dt>{name}</dt><dd>{value.toLocaleString("ru-RU")}</dd></div>)}</dl>
          </div>) : <div className="cabinet-city"><strong>{profile.city}</strong>
          {linked && player.cityState !== "UNKNOWN" && player.city && <span>{profile.role}</span>}</div>}
        {linked && player.cityObservedAt && <small>Снимок от {observed(player.cityObservedAt)}</small>}
      </div>
    </div>
    <AccountChanges owner={profile.accountId} player={player} onRefresh={onRefresh}/>
    </ProfileTabs>}
    <footer>
      <details><summary>Данные аккаунта</summary>
        <p>Логин · {profile.id}</p>
        {profile.accountId && <Identifier label="ID платформы" value={profile.accountId}/>}
        {player?.minecraftUuid && <Identifier label="UUID Minecraft" value={player.minecraftUuid}/>}
      </details>
      <button onClick={onLogout}><LogOut size={16}/>Выйти из аккаунта</button>
    </footer>
  </section>;
}
