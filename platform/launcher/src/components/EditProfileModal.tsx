import { Check, X } from "lucide-react";
import { FormEvent, useEffect, useState } from "react";
import { coverColours, readLook } from "../services/profileLook";
import { useOverlay } from "./useOverlay";

export function EditProfileModal({ open, account, onClose }: {
  open: boolean;
  account: string;
  onClose: () => void;
}) {
  const overlay = useOverlay<HTMLDivElement>(open, onClose);
  const [look, setLook] = useState(() => readLook(account));
  const [error, setError] = useState("");

  useEffect(() => {
    if (!open) return;
    setLook(readLook(account));
    setError("");
  }, [open, account]);

  function submit(event: FormEvent) {
    event.preventDefault();
    try {
      localStorage.setItem("recreated.profile-look.v1:" + account, JSON.stringify(look));
      window.dispatchEvent(new Event("profile-appearance"));
      onClose();
    } catch {
      setError("Не удалось сохранить цвет обложки на этом устройстве.");
    }
  }

  return (
    <div ref={overlay} className={`login-layer ${open ? "is-open" : ""}`} aria-hidden={!open}>
      <button className="login-backdrop" onClick={onClose} aria-label="Закрыть оформление" tabIndex={open ? 0 : -1} />
      <section className="login-modal edit-profile-modal" role="dialog" aria-modal="true" aria-label="Оформление лаунчера">
        <button className="login-close" onClick={onClose} aria-label="Закрыть"><X size={18} /></button>
        <h2>Оформление лаунчера</h2>
        <p>Цвет обложки сохраняется на этом устройстве.</p>
        <form onSubmit={submit}>
          <div className="profile-studio-fields">
            <label>Цвет обложки<select value={look.colour} onChange={e => setLook({ ...look, colour: e.target.value })}>
              {coverColours.map((colour, i) => <option key={colour} value={colour}>{["Медь", "Шалфей", "Сталь", "Сирень"][i]}</option>)}
            </select></label>
          </div>
          {error && <div className="login-error is-visible" role="alert">{error}</div>}
          <button className="login-submit" disabled={!account}><Check size={18} />Сохранить изменения</button>
        </form>
      </section>
    </div>
  );
}
