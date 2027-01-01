import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { CitiesPage } from "./CitiesPage";

const { invoke } = vi.hoisted(() => ({ invoke: vi.fn() }));
vi.mock("@tauri-apps/api/core", () => ({ invoke }));
vi.mock("../../../website/public/city-card.js", () => ({
  drawCityCard: async () => ({ toDataURL: () => "data:image/png;base64,abc" }),
}));

const port = { id: "40fffceb-a1d4-48b3-aafa-944dc2ec8e85", name: "Порт", level: 3, residents: 12,
  colorRgb: null, specialty: "rail", expiresAt: 1800000000000 };
const town = { ...port, id: "40fffceb-a1d4-48b3-aafa-944dc2ec8e86", name: "Заречье", specialty: "industry" };
const board = { current: true, cities: [port, town], mine: [], applied: [], starterCity: town.id, hasCharacter: true };
const closed = { ...port, role: "BUILDER", specialty: undefined, expiresAt: undefined };
const props = { authenticated: true, player: "RailMaster", onLogin: vi.fn(), onPick: vi.fn() };
const button = (name: string) => screen.getByRole("button", { name });
const inPort = () => within(screen.getByRole("article", { name: port.name }));
afterEach(() => {
  cleanup();
  vi.resetAllMocks();
  vi.unstubAllGlobals();
});

it("browses public invitations, filters by activity and signs in only on demand", async () => {
  invoke.mockResolvedValue(board);
  render(<CitiesPage {...props} authenticated={false}/>);
  await screen.findByText("Порт");
  expect(invoke).toHaveBeenCalledWith("city_board", {command: {kind: "public"}});
  expect(screen.queryByText("Мои города")).toBeNull();
  expect(screen.queryByText("Выбрано на сайте")).toBeNull();
  fireEvent.change(screen.getByLabelText("Занятие"), {target: {value: "rail"}});
  expect(screen.queryByText("Заречье")).toBeNull();
  fireEvent.click(button("Войти и откликнуться"));
  expect(props.onLogin).toHaveBeenCalledWith(port.id);
  expect(invoke).toHaveBeenCalledTimes(1);
});

it("offers the website choice before first play without submitting an application", async () => {
  invoke.mockResolvedValue({...board, hasCharacter: false});
  render(<CitiesPage {...props} selected={town.id}/>);
  await screen.findByText("Выбрано на сайте");
  expect(screen.getAllByRole("article")[0].getAttribute("aria-label")).toBe(town.name);
  expect(screen.queryByText("Подать заявку")).toBeNull();
  expect(screen.getByText("/cities")).toBeTruthy();
  fireEvent.click(button("Взять в игру"));
  expect(props.onPick).toHaveBeenCalledWith({ id: port.id, name: port.name });
  expect(invoke).toHaveBeenCalledTimes(1);
});

it("sends trimmed text only once, then shows the outstanding application", async () => {
  let release!: () => void;
  const pending = new Promise(resolve => { release = () => resolve({status: "OK"}); });
  invoke.mockImplementation(async (_op, {command}) => command.kind === "apply" ? pending : board);
  render(<CitiesPage {...props}/>);
  await screen.findByText("Порт");
  fireEvent.click(inPort().getByText("Подать заявку"));
  const field = screen.getByLabelText("Сообщение главе города");
  fireEvent.change(field, {target: {value:"§a"}});
  expect((button("Отправить") as HTMLButtonElement).disabled).toBe(true);
  fireEvent.change(field, {target: {value:" Помогу со стройкой "}});
  fireEvent.click(button("Отправить")); fireEvent.click(button("Отправляем…"));
  expect(invoke.mock.calls.filter(([,a]) => a.command.kind === "apply")).toEqual([
    ["city_board", {command: {kind:"apply", city:port.id, text:"Помогу со стройкой"}}],
  ]);
  await act(async () => release());
  expect(inPort().getByText(/Заявка отправлена/)).toBeTruthy();
});

it("does not offer an application to members of any city and saves a personal card for a closed city", async () => {
  invoke.mockImplementation(async op => op === "save_city_souvenir" ? "example.png" :
    {...board, cities:[town], mine:[{...closed, role:"RESIDENT"}]});
  render(<CitiesPage {...props}/>);
  await screen.findByText("Заречье");
  expect(screen.queryByText("Подать заявку")).toBeNull();
  fireEvent.click(button("Мои города"));
  expect(screen.queryByText("Открыть набор")).toBeNull();
  expect(screen.queryByText("Открытка")).toBeNull();
  fireEvent.click(button("Моя открытка"));
  fireEvent.click(await screen.findByRole("button", {name:"Сохранить"}));
  await screen.findByText(/example.png/);
  expect(invoke).toHaveBeenCalledWith("save_city_souvenir", {png:"data:image/png;base64,abc"});
});

it.each(["OWNER","ADMIN","BUILDER"])("keeps recruitment pending until a new snapshot confirms it for %s", async role => {
  let confirmed = false;
  invoke.mockImplementation(async (_op, {command}) => command.kind === "recruit" ? {status:"PENDING"} :
    {...board, cities: [town], mine: [{...(confirmed ? port : closed), role}]});
  render(<CitiesPage {...props}/>);
  await screen.findByText("Заречье");
  fireEvent.click(button("Мои города"));
  fireEvent.click(button("Открыть набор"));
  fireEvent.change(screen.getByRole("combobox"), {target:{value:"rail"}});
  fireEvent.click(button("Открыть на 7 дней"));
  await screen.findByText(/Ждём подтверждения из игры/);
  expect(invoke).toHaveBeenCalledWith("city_board",{command:{kind:"recruit",city:port.id,specialty:"rail"}});
  expect(screen.getByText("Набор закрыт")).toBeTruthy();
  confirmed = true;
  fireEvent.click(button("Обновить города"));
  fireEvent.click(await screen.findByRole("button",{name:"Управлять набором"}));
  fireEvent.click(button("Закрыть набор"));
  await screen.findByText(/Ждём подтверждения из игры/);
  expect(invoke).toHaveBeenCalledWith("city_board",{command:{kind:"recruit",city:port.id,specialty:"closed"}});
  expect(screen.getByText("Прокладываем железную дорогу")).toBeTruthy();
});

it("hides stale listings and lets the player retry without exposing raw errors", async () => {
  invoke.mockRejectedValueOnce("private network error").mockResolvedValueOnce({...board,current:false}).mockResolvedValue(board);
  render(<CitiesPage {...props}/>);
  await screen.findByRole("alert");
  expect(document.body.textContent).not.toContain("private");
  fireEvent.click(button("Повторить"));
  await screen.findByText(/Ждём свежих данных/);
  expect(screen.queryByRole("article")).toBeNull();
  fireEvent(window, new Event("focus"));
  await screen.findByText("Порт");
  expect(screen.getAllByRole("article")).toHaveLength(2);
});

it("only opens or copies the public city link without private fields", async () => {
  invoke.mockResolvedValue(board);
  const writeText = vi.fn().mockResolvedValue(undefined);
  vi.stubGlobal("navigator", { clipboard:{writeText} });
  render(<CitiesPage {...props}/>);
  await screen.findByText("Порт");
  fireEvent.click(inPort().getByText("Открытка"));
  expect(invoke).toHaveBeenCalledWith("open_city_card", {city:port.id});
  fireEvent.click(button("Скопировать приглашение в Порт"));
  await waitFor(() => expect(writeText).toHaveBeenCalledWith(`https://recreated.ru/?city=${port.id}#cities`));
  expect(await screen.findByText("Ссылка скопирована")).toBeTruthy();
});
