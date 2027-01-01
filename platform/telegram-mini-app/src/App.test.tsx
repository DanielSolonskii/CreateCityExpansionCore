import {act,cleanup,fireEvent,render,screen,waitFor} from '@testing-library/react';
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
  expect(screen.getByText(/в лаунчере для Windows. На Mac используйте сайт/)).toBeTruthy();
  expect(screen.getByText(/вернитесь в окно/)).toBeTruthy();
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

it('keeps the news filter on back and removes a withdrawn story on refresh',async()=>{
  const news=[...demo.news,{...demo.news[0],id:'event',title:'Ярмарка',body:'Встреча в городе',releaseVersion:null}];
  vi.mocked(fetch).mockResolvedValue({ok:true,status:200,json:async()=>({...demo,news})} as Response);
  render(<App/>);
  fireEvent.click(await screen.findByText('Все новости'));
  fireEvent.click(screen.getByText('Обновления'));
  expect(screen.queryByText('Ярмарка')).toBeNull();
  fireEvent.change(screen.getByRole('searchbox'),{target:{value:'городе'}});
  expect(screen.getByRole('status').textContent).toContain('Ничего не найдено');
  fireEvent.click(screen.getByText('Все'));
  fireEvent.click(screen.getByText('Ярмарка'));
  fireEvent.click(screen.getByText('К новостям'));
  expect((screen.getByRole('searchbox') as HTMLInputElement).value).toBe('городе');
  fireEvent.click(screen.getByText('Ярмарка'));
  news.pop();
  fireEvent.click(screen.getByRole('button',{name:'Обновить данные'}));
  await screen.findByText('Публикация больше недоступна.');
  expect(screen.queryByRole('article')).toBeNull();
});

it('keeps player search clearable when fewer players remain and hides stale counts',async()=>{
  const players=['Оля','Дима','Ян','Саша','Коля','Лиза','Катя','Света'];
  vi.mocked(fetch).mockResolvedValue({ok:true,status:200,json:async()=>({...demo,server:{
    ...demo.server,players:[...players],playerCount:players.length
  }})} as Response);
  render(<App/>);await screen.findByText('Инженер');
  fireEvent.click(screen.getByRole('button',{name:'Сервер'}));
  fireEvent.change(screen.getByRole('searchbox'),{target:{value:'СВЕ'}});
  expect(screen.getByText('Света')).toBeTruthy();
  expect(screen.queryByText('Оля')).toBeNull();
  players.pop();
  const refresh=screen.getByRole('button',{name:'Обновить данные'});
  fireEvent.click(refresh);
  await screen.findByText('Игрок не найден.');
  fireEvent.click(screen.getByRole('button',{name:'Очистить поиск'}));
  expect(screen.getByText('Оля')).toBeTruthy();
  vi.mocked(fetch).mockResolvedValueOnce({ok:false,status:503} as Response);
  fireEvent.click(refresh);
  await screen.findByRole('alert');
  expect(screen.getByText('Нет свежих данных')).toBeTruthy();
  expect(screen.queryByText('7 / 15')).toBeNull();
  expect(screen.queryByText('Оля')).toBeNull();
});

it('clears private data after access is revoked and stops background refresh',async()=>{
  render(<App/>);await screen.findByText('Инженер');
  vi.mocked(fetch).mockResolvedValue({ok:false,status:403} as Response);
  fireEvent.click(screen.getByRole('button',{name:'Обновить данные'}));
  await screen.findByRole('alert');
  expect(screen.queryByText('Инженер')).toBeNull();
  expect(screen.queryByText('Мои города')).toBeNull();
  const count=vi.mocked(fetch).mock.calls.length;
  fireEvent(document,new Event('visibilitychange'));
  expect(fetch).toHaveBeenCalledTimes(count);
});

it('waits a full minute before retrying a rate-limited dashboard',async()=>{
  vi.useFakeTimers();
  try{
    vi.mocked(fetch).mockResolvedValueOnce({ok:false,status:429} as Response);
    await act(async()=>{render(<App/>);});
    expect(screen.getByRole('alert').textContent).toContain('Подождите минуту');
    fireEvent.click(screen.getByText('Повторить'));
    fireEvent(document,new Event('visibilitychange'));
    await act(async()=>{await vi.advanceTimersByTimeAsync(59999);});
    expect(fetch).toHaveBeenCalledTimes(1);
    await act(async()=>{await vi.advanceTimersByTimeAsync(1);});
    expect(screen.getByText('Инженер')).toBeTruthy();
    expect(screen.queryByRole('alert')).toBeNull();
  }finally{vi.useRealTimers();}
});

it('rejects malformed posts instead of rendering a broken page',async()=>{
  vi.mocked(fetch).mockResolvedValue({ok:true,status:200,json:async()=>({...demo,news:[{...demo.news[0],hasPhoto:'false'}]})} as Response);
  render(<App/>);
  await screen.findByText('Не удалось прочитать данные сервера.');
  expect(screen.queryByText('Загружаем данные…')).toBeNull();
});

it('only requests media for the opened story, keeps the text and allows retry after a failure',async()=>{
  vi.mocked(fetch).mockImplementation(async path=>String(path).includes('/media/')
    ?{ok:false,status:404,headers:new Headers()} as Response
    :{ok:true,status:200,json:async()=>({...demo,news:[{...demo.news[0],hasPhoto:true}]})} as Response);
  const requests=()=>vi.mocked(fetch).mock.calls.filter(([url])=>String(url).includes('/media/'));
  render(<App/>);await screen.findByText('Инженер');
  expect(requests()).toHaveLength(0);
  fireEvent.click(screen.getByRole('button',{name:/Читать публикацию/}));
  fireEvent.click(await screen.findByText('Загрузить ещё раз'));
  await waitFor(()=>expect(requests()).toHaveLength(2));
  await screen.findByText('Фото не загрузилось.');
  expect(screen.getByRole('article').textContent).toContain(demo.news[0].body);
});
