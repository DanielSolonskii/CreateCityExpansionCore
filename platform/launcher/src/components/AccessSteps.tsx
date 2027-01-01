import { useEffect, useState } from "react";

export function AccessSteps({ step, registering = false }: { step: number; registering?: boolean }) {
  const labels = registering ? ["Аккаунт", "Telegram", "Компьютер"] : ["Вход", "Компьютер"];
  return <ol className="access-steps" aria-label="Этапы доступа">
    {labels.map((label, index) =>
      <li key={label} aria-current={step === index ? "step" : undefined} className={index < step ? "done" : ""}>{label}</li>
    )}
  </ol>;
}

export function CodeLifetime({ expiresAt, device = false }: { expiresAt: string; device?: boolean }) {
  const expiry = Date.parse(expiresAt);
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    setNow(Date.now());
    if (expiry <= Date.now()) return;
    const timer = setInterval(() => {
      const time = Date.now();
      setNow(time);
      if (time >= expiry) clearInterval(timer);
    }, 1000);
    return () => clearInterval(timer);
  }, [expiry]);
  const seconds = Math.max(0, Math.ceil((expiry - now) / 1000));
  // Only a server response can expire the code. Don't claim it's expired
  // or show an implausibly long countdown if the computer's clock is off.
  const countdown = seconds > 0 && seconds <= 3600;
  return <p className="code-lifetime">{countdown
    ? `Код действует ещё ${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`
    : "Ждём подтверждения в Telegram"}{device && ". Подтверждайте только свой компьютер."}</p>;
}
