export interface Personal {
 username:string;online:boolean;lastSeen:string|null;about:string;profileObservedAt:string|null;
 cityState:'CURRENT'|'STALE'|'UNKNOWN';cityObservedAt:string|null;
 cities:{id:string;name:string;role:string;level:number;plots:number;blocks:number;members:string[]}[];
 reports:{id:string;text:string;status:string;createdAt:string;updatedAt:string}[];
 devices:{deviceId:string;label:string;state:string;createdAt:string;expiresAt:string}[];
 preferences:{news:boolean;maintenance:boolean;reports:boolean};
}
async function request(proof:string,path:string,method:string,body?:unknown,signal?:AbortSignal){
 const response=await fetch('/api/mini-app'+path,{method,headers:{Authorization:`tma ${proof}`,...(body!==undefined?{'Content-Type':'application/json'}:{})},body:body===undefined?undefined:JSON.stringify(body),signal,credentials:'omit',cache:'no-store',redirect:'error'});
 if(!response.ok)throw new Error(response.status===401?'Доступ истёк. Закройте приложение и откройте его снова из бота.':response.status===403?'Аккаунт недоступен. Проверьте привязку к Telegram в разделе «Профиль».':response.status===429?'Слишком много запросов. Подождите минуту.':'Не удалось выполнить действие. Обновите данные и попробуйте ещё раз.');
 return response.json();
}
export async function account(proof:string,signal:AbortSignal):Promise<Personal>{
 const value=await request(proof,'/account','GET',undefined,signal);
 if(!value||!Array.isArray(value.cities)||!Array.isArray(value.reports)||!Array.isArray(value.devices)||!value.preferences)throw new Error('Не удалось прочитать личный кабинет.');
 return value;
}
export const mutate=(proof:string,path:string,body?:unknown)=>request(proof,path,'POST',body);
