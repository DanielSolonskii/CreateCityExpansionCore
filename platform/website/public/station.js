(() => {
  const panel = document.getElementById('headlines');
  const retry = document.querySelector('#bulletin button');
  const date = new Intl.DateTimeFormat('ru-RU', {day:'numeric', month:'long', timeZone:'Europe/Minsk'});

  async function loadHeadlines() {
    retry.hidden = true;
    panel.textContent = 'Загружаем новости…';
    try {
      const response = await fetch('/api/launcher/news', {
        credentials:'omit', cache:'no-store', signal:AbortSignal.timeout(8000)
      });
      if (!response.ok) throw Error();
      const posts = (await response.json())
        .filter(p => p && typeof p.title === 'string' && typeof p.body === 'string' && Number.isFinite(Date.parse(p.publishedAt)))
        .sort((a,b) => Date.parse(b.publishedAt) - Date.parse(a.publishedAt)).slice(0,3);
      if (posts.length) document.dispatchEvent(new CustomEvent('news-feature', {detail:posts[0]}));
      panel.replaceChildren();
      if (!posts.length) panel.textContent = 'Публикаций пока нет.';
      for (const post of posts) {
        const article = document.createElement('details');
        article.name = 'station-news';
        const summary = document.createElement('summary');
        const time = document.createElement('time');
        time.dateTime = post.publishedAt;
        time.textContent = date.format(new Date(post.publishedAt));
        summary.append(time, post.title);
        const body = document.createElement('p');
        body.textContent = post.body || post.title;
        article.append(summary,body);
        panel.append(article);
      }
    } catch {
      panel.textContent = 'Новости временно недоступны.';
      retry.hidden = false;
    }
  }
  retry.addEventListener('click', loadHeadlines);
  loadHeadlines();
})();

(() => {
  const menu = document.querySelector('.menu-toggle');
  const nav = document.getElementById('navigation');
  const header = menu.closest('header');
  const mobile = matchMedia('(max-width: 960px)');
  const setMenu = open => {
    menu.setAttribute('aria-expanded', String(open));
    if (open) nav.querySelector('a').focus({ preventScroll: true });
  };
  const reset = () => {
    menu.hidden = !mobile.matches;
    setMenu(false);
  };
  reset();
  mobile.addEventListener('change', reset);
  menu.addEventListener('click', () => setMenu(menu.getAttribute('aria-expanded') !== 'true'));
  header.addEventListener('keydown', event => {
    if (event.key === 'Escape' && menu.getAttribute('aria-expanded') === 'true') {
      setMenu(false);
      menu.focus();
    }
  });
  document.addEventListener('click', event => {
    if (!menu.contains(event.target) && mobile.matches) setMenu(false);
  });
  document.addEventListener('focusin', event => {
    if (mobile.matches && !header.contains(event.target)) setMenu(false);
  });
})();
