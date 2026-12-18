import { invoke } from "@tauri-apps/api/core";
import type { ServerStatus } from "../types/launcher";
export const unavailableStatus: ServerStatus = {
  state: "unknown", label: "Статус недоступен", playersOnline: null,
  playersMax: null, ping: null, message: "",
};
export async function getServerStatus(): Promise<ServerStatus> {
  if (!("__TAURI_INTERNALS__" in window)) return { ...unavailableStatus };
  try { return await invoke<ServerStatus>("server_status"); }
  catch { return { ...unavailableStatus }; }
}
