import type { NewsPost } from "../services/newsGateway";
export function NewsContent({ post }: { post: NewsPost }) {
  return <>
    {post.body.trim() && <div className="news-body">{post.body}</div>}
    {post.hasPhoto && <p className="news-note">Фотографию к публикации можно посмотреть в Telegram-боте.</p>}
  </>;
}
