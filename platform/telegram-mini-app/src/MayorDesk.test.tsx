import {act,cleanup,fireEvent,render,screen,within} from '@testing-library/react';
import {afterEach,beforeEach,expect,it,vi} from 'vitest';
import App from './App';
import {demo} from './demo';
import MayorDesk from './MayorDesk';
import PersonalHub from './PersonalHub';
import {mayorApi,mayorLink,outcome,type MayorView} from './mayorApi';

const city='97eb347a-efcd-4ac8-8ff3-39047cfb7928';
const item='c8fe047b-18f8-4423-a22c-d03664e724a0';
const path='/api/mini-app/mayor/'+city;
const profile={id:city,name:'Медногорск',role:'OWNER',level:5,plots:10,blocks:25000};
const project={id:item,title:'Северный вокзал',status:'OPEN',revision:7,canAssign:true,applicants:[{id:'p',name:'Nika'}]};
const preferences={residents:false,projects:false,diplomacy:false,treasury:false,logistics:false,offlineOnly:true};
const view:MayorView={city:profile,current:true,observedAt:null,desk:{
  members:[{id:'p',name:'Nika',role:'ENGINEER',online:false}],
  projects:[project],votes:[],alliances:[],invites:[],
  treasury:{balance:4300,income:1200,expense:300,transactions:[{title:'Покупка',amount:-90,at:1}]},
  logistics:{routes:[{name:'Линия завода',status:'В пути',problem:false}]},
},preferences};
const account={username:'Me',cityState:'CURRENT',cities:[{...profile,members:['Me']}],reports:[],devices:[],preferences:{}};
const response=(body:unknown,status=200)=>({ok:status<300,status,json:async()=>structuredClone(body)}) as Response;
const click=(name:string|RegExp)=>fireEvent.click(screen.getByRole('button',{name}));
const desk=(section:'overview'|'preferences'|'residents'|'projects'|'history'='overview')=>
  <MayorDesk proof="PRIVATE" link={{city,section,item:section==='projects'?item:undefined}} onClose={()=>{}} revision={0}/>;
beforeEach(()=>{
  vi.stubGlobal('fetch',vi.fn().mockResolvedValue(response(view)));
});
afterEach(()=>{
  cleanup();vi.useRealTimers();vi.unstubAllGlobals();delete window.Telegram;
  history.replaceState(null,'','/');
});

it('limits links to known sections and UUIDs',()=>{
  expect(mayorLink('?mayor=../../x')).toBeNull();
  expect(mayorLink('?mayor=mine&section=admin&item=xxx')).toEqual({city:'mine',section:'overview'});
  expect(mayorLink('?mayor='+city+'&section=projects&item='+item)).toEqual({city,section:'projects',item});
});

it('follows a bot link and handles Telegram back from a decision through the city to home',async()=>{
  let back=()=>{};
  window.Telegram={WebApp:{initData:'PRIVATE',ready:vi.fn(),expand:vi.fn(),
    BackButton:{show:vi.fn(),hide:vi.fn(),onClick:fn=>{back=fn;},offClick:vi.fn()}}};
  vi.mocked(fetch).mockImplementation(async url=>response(
    String(url).endsWith('/dashboard')?demo:String(url).endsWith('/access')?{admin:false}:
    String(url).endsWith('/account')?account:view));
  history.replaceState(null,'','/?mayor=mine');
  render(<App/>);
  await screen.findByText('Северный вокзал');
  click('Nika'); click('Назначить Nika');
  expect(screen.getByRole('dialog')).toBeTruthy();
  act(()=>back()); expect(screen.queryByRole('dialog')).toBeNull();
  expect(screen.getByText('Северный вокзал')).toBeTruthy();
  act(()=>back()); await screen.findByText('Показать на карте');
  act(()=>back()); expect(screen.getByText('Инженер')).toBeTruthy();
  expect(vi.mocked(fetch).mock.calls.some(([,init])=>init?.method==='POST')).toBe(false);
  expect(document.body.textContent).not.toContain('PRIVATE');
});

