import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { MilitaryPreview } from "./MilitaryPreview";

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

function renderAt(iso: string) {
  vi.useFakeTimers({ now: new Date(iso) });
  render(<MilitaryPreview><div>Обычная обложка</div></MilitaryPreview>);
}

function countdown() {
  return Array.from(screen.getByRole("timer").querySelectorAll("strong"), element => element.textContent);
}

it("counts down to noon UTC+3 even while the animation is paused", () => {
  renderAt("2026-12-19T06:56:56Z");
  expect(screen.getByRole("heading", { name: "Военное обновление", level: 1 })).toBeTruthy();
  expect(screen.getByText("20 декабря · 12:00 МСК").getAttribute("datetime")).toBe("2026-12-20T12:00:00+03:00");
  expect(screen.queryByText("Обычная обложка")).toBeNull();
  expect(countdown()).toEqual(["01", "02", "03", "04"]);

  fireEvent.click(screen.getByRole("button", { name: "Приостановить анимацию" }));
  act(() => { vi.advanceTimersByTime(1000); });
  expect(countdown()).toEqual(["01", "02", "03", "03"]);
  fireEvent.click(screen.getByRole("button", { name: "Продолжить анимацию" }));
  expect(screen.getByRole("button", { name: "Приостановить анимацию" })).toBeTruthy();
});

it("resyncs after sleep and rounds the last fraction of a second up", () => {
  renderAt("2026-12-18T12:00:00Z");
  vi.setSystemTime(new Date("2026-12-20T08:59:59.999Z"));
  fireEvent(document, new Event("visibilitychange"));
  expect(countdown()).toEqual(["00", "00", "00", "01"]);
});

it("restores the cover at the deadline without reopening the launcher", () => {
  renderAt("2026-12-20T08:59:59Z");
  expect(countdown()).toEqual(["00", "00", "00", "01"]);
  act(() => { vi.advanceTimersByTime(1000); });
  expect(screen.queryByRole("timer")).toBeNull();
  expect(screen.getByText("Обычная обложка")).toBeTruthy();
});

it("shows only the regular cover when launched after the update", () => {
  renderAt("2026-12-20T09:00:01Z");
  expect(screen.getByText("Обычная обложка")).toBeTruthy();
  expect(screen.queryByRole("timer")).toBeNull();
  expect(screen.queryByRole("heading", { name: "Военное обновление" })).toBeNull();
});
