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
    let timer: ReturnType<typeof setTimeout>;
    async function refresh() {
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
        if (denied) return;
      }
      if (active) timer = setTimeout(refresh, 60000);
    }
    void refresh();
    return () => { active = false; clearTimeout(timer); };
  }, [owner, attempt]);
  const current = state.owner === owner ? state : {owner, busy: Boolean(owner)};
  return {...current, retry: () => setAttempt(value => value + 1)};
}
