(() => {
  const root = document.getElementById('community');
  const tabs = Array.from(root.querySelectorAll('[role="tab"]'));
  const q = selector => root.querySelector(selector);
  const discussion = root.querySelector('#project-chat');
  const overview = root.querySelector('.project-overview');
  const projectSwitch = root.querySelector('.project-switch');

  function selectTab(tab) {
    for (const item of tabs) {
      const active = item === tab;
      item.tabIndex = active ? 0 : -1;
      item.setAttribute('aria-selected', String(active));
      root.querySelector('#' + item.getAttribute('aria-controls')).hidden = !active;
    }
    describe(tabs.indexOf(tab));
    tab.focus();
  }

  tabs.forEach((tab, index) => {
    tab.addEventListener('click', () => selectTab(tab));
    tab.addEventListener('keydown', event => {
      const positions = {
        ArrowRight: (index + 1) % tabs.length,
        ArrowLeft: (index + tabs.length - 1) % tabs.length,
        Home: 0,
        End: tabs.length - 1
      };
      if (!Object.hasOwn(positions, event.key)) return;
      event.preventDefault();
      selectTab(tabs[positions[event.key]]);
    });
  });

  const chapters = [
    ['Выбери задачу', 'К вечернему поезду нужно закончить перрон. Ответь Сане в чате и реши, за что возьмёшься.'],
    ['Собери команду', 'В городском чате видно, кто свободен и где лежат материалы. Проверь свою задачу и открой проект.'],
    ['Сдай работу', 'У проекта есть границы на карте и свой чат. Отметь задачу выполненной и отправь её инженеру.']
  ];
  function describe(i) {
    q('.story-caption h3').textContent = chapters[i][0];
    q('.story-caption p').textContent = chapters[i][1];
  }
  const action = q('#work-action');
  let stage = 0;
  function prepare(roof) {
    stage = 0;
    q('.assignment').textContent = roof ? 'Ты · Я на крышу. Кот, займёшься светом?' : 'Ты · Фонари несу. Кот, доделаешь крышу?';
    q('.work-task').textContent = roof ? 'Достроить навес' : 'Повесить 12 фонарей';
    q('.work-task').classList.remove('finished');
    q('.work-result').textContent = '';
    q('.to-city').hidden = true;
    overview.classList.remove('approved');
    action.textContent = 'Отметить этап готовым';
  }
  describe(0);
  prepare(false);
  q('.answers').onclick = event => {
    const button = event.target.closest('button');
    if (!button) return;
    const roof = button.dataset.choice === 'roof';
    prepare(roof);
    const mine = document.createElement('p');
    mine.className = 'mine';
    mine.textContent = button.textContent;
    const response = document.createElement('p');
    response.textContent = roof ? 'Давай. Доски у лестницы, я за фонарями' : 'На второй перрон. Вешай через одну опору';
    q('.conversation').append(mine,response);
    q('.answers').hidden = true;
    q('[data-step=city]').hidden = false;
    q('[data-step=city]').focus();
  };
  for (const button of root.querySelectorAll('[data-step]')) {
    button.onclick = () => selectTab(q('#' + button.dataset.step + '-tab'));
  }
  action.onclick = () => {
    if (stage === 0) {
      q('.work-task').classList.add('finished');
      q('.work-result').textContent = 'Оба этапа готовы. Осталось показать работу инженеру.';
      action.textContent = 'Сдать на проверку';
      stage++;
    } else if (stage === 1) {
      q('.work-result').textContent = 'Sanya_52 · Прошёлся по платформе. Сухо, светло, принимаю)';
      action.textContent = 'Пройти ещё раз';
      overview.classList.add('approved');
      q('.to-city').hidden = false;
      root.dispatchEvent(new Event('demo-complete'));
      stage++;
    } else {
      q('.conversation').querySelectorAll('p:nth-child(n+3)').forEach(p => p.remove());
      q('.answers').hidden = false;
      q('[data-step=city]').hidden = true;
      if (!discussion.hidden) projectSwitch.click();
      prepare(false);
      selectTab(tabs[0]);
    }
  };

  projectSwitch.addEventListener('click', () => {
    const showingDiscussion = discussion.hidden;
    discussion.hidden = !showingDiscussion;
    overview.hidden = showingDiscussion;
    projectSwitch.setAttribute('aria-expanded', String(showingDiscussion));
    projectSwitch.textContent = showingDiscussion ? 'К задачам' : 'Открыть чат';
  });
})();
