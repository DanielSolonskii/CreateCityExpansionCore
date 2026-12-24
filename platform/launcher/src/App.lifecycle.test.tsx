import { StrictMode } from "react";
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { idleUpdate, stopped } from "./services/gameGateway";
import { unavailableStatus } from "./services/serverStatusGateway";
import App from "./App";

const { restore, probe, invoke, owner } = vi.hoisted(() => ({
  restore: vi.fn(), probe: vi.fn(), invoke: vi.fn(), owner: vi.fn((): string | null => null),
}));
vi.mock("@tauri-apps/api/core", () => ({ invoke, isTauri: () => false }));
vi.mock("@tauri-apps/api/event", () => ({ listen: async () => () => {} }));
vi.mock("./services/authGateway", () => ({ authGateway: {
  getRememberedUsername: () => "", getPlatformUserId: owner, getSessionUsername: () => null, restore,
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
  expect((screen.getByRole("button", { name: /Гость Войти/ }) as HTMLButtonElement).disabled).toBe(true);
  expect((screen.getByRole("button", { name: "Входим в аккаунт…" }) as HTMLButtonElement).disabled).toBe(true);
  expect((screen.getByRole("button", { name: "Создать аккаунт" }) as HTMLButtonElement).disabled).toBe(true);
  await act(async () => reject());
  fireEvent.click(await screen.findByRole("button", { name: "Войти" }));
  expect(screen.getByRole("dialog", { name: "Вход в RE:CREATED" })).toBeTruthy();
  expect(document.body.textContent).not.toContain("private");
});

it("keeps the active page and launch controls when signing in from the sidebar", async () => {
  probe.mockResolvedValue(unavailableStatus);
  render(<App/>);
  await screen.findByText("Статус недоступен");
  const players = screen.getByRole("button", { name: "Игроки" });
  fireEvent.click(players);
  expect(players.getAttribute("aria-current")).toBe("page");
  expect(screen.getByRole("heading", { name: "Игроки" })).toBeTruthy();
  const guest = screen.getByRole("button", { name: /Гость Войти/ });
  guest.focus();
  fireEvent.click(guest);
  expect(screen.getByRole("dialog", { name: "Вход в RE:CREATED" })).toBeTruthy();
  fireEvent.keyDown(document, { key: "Escape" });
  await waitFor(() => expect(document.activeElement).toBe(guest));
  expect(players.getAttribute("aria-current")).toBe("page");
  expect(screen.getByRole("button", { name: "Войти" })).toBeTruthy();
});

it("opens quick search from a Russian keyboard, restores focus and respects active dialogs", async () => {
  probe.mockResolvedValue(unavailableStatus);
  render(<StrictMode><App/></StrictMode>);
  await screen.findByText("Статус недоступен");
  const opener = screen.getByRole("button", { name: "Быстрый поиск" });
  opener.focus();
  const shortcut = () => fireEvent.keyDown(document, { code: "KeyK", key: "л", ctrlKey: true });
  shortcut();
  const input = screen.getByRole("combobox");
  expect(document.activeElement).toBe(input);
  expect(screen.queryByRole("option", {name:/Чаты/})).toBeNull();
  fireEvent.keyDown(input, {key:"Escape"});
  await waitFor(() => expect(document.activeElement).toBe(opener));
  fireEvent.click(screen.getByRole("button", { name: /Гость Войти/ }));
  shortcut();
  expect(screen.queryByRole("dialog", { name: "Быстрый поиск" })).toBeNull();
  expect(screen.getByRole("dialog", { name: "Вход в RE:CREATED" })).toBeTruthy();
});

it("moves between friends through search, then opens the roster from home without carrying over the chat", async () => {
  Object.assign(window, { __TAURI_INTERNALS__: {} });
  const self = "00000000-0000-4000-8000-000000000001";
  owner.mockReturnValue("account");
  restore.mockResolvedValue({username:"Engineer"});
  probe.mockResolvedValue({...unavailableStatus, state:"online", playersOnline:2, playersMax:50});
  const contacts = ["Baltik", "Luna"].map(name => ({id:name, name, relation:"FRIEND", online:true}));
  invoke.mockImplementation(async (op, args) => {
    if (op === "game_status") return stopped;
    if (op === "update_status") return idleUpdate;
    if (op === "launcher_profile") return {profile:{username:"Engineer", minecraftUuid:self,
      cityState:"CURRENT", city:"Порт", role:"", playTicks:0, registeredAt:"2026-01-01"}};
    if (op === "social_view") return {owner:"account", reports:[], snapshot:{revision:1, contacts, events:[]}};
    if (op === "chat_request") return {actor:self, result:"ok", selected:args.command.target,
      rooms:contacts.map(c => ({...c, type:"direct"})), messages:[]};
    if (op === "online_players") return {profile:{state:"ONLINE", players:contacts.map(c => ({...c, cities:[]}))}};
  });
  render(<App/>);
  fireEvent.click(await screen.findByRole("button", {name:"Написать Baltik"}));
  fireEvent.change(await screen.findByPlaceholderText("Сообщение…"), {target:{value:"Встречаемся в порту"}});
  for (const [name, draft] of [["Luna", ""], ["Baltik", "Встречаемся в порту"]]) {
    fireEvent.click(screen.getByRole("button", {name:"Быстрый поиск"}));
    fireEvent.click(screen.getByRole("option", {name:new RegExp(name)}));
    expect((await screen.findByPlaceholderText("Сообщение…") as HTMLInputElement).value).toBe(draft);
  }
  expect(invoke.mock.calls.some(([op]) => op === "online_players")).toBe(false);
  fireEvent.click(screen.getByRole("button", {name:"Главная страница"}));
  fireEvent.click(screen.getByRole("button", {name:"Игроки онлайн, 2 из 50"}));
  await screen.findByRole("button", {name:"Друзья 2"});
  expect(screen.queryByPlaceholderText("Сообщение…")).toBeNull();
});

it("greets the restored player at local midnight and restores the regular cover after the holidays", async ({ onTestFinished }) => {
  vi.useFakeTimers({ now: new Date(2026, 11, 31, 23, 59, 59) });
  onTestFinished(() => { vi.useRealTimers(); });
  Object.assign(window, { __TAURI_INTERNALS__: {} });
  invoke.mockImplementation(async command => command === "game_status" ? stopped : idleUpdate);
  probe.mockResolvedValue(unavailableStatus);
  restore.mockResolvedValue({ username: "RailMaster" });
  render(<StrictMode><App/></StrictMode>);
  expect(screen.getByRole("heading", { name: "С наступающим Новым годом!" })).toBeTruthy();
  await act(async () => { await vi.advanceTimersByTimeAsync(0); });
  expect(screen.getByRole("heading", { name: "С наступающим Новым годом, RailMaster!" })).toBeTruthy();
  await act(async () => { await vi.advanceTimersByTimeAsync(1000); });
  expect(screen.getByRole("heading", { name: "С Новым годом, RailMaster!" })).toBeTruthy();
  vi.setSystemTime(new Date(2027, 0, 11));
  fireEvent(window, new Event("focus"));
  expect(screen.getByRole("heading", { name: "RE:CREATED" })).toBeTruthy();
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
