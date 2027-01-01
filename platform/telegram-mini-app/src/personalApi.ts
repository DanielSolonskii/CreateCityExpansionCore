export interface Personal {
 username:string;online:boolean;lastSeen:string|null;about:string;profileObservedAt:string|null;
 cityState:'CURRENT'|'STALE'|'UNKNOWN';cityObservedAt:string|null;
 cities:{id:string;name:string;role:string;level:number;plots:number;blocks:number;members:string[]}[];
 reports:{id:string;text:string;status:string;createdAt:string;updatedAt:string}[];
 devices:{deviceId:string;label:string;state:string;createdAt:string;expiresAt:string}[];
 preferences:{news:boolean;maintenance:boolean;reports:boolean};
}
class PersonalRequestError extends Error {}
export class PersonalAccessError extends PersonalRequestError {}

export function validPreferences(value:unknown):value is Personal['preferences'] {
  if (!value || typeof value!=='object') return false;
  const prefs=value as Partial<Personal['preferences']>;
  return typeof prefs.news==='boolean' && typeof prefs.maintenance==='boolean' && typeof prefs.reports==='boolean';
}

async function request(proof:string,path:string,method:string,body?:unknown,signal?:AbortSignal){
  const controller=new AbortController();
  const abort=()=>controller.abort();
  if (signal?.aborted) abort();
  signal?.addEventListener('abort',abort,{once:true});
  const timer=setTimeout(abort,10000);
  try {
    const response=await fetch('/api/mini-app'+path,{
      method,headers:{Authorization:`tma ${proof}`,...(body!==undefined?{'Content-Type':'application/json'}:{})},
      body:body===undefined?undefined:JSON.stringify(body),signal:controller.signal,
      credentials:'omit',cache:'no-store',redirect:'error'
    });
    if (response.status===401) throw new PersonalAccessError('Доступ истёк. Закройте приложение и откройте его снова из бота.');
    if (response.status===403) throw new PersonalAccessError('Аккаунт недоступен. Проверьте привязку к Telegram в разделе «Профиль».');
    if (response.status===429) throw new PersonalRequestError('Слишком много запросов. Подождите минуту.');
    if (!response.ok) throw new PersonalRequestError('Не удалось получить ответ сервера. Обновите данные.');
    return await response.json();
  } catch (error) {
    if (error instanceof PersonalRequestError) throw error;
    throw new PersonalRequestError('Не удалось получить ответ сервера. Обновите данные.');
  } finally {
    clearTimeout(timer);
    signal?.removeEventListener('abort',abort);
  }
}
export async function account(proof:string,signal:AbortSignal):Promise<Personal>{
  const value:Personal=await request(proof,'/account','GET',undefined,signal);
  if (!value || typeof value.username!=='string' || (value.about!=null && typeof value.about!=='string')
      || !Array.isArray(value.cities) || !value.cities.every(c=>c && typeof c.name==='string' && typeof c.role==='string'
        && typeof c.blocks==='number' && typeof c.level==='number' && typeof c.plots==='number'
        && Array.isArray(c.members) && c.members.every(name=>typeof name==='string'))
      || !Array.isArray(value.reports) || !value.reports.every(r=>r && typeof r.id==='string' && typeof r.text==='string')
      || !Array.isArray(value.devices) || !value.devices.every(d=>d && typeof d.deviceId==='string' && typeof d.label==='string'
        && (d.state==='TRUSTED' || d.state==='PENDING'))
      || !value.preferences) {
    throw new Error('Не удалось прочитать данные личного кабинета.');
  }
  return value;
}
export const mutate=(proof:string,path:string,body?:unknown,signal?:AbortSignal)=>request(proof,path,'POST',body,signal);
