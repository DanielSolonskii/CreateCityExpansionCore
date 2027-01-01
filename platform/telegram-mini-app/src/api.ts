export interface News {id:string;title:string;body:string;releaseVersion:string|null;publishedAt:string;hasPhoto:boolean}
export interface Dashboard {
  profile: null | {username:string;status:string;createdAt:string;playtimeSeconds:number;devices:{label:string;state:string;createdAt:string;expiresAt:string}[]};
  server:{state:'ONLINE'|'OFFLINE'|'UNKNOWN';uptimeSeconds:number;playerCount:number;maxPlayers:number;minecraftVersion:string;ccecVersion:string;observedAt:string|null;players:string[]};
  news:News[];
}
export interface TelegramApp {initData:string;ready():void;expand():void;openTelegramLink?(url:string):void;BackButton?:{show():void;hide():void;onClick(fn:()=>void):void;offClick(fn:()=>void):void}}
declare global {interface Window {Telegram?:{WebApp:TelegramApp}}}
export const hours=(seconds:number)=>`${Math.floor(seconds/3600)} ч ${Math.floor(seconds%3600/60)} мин`;
export class SessionExpired extends Error {}
export class RateLimited extends Error {}
export async function dashboard(initData:string,signal:AbortSignal):Promise<Dashboard>{
  const response=await fetch('/api/mini-app/dashboard',{headers:{Authorization:`tma ${initData}`},credentials:'omit',cache:'no-store',redirect:'error',signal});
  if(response.status===401 || response.status===403)throw new SessionExpired('Доступ истёк. Закройте приложение и откройте его снова из бота.');
  if(response.status===429)throw new RateLimited('Слишком много запросов. Подождите минуту.');
  if(!response.ok)throw new Error('Сервис временно недоступен. Попробуйте ещё раз.');
  const data=await response.json() as Dashboard;
  if (!data || !['ONLINE','OFFLINE','UNKNOWN'].includes(data.server?.state)
    || !Array.isArray(data.server.players) || !data.server.players.every(name=>typeof name==='string')
    || (data.profile!=null && (typeof data.profile.username!=='string' || typeof data.profile.status!=='string'))
    || !Array.isArray(data.news) || data.news.length>50 || !data.news.every(n=>n && typeof n.id==='string' && n.id.trim()
      && typeof n.hasPhoto==='boolean'
      && typeof n.title==='string' && typeof n.body==='string' && typeof n.publishedAt==='string'
      && (n.releaseVersion==null || typeof n.releaseVersion==='string'))) {
    throw new Error('Не удалось прочитать данные сервера.');
  }
  return data;
}
