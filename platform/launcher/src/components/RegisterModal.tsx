import { Eye, EyeOff, LockKeyhole, TicketCheck, UserRound, X } from "lucide-react";
import { FormEvent, useEffect, useRef, useState } from "react";
import { accountApi, AccountError, errorMessage, type Registration } from "../services/accountApi";
import { AccessSteps, CodeLifetime } from "./AccessSteps";
import { QRCodeSVG } from "qrcode.react";
import "../phone-verification.css";
import { useOverlay } from "./useOverlay";

function registrationClosed(error: unknown) {
  return error instanceof AccountError && [400, 404, 409, 410].includes(error.status);
}

export function RegisterModal({ open, onClose, onLogin, onSuccess }: {
  open: boolean; onClose: () => void; onLogin: () => void; onSuccess: (username: string) => void;
}) {
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [registration, setRegistration] = useState<Registration | null>(null);
  const [phase, setPhase] = useState<"form" | "pending" | "completed" | "expired" | "closed">("form");
  const [retry, setRetry] = useState(0);
  const [copyStatus, setCopyStatus] = useState<"idle" | "copied" | "failed">("idle");
  const [leaving, setLeaving] = useState<"close" | "login" | null>(null);
  const active = useRef<AbortController | null>(null);
  // The registration can only be resumed with the token held by this dialog.
  const unfinished = loading || Boolean(registration);
  function requestLeave(target: "close" | "login") {
    if (!unfinished) return target === "close" ? onClose() : onLogin();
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
    }
    return () => { active.current?.abort(); };
  }, [open]);

  useEffect(() => {
    if (!open || !registration || phase !== "pending") return;
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout>;
    async function poll() {
      try {
        const status = await accountApi.status(registration!, controller.signal);
        if (controller.signal.aborted) return;
        setError("");
        if (status.state === "COMPLETED") { setRegistration(null); setPhase("completed"); return; }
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
        setError(errorMessage(error));
        if (error instanceof AccountError && error.status === 429) {
          timer = setTimeout(() => void poll(), 15000);
        }
      }
    }
    void poll();
    return () => { controller.abort(); clearTimeout(timer); };
  }, [open, registration, phase, retry]);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (loading || !username.trim() || !password) return;
    setLoading(true); setError(""); setShowPassword(false);
    active.current?.abort();
    const controller = new AbortController();
    active.current = controller;
    try {
      const result = await accountApi.register(username, password, controller.signal);
      if (!controller.signal.aborted) { setRegistration(result); setPhase("pending"); }
    } catch (error) {
      if (!controller.signal.aborted) setError(errorMessage(error));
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
      <button className="login-backdrop" onClick={() => requestLeave("close")} aria-label="Закрыть регистрацию" tabIndex={open ? 0 : -1} />
      <section className="login-modal register-modal" role="dialog" aria-modal="true" aria-label="Регистрация в RE:CREATED">
        <button className="login-close" onClick={() => requestLeave("close")} aria-label="Закрыть"><X size={18} /></button>
        <div className="login-emblem register-emblem"><TicketCheck size={25} /><i /><i /></div>
        {unfinished && leaving ? <>
          <h2>Прервать регистрацию?</h2>
          <p role="alert">После закрытия окна вы не сможете снова открыть QR-код или запросить новый. Логин может остаться занятым.</p>
          <button autoFocus className="login-submit" onClick={() => setLeaving(null)}>Продолжить регистрацию</button>
          <button className="auth-switch" onClick={leaving === "close" ? onClose : onLogin}>
            {leaving === "close" ? "Закрыть без подтверждения" : "Перейти ко входу"}
          </button>
        </> : <>
        <AccessSteps step={phase === "form" ? 0 : phase === "completed" || phase === "closed" ? 2 : 1}/>
        <h2>{phase === "completed" ? "Аккаунт подтверждён" : phase === "closed" ? "Сеанс регистрации завершён" : phase === "form" ? "Создание аккаунта" : "Подтверждение в Telegram"}</h2>
        <p>{phase === "form" ? "Придумайте логин и пароль, затем подтвердите регистрацию в Telegram." :
          phase === "completed" ? "Telegram подтверждён. Теперь войдите с вашим логином и паролем." :
          phase === "closed" ? "Новый код получить нельзя. Если вы подтвердили аккаунт в Telegram, войдите с логином и паролем. Если нет, обратитесь в поддержку." :
          phase === "expired" ? "Запросите новый код. Если вы уже подтвердили аккаунт, попробуйте войти." :
          "Откройте бота на телефоне и подтвердите регистрацию."}</p>
        {phase === "form" && <form onSubmit={submit}>
          <label><span>ЛОГИН АККАУНТА</span><div><UserRound size={17} /><input autoFocus={open} autoComplete="username" value={username} onChange={event => setUsername(event.target.value)} placeholder="3–32 символа, начиная с буквы" disabled={loading} /></div></label>
          <label><span>ПАРОЛЬ</span><div><LockKeyhole size={17} /><input type={showPassword ? "text" : "password"} autoComplete="new-password" value={password} onChange={event => setPassword(event.target.value)} placeholder="Минимум 12 символов" disabled={loading} /><button type="button" disabled={loading} onClick={() => setShowPassword(value => !value)} aria-label={showPassword ? "Скрыть пароль" : "Показать пароль"}>{showPassword ? <EyeOff size={16} /> : <Eye size={16} />}</button></div></label>
          <div className={`login-error register-error ${error ? "is-visible" : ""}`} role="alert">{error}</div>
          <button className="login-submit" disabled={loading || !username.trim() || !password}>{loading ? <span className="login-spinner" /> : <TicketCheck size={18} />}{loading ? "Создаём аккаунт…" : "Создать профиль"}</button>
        </form>}
        {phase === "pending" && registration && <>
          <div className="phone-verification">
            <QRCodeSVG value={registration.telegramDeepLink} size={176} marginSize={4} level="M" role="img" aria-label="QR-код подтверждения регистрации" />
            <strong className="verification-code">{registration.verificationCode}</strong>
            <button className="auth-switch" onClick={() => void copyCode()}>{copyStatus === "copied" ? "Код скопирован" : "Скопировать код"}</button>
          </div>
          {copyStatus === "failed" && <small className="login-note" role="alert">Не удалось скопировать. Введите код вручную.</small>}
          <small className="login-note">Отсканируйте QR телефоном. Или откройте @{new URL(registration.telegramDeepLink).pathname.slice(1)} и отправьте /code {registration.verificationCode}. Нажмите «Подтвердить регистрацию» в боте.</small>
          <CodeLifetime expiresAt={registration.expiresAt}/><small className="login-note">Оставьте это окно открытым до подтверждения.</small>
          <div className={`login-error register-error ${error ? "is-visible" : ""}`} role="alert">{error}</div>
          {error && <button className="auth-switch" onClick={() => { setError(""); setRetry(value => value + 1); }}>Повторить проверку</button>}
        </>}
        {phase === "completed" && <button className="login-submit" onClick={() => onSuccess(username.trim())}>Перейти ко входу</button>}
        {phase === "expired" && <>
          <div className="login-error is-visible" role="alert">{error}</div>
          {registration && <button className="login-submit" disabled={loading} onClick={() => void restart()}>{loading ? "Обновляем…" : "Получить новый QR/код"}</button>}
        </>}
        {phase === "closed" && <button className="login-submit" onClick={onLogin}>Перейти ко входу</button>}
        {phase !== "completed" && phase !== "closed" && <button className="auth-switch" onClick={() => requestLeave("login")}>Уже зарегистрированы? <strong>Войти</strong></button>}
        <small className="login-note">Лаунчер не сохраняет пароль. Для входа используйте логин, который указали при регистрации.</small>
        </>}
      </section>
    </div>
  );
}
