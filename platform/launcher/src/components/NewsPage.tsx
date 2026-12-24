import { ArrowLeft, RefreshCw, Search } from "lucide-react";
import { useLayoutEffect, useRef, useState } from "react";
import { newsDate, type NewsPost } from "../services/newsGateway";
import { NewsContent } from "./NewsContent";
import "./news-feed.css";
export function NewsPage({ items, loading, error, onRetry, onBack }: {
  items: NewsPost[]; loading: boolean; error: string; onRetry: () => void; onBack: () => void;
}) {
  const [updatesOnly, setUpdatesOnly] = useState(false);
  const [query, setQuery] = useState("");
  const [selected, setSelected] = useState<NewsPost | null>(null);
  const listPosition = useRef(0);
  const listButton = useRef<string | null>(null);
  useLayoutEffect(() => {
    const main = document.querySelector("main");
    if (!main) return;
    if (selected) {
      main.scrollTop = 0;
      main.querySelector<HTMLButtonElement>(".feed-story .feed-back")?.focus({ preventScroll: true });
    } else if (listButton.current) {
      main.scrollTop = listPosition.current;
      Array.from(main.querySelectorAll<HTMLButtonElement>("[data-post]"))
        .find(button => button.dataset.post === listButton.current)?.focus({ preventScroll: true });
    }
  }, [selected]);
  if (selected) return <article className="feed-story">
    <button className="feed-back" onClick={() => setSelected(null)}><ArrowLeft size={16}/> Назад к новостям</button>
    <div className="feed-meta">
      <time dateTime={selected.publishedAt}>{newsDate(selected.publishedAt)}</time>
      {selected.releaseVersion && <span>Версия {selected.releaseVersion}</span>}
    </div>
    <h1>{selected.title}</h1>
    <NewsContent post={selected}/>
  </article>;

  const term = query.trim().toLowerCase();
  const filtered = items.filter(post => (!updatesOnly || post.releaseVersion !== null) &&
      (!term || [post.title, post.body, post.releaseVersion].some(value => value?.toLowerCase().includes(term))))
    .sort((a, b) => Date.parse(b.publishedAt) - Date.parse(a.publishedAt));

  return <section className="server-feed" aria-label="Новости сервера">
    <header className="feed-heading">
      <h1>Новости</h1>
      <button className="feed-back" onClick={onBack}><ArrowLeft size={15}/> На главную</button>
    </header>
    <div className="feed-tools">
      <div role="group" aria-label="Фильтр публикаций" className="feed-filters">
        <button aria-pressed={!updatesOnly} onClick={() => setUpdatesOnly(false)}>Все записи</button>
        <button aria-pressed={updatesOnly} onClick={() => setUpdatesOnly(true)}>Обновления</button>
      </div>
      <label className="feed-search"><Search size={16} aria-hidden="true"/>
        <input type="search" aria-label="Поиск по новостям" placeholder="Текст или версия" value={query} onChange={e => setQuery(e.target.value)}/>
      </label>
      <button className="feed-refresh" aria-label="Обновить новости" title="Обновить новости" onClick={onRetry} disabled={loading}><RefreshCw size={17}/></button>
    </div>
    {loading && <p className="feed-status" role="status">Загружаем публикации…</p>}
    {error && <p className="feed-status" role="alert">{error} <button className="feed-back" onClick={onRetry} disabled={loading}>Повторить</button></p>}
    {!loading && !error && !filtered.length && <p className="feed-status" role="status">{term ?
      <>Совпадений нет. <button className="feed-back" onClick={() => setQuery("")}>Очистить поиск</button></>
      : updatesOnly ? "Обновлений пока нет." : "Публикаций пока нет."}</p>}
    <ul className="feed-posts">{filtered.map(post => <li key={post.id}>
      <article className="feed-post">
        <div className="feed-meta">
          <time dateTime={post.publishedAt}>{newsDate(post.publishedAt)}</time>
          {post.releaseVersion && <span>Версия {post.releaseVersion}</span>}
        </div>
        <h2><button data-post={post.id} onClick={() => {
          listPosition.current = document.querySelector("main")?.scrollTop ?? 0;
          listButton.current = post.id;
          setSelected(post);
        }}>{post.title}</button></h2>
        {post.body && <p>{post.body}</p>}
      </article>
    </li>)}</ul>
  </section>;
}