it('asks for confirmation before assigning and transmits the selected player with project revision only once',async()=>{
  vi.mocked(fetch).mockImplementation(async (_url,init)=>response(init?.method==='POST'?{status:'OK'}:view));
  render(desk('projects'));
  await screen.findByText('Nika'); click('Nika'); click('Назначить Nika');
  expect(fetch).toHaveBeenCalledTimes(1);
  fireEvent.click(within(screen.getByRole('dialog')).getByRole('button',{name:'Назначить'}));
  await screen.findByText('Выполнено');
  const posts=vi.mocked(fetch).mock.calls.filter(([,init])=>init?.method==='POST');
  expect(posts).toHaveLength(1);
  expect(posts[0][0]).toBe(path+'/actions');
  expect(posts[0][1]).toMatchObject({credentials:'omit',cache:'no-store',redirect:'error',headers:{Authorization:'tma PRIVATE'}});
  expect(JSON.parse(String(posts[0][1]?.body))).toEqual({request:expect.any(String),kind:'ASSIGN',
    args:{project:item,revision:7,target:'p'}});
});

it('uses a stable request UUID for polling, never resubmits after a lost response',async()=>{
  vi.useFakeTimers();
  vi.mocked(fetch).mockRejectedValueOnce(new TypeError('network')).mockResolvedValueOnce(response({status:'PENDING'}))
    .mockResolvedValueOnce(response({status:'OK'}));
  const pending=mayorApi('test').decide(city,{kind:'INVITE',args:{name:'Nika'},title:'',detail:'',submit:''},new AbortController().signal);
  await vi.advanceTimersByTimeAsync(5000);
  expect((await pending).status).toBe('OK');
  const requests=vi.mocked(fetch).mock.calls;
  const {request}=JSON.parse(String(requests[0][1]?.body));
  expect(requests.map(([url,options])=>[url,options?.method])).toEqual([
    [path+'/actions','POST'],[path+'/actions/'+request,'GET'],[path+'/actions/'+request,'GET'],
  ]);
});

it('waits for the initial game snapshot before focusing a linked project',async()=>{
  vi.useFakeTimers();
  vi.mocked(fetch).mockResolvedValueOnce(response({...view,desk:null,current:false}))
    .mockResolvedValueOnce(response({...view,desk:{projects:[]},current:false}));
  render(desk('projects'));
  await act(()=>vi.advanceTimersByTimeAsync(0));
  expect(screen.getByText(/Ожидаем сведения/)).toBeTruthy();
  await act(()=>vi.advanceTimersByTimeAsync(4500));
  expect(screen.queryByText(/больше недоступна/)).toBeNull();
  await act(()=>vi.advanceTimersByTimeAsync(4500));
  expect(screen.getByRole('button',{name:'Nika'})).toBeTruthy();
  expect(fetch).toHaveBeenCalledTimes(3);
});

it('locks changes when stale, and clears previously loaded information on role loss',async()=>{
  vi.useFakeTimers();
  vi.mocked(fetch).mockResolvedValueOnce(response({...view,current:false})).mockResolvedValueOnce(response({},403));
  render(desk('preferences'));
  await act(()=>vi.advanceTimersByTimeAsync(0));
  expect((screen.getByLabelText('Жители и заявки') as HTMLInputElement).disabled).toBe(true);
  await act(()=>vi.advanceTimersByTimeAsync(4500));
  expect(screen.getByText(/Нет доступа/)).toBeTruthy();
  expect(screen.queryByText(profile.name)).toBeNull();
  expect(screen.queryByLabelText('Жители и заявки')).toBeNull();
});

it('changes roles with previousRole, shows uncertain outcomes, and keeps the owner immutable',async()=>{
  vi.mocked(fetch).mockImplementation(async (_url,init)=>response(init?.method==='POST'?{status:'unconfirmed'}:view));
  render(desk('residents')); await screen.findByText('Nika'); click(/Nika/);
  fireEvent.change(screen.getByLabelText('Роль в городе'),{target:{value:'RESIDENT'}});
  click('Изменить роль');
  fireEvent.click(within(screen.getByRole('dialog')).getByRole('button',{name:'Изменить роль'}));
  await screen.findByText(/Нет подтверждения/);
  const post=vi.mocked(fetch).mock.calls.find(([,init])=>init?.method==='POST');
  expect(JSON.parse(String(post?.[1]?.body)).args).toEqual({previousRole:'ENGINEER',target:'p',role:'RESIDENT'});
  expect(screen.queryByRole('option',{name:'Мэр'})).toBeNull();
});

