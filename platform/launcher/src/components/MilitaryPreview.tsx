import { useEffect, useRef, useState, type ReactNode } from "react";
import { ArrowUpRight, CalendarDays, Flag, Map, Swords, X } from "lucide-react";
import "@fontsource/oswald/cyrillic-700.css";
import "@fontsource/oswald/latin-500.css";
import { BattleScene } from "./BattleScene";
import "./military-preview.css";

const release = "2026-12-20T12:00:00+03:00";
const releaseMs = Date.parse(release);
const units = ["дни", "часы", "минуты", "секунды"];

function useCountdown() {
  const [seconds, setSeconds] = useState(() => Math.ceil((releaseMs - Date.now()) / 1000));
  const active = seconds > 0;
  useEffect(() => {
    if (!active) return;
    let timer: number;
    function sync() {
      window.clearTimeout(timer);
      const remaining = releaseMs - Date.now();
      setSeconds(Math.ceil(remaining / 1000));
      if (remaining > 0 && !document.hidden) {
        timer = window.setTimeout(sync, remaining % 1000 || 1000);
      }
    }
    sync();
    document.addEventListener("visibilitychange", sync);
    return () => {
      window.clearTimeout(timer);
      document.removeEventListener("visibilitychange", sync);
    };
  }, [active]);
  return seconds;
}

export function MilitaryPreview({ children }: { children: ReactNode }) {
  const seconds = useCountdown();
  const details = useRef<HTMLDialogElement>(null);
  const values = [Math.floor(seconds / 86400), Math.floor(seconds / 3600) % 24,
    Math.floor(seconds / 60) % 60, seconds % 60];

  return <>
    {seconds > 0 ? <section className="military-preview" aria-labelledby="military-title">
      <BattleScene />
      <div className="military-copy">
        <div className="military-kicker"><Swords size={17} aria-hidden="true" />Анонс</div>
        <h1 id="military-title">Военное <span>обновление</span></h1>
        <time dateTime={release}><CalendarDays size={16} aria-hidden="true" />20 декабря · 12:00 МСК</time>
        <div className="military-clock" role="timer" aria-label="До военного обновления">
          {units.map((unit, index) => <span key={unit}>
            <strong>{String(values[index]).padStart(2, "0")}</strong> {unit}
          </span>)}
        </div>
        <button className="military-more" aria-haspopup="dialog" onClick={() => details.current?.showModal()}>
          Что нового <ArrowUpRight size={17} aria-hidden="true" />
        </button>
      </div>
    </section> : children}

    <dialog ref={details} className="military-details" aria-labelledby="military-details-title">
      <button aria-label="Закрыть анонс" onClick={() => details.current?.close()}><X size={20} /></button>
      <h2 id="military-details-title">Войны государств</h2>
      <h3><Swords aria-hidden="true" />Вызов соседям</h3>
      <p>Откройте <b>/war</b>, чтобы выбрать соседнее государство. Когда обе стороны примут вызов, у них будет две минуты на подготовку.</p>
      <h3><Map aria-hidden="true" />Линия фронта</h3>
      <p>На карте в слое «Границы стран» вы увидите, где идёт бой, сколько сил у каждой стороны и какие участки можно захватить.</p>
      <h3><Flag aria-hidden="true" />Захват и оборона</h3>
      <p>Выбейте защитников пушками и удерживайте участок дольше трёх минут. Даже один вернувшийся защитник остановит отсчёт.</p>
    </dialog>
  </>;
}
