import { invoke } from "@tauri-apps/api/core";
import { uuid } from "./accountApi";

export const specialties = ["build", "rail", "industry", "community"] as const;
export type Specialty = typeof specialties[number];
export type CityRef = { id: string; name: string };
export type City = CityRef & {
  level: number; residents: number; colorRgb?: number | null;
  specialty?: Specialty | null; expiresAt?: number | null;
};
export type Invitation = City & { specialty: Specialty; expiresAt: number };
export type Membership = City & { role: string };
export type Board = {
  current: boolean; cities: Invitation[]; mine: Membership[];
  applied: string[]; starterCity: string | null; hasCharacter: boolean;
};
export type Change = { kind: "apply"; city: string; text: string }
  | { kind: "recruit"; city: string; specialty: Specialty | "closed" };

export const cityId = (id: unknown): id is string => uuid(id) && id === id.toLowerCase();
export const cityName = (name: unknown): name is string =>
  typeof name === "string" && !!name.trim() && name.length <= 128 && !/[\p{Cc}\p{Cf}§]/u.test(name);
export const validNote = (text: string) => !!text.trim() && text.length <= 160 && !/[\p{Cc}\p{Cf}§]/u.test(text);
export const canRecruit = (role: string) => ["OWNER", "ADMIN", "BUILDER"].includes(role);
const count = (n: unknown): n is number => typeof n === "number" && Number.isSafeInteger(n) && n >= 0;
const list = <T>(items: T[], valid: (item: T) => boolean) => Array.isArray(items) && items.length <= 1000 && items.every(valid);
const validCity = (city: City, personal: boolean) => !!city && cityId(city.id) && cityName(city.name)
  && count(city.level) && count(city.residents)
  && (city.colorRgb == null || (count(city.colorRgb) && city.colorRgb <= 0xffffff))
  && ((personal && city.specialty == null && city.expiresAt == null)
    || (city.specialty && specialties.includes(city.specialty) && count(city.expiresAt)
      && Number.isFinite(new Date(city.expiresAt).getTime())));

export function parseBoard(value: unknown, personal: boolean): Board {
  const data = value as Board;
  if (!data || typeof data.current !== "boolean" ||
      !list(data.cities, city => !!validCity(city, false)) ||
      (personal && (!list(data.mine, city => !!validCity(city, true) && typeof city.role === "string")
        || !list(data.applied, cityId) || typeof data.hasCharacter !== "boolean"
        || (data.starterCity != null && !cityId(data.starterCity))))) throw new Error("INVALID_BOARD");
  return {
    current: data.current,
    cities: data.current ? data.cities : [],
    mine: personal && data.current ? data.mine : [],
    applied: personal && data.current ? data.applied : [],
    starterCity: personal ? data.starterCity ?? null : null,
    hasCharacter: personal && data.hasCharacter,
  };
}

export async function loadBoard(personal: boolean) {
  const result = await invoke("city_board", { command: { kind: personal ? "list" : "public" } });
  return parseBoard(result, personal);
}

export async function sendChange(command: Change) {
  const result = await invoke<{ status: string }>("city_board", { command });
  if (result?.status !== (command.kind === "apply" ? "OK" : "PENDING")) throw new Error("UNAVAILABLE");
}

export function boardError(reason: unknown): string {
  switch (reason) {
    case "INVALID_DEVICE": return "Войдите в аккаунт заново.";
    case "ACCOUNT_UNAVAILABLE": return "Для этого аккаунта заявки временно недоступны.";
    case "INVALID_MAYOR_ACTION": return "Проверьте текст заявки и попробуйте ещё раз.";
    case "MAYOR_ACCESS_DENIED": return "У вас нет прав на это действие.";
    case "CITY_UNAVAILABLE": return "Приглашение больше недоступно. Обновите список городов.";
    case "ALREADY_MEMBER": return "Вы уже состоите в городе.";
    case "MAYOR_STALE": return "Данные о городе устарели. Обновите список.";
    case "RATE_LIMITED": return "Слишком много попыток. Попробуйте чуть позже.";
    default: return "Нет связи с городами. Проверьте подключение и повторите попытку.";
  }
}
