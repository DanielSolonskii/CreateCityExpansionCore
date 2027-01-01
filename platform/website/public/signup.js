import { captureReferral, pendingVisitId } from './referral.js?v=3';
import { openRules } from './rules.js?v=2';

const referral = captureReferral(window);
const dialog = document.getElementById('signup');
const open = document.querySelector('.signup-link');
const launcherSignup = document.querySelector('#launcher [data-play]');
const title = dialog.querySelector('h2');
const form = dialog.querySelector('form');
const verification = dialog.querySelector('.verification');
const status = dialog.querySelector('[role=status]');
const error = dialog.querySelector('[role=alert]');
const restart = document.getElementById('signup-restart');
const done = document.getElementById('signup-done');
const username = form.elements.username;
const passwordField = form.elements.password;
const agreement = form.elements.rulesAccepted;
form.querySelector('.rules-agreement button').onclick = () => openRules();
const toggle = form.querySelector('.toggle-password');
const copy = verification.querySelector('.copy-command');
const lifetime = verification.querySelector('.code-lifetime');
const submitButton = form.querySelector('[type=submit]');
const waiting = 'Ждём подтверждения в Telegram…';
let session;
let timer;
let busy = false;

const errors = {
  RULES_REQUIRED: 'Для регистрации нужно принять правила сервера.',
  INVALID_USERNAME: 'Нужно 3–32 символа. Начни с латинской буквы, затем используй латинские буквы, цифры или знак _.',
  INVALID_PASSWORD: 'Придумай пароль от 12 символов. Если пароль длинный, попробуй его сократить.',
  USERNAME_UNAVAILABLE: 'Этот логин уже занят. Если у тебя есть аккаунт, войди в лаунчере.',
  RATE_LIMITED: 'Слишком много попыток. Попробуй позже.',
  REGISTRATION_UNAVAILABLE: 'Новый код для этого логина получить нельзя. Если ты уже подтвердил аккаунт, войди в лаунчере.',
  VERIFICATION_NOT_CONFIGURED: 'Подтверждение в Telegram временно недоступно. Попробуй позже.'
};

async function request(path, options) {
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 15000);
  try {
    const response = await fetch('/api/registrations' + path, {
      cache: 'no-store', credentials: 'omit', redirect: 'error',
      signal: controller.signal, ...options
    });
    const data = await response.json().catch(() => null);
    if (response.status === 429) throw new Error('RATE_LIMITED');
    // A gateway can replace the API response body with its own error page.
    if (path && response.status === 404) throw new Error('REGISTRATION_NOT_FOUND');
    if (path && response.status === 410) throw new Error('REGISTRATION_EXPIRED');
    if (response.status === 409) throw new Error(path ? 'REGISTRATION_UNAVAILABLE' : 'USERNAME_UNAVAILABLE');
    if (!response.ok || !data) throw new Error(data?.code || 'INVALID_RESPONSE');
    return data;
  } finally { clearTimeout(timeout); }
}

async function drawQr(link) {
  const canvas = verification.querySelector('canvas');
  canvas.hidden = true;
  const { QrCode } = await import('./vendor/qrcodegen.js');
  if (verification.hidden || verification.querySelector('a').href !== link) return;
  const qr = QrCode.encodeText(link, QrCode.Ecc.MEDIUM);
  const scale = 6;
  canvas.width = canvas.height = (qr.size + 8) * scale;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#fff';
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  ctx.fillStyle = '#141513';
  for (let y = 0; y < qr.size; y++) {
    for (let x = 0; x < qr.size; x++) {
      if (qr.getModule(x, y)) ctx.fillRect((x + 4) * scale, (y + 4) * scale, scale, scale);
    }
  }
  canvas.hidden = false;
}

function clearProof() {
  clearTimeout(timer);
  verification.hidden = true;
  verification.querySelector('canvas').width = 0;
  verification.querySelector('a').removeAttribute('href');
  verification.querySelector('code').textContent = '';
  verification.querySelector('details').open = false;
  copy.textContent = 'Скопировать код';
  lifetime.textContent = '';
}

