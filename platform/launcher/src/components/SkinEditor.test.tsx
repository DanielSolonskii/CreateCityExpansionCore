import { afterEach, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { SkinEditor, decodeSkin } from "./SkinEditor";

const invoke=vi.hoisted(()=>vi.fn());
vi.mock("@tauri-apps/api/core",()=>({invoke}));
afterEach(()=>{cleanup();invoke.mockReset();vi.restoreAllMocks();});

it("rejects oversized or malformed files before decoding",async()=>{
  await expect(decodeSkin({size:131073} as File)).rejects.toThrow("128 КБ");
  await expect(decodeSkin({size:40,arrayBuffer:async()=>new ArrayBuffer(40)} as File)).rejects.toThrow("64 × 64");
});

it("requires confirmation for an owner-bound reset",async()=>{
  const refresh=vi.fn();
  render(<SkinEditor owner="me" character="player" custom={{slim:true}} onRefresh={refresh}/>);
  const dialog=document.querySelector("dialog")!;
  dialog.showModal=()=>dialog.setAttribute("open","");
  fireEvent.click(screen.getByText("Скин"));
  fireEvent.click(screen.getByText("Вернуть игровой скин"));
  expect(invoke).not.toHaveBeenCalled();
  fireEvent.click(screen.getByText("Удалить скин"));
  await screen.findByText("Готово");
  expect(invoke).toHaveBeenCalledWith("skin_change",{owner:"me",character:"player",pixels:null,reset:true,slim:false});
  expect(refresh).toHaveBeenCalledOnce();
});

it("discards a previous draft if its replacement cannot be read and hides native diagnostics", async () => {
  const png = new DataView(new ArrayBuffer(33));
  png.setUint32(0, 0x89504e47);
  png.setUint32(4, 0x0d0a1a0a);
  png.setUint32(12, 0x49484452);
  png.setUint32(16, 64);
  png.setUint32(20, 64);
  vi.stubGlobal("createImageBitmap", vi.fn().mockResolvedValue({ width: 64, height: 64, close: vi.fn() }));
  vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockReturnValue({
    drawImage: vi.fn(), clearRect: vi.fn(), putImageData: vi.fn(),
    getImageData: () => ({ data: new Uint8ClampedArray(64 * 64 * 4).fill(255) }),
  } as unknown as CanvasRenderingContext2D);
  vi.spyOn(HTMLCanvasElement.prototype, "toDataURL").mockReturnValue("data:image/png;base64,test");
  try {
    render(<SkinEditor owner="me" character="player" onRefresh={vi.fn()} />);
    const dialog = document.querySelector("dialog")!;
    dialog.showModal = () => dialog.setAttribute("open", "");
    fireEvent.click(screen.getByText("Скин"));
    const file = screen.getByLabelText("Файл скина");
    fireEvent.change(file, { target: { files: [{ size: 33, arrayBuffer: async () => png.buffer }] } });
    await screen.findByText("Выбрать другой");
    expect((screen.getByText("Сохранить скин") as HTMLButtonElement).disabled).toBe(false);
    fireEvent.change(file, { target: { files: [{ size: 33, arrayBuffer: async () => { throw new Error("private diagnostic"); } }] } });
    expect((await screen.findByRole("alert")).textContent).toContain("Не удалось прочитать файл");
    expect(document.body.textContent).not.toContain("private diagnostic");
    const save = screen.getByText("Сохранить скин") as HTMLButtonElement;
    expect(save.disabled).toBe(true);
    fireEvent.click(save);
    expect(invoke).not.toHaveBeenCalled();
  } finally { vi.unstubAllGlobals(); }
});
