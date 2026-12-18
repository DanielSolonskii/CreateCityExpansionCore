export const sections = ['overview','residents','projects','diplomacy','treasury','logistics','territory','announcements','history','preferences'] as const;
export type Section = typeof sections[number];
export type Destination = {city: string; section: Section; item?: string};
const uuid = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i;

export function mayorLink(query: string): Destination | null {
  const params = new URLSearchParams(query);
  const city = params.get('mayor');
  if (!city || (city !== 'mine' && !uuid.test(city))) return null;
  const section = sections.find(s => s === params.get('section')) ?? 'overview';
  const item = params.get('item');
  return {city:city.toLowerCase(), section, item:item && uuid.test(item) ? item.toLowerCase() : undefined};
}

type Person = {id:string; name:string};
export type Member = Person & {role:string; online:boolean};
export type Project = {
  id:string; title:string; description?:string; status:string; revision:number; applicants?:Person[];
  executor?:string; reward?:number; canAssign?:boolean; canReturn?:boolean;
};
export type Vote = {id:string; title:string; expires:number; revision:number; alliance:string};
export type Alliance = {id:string; name:string; revision:number};
export type Application = Person & {text:string; at:number};
export type Preferences = Record<'residents'|'projects'|'diplomacy'|'treasury'|'logistics'|'offlineOnly',boolean>;
export type Bulletin = {text:string; author:string; at:number};
export type ListedCity = {id:string; name:string; applied:boolean};
export type Office = {
  current:boolean; observedAt:string|null;
  desk:null|({officeRole:'ADMIN'|'TREASURER'|'ENGINEER'} & Pick<Desk,'projects'|'treasury'>);
};
type Result = {id:string; status:string; label:string};
export type Desk = {
  description?:string; online?:number; memberCount?:number;
  members?:Member[]; invites?:{token:string; name:string}[]; projects?:Project[];
  votes?:Vote[]; alliances?:Alliance[]; relations?:{name:string;status:string}[]; allianceName?:string;
  treasury?:{balance:number; income:number; expense:number; transactions?:{title:string; amount:number; at:number}[]};
  logistics?:{routes?:{name:string;status:string;problem:boolean}[]; warehouses?:{name:string;detail:string}[]; deliveries?:{name:string;status:string}[]};
  territory?:{plots:number; blocks:number; areas?:{name:string;x:number;z:number}[]};
  audit?:{at:number;text:string}[];
};
export type MayorView = {
  city:{id:string;name:string;role:string;level:number;plots:number;blocks:number};
  current:boolean; observedAt:string|null; desk:Desk|null; applications?:Application[];
  history?:(Result & {kind:string;at:number})[]; preferences?:Preferences;
};

export type Decision = {title:string; detail:string; submit:string} & (
  | {kind:'INVITE'; args:{name:string}}
  | {kind:'REVOKE'; args:{token:string}}
  | {kind:'ROLE'; args:{target:string;role:string;previousRole:string}}
  | {kind:'ASSIGN'; args:{project:string;revision:number;target:string}}
  | {kind:'RETURN'; args:{project:string;revision:number;note:string}}
  | {kind:'YES'|'NO'; args:{alliance:string;vote:string;revision:number}}
  | {kind:'ALLIANCE_ACCEPT'|'ALLIANCE_DECLINE'; args:{alliance:string;revision:number}}
  | {kind:'APPROVE_APPLICATION'|'DECLINE_APPLICATION'; args:{application:string}}
  | {kind:'ANNOUNCE'; args:{text:string}}
);

export class CityError extends Error {
  constructor(public http:number, message:string) { super(message); }
}

const reasons:Record<string,string> = {
  unconfirmed:'Нет подтверждения. Проверьте журнал, прежде чем повторять.',
  permission:'Недостаточно прав для этого действия.',
  membership:'Состав города изменился. Проверьте список жителей.',
  applicant:'Кандидат больше недоступен. Проверьте список заявок.',
  missing:'Запись больше недоступна.',
  state:'Состояние изменилось. Проверьте актуальные данные.',
  full:'В городе нет свободных мест.',
  unknown:'Сервер не смог обработать запрос. Проверьте журнал.',
  mayor_stale:'Сведения устарели. Дождитесь обновления города.',
  city_unavailable:'Город пока недоступен. Обновите список городов.',
  invalid_mayor_action:'Проверьте параметры действия и обновите кабинет.',
  stale:'Сведения устарели. Дождитесь обновления города.',
  offline:'Сервер выключен. Дождитесь подключения.',
  forbidden:'У вас нет прав на это действие.',
  not_owner:'Управление доступно только мэру города.',
  expired:'Срок действия истёк.',
  conflict:'Данные изменились. Проверьте актуальное состояние.',
  not_found:'Запись больше недоступна.',
  already_member:'Игрок уже состоит в городе.',
  already_applied:'Заявка уже отправлена.',
  invalid:'Проверьте введённые данные.',
  player_not_found:'Игрок с таким ником не найден.',
  rate_limited:'Слишком много запросов. Попробуйте через минуту.',
};
export function outcome(status:string) {
  if (status === 'PENDING') return 'Ожидает ответа сервера';
  if (status === 'OK') return 'Выполнено';
  return Object.hasOwn(reasons,status) ? reasons[status] : 'Действие не выполнено. Проверьте журнал и актуальность данных.';
}

