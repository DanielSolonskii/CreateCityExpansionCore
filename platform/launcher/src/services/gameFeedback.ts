import type { GameStatus, UpdateProgress } from "./gameGateway";

// Native failures may contain internal filenames, command names and transport errors.
// Only known messages or fixed guidance should reach player-facing surfaces.
export function gameFailure(game: GameStatus, progress: UpdateProgress): string {
  const reason = game.state === "FAILED" ? game.message : progress.message;
  const space = /^DISK_SPACE:(\d{1,15}):(\d{1,15})$/.exec(reason);
  if (space) return `Недостаточно места для обновления. Нужно ${space[1]} МБ, свободно ${space[2]} МБ. Освободите место и повторите проверку.`;
  if (/^Недостаточно памяти\. (Выберите \d+(?:–\d+)? ГБ в настройках игры\.|Игре нужно не менее 4 ГБ\.)$/.test(reason)) return reason;
  if (/памяти/i.test(reason)) return "Проверьте объём памяти для игры в настройках.";
  if (/Сначала войдите|Аккаунт изменился|вход не разрешён|доверенн|авторизаци/i.test(reason))
    return "Войдите в аккаунт заново и повторите запуск.";
  if (/Сервис игрового входа|Нет связи|скачать|загрузить|network|HTTP|timeout/i.test(reason))
    return "Проверьте подключение к интернету и попробуйте ещё раз.";
  if (/Minecraft уже|Игра или обновление уже|Minecraft запущен/i.test(reason))
    return "Закройте Minecraft и дождитесь завершения обновления.";
  if (/^Minecraft завершился с ошибкой/.test(reason))
    return "Minecraft закрылся с ошибкой. Проверьте файлы игры и попробуйте снова.";
  if (/Java 21/.test(reason)) return "Не удалось запустить Minecraft. Проверьте файлы игры и повторите запуск.";
  if (/папк|доступ к|записать|сохранить|создать|заменить|удалить/i.test(reason))
    return "Проверьте свободное место и доступ к папке игры.";
  if (/несовместима/.test(reason)) return "Эта сборка игры требует другой версии лаунчера. Проверьте обновления.";
  if (/имя игрового профиля|имя аккаунта/.test(reason)) return "Не удалось использовать игровой ник. Проверьте профиль.";
  if (progress.phase === "FAILED" || /файл|manifest|receipt|SHA-256|подпись|recovery/i.test(reason))
    return "Не удалось проверить файлы игры. Повторите проверку сборки.";
  return "Не удалось запустить Minecraft. Повторите попытку или проверьте файлы игры.";
}

export function hasProgressTotal(progress: UpdateProgress): boolean {
  return progress.phase === "CHECKING" && progress.totalFiles > 0 ||
    progress.phase === "DOWNLOADING" && progress.totalBytes > 0;
}
