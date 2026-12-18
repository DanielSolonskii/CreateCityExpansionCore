import { StrictMode } from "react";
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { idleUpdate, stopped } from "./services/gameGateway";
import { unavailableStatus } from "./services/serverStatusGateway";
import App from "./App";

const { restore, probe, invoke } = vi.hoisted(() => ({ restore: vi.fn(), probe: vi.fn(), invoke: vi.fn() }));
vi.mock("@tauri-apps/api/core", () => ({ invoke, isTauri: () => false }));
vi.mock("@tauri-apps/api/event", () => ({ listen: async () => () => {} }));
vi.mock("./services/authGateway", () => ({ authGateway: {
  getRememberedUsername: () => "", getPlatformUserId: () => null, getSessionUsername: () => null, restore,
} }));
vi.mock("./services/serverStatusGateway", async original => ({
  ...await original<typeof import("./services/serverStatusGateway")>(), getServerStatus: probe,
}));
vi.mock("./services/newsGateway", async original => ({
  ...await original<typeof import("./services/newsGateway")>(), getNews: async () => [],
}));
afterEach(() => {
  cleanup();
  vi.resetAllMocks();
  Reflect.deleteProperty(window, "__TAURI_INTERNALS__");
});

it("serializes startup, disables competing login and permits manual login after a failed restore", async () => {
  Object.assign(window, { __TAURI_INTERNALS__: {} });
  invoke.mockImplementation(async command => command === "game_status" ? stopped : idleUpdate);
  probe.mockResolvedValue(unavailableStatus);
  let reject!: () => void;
  restore.mockReturnValue(new Promise((_, fail) => { reject = () => fail(Error("private")); }));
  render(<StrictMode><App/></StrictMode>);
  expect(restore).toHaveBeenCalledOnce();
  expect((screen.getByRole("button", { name: "Входим в аккаунт…" }) as HTMLButtonElement).disabled).toBe(true);
  expect((screen.getByRole("button", { name: "Создать аккаунт" }) as HTMLButtonElement).disabled).toBe(true);
  await act(async () => reject());
  fireEvent.click(await screen.findByRole("button", { name: "Войти" }));
  expect(screen.getByRole("dialog", { name: "Вход в RE:CREATED" })).toBeTruthy();
  expect(document.body.textContent).not.toContain("private");
});

it("only celebrates a confirmed online status, prevents overlapping probes and refreshes on reconnect", async ({ onTestFinished }) => {
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-21T00:00:00Z") });
  onTestFinished(() => { vi.useRealTimers(); });
  let resolve!: (value: typeof unavailableStatus) => void;
  probe.mockReturnValueOnce(new Promise(done => { resolve = done; })).mockResolvedValue(unavailableStatus);
  render(<StrictMode><App/></StrictMode>);
  const refresh = screen.getByRole("button", { name: "Обновить статус сервера" });
  fireEvent.click(refresh);
  fireEvent(window, new Event("online"));
  expect(probe).toHaveBeenCalledOnce();
  expect(screen.queryByText("Сервер открыт!")).toBeNull();
  await act(async () => resolve({ ...unavailableStatus, state: "online", label: "Сервер работает", playersOnline: 3, playersMax: 20 }));
  expect(screen.getByText("Сервер открыт!")).toBeTruthy();
  fireEvent(window, new Event("online"));
  await screen.findByText("Статус недоступен");
  expect(screen.queryByText("Сервер открыт!")).toBeNull();
  expect(screen.getByText("Игроки: нет данных")).toBeTruthy();
  fireEvent.click(refresh);
  await waitFor(() => expect(probe).toHaveBeenCalledTimes(3));
});

it("returns focus to the launcher after switching between registration and login", async () => {
  probe.mockResolvedValue(unavailableStatus);
  render(<StrictMode><App/></StrictMode>);
  const trigger = screen.getByRole("button", { name: "Создать аккаунт" });
  trigger.focus();
  fireEvent.click(trigger);
  const login = screen.getByRole("button", { name: /Уже зарегистрированы/ });
  login.focus();
  fireEvent.click(login);
  expect(screen.getByRole("dialog", { name: "Вход в RE:CREATED" })).toBeTruthy();
  fireEvent.keyDown(document, { key: "Escape" });
  await waitFor(() => expect(document.activeElement).toBe(trigger));
});
