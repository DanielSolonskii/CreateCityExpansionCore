import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { PersonalYear } from "./PersonalYear";
import { ProfileTabs } from "./ProfileTabs";
import { BanNotice } from "./BanNotice";
import { loadProfile } from "../services/profileGateway";

const invoke = vi.hoisted(() => vi.fn());
vi.mock("@tauri-apps/api/core", () => ({ invoke }));
afterEach(() => { cleanup(); vi.useRealTimers(); });
const year = { year: 2026, seconds: 7500, activeDays: 2, sessions: 3, longestSeconds: 7200,
  monthlySeconds: [300,0,0,0,0,0,0,0,0,0,0,7200],
  actions: { broken: 12, placed: 91, crafts: 4, machines: 7 } };

it("keeps the review private and lets its owner inspect months and switch years", () => {
  const { rerender } = render(<ProfileTabs>Профиль другого игрока</ProfileTabs>);
  expect(screen.queryByText("Итоги года")).toBeNull();
  const review = <PersonalYear name="Engineer" linked years={[year, {...year, year: 2025, actions: null}]}/>;
  rerender(<ProfileTabs review={review}>Обзор профиля</ProfileTabs>);
  fireEvent.click(screen.getByText("Итоги года"));
  expect(screen.getByText("Декабрь · 2 ч 0 мин")).toBeTruthy();
  expect(screen.getByText("91")).toBeTruthy();
  fireEvent.click(screen.getByRole("button", {name: "Январь, 5 мин"}));
  expect(screen.getByText("Январь · 5 мин")).toBeTruthy();
  fireEvent.click(screen.getByText("2025"));
  expect(screen.getByText("Итоги 2025 года")).toBeTruthy();
  expect(screen.queryByText("91")).toBeNull();
});

it("stops showing the timer on expiry or early pardon", () => {
  vi.useFakeTimers();
  const expiresAt = new Date(Date.now() + 2000).toISOString();
  const { rerender } = render(<BanNotice expiresAt={expiresAt}/>);
  expect(screen.getByRole("timer").textContent).toBe("00:00:02");
  act(() => vi.advanceTimersByTime(2000));
  expect(screen.queryByRole("timer")).toBeNull();
  rerender(<BanNotice expiresAt={new Date(Date.now() + 86400000).toISOString()}/>);
  expect(screen.getByRole("timer").textContent).toBe("1 д 00:00:00");
  rerender(<BanNotice expiresAt={null}/>);
  expect(screen.queryByRole("timer")).toBeNull();
});

it("checks expiry and yearly counters on the native profile boundary", async () => {
  const profile = { minecraftUuid: "12345678-1234-1234-1234-123456789abc", username: "Engineer",
    cityState: "UNKNOWN", city: "", role: "", registeredAt: "2026-01-01T00:00:00Z", playTicks: null,
    yearInReview: [year], banExpiresAt: "2027-01-01T00:00:00Z" };
  invoke.mockResolvedValueOnce({profile});
  expect((await loadProfile()).profile.yearInReview).toEqual([year]);
  for (const change of [{banExpiresAt: "bad"}, {yearInReview: [{...year, seconds: -2}]},
    {yearInReview: [{...year, monthlySeconds: [1]}]}]) {
    invoke.mockResolvedValueOnce({profile: {...profile, ...change}});
    await expect(loadProfile()).rejects.toThrow();
  }
});
