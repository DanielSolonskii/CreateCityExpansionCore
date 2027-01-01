import { StrictMode } from "react";
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { idleUpdate, stopped } from "./services/gameGateway";
import { unavailableStatus } from "./services/serverStatusGateway";
import App from "./App";
import { accountApi } from "./services/accountApi";
import { authGateway } from "./services/authGateway";

const { restore, probe, invoke, owner } = vi.hoisted(() => ({
  restore: vi.fn(), probe: vi.fn(), invoke: vi.fn(), owner: vi.fn((): string | null => null),
}));
vi.mock("@tauri-apps/api/core", () => ({ invoke, isTauri: () => false }));
vi.mock("@tauri-apps/api/event", () => ({ listen: async () => () => {} }));
vi.mock("./services/authGateway", () => ({ authGateway: {
  getRememberedUsername: () => "", getPlatformUserId: owner, getSessionUsername: vi.fn(() => null), restore,
  login: vi.fn(), finishDevice: vi.fn(),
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
  expect(within(screen.getByRole("main")).getByRole("alert").textContent).toContain("Не удалось войти автоматически");
  expect((screen.getByRole("button", { name: "Войти" }) as HTMLButtonElement).disabled).toBe(false);
  const manual = screen.getByRole("button", { name: "Войти вручную" });
  manual.focus();
  fireEvent.click(manual);
  expect(screen.getByRole("dialog", { name: "Вход в RE:CREATED" })).toBeTruthy();
  fireEvent.keyDown(document, { key: "Escape" });
  await waitFor(() => expect(document.activeElement).toBe(manual));
  fireEvent.click(screen.getByRole("button", { name: "Скрыть сообщение о входе" }));
  expect(screen.queryByText(/Не удалось войти автоматически/)).toBeNull();
  expect(document.body.textContent).not.toContain("private");
});

it.each(["continue", "cancel"] as const)("returns to file repair only for the requested sign-in (%s)", async mode => {
  Object.assign(window, { __TAURI_INTERNALS__: {} });
  restore.mockResolvedValue(null);
  probe.mockResolvedValue(unavailableStatus);
  let prepared = false;
  invoke.mockImplementation(async command => {
    if (command === "game_status") return stopped;
    if (command === "game_prepare") prepared = true;
    if (command === "update_status" || command === "game_prepare") return prepared ? { ...idleUpdate, phase: "READY" } : idleUpdate;
    if (command === "launcher_memory") return { totalGb: 12, maxGb: 8, recommendedGb: 4 };
    if (command === "launcher_settings") return { memoryGb: 4, width: 1280, height: 720, hideAfterLaunch: false };
    if (command === "game_folder_path") return "D:/Games";
  });
  const username = "Engineer";
  vi.mocked(authGateway.login).mockResolvedValue({
    telegramDeepLink: "https://t.me/testbot?start=d_" + "c".repeat(43), expiresAt: "2099-01-01T00:00:00Z",
  });
  vi.mocked(authGateway.finishDevice).mockImplementation(async () => {
    vi.mocked(authGateway.getSessionUsername).mockReturnValue(username);
    return { username, status: "AUTHENTICATED", platformUserId: "12345678-1234-1234-1234-123456789abc" };
  });
  render(<StrictMode><App/></StrictMode>);
  await screen.findByRole("button", { name: "Войти" });
  expect(screen.queryByText(/Не удалось войти автоматически/)).toBeNull();
  fireEvent.click(screen.getByRole("button", { name: "Настройки" }));
  await screen.findByLabelText("Память для игры");
  fireEvent.click(screen.getByRole("button", { name: /Полная проверка и восстановление/ }));
  expect(screen.getByRole("dialog", { name: "Вход в RE:CREATED" })).toBeTruthy();
  if (mode === "cancel") {
    fireEvent.keyDown(document, { key: "Escape" });
    fireEvent.click(screen.getByRole("button", { name: /Гость Войти/ }));
  }
  fireEvent.change(screen.getByPlaceholderText("Имя пользователя"), { target: { value: username } });
  fireEvent.change(screen.getByPlaceholderText("••••••••"), { target: { value: "private-test-value" } });
  fireEvent.click(screen.getByRole("button", { name: "Войти в аккаунт" }));
  await screen.findByRole("button", { name: "Играть" });
  expect(invoke).not.toHaveBeenCalledWith("game_prepare");
  if (mode === "continue") {
    fireEvent.click(screen.getByRole("button", { name: "Проверить файлы игры" }));
    await screen.findByText("Сборка готова к игре");
    expect(invoke.mock.calls.filter(([op]) => op === "game_prepare")).toHaveLength(1);
  } else {
    expect(screen.queryByRole("dialog")).toBeNull();
  }
  expect(invoke).not.toHaveBeenCalledWith("game_start");
});

it.each(["arrives", "offline", "timeout", "account change"])("handles Play before the first profile response (%s)", async mode => {
  Object.assign(window, { __TAURI_INTERNALS__: {} });
  const account = "12345678-1234-1234-1234-123456789ac0";
  owner.mockReturnValue(account);
  restore.mockResolvedValue({ username: "engineer" });
  probe.mockResolvedValue(unavailableStatus);
  let resolve!: (value: unknown) => void;
  const pending = new Promise(done => { resolve = done; });
  invoke.mockImplementation(async command => {
    if (command === "game_status" || command === "game_start") return stopped;
    if (command === "update_status") return idleUpdate;
    if (command === "launcher_profile") return pending;
  });
  const response = { profile: {
    platformUserId: account, username: "engineer", minecraftUuid: null, starterRoute: "community",
    starterCity: "12345678-1234-1234-1234-123456789ac1", starterCityName: "Северный порт",
    cityState: "CURRENT", city: "", role: "", playTicks: 0, registeredAt: "2026-01-01",
  }};
  const launches = () => invoke.mock.calls.filter(([op]) => op === "game_start");
  render(<StrictMode><App/></StrictMode>);
  const play = await screen.findByRole("button", { name: "Играть" });
  fireEvent.click(play);
  fireEvent.click(play);
  expect((play as HTMLButtonElement).disabled).toBe(true);
  expect(launches()).toEqual([]);
  if (mode === "account change") owner.mockReturnValue(null);
  if (mode === "timeout") await waitFor(() => expect(launches()).toHaveLength(1), { timeout: 2500 });
  await act(async () => { resolve(mode === "offline" ? null : response); });
  await waitFor(() => expect((play as HTMLButtonElement).disabled).toBe(false));
  expect(launches()).toEqual(mode === "account change" ? [] :
    mode === "arrives" ? [["game_start", { starterRoute: "community", inviteCity: response.profile.starterCity }]] : [["game_start"]]);
  expect(invoke.mock.calls.filter(([op]) => op === "launcher_profile")).toHaveLength(1);
});

it.each([
  { website: "explore", select: "", expected: "explore", veteran: false },
  { website: "community", select: "Основать город", expected: "city", veteran: false },
  { website: "city", select: "Без маршрута", expected: "", veteran: false },
  { website: "unknown", select: "", expected: "", veteran: false },
  { website: "community", select: "", expected: "", veteran: true },
])("only sends the new player's selected route on Play ($website, $select, veteran=$veteran)", async ({ website, select, expected, veteran }) => {
  Object.assign(window, { __TAURI_INTERNALS__: {} });
  const account = "12345678-1234-1234-1234-123456789abc";
  localStorage.removeItem(`recreated.starterRoute.${account}`);
  owner.mockReturnValue(account);
  restore.mockResolvedValue({ username: "engineer" });
  probe.mockResolvedValue(unavailableStatus);
  invoke.mockImplementation(async command => {
    if (command === "game_status" || command === "game_start") return stopped;
    if (command === "update_status") return idleUpdate;
    if (command === "launcher_profile") return { profile: {
      platformUserId: account, username: "engineer", minecraftUuid: veteran ? account : null, starterRoute: website,
      cityState: "CURRENT", city: "", role: "", playTicks: 0, registeredAt: "2026-01-01",
    }};
    if (command === "social_view") return { owner: account, reports: [], snapshot: { revision: 1, contacts: [], events: [] } };
  });
  render(<StrictMode><App/></StrictMode>);
  if (veteran) {
    await screen.findByText("Время в игре · 0 мин");
    expect(screen.getByText("Мой профиль")).toBeTruthy();
    expect(screen.queryByText("Найти компанию")).toBeNull();
  } else {
    const ticket = await screen.findByRole("button", { name: /Выбрать первую цель|в игре · Изменить/ });
    if (select) {
      ticket.focus();
      fireEvent.click(ticket);
      fireEvent.click(screen.getByRole("button", { name: select }));
      await waitFor(() => expect(document.activeElement).toBe(ticket));
    }
    if (expected) expect(ticket.querySelector("kbd")?.textContent).toBe(expected === "city" ? "F8" : "F9");
    else expect(ticket.textContent).toContain("Выбрать первую цель");
  }
  expect(invoke.mock.calls.some(([op]) => op === "game_start")).toBe(false);
  fireEvent.click(screen.getByRole("button", { name: "Играть" }));
  await waitFor(() => expect(invoke.mock.calls.filter(([op]) => op === "game_start"))
    .toEqual([expected ? ["game_start", { starterRoute: expected }] : ["game_start"]]));
  localStorage.removeItem(`recreated.starterRoute.${account}`);
});

it("opens the website city from home and allows a different choice before the first launch", async () => {
  Object.assign(window, { __TAURI_INTERNALS__: {} });
  const account = "12345678-1234-1234-1234-123456789ac0";
  const port = {id:"12345678-1234-1234-1234-123456789ac1", name:"Порт", level:2,
    residents:5, colorRgb:null, specialty:"rail", expiresAt:1800000000000};
  const town = {...port, id:"12345678-1234-1234-1234-123456789ac2", name:"Заречье"};
  owner.mockReturnValue(account);
  restore.mockResolvedValue({ username:"engineer" });
  probe.mockResolvedValue(unavailableStatus);
  invoke.mockImplementation(async command => {
    if (command === "game_status" || command === "game_start") return stopped;
    if (command === "update_status") return idleUpdate;
    if (command === "launcher_profile") return {profile:{
      platformUserId:account, username:"engineer", minecraftUuid:null, cityState:"CURRENT", city:"", role:"",
      starterCity:port.id, starterCityName:port.name, playTicks:0, registeredAt:"2026-01-01",
    }};
    if (command === "city_board") return {current:true,cities:[town,port],mine:[],applied:[],starterCity:port.id,hasCharacter:false};
  });
  render(<App/>);
  fireEvent.click(await screen.findByRole("button",{name:/Выбрано на сайте · Порт/}));
  fireEvent.click(await screen.findByRole("button",{name:"Взять в игру"}));
  fireEvent.click(screen.getByRole("button",{name:"Главная страница"}));
  expect(screen.getByRole("button",{name:/Выбрано для игры · Заречье/})).toBeTruthy();
  fireEvent.click(screen.getByRole("button",{name:"Играть"}));
  await waitFor(() => expect(invoke).toHaveBeenCalledWith("game_start",{inviteCity:town.id}));
  expect(invoke.mock.calls.filter(([op]) => op === "city_board")).toEqual([["city_board",{command:{kind:"list"}}]]);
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
  fireEvent.change(screen.getByPlaceholderText("3–32 символа, начиная с буквы"), { target: { value: "RailMaster" } });
  fireEvent.change(screen.getByPlaceholderText("Минимум 12 символов"), { target: { value: "private-test-value" } });
  const login = screen.getByRole("button", { name: /Уже зарегистрированы/ });
  login.focus();
  fireEvent.click(login);
  expect(screen.getByRole("dialog", { name: "Вход в RE:CREATED" })).toBeTruthy();
  expect((screen.getByPlaceholderText("Имя пользователя") as HTMLInputElement).value).toBe("RailMaster");
  expect((screen.getByPlaceholderText("••••••••") as HTMLInputElement).value).toBe("");
  fireEvent.keyDown(document, { key: "Escape" });
  await waitFor(() => expect(document.activeElement).toBe(trigger));
});

it("goes from one registration form to Play only after the separate computer approval", async () => {
  probe.mockResolvedValue(unavailableStatus);
  const registration = {
    registrationId: "12345678-1234-1234-1234-123456789abc", pollingToken: "a".repeat(43),
    telegramDeepLink: "https://t.me/testbot?start=" + "b".repeat(43),
    expiresAt: "2099-01-01T00:00:00Z", verificationCode: "ABCDE-FGHJK",
  };
  const device = { telegramDeepLink: "https://t.me/testbot?start=d_" + "c".repeat(43), expiresAt: registration.expiresAt };
  const account = { username: "engineer", status: "AUTHENTICATED" as const, platformUserId: registration.registrationId };
  vi.spyOn(accountApi, "register").mockResolvedValue(registration);
  vi.spyOn(accountApi, "status").mockResolvedValue({ state: "COMPLETED", expiresAt: registration.expiresAt, platformUserId: account.platformUserId });
  vi.mocked(authGateway.login).mockResolvedValue(device);
  let approve!: () => void;
  vi.mocked(authGateway.finishDevice).mockImplementation(() => new Promise(resolve => {
    approve = () => resolve(account);
  }));
  render(<StrictMode><App/></StrictMode>);
  fireEvent.click(screen.getByRole("button", { name: "Создать аккаунт" }));
  fireEvent.change(screen.getByPlaceholderText("3–32 символа, начиная с буквы"), { target: { value: account.username } });
  fireEvent.change(screen.getByPlaceholderText("Минимум 12 символов"), { target: { value: "private-test-value" } });
  fireEvent.click(screen.getByLabelText("Я принимаю правила сервера"));
  fireEvent.click(screen.getByText("Продолжить в Telegram"));
  await screen.findByRole("img", { name: "QR-код подтверждения устройства" });
  expect(authGateway.login).toHaveBeenCalledOnce();
  expect(authGateway.finishDevice).toHaveBeenCalledOnce();
  expect(screen.queryByPlaceholderText("••••••••")).toBeNull();
  expect(screen.queryByRole("button", { name: "Играть" })).toBeNull();
  vi.mocked(authGateway.getSessionUsername).mockReturnValue(account.username);
  await act(async () => approve());
  expect(await screen.findByRole("button", { name: "Играть" })).toBeTruthy();
  expect(screen.queryByRole("dialog")).toBeNull();
});
