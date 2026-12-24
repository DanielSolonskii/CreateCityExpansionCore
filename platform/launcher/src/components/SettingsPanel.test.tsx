import {render,screen,fireEvent,waitFor,cleanup} from "@testing-library/react";
import {afterEach,beforeEach,it,expect,vi} from "vitest";
import {SettingsPanel} from "./SettingsPanel";
import {invoke} from "@tauri-apps/api/core";
vi.mock("@tauri-apps/api/core", () => ({ invoke: vi.fn(async () => true) }));
const api=vi.hoisted(()=>({load:vi.fn(),save:vi.fn(),openFolder:vi.fn(),folderPath:vi.fn(),memory:vi.fn()}));
vi.mock("../services/launcherSettings",()=>({launcherSettings:api}));
afterEach(()=>{cleanup();vi.clearAllMocks();});
const path = String.raw`D:\Игры пользователя\Recreated\instances\alpha`;
beforeEach(()=>{api.folderPath.mockResolvedValue(path);api.memory.mockResolvedValue({totalGb:16,maxGb:12,recommendedGb:6});});
it("loads native settings, saves real launch options and opens the actual folder",async()=>{
  api.load.mockResolvedValue({memoryGb:6,width:1600,height:900,hideAfterLaunch:true});api.save.mockResolvedValue(undefined);api.openFolder.mockResolvedValue(undefined);
  render(<SettingsPanel open onClose={()=>{}}/>);
  await waitFor(()=>expect((screen.getByLabelText("Память для игры") as HTMLInputElement).value).toBe("6"));
  fireEvent.change(screen.getByLabelText("Память для игры"),{target:{value:"8"}});
  fireEvent.change(screen.getByLabelText("Разрешение"),{target:{value:"1920x1080"}});
  fireEvent.click(screen.getByText("Сохранить настройки"));
  await waitFor(()=>expect(api.save).toHaveBeenCalledWith({memoryGb:8,width:1920,height:1080,hideAfterLaunch:true,autoStart:true,diagnosticsEnabled:true}));
  fireEvent.click(screen.getByText(path));expect(api.openFolder).toHaveBeenCalledOnce();
});
it("keeps the folder action available when the path cannot be read",async()=>{
  api.folderPath.mockRejectedValueOnce(new Error("unavailable"));
  api.load.mockResolvedValue(settings);
  api.openFolder.mockResolvedValue(undefined);
  render(<SettingsPanel open onClose={()=>{}}/>);
  await screen.findByText("Не удалось определить путь");
  fireEvent.click(screen.getByText("Папка игры"));
  expect(api.openFolder).toHaveBeenCalledOnce();
});
it("does not claim saved settings when native storage fails",async()=>{
  api.load.mockResolvedValue({memoryGb:4,width:1280,height:720,hideAfterLaunch:false});api.save.mockRejectedValue(new Error("private"));
  render(<SettingsPanel open onClose={()=>{}}/>);await waitFor(()=>expect((screen.getByLabelText("Память для игры") as HTMLInputElement).disabled).toBe(false));
  expect((screen.getByText("Сохранить настройки") as HTMLButtonElement).disabled).toBe(true);
  fireEvent.change(screen.getByLabelText("Память для игры"),{target:{value:"5"}});
  fireEvent.click(screen.getByText("Сохранить настройки"));await waitFor(()=>expect(screen.getByRole("status").textContent).toContain("Не удалось сохранить"));
});

const settings = { memoryGb: 4, width: 1280, height: 720, hideAfterLaunch: false };

it("does not invent enabled mods or diagnostic preferences when native settings are unavailable", async () => {
  api.load.mockRejectedValueOnce(new Error("offline"));
  render(<SettingsPanel open onClose={vi.fn()}/>);
  await screen.findByText("Не удалось загрузить настройки игры.");
  expect(screen.queryByRole("switch", {name: "Диагностика и обратная связь"})).toBeNull();
  fireEvent.click(screen.getByText("Моды"));
  expect(screen.getByText("Iris Shaders")).toBeTruthy();
  expect(screen.queryByRole("switch", {name: "Iris Shaders"})).toBeNull();
  expect(screen.getByText("Кинематографичный").closest("button")?.getAttribute("aria-pressed")).toBe("false");
});

