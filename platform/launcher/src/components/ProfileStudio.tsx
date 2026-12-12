import type { ServerProfile } from "../services/profileGateway";

export function ProfileStudio({ profile }: { profile?: ServerProfile }) {
  const about = profile?.about;
  const message = !profile ? "Данные сообщества пока недоступны."
    : !profile.minecraftUuid ? "Войдите на игровой сервер, чтобы привязать персонажа."
    : about == null ? "Описание пока недоступно."
    : about.trim() || "Игрок пока не заполнил описание.";
  return <div className="profile-studio">
    <h3>О себе</h3>
    <p>{message}</p>
    {profile?.minecraftUuid && <small>Изменить описание можно в игре в разделе «Сообщество» → «Мой профиль».</small>}
  </div>;
}
