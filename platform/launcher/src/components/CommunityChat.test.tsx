import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { ChatDrafts, CommunityChat } from "./CommunityChat";

const invoke = vi.hoisted(()=>vi.fn());
vi.mock("@tauri-apps/api/core",()=>({invoke}));
afterEach(()=>{cleanup();invoke.mockReset();});

const social = {
  owner:"account",reports:[],busy:false,status:"",unread:0,act:vi.fn(),
  snapshot:{revision:1,events:[],contacts:["A","B"].map(name=>({name,id:name,online:false,relation:"FRIEND" as const}))}
};
const reply = { actor:"me",result:"ok",rooms:[{id:"peer",type:"direct",name:"Mira",preview:"",time:5,unread:0}],
  selected:"peer",older:false,messages:[{id:"42",author:"peer",name:"Mira",time:5,text:"Привет",reactions:[]}] };
function draw(){render(<CommunityChat self="me" peer="peer" social={social}/>);}

it("sends the emoji, clears only confirmed drafts and reacts by immutable ID",async()=>{
  invoke.mockResolvedValue(reply);
  draw();
  const field = await screen.findByPlaceholderText("Сообщение…");
  fireEvent.change(field,{target:{value:"Поехали"}});
  fireEvent.click(screen.getByLabelText("Эмодзи"));
  fireEvent.click(screen.getByText("🚂"));
  fireEvent.click(screen.getByLabelText("Отправить"));
  await waitFor(()=>expect((field as HTMLInputElement).value).toBe(""));
  expect(invoke).toHaveBeenLastCalledWith("chat_request",{command:expect.objectContaining({
    owner:"account",op:"SEND",target:"peer",text:"Поехали🚂"
  })});
  fireEvent.click(screen.getByLabelText("Реакция"));
  fireEvent.click(screen.getByText("🔥"));
  await waitFor(()=>expect(invoke).toHaveBeenLastCalledWith("chat_request",{command:expect.objectContaining({
    op:"REACT",message:"42",text:"🔥"
  })}));
});

it("never displays messages for a different identity",async()=>{
  invoke.mockResolvedValue({...reply,actor:"someone"});
  draw();
  await screen.findByRole("alert");
  expect(screen.queryByText("Привет")).toBeNull();
});

it("keeps an unsent draft across pages in memory only for its original account", async () => {
  invoke.mockResolvedValue(reply);
  const page = (owner: string, open: boolean) => <ChatDrafts key={owner}>
    {open && <CommunityChat self="me" peer="peer" social={{...social,owner}}/>}
  </ChatDrafts>;
  const { rerender } = render(page("one", true));
  fireEvent.change(await screen.findByPlaceholderText("Сообщение…"), {target:{value:"Пойдём строить мост?"}});
  rerender(page("one", false));
  rerender(page("one", true));
  await screen.findByDisplayValue("Пойдём строить мост?");
  rerender(page("two", true));
  expect((await screen.findByPlaceholderText("Сообщение…") as HTMLInputElement).value).toBe("");
  rerender(page("one", true));
  expect((await screen.findByPlaceholderText("Сообщение…") as HTMLInputElement).value).toBe("");
});

it.each([false, true])("handles late send confirmation after reopening the chat, edited = %s", async edited => {
  let confirm!: (value: typeof reply) => void;
  invoke.mockResolvedValueOnce(reply)
    .mockReturnValueOnce(new Promise(resolve => { confirm = resolve; })).mockResolvedValue(reply);
  const page = (key: string) => <ChatDrafts><CommunityChat key={key} self="me" peer="peer" social={social}/></ChatDrafts>;
  const { rerender } = render(page("first"));
  fireEvent.change(await screen.findByPlaceholderText("Сообщение…"), {target:{value:"Поехали"}});
  fireEvent.click(screen.getByLabelText("Отправить"));
  await waitFor(() => expect(invoke).toHaveBeenCalledTimes(2));
  rerender(page("second"));
  const field = await screen.findByDisplayValue("Поехали") as HTMLInputElement;
  if (edited) fireEvent.change(field, {target:{value:"Уже на месте"}});
  await act(async () => confirm(reply));
  expect(field.value).toBe(edited ? "Уже на месте" : "");
});

it("allows selecting two offline friends to create a group",async()=>{
  invoke.mockResolvedValue(reply);
  draw();
  await screen.findByText("Привет");
  fireEvent.click(screen.getByText("Новая группа"));
  fireEvent.change(screen.getByPlaceholderText("Название группы"),{target:{value:"Мост"}});
  fireEvent.click(screen.getByText("A"));
  expect((screen.getByText("Создать группу") as HTMLButtonElement).disabled).toBe(true);
  fireEvent.click(screen.getByText("B"));
  fireEvent.click(screen.getByText("Создать группу"));
  await waitFor(()=>expect(invoke).toHaveBeenLastCalledWith("chat_request",{command:expect.objectContaining({
    op:"CREATE",members:["A","B"],text:"Мост",type:"group"
  })}));
});
