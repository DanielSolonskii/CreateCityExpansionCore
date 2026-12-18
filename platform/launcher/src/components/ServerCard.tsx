import { Radio, RefreshCw, Users } from "lucide-react";
import type { ServerStatus } from "../types/launcher";

export function ServerCard({ status, checking, onRefresh }: {
  status: ServerStatus; checking?: boolean; onRefresh?: () => void;
}) {
  return (
    <section className="server-card glass-panel" aria-label="Статус сервера">
      <div className="server-card__top">
        <div className="status-heading">
          <span className={`status-light status-light--${status.state}`} />
          <div>
            <span className="eyebrow">Сервер</span>
            <strong role="status">{status.label}</strong>
          </div>
        </div>
        {onRefresh && <button className="server-refresh" onClick={onRefresh} disabled={checking}
          aria-label="Обновить статус сервера" title={checking ? "Проверяем связь…" : "Обновить статус сервера"}>
          <RefreshCw size={15} aria-hidden="true"/>
        </button>}
      </div>
      <div className="server-card__players">
        <Users size={16} />
        <span>{status.playersOnline === null || status.playersMax === null ? "Игроки: нет данных" : <><strong>{status.playersOnline}</strong> / {status.playersMax} игроков</>}</span>
        {status.ping !== null && <span className="ping"><Radio size={13} /> {status.ping} мс</span>}
      </div>
      {status.playersOnline !== null && !!status.playersMax && <div className="capacity"><span style={{ width: `${Math.min(100, Math.max(0, status.playersOnline / status.playersMax * 100))}%` }} /></div>}
    </section>
  );
}
