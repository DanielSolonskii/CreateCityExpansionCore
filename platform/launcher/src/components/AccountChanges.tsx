import { FormEvent, useEffect, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import { KeyRound, Pencil, X } from "lucide-react";
import type { ServerProfile } from "../services/profileGateway";

const errors: Record<string, string> = {
  INVALID_DEVICE: "Войдите в аккаунт заново.",
  INVALID_NICKNAME: "Этот ник не подходит. Попробуйте другой из 3–16 латинских букв, цифр или знаков подчёркивания.",
  NAME_TAKEN: "Этот ник уже занят.",
  NO_CHARACTER: "Сначала войдите на игровой сервер.",
  RENAME_COOLDOWN: "Ник можно менять раз в месяц. Обновите профиль, чтобы узнать дату.",
  INVALID_PASSWORD: "Придумайте пароль от 12 символов. Если пароль длинный, попробуйте его сократить.",
  INCORRECT_PASSWORD: "Текущий пароль указан неверно.",
  PASSWORD_UNCHANGED: "Новый пароль должен отличаться от текущего.",
  RATE_LIMITED: "Слишком много попыток. Повторите через пять минут.",
  UPDATE_REQUIRED: "Эта функция станет доступна после обновления сервера.",
};

type Mode = "nickname" | "password";
type Receipt = { nickname: string; nextRenameAt: string | null };

export function AccountChanges({ owner, player, onRefresh }: {
  owner: string; player: ServerProfile; onRefresh: () => void;
}) {
  const [mode, setMode] = useState<Mode | null>(null);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");
  const [receipt, setReceipt] = useState<Receipt | null>(null);
  const [now, setNow] = useState(Date.now);
  const next = Math.max(Date.parse(player.nextRenameAt ?? "") || 0, Date.parse(receipt?.nextRenameAt ?? "") || 0);
  const waiting = next > now;
  useEffect(() => {
    if (!waiting) return;
    const timer = setTimeout(() => setNow(Date.now()), Math.min(86400000, Math.max(0, next - Date.now())));
    return () => clearTimeout(timer);
  }, [next, now, waiting]);

  function open(nextMode: Mode | null) {
    setMessage("");
    setError("");
    setMode(mode === nextMode ? null : nextMode);
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy || !mode) return;
    const fields = new FormData(event.currentTarget);
    const nickname = String(fields.get("nickname") ?? "").trim();
    const current = String(fields.get("current") ?? "");
    const replacement = String(fields.get("replacement") ?? "");
    if (mode === "nickname") {
      if (!/^[A-Za-z0-9_]{3,16}$/.test(nickname) || /^cs[a-z0-9]{14}$/i.test(nickname)) return setError(errors.INVALID_NICKNAME);
      if (nickname === player.username) return setError("Введите новый игровой ник.");
    } else {
      if (replacement !== fields.get("confirm")) return setError("Новые пароли не совпадают.");
      if (replacement === current) return setError(errors.PASSWORD_UNCHANGED);
      if ([...replacement].length < 12) return setError("В новом пароле должно быть не меньше 12 символов.");
      if (new TextEncoder().encode(replacement).length > 72) return setError("Пароль слишком длинный. Сократите его и попробуйте снова.");
    }
    setError("");
    setBusy(true);
    try {
      const change = mode === "nickname" ? {kind: mode, nickname} : {kind: mode, current, replacement};
      const result = await invoke<Receipt | null>("change_profile", { owner, change });
      if (mode === "nickname") {
        if (result?.nickname !== nickname) throw new Error();
        setReceipt(result);
        setNow(Date.now());
        setMessage(`Ник ${nickname} появится при следующем входе на сервер.`);
        onRefresh();
      } else {
        setMessage("Пароль изменён.");
      }
      setMode(null);
    } catch (reason) {
      if (reason === "RENAME_COOLDOWN" || reason === "INVALID_DEVICE") onRefresh();
      setError(typeof reason === "string" && Object.hasOwn(errors, reason) ? errors[reason]
        : "Не удалось подтвердить изменение. Проверьте соединение и обновите профиль.");
    } finally { setBusy(false); }
  }

  return <section className="account-changes" aria-label="Управление аккаунтом">
    <div className="change-actions">
      <button disabled={busy || waiting || !player.minecraftUuid} aria-expanded={mode === "nickname"} onClick={() => open("nickname")}>
        <Pencil size={15}/>Изменить ник
      </button>
      <button disabled={busy} aria-expanded={mode === "password"} onClick={() => open("password")}>
        <KeyRound size={16}/>Сменить пароль
      </button>
    </div>
    {!player.minecraftUuid ? <small>Смена ника доступна после первого входа в игру.</small>
      : waiting && <small>Следующая смена ника — {new Date(next).toLocaleString("ru-RU")}</small>}
    {message && <p role="status">{message}</p>}
    {mode && <form key={mode} onSubmit={submit}>
      <button className="change-close" type="button" disabled={busy} aria-label="Отменить изменение" onClick={() => open(null)}><X size={16}/></button>
      {mode === "nickname" ? <>
        <label>Новый игровой ник<input name="nickname" autoFocus placeholder={player.username} maxLength={16} autoComplete="off" spellCheck={false} required/></label>
        <small>От 3 до 16 символов · A–Z, 0–9 и _. Менять ник можно раз в месяц. Логин останется прежним.</small>
      </> : <>
        <label>Текущий пароль<input name="current" type="password" autoFocus autoComplete="current-password" required/></label>
        <label>Новый пароль<input name="replacement" type="password" autoComplete="new-password" required/></label>
        <label>Повторите новый пароль<input name="confirm" type="password" autoComplete="new-password" required/></label>
        <small>Минимум 12 символов.</small>
      </>}
      {error && <p role="alert">{error}</p>}
      <button type="submit" disabled={busy || (mode === "nickname" && waiting)}>{busy ? "Сохраняем…" : mode === "nickname" ? "Сохранить ник" : "Сохранить пароль"}</button>
    </form>}
  </section>;
}
