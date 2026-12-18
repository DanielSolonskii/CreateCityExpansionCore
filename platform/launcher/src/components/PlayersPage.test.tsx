import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { PlayersPage } from "./PlayersPage";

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
