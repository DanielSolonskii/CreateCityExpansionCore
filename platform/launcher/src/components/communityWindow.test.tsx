import { StrictMode } from "react";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { idleUpdate, stopped } from "../services/gameGateway";
import { LaunchBar } from "./LaunchBar";
import { GameUpdatePanel } from "./GameUpdatePanel";
import { NewsRail } from "./NewsRail";
import { EditProfileModal } from "./EditProfileModal";
import { ProfileStudio } from "./ProfileStudio";
import { TelemetrySurvey } from "./TelemetrySurvey";

const { invoke } = vi.hoisted(() => ({ invoke: vi.fn() }));
vi.mock("@tauri-apps/api/core", async original => ({ ...await original<typeof import("@tauri-apps/api/core")>(), invoke }));
beforeEach(() => localStorage.clear());
afterEach(() => { cleanup(); vi.resetAllMocks(); Reflect.deleteProperty(window, "__TAURI_INTERNALS__"); });

it("keeps EP1 selected and locks the test server without starting the game", () => {
  const run = vi.fn();
  render(<LaunchBar authenticated game={stopped} update={idleUpdate} required={false} lastAction="launch"
    onDetails={vi.fn()} onAction={run}>{null}</LaunchBar>);
  const button = screen.getByRole("button", {name:/Сервер.*EP1/});
  fireEvent.click(button);
  const locked = screen.getByRole("button", {name:/test, закрыт/}) as HTMLButtonElement;
  expect(locked.disabled).toBe(true);
  fireEvent.click(locked);
  fireEvent.click(screen.getByRole("button", {pressed:true}));
  expect(button.getAttribute("aria-expanded")).toBe("false");
  expect(run).not.toHaveBeenCalled();
});

it("retries a failed repair as a check and a failed launch as a launch", () => {
  const run = vi.fn();
  const props = { authenticated: true, game: { ...stopped, state: "FAILED" as const, message: "Нет связи" },
    update: idleUpdate, required: false, onDetails: vi.fn(), onAction: run, children: null };
  const view = render(<LaunchBar {...props} lastAction="check"/>);
  fireEvent.click(screen.getByRole("button", { name: "Повторить проверку" }));
  expect(run).toHaveBeenLastCalledWith("check");
  view.rerender(<LaunchBar {...props} lastAction="launch"/>);
  fireEvent.click(screen.getByRole("button", { name: "Повторить запуск" }));
  expect(run).toHaveBeenLastCalledWith("launch");
});

it("keeps file progress beside the mandatory launcher update without a duplicate game button", () => {
  render(<LaunchBar authenticated required lastAction="check" onAction={vi.fn()} onDetails={vi.fn()}
    game={{ ...stopped, state: "STARTING" }}
    update={{ ...idleUpdate, phase: "CHECKING", checkedFiles: 12, totalFiles: 25 }}>
    <button>Обновить лаунчер</button>
  </LaunchBar>);
  expect(screen.getByRole("status").textContent).toContain("48%");
  expect(screen.getByRole("progressbar")).toBeTruthy();
  expect(screen.getAllByRole("button").map(button => button.textContent)).toEqual(["Подробности", "Обновить лаунчер"]);
});

it("keeps idle details honest and restores focus after a StrictMode mount", async () => {
  const opener = document.createElement("button");
  document.body.append(opener); opener.focus();
  const view = render(<StrictMode><GameUpdatePanel game={stopped} progress={idleUpdate} onRetry={vi.fn()} onClose={vi.fn()}/></StrictMode>);
  expect(screen.queryByRole("progressbar")).toBeNull();
  expect(screen.queryByText("Получаем список файлов…")).toBeNull();
  view.unmount();
  await waitFor(() => expect(document.activeElement).toBe(opener));
  opener.remove();
});

it("opens the selected home story and keeps the full-feed action separate", () => {
  const post = { id:"two", title:"Новый вокзал", body:"Новости города", releaseVersion:null, hasPhoto:false, publishedAt:"2026-10-12T00:00:00Z" };
  const story = vi.fn(), feed = vi.fn();
  render(<NewsRail items={[post]} loading={false} error="" onOpenNews={feed} onOpenPost={story}/>);
  fireEvent.click(screen.getByRole("button",{ name:/Новый вокзал/ }));
  expect(story).toHaveBeenCalledWith(post); expect(feed).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole("button",{ name:/Все новости/ }));
  expect(feed).toHaveBeenCalledOnce();
});

