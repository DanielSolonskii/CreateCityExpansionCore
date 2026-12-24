import { ChevronUp, CircleAlert, Download, LockKeyhole, LogIn, Play, ShieldCheck } from "lucide-react";
import { useEffect, useRef, useState, type ReactNode } from "react";
import { updateLabel, updatePercent, type GameStatus, type UpdateProgress } from "../services/gameGateway";
import type { GameAction } from "../services/useGameJob";
import { mb } from "./GameUpdatePanel";
import { gameFailure, hasProgressTotal } from "../services/gameFeedback";
import { CommunityIcon } from "./CommunityIcon";

function ServerPicker({ ready }: { ready: boolean }) {
  const [open, setOpen] = useState(false);
  const root = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    if (!open) return;
    const outside = (e: PointerEvent) => {
      if (!root.current?.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener("pointerdown", outside);
    return () => document.removeEventListener("pointerdown", outside);
  }, [open]);
  function close() { setOpen(false); trigger.current?.focus(); }
  return <div className="server-picker" ref={root}
    onBlur={e => { if (!e.currentTarget.contains(e.relatedTarget)) setOpen(false); }}
    onKeyDown={e => { if (open && e.key === "Escape") close(); }}>
    <button ref={trigger} className="server-picker__toggle" aria-expanded={open} onClick={() => setOpen(!open)}>
      <CommunityIcon name="projects"/>
      <span><small>Сервер{ready && " · Сборка готова"}</small><strong>RE:CREATED - EP1</strong></span>
      <ChevronUp size={18}/>
    </button>
    {open && <div className="server-picker__options" role="group" aria-label="Выбор сервера">
      <button aria-pressed="true" onClick={close}><CommunityIcon name="check"/>RE:CREATED - EP1</button>
      <button disabled aria-label="RE:CREATED - test, закрыт"><LockKeyhole size={18}/>RE:CREATED - test</button>
    </div>}
  </div>;
}

interface Props {
  authenticated: boolean;
  sessionMessage?: string;
  checkingLauncher?: boolean;
  game: GameStatus;
  update: UpdateProgress;
  required: boolean;
  lastAction: GameAction;
  onAction: (action: GameAction) => void;
  onDetails: () => void;
  children: ReactNode;
}

export function LaunchBar({ authenticated, sessionMessage, checkingLauncher, game, update, required, lastAction, onAction, onDetails, children }: Props) {
  const working = game.state === "STARTING";
  const running = game.state === "RUNNING";
  const failed = !running && !working && (game.state === "FAILED" || update.phase === "FAILED");
  const check = required || (failed && lastAction === "check");
  const stage = working && (!update.phase || update.phase === "FAILED" || update.phase === "READY")
    ? lastAction === "check" ? "Завершаем проверку" : "Подготовка Minecraft"
    : updateLabel(update);
  let title = "";
  let detail = "";
  if (failed) { title = check ? "Проверка не завершена" : "Запуск не завершён"; detail = gameFailure(game, update); }
  if (required) { title = "Требуется обновление лаунчера"; detail = ""; }
  if (running) { title = "Minecraft запущен"; detail = ""; }
  if (working) {
    title = hasProgressTotal(update) ? `${stage} · ${Math.floor(updatePercent(update))}%` : stage;
    detail = update.phase === "DOWNLOADING" && update.totalBytes > 0 ? mb(update.downloadedBytes) + " / " + mb(update.totalBytes)
      : update.phase === "CHECKING" && update.totalFiles > 0 ? update.checkedFiles + " / " + update.totalFiles + " файлов"
      : "";
  }
  const waiting = checkingLauncher && authenticated && !check && !running && !working;
  const label = sessionMessage || (running ? "Игра запущена" : working ? stage : !authenticated ? "Войти"
    : waiting ? "Проверяем лаунчер…" : failed ? check ? "Повторить проверку" : "Повторить запуск" : "Играть");
  return <footer className="launchbar community-launch">
    {!title ? <ServerPicker ready={authenticated && update.phase === "READY"}/> : <>
    {failed || required
      ? <CircleAlert className="job-seal" aria-hidden="true"/> : <ShieldCheck className="job-seal" aria-hidden="true" />}
    <div className="job-copy">
      <strong role="status" title={title}>{title}</strong>
      {detail && <small title={detail}>{detail}</small>}
      {working && <progress aria-label="Прогресс текущего этапа" max={100} value={hasProgressTotal(update) ? updatePercent(update) : undefined} />}
    </div>
    </>}
    <button className="job-details" onClick={onDetails}>Подробности</button>
    {required && authenticated && !sessionMessage && !working && !running && update.phase !== "READY" &&
      <button className="job-details" onClick={() => onAction("check")}>Проверить сборку</button>}
    {children}
    {!required && <button className="job-primary" disabled={!!sessionMessage || waiting || working || running} onClick={() => onAction(check ? "check" : "launch")}>
      {!authenticated ? <LogIn size={18}/> : working ? <Download size={18}/> : <Play size={16}/>} {label}
    </button>}
  </footer>;
}
