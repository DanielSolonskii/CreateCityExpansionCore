import {cleanup,fireEvent,render,screen} from '@testing-library/react';
import {afterEach,expect,it,vi} from 'vitest';
import CityMap from './CityMap';
afterEach(()=>{cleanup();vi.unstubAllGlobals()});
it('opens the selected city and outlines only its external edges',async()=>{
  vi.stubGlobal('fetch',vi.fn().mockResolvedValue({ok:true,json:async()=>({id:'selected',x:-50,z:0,size:110,step:1,plots:[[-1,0],[0,0]],png:'AA=='})}));
  render(<CityMap proof="test" id="selected" name="Город"/>);
  const image=await screen.findByRole('img',{name:'Территория города Город'});
  expect(fetch).toHaveBeenCalledWith('/api/mini-app/city-map/selected',expect.objectContaining({headers:{Authorization:'tma test'}}));
  expect(image.querySelector('path')?.getAttribute('d')?.match(/M/g)).toHaveLength(6);
  fireEvent.click(screen.getByText('Приблизить'));expect(image.style.width).toBe('200%');
  fireEvent.click(screen.getByText('Весь город'));expect(image.style.width).toBe('100%');
});
it('shows an access error without drawing a map',async()=>{
  vi.stubGlobal('fetch',vi.fn().mockResolvedValue({ok:false,status:404}));
  render(<CityMap proof="test" id="other" name="Город"/>);
  expect(await screen.findByRole('alert')).toBeTruthy();expect(screen.queryByRole('img')).toBeNull();
});
