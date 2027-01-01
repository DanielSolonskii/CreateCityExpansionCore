import { Eye, EyeOff, LockKeyhole, TicketCheck, UserRound, X } from "lucide-react";
import { FormEvent, useEffect, useRef, useState } from "react";
import { accountApi, AccountError, errorMessage, passwordIssue, validUsername, type Registration } from "../services/accountApi";
import { AccessSteps, CodeLifetime } from "./AccessSteps";
import { authGateway } from "../services/authGateway";
import type { DeviceEnrollment } from "../services/deviceGateway";
import { TelegramPrompt } from "./TelegramPrompt";
import "../phone-verification.css";
import { useOverlay } from "./useOverlay";
import { showServerRules } from "../services/rules";

function registrationClosed(error: unknown) {
  return error instanceof AccountError && [400, 404, 409, 410].includes(error.status);
}

export function RegisterModal({ open, onClose, onLogin, onSuccess }: {
  open: boolean; onClose: () => void; onLogin: (username: string) => void; onSuccess: (username: string, device?: DeviceEnrollment) => void;
}) {
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [accepted, setAccepted] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [registration, setRegistration] = useState<Registration | null>(null);
  const [phase, setPhase] = useState<"form" | "pending" | "connecting" | "completed" | "expired" | "closed">("form");
  const [retry, setRetry] = useState(0);
  const [canRetry, setCanRetry] = useState(false);
  const [invalid, setInvalid] = useState<"username" | "password" | null>(null);
  const usernameInput = useRef<HTMLInputElement>(null);
  const passwordInput = useRef<HTMLInputElement>(null);
  const [copyStatus, setCopyStatus] = useState<"idle" | "copied" | "failed">("idle");
  const [leaving, setLeaving] = useState<"close" | "login" | null>(null);
  const active = useRef<AbortController | null>(null);
  // Only for the first device request in this dialog. Never persist or pass to the parent.
  const firstLogin = useRef<{ password: string; until: number } | null>(null);
  const goToLogin = () => onLogin(validUsername(username) ? username.trim() : "");
  // The registration can only be resumed with the token held by this dialog.
  const unfinished = loading || Boolean(registration);
  function requestLeave(target: "close" | "login") {
    if (!unfinished) return target === "close" ? onClose() : goToLogin();
    setLeaving(leaving ? null : target);
  }
  const overlay = useOverlay<HTMLDivElement>(open, () => requestLeave("close"));

  useEffect(() => {
    if (!unfinished) setLeaving(null);
  }, [unfinished]);

  useEffect(() => {
    setError("");
    if (!open) {
      active.current?.abort(); setPassword(""); setRegistration(null); setPhase("form"); setLoading(false);
      setUsername(""); setShowPassword(false); setCopyStatus("idle");
      setAccepted(false); setInvalid(null); setCanRetry(false);
    }
    return () => { active.current?.abort(); firstLogin.current = null; };
  }, [open]);

  useEffect(() => {
    if (open && invalid && !loading) (invalid === "username" ? usernameInput : passwordInput).current?.focus();
  }, [open, invalid, loading]);

  useEffect(() => {
    if (phase !== "pending" || !open) return;
    const timer = setTimeout(() => { firstLogin.current = null; }, 120_000);
    return () => { clearTimeout(timer); firstLogin.current = null; };
  }, [open, phase]);

  useEffect(() => {
    if (!open || !registration || phase !== "pending") return;
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout>;
    let failures = 0;
    async function poll() {
      setCanRetry(false);
      try {
        const status = await accountApi.status(registration!, controller.signal);
        if (controller.signal.aborted) return;
        failures = 0;
        setError("");
        if (status.state === "COMPLETED") {
          setRegistration(null);
          const secret = firstLogin.current;
          firstLogin.current = null;
          // A suspended computer can resume before the cleanup timer runs.
          if (!secret || Date.now() >= secret.until) { setPhase("completed"); return; }
          setPhase("connecting");
          const deviceRequest = new AbortController();
          active.current = deviceRequest;
          try {
            const device = await authGateway.login({ username: username.trim(), password: secret.password, remember: false }, deviceRequest.signal);
            if (!deviceRequest.signal.aborted) onSuccess(username.trim(), device);
          } catch (failure) {
            if (!deviceRequest.signal.aborted) {
              setError(errorMessage(failure));
              setPhase("completed");
            }
          }
          return;
        }
        if (status.state === "EXPIRED") {
          setPhase("expired"); setError(new AccountError("REGISTRATION_EXPIRED").message); return;
        }
        timer = setTimeout(() => void poll(), 3000);
      } catch (error) {
        if (controller.signal.aborted) return;
        if (registrationClosed(error)) {
          // Only a successful status response with state EXPIRED permits a restart.
          setRegistration(null); setPhase("closed"); return;
        }
        const limited = error instanceof AccountError && error.status === 429;
        const delay = limited ? 15000 : Math.min(30000, 5000 * 2 ** failures++);
        setError(limited ? "Слишком много попыток. Проверим снова через 15 секунд." :
          "Не удалось проверить подтверждение. Попробуем ещё раз автоматически.");
        setCanRetry(!limited);
        timer = setTimeout(() => void poll(), delay);
      }
    }
    void poll();
    return () => { controller.abort(); clearTimeout(timer); };
  }, [open, registration, phase, retry]);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (loading || !accepted || !username.trim() || !password) return;
    if (!validUsername(username)) {
      setInvalid("username"); setError(new AccountError("INVALID_USERNAME").message);
      usernameInput.current?.focus();
      return;
    }
    const problem = passwordIssue(password);
    if (problem) {
      setInvalid("password"); setError(problem);
      passwordInput.current?.focus();
      return;
    }
    setInvalid(null);
    setLoading(true); setError(""); setShowPassword(false);
    active.current?.abort();
    const controller = new AbortController();
    active.current = controller;
    try {
      const result = await accountApi.register(username, password, accepted, controller.signal);
      if (!controller.signal.aborted) {
        firstLogin.current = { password, until: Date.now() + 120_000 };
        setRegistration(result); setPhase("pending");
      }
    } catch (error) {
      if (!controller.signal.aborted) {
        if (error instanceof AccountError && ["USERNAME_UNAVAILABLE", "INVALID_USERNAME"].includes(error.code)) setInvalid("username");
        setError(errorMessage(error));
      }
    } finally {
      if (!controller.signal.aborted) { setLoading(false); setPassword(""); }
    }
  }
  async function restart() {
    if (!registration || loading) return;
    setLoading(true); setError(""); setCopyStatus("idle");
    const controller = new AbortController(); active.current?.abort(); active.current = controller;
    try {
      const result = await accountApi.restart(registration, controller.signal);
      if (!controller.signal.aborted) { setRegistration(result); setPhase("pending"); }
    } catch (failure) {
      if (controller.signal.aborted) return;
      if (registrationClosed(failure)) {
        setRegistration(null); setPhase("closed");
      } else setError(errorMessage(failure));
    } finally { if (!controller.signal.aborted) setLoading(false); }
  }
  async function copyCode() {
    if (!registration) return;
    const signal = active.current?.signal;
    try {
      await navigator.clipboard.writeText(registration.verificationCode);
      if (!signal?.aborted) setCopyStatus("copied");
    } catch {
      if (!signal?.aborted) setCopyStatus("failed");
    }
  }

  return (
    <div ref={overlay} className={`login-layer ${open ? "is-open" : ""}`} aria-hidden={!open}>
      <div className="login-backdrop" onClick={() => requestLeave("close")} aria-hidden="true" />
      <section className="login-modal register-modal" role="dialog" aria-modal="true" aria-label="Регистрация в RE:CREATED">
        <button className="login-close" onClick={() => requestLeave("close")} aria-label="Закрыть"><X size={18} /></button>
        {unfinished && leaving ? <>
          <h2>Прервать регистрацию?</h2>
          <p role="alert">После закрытия окна вы не сможете снова открыть QR-код или запросить новый. Логин может остаться занятым.</p>
          <button autoFocus className="login-submit" onClick={() => setLeaving(null)}>Продолжить регистрацию</button>
          <button className="auth-switch" onClick={leaving === "close" ? onClose : goToLogin}>
            {leaving === "close" ? "Закрыть без подтверждения" : "Перейти ко входу"}
          </button>
        </> : <>
        <AccessSteps registering step={phase === "form" ? 0 : phase === "pending" || phase === "expired" ? 1 : 2}/>
        <h2>{phase === "completed" || phase === "connecting" ? "Аккаунт подтверждён" : phase === "closed" ? "Код больше не действует" : phase === "form" ? "Создание аккаунта" : "Подтвердите аккаунт"}</h2>
        <p>{phase === "form" ? "Придумайте логин и пароль. В Telegram подтвердите сначала аккаунт, затем этот компьютер." :
          phase === "connecting" ? "Получаем код для входа на этом компьютере…" :
          phase === "completed" ? "Войдите с паролем, чтобы подтвердить этот компьютер." :
          phase === "closed" ? "Если вы уже подтвердили аккаунт в Telegram, войдите с логином и паролем. Если нет, выберите «Помощь» в меню бота." :
          phase === "expired" ? "Если вы уже подтвердили аккаунт в Telegram, перейдите ко входу." :
          "Не закрывайте окно. После регистрации останется подтвердить компьютер."}</p>
        {phase === "form" && <form onSubmit={submit} onInput={() => { setError(""); setInvalid(null); }}>
          <label className={invalid === "username" ? "has-error" : ""}>
            <span>ЛОГИН · ЛАТИНИЦА, ЦИФРЫ И _</span>
            <div><UserRound size={17} /><input ref={usernameInput} autoFocus={open} autoComplete="username"
              spellCheck={false} maxLength={32} value={username} onChange={event => setUsername(event.target.value)}
              aria-invalid={invalid === "username"} aria-describedby={invalid === "username" ? "register-error" : undefined}
              placeholder="3–32 символа, начиная с буквы" disabled={loading} /></div>
          </label>
          <label className={invalid === "password" ? "has-error" : ""}>
            <span>ПАРОЛЬ{password && [...password].length < 12 && <span aria-hidden="true"> · {[...password].length} из 12</span>}</span>
            <div><LockKeyhole size={17} /><input ref={passwordInput} type={showPassword ? "text" : "password"}
              autoComplete="new-password" value={password} onChange={event => setPassword(event.target.value)}
              aria-invalid={invalid === "password"} aria-describedby={invalid === "password" ? "register-error" : undefined}
              placeholder="Минимум 12 символов" disabled={loading} />
              <button type="button" disabled={loading} onClick={() => setShowPassword(value => !value)} aria-label={showPassword ? "Скрыть пароль" : "Показать пароль"}>{showPassword ? <EyeOff size={16} /> : <Eye size={16} />}</button>
            </div>
          </label>
          <div className="rules-agreement">
            <label><input type="checkbox" required disabled={loading} checked={accepted}
              onChange={event => setAccepted(event.target.checked)}/>Я принимаю правила сервера</label>
            <button type="button" onClick={showServerRules}>Прочитать правила</button>
          </div>
          <div id="register-error" className={`login-error register-error ${error ? "is-visible" : ""}`} role="alert">{error}</div>
          <button className="login-submit" disabled={loading || !accepted || !username.trim() || !password}>{loading ? <span className="login-spinner" /> : <TicketCheck size={18} />}{loading ? "Создаём аккаунт…" : "Продолжить в Telegram"}</button>
        </form>}
        {phase === "pending" && registration && <>
          <TelegramPrompt link={registration.telegramDeepLink} />
          <CodeLifetime expiresAt={registration.expiresAt}/>
          <details className="telegram-help">
            <summary>Не получается открыть бота?</summary>
            <div className="phone-verification">
              <small>Отправьте этот код боту @{new URL(registration.telegramDeepLink).pathname.slice(1)} и нажмите «Подтвердить регистрацию».</small>
              <strong className="verification-code">{registration.verificationCode}</strong>
              <button className="auth-switch" onClick={() => void copyCode()}>{copyStatus === "copied" ? "Код скопирован" : "Скопировать код"}</button>
            </div>
            {copyStatus === "failed" && <small className="login-note" role="alert">Не удалось скопировать. Введите код вручную.</small>}
          </details>
          <div className={`login-error register-error ${error ? "is-visible" : ""}`} role="alert">{error}</div>
          {error && canRetry && <button className="auth-switch" onClick={() => { setError(""); setRetry(value => value + 1); }}>Повторить проверку</button>}
        </>}
        {phase === "completed" && <>
          {error && <div className="login-error is-visible" role="alert">{error}</div>}
          <button autoFocus className="login-submit" onClick={() => onSuccess(username.trim())}>Перейти ко входу</button>
        </>}
        {phase === "expired" && <>
          <div className="login-error is-visible" role="alert">{error}</div>
          {registration && <button autoFocus className="login-submit" disabled={loading} onClick={() => void restart()}>{loading ? "Получаем код…" : "Получить новый код"}</button>}
        </>}
        {phase === "closed" && <button autoFocus className="login-submit" onClick={goToLogin}>Перейти ко входу</button>}
        {phase !== "completed" && phase !== "connecting" && phase !== "closed" && <button className="auth-switch" onClick={() => requestLeave("login")}>Уже зарегистрированы? <strong>Войти</strong></button>}
        </>}
      </section>
    </div>
  );
}
