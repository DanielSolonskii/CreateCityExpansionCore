import {cleanup,fireEvent,render,screen,waitFor} from '@testing-library/react';
import {afterEach,expect,it,vi} from 'vitest';
import FullscreenAtlas from './FullscreenAtlas';
afterEach(()=>{cleanup();vi.unstubAllGlobals()});
it('centres on the requested city, loads neighbours and scoped moving objects and supports return',async()=>{
 const fetcher=vi.fn(async (path:string)=>({ok:true,json:async()=>path.endsWith('/live')?
 {markers:[{kind:'train',label:'Экспресс',x:10,z:20}],rails:[],time:Date.now()}:path.includes('/view?')?
 {tiles:[],cities:[{id:'other',name:'Сосед',color:5,x:40,z:30,plots:[[0,0]]}]}:
 {id:'one',size:200,x:-150,z:0,step:1,png:'AA==',plots:[[-1,0]]}}));
 vi.stubGlobal('fetch',fetcher);const close=vi.fn();
 render(<FullscreenAtlas id="one" name="Первый" proof="test" onClose={close}/>);
 await screen.findByText('Сосед');await screen.findByText('Экспресс');
 expect(fetcher.mock.calls.some(([p])=>p.includes('view?x=-50&z=100'))).toBe(true);
 const svg=screen.getByRole('img'),initial=svg.getAttribute('viewBox');
 fireEvent.click(screen.getByRole('button',{name:'Приблизить'}));expect(svg.getAttribute('viewBox')).not.toBe(initial);
 fireEvent.click(screen.getByText('Мой город'));expect(svg.getAttribute('viewBox')).toBe(initial);
 fireEvent.click(screen.getByText('Закрыть'));expect(close).toHaveBeenCalledOnce();
});
it('denied city never requests world tiles or movement',async()=>{
 const fetcher=vi.fn().mockResolvedValue({ok:false,status:404});vi.stubGlobal('fetch',fetcher);
 render(<FullscreenAtlas id="foreign" name="Город" proof="test" onClose={()=>{}}/>);
 await waitFor(()=>expect(screen.getByRole('alert').textContent).toContain('Нет доступа'));
 expect(fetcher).toHaveBeenCalledTimes(1);
});

const anchor={id:'one',size:200,x:-150,z:0,step:1,png:'AA==',plots:[[-1,0]]};
const reply=(body:unknown,status=200)=>({ok:status===200,status,json:async()=>body});

it.each(['view','live'])('clears the map after access to %s is lost and waits for a new anchor',async layer=>{
  const url='/api/mini-app/city-map/one';
  let denied=false;
  const fetcher=vi.fn(async (path:string)=>{
    if(path===url)return reply(anchor);
    if(denied && path.startsWith(url+'/'+layer))return reply({},403);
    return path.endsWith('/live')
      ?reply({markers:[{kind:'train',label:'Экспресс',x:10,z:20}],rails:[]})
      :reply({tiles:[],cities:[{id:'other',name:'Сосед',color:5,x:40,z:30,plots:[[0,0]]}]});
  });
  vi.stubGlobal('fetch',fetcher);
  render(<FullscreenAtlas id="one" name="Первый" proof="test" onClose={()=>{}}/>);
  await screen.findByText('Сосед');
  fireEvent.pointerDown(screen.getByText('Экспресс').parentElement!,{bubbles:false});
  denied=true;
  if(layer==='live')fireEvent(document,new Event('visibilitychange'));
  else fireEvent.click(screen.getByRole('button',{name:'Приблизить'}));
  expect((await screen.findByRole('alert')).textContent).toContain('Нет доступа');
  fetcher.mockClear();
  fetcher.mockImplementationOnce(()=>new Promise(()=>{}));
  fireEvent.click(screen.getByText('Повторить'));
  expect(screen.getByText('Загружаем карту…')).toBeTruthy();
  expect(screen.getByRole('img').querySelector('image')).toBeNull();
  expect(screen.queryByText('Сосед')).toBeNull();
  expect(screen.queryByText('Экспресс')).toBeNull();
  expect(fetcher.mock.calls).toEqual([[url,expect.any(Object)]]);
});

it('offers a retry instead of waiting forever for a mismatched city',async()=>{
  const fetcher=vi.fn().mockResolvedValue(reply({...anchor,id:'another'}));
  vi.stubGlobal('fetch',fetcher);
  render(<FullscreenAtlas id="one" name="Первый" proof="test" onClose={()=>{}}/>);
  expect((await screen.findByRole('alert')).textContent).toContain('Повторить');
  expect(fetcher).toHaveBeenCalledTimes(1);
  expect(screen.getByRole('img').querySelector('image')).toBeNull();
});