it("shows the game biography while keeping the launcher cover preference local", () => {
  const close = vi.fn();
  localStorage.setItem("recreated.profile-look.v1:account", JSON.stringify({colour:"#719b87",bio:"Старый текст",minimal:true}));
  render(<><ProfileStudio profile={{minecraftUuid:"12345678-1234-1234-1234-123456789abc",username:"Engineer",
    registeredAt:"2026-10-17T00:00:00Z",city:"",role:"",cityState:"UNKNOWN",cityObservedAt:null,playTicks:null,
    statsObservedAt:null,skinUrl:null,about:"Строю станции",profileObservedAt:"2026-11-27T00:00:00Z"}}/>
    <EditProfileModal account="account" open onClose={close}/></>);
  expect((screen.getByLabelText("Цвет обложки") as HTMLSelectElement).value).toBe("#719b87");
  fireEvent.change(screen.getByLabelText("Цвет обложки"), {target:{value:"#708eb5"}});
  fireEvent.click(screen.getByRole("button",{name:"Сохранить изменения"}));
  expect(close).toHaveBeenCalledOnce();
  expect(screen.getByText("Строю станции", { selector:"p" })).toBeTruthy();
  expect(screen.queryByText("Старый текст")).toBeNull();
  expect(JSON.parse(localStorage.getItem("recreated.profile-look.v1:account")!)).toMatchObject({colour:"#708eb5",minimal:true});
});

it("shows the three latest posts by date and offers a retry on network failure", () => {
  const latest = {id:"new",title:"Свежая новость",body:"",releaseVersion:null,hasPhoto:false,publishedAt:"2026-11-27T12:00:00Z"};
  const retry = vi.fn();
  const posts = [
    {...latest,id:"old",title:"Старое обновление",releaseVersion:"1.0.2",publishedAt:"2026-11-01T12:00:00Z"},
    {...latest,id:"third",title:"Третья новость",publishedAt:"2026-11-20T12:00:00Z"},
    latest,
    {...latest,id:"second",title:"Вторая новость",publishedAt:"2026-11-22T12:00:00Z"},
  ];
  const props = {loading:false,onOpenNews:vi.fn(),onOpenPost:vi.fn(),onRetry:retry};
  const {rerender} = render(<NewsRail {...props} items={posts} error=""/>);
  const titles = screen.getAllByRole("listitem").map(row => row.querySelector("button")?.getAttribute("aria-label"));
  expect(titles).toEqual(["Свежая новость","Вторая новость","Третья новость"]);
  rerender(<NewsRail {...props} items={[]} error="Новости временно недоступны"/>);
  fireEvent.click(screen.getByRole("button",{name:"Повторить"}));
  expect(retry).toHaveBeenCalledOnce();
});

it("dismisses the survey even if the native feedback command fails", async () => {
  Object.defineProperty(window,"__TAURI_INTERNALS__",{value:{},configurable:true});
  invoke.mockImplementation(async command => {
    if (command === "telemetry_survey") return {available:true};
    throw Error("offline");
  });
  render(<TelemetrySurvey enabled/>);
  fireEvent.click(await screen.findByRole("button",{name:"Пропустить опрос"}));
  expect(screen.queryByRole("dialog")).toBeNull();
});

it("does not reopen a submitted survey on a stale response or after another overlay", async () => {
  Object.defineProperty(window,"__TAURI_INTERNALS__",{value:{},configurable:true});
  invoke.mockImplementation(async command => command === "telemetry_survey" ? { available: true } : undefined);
  const view = render(<TelemetrySurvey enabled/>);
  fireEvent.click(await screen.findByText("Всё хорошо"));
  fireEvent.click(screen.getByText("Отправить"));
  await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
  view.rerender(<TelemetrySurvey enabled={false}/>);
  view.rerender(<TelemetrySurvey enabled/>);
  expect(invoke.mock.calls.filter(([command]) => command === "telemetry_survey")).toHaveLength(1);
});
