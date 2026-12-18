import {afterEach,it,expect,vi} from 'vitest';import {cleanup,render,screen,fireEvent,waitFor} from '@testing-library/react';
import AdminHub from './AdminHub';import {adminRequest,uploadPhoto,type Publication} from './adminApi';
vi.mock('./adminApi',()=>({adminRequest:vi.fn(),uploadPhoto:vi.fn()}));
afterEach(()=>{cleanup();vi.resetAllMocks();});
const post:Publication={id:'00000000-0000-4000-8000-000000000001',revision:1,title:'Новый релиз',body:'Проверка',kind:'NEWS',releaseVersion:null,telegram:false,launcher:true,changelog:false,audience:'ALL',recipients:[],hasPhoto:false,hidden:false,delivery:{status:'DRAFT',total:0,sent:0,failed:0,uncertain:0,pending:0}};
it('renders aggregated charts and insights instead of raw dumps; handles absent measurements',async()=>{
 vi.mocked(adminRequest).mockResolvedValue({days:7,generatedAt:'2026-10-18T00:00:00Z',dataThrough:null,server:{state:'UNKNOWN',playerCount:0,maxPlayers:15,droppedEvents:0,observedAt:null},activePlayers:0,sessions:0,playSeconds:0,medianSessionSeconds:0,newAccounts:0,openReports:0,unfinishedSessions:0,daily:[{date:'2026-10-18',players:0,sessions:0,playSeconds:0}],actions:[],funnel:[],feedback:[],players:[],insights:['Данных ещё нет.'],truncated:false});
 render(<AdminHub proof='PRIVATE_PROOF'/>);await screen.findByText('Данных ещё нет.');expect(screen.getByText('Игроки по дням')).toBeTruthy();expect(screen.getByText('Нет свежего snapshot')).toBeTruthy();expect(document.body.textContent).not.toContain('PRIVATE_PROOF');
});
it('requires saved preview and explicit confirmation before publishing; selected audience cannot enable public feed',async()=>{
 vi.mocked(adminRequest).mockImplementation(async(_proof,path,body)=>{if(path==='/posts'&&body)return post;if(path==='/posts')return [];if(path==='/recipients')return [];return {} as never;});
 render(<AdminHub proof='proof'/>);fireEvent.click(screen.getByText('Публикации'));await screen.findByText('Новая публикация');await waitFor(()=>expect(screen.queryByText('Синхронизация…')).toBeNull());fireEvent.click(screen.getByText('Новая публикация'));
 fireEvent.change(screen.getByLabelText('Заголовок'),{target:{value:'Новый релиз'}});fireEvent.change(screen.getByLabelText('Текст'),{target:{value:'Проверка'}});
 expect(screen.queryByText('Да, опубликовать')).toBeNull();fireEvent.click(screen.getByText('Предпросмотр'));await screen.findByText('Перейти к подтверждению');expect(vi.mocked(adminRequest).mock.calls.some(c=>c[1].endsWith('/publish'))).toBe(false);
 fireEvent.click(screen.getByText('Перейти к подтверждению'));await screen.findByText('Да, опубликовать');
 fireEvent.click(screen.getByText('Назад'));fireEvent.change(screen.getByLabelText('Аудитория Telegram'),{target:{value:'SELF'}});expect((screen.getByLabelText('Новости Launcher и Mini App')as HTMLInputElement).disabled).toBe(true);expect((screen.getByLabelText('Новости Launcher и Mini App')as HTMLInputElement).checked).toBe(false);
});
