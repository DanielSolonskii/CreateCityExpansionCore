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
    if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    instructions.showModal();
    instructions.scrollTop = 0;
  });
}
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
signup.addEventListener('signup-complete', () => {
  instructions.querySelector('.account-step').hidden = true;
  instructions.querySelector('.account-ready').hidden = false;
  instructions.querySelector('.platform-note').hidden = true;
  if (instructions.open) downloads.querySelector('a')?.focus();
});
