import { CircleAlert, Download, LogIn, Play, ShieldCheck } from "lucide-react";
import type { ReactNode } from "react";
import { updateLabel, updatePercent, type GameStatus, type UpdateProgress } from "../services/gameGateway";
import type { GameAction } from "../services/useGameJob";
import { mb } from "./GameUpdatePanel";
import { gameFailure, hasProgressTotal } from "../services/gameFeedback";
import { CommunityIcon } from "./CommunityIcon";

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
    {!title ? <div className="launch-server">
      <CommunityIcon name="projects"/>
      <span><small>Сервер{authenticated && update.phase === "READY" && " · Сборка готова"}</small><strong>RE:CREATED · Сезон 1</strong></span>
    </div> : <>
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
