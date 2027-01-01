import {act,cleanup,fireEvent,render,screen,waitFor} from '@testing-library/react';
import {afterEach,beforeEach,expect,it,vi} from 'vitest';
import PersonalHub from './PersonalHub';
const data={username:'engineer',online:true,lastSeen:null,about:'Механик',profileObservedAt:null,cityState:'CURRENT',cityObservedAt:null,cities:[{name:'Мастерская',role:'OWNER',level:2,plots:3,blocks:7500,members:['engineer']}],reports:[{id:'12345678',text:'Проблема поезда',status:'IN_PROGRESS',createdAt:'2026-10-17',updatedAt:'2026-10-17'}],devices:[{deviceId:'device-1',label:'Мой ПК',state:'TRUSTED',createdAt:'2026-10-17',expiresAt:'2027-01-01'}],preferences:{news:true,maintenance:true,reports:true}};
const response=(body:unknown,status=200)=>({ok:status===200,status,json:async()=>structuredClone(body)}) as Response;
const click=(name:string)=>fireEvent.click(screen.getByRole('button',{name}));
const checkbox=(name:string)=>screen.getByRole('checkbox',{name}) as HTMLInputElement;
beforeEach(()=>vi.stubGlobal('fetch',vi.fn(async()=>response(data))));
afterEach(()=>{cleanup();vi.unstubAllGlobals();});
it('shows actual city, profile and own report without exposing auth proof',async()=>{
 render(<PersonalHub proof="PRIVATE"/>);await screen.findByText('Механик');fireEvent.click(screen.getByRole('button',{name:'Мои города'}));expect(screen.getByText('Мастерская')).toBeTruthy();expect(screen.getByText('Основатель')).toBeTruthy();
 fireEvent.click(screen.getByRole('button',{name:'Репорты'}));expect(screen.getByText('Проблема поезда')).toBeTruthy();expect(screen.getByText('В работе')).toBeTruthy();expect(document.body.textContent).not.toContain('PRIVATE');
});
it('device revoke is an explicit two-step authenticated action',async()=>{
 render(<PersonalHub proof="proof"/>);await screen.findByText('Механик');fireEvent.click(screen.getByRole('button',{name:'Устройства'}));fireEvent.click(screen.getByRole('button',{name:'Отозвать устройство'}));expect(fetch).toHaveBeenCalledTimes(1);fireEvent.click(screen.getByRole('button',{name:'Да, отозвать'}));
 await waitFor(()=>expect(fetch).toHaveBeenCalledWith('/api/mini-app/devices/device-1/revoke',expect.objectContaining({method:'POST',headers:{Authorization:'tma proof'}})));
 expect(await screen.findByText(/Изменение могло сохраниться/)).toBeTruthy();
 expect(screen.getByText('Мой ПК')).toBeTruthy();
});
it('saves notification preferences and labels stale city state',async()=>{
 vi.mocked(fetch).mockImplementation(async (_,init)=>response(init?.method==='POST'
   ? {...data.preferences,news:false} : {...data,cityState:'STALE'}));
 render(<PersonalHub proof="proof"/>);await screen.findByText('Механик');fireEvent.click(screen.getByRole('button',{name:'Мои города'}));expect(screen.getByText(/могут быть устаревшими/)).toBeTruthy();fireEvent.click(screen.getByRole('button',{name:'Уведомления'}));fireEvent.click(screen.getByLabelText('Новости и обновления'));
 await waitFor(()=>expect(fetch).toHaveBeenCalledWith('/api/mini-app/preferences',expect.objectContaining({method:'POST',body:JSON.stringify({news:false,maintenance:true,reports:true})})));
 expect(await screen.findByText('Настройки уведомлений сохранены.')).toBeTruthy();
 expect(checkbox('Новости и обновления').checked).toBe(false);
});
it('handles expired authorization safely',async()=>{vi.mocked(fetch).mockResolvedValue({ok:false,status:401} as Response);render(<PersonalHub proof="proof"/>);await screen.findByRole('alert');expect(screen.getByText(/Доступ истёк/)).toBeTruthy();});