const failures:Record<number,string> = {
  400:'Проверьте введённые данные.',
  401:'Доступ истёк. Откройте приложение заново из Telegram.',
  403:'Нет доступа к этому разделу города. Проверьте свою роль.',
  404:'Раздел пока недоступен на сервере или запись больше не существует.',
  409:'Данные изменились. Обновите город перед повторной попыткой.',
  429:reasons.rate_limited,
  503:'Сервер временно недоступен.',
};
export const message = (error:unknown) => error instanceof CityError ? error.message :
  'Не удалось получить ответ сервера. Проверьте подключение.';

async function send<T>(proof:string, path:string, signal:AbortSignal, body?:unknown):Promise<T> {
  const controller = new AbortController();
  const cancel = () => controller.abort();
  if (signal.aborted) cancel();
  signal.addEventListener('abort',cancel,{once:true});
  const timer = setTimeout(cancel,12000);
  try {
    const response = await fetch('/api/mini-app/mayor/'+path,{
      method:body === undefined ? 'GET' : 'POST',
      headers:{Authorization:'tma '+proof,...(body===undefined ? {} : {'Content-Type':'application/json'})},
      body:body===undefined ? undefined : JSON.stringify(body),
      signal:controller.signal, cache:'no-store', credentials:'omit', redirect:'error',
    });
    if (!response.ok) {
      const error = await response.json?.().catch(()=>null);
      const raw = error?.code ?? error?.error;
      const code = typeof raw==='string' ? raw.toLowerCase() : undefined;
      throw new CityError(response.status,typeof code==='string' && Object.hasOwn(reasons,code)
        ? reasons[code] : failures[response.status] ?? 'Не удалось получить данные города.');
    }
    return await response.json();
  } finally {
    clearTimeout(timer);
    signal.removeEventListener('abort',cancel);
  }
}

function pause(signal:AbortSignal) {
  return new Promise<void>((resolve,reject) => {
    const timer=setTimeout(()=>{signal.removeEventListener('abort',cancel); resolve();},2500);
    function cancel(){clearTimeout(timer); reject(signal.reason);}
    if (signal.aborted) cancel();
    else signal.addEventListener('abort',cancel,{once:true});
  });
}

export function mayorApi(proof:string) {
  return {
    office:(city:string,signal:AbortSignal)=>send<Office>(proof,encodeURIComponent(city)+'/office',signal),
    async view(city:string,signal:AbortSignal) {
      const data=await send<MayorView>(proof,encodeURIComponent(city),signal);
      if (data?.city?.id !== city || data.city.role !== 'OWNER') {
        throw new CityError(403,failures[403]);
      }
      return data;
    },
    async announcements(city:string,signal:AbortSignal) {
      const data=await send<Bulletin[]>(proof,encodeURIComponent(city)+'/announcements',signal);
      if (!Array.isArray(data)) throw new CityError(404,failures[404]);
      return data;
    },
    async cities(signal:AbortSignal) {
      const data=await send<ListedCity[]>(proof,'cities',signal);
      if (!Array.isArray(data)) throw new CityError(404,failures[404]);
      return data;
    },
    async apply(city:string,text:string,signal:AbortSignal) {
      const result=await send<{status:string}>(proof,encodeURIComponent(city)+'/apply',signal,{text});
      if (result?.status !== 'OK') throw new CityError(409,outcome(result?.status));
    },
    preferences:(city:string,value:Preferences,signal:AbortSignal) =>
      send<Preferences>(proof,encodeURIComponent(city)+'/preferences',signal,value),
    async decide(city:string,action:Decision,signal:AbortSignal) {
      const path=encodeURIComponent(city)+'/actions';
      const request=crypto.randomUUID();
      const until=Date.now()+60000;
      let result:Result;
      try {
        result=await send<Result>(proof,path,signal,{request,kind:action.kind,args:action.args});
      } catch (error) {
        if (error instanceof CityError || signal.aborted) throw error;
        // A dropped response may still have queued the action. Never replay a POST.
        result={id:request,status:'PENDING',label:action.title};
      }
      while (result.status==='PENDING' && Date.now()+2500<=until) {
        await pause(signal);
        result=await send<Result>(proof,path+'/'+request,signal);
      }
      return result;
    },
  };
}
