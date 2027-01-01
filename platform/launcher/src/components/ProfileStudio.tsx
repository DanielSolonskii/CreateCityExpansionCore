import type { ServerProfile } from "../services/profileGateway";

export function ProfileStudio({ profile }: { profile?: ServerProfile }) {
  const about = profile?.about;
  const message = !profile ? "Данные сообщества пока недоступны."
    : !profile.minecraftUuid ? "Зайдите на сервер, чтобы здесь появился ваш персонаж."
    : about == null ? "Описание пока недоступно."
    : about.trim() || "Игрок пока не заполнил описание.";
  return <div className="profile-studio">
    <h3>О себе</h3>
    <p>{message}</p>
    {profile?.minecraftUuid && <small>Изменить описание можно в игре в разделе «Сообщество» → «Мой профиль».</small>}
  </div>;
}
