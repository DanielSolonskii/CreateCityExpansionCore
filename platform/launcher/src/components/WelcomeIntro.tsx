import { useEffect, useRef } from "react";
import { PlayerAvatar } from "./PlayerAvatar";
import "./welcome-intro.css";

type Props = { username: string; skin?: string | null; onDismiss: (open: false) => void };

export function WelcomeIntro({ username, skin, onDismiss }: Props) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const dialog = ref.current;
    const motion = window.matchMedia?.("(prefers-reduced-motion: reduce)");
    if (!dialog?.showModal || motion?.matches || document.documentElement.dataset.motion === "minimal") {
      onDismiss(false);
      return;
    }
    dialog.showModal();
    const dismiss = () => onDismiss(false);
    const timer = window.setTimeout(dismiss, 1500);
    motion?.addEventListener("change", dismiss);
    return () => {
      window.clearTimeout(timer);
      motion?.removeEventListener("change", dismiss);
      dialog.close();
    };
  }, [onDismiss]);

  return <dialog ref={ref} className="welcome-intro" aria-label={`Добро пожаловать, ${username}`}
    onClick={() => onDismiss(false)} onCancel={() => onDismiss(false)}>
    <div className="welcome-identity">
      <PlayerAvatar skin={skin} initials={username.slice(0, 2).toUpperCase()} />
      <span>Добро пожаловать,</span>
      <strong>{username}</strong>
    </div>
  </dialog>;
}