it('sends full preferences and renders actual treasury, routes, and announcements',async()=>{
  vi.mocked(fetch).mockImplementation(async (url,init)=>response(String(url).endsWith('/announcements')?
    [{text:'Встреча в ратуше',author:'Nika',at:10}]:init?.method==='POST'?{...preferences,projects:true}:view));
  render(desk('preferences'));
  fireEvent.click(await screen.findByLabelText('Проекты'));
  await screen.findByText('Настройки уведомлений сохранены.');
  expect(fetch).toHaveBeenCalledWith(path+'/preferences',expect.objectContaining({body:JSON.stringify({...preferences,projects:true})}));
  click('Закрыть');click('Разделы');click(/Казна/);
  expect(screen.getByText('Покупка')).toBeTruthy();
  expect(screen.getByText('-90 CR')).toBeTruthy();
  click('Разделы');click(/Логистика/);expect(screen.getByText('Линия завода')).toBeTruthy();
  click('Разделы');click(/Объявления/);await screen.findByText('Встреча в ратуше');
});

it('keeps the existing city and map available when announcements are missing on the old backend',async()=>{
  vi.mocked(fetch).mockResolvedValueOnce(response({...account,cities:[{...account.cities[0],role:'RESIDENT'}]}))
    .mockResolvedValueOnce(response({},404));
  render(<PersonalHub proof="private" section="city" openMayor={vi.fn()}/>);
  await screen.findByText('Показать на карте'); click('Объявления');
  expect(await screen.findByRole('alert')).toBeTruthy();
  expect(screen.getByText('Показать на карте')).toBeTruthy();
  expect(screen.queryByText('Кабинет мэра')).toBeNull();
});

it('allows a player without a city to submit one application and explains uppercase failures',async()=>{
  vi.mocked(fetch).mockResolvedValueOnce(response({...account,cities:[]}))
    .mockResolvedValueOnce(response([{id:city,name:profile.name,applied:false}]))
    .mockResolvedValueOnce(response({status:'OK'})).mockResolvedValueOnce(response({code:'ALREADY_MEMBER'},409));
  render(<PersonalHub proof="private" section="city"/>);
  fireEvent.change(await screen.findByLabelText('Город'),{target:{value:city}});
  fireEvent.change(screen.getByLabelText('Сообщение мэру'),{target:{value:'Помогу со стройкой'}});
  click('Подать заявку');
  await screen.findByText(/Заявка отправлена в город/);
  expect(fetch).toHaveBeenCalledWith(path+'/apply',expect.objectContaining({method:'POST',body:JSON.stringify({text:'Помогу со стройкой'})}));
  expect(screen.queryByText('Подать заявку')).toBeNull();
  await expect(mayorApi('p').apply(city,'test',new AbortController().signal)).rejects.toThrow('уже состоит');
  expect(outcome('unconfirmed')).toContain('Проверьте журнал');
});

it.each([
  ['TREASURER',true,false],['ENGINEER',false,true],['ADMIN',true,true],
] as const)('shows only read-only sections for %s even with overbroad data',async(role,treasury,projects)=>{
  vi.mocked(fetch).mockResolvedValueOnce(response({...account,cities:[{...account.cities[0],role}]}))
    .mockResolvedValueOnce(response({current:true,desk:{...view.desk,officeRole:role}}));
  render(<PersonalHub proof="private" section="city"/>);
  fireEvent.click(await screen.findByText('Рабочий кабинет'));
  await screen.findByText('Только просмотр');
  expect(fetch).toHaveBeenCalledWith(path+'/office',expect.objectContaining({method:'GET'}));
  expect(Boolean(screen.queryByText('Покупка'))).toBe(treasury);
  expect(Boolean(screen.queryByText('Северный вокзал'))).toBe(projects);
  if(projects)click(/Северный вокзал/);
  expect(screen.queryByText('Выберите исполнителя')).toBeNull();
  expect(screen.queryByText('Кабинет мэра')).toBeNull();
});
