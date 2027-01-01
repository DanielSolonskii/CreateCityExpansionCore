// Run after npm run build. See README.md for the same Playwright setup as the website.
// Only serve local output. Telegram, installers, accounts and Minecraft stay untouched.
const assert = require("node:assert/strict");
const path = require("node:path");
const { chromium } = require("playwright-core");
const dist = path.resolve(__dirname, "../dist");

function installLauncherFixture() {
  const account = { username: "railpilot", platformUserId: "11111111-2222-3333-4444-555555555555", status: "AUTHENTICATED" };
  const link = "https://t.me/testbot?start=";
  const token = "a".repeat(43);
  const expiresAt = new Date(Date.now() + 600000).toISOString();
  const reply = body => ({ status: 200, body });
  const flow = window.flow = { registered: false, trusted: false, registrations: 0, enrollments: 0, launches: 0 };
  window.__TAURI_INTERNALS__ = {
    metadata: { currentWindow: { label: "main" }, currentWebview: { label: "main" } },
    transformCallback: () => 1,
    unregisterCallback: () => {},
    async invoke(command, args) {
      if (command === "account_request") {
        switch (args.request.operation) {
          case "resetstart": return reply({ launcherToken: token, telegramDeepLink: link + "pw_" + token, expiresAt });
          case "resetcomplete": return reply({ status: "PASSWORD_RESET" });
          case "register":
            flow.registrations++;
            return reply({ registrationId: account.platformUserId, telegramDeepLink: link + token,
              pollingToken: token, verificationCode: "ABC23-DEF45", expiresAt });
          case "status": return reply({ state: flow.registered ? "COMPLETED" : "PENDING", platformUserId: account.platformUserId, expiresAt });
        }
      }
      if (command === "device_request") {
        switch (args.operation) {
          case "restore": return reply(null);
          case "begin":
            flow.enrollments++;
            return reply({ telegramDeepLink: link + "d_" + token, expiresAt });
          case "poll": return reply(flow.trusted ? account : { state: "PENDING" });
        }
      }
      if (command === "game_start" || command === "game_prepare") flow.launches++;
      if (command === "launcher_news") return [];
      if (command === "launcher_update_check") return { available: false, mandatory: false };
      if (command === "launcher_update_ready" || command === "launcher_build_info" || command.startsWith("plugin:")) return false;
      throw Error("Offline fixture");
    },
  };
}

async function checkLauncherOnboarding() {
  const browser = await chromium.launch(process.env.CHROME_PATH
    ? { executablePath: process.env.CHROME_PATH } : { channel: "chrome" });
  try {
    const page = await browser.newPage({ offline: true, serviceWorkers: "block", reducedMotion: "reduce",
      viewport: { width: 980, height: 700 } });
    const failures = [];
    page.on("pageerror", error => failures.push(error.message));
    page.setDefaultTimeout(8000);
    await page.route("**/*", route => {
      const url = new URL(route.request().url());
      const file = path.resolve(dist, url.pathname === "/" ? "index.html" : "." + url.pathname);
      if (url.origin !== "http://localhost" || !file.startsWith(dist + path.sep) || route.request().method() !== "GET") {
        failures.push("Unexpected request " + url.pathname);
        return route.abort();
      }
      return route.fulfill({ path: file });
    });
    await page.addInitScript(installLauncherFixture);
    await page.goto("http://localhost/");
    await page.evaluate(() => document.fonts.ready);
    const modal = page.locator(".login-layer.is-open .login-modal");
    const field = name => modal.locator('[autocomplete="' + name + '"]');
    const registration = page.locator(".register-link");
    const play = page.locator(".launchbar .job-primary");
    const fits = async () => {
      await modal.waitFor();
      assert(await modal.evaluate(el => el.scrollWidth <= el.clientWidth && el.scrollHeight <= el.clientHeight),
        "Account dialog needs scrolling at the minimum window size");
    };

    await registration.click();
    await field("username").fill("0bad");
    await field("new-password").fill("offline-test-only");
    await modal.getByRole("checkbox").check();
    await modal.getByText("Продолжить в Telegram").click();
    await modal.locator('[aria-invalid=true]:focus').waitFor();
    assert.equal(await field("new-password").inputValue(), "offline-test-only");
    await fits();
    await modal.getByText("Прочитать правила").click();
    await page.locator("#server-rules[open]").waitFor();
    assert.equal(await page.locator("#server-rules article").count(), 20);
    await page.keyboard.press("Escape");
    await page.locator("#server-rules").waitFor({ state: "detached" });
    assert.equal(await field("new-password").inputValue(), "offline-test-only");
    await field("username").fill("RailPilot");
    await modal.getByText("Войти", { exact: true }).click();
    await modal.locator('[autocomplete="current-password"]:focus').waitFor();
    assert.equal(await field("username").inputValue(), "RailPilot");
    assert.equal(await field("current-password").inputValue(), "");
    await modal.getByText("Забыли пароль?").click();
    await modal.getByText("Продолжить", { exact: true }).click();
    await field("one-time-code").waitFor();
    await fits();
    await field("one-time-code").fill("AB123-ABC45");
    for (const input of await field("new-password").all()) await input.fill("new-test-password");
    await modal.getByText("Сохранить новый пароль").click();
    await modal.locator('[autocomplete="current-password"]:focus').waitFor();
    assert.equal(await field("current-password").inputValue(), "");
    await page.keyboard.press("Escape");
    await page.locator(".register-link:focus").waitFor();

    await registration.click();
    await field("username").fill("RailPilot");
    await field("new-password").fill("offline-test-only");
    await modal.getByRole("checkbox").check();
    await modal.getByText("Продолжить в Telegram").click();
    await modal.getByRole("img", { name: "QR-код подтверждения регистрации" }).waitFor();
    await fits();
    assert.equal(await page.evaluate(() => window.flow.enrollments), 0);
    await page.evaluate(() => { window.flow.registered = true; });
    await modal.getByRole("img", { name: "QR-код подтверждения устройства" }).waitFor();
    await modal.locator(".telegram-prompt button:focus").waitFor();
    await fits();
    assert.equal(await play.innerText(), "Войти");
    await page.evaluate(() => { window.flow.trusted = true; });
    await play.filter({ hasText: "Играть" }).waitFor();
    assert.deepEqual(await page.evaluate(() => window.flow), {
      registered: true, trusted: true, registrations: 1, enrollments: 1, launches: 0,
    });
    assert.deepEqual(failures, []);
    console.log("Launcher onboarding passed at 980×700. Recovery, rules, both confirmations and Play checked offline.");
  } finally { await browser.close(); }
}

checkLauncherOnboarding().catch(error => { console.error(error); process.exitCode = 1; });
