const guideContents = document.querySelector('.guide');
const guideChapters = [...guideContents.querySelectorAll('.guide-contents section')];
const guideSearch = guideContents.querySelector('#guide-search');
const guideResults = guideContents.querySelector('.guide-results');
const guideProgress = guideContents.querySelector('.guide-list');
const guideTasks = guideProgress.querySelector('#guide-tasks');
const guideToggle = guideProgress.querySelector('.guide-fold');
const guideChecks = [...guideProgress.querySelectorAll('input[type="checkbox"]')];
const guideStorageKey = 'recreated.guide.steps.v1';

function normalizeGuideText(text) {
  return text.toLowerCase().replaceAll('ё', 'е').replace(/[^а-яa-z0-9]+/g, ' ').trim();
}

function guideTokens(query) {
  const words = normalizeGuideText(query).split(' ').filter(Boolean);
  const relevant = words.filter(word => !['как', 'мне', 'ли', 'на', 'по', 'в', 'где', 'и', 'у', 'для', 'что', 'это', 'с', 'к', 'из', 'или', 'почему', 'не', 'до'].includes(word));
  return relevant.length ? relevant : words;
}

function guideStem(word) {
  return word.length > 4 ? word.replace(/(иями|ами|ого|ему|ому|ыми|ить|ать|ах|ях|ов|ей|ом|ам|ая|ый|ое|ую|ы|а|и|е|у|я|о)$/, '') : word;
}

// Keep the answers in HTML so links, browser search and recipes work without scripts.
const guideQuestions = [...guideContents.querySelectorAll('[data-terms]')].map(element => ({
  element,
  title: normalizeGuideText(element.dataset.terms + ' ' + (element.querySelector('summary')?.textContent || '')).split(' '),
  words: normalizeGuideText([element.dataset.terms, element.textContent].join(' ')).split(' '),
  open: false,
}));

function filterGuideTopics() {
  const terms = guideTokens(guideSearch.value).map(guideStem);
  const active = terms.length > 0;
  const covers = words => terms.every(term => words.some(word => word === term || term.length > 1 && word.startsWith(term)));
  const precise = active && guideQuestions.some(question => covers(question.title));
  let matches = 0;
  for (const question of guideQuestions) {
    const { element, words } = question;
    const found = covers(precise ? question.title : words);
    element.hidden = !found;
    if (found) matches++;
    if (element.tagName !== 'DETAILS') continue;
    if (active && guideResults.hidden) question.open = element.open;
    if (active) element.open = found;
    else if (!guideResults.hidden) element.open = question.open;
  }
  for (const chapter of guideChapters) chapter.hidden = !chapter.querySelector('[data-terms]:not([hidden])');
  guideResults.hidden = !active;
  guideResults.querySelector('p').textContent = !active ? '' : matches
    ? 'Найдено ответов · ' + matches
    : 'Совпадений нет. Попробуй «пилон», «поезд» или «заявка».';
  guideSearch.form.querySelector('.guide-clear').hidden = !guideSearch.value;
  markGuideChapter();
}

function clearGuideSearch() {
  guideSearch.value = '';
  filterGuideTopics();
  guideSearch.focus();
}

function markGuideChapter() {
  const visible = guideChapters.filter(chapter => !chapter.hidden);
  const nearEnd = window.scrollY + window.innerHeight >= document.documentElement.scrollHeight - 4;
  const current = nearEnd ? visible.at(-1) : visible.filter(chapter => chapter.getBoundingClientRect().top <= 88).at(-1) || visible[0];
  for (const link of guideContents.querySelectorAll('.guide-nav a')) {
    if (current && link.hash === '#' + current.id) link.setAttribute('aria-current', 'location');
    else link.removeAttribute('aria-current');
  }
}

function showGuideAnchor() {
  const target = document.getElementById(location.hash.slice(1));
  if (!target || !guideContents.contains(target)) return;
  if (!guideResults.hidden) {
    guideSearch.value = '';
    filterGuideTopics();
  }
  if (target.tagName === 'DETAILS') target.open = true;
  if (target.tagName === 'SECTION') {
    const first = target.querySelector('details');
    if (first) first.open = true;
  }
  target.scrollIntoView({ block: 'start', behavior: 'instant' });
  markGuideChapter();
}

guideSearch.form.hidden = false;
guideSearch.addEventListener('input', filterGuideTopics);
guideSearch.addEventListener('keydown', event => {
  if (event.key === 'Escape' && guideSearch.value) {
    event.preventDefault();
    clearGuideSearch();
  }
});
guideSearch.form.addEventListener('submit', event => {
  event.preventDefault();
  const first = guideQuestions.find(({ element }) => !element.hidden);
  if (first && !guideResults.hidden) {
    first.element.scrollIntoView({ block: 'start' });
    first.element.querySelector('summary, a')?.focus({ preventScroll: true });
  }
});
guideSearch.form.querySelector('.guide-clear').addEventListener('click', clearGuideSearch);
guideResults.querySelector('button').addEventListener('click', clearGuideSearch);
guideContents.addEventListener('click', event => {
  const link = event.target.closest('a[href^="#"]');
  if (!link || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
  if (location.hash === link.hash) {
    event.preventDefault();
    showGuideAnchor();
  }
});
window.addEventListener('hashchange', showGuideAnchor);
window.addEventListener('scroll', markGuideChapter, { passive: true });

function readGuideSteps() {
  try {
    const saved = JSON.parse(localStorage.getItem(guideStorageKey) || '[]');
    return new Set(Array.isArray(saved) ? saved : []);
  } catch {
    return new Set();
  }
}

function renderGuideSteps() {
  const completed = guideChecks.filter(check => check.checked).length;
  guideProgress.querySelector('progress').value = completed;
  guideProgress.querySelector('output').textContent = completed + ' из ' + guideChecks.length;
  guideProgress.querySelector('.guide-reset').hidden = !completed;
}

function saveGuideSteps() {
  const completed = guideChecks.filter(check => check.checked).map(check => check.value);
  try {
    if (completed.length) localStorage.setItem(guideStorageKey, JSON.stringify(completed));
    else localStorage.removeItem(guideStorageKey);
  } catch {
    guideProgress.querySelector('p').textContent = 'Отметки останутся до закрытия страницы.';
  }
  renderGuideSteps();
}

function updateGuideProgress() {
  const saved = readGuideSteps();
  for (const check of guideChecks) check.checked = saved.has(check.value);
  renderGuideSteps();
}

guideProgress.addEventListener('change', saveGuideSteps);
guideTasks.hidden = window.matchMedia('(max-width: 610px)').matches;
guideToggle.setAttribute('aria-expanded', String(!guideTasks.hidden));
guideToggle.addEventListener('click', () => {
  guideTasks.hidden = !guideTasks.hidden;
  guideToggle.setAttribute('aria-expanded', String(!guideTasks.hidden));
});
guideProgress.querySelector('.guide-reset').addEventListener('click', () => {
  for (const check of guideChecks) check.checked = false;
  saveGuideSteps();
  guideChecks[0].focus({ preventScroll: true });
});
window.addEventListener('storage', event => {
  if (!event.key || event.key === guideStorageKey) updateGuideProgress();
});
updateGuideProgress();
guideProgress.hidden = false;
showGuideAnchor();