function showProof(data) {
  const bot = /^https:\/\/t\.me\/([A-Za-z0-9_]{5,32})\?start=[A-Za-z0-9_-]{32,64}$/.exec(data.telegramDeepLink);
  if (!bot || typeof data.telegramDeepLink !== 'string' ||
      typeof data.registrationId !== 'string' || typeof data.pollingToken !== 'string' ||
      typeof data.verificationCode !== 'string' ||
      !/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(data.registrationId) ||
      !/^[A-Za-z0-9_-]{32,64}$/.test(data.pollingToken) ||
      !/^[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{5}-[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{5}$/.test(data.verificationCode)) {
    throw new Error('INVALID_RESPONSE');
  }
  session = { path: '/' + data.registrationId, headers: { Authorization: 'Bearer ' + data.pollingToken } };
  verification.querySelector('a').href = data.telegramDeepLink;
  verification.querySelector('strong').textContent = '@' + bot[1];
  verification.querySelector('code').textContent = data.verificationCode;
  const expires = Date.parse(data.expiresAt);
  if (Number.isFinite(expires)) {
    lifetime.textContent = 'Код действует до ' + new Date(expires).toLocaleTimeString('ru-RU', {
      hour: '2-digit', minute: '2-digit'
    });
  }
  form.hidden = restart.hidden = true;
  verification.hidden = false;
  // The link and short code remain usable if the optional QR module or canvas is blocked.
  drawQr(data.telegramDeepLink).catch(() => {});
  title.textContent = 'Подтверди регистрацию';
  status.textContent = waiting;
  launcherSignup.textContent = open.textContent = 'Продолжить регистрацию →';
  if (dialog.open) title.focus();
  dialog.scrollTop = 0;
  schedule(3000);
}

function schedule(delay) {
  clearTimeout(timer);
  if (dialog.open && !document.hidden && session && restart.hidden) timer = setTimeout(poll, delay);
}

function endSession(message) {
  clearProof();
  session = null;
  restart.hidden = true;
  launcherSignup.textContent = open.textContent = 'Создать аккаунт →';
  if (!dialog.open) {
    resetForm();
    return;
  }
  title.textContent = 'Код больше не действует';
  status.textContent = message;
  done.textContent = 'Закрыть окно';
  done.hidden = false;
  title.focus();
}

async function poll() {
  if (busy || !session) return;
  busy = true;
  try {
    const data = await request(session.path, { headers: session.headers });
    if (data.state === 'COMPLETED') {
      clearProof();
      session = null;
      open.hidden = true;
      dialog.dispatchEvent(new Event('signup-complete'));
    } else if (data.state === 'EXPIRED') {
      clearProof();
      title.textContent = 'Срок действия кода истёк';
      status.textContent = 'Запроси новый код для этого же аккаунта.';
      restart.hidden = false;
      if (dialog.open) restart.focus();
    } else if (data.state === 'PENDING') {
      if (status.textContent !== waiting) status.textContent = waiting;
      schedule(3000);
    } else throw new Error('INVALID_RESPONSE');
  } catch (failure) {
    if (['REGISTRATION_UNAVAILABLE', 'REGISTRATION_NOT_FOUND', 'REGISTRATION_EXPIRED'].includes(failure.message)) {
      endSession('Если ты уже подтвердил аккаунт в Telegram, войди в лаунчере. Если нет, открой «Помощь» в меню бота.');
    } else {
      status.textContent = 'Пока не удалось проверить подтверждение в Telegram. Попробуем снова через 15 секунд.';
      schedule(15000);
    }
  } finally { busy = false; }
}

function clearError() {
  const field = form.querySelector('[aria-invalid]');
  if (field) {
    field.removeAttribute('aria-invalid');
    field.removeAttribute('aria-errormessage');
  }
  error.textContent = '';
}

function showError(message, field) {
  if (!dialog.open) return;
  clearError();
  if (field) {
    (field.closest('.password-field, .rules-agreement') || field).after(error);
    field.setAttribute('aria-invalid', 'true');
    field.setAttribute('aria-errormessage', error.id);
  } else {
    (form.hidden ? restart : submitButton).before(error);
  }
  error.textContent = message;
  (field || error).focus();
  if (field === username) username.select();
  error.scrollIntoView({ block: 'nearest', behavior: 'instant' });
}

async function submit(event) {
  event.preventDefault();
  if (busy) return;
  if (!session && !agreement.checked) {
    showError(errors.RULES_REQUIRED, agreement);
    return;
  }
  const password = passwordField.value;
  if (!session && ([...password].length < 12 || new TextEncoder().encode(password).length > 72)) {
    showError([...password].length < 12
      ? 'Пароль должен содержать не менее 12 символов.'
      : 'Пароль слишком длинный. Сократи его и попробуй снова.', passwordField);
    return;
  }
  busy = true;
  agreement.disabled = username.disabled = passwordField.disabled = toggle.disabled = true;
  hidePassword();
  restart.disabled = submitButton.disabled = true;
  clearError();
  status.textContent = 'Получаем код…';
  let message, invalidField;
  try {
    const data = session
      ? await request(session.path + '/restart', { method: 'POST', headers: session.headers })
      : await request('', {
          method: 'POST', headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ username: username.value.trim(), password, rulesAccepted: agreement.checked,
            starterRoute: form.elements.starterRoute?.value || undefined,
            starterCity: form.elements.starterCity?.value || undefined, referral, visitId: pendingVisitId(referral) })
        });
    showProof(data);
  } catch (failure) {
    status.textContent = '';
    if (session && ['REGISTRATION_UNAVAILABLE', 'REGISTRATION_EXPIRED', 'REGISTRATION_NOT_FOUND'].includes(failure.message)) {
      endSession(errors.REGISTRATION_UNAVAILABLE);
    } else {
      if (['USERNAME_UNAVAILABLE', 'INVALID_USERNAME'].includes(failure.message)) invalidField = username;
      if (failure.message === 'INVALID_PASSWORD') invalidField = passwordField;
      if (failure.message === 'RULES_REQUIRED') invalidField = agreement;
      message = Object.hasOwn(errors, failure.message)
        ? errors[failure.message]
        : 'Не удалось получить код. Проверь подключение и повтори попытку.';
    }
  } finally {
    passwordField.value = '';
    agreement.disabled = username.disabled = passwordField.disabled = toggle.disabled = false;
    restart.disabled = submitButton.disabled = false;
    busy = false;
    if (message) showError(message, invalidField);
  }
}

