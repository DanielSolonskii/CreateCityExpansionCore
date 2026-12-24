import {cleanup,fireEvent,render,screen,waitFor} from '@testing-library/react';
import {afterEach,beforeEach,expect,it,vi} from 'vitest';
import App from './App';import {demo} from './demo';import {dashboard,hours} from './api';
beforeEach(()=>{window.Telegram={WebApp:{initData:'PRIVATE_PROOF',ready:vi.fn(),expand:vi.fn()}};vi.stubGlobal('fetch',vi.fn().mockImplementation(async path=>({ok:true,status:200,json:async()=>String(path).endsWith('/player-profile')?{onlineState:'UNKNOWN',minecraftLinked:true,playtimeSeconds:7200}:structuredClone(demo)})));});
afterEach(()=>{cleanup();delete window.Telegram;vi.unstubAllGlobals();});
it('requires Telegram launch and never invents an authenticated browser session',()=>{delete window.Telegram;render(<App/>);expect(screen.getByText(/Откройте приложение кнопкой/)).toBeTruthy();expect(fetch).not.toHaveBeenCalled();});
it('loads real API data, navigates profile/server/news and never renders credentials',async()=>{
  render(<App/>);await screen.findByText('Инженер');
  expect(fetch).toHaveBeenCalledWith('/api/mini-app/dashboard',expect.objectContaining({headers:{Authorization:'tma PRIVATE_PROOF'},credentials:'omit',redirect:'error'}));
  fireEvent.click(screen.getByRole('button',{name:'Профиль'}));expect(await screen.findByText(/Время в игре · 2 ч 0 мин/)).toBeTruthy();
  fireEvent.click(screen.getByRole('button',{name:'Сервер'}));expect(screen.getByText('Архитектор')).toBeTruthy();
  fireEvent.click(screen.getAllByRole('button',{name:'Новости'})[0]);fireEvent.click(screen.getByRole('button',{name:/Читать публикацию/}));expect(screen.getByRole('article')).toBeTruthy();
  expect(document.body.textContent).not.toContain('PRIVATE_PROOF');expect(localStorage.length).toBe(0);
});
it('unlinked profile explains existing registration and stale snapshot is not zero-online',async()=>{
  vi.mocked(fetch).mockResolvedValue({ok:true,status:200,json:async()=>({...demo,profile:null,server:{...demo.server,state:'UNKNOWN',playerCount:0,players:[]}})} as Response);
  render(<App/>);await screen.findByText('Личный кабинет');fireEvent.click(screen.getByRole('button',{name:'Профиль'}));
  expect(screen.getByRole('link',{name:'recreated.ru'}).getAttribute('href')).toBe('https://recreated.ru/');
  expect(screen.getByText(/в лаунчере для Windows. На Mac используй сайт/)).toBeTruthy();
  expect(screen.getByText(/вернись в окно/)).toBeTruthy();
  expect(screen.queryByText(/альфа-ключ/i)).toBeNull();
  fireEvent.click(screen.getByRole('button',{name:'Сервер'}));expect(screen.getByText('Нет свежих данных')).toBeTruthy();expect(screen.queryByText('0 / 15')).toBeNull();
});
it('shows backend failure and retries; expired proof prompts reopening Telegram',async()=>{
  vi.mocked(fetch).mockResolvedValueOnce({ok:false,status:503} as Response);
  render(<App/>);await screen.findByRole('alert');fireEvent.click(screen.getByRole('button',{name:'Повторить'}));await screen.findByText('Инженер');
  vi.mocked(fetch).mockResolvedValue({ok:false,status:401} as Response);fireEvent.click(screen.getByRole('button',{name:'Обновить данные'}));await screen.findByText(/Доступ истёк/);
});
it('news text is plain text, not executable markup',async()=>{
  vi.mocked(fetch).mockResolvedValue({ok:true,status:200,json:async()=>({...demo,news:[{...demo.news[0],body:'<img src=x onerror=alert(1)>'}]})} as Response);
  render(<App/>);await screen.findByText('Инженер');fireEvent.click(screen.getAllByRole('button',{name:'Новости'})[0]);fireEvent.click(screen.getByRole('button',{name:/Читать публикацию/}));expect(document.querySelector('img')).toBeNull();expect(screen.getByText('<img src=x onerror=alert(1)>')).toBeTruthy();
});
it('HTTP transport reports rate limits without trusting client-supplied user IDs',async()=>{
  vi.mocked(fetch).mockResolvedValue({ok:false,status:429} as Response);await expect(dashboard('proof',new AbortController().signal)).rejects.toThrow('Подождите минуту');
  expect(hours(3660)).toBe('1 ч 1 мин');
});
