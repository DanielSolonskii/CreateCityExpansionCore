import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { TelemetrySurvey } from "./TelemetrySurvey";

const {invoke} = vi.hoisted(() => ({invoke: vi.fn()}));
vi.mock("@tauri-apps/api/core", () => ({invoke}));
beforeEach(() => {
  Object.defineProperty(window, "__TAURI_INTERNALS__", { value: {}, configurable: true });
  invoke.mockImplementation(async command => command === "telemetry_survey" ? { available: true } : undefined);
});
afterEach(() => { cleanup(); vi.resetAllMocks(); Reflect.deleteProperty(window, "__TAURI_INTERNALS__"); });

it("keeps activity, obstacle and wishlist independent and lets the player clear any answer", async () => {
  render(<TelemetrySurvey enabled/>);
  const activity = within(await screen.findByRole("group", {name: /дольше всего/}));
  fireEvent.click(activity.getByText("Производство"));
  fireEvent.click(screen.getByText("Низкий FPS"));
  fireEvent.click(screen.getByText("Низкий FPS"));
  fireEvent.click(screen.getByText("События"));
  fireEvent.click(screen.getByText("Отправить"));
  await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
  expect(invoke).toHaveBeenLastCalledWith("telemetry_feedback", {activity:"INDUSTRY", reason:"SKIP", interest:"EVENTS"});
});

it("does not submit selected answers when skipping", async () => {
  render(<TelemetrySurvey enabled/>);
  fireEvent.click(await screen.findByText("Вылет игры"));
  fireEvent.click(screen.getByText("Пропустить"));
  expect(invoke).toHaveBeenLastCalledWith("telemetry_feedback", {activity:"SKIP", reason:"SKIP", interest:"SKIP"});
});
