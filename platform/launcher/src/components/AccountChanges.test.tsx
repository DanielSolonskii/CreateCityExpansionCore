import { afterEach, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { AccountChanges } from "./AccountChanges";
import type { ServerProfile } from "../services/profileGateway";

const invoke = vi.hoisted(() => vi.fn());
vi.mock("@tauri-apps/api/core", () => ({ invoke }));
afterEach(() => { cleanup(); invoke.mockReset(); });
const player: ServerProfile = {
  username:"Engineer", minecraftUuid:"12345678-1234-1234-1234-123456789abc", registeredAt:"2026-01-01T00:00:00Z",
  cityState:"UNKNOWN", city:"", role:"", cityObservedAt:null, playTicks:null, statsObservedAt:null, skinUrl:null,
};
function fill(label: string, value: string) {
  fireEvent.change(screen.getByLabelText(label), {target:{value}});
}
it("passes the owner and enforces the server-provided cooldown immediately", async () => {
  const refresh = vi.fn();
  render(<AccountChanges owner="owner" player={player} onRefresh={refresh}/>);
  fireEvent.click(screen.getByText("Изменить ник"));
  fill("Новый игровой ник", "New_Name");
  invoke.mockResolvedValueOnce({nickname:"New_Name",nextRenameAt:"2099-02-01T00:00:00Z"});
  fireEvent.click(screen.getByText("Сохранить ник"));
  await screen.findByText(/Следующая смена ника/);
  expect(invoke).toHaveBeenCalledWith("change_profile",{owner:"owner",change:{kind:"nickname",nickname:"New_Name"}});
  expect(refresh).toHaveBeenCalledOnce();
  expect((screen.getByText("Изменить ник") as HTMLButtonElement).disabled).toBe(true);
});
it("rejects mismatches locally and removes password inputs after success", async () => {
  render(<AccountChanges owner="owner" player={{...player,minecraftUuid:null}} onRefresh={vi.fn()}/>);
  expect((screen.getByText("Изменить ник") as HTMLButtonElement).disabled).toBe(true);
  fireEvent.click(screen.getByText("Сменить пароль"));
  fill("Текущий пароль", "current-password");
  fill("Новый пароль", "updated-password");
  fill("Повторите новый пароль", "mismatch");
  fireEvent.click(screen.getByText("Сохранить пароль"));
  expect(invoke).not.toHaveBeenCalled();
  fill("Повторите новый пароль", "updated-password");
  invoke.mockResolvedValueOnce(null);
  fireEvent.click(screen.getByText("Сохранить пароль"));
  await screen.findByText("Пароль изменён.");
  expect(screen.queryByLabelText("Текущий пароль")).toBeNull();
});
it("explains an oversized password without showing encoding details", () => {
  render(<AccountChanges owner="owner" player={player} onRefresh={vi.fn()}/>);
  fireEvent.click(screen.getByText("Сменить пароль"));
  fill("Текущий пароль", "current-password");
  fill("Новый пароль", "я".repeat(37));
  fill("Повторите новый пароль", "я".repeat(37));
  fireEvent.click(screen.getByText("Сохранить пароль"));
  expect(screen.getByRole("alert").textContent).toContain("Пароль слишком длинный");
  expect(document.body.textContent).not.toMatch(/байт|UTF-8|INVALID_PASSWORD/i);
  expect(invoke).not.toHaveBeenCalled();
});
