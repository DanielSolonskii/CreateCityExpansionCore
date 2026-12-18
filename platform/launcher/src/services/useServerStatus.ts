import { useCallback, useEffect, useRef, useState } from "react";
import { getServerStatus, unavailableStatus } from "./serverStatusGateway";

export function useServerStatus() {
  const [status, setStatus] = useState({ ...unavailableStatus, label: "Получаем статус…" });
  const [checking, setChecking] = useState(true);
  const pending = useRef<ReturnType<typeof getServerStatus> | null>(null);
  const request = useRef<() => void>(() => {});
  const refresh = useCallback(() => request.current(), []);

  useEffect(() => {
    let active = true;
    let timer: ReturnType<typeof setTimeout>;
    async function check() {
      clearTimeout(timer);
      setChecking(true);
      // Reuse the same native probe across focus events and StrictMode's effect replay.
      const current = pending.current ??= getServerStatus();
      const next = await current.catch(() => unavailableStatus);
      if (!active || current !== pending.current) return;
      pending.current = null;
      setStatus(next);
      setChecking(false);
      timer = setTimeout(check, document.hidden ? 60000 : 15000);
    }
    function resume() {
      if (!document.hidden && !pending.current) void check();
    }
    request.current = resume;
    void check();
    document.addEventListener("visibilitychange", resume);
    window.addEventListener("online", resume);
    return () => {
      active = false;
      clearTimeout(timer);
      document.removeEventListener("visibilitychange", resume);
      window.removeEventListener("online", resume);
    };
  }, []);

  return { status, checking, refresh };
}
