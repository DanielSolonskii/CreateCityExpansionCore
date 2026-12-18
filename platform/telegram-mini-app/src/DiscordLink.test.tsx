import {cleanup,fireEvent,render,screen} from '@testing-library/react';
import {afterEach,expect,it,vi} from 'vitest';
import {DiscordLink} from './DiscordLink';

afterEach(()=>{cleanup();vi.unstubAllGlobals();});
it('requests a private one-time code and confirms unlink separately',async()=>{
  const results=[
    {enabled:true}, {enabled:true,code:'ABCDE-FGHIJ'},
    {enabled:true,discordId:'123456789012345678'}, {enabled:true}
  ];
  const fetcher=vi.fn(async()=>({ok:true,json:async()=>results.shift()}));
  vi.stubGlobal('fetch',fetcher);
  const view=render(<DiscordLink proof="signed"/>);
  fireEvent.click(screen.getByText('Проверить привязку'));
  fireEvent.click(await screen.findByText('Получить код привязки'));
  expect(await screen.findByText('ABCDE-FGHIJ')).toBeTruthy();
  expect(fetcher).toHaveBeenLastCalledWith('/api/mini-app/discord/code',expect.objectContaining({
    method:'POST',headers:{Authorization:'tma signed'}
  }));
  view.unmount();
  render(<DiscordLink proof="signed"/>);
  fireEvent.click(screen.getByText('Проверить привязку'));
  fireEvent.click(await screen.findByText('Отвязать Discord'));
  expect(fetcher).toHaveBeenCalledTimes(3);
  fireEvent.click(screen.getByText('Да, отвязать'));
  expect(await screen.findByText('Получить код привязки')).toBeTruthy();
  expect(fetcher).toHaveBeenLastCalledWith('/api/mini-app/discord/unlink',expect.anything());
});
