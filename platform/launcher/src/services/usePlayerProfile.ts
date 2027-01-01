import { useEffect, useState } from "react";
import { loadProfile, type ProfileResult } from "./profileGateway";

type Snapshot = {
  owner: string;
  result?: ProfileResult;
  error?: "offline" | "denied";
  busy: boolean;
};

export function usePlayerProfile(owner: string) {
  const [state, setState] = useState<Snapshot>({owner: "", busy: false});
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    if (!owner) {
      setState({owner: "", busy: false});
      return;
    }
    let active = true;
    let loading = false;
    let lastRequest = 0;
    let timer: ReturnType<typeof setTimeout>;
    async function refresh() {
      if (!active || loading) return;
      clearTimeout(timer);
      loading = true;
      lastRequest = Date.now();
      setState(previous => previous.owner === owner ? {...previous, busy: true} : {owner, busy: true});
      try {
        const result = await loadProfile(owner);
        if (active) setState({owner, result, busy: false});
      } catch (reason) {
        if (!active) return;
        const denied = (reason instanceof Error ? reason.message : reason) === "PROFILE_UNAUTHORIZED";
        setState(previous => ({
          owner, busy: false, error: denied ? "denied" : "offline",
          result: !denied && previous.owner === owner ? previous.result : undefined,
        }));
        if (denied) { active = false; return; }
      }
      loading = false;
      if (active) timer = setTimeout(refresh, document.hidden ? 60000 : 15000);
    }
    function resume() {
      if (!document.hidden && Date.now() - lastRequest > 3000) void refresh();
    }
    void refresh();
    window.addEventListener("focus", resume);
    document.addEventListener("visibilitychange", resume);
    return () => {
      active = false;
      clearTimeout(timer);
      window.removeEventListener("focus", resume);
      document.removeEventListener("visibilitychange", resume);
    };
  }, [owner, attempt]);
  const current = state.owner === owner ? state : {owner, busy: Boolean(owner)};
  return {...current, retry: () => setAttempt(value => value + 1)};
}
