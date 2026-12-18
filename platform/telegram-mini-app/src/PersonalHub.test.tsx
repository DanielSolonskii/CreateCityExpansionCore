import {cleanup,fireEvent,render,screen,waitFor} from '@testing-library/react';
import {afterEach,beforeEach,expect,it,vi} from 'vitest';
import PersonalHub from './PersonalHub';
const data={username:'engineer',online:true,lastSeen:null,about:'Механик',profileObservedAt:null,cityState:'CURRENT',cityObservedAt:null,cities:[{name:'Мастерская',role:'OWNER',level:2,plots:3,blocks:7500,members:['engineer']}],reports:[{id:'12345678',text:'Проблема поезда',status:'IN_PROGRESS',createdAt:'2026-10-17',updatedAt:'2026-10-17'}],devices:[{deviceId:'device-1',label:'Мой ПК',state:'TRUSTED',createdAt:'2026-10-17',expiresAt:'2027-01-01'}],preferences:{news:true,maintenance:true,reports:true}};
beforeEach(()=>vi.stubGlobal('fetch',vi.fn().mockResolvedValue({ok:true,status:200,json:async()=>structuredClone(data)})));
afterEach(()=>{cleanup();vi.unstubAllGlobals();});
it('shows actual city, profile and own report without exposing auth proof',async()=>{
 render(<PersonalHub proof="PRIVATE"/>);await screen.findByText('Механик');fireEvent.click(screen.getByRole('button',{name:'Мои города'}));expect(screen.getByText('Мастерская')).toBeTruthy();expect(screen.getByText('Основатель')).toBeTruthy();
 fireEvent.click(screen.getByRole('button',{name:'Игровые репорты'}));expect(screen.getByText('Проблема поезда')).toBeTruthy();expect(screen.getByText('В работе')).toBeTruthy();expect(document.body.textContent).not.toContain('PRIVATE');
});
it('device revoke is an explicit two-step authenticated action',async()=>{
 render(<PersonalHub proof="proof"/>);await screen.findByText('Механик');fireEvent.click(screen.getByRole('button',{name:'Устройства'}));fireEvent.click(screen.getByRole('button',{name:'Отозвать устройство'}));expect(fetch).toHaveBeenCalledTimes(1);fireEvent.click(screen.getByRole('button',{name:'Да, отозвать'}));
 await waitFor(()=>expect(fetch).toHaveBeenCalledWith('/api/mini-app/devices/device-1/revoke',expect.objectContaining({method:'POST',headers:{Authorization:'tma proof'}})));
});
it('saves notification preferences and labels stale city state',async()=>{
 vi.mocked(fetch).mockResolvedValue({ok:true,status:200,json:async()=>({...data,cityState:'STALE'})} as Response);
 render(<PersonalHub proof="proof"/>);await screen.findByText('Механик');fireEvent.click(screen.getByRole('button',{name:'Мои города'}));expect(screen.getByText(/могут быть устаревшими/)).toBeTruthy();fireEvent.click(screen.getByRole('button',{name:'Уведомления'}));fireEvent.click(screen.getByLabelText('Новости и обновления'));
 await waitFor(()=>expect(fetch).toHaveBeenCalledWith('/api/mini-app/preferences',expect.objectContaining({method:'POST',body:JSON.stringify({news:false,maintenance:true,reports:true})})));
});
it('handles expired authorization safely',async()=>{vi.mocked(fetch).mockResolvedValue({ok:false,status:401} as Response);render(<PersonalHub proof="proof"/>);await screen.findByRole('alert');expect(screen.getByText(/Доступ истёк/)).toBeTruthy();});
