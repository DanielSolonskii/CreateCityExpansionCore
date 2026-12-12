import { ArrowUpRight } from "lucide-react";
import { newsDate, type NewsPost } from "../services/newsGateway";
export function NewsRail({ items, loading, error, onOpenNews, onOpenPost, onRetry }: {
  items: NewsPost[]; loading: boolean; error: string; onOpenNews: () => void;
  onOpenPost: (post: NewsPost) => void; onRetry?: () => void;
}) {
  const visible = [...items].sort((a, b) => Date.parse(b.publishedAt) - Date.parse(a.publishedAt)).slice(0, 3);
  return <section className="home-news" aria-labelledby="home-news-title">
    <header><h2 id="home-news-title">Новости сервера</h2>
      <button className="text-button" onClick={onOpenNews}>Все новости <ArrowUpRight size={15} aria-hidden="true"/></button>
    </header>
    {loading && <p className="home-news__notice" role="status">Загружаем новости…</p>}
    {error && <div className="home-news__notice"><p role="status">{error}</p>
      {onRetry && <button className="text-button" onClick={onRetry}>Повторить</button>}
    </div>}
    {!loading && !error && !visible.length && <p className="home-news__notice">Публикаций пока нет.</p>}
    {!!visible.length && <ul className="home-news__list">{visible.map(post => <li key={post.id}>
      <button onClick={() => onOpenPost(post)} aria-label={post.title}>
        <time dateTime={post.publishedAt}>{newsDate(post.publishedAt)}</time>
        <span className="home-news__story">
          <strong>{post.title}</strong>
          <span>{post.body.replace(/\s+/g, " ").trim()}</span>
        </span>
        {post.releaseVersion && <span className="home-news__release">Версия {post.releaseVersion}</span>}
        <ArrowUpRight size={16} aria-hidden="true"/>
      </button>
    </li>)}</ul>}
  </section>;
}
