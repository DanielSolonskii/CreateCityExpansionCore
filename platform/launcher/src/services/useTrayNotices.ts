import { useEffect, useRef } from "react";
import { invoke } from "@tauri-apps/api/core";
import type { ServerState } from "../types/launcher";
import type { UpdateProgress } from "./gameGateway";

type Contact = { id: string; online: boolean; relation: string };

export async function trayNotice(notice: "friends" | "server" | "launcher" | "game") {
  if (!("__TAURI_INTERNALS__" in window)) return;
  try { await invoke("tray_notice", { notice }); }
  catch { /* Notification failures must never block updates or launch. */ }
}

export function useTrayNotices(owner: string, server: ServerState, contacts: Contact[] | undefined,
  repair: UpdateProgress | undefined) {
  const unavailable = useRef(false);
  const previous = useRef({ owner, friends: new Map<string, boolean>() });
  const checking = useRef(false);

  useEffect(() => {
    if (server === "unknown") return;
    if (server === "online" && unavailable.current) void trayNotice("server");
    unavailable.current = server === "offline" || server === "maintenance";
  }, [server]);

  useEffect(() => {
    if (previous.current.owner !== owner) previous.current = { owner, friends: new Map() };
    if (!owner || !contacts) return;
    const friends = contacts.filter(c => c.relation === "FRIEND");
    if (friends.some(c => c.online && previous.current.friends.get(c.id) === false)) {
      void trayNotice("friends");
    }
    previous.current.friends = new Map(friends.map(c => [c.id, c.online]));
  }, [contacts, owner]);

  // Normal launches already report their outcome from the native game job.
  useEffect(() => {
    if (checking.current && repair?.phase === "READY" && repair.changedFiles > 0) void trayNotice("game");
    checking.current = !!repair?.phase && repair.phase !== "READY" && repair.phase !== "FAILED";
  }, [repair]);
}
