export interface News {id:string;title:string;body:string;releaseVersion:string|null;publishedAt:string;hasPhoto:boolean}
export interface Dashboard {
  profile: null | {username:string;status:string;createdAt:string;playtimeSeconds:number;devices:{label:string;state:string;createdAt:string;expiresAt:string}[]};
  server:{state:'ONLINE'|'OFFLINE'|'UNKNOWN';uptimeSeconds:number;playerCount:number;maxPlayers:number;minecraftVersion:string;ccecVersion:string;observedAt:string|null;players:string[]};
  news:News[];
}
export interface TelegramApp {initData:string;ready():void;expand():void;openTelegramLink?(url:string):void;BackButton?:{show():void;hide():void;onClick(fn:()=>void):void;offClick(fn:()=>void):void}}
declare global {interface Window {Telegram?:{WebApp:TelegramApp}}}
export const hours=(seconds:number)=>`${Math.floor(seconds/3600)} ч ${Math.floor(seconds%3600/60)} мин`;
export async function dashboard(initData:string,signal:AbortSignal):Promise<Dashboard>{
  const response=await fetch('/api/mini-app/dashboard',{headers:{Authorization:`tma ${initData}`},credentials:'omit',cache:'no-store',redirect:'error',signal});
  if(response.status===401)throw new Error('Доступ истёк. Закройте приложение и откройте его снова из бота.');
  if(!response.ok)throw new Error(response.status===429?'Слишком много запросов. Подождите минуту.':'Сервис временно недоступен. Попробуйте ещё раз.');
  const data=await response.json() as Dashboard;
  if(!data || !['ONLINE','OFFLINE','UNKNOWN'].includes(data.server?.state) || !Array.isArray(data.server.players) || !Array.isArray(data.news) || data.news.length>50)throw new Error('Не удалось прочитать данные сервера.');
  return data;
}
