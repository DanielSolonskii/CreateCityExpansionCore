import { Eye, EyeOff, LockKeyhole, ShieldCheck, UserRound, X } from "lucide-react";
import { FormEvent, useEffect, useLayoutEffect, useRef, useState } from "react";
import { authGateway } from "../services/authGateway";
import { AccountError, errorMessage } from "../services/accountApi";
import { deviceGateway, type DeviceEnrollment } from "../services/deviceGateway";
import { AccessSteps, CodeLifetime } from "./AccessSteps";
import { TelegramPrompt } from "./TelegramPrompt";
import "../phone-verification.css";
import { useOverlay } from "./useOverlay";
import { PasswordResetForm } from "./PasswordResetForm";

export function LoginModal({
  open,
  onClose,
  onSuccess,
  onRegister,
  initialUsername,
  initialEnrollment,
}: {
  open: boolean;
  initialUsername?: string;
  initialEnrollment?: DeviceEnrollment;
  onClose: () => void;
  onSuccess: () => void;
  onRegister: () => void;
}) {
  const [username, setUsername] = useState("");
  const overlay = useOverlay<HTMLDivElement>(open, onClose);
  const [password, setPassword] = useState("");
  const passwordInput = useRef<HTMLInputElement>(null);
  const [remember, setRemember] = useState(true);
  const [showPassword, setShowPassword] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [recovering, setRecovering] = useState(false);
  const [resetComplete, setResetComplete] = useState(false);
  const active = useRef<AbortController | null>(null);
  const [enrollment, setEnrollment] = useState<DeviceEnrollment | null>(null);
  const [enrollmentEnded, setEnrollmentEnded] = useState(false);

  useLayoutEffect(() => {
    const login = open ? initialUsername || authGateway.getRememberedUsername() : "";
    setUsername(login);
    if (login && !initialEnrollment) passwordInput.current?.focus();
    if (open && initialEnrollment) {
      setEnrollmentEnded(false);
      setEnrollment(initialEnrollment);
    }
  }, [open, initialUsername, initialEnrollment]);

  useLayoutEffect(() => {
    if (open && !recovering && !enrollment && !loading && (resetComplete || error)) passwordInput.current?.focus();
  }, [open, recovering, enrollment, loading, resetComplete, error]);

  useEffect(() => {
    if (open) setError("");
    else {
      active.current?.abort(); setPassword(""); setLoading(false); setEnrollment(null);
      setShowPassword(false); setRecovering(false); setResetComplete(false);
    }
    return () => { active.current?.abort(); };
  }, [open]);

  useEffect(() => {
    if (!open || !enrollment) return;
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout>;
    let completed = false;
    let checking = false;
    async function poll() {
      // Only the server can determine expiry. A fast PC clock must neither hide
      // a fresh QR before the first poll nor turn the retry interval into zero.
      let delay = 3000;
      checking = true;
      try {
        const account = await authGateway.finishDevice(controller.signal);
        if (controller.signal.aborted) return;
        setError("");
        if (account) { completed = true; setEnrollment(null); onSuccess(); return; }
      } catch (failure) {
        if (controller.signal.aborted) return;
        setError(errorMessage(failure));
        if (failure instanceof AccountError) {
          if (["DEVICE_EXPIRED", "INVALID_DEVICE"].includes(failure.code)) {
            setEnrollmentEnded(true);
            return;
          }
          if (failure.status === 429) delay = 15000;
        }
      } finally { checking = false; }
      timer = setTimeout(poll, delay);
    }
    void poll();
    return () => {
      controller.abort(); clearTimeout(timer);
      // An in-flight poll can finish saving a trusted device before the native
      // cancellation runs. Logout also revokes that just-saved device.
      if (!completed) void (checking ? deviceGateway.logout() : deviceGateway.cancel()).catch(() => {});
    };
  }, [open, enrollment]);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (loading || !username.trim() || !password) return;
    setLoading(true);
    setShowPassword(false);
    setEnrollmentEnded(false);
    setResetComplete(false);
    setError("");
    active.current?.abort();
    const controller = new AbortController();
    active.current = controller;
    try {
      const device = await authGateway.login({ username, password, remember }, controller.signal);
      if (!controller.signal.aborted) setEnrollment(device);
    } catch (error) {
      if (!controller.signal.aborted) setError(errorMessage(error));
    } finally {
      if (!controller.signal.aborted) { setPassword(""); setLoading(false); }
    }
  }

  const fromRegistration = !!initialEnrollment && enrollment === initialEnrollment;
  return (
    <div ref={overlay} className={`login-layer ${open ? "is-open" : ""}`} aria-hidden={!open}>
      <div className="login-backdrop" onClick={onClose} aria-hidden="true" />
      <section className="login-modal" role="dialog" aria-modal="true" aria-label={recovering ? "Восстановление пароля" : "Вход в RE:CREATED"}>
        <button className="login-close" onClick={onClose} aria-label="Закрыть"><X size={18} /></button>
        {recovering && open ? <PasswordResetForm initialUsername={username}
          onBack={() => setRecovering(false)}
          onComplete={(login) => {
            setUsername(login);
            setRecovering(false);
            setResetComplete(true);
          }} /> : <>
        <AccessSteps registering={fromRegistration} step={fromRegistration ? 2 : enrollment ? 1 : 0}/>
        <h2>{enrollment ? "Подтвердите компьютер" : "Вход в аккаунт"}</h2>
        {!enrollment && <p>Уже зарегистрировались на сайте? Введите тот же логин и пароль. Первый вход на этом компьютере подтвердите в Telegram.</p>}
        {resetComplete && !enrollment && <p role="status">Пароль обновлён. Войдите с новым паролем и подтвердите устройство.</p>}

        {!enrollment && <form onSubmit={submit} onInput={() => setError("")}>
          <label className={error ? "has-error" : ""}>
            <span>ЛОГИН</span>
            <div><UserRound size={17} /><input autoFocus={open && !username} autoComplete="username" spellCheck={false} disabled={loading} value={username} onChange={(event) => setUsername(event.target.value)} placeholder="Имя пользователя" /></div>
          </label>
          <label className={error ? "has-error" : ""}>
            <span>ПАРОЛЬ</span>
            <div><LockKeyhole size={17} /><input ref={passwordInput} autoFocus={open && !!username} type={showPassword ? "text" : "password"} autoComplete="current-password" disabled={loading} value={password} onChange={(event) => setPassword(event.target.value)} placeholder="••••••••" /><button type="button" disabled={loading} onClick={() => setShowPassword((value) => !value)} aria-label={showPassword ? "Скрыть пароль" : "Показать пароль"}>{showPassword ? <EyeOff size={16} /> : <Eye size={16} />}</button></div>
          </label>
          <div className="login-options">
            <button type="button" disabled={loading} aria-pressed={remember} className={`mock-check ${remember ? "is-checked" : ""}`} onClick={() => setRemember((value) => !value)}><i /> Запомнить логин</button>
            <button type="button" disabled={loading} onClick={() => {
              setPassword(""); setShowPassword(false); setError(""); setResetComplete(false); setRecovering(true);
            }}>Забыли пароль?</button>
          </div>
          <div className={`login-error ${error ? "is-visible" : ""}`} role="alert">{error}</div>
          <button className="login-submit" disabled={loading || !username.trim() || !password}>
            {loading ? <span className="login-spinner" /> : <ShieldCheck size={18} />}
            {loading ? "Входим…" : "Войти в аккаунт"}
          </button>
        </form>}
        {enrollment && <div>
          {!enrollmentEnded && <>
            <p role="status">{fromRegistration && "Аккаунт создан. "}Остался один шаг до кнопки «Играть».</p>
            <TelegramPrompt link={enrollment.telegramDeepLink} device />
            <CodeLifetime expiresAt={enrollment.expiresAt} device />
          </>}
          {error && <div className="login-error is-visible" role="alert">{error}</div>}
          <button key={String(enrollmentEnded)} autoFocus={enrollmentEnded} className="auth-switch" onClick={() => { setEnrollment(null); setError(""); }}>{enrollmentEnded ? "Войти заново" : "Вернуться ко входу"}</button>
        </div>}

        {!enrollment && <button className="auth-switch" onClick={onRegister}>Впервые на сервере? <strong>Создать аккаунт</strong></button>}
        {enrollment && !enrollmentEnded && <small className="login-note">В следующий раз лаунчер войдёт сам. Отключить компьютер можно в Telegram → Аккаунт → Устройства.</small>}
        </>}
      </section>
    </div>
  );
}
