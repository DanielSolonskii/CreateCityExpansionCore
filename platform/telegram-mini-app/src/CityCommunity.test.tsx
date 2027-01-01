import {cleanup,fireEvent,render,screen} from '@testing-library/react';
import {afterEach,expect,it,vi} from 'vitest';
import {CityCommunity} from './CityCommunity';
import {Gazette} from './MayorPanels';
import type {Personal} from './personalApi';

afterEach(()=>{cleanup();vi.unstubAllGlobals();});

const profile:Personal={
  username:'Player',online:true,lastSeen:null,about:'',profileObservedAt:null,
  cityState:'CURRENT',cityObservedAt:null,
  cities:[{id:'one',name:'Город',role:'RESIDENT',level:2,plots:10,blocks:25000,members:['Player']}],
  reports:[],devices:[],preferences:{news:true,maintenance:true,reports:true},
};
const bulletin=(text:string)=>({ok:true,status:200,json:async()=>[{author:'Мэр',at:10,text}]});

it.each(['resident','mayor'])('removes announcements when %s loses access and reloads on retry',async role=>{
  const fetcher=vi.fn().mockResolvedValueOnce(bulletin('Первые новости'))
    .mockResolvedValueOnce({ok:false,status:403,json:async()=>({})})
    .mockResolvedValueOnce(bulletin('Новые объявления'));
  vi.stubGlobal('fetch',fetcher);
  const panel=(revision:number)=>role==='mayor'
    ?<Gazette city="one" proof="test" revision={revision} ask={vi.fn()} locked={false}/>
    :<CityCommunity proof="test" data={{...profile,cityObservedAt:new Date(revision).toISOString()}} roles={{}}/>;
  const {rerender}=render(panel(0));
  if(role==='resident')fireEvent.click(screen.getByText('Объявления'));
  await screen.findByText('Первые новости');
  rerender(panel(1));
  expect((await screen.findByRole('alert')).textContent).toContain('Нет доступа');
  expect(screen.queryByText('Первые новости')).toBeNull();
  fireEvent.click(screen.getByText('Повторить'));
  await screen.findByText('Новые объявления');
  expect(screen.queryByRole('alert')).toBeNull();
  expect(fetcher).toHaveBeenCalledTimes(3);
});
