import { KeyRound, LockKeyhole, UserRound } from "lucide-react";
import { FormEvent, useEffect, useRef, useState } from "react";
import { TelegramPrompt } from "./TelegramPrompt";
import { accountApi, errorMessage, passwordIssue, validResetCode, type PasswordReset } from "../services/accountApi";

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
  const codeInput = useRef<HTMLInputElement>(null);
  const passwordInput = useRef<HTMLInputElement>(null);
  const repeatInput = useRef<HTMLInputElement>(null);

  useEffect(() => () => active.current?.abort(), []);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (active.current) return;
    setError("");
    if (reset) {
      if (!validResetCode(code)) {
        setError("Проверьте код из Telegram. В нём 10 знаков, дефис можно пропустить.");
        codeInput.current?.focus();
        return;
      }
      const problem = passwordIssue(password);
      if (problem) {
        setError(problem);
        passwordInput.current?.focus();
        return;
      }
      if (password !== confirmation) {
        setError("Пароли не совпадают.");
        repeatInput.current?.focus();
        return;
      }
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
    {reset ? <TelegramPrompt link={reset.telegramDeepLink} resetExpiresAt={reset.expiresAt} />
      : <p>Введите логин. Вам понадобится тот же Telegram, что и при регистрации.</p>}
    <form onSubmit={submit} onInput={() => setError("")}>
      {!reset ? <label><span>Логин</span><div><UserRound size={17} />
        <input autoFocus autoComplete="username" spellCheck={false} value={username} disabled={busy}
          onChange={(event) => setUsername(event.target.value)} required />
      </div></label> : <>
        <label><span>Код из Telegram</span><div><KeyRound size={17} />
          <input ref={codeInput} autoFocus autoComplete="one-time-code" spellCheck={false} value={code}
            onChange={(event) => setCode(event.target.value)} disabled={busy} required />
        </div></label>
        <label><span>Новый пароль</span><div><LockKeyhole size={17} />
          <input ref={passwordInput} type="password" autoComplete="new-password" value={password} onChange={(event) => setPassword(event.target.value)}
            placeholder="Минимум 12 символов" disabled={busy} required />
        </div></label>
        <label><span>Повторите новый пароль</span><div><LockKeyhole size={17} />
          <input ref={repeatInput} type="password" autoComplete="new-password" value={confirmation}
            onChange={(event) => setConfirmation(event.target.value)} disabled={busy} required />
        </div></label>
      </>}
      {error && <div className="login-error is-visible" role="alert">{error}</div>}
      <button className="login-submit" disabled={busy || !(reset ? code && password && confirmation : username.trim())}>
        {busy ? "Подождите…" : reset ? "Сохранить новый пароль" : "Продолжить"}
      </button>
    </form>
    <div className="reset-actions">
      {reset && <button type="button" className="auth-switch" disabled={busy} onClick={() => {
        setReset(null); setCode(""); setPassword(""); setConfirmation(""); setError("");
      }}>Начать заново</button>}
      <button type="button" className="auth-switch" onClick={onBack}>Вернуться ко входу</button>
    </div>
  </>;
}
