import { cleanup, fireEvent, render, renderHook, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { invoke } from "@tauri-apps/api/core";
import { SettingsPanel } from "../components/SettingsPanel";
import { idleUpdate } from "./gameGateway";
import { useTrayNotices } from "./useTrayNotices";

vi.mock("@tauri-apps/api/core", () => ({ invoke: vi.fn() }));
vi.mock("./launcherSettings", () => ({ launcherSettings: {
  load: async () => ({ memoryGb: 6, width: 1280, height: 720, autoStart: true, disabledMods: [] }),
  memory: async () => ({ totalGb: 16, maxGb: 12 }),
  folderPath: async () => String.raw`D:\Recreated\instances\alpha`,
} }));
beforeEach(() => {
  vi.stubGlobal("__TAURI_INTERNALS__", {});
  vi.mocked(invoke).mockResolvedValue(undefined);
});
afterEach(() => { cleanup(); vi.unstubAllGlobals(); vi.restoreAllMocks(); vi.resetAllMocks(); });

it("reports recovery once, ignoring first load and unknown probes", () => {
  const { rerender } = renderHook((state: Parameters<typeof useTrayNotices>[1]) =>
    useTrayNotices("", state, undefined, undefined), { initialProps: "online" as Parameters<typeof useTrayNotices>[1] });
  rerender("unknown"); rerender("online");
  expect(invoke).not.toHaveBeenCalled();
  rerender("offline"); rerender("unknown"); rerender("online"); rerender("online");
  expect(invoke).toHaveBeenCalledExactlyOnceWith("tray_notice", { notice: "server" });
});

it("groups known friends, ignores requests and resets on account change", () => {
  const contacts = (online: boolean) => ["a", "b"].map(id => ({ id, online, relation: "FRIEND" }));
  const { rerender } = renderHook(({ owner, list }) => useTrayNotices(owner, "online", list, undefined),
    { initialProps: { owner: "one", list: contacts(true) } });
  rerender({ owner: "one", list: contacts(false) });
  rerender({ owner: "two", list: contacts(true) });
  rerender({ owner: "two", list: contacts(false).concat({ id: "c", online: false, relation: "INCOMING" }) });
  rerender({ owner: "two", list: contacts(false).concat({ id: "c", online: true, relation: "INCOMING" }) });
  expect(invoke).not.toHaveBeenCalled();
  rerender({ owner: "two", list: contacts(true) });
  rerender({ owner: "two", list: contacts(true) });
  expect(invoke).toHaveBeenCalledExactlyOnceWith("tray_notice", { notice: "friends" });
});

it("only reports a finished repair with changed files", () => {
  const { rerender } = renderHook((update) => useTrayNotices("", "online", undefined, update),
    { initialProps: idleUpdate });
  for (const changedFiles of [0, 2]) {
    rerender({ ...idleUpdate, phase: "CHECKING" });
    rerender({ ...idleUpdate, phase: "READY", changedFiles });
    rerender({ ...idleUpdate, phase: "READY", changedFiles });
  }
  expect(invoke).toHaveBeenCalledExactlyOnceWith("tray_notice", { notice: "game" });
});

it("saves startup separately and keeps the previous switch on write failure", async () => {
  vi.spyOn(navigator, "platform", "get").mockReturnValue("Win32");
  vi.mocked(invoke).mockImplementation(async command => command === "desktop_settings"
    ? { startup: false, friends: true, server: true, updates: true } : true);
  render(<SettingsPanel open onClose={() => {}}/>);
  fireEvent.click(screen.getByText("Трей"));
  const startup = await screen.findByLabelText("Запускать при входе в Windows");
  expect(startup.getAttribute("aria-checked")).toBe("false");
  fireEvent.click(startup);
  await waitFor(() => expect(startup.getAttribute("aria-checked")).toBe("true"));
  expect(invoke).toHaveBeenCalledWith("set_desktop_setting", { setting: "startup", enabled: true });
  vi.mocked(invoke).mockRejectedValueOnce(new Error("denied"));
  const friends = screen.getByLabelText("Друзья входят в игру");
  fireEvent.click(friends);
  await screen.findByRole("alert");
  expect(friends.getAttribute("aria-checked")).toBe("true");
});
