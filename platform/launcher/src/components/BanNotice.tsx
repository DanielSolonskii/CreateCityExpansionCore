import { useEffect, useState } from "react";
import { Clock3 } from "lucide-react";
import "./player-highlights.css";

export function BanNotice({ expiresAt, stale }: { expiresAt?: string | null; stale?: boolean }) {
  const until = expiresAt ? Date.parse(expiresAt) : 0;
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    if (!until) return;
    setNow(Date.now());
    if (until <= Date.now()) return;
    const timer = window.setInterval(() => {
      const time = Date.now();
      setNow(time);
      if (time >= until) window.clearInterval(timer);
    }, 1000);
    return () => window.clearInterval(timer);
  }, [until]);
  if (!until || until <= now) return null;
  const left = Math.ceil((until - now) / 1000);
  const days = Math.floor(left / 86400);
  const time = [Math.floor(left / 3600) % 24, Math.floor(left / 60) % 60, left % 60]
    .map(n => String(n).padStart(2, "0")).join(":");
  return <section className="ban-notice" aria-label="Временная блокировка">
    <Clock3 size={22} aria-hidden="true"/>
    <div><strong>Вход на сервер временно закрыт</strong>
      <span>{stale && "По последним данным · "}До <time dateTime={expiresAt ?? undefined}>{new Date(until).toLocaleString("ru-RU", {
        day: "numeric", month: "long", year: "numeric", hour: "2-digit", minute: "2-digit", second: "2-digit",
      })}</time> по местному времени</span>
    </div>
    <div className="ban-remaining">Осталось <b role="timer">{days > 0 && days + " д "}{time}</b></div>
  </section>;
}
