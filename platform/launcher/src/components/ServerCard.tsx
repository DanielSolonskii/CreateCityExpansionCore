import { CommunityIcon } from "./CommunityIcon";
import type { ServerStatus } from "../types/launcher";

export function ServerCard({ status, checking, onRefresh, onPlayers }: {
  status: ServerStatus; checking?: boolean; onRefresh?: () => void; onPlayers?: () => void;
}) {
  const count = status.playersOnline !== null && status.playersMax !== null
    ? <><strong>{status.playersOnline}</strong> / {status.playersMax} игроков</> : null;
  return (
    <section className="server-card" aria-label="Статус сервера">
      <CommunityIcon name="friends"/>
      <div className="server-card__info">
        <div className="status-heading">
          <span className={`status-light status-light--${status.state}`} />
          <strong role="status">{status.label}</strong>
        </div>
        <div className="server-card__players">
          {onPlayers && count && status.state === "online"
            ? <button className="server-roster" onClick={onPlayers} title="Кто сейчас играет"
                aria-label={`Игроки онлайн, ${status.playersOnline} из ${status.playersMax}`}>{count}</button>
            : <span>{count ?? "Игроки: нет данных"}</span>}
          {status.ping !== null && <span className="ping">{status.ping} мс</span>}
        </div>
        {status.playersOnline !== null && !!status.playersMax && <div className="capacity"><span style={{ width: `${Math.min(100, Math.max(0, status.playersOnline / status.playersMax * 100))}%` }} /></div>}
      </div>
      {onRefresh && <button className="server-refresh" onClick={onRefresh} disabled={checking}
        aria-label="Обновить статус сервера" title={checking ? "Проверяем связь…" : "Обновить статус сервера"}>
        <CommunityIcon name="refresh"/>
      </button>}
    </section>
  );
}
