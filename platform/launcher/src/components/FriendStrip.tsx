import { CommunityIcon } from "./CommunityIcon";
import type { Social, Tab } from "./SocialPanel";

export function FriendStrip({ social, onPlayers }: {
  social: Social;
  onPlayers: (tab: Tab, peer?: string) => void;
}) {
  const { snapshot, unread } = social;
  if (!snapshot) return null;
  const online = snapshot.contacts.filter(c => c.relation === "FRIEND" && c.online);
  const requests = snapshot.contacts.filter(c => c.relation === "INCOMING").length;
  if (!online.length && !requests && !unread) return null;

  return <section className="friend-strip" aria-label="Друзья и уведомления">
    {online.length > 0 && <>
      <strong>Друзья онлайн <span>{online.length}</span></strong>
      <div className="friend-strip__list">
        {online.slice(0, 3).map(friend =>
          <button key={friend.id} title={`Написать ${friend.name}`} aria-label={`Написать ${friend.name}`}
            onClick={() => onPlayers("chats", friend.id)}>
            <span>{friend.name}</span>
          </button>)}
      </div>
    </>}
    {requests > 0 && <button className="friend-strip__link" onClick={() => onPlayers("friends")}>
      <CommunityIcon name="friends"/>Заявки <b>{requests}</b>
    </button>}
    {unread > 0 && <button className="friend-strip__link" onClick={() => onPlayers("inbox")}>
      <CommunityIcon name="notifications"/>Уведомления <b>{unread}</b>
    </button>}
    <button className="friend-strip__link" onClick={() => onPlayers("friends")}>
      Все друзья <CommunityIcon name="next"/>
    </button>
  </section>;
}
