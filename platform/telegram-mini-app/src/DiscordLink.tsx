import {useEffect, useState} from 'react';
import {mutate} from './personalApi';

type Link = {enabled:boolean; discordId:string|null; code:string|null};

export function DiscordLink({proof}:{proof:string}) {
  const [link,setLink] = useState<Link|null>(null);
  const [busy,setBusy] = useState(false);
  const [error,setError] = useState('');
  const [confirm,setConfirm] = useState(false);
  async function run(action:'status'|'code'|'unlink') {
    setBusy(true);
    setError('');
    try {
      setLink(await mutate(proof,'/discord/'+action));
      setConfirm(false);
    } catch (e) {
      setError((e as Error).message);
    } finally { setBusy(false); }
  }
  useEffect(() => {
    if (!link?.code) return;
    let active = true;
    const timer = setInterval(async () => {
      try {
        const value:Link = await mutate(proof,'/discord/status');
        if (active && value.discordId) setLink(value);
      } catch { /* Manual refresh remains available. */ }
    }, 5000);
    const expiry = setTimeout(() => { if (active) void run('status'); },300000);
    return () => {active=false; clearInterval(timer); clearTimeout(expiry);};
  },[link,proof]);
  return <div className="panel">
    <h3>Discord · чаты города</h3>
    {!link && <><p className="muted">Получите роль и доступ к закрытым каналам своего города.</p>
      <button className="personal-action" disabled={busy} onClick={()=>void run('status')}>Проверить привязку</button></>}
    {link && !link.enabled && <p>Подключение Discord пока недоступно.</p>}
    {link?.discordId ? <>
      <p>Привязан Discord ID <strong>{link.discordId}</strong></p>
      {confirm ? <div className="action-row"><span>После синхронизации доступ к чатам закроется.</span>
        <button disabled={busy} onClick={()=>void run('unlink')}>Да, отвязать</button>
        <button onClick={()=>setConfirm(false)}>Отмена</button></div>
        : <button className="personal-action danger" onClick={()=>setConfirm(true)}>Отвязать Discord</button>}
    </> : link?.enabled && <>
      {link.code && <div role="status"><p>На сервере Discord re:created выберите команду <b>/link</b> и вставьте код в поле <b>code</b>.</p>
        <h2><code>{link.code}</code></h2><p>Код действует 5 минут. Не отправляйте его в чат или другим людям.</p></div>}
      <button className="personal-action" disabled={busy} onClick={()=>void run('code')}>{link.code?'Получить новый код':'Получить код привязки'}</button>
    </>}
    {error && <div role="alert">{error} <button disabled={busy} onClick={()=>void run('status')}>Обновить</button></div>}
  </div>;
}
