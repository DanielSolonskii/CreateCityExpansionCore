import { useEffect, useRef, useState } from "react";
import { invoke, isTauri } from "@tauri-apps/api/core";
import { trayNotice } from "./services/useTrayNotices";
import { ArrowDownToLine, CircleAlert, RefreshCw } from "lucide-react";

type Update = { available: boolean; version: string; mandatory: boolean; automatic?: boolean; message: string };
export function LauncherUpdate({ onRequired, onChecking }: {
  onRequired: (required: boolean) => void; onChecking?: (checking: boolean) => void;
}) {
  const [update, setUpdate] = useState<Update | null>(null);
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const [downloaded, setDownloaded] = useState(false);
  const [waiting, setWaiting] = useState(false);
  const [failed, setFailed] = useState(false);
  const [expanded, setExpanded] = useState(false);
  const started = useRef(false);
  const locked = useRef(false);
  const candidate = useRef<Update | null>(null);
  const verified = useRef(false);
  const ready = useRef(false);
  const summary = useRef<HTMLButtonElement>(null);
  async function check() {
    if (locked.current) return;
    locked.current = true;
    onChecking?.(true);
    setBusy(true);
    setFailed(false);
    setMessage("Проверяем обновления…");
    try {
      if (!ready.current) {
        await invoke("launcher_build_info");
        await invoke("launcher_update_ready");
        ready.current = true;
      }
      const next = await invoke<Update>("launcher_update_check");
      candidate.current = next; verified.current = false;
      setUpdate(next);
      setMessage(!next.available ? "У вас последняя версия."
        : next.automatic === false ? "Прошлая установка не завершилась. Повторите установку, когда будете готовы."
        : "Доступна новая версия лаунчера.");
      setDownloaded(false); setWaiting(false);
      onRequired(next.available && next.mandatory);
      onChecking?.(false);
      if (next.available) setExpanded(true);
      if (next.available && next.automatic !== false) await apply();
    } catch {
      onChecking?.(false);
      setFailed(true); setExpanded(true);
      setMessage(ready.current ? "Не удалось проверить обновления. Попробуйте позже." : "Не удалось подтвердить версию лаунчера. Повторите проверку.");
    }
    finally { locked.current = false; setBusy(false); }
  }
  async function apply() {
    try {
      if (!verified.current) {
        setMessage("Скачиваем и проверяем обновление…");
        await invoke<string>("launcher_update_download");
        verified.current = true; setDownloaded(true);
        await trayNotice("launcher");
      }
      const game = await invoke<{state: string}>("game_status");
      if (game.state === "RUNNING" || game.state === "STARTING") {
        setWaiting(true); setMessage("Лаунчер обновится автоматически, когда вы закроете Minecraft."); return;
      }
      setWaiting(false);
      setMessage("Устанавливаем обновление. Лаунчер откроется снова…");
      await invoke("launcher_update_install");
    } catch {
      // The verified installer may have been removed or damaged since download.
      verified.current = false;
      setFailed(true); setExpanded(true);
      setWaiting(false); setMessage("Не удалось установить обновление. Попробуйте ещё раз.");
      onRequired(Boolean(candidate.current?.available && candidate.current.mandatory));
    }
  }
  useEffect(() => {
    if (!isTauri() || started.current) return;
    started.current = true; // No duplicate startup job under React StrictMode.
    void check();
    // Startup only. Native side independently verifies all update inputs.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  async function install() {
    if (locked.current) return;
    locked.current = true;
    setBusy(true);
    try { await apply(); }
    finally { locked.current = false; setBusy(false); }
  }
  useEffect(() => {
    if (!waiting) return;
    const timer = setInterval(() => void install(), 2000);
    return () => clearInterval(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [waiting]);
  if (!isTauri()) return null;
  const label = waiting ? "Ожидаем выхода из игры" : busy ? "Обновляем…" : update?.available ? "Доступно обновление" : failed ? "Проверка не удалась" : "Обновления";
  const Icon = failed ? CircleAlert : update?.available ? ArrowDownToLine : RefreshCw;
  return <section aria-label="Обновление лаунчера" className={`launcher-update ${expanded ? "is-expanded" : ""} ${failed ? "has-error" : ""}`}
    onKeyDown={e => { if (expanded && e.key === "Escape") { setExpanded(false); summary.current?.focus(); } }}>
    {update?.available && update.mandatory && <button className="job-primary" disabled={busy || waiting} onClick={() => { setFailed(false); void install(); }}>
      {waiting ? "Ожидаем выхода из игры" : busy ? "Обновление лаунчера…" : "Обновить лаунчер"}
    </button>}
    <button ref={summary} className="launcher-update__summary" aria-label={label} title={label} aria-expanded={expanded} onClick={() => setExpanded(v => !v)}>
      <Icon aria-hidden="true" size={16}/>
      <span>{label}</span>
    </button>
    {expanded && <div className="launcher-update__body">
      <p role="status">{message}</p>
      {update?.available ? <button className="text-button" disabled={busy || waiting} onClick={() => { setFailed(false); void install(); }}>
        {waiting ? "Ожидаем закрытия Minecraft" : busy ? "Обновляем…" : downloaded || update.automatic === false ? "Повторить установку" : "Скачать ещё раз"}
      </button>
        : <button className="text-button" disabled={busy} onClick={() => void check()}>Проверить обновления</button>}
      <button className="text-button" onClick={() => { setExpanded(false); summary.current?.focus(); }}>Скрыть</button>
    </div>}
  </section>;
}
