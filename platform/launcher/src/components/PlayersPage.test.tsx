import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { PlayersPage } from "./PlayersPage";
import type { Social } from "./SocialPanel";

const invoke = vi.hoisted(() => vi.fn());
vi.mock("@tauri-apps/api/core", () => ({ invoke }));
afterEach(() => { cleanup(); invoke.mockReset(); });

it("keeps the search when returning from a live profile", async () => {
  const player = { id: "a", name: "Alice", cities: [
    { name: "Порт", colorRgb: 255, role: "OWNER", level: 3, residents: 8 }
  ] };
  const list = { profile: { state: "ONLINE", players: [player, { id: "b", name: "Bob", cities: [] }] } };
  invoke.mockResolvedValueOnce(list).mockResolvedValueOnce({ profile: { state: "ONLINE", players: [player] } })
    .mockResolvedValueOnce(list);
  render(<PlayersPage authenticated login={vi.fn()}/>);
  fireEvent.change(await screen.findByRole("searchbox"), { target: { value: "LiC" } });
  expect(screen.queryByText("Bob")).toBeNull();
  fireEvent.click(screen.getByText("Alice"));
  await screen.findByText("Глава города");
  expect(invoke).toHaveBeenLastCalledWith("online_players", { target: "a" });
  fireEvent.click(screen.getByText("Все игроки"));
  await screen.findByDisplayValue("LiC");
  expect(screen.queryByText("Bob")).toBeNull();
});

it("does not request the roster before login", () => {
  render(<PlayersPage authenticated={false} login={vi.fn()}/>);
  expect(invoke).not.toHaveBeenCalled();
});

it("displays the selected player's achievements from the detail response", async () => {
  const player = { id: "a", name: "Alice", cities: [] };
  const profile = { state: "ONLINE", players: [player] };
  invoke.mockResolvedValueOnce({profile}).mockResolvedValueOnce({profile:{...profile, achievements:["alpha_player"]}});
  render(<PlayersPage authenticated login={vi.fn()}/>);
  fireEvent.click(await screen.findByText("Alice"));
  fireEvent.click(await screen.findByRole("button", {name:"Достижения"}));
  expect(screen.getByText("Альфа-игрок")).toBeTruthy();
});

it("keeps the roster usable after malformed data and rejects a different player's card", async () => {
  const alice = { id: "a", name: "Alice", cities: [] };
  invoke.mockResolvedValueOnce({ profile: { state: "ONLINE", players: [null] } })
    .mockResolvedValueOnce({ profile: { state: "ONLINE", players: [alice] } })
    .mockResolvedValueOnce({ profile: { state: "ONLINE", players: [{ ...alice, id: "b", name: "Bob" }] } });
  render(<PlayersPage authenticated login={vi.fn()}/>);
  await screen.findByText("Не удалось загрузить игроков");
  fireEvent.click(screen.getByLabelText("Обновить"));
  fireEvent.click(await screen.findByText("Alice"));
  await screen.findByText("Не удалось загрузить игроков");
  expect(screen.queryByText("Bob")).toBeNull();
});

it("explains first-time social access before a character exists", async () => {
  invoke.mockResolvedValue({ profile: { state: "ONLINE", players: [] } });
  const social = { snapshot: null, reports: [], act: vi.fn(), busy: false, status: "", unread: 0 };
  render(<PlayersPage authenticated login={vi.fn()} self={null} social={social}/>);
  await screen.findByText("Сейчас на сервере никого нет");
  fireEvent.click(screen.getByText("Друзья"));
  expect(screen.getByText(/после первого входа в игру/)).toBeTruthy();
  expect(invoke).toHaveBeenCalledOnce();
});

const social: Social = {
  owner: "owner", reports: [], act: vi.fn(), busy: false, status: "", unread: 0,
  snapshot: {
    revision: 1, events: [], contacts: [
      { id: "a", name: "Alice", online: true, relation: "FRIEND" },
      { id: "b", name: "Bob", online: true, relation: "INCOMING" },
      { id: "c", name: "Charlie", online: true, relation: "FRIEND" },
    ],
  },
};

it("filters the live roster by friendship or shared cities, with search and no extra requests", async () => {
  const town = { colorRgb: 255, role: "OWNER", level: 3, residents: 8 };
  const port = { ...town, name: "Порт" };
  invoke.mockResolvedValue({ profile: { state: "ONLINE", players: [
    { id: "me", name: "Myself", cities: [port] },
    { id: "a", name: "Alice", cities: [{ ...town, name: "Южный порт" }] },
    { id: "b", name: "Bob", cities: [{ ...town, name: "Лес" }, port] },
  ] } });
  render(<PlayersPage authenticated login={vi.fn()} self="me" social={social} myCities={["Город", "пОРТ"]}/>);
  fireEvent.click(await screen.findByRole("button", { name: "Мои города 1" }));
  expect(screen.getByText("Порт")).toBeTruthy();
  expect(screen.getByText("Bob")).toBeTruthy();
  expect(screen.queryByText("Myself")).toBeNull();
  expect(screen.queryByText("Alice")).toBeNull();
  fireEvent.click(screen.getByRole("button", { name: "Друзья 1" }));
  expect(screen.getByText("Alice")).toBeTruthy();
  expect(screen.queryByText("Bob")).toBeNull();
  fireEvent.change(screen.getByRole("searchbox"), { target: { value: "лес" } });
  expect(screen.getByText("В выбранной группе совпадений нет")).toBeTruthy();
  expect(screen.getByRole("button", { name: "Друзья 0", pressed: true })).toBeTruthy();
  fireEvent.click(screen.getByRole("button", { name: "Все 1" }));
  expect(screen.getByText("Лес")).toBeTruthy();
  expect(invoke).toHaveBeenCalledOnce();
});

it("distinguishes empty online groups from missing friend and city information", async () => {
  invoke.mockResolvedValue({ profile: { state: "ONLINE", players: [{ id: "me", name: "Myself", cities: [] }] } });
  const props = { authenticated: true, self: "me", login: vi.fn() };
  const { rerender } = render(<PlayersPage {...props} social={social} myCities={["Порт"]}/>);
  fireEvent.click(await screen.findByRole("button", { name: "Друзья 0" }));
  expect(screen.getByText("Сейчас никого из друзей нет в игре")).toBeTruthy();
  fireEvent.click(screen.getByRole("button", { name: "Мои города 0" }));
  expect(screen.getByText("Сейчас в игре нет других жителей ваших городов")).toBeTruthy();
  rerender(<PlayersPage {...props} social={{ ...social, snapshot: null }}/>);
  expect(screen.queryByRole("group", { name: "Фильтр игроков онлайн" })).toBeNull();
  expect(screen.getByText("Myself")).toBeTruthy();
});

it("opens a friend's chat directly without requesting the online roster", async () => {
  invoke.mockResolvedValue({ actor: "me", result: "ok", rooms: [], messages: [] });
  render(<PlayersPage authenticated login={vi.fn()} self="me" social={social} initialTab="chats" initialPeer="a"/>);
  await screen.findByText("Здесь появятся ваши диалоги");
  expect(invoke).toHaveBeenCalledOnce();
  expect(invoke).toHaveBeenCalledWith("chat_request", {
    command: { op: "LIST", type: "direct", target: "a", owner: "owner", page: 0 },
  });
});
