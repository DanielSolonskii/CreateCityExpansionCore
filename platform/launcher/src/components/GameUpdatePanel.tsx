import { useEffect, useRef, useState } from "react";
import { useOverlay } from "./useOverlay";
import { launcherSettings } from "../services/launcherSettings";
import { updatePercent, type GameStatus, type UpdateProgress } from "../services/gameGateway";
import { gameFailure, hasProgressTotal } from "../services/gameFeedback";
const steps = ["Проверка сборки", "Загрузка", "Проверка файлов", "Установка", "Готово"];
const phases = ["CHECKING", "DOWNLOADING", "VERIFYING", "APPLYING", "READY"];
export const mb = (bytes: number) => bytes >= 1073741824
  ? `${(bytes / 1073741824).toFixed(2)} ГБ`
  : `${(Math.max(0, bytes) / 1048576).toFixed(1)} МБ`;
export function GameUpdatePanel({ progress: p, game, onRetry, onClose, onCheck, retryLaunch = false }: {
  progress: UpdateProgress; game: GameStatus; retryLaunch?: boolean; onRetry: () => void; onClose: () => void; onCheck?: () => void;
}) {
  const overlay = useOverlay<HTMLElement>(true, onClose);
  const sample = useRef({ bytes: p.downloadedBytes, at: performance.now() });
  const [speed, setSpeed] = useState(0);
  const [folderError, setFolderError] = useState(false);
  useEffect(() => setFolderError(false), [game.state, p.phase]);
  useEffect(() => {
    const now = performance.now(), elapsed = (now - sample.current.at) / 1000;
    const delta = p.downloadedBytes - sample.current.bytes;
    sample.current = { bytes: p.downloadedBytes, at: now };
    if (p.phase !== "DOWNLOADING" || elapsed < .1 || delta <= 0) {
      setSpeed(0);
      return;
    }
    const measured = delta / elapsed;
    setSpeed(previous => previous ? previous * .7 + measured * .3 : measured);
    const stale = setTimeout(() => setSpeed(0), 5000);
    return () => clearTimeout(stale);
  }, [p.downloadedBytes, p.phase]);
  const running = game.state === "RUNNING";
  const starting = game.state === "STARTING";
  const failed = !running && !starting && (p.phase === "FAILED" || game.state === "FAILED");
  const stage = failed ? -1 : phases.indexOf(p.phase);
  const percent = hasProgressTotal(p) ? Math.round(updatePercent(p)) : undefined;
  const busy = starting || (!running && !failed && phases.slice(0, 4).includes(p.phase));
  const idle = !p.phase && !failed && !running && !busy;
  const seconds = speed > 0 ? Math.ceil((p.totalBytes - p.downloadedBytes) / speed) : 0;
  const remaining = seconds >= 60 ? Math.ceil(seconds / 60) + " мин" : seconds + " с";
  return <><div className="job-scrim" onClick={onClose} aria-hidden="true"/><section ref={overlay} role="dialog" aria-modal="true" className="game-update-panel job-drawer" aria-label="Обновление игровой сборки">
    <header><div><span className="eyebrow">ПОДГОТОВКА ИГРЫ</span><h2>{failed ? "Не удалось завершить" : running ? "Minecraft запущен" : busy ? "Подготовка Minecraft" : idle ? "Сборка ещё не проверена" : "Сборка готова к игре"}</h2></div>
      <button className="text-button" onClick={onClose}>Скрыть</button></header>
    {p.version && /^\d+(?:\.\d+){2,3}$/.test(p.version) && <small>Версия сборки · {p.version}</small>}
    <ol className="update-steps">{steps.map((s, i) => <li key={s} className={i === stage ? "current" : i < stage ? "done" : ""} aria-current={i === stage ? "step" : undefined}>{i < stage ? "✓" : i + 1} · {s}</li>)}</ol>
    {busy && <div role="progressbar" aria-label="Прогресс текущего этапа" aria-valuemin={0} aria-valuemax={100}
      aria-valuenow={percent} className={`update-meter ${percent === undefined ? "is-indeterminate" : ""}`}>
      <span style={{ width: percent === undefined ? undefined : `${percent}%` }} />
    </div>}
    {failed && <p role="alert">{gameFailure(game, p)}</p>}
    {failed && (game.state === "FAILED" ? game.message : p.message).startsWith("DISK_SPACE:") &&
      <><button className="text-button game-check" onClick={() => {
        setFolderError(false);
        void launcherSettings.openFolder().catch(() => setFolderError(true));
      }}>Открыть папку игры</button>
      {folderError && <p role="alert">Не удалось открыть папку игры.</p>}</>}
    {running && <p>Чтобы обновить игру, закройте Minecraft.</p>}
    {idle && <p>Проверка начнётся при запуске игры.</p>}
    {busy && p.phase === "CHECKING" && <p>{p.totalFiles ? `Проверено ${p.checkedFiles} / ${p.totalFiles} файлов` : "Получаем список файлов…"}</p>}
    {busy && p.phase === "DOWNLOADING" && <p>{p.totalBytes > 0 ? <>{mb(p.downloadedBytes)} / {mb(p.totalBytes)} · {p.completedFiles} / {p.changedFiles} файлов
      {speed > 0 && seconds > 0 && <><br/>{mb(speed)}/с · осталось около {remaining}</>}</> : "Готовим файлы к установке…"}</p>}
    {busy && p.phase === "VERIFYING" && <p>Проверяем целостность скачанных файлов перед установкой.</p>}
    {busy && p.phase === "APPLYING" && <p>Устанавливаем обновление. Окно можно свернуть.</p>}
    {p.phase === "READY" && !busy && !failed && !running && <p>{p.changedFiles ? `Обновлено файлов: ${p.changedFiles}.` : "Вы используете актуальную сборку."}</p>}
    {failed && <button className="news-primary" onClick={onRetry}>{retryLaunch ? "Повторить запуск" : "Повторить проверку сборки"}</button>}
    {onCheck && !busy && !running && (!failed || retryLaunch) &&
      <button className="text-button game-check" onClick={onCheck}>Проверить файлы игры</button>}
  </section></>;
}
