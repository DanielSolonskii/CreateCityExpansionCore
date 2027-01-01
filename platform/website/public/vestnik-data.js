// Public notices only. Keep the scope of the city centre's guest edition.
export const demo = document.documentElement.hasAttribute('data-demo');
const stamp = t => Number.isSafeInteger(t) && t > 0 && t < 8640000000000000;
const label = v => typeof v === 'string' && v.length <= 128 && v.trim() && !/^cs[a-z0-9]{14}$/i.test(v) &&
  !/[\p{Cc}\p{Cf}\p{Cs}<>§]|[0-9a-f]{8}(?:-?[0-9a-f]{4}){3}-?[0-9a-f]{12}/iu.test(v);
const nickname = name => /^[a-z0-9_]{3,16}$/i.test(name);

// No player or city IDs in share links. Separate events in the same server tick.
function anchor({kind,time,subject,place,detail}) {
  let tag = 0;
  for (const c of [kind,subject,place,detail].join('\n')) {
    tag = (Math.imul(tag,31) + c.codePointAt(0)) >>> 0;
  }
  return 'event-'+time.toString(36)+'-'+tag.toString(36);
}

function notice(item, observedAt) {
  if (!item || !stamp(item.time) || item.time > observedAt) return;
  const {kind,subject,place,detail,time} = item;
  if (!label(subject) || (kind === 'NEWCOMER' ? place !== '' : !label(place))) return;
  const story = (section, headline, body, art) => ({
    id:anchor(item), time, section, headline, body, art
  });
  switch (kind) {
    case 'FIRST_SERVICE':
      if (!label(detail)) return;
      return story('rail','Первый рейс на линии «'+subject+'»',
        'Между станциями «'+place+'» и «'+detail+'» прошёл первый поезд.','rail');
    case 'FOUNDED':
      if (detail !== '' || !(nickname(subject) || subject === 'Игрок')) return;
      return story('city','Основан город «'+place+'»',
        subject === 'Игрок' ? 'На карте Моржеграда появился новый город.' : 'В городскую летопись вписано имя основателя — '+subject+'.','build');
    case 'NEWCOMER':
      if (detail !== '' || !nickname(subject)) return;
      return story('player','Добро пожаловать, '+subject+'!',
        'В Моржеграде новый игрок. Покажите новичку город и дорогу к вокзалу!','community');
    case 'ALLIANCE':
      if (detail !== '') return;
      return story('union','Учреждено государство «'+subject+'»',
        'Столицей избран город «'+place+'».','industry');
    case 'ALLY':
      if (typeof detail !== 'string' || !/^[1-9][0-9]{0,5}$/.test(detail)) return;
      return story('union','Город «'+subject+'» вступил в союз',
        'Город вошёл в состав государства «'+place+'». Всего городов — '+detail+'.','build');
  }
}

async function fetchEdition() {
  const response = await fetch('/api/website/gazette', {
    credentials:'omit', cache:'no-store', redirect:'error', signal:AbortSignal.timeout(8000)
  });
  if (!response.ok) throw Error();
  const {current,observedAt,stories} = await response.json();
  if (typeof current !== 'boolean' || !Array.isArray(stories) || stories.length > 24 ||
      (!stamp(observedAt) && !(observedAt === null && !current && !stories.length))) throw Error();
  const rows = new Map();
  for (const entry of stories) {
    const row = notice(entry,observedAt);
    if (row) rows.set(row.id,row);
  }
  return {current, observedAt, stories:[...rows.values()]};
}

let pending;
export function loadEdition() {
  return pending ??= fetchEdition().finally(() => { pending = undefined; });
}
