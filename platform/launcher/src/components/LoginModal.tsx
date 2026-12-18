import { Eye, EyeOff, KeyRound, LockKeyhole, ShieldCheck, UserRound, X } from "lucide-react";
import { FormEvent, useEffect, useRef, useState } from "react";
import { authGateway } from "../services/authGateway";
import { AccountError, errorMessage } from "../services/accountApi";
import { deviceGateway, type DeviceEnrollment } from "../services/deviceGateway";
import { AccessSteps, CodeLifetime } from "./AccessSteps";
import { QRCodeSVG } from "qrcode.react";
import "../phone-verification.css";
import { useOverlay } from "./useOverlay";
import { PasswordResetForm } from "./PasswordResetForm";

export function LoginModal({
  open,
  onClose,
  onSuccess,
  onRegister,
  initialUsername,
}: {
  open: boolean;
  initialUsername?: string;
  onClose: () => void;
  onSuccess: () => void;
  onRegister: () => void;
}) {
  const [username, setUsername] = useState("");
  const overlay = useOverlay<HTMLDivElement>(open, onClose);
  const [password, setPassword] = useState("");
  const [remember, setRemember] = useState(true);
  const [showPassword, setShowPassword] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [recovering, setRecovering] = useState(false);
  const [resetComplete, setResetComplete] = useState(false);
  const active = useRef<AbortController | null>(null);
  const [enrollment, setEnrollment] = useState<DeviceEnrollment | null>(null);
  const [enrollmentEnded, setEnrollmentEnded] = useState(false);

  useEffect(() => {
    setUsername(open ? initialUsername || authGateway.getRememberedUsername() : "");
  }, [open, initialUsername]);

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
      if (Date.now() >= Date.parse(enrollment!.expiresAt)) {
        setEnrollmentEnded(true);
        setError(new AccountError("DEVICE_EXPIRED").message);
        return;
      }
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
      timer = setTimeout(poll, Math.max(0, Math.min(delay, Date.parse(enrollment!.expiresAt) - Date.now())));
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

  return (
    <div ref={overlay} className={`login-layer ${open ? "is-open" : ""}`} aria-hidden={!open}>
      <button className="login-backdrop" onClick={onClose} aria-label="Закрыть вход" tabIndex={open ? 0 : -1} />
      <section className="login-modal" role="dialog" aria-modal="true" aria-label={recovering ? "Восстановление пароля" : "Вход в RE:CREATED"}>
        <button className="login-close" onClick={onClose} aria-label="Закрыть"><X size={18} /></button>
        <div className="login-emblem"><KeyRound size={24} /><i /><i /></div>
        {recovering && open ? <PasswordResetForm initialUsername={username}
          onBack={() => setRecovering(false)}
          onComplete={(login) => {
            setUsername(login);
            setRecovering(false);
            setResetComplete(true);
          }} /> : <>
        <AccessSteps step={enrollment ? 1 : 0}/>
        <h2>{enrollment ? "Подтверждение устройства" : "Вход в аккаунт"}</h2>
        {!enrollment && <p>Подтвердите первый вход на этом компьютере в Telegram. В следующий раз лаунчер войдёт автоматически.</p>}
        {resetComplete && !enrollment && <p role="status">Пароль обновлён. Войдите с новым паролем и подтвердите устройство.</p>}

        {!enrollment && <form onSubmit={submit}>
          <label className={error ? "has-error" : ""}>
            <span>ЛОГИН</span>
            <div><UserRound size={17} /><input autoFocus={open} autoComplete="username" disabled={loading} value={username} onChange={(event) => setUsername(event.target.value)} placeholder="Имя пользователя" /></div>
          </label>
          <label className={error ? "has-error" : ""}>
            <span>ПАРОЛЬ</span>
            <div><LockKeyhole size={17} /><input type={showPassword ? "text" : "password"} autoComplete="current-password" disabled={loading} value={password} onChange={(event) => setPassword(event.target.value)} placeholder="••••••••" /><button type="button" disabled={loading} onClick={() => setShowPassword((value) => !value)} aria-label={showPassword ? "Скрыть пароль" : "Показать пароль"}>{showPassword ? <EyeOff size={16} /> : <Eye size={16} />}</button></div>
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
            {loading ? "Проверяем доступ…" : "Войти в аккаунт"}
          </button>
        </form>}
        {enrollment && <div>
          {!enrollmentEnded && <>
            <CodeLifetime expiresAt={enrollment.expiresAt}/>
            <div className="phone-verification-qr"><QRCodeSVG value={enrollment.telegramDeepLink} size={176} marginSize={4} role="img" aria-label="QR-код подтверждения устройства" /></div>
            <p>Отсканируйте QR-код телефоном и нажмите «Подтвердить устройство» в Telegram. Подтверждайте только свой запрос.</p>
          </>}
          {error && <div className="login-error is-visible" role="alert">{error}</div>}
          <button className="auth-switch" onClick={() => { setEnrollment(null); setError(""); }}>Отменить / войти заново</button>
        </div>}

        <button className="auth-switch" onClick={onRegister}>Нет аккаунта? <strong>Зарегистрироваться</strong></button>
        <small className="login-note">Отозвать доступ устройства можно в Telegram → Аккаунт → Устройства.</small>
        </>}
      </section>
    </div>
  );
}
