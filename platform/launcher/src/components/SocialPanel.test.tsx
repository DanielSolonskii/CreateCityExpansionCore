import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { SocialPanel, useSocial, type Tab } from "./SocialPanel";

const invoke = vi.hoisted(() => vi.fn());
vi.mock("@tauri-apps/api/core", () => ({ invoke }));
afterEach(() => { cleanup(); invoke.mockReset(); });

const view = {
  owner: "me", pending: false, result: null, reports: [{status:"CLOSED",time:15}],
  snapshot: { revision: 7,
    contacts: [{ id:"peer", name:"Alice", online:true, relation:"INCOMING" }],
    events: [{id:"event", kind:"city_invite", name:"Порт", time:10, read:false}]
  }
};

function Panel({owner="me",tab="friends"}:{owner?:string;tab?:Tab}) {
  const social = useSocial(owner);
  return <SocialPanel social={social} tab={tab} open={vi.fn()}/>;
}

it("accepts only the selected request at the displayed revision", async () => {
  invoke.mockResolvedValueOnce(view).mockResolvedValueOnce(null).mockResolvedValue({...view,pending:true});
  render(<Panel/>);
  fireEvent.click(await screen.findByText("Принять"));
  await screen.findByText("Обновляем список…");
  expect(invoke).toHaveBeenCalledWith("social_action",{owner:"me",kind:"ACCEPT",target:"peer",revision:7});
});

it("marks the selected game notice and displays report status", async () => {
  invoke.mockResolvedValue(view);
  render(<Panel tab="inbox"/>);
  await screen.findByText("Приглашение в город");
  expect(screen.getByText("Обращение закрыто")).toBeTruthy();
  fireEvent.click(screen.getByText("Прочитано"));
  await waitFor(()=>expect(invoke).toHaveBeenCalledWith("social_action",{owner:"me",kind:"READ",target:"event",revision:7}));
});

it("hides previous contacts when switching accounts even on a late reply", async () => {
  invoke.mockResolvedValue(view);
  const page=render(<Panel/>);
  await screen.findByText("Alice");
  page.rerender(<Panel owner="another"/>);
  await waitFor(()=>expect(invoke).toHaveBeenCalledTimes(2));
  expect(screen.queryByText("Alice")).toBeNull();
});

it("distinguishes a first request from a failed response, including malformed events", async () => {
  let finish!: (result: unknown) => void;
  invoke.mockReturnValueOnce(new Promise(resolve => { finish = resolve; }));
  render(<Panel/>);
  expect(screen.getByText("Загружаем друзей и уведомления…")).toBeTruthy();
  finish({ ...view, snapshot: { ...view.snapshot, events: [null] } });
  await screen.findByText(/Не удалось получить список друзей/);
  expect(screen.queryByText("Alice")).toBeNull();
});

it("does not apply errors or unlock a new account's action after switching users", async () => {
  let rejectOld!: (reason: unknown) => void;
  let finishNew!: () => void;
  const next = { ...view, owner: "another" };
  invoke.mockResolvedValueOnce(view)
    .mockReturnValueOnce(new Promise((_, reject) => { rejectOld = reject; }))
    .mockResolvedValueOnce(next)
    .mockReturnValueOnce(new Promise<void>(resolve => { finishNew = resolve; }))
    .mockResolvedValue(next);
  const page = render(<Panel/>);
  fireEvent.click(await screen.findByText("Принять"));
  page.rerender(<Panel owner="another"/>);
  const accept = await screen.findByText("Принять");
  fireEvent.click(accept);
  await act(async () => rejectOld("STALE"));
  expect(screen.queryByText(/Список изменился/)).toBeNull();
  expect((accept as HTMLButtonElement).disabled).toBe(true);
  expect(invoke).toHaveBeenCalledTimes(4);
  await act(async () => finishNew());
  expect((accept as HTMLButtonElement).disabled).toBe(false);
});