it('handles Telegram back only while a confirmation or nested profile tab is open',async()=>{
  const back=()=>{
    const event=new Event('personal-back',{cancelable:true});
    act(()=>{window.dispatchEvent(event);});
    return event.defaultPrevented;
  };
  const view=render(<PersonalHub proof="proof"/>);
  await screen.findByText('Механик');
  click('Устройства');click('Отозвать устройство');
  expect(back()).toBe(true);
  expect(screen.queryByText('Отозвать доступ?')).toBeNull();
  expect(screen.getByRole('button',{name:'Устройства',pressed:true})).toBeTruthy();
  expect(back()).toBe(true);
  expect(screen.getByRole('button',{name:'Профиль',pressed:true})).toBeTruthy();
  expect(back()).toBe(false);
  expect(fetch).toHaveBeenCalledTimes(1);
  view.unmount();
  render(<PersonalHub proof="proof" section="settings"/>);
  await screen.findByText('Мой ПК');
  click('Уведомления');
  expect(back()).toBe(false);
});

it('includes bot changes and ignores a late poll when two channels are saved',async()=>{
  let latest={...data.preferences};
  let stale!:(value:Response)=>void;
  let poll=false;
  const sent:unknown[]=[];
  vi.mocked(fetch).mockImplementation(async (_,init)=>{
    if (init?.method==='POST') {
      latest=JSON.parse(String(init.body));
      sent.push(latest);
      return response(latest);
    }
    if (poll) {
      poll=false;
      return new Promise<Response>(resolve=>{stale=resolve;});
    }
    return response({...data,preferences:latest});
  });
  const page=render(<PersonalHub proof="proof" section="settings"/>);
  await screen.findByText('Мой ПК');click('Уведомления');
  poll=true;
  page.rerender(<PersonalHub proof="proof" section="settings" revisionHint={1}/>);
  latest={...latest,reports:false};
  fireEvent.click(checkbox('Новости и обновления'));
  expect(checkbox('Технические работы').disabled).toBe(true);
  await waitFor(()=>expect(checkbox('Новости и обновления').checked).toBe(false));
  await act(async()=>stale(response(data)));
  expect(checkbox('Статус игровых репортов').checked).toBe(false);
  fireEvent.click(checkbox('Технические работы'));
  await waitFor(()=>expect(checkbox('Технические работы').checked).toBe(false));
  expect(sent).toEqual([
    {news:false,maintenance:true,reports:false},
    {news:false,maintenance:false,reports:false}
  ]);
});

it('checks an uncertain save without repeating it and hides malformed preferences',async()=>{
  render(<PersonalHub proof="proof" section="settings"/>);
  await screen.findByText('Мой ПК');click('Уведомления');
  vi.mocked(fetch).mockResolvedValueOnce(response(data)).mockResolvedValueOnce(response({news:false}));
  fireEvent.click(checkbox('Новости и обновления'));
  await screen.findByText(/Изменение могло сохраниться/);
  expect(checkbox('Новости и обновления').disabled).toBe(true);
  vi.mocked(fetch).mockResolvedValueOnce(response({...data,preferences:{news:'false'}}));
  click('Обновить кабинет');
  await screen.findByText('Не удалось прочитать настройки уведомлений.');
  expect(screen.queryByRole('checkbox')).toBeNull();
  expect(vi.mocked(fetch).mock.calls.filter(([,init])=>init?.method==='POST')).toHaveLength(1);
});

it('removes a revoked device only on an explicit positive response',async()=>{
  render(<PersonalHub proof="proof" section="settings"/>);
  await screen.findByText('Мой ПК');
  vi.mocked(fetch).mockResolvedValueOnce(response({revoked:true}));
  click('Отозвать устройство');click('Да, отозвать');
  await screen.findByText('Активных устройств нет.');
  expect(screen.queryByText('Мой ПК')).toBeNull();
});

it('hides private data when access expires and stops showing the loading text',async()=>{
  const page=render(<PersonalHub proof="proof"/>);
  await screen.findByText('Механик');
  expect(screen.getByText(/Последняя сессия/)).toBeTruthy();
  vi.mocked(fetch).mockResolvedValueOnce(response(null,401));
  page.rerender(<PersonalHub proof="proof" revisionHint={1}/>);
  await screen.findByRole('alert');
  expect(screen.queryByText('Механик')).toBeNull();
  expect(screen.queryByText(/Загружаем/)).toBeNull();
});
