// Only the public fields of active invitations are used on the website.
export const topics = new Map([
  ['build', ['Строим квартал', 'Намечаем улицы и строим дома. Давай вместе обустроим новый квартал.']],
  ['rail', ['Прокладываем железную дорогу', 'Соединим город с соседями. Поможешь проложить путь и собрать первый поезд?']],
  ['industry', ['Запускаем производство', 'От шестерёнки до целой фабрики. Вместе запустим первую линию.']],
  ['community', ['Помогаем новичкам', 'Покажем город, познакомим с соседями и поможем выбрать место для дома.']]
]);
export const uuid = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/;
export const art = city => '/assets/post-' + city.specialty + '.png';
export const invitationUrl = city => '/?city=' + city.id + '#cities';
export const valid = city => city && typeof city.id === 'string' && uuid.test(city.id) &&
  typeof city.name === 'string' && city.name.trim() && city.name.length <= 128 &&
  !/[\p{Cc}\p{Cf}§]/u.test(city.name) &&
  topics.has(city.specialty) && Number.isSafeInteger(city.residents) && city.residents > 0 &&
  Number.isSafeInteger(city.level) && city.level >= 0 &&
  Number.isSafeInteger(city.expiresAt) && city.expiresAt > Date.now() && city.expiresAt < 8640000000000000;

let pending;
async function fetchInvitations() {
  const response = await fetch('/api/website/cities', {
    cache:'no-store', credentials:'omit', redirect:'error', signal:AbortSignal.timeout(8000)
  });
  if (!response.ok) throw Error();
  const data = await response.json();
  if (data?.current !== true || !Array.isArray(data.cities) || data.cities.length > 1000) throw Error();
  const rows = new Map();
  for (const city of data.cities) if (valid(city)) rows.set(city.id,city);
  return [...rows.values()].sort((a,b) => a.name.localeCompare(b.name,'ru'));
}
export function openCities() {
  // Share simultaneous requests, never a cached or expired invitation.
  return pending ??= fetchInvitations().finally(() => { pending = undefined; });
}
