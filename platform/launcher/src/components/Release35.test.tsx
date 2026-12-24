import { cleanup, fireEvent, render, renderHook, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { invoke } from "@tauri-apps/api/core";
import { useTrayNotices } from "../services/useTrayNotices";
import { gameFailure } from "../services/gameFeedback";
import { idleUpdate, stopped } from "../services/gameGateway";
import { NewsPage } from "./NewsPage";
import { PlayersPage } from "./PlayersPage";
import { GameUpdatePanel, mb } from "./GameUpdatePanel";
import { LaunchBar } from "./LaunchBar";

vi.mock("@tauri-apps/api/core", () => ({ invoke: vi.fn() }));
afterEach(() => { cleanup(); vi.unstubAllGlobals(); vi.restoreAllMocks(); vi.resetAllMocks(); });

it("filters by body and release with a persistent query on return", () => {
  const post = { id: "1", title: "Заводы", body: "Городской рынок", releaseVersion: "1.5.2", publishedAt: "2026-01-01", hasPhoto: false };
  render(<NewsPage items={[post, { ...post, id: "2", title: "Торги", releaseVersion: null }]}
    loading={false} error="" onRetry={vi.fn()} onBack={vi.fn()}/>);
  const search = (value: string) => fireEvent.change(screen.getByRole("searchbox"), { target: { value } });
  search("РЫНОК");
  expect(screen.getByText("Торги")).toBeTruthy();
  search("1.5");
  expect(screen.queryByText("Торги")).toBeNull();
  fireEvent.click(screen.getByText("Заводы"));
  fireEvent.click(screen.getByText("Назад к новостям"));
  expect(screen.getByDisplayValue("1.5")).toBeTruthy();
  search("авиапочта");
  fireEvent.click(screen.getByText("Очистить поиск"));
  expect(screen.getByText("Торги")).toBeTruthy();
});

it("finds secondary cities and shows the matching city", async () => {
  const town = { colorRgb: null, level: 2, residents: 10, role: "OWNER" };
  vi.mocked(invoke).mockResolvedValueOnce({ profile: { state: "ONLINE", players: [
    { id: "1", name: "Alex", cities: [{ ...town, name: "Лес" }, { ...town, name: "Южный порт" }] },
    { id: "2", name: "Ben", cities: [] }
  ] } });
  render(<PlayersPage authenticated login={vi.fn()}/>);
  fireEvent.change(await screen.findByRole("searchbox"), { target: { value: " ПОРТ " } });
  expect(screen.getByText("Южный порт")).toBeTruthy();
  expect(screen.queryByText("Ben")).toBeNull();
});

it("limits background notifications independently for five minutes", () => {
  vi.stubGlobal("__TAURI_INTERNALS__", {});
  vi.mocked(invoke).mockResolvedValue(undefined);
  const clock = vi.spyOn(performance, "now").mockReturnValue(0);
  const { rerender } = renderHook((online: boolean) => useTrayNotices("user", online ? "online" : "offline",
    [{ id: "1", relation: "FRIEND", online }], undefined), { initialProps: false });
  rerender(true);
  clock.mockReturnValue(299999);
  rerender(false); rerender(true);
  expect(invoke).toHaveBeenCalledTimes(2);
  clock.mockReturnValue(300000);
  rerender(false); rerender(true);
  expect(invoke).toHaveBeenCalledTimes(4);
});

it("offers the game folder for insufficient space without echoing arbitrary errors", () => {
  vi.mocked(invoke).mockResolvedValue(undefined);
  const game = { ...stopped, state: "FAILED" as const, message: "DISK_SPACE:2100:500" };
  render(<GameUpdatePanel progress={idleUpdate} game={game} onRetry={vi.fn()} onClose={vi.fn()}/>);
  expect(screen.getByRole("alert").textContent).toContain("2100 МБ, свободно 500 МБ");
  fireEvent.click(screen.getByText("Открыть папку игры"));
  expect(invoke).toHaveBeenCalledWith("open_game_folder");
  expect(gameFailure({ ...game, message: "DISK_SPACE:0:1 private" }, idleUpdate)).not.toContain("private");
});

it("shows progress of the active download stage", () => {
  expect(mb(2 ** 30)).toBe("1.00 ГБ");
  render(<LaunchBar authenticated required={false} lastAction="launch" game={{ ...stopped, state: "STARTING" }}
    update={{ ...idleUpdate, phase: "DOWNLOADING", downloadedBytes: 40, totalBytes: 100 }}
    onAction={vi.fn()} onDetails={vi.fn()}>{null}</LaunchBar>);
  expect(screen.getByRole("status").textContent).toContain("40%");
});
