import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { CommunityChat } from "./CommunityChat";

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