function hidePassword() {
  passwordField.type = 'password';
  toggle.textContent = 'Показать';
  toggle.setAttribute('aria-label', 'Показать пароль');
}

hidePassword();
toggle.addEventListener('click', () => {
  if (passwordField.type === 'text') hidePassword();
  else {
    passwordField.type = 'text';
    toggle.textContent = 'Скрыть';
    toggle.setAttribute('aria-label', 'Скрыть пароль');
  }
});

copy.addEventListener('click', async () => {
  const current = session;
  try {
    await navigator.clipboard.writeText(verification.querySelector('code').textContent);
    if (session === current && !verification.hidden) copy.textContent = 'Код скопирован ✓';
  } catch {
    if (session === current && !verification.hidden) copy.textContent = 'Выдели код и скопируй вручную';
  }
});

username.addEventListener('invalid', () => username.setCustomValidity(errors.INVALID_USERNAME));
passwordField.addEventListener('invalid', () => passwordField.setCustomValidity('Нужно не менее 12 символов.'));
agreement.addEventListener('invalid', () => agreement.setCustomValidity(errors.RULES_REQUIRED));
form.addEventListener('input', event => {
  event.target.setCustomValidity('');
  clearError();
});
form.addEventListener('submit', submit);
restart.addEventListener('click', submit);

function resetForm() {
  done.hidden = true;
  form.hidden = false;
  title.textContent = 'Создать аккаунт';
  status.textContent = '';
}

// A native close event is queued. Reset before closing so a fast reopen cannot
// reveal the previous password or let an old event erase the new one.
function closeRegistration() {
  clearTimeout(timer);
  agreement.checked = false;
  passwordField.value = '';
  passwordField.setCustomValidity('');
  clearError();
  hidePassword();
  if (!session && !done.hidden && !open.hidden) resetForm();
  dialog.close();
}
form.querySelector('.existing-account').addEventListener('click', closeRegistration);
dialog.querySelector('.signup-close').onclick = done.onclick = closeRegistration;
dialog.addEventListener('cancel', event => {
  event.preventDefault();
  closeRegistration();
});
document.addEventListener('visibilitychange', () => schedule(0));
window.addEventListener('online', () => schedule(0));
open.addEventListener('click', () => {
  dialog.showModal();
  dialog.scrollTop = 0;
  if (!form.hidden) username.focus();
  else if (!restart.hidden) restart.focus();
  else title.focus();
  schedule(0);
});
open.hidden = false;
