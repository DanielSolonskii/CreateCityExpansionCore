import { act, cleanup, fireEvent, render, renderHook, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { useStarterRoute } from "../services/starterRoute";
import { StarterTicketDialog } from "./StarterTicket";

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  localStorage.clear();
});

it("follows the website until a player chooses a route or explicitly opts out", () => {
  const { result, rerender, unmount } = renderHook(
    ({ owner, route }) => useStarterRoute(owner, route),
    { initialProps: { owner: "one", route: "explore" } },
  );
  expect(result.current.route).toBe("explore");
  rerender({ owner: "one", route: "city" });
  expect(result.current.route).toBe("city");
  act(() => result.current.choose("community"));
  rerender({ owner: "one", route: "explore" });
  expect(result.current.route).toBe("community");
  rerender({ owner: "two", route: "city" });
  expect(result.current.route).toBe("city");
  act(() => result.current.choose(null));
  expect(result.current.route).toBeUndefined();
  rerender({ owner: "", route: "city" });
  expect(result.current.route).toBeUndefined();
  unmount();
  expect(renderHook(() => useStarterRoute("two", "explore")).result.current.route).toBeUndefined();
  expect(renderHook(() => useStarterRoute("one", "city")).result.current.route).toBe("community");
});

it("ignores unknown route data without disabling the rest of the profile", () => {
  localStorage.setItem("recreated.starterRoute.one", "some-other-route");
  const { result, rerender } = renderHook(route => useStarterRoute("one", route), { initialProps: "CITY" });
  expect(result.current.route).toBeUndefined();
  rerender("explore\ncity");
  expect(result.current.route).toBeUndefined();
  rerender("explore");
  expect(result.current.route).toBe("explore");
});

it("keeps the selected route for this player when local storage is unavailable", () => {
  vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => { throw Error("blocked"); });
  vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => { throw Error("blocked"); });
  const { result } = renderHook(() => useStarterRoute("one", "city"));
  expect(result.current.route).toBe("city");
  act(() => result.current.choose("community"));
  expect(result.current.route).toBe("community");
  expect(result.current.temporary).toBe(true);
});

it("offers the same three first steps as the website, plus free play", () => {
  const choose = vi.fn(), close = vi.fn();
  render(<StarterTicketDialog route="city" name="RailMaster" onChoose={choose} onClose={close}/>);
  expect(screen.getByText("Билет для RailMaster")).toBeTruthy();
  for (const [name, id, key] of [
    ["Исследовать Моржеград", "explore", "F9"],
    ["Основать город", "city", "F8"],
    ["Найти компанию", "community", "O"],
  ]) {
    const option = screen.getByRole("button", { name, pressed: id === "city" });
    expect(option.querySelector("kbd")?.textContent).toBe(key);
    fireEvent.click(option);
    expect(choose).toHaveBeenLastCalledWith(id);
  }
  fireEvent.click(screen.getByRole("button", { name: "Без маршрута" }));
  expect(choose).toHaveBeenLastCalledWith(null);
  fireEvent.keyDown(document, { key: "Escape" });
  expect(close).toHaveBeenCalledOnce();
  expect(choose).toHaveBeenCalledTimes(4);
});
