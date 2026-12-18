import { useEffect, useState, useRef } from "react";
import { invoke } from "@tauri-apps/api/core";
import { X, Check } from "lucide-react";
import "./telemetry-survey.css";
import { useOverlay } from "./useOverlay";

const themes = [
  ["BUILD", "Строительство"], ["CITY", "Город"], ["INDUSTRY", "Производство"],
  ["TRADE", "Торговля"], ["RAIL", "Железные дороги"], ["SOCIAL", "Общение"],
  ["EXPLORE", "Исследование мира"], ["OTHER", "Другое"],
];
const issues = [
  ["GOOD", "Всё хорошо"], ["PERFORMANCE", "Низкий FPS"], ["NETWORK", "Связь с сервером"],
  ["CRASH", "Вылет игры"], ["CONFUSING", "Неясно, что делать"], ["NO_GOAL", "Нет цели"],
  ["CONTROLS", "Управление"], ["CONTENT", "Мало занятий"], ["OTHER", "Другое"],
];
const wishlist = [...themes.slice(0, -1), ["EVENTS", "События"], ["QUESTS", "Задания"], ["OTHER", "Другое"]];

function Choices({title, choices, value, change, busy}: {
  title: string; choices: string[][]; value: string; change: (value: string) => void; busy: boolean;
}) {
  return <div role="group" aria-label={title}>
    <h3>{title}</h3>
    <div className="survey-choices">{choices.map(([code, label]) =>
      <button key={code} disabled={busy} aria-pressed={value === code} className={value === code ? "selected" : ""}
        onClick={() => change(value === code ? "" : code)}>{label}</button>)}</div>
  </div>;
}

export function TelemetrySurvey({enabled}:{enabled:boolean}){
 const [open,setOpen]=useState(false),[reason,setReason]=useState(""),[interest,setInterest]=useState(""),[busy,setBusy]=useState(false),[error,setError]=useState("");
 const dismissed = useRef(false);
 const [activity,setActivity]=useState("");
 const overlay = useOverlay<HTMLElement>(open && enabled, () => dismiss());
 function dismiss() {
   dismissed.current = true;
   setOpen(false);
   if (!busy) void invoke("telemetry_feedback", {reason:"SKIP", interest:"SKIP", activity:"SKIP"}).catch(() => {});
 }
 useEffect(()=>{if(!enabled||!("__TAURI_INTERNALS__" in window)){setOpen(false);return;}let active=true;const poll=()=>!dismissed.current && !document.hidden && void invoke<{available:boolean}>("telemetry_survey").then(r=>{if(active&&!dismissed.current&&r?.available)setOpen(true);}).catch(()=>{});poll();const timer=setInterval(poll,15000);return()=>{active=false;clearInterval(timer);};},[enabled]);
 async function send() {
   if (busy || dismissed.current) return;
   setBusy(true); setError("");
   try {
     await invoke("telemetry_feedback", {reason: reason || "SKIP", interest: interest || "SKIP", activity: activity || "SKIP"});
     dismissed.current = true;
     setOpen(false); setReason(""); setInterest(""); setActivity("");
   } catch {
     setError("Не удалось сохранить ответ. Можно закрыть окно.");
   } finally { setBusy(false); }
 }
 if(!open||!enabled)return null;
 return <div className="telemetry-survey-backdrop">
   <section ref={overlay} className="telemetry-survey" role="dialog" aria-modal="true" aria-labelledby="survey-title">
     <button className="icon-button survey-close" aria-label="Пропустить опрос" onClick={dismiss}><X size={20}/></button>
     <h2 id="survey-title">Как прошла игра?</h2>
     <p>Любой вопрос можно пропустить. Мы спрашиваем не чаще раза в неделю.</p>
     <Choices title="Чем вы занимались дольше всего?" choices={themes} value={activity} change={setActivity} busy={busy}/>
     <Choices title="Что вам мешало?" choices={issues} value={reason} change={setReason} busy={busy}/>
     <Choices title="Чего хочется больше на сервере?" choices={wishlist} value={interest} change={setInterest} busy={busy}/>
     <small>Отправим только выбранные ответы. Опросы можно отключить в настройках диагностики.</small>
     {error&&<p role="status">{error}</p>}
     <footer>
       <button onClick={dismiss}>Пропустить</button>
       <button onClick={()=>void send()} disabled={busy || (!reason && !interest && !activity)}><Check size={16}/>{busy?"Сохраняем…":"Отправить"}</button>
     </footer>
   </section>
 </div>;
}
