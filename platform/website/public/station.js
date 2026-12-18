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

  if ('IntersectionObserver' in window) {
    const observer = new IntersectionObserver(entries => {
      for (const entry of entries) {
        if (!entry.isIntersecting) continue;
        entry.target.classList.add('arrived');
        observer.unobserve(entry.target);
      }
    });
    document.querySelectorAll('.station-track, .route-links, .station-grid').forEach(el => observer.observe(el));
  }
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

  const light = document.querySelector('.light-switch');
  light.hidden = false;
  light.addEventListener('click', () => {
    const night = document.getElementById('recreated-opening').classList.toggle('night');
    const label = night ? 'Утренний вид' : 'Ночной вид';
    light.setAttribute('aria-label', label);
    light.querySelector('span').textContent = label;
  });

  const links = Array.from(document.querySelectorAll('.demo-line a')).filter(link => link.querySelector('span'));
  const sections = links.map(link => document.querySelector(link.hash));
  sections.forEach((section, index) => {
    section.addEventListener('demo-complete', () => {
      const link = links[index];
      link.setAttribute('aria-label', link.lastChild.textContent + ', демо пройдено');
      link.classList.add('finished');
      link.querySelector('span').textContent = '✓';
      document.querySelector('.route-links a[href="#' + section.id + '"]').classList.add('finished');
    }, { once: true });
  });

  if ('IntersectionObserver' in window) {
    // Track a narrow band below the sticky rail without polling layout on scroll.
    let active;
    const updateCurrent = () => {
      active?.disconnect();
      const top = Math.max(84, Math.round(window.innerHeight * .3));
      const bottom = Math.max(0, window.innerHeight - top - 1);
      active = new IntersectionObserver(entries => {
        for (const entry of entries) {
          const link = links[sections.indexOf(entry.target)];
          if (entry.isIntersecting) link.setAttribute('aria-current', 'step');
          else link.removeAttribute('aria-current');
        }
      }, { rootMargin: '-' + top + 'px 0px -' + bottom + 'px 0px' });
      sections.forEach(section => active.observe(section));
    };
    window.addEventListener('resize', updateCurrent);
    updateCurrent();
  }
})();
