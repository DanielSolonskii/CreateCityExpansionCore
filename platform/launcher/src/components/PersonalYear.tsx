import { useState } from "react";
import { CalendarDays, Clock3, LogIn } from "lucide-react";
import type { AnnualSummary } from "../services/profileGateway";
import "./player-highlights.css";

const months = ["Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
  "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь"];

function duration(seconds: number) {
  const minutes = Math.floor(seconds / 60);
  if (!minutes) return seconds + " с";
  if (minutes < 60) return minutes + " мин";
  return Math.floor(minutes / 60).toLocaleString("ru-RU") + " ч " + minutes % 60 + " мин";
}

function MonthChart({ values }: { values: number[] }) {
  const peak = Math.max(...values);
  const [picked, pick] = useState<number>();
  const index = picked ?? values.indexOf(peak);
  return <section className="year-chart" aria-label="Время по месяцам">
    <div><h3>{picked === undefined ? "Самый активный месяц" : "Время в игре"}</h3>
      <strong aria-live="polite">{months[index]} · {duration(values[index])}</strong>
    </div>
    <div className="year-bars">
      {values.map((seconds, i) => <button key={i} type="button" aria-pressed={i === index}
        aria-label={months[i] + ", " + duration(seconds)} onClick={() => pick(i === picked ? undefined : i)}>
        <span><i style={{ height: seconds ? Math.max(4, seconds * 100 / peak) + "%" : "0" }}/></span>
        {months[i].slice(0, 3)}
      </button>)}
    </div>
  </section>;
}

export function PersonalYear({ name, years, linked }: { name: string; years?: AnnualSummary[]; linked: boolean }) {
  const [selected, select] = useState<number>();
  if (!linked) return <p>Итоги года появятся после первого входа на сервер.</p>;
  const summary = years?.find(y => y.year === selected) ?? years?.[0];
  if (!summary) return <p>Итоги года пока недоступны. Обновите профиль позже.</p>;
  const { year, seconds, sessions, activeDays, longestSeconds, monthlySeconds, actions } = summary;
  return <section className="personal-year" aria-label="Личные итоги года">
    <header>
      <div>
        <span>RE:CREATED · {name}</span>
        <h2>Итоги {year} года</h2>
        {seconds > 0 && <p><b>{duration(seconds)}</b> на сервере</p>}
      </div>
      {years && years.length > 1 && <div role="group" aria-label="Выбрать год">
        {years.map(y => <button type="button" key={y.year} aria-pressed={year === y.year}
          onClick={() => select(y.year)}>{y.year}</button>)}
      </div>}
    </header>
    {sessions > 0 ? <>
      <dl>
        <div><dt><CalendarDays/>Дней в игре</dt><dd>{activeDays}</dd></div>
        <div><dt><LogIn/>Входов в игру</dt><dd>{sessions.toLocaleString("ru-RU")}</dd></div>
        <div><dt><Clock3/>Дольше всего за раз</dt><dd>{duration(longestSeconds)}</dd></div>
      </dl>
      <MonthChart key={year} values={monthlySeconds}/>
    </> : <p>За {year} год пока нет данных об игре.</p>}
    {actions && <dl className="year-work">
      <div><dt>Блоков поставлено</dt><dd>{actions.placed.toLocaleString("ru-RU")}</dd></div>
      <div><dt>Блоков сломано</dt><dd>{actions.broken.toLocaleString("ru-RU")}</dd></div>
      <div><dt>Крафтов</dt><dd>{actions.crafts.toLocaleString("ru-RU")}</dd></div>
      <div><dt>Механизмов установлено</dt><dd>{actions.machines.toLocaleString("ru-RU")}</dd></div>
    </dl>}
    <small>По сохранённым данным сервера. Дни и месяцы считаются по минскому времени.</small>
  </section>;
}
