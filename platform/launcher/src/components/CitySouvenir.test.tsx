import { afterEach, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { CitySouvenir } from "./CitySouvenir";

const { draw, invoke } = vi.hoisted(() => ({ draw: vi.fn(), invoke: vi.fn() }));
vi.mock("../../../website/public/city-card.js", () => ({ drawCityCard: draw }));
vi.mock("@tauri-apps/api/core", () => ({ invoke }));
const city = { id: "12345678-1000-4600-8800-100000000002", name: "Тихая Гавань", level: 4, residents: 19 };
const open = () => {
  render(<CitySouvenir city={city} imageUrl="town.png" player="SkyCaptain"/>);
  const button = screen.getByRole("button", { name: "Моя открытка" });
  button.focus();
  fireEvent.click(button);
  return button;
};
afterEach(() => { cleanup(); vi.resetAllMocks(); });

it("can remove a resident's name before saving, and shows the actual saved filename", async () => {
  draw.mockImplementation(async (_city, _url, name) => ({
    toDataURL: () => "data:image/png;base64," + (name ? "c2lnbmVk" : "cGxhaW4=")
  }));
  invoke.mockResolvedValue("RE-CREATED-Город.png");
  const button = open();
  await screen.findByAltText(/SkyCaptain/);
  expect(invoke).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole("checkbox"));
  await screen.findByAltText(city.name);
  expect(draw).toHaveBeenLastCalledWith(city, "town.png", "");
  fireEvent.click(screen.getByText("Сохранить"));
  await screen.findByText(/RE-CREATED-Город.png/);
  expect(invoke).toHaveBeenCalledExactlyOnceWith("save_city_souvenir", {png: "data:image/png;base64,cGxhaW4="});
  fireEvent.keyDown(document, { key:"Escape" });
  await waitFor(() => expect(document.activeElement).toBe(button));
});

it("allows retry after rendering and write failures without exposing a system path", async () => {
  draw.mockRejectedValueOnce(Error("private")).mockResolvedValue({toDataURL: () => "data:image/png;base64,YQ=="});
  invoke.mockRejectedValue(Error("private"));
  open();
  fireEvent.click(await screen.findByText("Повторить"));
  fireEvent.click(await screen.findByText("Сохранить"));
  await screen.findByText(/Не удалось сохранить/);
  expect(document.body.textContent).not.toContain("private");
  expect((screen.getByText("Сохранить") as HTMLButtonElement).disabled).toBe(false);
});
