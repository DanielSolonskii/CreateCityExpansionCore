import { invoke } from "@tauri-apps/api/core";
import { uuid } from "./accountApi";

export interface Membership {
  name: string;
  role: string;
  level: number;
  residents: number;
  plots: number;
  blocks: number;
  colorRgb?: number | null;
}
export interface AnnualSummary {
  year: number;
  seconds: number;
  sessions: number;
  activeDays: number;
  longestSeconds: number;
  monthlySeconds: number[];
  actions: { broken: number; placed: number; crafts: number; machines: number } | null;
}
export interface ServerProfile {
  minecraftUuid: string | null;
  starterRoute?: string | null;
  starterCity?: string | null;
  starterCityName?: string | null;
  username: string;
  registeredAt: string;
  achievements?: string[];
  banExpiresAt?: string | null;
  yearInReview?: AnnualSummary[];
  city: string;
  role: string;
  cityState: "CURRENT" | "STALE" | "UNKNOWN";
  cityObservedAt: string | null;
  playTicks: number | null;
  statsObservedAt: string | null;
  skinUrl: string | null;
  customSkin?: { slim: boolean } | null;
  about?: string | null;
  profileObservedAt?: string | null;
  platformUserId?: string;
  cities?: Membership[];
  nextRenameAt?: string | null;
  onlineState?: "ONLINE" | "OFFLINE" | "UNKNOWN";
  onlineObservedAt?: string | null;
}
export interface ProfileResult { profile: ServerProfile; skinData: string | null }

const date = (value: unknown) => typeof value === "string" && Number.isFinite(Date.parse(value));
const text = (value: unknown, max: number) => typeof value === "string" && value.length <= max && !/[\u0000-\u001f]/.test(value);
const count = (value: number) => Number.isSafeInteger(value) && value >= 0;
function annual(value: AnnualSummary) {
  return value && count(value.year) && value.year >= 2000 && value.year <= 9999 &&
    [value.seconds, value.sessions, value.activeDays, value.longestSeconds].every(count) &&
    value.activeDays <= 366 && value.longestSeconds <= value.seconds &&
    Array.isArray(value.monthlySeconds) && value.monthlySeconds.length === 12 &&
    value.monthlySeconds.every(count) && value.monthlySeconds.reduce((a, b) => a + b, 0) === value.seconds &&
    (value.actions == null || [value.actions.broken, value.actions.placed, value.actions.crafts, value.actions.machines].every(count));
}
function membership(city: Membership) {
  return city && text(city.name, 128) && city.name.trim() && text(city.role, 32) &&
    (city.colorRgb == null || (count(city.colorRgb) && city.colorRgb <= 0xffffff)) &&
    [city.level, city.residents, city.plots, city.blocks].every(count);
}

export async function loadProfile(owner?: string): Promise<ProfileResult> {
  const result = await invoke<ProfileResult>("launcher_profile");
  const p = result?.profile;
  if (p?.platformUserId != null && (!uuid(p.platformUserId) || (owner && p.platformUserId !== owner))) {
    throw new Error("PROFILE_UNAUTHORIZED");
  }
  if (!p || !text(p.username, 32) || !p.username.trim() || !date(p.registeredAt) ||
      (p.banExpiresAt != null && !date(p.banExpiresAt)) ||
      (p.yearInReview !== undefined && (!Array.isArray(p.yearInReview) || p.yearInReview.length > 2 ||
        !p.yearInReview.every(annual))) ||
      (p.achievements !== undefined && (!Array.isArray(p.achievements) || p.achievements.length > 64 ||
        !p.achievements.every(id => typeof id === "string" && /^[a-z0-9_]{1,48}$/.test(id)))) ||
      (p.minecraftUuid !== null && !uuid(p.minecraftUuid)) || !text(p.city, 128) || !text(p.role, 32) ||
      !["CURRENT","STALE","UNKNOWN"].includes(p.cityState) ||
      (p.playTicks !== null && !count(p.playTicks)) || (p.about != null && !text(p.about, 180)) ||
      [p.cityObservedAt, p.statsObservedAt, p.profileObservedAt, p.onlineObservedAt, p.nextRenameAt].some(t => t != null && !date(t)) ||
      (p.onlineState != null && !["ONLINE","OFFLINE","UNKNOWN"].includes(p.onlineState)) ||
      (p.cities != null && (!Array.isArray(p.cities) || p.cities.length > 1000 || !p.cities.every(membership)))) {
    throw new Error("Некорректные данные профиля");
  }
  if (result.skinData != null && (typeof result.skinData !== "string" || result.skinData.length > 175000 ||
      !/^data:image\/png;base64,[A-Za-z0-9+/=]+$/.test(result.skinData))) throw new Error("Некорректный аватар");
  return result;
}

export function roleLabel(role: string) {
  const roles = new Map([["OWNER","Глава города"],["ADMIN","Заместитель"],["ENGINEER","Инженер"],
    ["TREASURER","Казначей"],["BUILDER","Строитель"],["RESIDENT","Житель"]]);
  return roles.get(role) ?? "Не указана";
}
export function playtime(ticks: number | null) {
  if (ticks === null) return "Ещё нет данных";
  const minutes = Math.floor(ticks / 1200);
  return minutes >= 60 ? `${Math.floor(minutes / 60)} ч ${minutes % 60} мин` : `${minutes} мин`;
}
