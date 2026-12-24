import { useEffect, useLayoutEffect, useRef, useState, type ComponentProps } from "react";
import { Search, X } from "lucide-react";
import { CommunityIcon } from "./CommunityIcon";
import type { Social, Tab } from "./SocialPanel";
import { newsDate, type NewsPost } from "../services/newsGateway";
import { useOverlay } from "./useOverlay";
import "./launcher-search.css";

type Link = { title: string; icon: ComponentProps<typeof CommunityIcon>["name"]; keywords?: string; open: () => void };
type Result = Link & { id: string; detail: string; online?: boolean };

export function SearchButton({ onOpen }: { onOpen: () => void }) {
  const mac = navigator.platform.startsWith("Mac");
  useEffect(() => {
    function shortcut(event: KeyboardEvent) {
      if (event.defaultPrevented || event.isComposing || event.altKey || event.shiftKey ||
          !(event.ctrlKey || event.metaKey) || (event.code !== "KeyK" && event.key.toLowerCase() !== "k")) return;
      event.preventDefault();
      if (event.repeat || document.querySelector("dialog[open]")) return;
      const modals = document.querySelectorAll('[aria-modal="true"]');
      if ([...modals].some(element => !element.closest('[aria-hidden="true"], [inert]'))) return;
      onOpen();
    }
    document.addEventListener("keydown", shortcut);
    return () => document.removeEventListener("keydown", shortcut);
  }, [onOpen]);
  return <button className="search-trigger" onClick={onOpen} aria-label="Быстрый поиск"
    aria-haspopup="dialog" aria-keyshortcuts="Control+k Meta+k">
    <Search size={16}/>Поиск <kbd>{mac ? "Cmd" : "Ctrl"} + K</kbd>
  </button>;
}

export function QuickSearch({ pages, social, posts, onPlayers, onSettings, onPost, onClose }: {
  pages: Link[];
  social?: Social;
  posts: NewsPost[];
  onPlayers: (tab: Tab, peer?: string) => void;
  onSettings: () => void;
  onPost: (post: NewsPost) => void;
  onClose: () => void;
}) {
  const overlay = useOverlay<HTMLDivElement>(true, onClose);
  const [query, setQuery] = useState("");
  const [selected, setSelected] = useState<string>();
  const current = useRef<HTMLDivElement>(null);
  const normalize = (text: string) => text.toLowerCase().replaceAll("ё", "е");
  const term = normalize(query.trim());
  const matches = (text: string) => normalize(text).includes(term);
  const links: Link[] = [...pages, { title: "Настройки", icon: "settings", open: onSettings }];
  if (social) links.unshift(
    { title: "Чаты", keywords: "личные сообщения", icon: "messages", open: () => onPlayers("chats") },
    { title: "Друзья", keywords: "заявки в друзья", icon: "friends", open: () => onPlayers("friends") },
    { title: "Уведомления", icon: "notifications", open: () => onPlayers("inbox") },
  );
  const friends = (social?.snapshot?.contacts ?? [])
    .filter(c => c.relation === "FRIEND" && (term ? matches(c.name) : c.online))
    .sort((a, b) => Number(b.online) - Number(a.online) || a.name.localeCompare(b.name, "ru"));
  const results: Result[] = [
    ...(term ? friends : friends.slice(0, 3)).map(friend => ({
      id: "friend-" + friend.id, title: friend.name, icon: "messages" as const,
      detail: friend.online ? "В сети · Написать" : "Не в сети · Написать",
      online: friend.online, open: () => onPlayers("chats", friend.id),
    })),
    ...links.filter(link => matches(link.title) || matches(link.keywords ?? ""))
      .map(link => ({ ...link, id: link.title, detail: "Раздел" })),
    ...(term ? posts.filter(post => matches(post.title) || matches(post.releaseVersion ?? "") || matches(post.body))
      .sort((a, b) => Date.parse(b.publishedAt) - Date.parse(a.publishedAt))
      .map(post => ({
        id: "post-" + post.id, title: post.title, icon: "notifications" as const,
        detail: post.releaseVersion ? "Версия " + post.releaseVersion : newsDate(post.publishedAt),
        open: () => onPost(post),
      })) : []),
  ];
  const index = Math.max(0, results.findIndex(item => item.id === selected));
  useLayoutEffect(() => {
    current.current?.scrollIntoView?.({ block: "nearest" });
  }, [index, term]);
  function choose(result: Result) {
    onClose();
    result.open();
  }

  return <div ref={overlay} className="quick-search" onClick={event => {
    if (event.target === event.currentTarget) onClose();
  }}>
    <section role="dialog" aria-modal="true" aria-label="Быстрый поиск">
      <header>
        <Search size={21} aria-hidden="true"/>
        <input role="combobox" aria-label="Поиск по лаунчеру" autoComplete="off" spellCheck={false}
          aria-controls="quick-results" aria-expanded="true" aria-autocomplete="list"
          aria-activedescendant={results.length ? "quick-option-" + index : undefined}
          placeholder={social ? "Раздел, друг или новость" : "Раздел или новость"}
          value={query} onChange={event => { setQuery(event.target.value); setSelected(undefined); }}
          onKeyDown={event => {
            if (!results.length || event.nativeEvent.isComposing) return;
            if (event.key === "Enter") {
              event.preventDefault();
              choose(results[index]);
            } else if (event.key === "ArrowDown" || event.key === "ArrowUp") {
              event.preventDefault();
              const step = event.key === "ArrowDown" ? 1 : -1;
              setSelected(results[(index + step + results.length) % results.length].id);
            }
          }}/>
        <button aria-label="Закрыть поиск" onClick={onClose}><X size={19}/></button>
      </header>
      <div role="listbox" aria-label="Результаты поиска" id="quick-results">
        {results.map((result, i) => <div key={result.id} id={"quick-option-" + i} role="option"
          aria-selected={i === index} ref={i === index ? current : undefined}
          onMouseDown={event => event.preventDefault()} onClick={() => choose(result)}>
          <CommunityIcon name={result.icon}/><span title={result.title}>{result.title}</span>
          <small className={result.online ? "is-online" : ""}>{result.detail}</small>
          <CommunityIcon name="next"/>
        </div>)}
      </div>
      {!results.length && <p role="status">Ничего не найдено. Попробуйте другой запрос.</p>}
      <footer><kbd>↑ ↓</kbd> Выбрать <kbd>Enter</kbd> Открыть <kbd>Esc</kbd> Закрыть</footer>
    </section>
  </div>;
}
