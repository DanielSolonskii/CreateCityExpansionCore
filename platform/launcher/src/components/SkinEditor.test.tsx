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
