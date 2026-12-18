import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { GameUpdatePanel } from "./GameUpdatePanel";
import { LaunchBar } from "./LaunchBar";
import { idleUpdate, stopped } from "../services/gameGateway";

afterEach(() => { cleanup(); vi.useRealTimers(); vi.restoreAllMocks(); });

it("shows safe recovery instructions in both surfaces and lets players repair instead of relaunching", () => {
  const game = { ...stopped, state: "FAILED" as const, message: "Invalid signed manifest C:/private/staging" };
  const update = { ...idleUpdate, phase: "FAILED" as const, message: "Internal receipt failed" };
  const check = vi.fn(), retry = vi.fn();
  render(<>
    <LaunchBar authenticated game={game} update={update} lastAction="launch" onDetails={vi.fn()} onAction={retry} required={false}>{null}</LaunchBar>
    <GameUpdatePanel game={game} progress={update} retryLaunch onRetry={retry} onCheck={check} onClose={vi.fn()}/>
  </>);
  expect(screen.getAllByText(/Не удалось проверить файлы игры/)).toHaveLength(2);
  expect(document.body.textContent).not.toMatch(/private|staging|receipt|manifest/);
  fireEvent.click(screen.getByRole("button", { name: "Проверить файлы игры" }));
  expect(check).toHaveBeenCalledOnce();
  expect(retry).not.toHaveBeenCalled();
});

it("does not show stale failure or a measured percentage until totals are known", () => {
  const props = { game: { ...stopped, state: "STARTING" as const }, onRetry: vi.fn(), onClose: vi.fn() };
  const view = render(<GameUpdatePanel {...props} progress={{...idleUpdate, phase:"FAILED"}}/>);
  expect(screen.queryByRole("alert")).toBeNull();
  view.rerender(<GameUpdatePanel {...props} progress={{...idleUpdate, phase:"CHECKING"}}/>);
  expect(screen.getByRole("progressbar").hasAttribute("aria-valuenow")).toBe(false);
  view.rerender(<GameUpdatePanel {...props} game={stopped} progress={{...idleUpdate, phase:"READY", version:"alpha-0.1.17"}}/>);
  expect(screen.queryByText(/alpha/)).toBeNull();
  expect(screen.queryByText(/автоматически/)).toBeNull();
  view.rerender(<GameUpdatePanel {...props} game={stopped} progress={{...idleUpdate, phase:"READY", version:"1.2.3.4"}}/>);
  expect(screen.getByText("Версия сборки · 1.2.3.4")).toBeTruthy();
});

it("estimates remaining time from successive measurements and removes stale speed during stalls", () => {
  vi.useFakeTimers();
  const clock = vi.spyOn(performance, "now").mockReturnValue(0);
  const panel = (mb: number) => <GameUpdatePanel progress={{...idleUpdate, phase:"DOWNLOADING",
    downloadedBytes:mb*1048576,totalBytes:8*1048576}} game={stopped} onRetry={vi.fn()} onClose={vi.fn()}/>;
  const view = render(panel(0));
  clock.mockReturnValue(1000);
  view.rerender(panel(2));
  expect(screen.getByText(/2.0 МБ\/с · осталось около 3 с/)).toBeTruthy();
  act(() => vi.advanceTimersByTime(5100));
  expect(screen.queryByText(/осталось около/)).toBeNull();
});
