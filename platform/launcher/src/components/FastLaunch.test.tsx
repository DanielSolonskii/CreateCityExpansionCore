import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { SettingsPanel } from "./SettingsPanel";
import { launcherSettings, defaultSettings } from "../services/launcherSettings";

vi.mock("@tauri-apps/api/core", () => ({ invoke: vi.fn(async () => false) }));
afterEach(() => { cleanup(); vi.restoreAllMocks(); });

it("keeps dynamic resources optional and saves the choice with game settings", async () => {
  vi.spyOn(launcherSettings, "load").mockResolvedValue(defaultSettings);
  vi.spyOn(launcherSettings, "memory").mockResolvedValue({ totalGb: 16, maxGb: 12, recommendedGb: 6 });
  const save = vi.spyOn(launcherSettings, "save").mockResolvedValue();
  render(<SettingsPanel open onClose={() => {}}/>);
  const toggle = await screen.findByRole("switch", { name: /Быстрый запуск/ });
  expect(toggle.getAttribute("aria-checked")).toBe("false");
  fireEvent.click(toggle);
  fireEvent.click(screen.getByText("Сохранить настройки"));
  await waitFor(() => expect(save).toHaveBeenCalledWith({ ...defaultSettings, dynamicResources: true }));
});
