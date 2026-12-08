import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { ModSettings, recommend } from "./ModSettings";
import { useState } from "react";
import type { ModId } from "../services/launcherSettings";

vi.mock("@tauri-apps/api/core", () => ({
  invoke: async () => ({ cores: 8, gpus: ["NVIDIA GTX 1060 GeForce"], versions: { iris: "1.8.14" } }),
}));
afterEach(cleanup);

it("recommends conservatively and leaves unknown hardware unclassified", () => {
  expect(recommend(null, 16)).toBeNull();
  expect(recommend({cores: 4, gpus: ["Intel UHD"]}, 8)).toBe(0);
  expect(recommend({cores: 8, gpus: ["NVIDIA GeForce RTX 4070"]}, 32)).toBe(2);
});

it("keeps tools independent and exposes only approved switches", async () => {
  function Panel() {
    const [disabled, change] = useState<ModId[]>(["worldedit"]);
    return <ModSettings disabled={disabled} locked={false} totalGb={16} onChange={change}/>;
  }
  render(<Panel/>);
  await waitFor(() => expect(screen.getByText("Рекомендуем").parentElement?.textContent).toContain("Баланс"));
  const state = (name: string) => screen.getByRole("switch", {name}).getAttribute("aria-checked");
  expect(screen.getAllByRole("switch")).toHaveLength(7);
  fireEvent.click(screen.getByText("Баланс"));
  expect(state("WorldEdit")).toBe("false");
  expect(state("Iris Shaders")).toBe("false");
  expect(state("Distant Horizons")).toBe("false");
  fireEvent.click(screen.getByRole("switch", {name: "Iris Shaders"}));
  expect(screen.getByText("Пользовательский")).toBeTruthy();
  fireEvent.click(screen.getByText("Iris Shaders"));
  expect(screen.getByText("Версия 1.8.14").closest("[aria-hidden]")?.getAttribute("aria-hidden")).toBe("false");
  fireEvent.click(screen.getByText("Инструменты"));
  expect(screen.getAllByRole("switch")).toHaveLength(2);
});
