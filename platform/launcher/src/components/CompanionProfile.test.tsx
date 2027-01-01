import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { CompanionProfile } from "./CompanionProfile";
import type { ServerProfile } from "../services/profileGateway";

afterEach(cleanup);
const account = {
  id: "engineer", displayName: "Engineer", subtitle: "", initials: "EN", accountId: "owner",
  city: "Порт", role: "Инженер", playtime: "1 ч 0 мин", joinedAt: "01.01.2026", verified: true,
};
const player: ServerProfile = {
  minecraftUuid: "12345678-1234-1234-1234-123456789abc", username: "Engineer",
  registeredAt: "2026-01-01T00:00:00Z", city: "Порт", role: "ENGINEER", cityState: "CURRENT",
  cityObservedAt: null, statsObservedAt: null, playTicks: 72000, skinUrl: null, about: "Строю мосты",
};
const actions = { onRefresh: vi.fn(), onEdit: vi.fn(), onLogout: vi.fn(), refreshing: false };

it("keeps support codes out of the profile text and allows copying them", async () => {
  const writeText = vi.fn().mockResolvedValue(undefined);
  vi.stubGlobal("navigator", { clipboard: { writeText } });
  try {
    render(<CompanionProfile profile={account} serverProfile={player} {...actions}/>);
    fireEvent.click(screen.getByText("Данные аккаунта"));
    expect(screen.queryByText(account.accountId)).toBeNull();
    expect(screen.queryByText(player.minecraftUuid!)).toBeNull();
    fireEvent.click(screen.getByRole("button", {name: "Скопировать код игрока"}));
    await screen.findByText("Скопировано");
    expect(writeText).toHaveBeenCalledWith(player.minecraftUuid);
    expect(screen.queryByText(player.minecraftUuid!)).toBeNull();
  } finally { vi.unstubAllGlobals(); }
});

it("renders a legacy backend response and retries after a network error", () => {
  render(<CompanionProfile profile={account} serverProfile={player} error="offline" {...actions}/>);
  expect(screen.getByText("Порт")).toBeTruthy();
  expect(screen.getByText("Инженер")).toBeTruthy();
  expect(screen.getByText("Строю мосты")).toBeTruthy();
  fireEvent.click(screen.getByText("Повторить"));
  expect(actions.onRefresh).toHaveBeenCalledOnce();
});

it("shows all memberships, warns about old city data and separates presence from login", () => {
  const cities = [
    {name:"Вокзал", role:"BUILDER", level:1, plots:3, residents:4, blocks:30},
    {name:"Порт", role:"OWNER", level:2, plots:6, residents:8, blocks:60},
  ];
  render(<CompanionProfile profile={account} {...actions}
    serverProfile={{...player, cityState:"STALE", onlineState:"OFFLINE", cities}}/>);
  for (const text of ["Вокзал","Строитель","Порт","Глава города","Вне игры"]) {
    expect(screen.getByText(text)).toBeTruthy();
  }
  expect(screen.getByText(/устаревшими/)).toBeTruthy();
  expect(screen.queryByText("На сервере")).toBeNull();
});

it("shows only server-awarded medals and distinguishes empty from unavailable", () => {
  const view = (achievements?: string[]) => <CompanionProfile profile={account} {...actions}
    serverProfile={{...player, achievements}}/>;
  const { rerender } = render(view(["alpha_player"]));
  fireEvent.click(screen.getByRole("button", { name: "Достижения" }));
  expect(screen.getByText("Альфа-игрок")).toBeTruthy();
  expect(screen.getByText("Спасибо, что играли с нами с первых дней!")).toBeTruthy();
  rerender(view([]));
  expect(screen.queryByText("Альфа-игрок")).toBeNull();
  expect(screen.getByText("Пока нет достижений.")).toBeTruthy();
  rerender(view());
  expect(screen.getByRole("status").textContent).toContain("пока недоступны");
  fireEvent.click(screen.getByRole("button", { name: "Обзор" }));
  expect(screen.getByText("Строю мосты")).toBeTruthy();
});
