import { KeyRound, LockKeyhole, UserRound } from "lucide-react";
import { FormEvent, useEffect, useRef, useState } from "react";
import { QRCodeSVG } from "qrcode.react";
import { accountApi, errorMessage, openTelegram, type PasswordReset } from "../services/accountApi";

export function PasswordResetForm({ initialUsername, onBack, onComplete }: {
  initialUsername: string;
  onBack: () => void;
  onComplete: (username: string) => void;
}) {
  const [username, setUsername] = useState(initialUsername);
  const [reset, setReset] = useState<PasswordReset | null>(null);
  const [code, setCode] = useState("");
  const [password, setPassword] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const active = useRef<AbortController | null>(null);

  useEffect(() => () => active.current?.abort(), []);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (active.current) return;
    setError("");
    if (reset && password !== confirmation) {
      setError("Пароли не совпадают.");
      return;
    }
    const controller = new AbortController();
    active.current = controller;
    setBusy(true);
    try {
      if (reset) {
        await accountApi.completePasswordReset(reset, code, password, controller.signal);
        if (!controller.signal.aborted) onComplete(username.trim());
      } else {
        const started = await accountApi.startPasswordReset(username, controller.signal);
        if (!controller.signal.aborted) setReset(started);
      }
    } catch (failure) {
      if (!controller.signal.aborted) setError(errorMessage(failure));
    } finally {
      active.current = null;
      if (!controller.signal.aborted) {
        setBusy(false);
        setPassword("");
        setConfirmation("");
      }
    }
  }

  return <>
    <h2>Восстановление пароля</h2>
    <p>{reset ? "Отсканируйте QR или откройте бота из привязанного Telegram. Нажмите «Старт» и введите код в лаунчере."
      : "Введите логин. Для восстановления понадобится Telegram, привязанный к аккаунту."}</p>
    {reset && <>
      <div className="phone-verification-qr"><QRCodeSVG value={reset.telegramDeepLink} size={128} role="img" aria-label="QR-код восстановления пароля" /></div>
      <small>Запрос действует до {new Date(reset.expiresAt).toLocaleTimeString()}.</small>
      <button className="auth-switch" type="button"
      onClick={() => void openTelegram(reset.telegramDeepLink).catch(() => setError("Не удалось открыть Telegram. Повторите попытку."))}>
      <strong>Открыть Telegram</strong>
      </button>
    </>}
    <form onSubmit={submit}>
      {!reset ? <label><span>Логин</span><div><UserRound size={17} />
        <input autoFocus autoComplete="username" value={username} disabled={busy}
          onChange={(event) => setUsername(event.target.value)} required />
      </div></label> : <>
        <label><span>Код из Telegram</span><div><KeyRound size={17} />
          <input autoFocus autoComplete="one-time-code" spellCheck={false} maxLength={11} value={code}
            onChange={(event) => setCode(event.target.value)} disabled={busy} required />
        </div></label>
        <label><span>Новый пароль</span><div><LockKeyhole size={17} />
          <input type="password" autoComplete="new-password" value={password} onChange={(event) => setPassword(event.target.value)}
            placeholder="Минимум 12 символов" disabled={busy} required />
        </div></label>
        <label><span>Повторите новый пароль</span><div><LockKeyhole size={17} />
          <input type="password" autoComplete="new-password" value={confirmation}
            onChange={(event) => setConfirmation(event.target.value)} disabled={busy} required />
        </div></label>
      </>}
      {error && <div className="login-error is-visible" role="alert">{error}</div>}
      <button className="login-submit" disabled={busy || !(reset ? code && password && confirmation : username.trim())}>
        {busy ? "Подождите…" : reset ? "Сохранить новый пароль" : "Продолжить"}
      </button>
    </form>
    {reset && <button type="button" className="auth-switch" disabled={busy} onClick={() => {
      setReset(null); setCode(""); setPassword(""); setConfirmation(""); setError("");
    }}>Начать заново</button>}
    <button type="button" className="auth-switch" onClick={onBack}>Вернуться ко входу</button>
  </>;
}
