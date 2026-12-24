import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { QuickSearch } from "./QuickSearch";
import { FriendStrip } from "./FriendStrip";
import type { Social } from "./SocialPanel";

afterEach(cleanup);
const social: Social = {
  owner: "account", busy: false, act: vi.fn(), status: "", unread: 2, reports: [],
  snapshot: { revision: 1, events: [], contacts: [
    { id: "1", name: "Porter", relation: "FRIEND", online: true },
    { id: "2", name: "Luna", relation: "FRIEND", online: false },
    { id: "3", name: "Mira", relation: "INCOMING", online: true },
  ] },
};
const post = {id:"release", title:"Железные дороги", body:"Поезд на Озёрную",
  publishedAt:"2026-12-10", releaseVersion:"1.2.3", hasPhoto:false};

it("offers only online friends on the home page and separates requests from notices", () => {
  const open = vi.fn();
  const {rerender} = render(<FriendStrip onPlayers={open} social={social}/>);
  expect(screen.queryByText("Luna")).toBeNull();
  expect(screen.queryByText("Mira")).toBeNull();
  fireEvent.click(screen.getByText("Porter"));
  fireEvent.click(screen.getByRole("button", {name: "Заявки 1"}));
  fireEvent.click(screen.getByRole("button", {name: "Уведомления 2"}));
  expect(open.mock.calls).toEqual([["chats","1"], ["friends"], ["inbox"]]);
  rerender(<FriendStrip onPlayers={open} social={{...social, snapshot:null, unread:0}}/>);
  expect(screen.queryByRole("region")).toBeNull();
});

it("searches offline friends by nickname without exposing pending requests", () => {
  const open = vi.fn();
  render(<QuickSearch pages={[]} social={social} posts={[]} onPost={vi.fn()} onPlayers={open}
    onSettings={vi.fn()} onClose={vi.fn()}/>);
  const input = screen.getByRole("combobox");
  expect(document.activeElement).toBe(input);
  fireEvent.change(input, { target:{ value:"mira" } });
  fireEvent.keyDown(input, { key:"Enter" });
  expect(screen.queryByRole("option")).toBeNull();
  expect(open).not.toHaveBeenCalled();
  fireEvent.change(input, { target:{ value:" LUNa " } });
  fireEvent.keyDown(input, { key:"Enter" });
  expect(open).toHaveBeenCalledWith("chats", "2");
});

it("finds news by title, text and version, and opens the selected result", () => {
  const open = vi.fn();
  const recent = {...post,id:"recent",title:"Вокзал",publishedAt:"2026-12-18"};
  render(<QuickSearch pages={[]} posts={[post,recent]} onPost={open} onPlayers={vi.fn()}
    onSettings={vi.fn()} onClose={vi.fn()}/>);
  const input = screen.getByRole("combobox");
  fireEvent.change(input, {target:{value:"ВОКЗАЛ"}});
  expect(screen.getAllByRole("option")).toHaveLength(1);
  for (const value of ["озерную", "1.2.3"]) {
    fireEvent.change(input, {target:{value}});
    expect(screen.getAllByRole("option")).toHaveLength(2);
    expect(screen.getByRole("option",{selected:true}).textContent).toContain("Вокзал");
  }
  fireEvent.keyDown(input, {key:"ArrowDown"});
  fireEvent.keyDown(input, {key:"Enter"});
  expect(open).toHaveBeenCalledWith(post);
});
