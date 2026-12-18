import { act, cleanup, renderHook } from "@testing-library/react";
import { listen } from "@tauri-apps/api/event";
import { afterEach, expect, it, vi } from "vitest";
import { gameGateway, idleUpdate, stopped } from "./gameGateway";
import { useGameJob } from "./useGameJob";

vi.mock("@tauri-apps/api/event", () => ({ listen: vi.fn(async () => () => {}) }));

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.restoreAllMocks();
  Reflect.deleteProperty(window, "__TAURI_INTERNALS__");
});

it("polls slowly at rest, follows an active job and refreshes on return from the tray", async () => {
  vi.useFakeTimers();
  Object.defineProperty(window, "__TAURI_INTERNALS__", { value: {}, configurable: true });
  const visibility = vi.spyOn(document, "hidden", "get").mockReturnValue(false);
  const status = vi.spyOn(gameGateway, "status").mockResolvedValue(stopped);
  const progress = vi.spyOn(gameGateway, "updateStatus").mockResolvedValue(idleUpdate);
  const { result } = renderHook(() => useGameJob());
  const advance = (ms: number) => act(async () => { await vi.advanceTimersByTimeAsync(ms); });
  await advance(11000);
  expect(status).toHaveBeenCalledTimes(1);
  status.mockResolvedValue({ ...stopped, state: "STARTING" });
  await advance(1000);
  await advance(750);
  expect(status).toHaveBeenCalledTimes(3);
  visibility.mockReturnValue(true);
  await act(async () => { document.dispatchEvent(new Event("visibilitychange")); });
  await advance(29000);
  expect(status).toHaveBeenCalledTimes(4);
  status.mockResolvedValue({ ...stopped, state: "RUNNING" });
  visibility.mockReturnValue(false);
  await act(async () => { window.dispatchEvent(new Event("focus")); });
  expect(result.current.game.state).toBe("RUNNING");
  expect(progress).toHaveBeenCalledTimes(5);
});

it("keeps a native completion that arrives before the launch command returns", async () => {
  Object.defineProperty(window, "__TAURI_INTERNALS__", { value: {}, configurable: true });
  let finish!: (value: typeof stopped) => void;
  const start = vi.spyOn(gameGateway, "start").mockImplementation(() => new Promise(resolve => { finish = resolve; }));
  vi.spyOn(gameGateway, "status").mockRejectedValue(Error("momentary IPC failure"));
  vi.spyOn(gameGateway, "updateStatus").mockResolvedValue(idleUpdate);
  const { result } = renderHook(() => useGameJob());
  const emit = vi.mocked(listen).mock.calls.at(-1)![1];
  await act(async () => { void result.current.run("launch"); void result.current.run("launch"); });
  expect(start).toHaveBeenCalledOnce();
  await act(async () => emit({ event:"game-job", id: 1, payload: { ...stopped, state: "RUNNING" } }));
  await act(async () => finish({ ...stopped, state: "STARTING" }));
  expect(result.current.game.state).toBe("RUNNING");
});

it("does not resurrect a previous failure while a retry is being accepted", async () => {
  Object.defineProperty(window, "__TAURI_INTERNALS__", { value: {}, configurable: true });
  const progress = vi.spyOn(gameGateway, "updateStatus").mockResolvedValue({ ...idleUpdate, phase: "FAILED" });
  const status = vi.spyOn(gameGateway, "status").mockResolvedValue({ ...stopped, state: "FAILED" });
  let finish!: (value: typeof idleUpdate) => void;
  vi.spyOn(gameGateway, "prepare").mockImplementation(() => new Promise(resolve => { finish = resolve; }));
  const { result } = renderHook(() => useGameJob());
  await act(async () => { void result.current.run("check"); });
  expect(result.current.update.phase).toBe("CHECKING");
  expect(result.current.game.state).toBe("STARTING");
  const ready = { ...idleUpdate, phase: "READY" as const };
  status.mockResolvedValue(stopped);
  progress.mockResolvedValue(ready);
  await act(async () => finish(ready));
  expect(result.current.game.state).toBe("STOPPED");
  expect(result.current.update.phase).toBe("READY");
});
