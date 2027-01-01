import { useMemo, useState } from "react";

export const starterRoutes = ["explore", "city", "community"] as const;
export type StarterRoute = typeof starterRoutes[number];

export function isStarterRoute(value: unknown): value is StarterRoute {
  return starterRoutes.some(id => value === id);
}

// Missing = follow the website. An explicit opt-out must survive the next profile refresh.
function savedRoute(owner: string): StarterRoute | null | undefined {
  if (!owner) return undefined;
  try {
    const value = localStorage.getItem(`recreated.starterRoute.${owner}`);
    if (value === "none") return null;
    if (isStarterRoute(value)) return value;
  } catch { /* The website choice still works if device storage is unavailable. */ }
}

export function useStarterRoute(owner: string, fromWebsite?: string | null) {
  const saved = useMemo(() => savedRoute(owner), [owner]);
  const [choice, setChoice] = useState<{ owner: string; route: StarterRoute | null; temporary: boolean }>();
  const local = choice?.owner === owner ? choice.route : saved;
  const route = owner && local === undefined && isStarterRoute(fromWebsite) ? fromWebsite : local ?? undefined;

  function choose(next: StarterRoute | null) {
    if (!owner) return;
    let temporary = false;
    try { localStorage.setItem(`recreated.starterRoute.${owner}`, next ?? "none"); }
    catch { temporary = true; }
    setChoice({ owner, route: next, temporary });
  }

  return { route, choose, temporary: choice?.owner === owner && choice.temporary };
}