it("keeps edits on Escape, and requires an explicit discard before closing", async () => {
  api.load.mockResolvedValue(settings);
  const close = vi.fn();
  render(<SettingsPanel open onClose={close}/>);
  fireEvent.click(await screen.findByText("Рекомендуется 6 ГБ · применить"));
  fireEvent.keyDown(document, { key: "Escape" });
  expect(close).not.toHaveBeenCalled();
  fireEvent.click(screen.getByText("Остаться"));
  expect(screen.getByText("6 ГБ")).toBeTruthy();
  fireEvent.click(screen.getByLabelText("Закрыть настройки"));
  fireEvent.click(screen.getByText("Закрыть без сохранения"));
  expect(close).toHaveBeenCalledOnce();
  expect(api.save).not.toHaveBeenCalled();
});

it("only starts repair after the user saves or explicitly discards changes", async () => {
  api.load.mockResolvedValue(settings);
  api.save.mockRejectedValueOnce(new Error("private")).mockResolvedValueOnce(undefined);
  const repair = vi.fn();
  render(<SettingsPanel open onClose={vi.fn()} onRepair={repair}/>);
  fireEvent.click(await screen.findByText("Рекомендуется 6 ГБ · применить"));
  fireEvent.click(screen.getByText("Полная проверка и восстановление"));
  expect(repair).not.toHaveBeenCalled();
  fireEvent.click(screen.getByText("Сохранить и проверить"));
  await screen.findByText("Не удалось сохранить настройки.");
  expect(repair).not.toHaveBeenCalled();
  fireEvent.click(screen.getByText("Полная проверка и восстановление"));
  fireEvent.click(screen.getByText("Сохранить и проверить"));
  await waitFor(() => expect(repair).toHaveBeenCalledOnce());
  expect(api.save).toHaveBeenLastCalledWith(expect.objectContaining({ memoryGb: 6 }));
});

it("allows retry after a memory query failure and prevents saving an out-of-range value", async () => {
  api.load.mockResolvedValue({ ...settings, memoryGb: 16 });
  api.memory.mockRejectedValueOnce(new Error("private"));
  render(<SettingsPanel open onClose={vi.fn()}/>);
  fireEvent.click(await screen.findByText("Повторить загрузку"));
  await screen.findByText(/выберите до 12 ГБ/);
  fireEvent.click(screen.getByText("Скрывать лаунчер"));
  const save = screen.getByText("Сохранить настройки") as HTMLButtonElement;
  expect(save.disabled).toBe(true);
  fireEvent.click(screen.getByText("Рекомендуется 6 ГБ · применить"));
  expect(save.disabled).toBe(false);
  expect(screen.queryByRole("alert")).toBeNull();
});

it("does not lose an in-flight Discord preference when leaving the panel", async () => {
  api.load.mockResolvedValue(settings);
  const close = vi.fn();
  render(<SettingsPanel open onClose={close}/>);
  const presence = screen.getByRole("switch", {name: "Активность в Discord"});
  await waitFor(() => expect(presence.getAttribute("aria-checked")).toBe("true"));
  let finish!: () => void;
  vi.mocked(invoke).mockReturnValueOnce(new Promise<void>(resolve => { finish = resolve; }));
  fireEvent.click(presence);
  fireEvent.keyDown(document, { key: "Escape" });
  expect(close).not.toHaveBeenCalled();
  expect((screen.getByText("Моды") as HTMLButtonElement).disabled).toBe(true);
  finish();
  await waitFor(() => expect(presence.getAttribute("aria-checked")).toBe("false"));
  fireEvent.keyDown(document, { key: "Escape" });
  expect(close).toHaveBeenCalledOnce();
});
it("saves the full installed memory and warns about Windows", async () => {
  api.memory.mockResolvedValue({totalGb:32,maxGb:32,recommendedGb:6});
  api.load.mockResolvedValue({memoryGb:6,width:1280,height:720,hideAfterLaunch:false});
  api.save.mockResolvedValue(undefined);
  render(<SettingsPanel open onClose={()=>{}}/>);
  const slider = await screen.findByLabelText("Память для игры") as HTMLInputElement;
  await waitFor(()=>expect(slider.max).toBe("32"));
  fireEvent.change(slider,{target:{value:"32"}});
  expect(screen.getByText(/Windows может не хватить памяти/)).toBeTruthy();
  fireEvent.click(screen.getByText("Сохранить настройки"));
  await waitFor(()=>expect(api.save).toHaveBeenCalledWith(expect.objectContaining({memoryGb:32})));
});
