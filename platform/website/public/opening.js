const hero = document.getElementById('recreated-opening');
const instructions = document.getElementById('start');
const downloads = instructions.querySelector('.launch-links');
// Keep the static links usable without JS. downloads.js updates both copies.
for (const installer of hero.querySelectorAll('#launcher a')) {
  const copy = installer.cloneNode(true);
  copy.removeAttribute('id');
  downloads.append(copy);
}

for (const link of document.querySelectorAll('[data-play]')) {
  link.setAttribute('aria-haspopup', 'dialog');
  link.addEventListener('click', event => {
    if (link.href && (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey)) return;
    event.preventDefault();
    const register = instructions.querySelector('button.signup-link:not([hidden])');
    if (link.dataset.play === 'signup' && register) {
      register.click();
      return;
    }
    instructions.showModal();
    instructions.scrollTop = 0;
  });
}
hero.querySelector('#launcher .signup-unavailable').hidden = true;
hero.querySelector('#launcher [data-play]').hidden = false;
instructions.querySelector('.start-close').addEventListener('click', () => instructions.close());

const copyLauncher = instructions.querySelector('.copy-launcher');
const handoffAddress = instructions.querySelector('.handoff b');
const launcherUrl = 'https://recreated.ru/#launcher';
if (typeof navigator.clipboard?.writeText === 'function') {
  const feedback = document.createElement('span');
  feedback.className = 'handoff-feedback';
  feedback.setAttribute('role', 'status');
  copyLauncher.after(feedback);
  copyLauncher.hidden = false;
  copyLauncher.addEventListener('click', async () => {
    try {
      await navigator.clipboard.writeText(launcherUrl);
      feedback.textContent = 'Ссылка скопирована. Отправь её себе в Telegram.';
    } catch {
      handoffAddress.textContent = launcherUrl;
      feedback.textContent = 'Выдели адрес выше и скопируй вручную.';
    }
  });
  instructions.addEventListener('close', () => { feedback.textContent = ''; });
} else {
  handoffAddress.textContent = launcherUrl;
}

const signup = document.getElementById('signup');
signup.querySelector('.existing-account').addEventListener('click', () => instructions.close());
signup.addEventListener('signup-complete', () => {
  instructions.querySelector('.account-step').closest('li').hidden = true;
  instructions.querySelector('.platform-note').hidden = true;
  const heading = instructions.querySelector('h2');
  heading.classList.add('account-ready');
  heading.textContent = 'Аккаунт подтверждён ✓';
  hero.querySelector('#launcher [data-play]').hidden = true;
  // A late response after dismissal must not reopen the guide.
  if (signup.open) {
    signup.close();
    if (!instructions.open) instructions.showModal();
    heading.focus();
    instructions.scrollTop = 0;
  }
});
