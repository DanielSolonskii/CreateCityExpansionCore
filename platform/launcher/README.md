# RE:CREATED Launcher

Версия исходников указана в [package.json](package.json), [Cargo.toml](src-tauri/Cargo.toml)
и [конфигурации Tauri](src-tauri/tauri.conf.json). Версию опубликованного установщика определяет канал обновлений.

## Первый вход

1. Игрок создаёт аккаунт на [сайте](../website/README.md) или в лаунчере, принимает правила и подтверждает регистрацию в Telegram. Если ссылка не открылась, боту можно отправить короткий код.
2. После регистрации на сайте игрок скачивает лаунчер и входит с тем же логином. При регистрации в лаунчере переход к подтверждению компьютера происходит автоматически, если игрок подтвердил аккаунт за две минуты. После этого срока лаунчер попросит пароль ещё раз.
3. Игрок отдельно подтверждает компьютер в Telegram. Когда сервер подтвердит вход, появится кнопка «Играть». Первые шаги в игре открываются по F8.

Формы используют общие [правила](../website/public/server-rules.md). Vite включает текст в сборку. Для сборки нужен каталог `../website/public`, для чтения правил в установленном лаунчере подключение к сайту не требуется.

См. [статус сервера](STATUS.md), [настройки](docs/settings.md) и [архив проверки от 13 декабря](docs/review-2026-12-13.md).

<details>
<summary>Архив проверки от 04.11.2026</summary>

**Сверка состояния: 2026-11-04.** [Актуальный аудит CCEC/Cargo](../../docs/audit-2026-11-04/README.md) описывает интеграцию 1.0.2.15. Ранее датированные результаты проверок ниже сохраняют свою дату; новый игровой/production прогон ими не подтверждается.

Актуализировано 02.11.2026. Windows desktop launcher: React 19, TypeScript 5.7,
Vite 6, Tauri 2/Rust. `package.json`, `Cargo.toml`, `tauri.conf.json` согласованы
на **0.1.13**; это source version, не подтверждённый latest installer.
[STATE](../STATE.md) и [аудит](../../docs/audit-2026-11-02/PLATFORM_AUDIT_RU.md)
описывают эту вложенную копию; standalone CreateServerPlatform не проверялся.

**Native сборка snapshot заблокирована:** `cargo test --locked --offline`
подтвердил отсутствующие `social_links`, `presence`, `presence_ipc` и handler
несуществующей команды `settings::launcher_memory` в [lib.rs](src-tauri/src/lib.rs).
Из текущего checkout не подтверждено получение рабочего installer.

### Состояние ноябрьской копии

- Registration с alpha key, QR/коротким кодом и Telegram confirmation/polling.
- Trusted devices и восстановление через Windows Credential Manager.
- Native Game Session capability/ticket, TLS transport, запуск Java/NeoForge.
- Signed game manifest, SHA-256 repair/download managed files и config seeds.
- Отдельный signed launcher self-update с sequence/version/hash checks.
- Status/news/profile, persisted settings и telemetry adapters.

Исходники: [Rust](src-tauri/src/), [frontend gateways](src/services/),
[settings](docs/settings.md). `MockLauncherGateway` остаётся bootstrap display
snapshot; Play/status/news/profile используют отдельные adapters. Его fixture
build `0.4.2-alpha` не является current release. [Source README](docs/source-readme.md)
сохраняет provenance GUI, не mock-login инструкцию.

</details>

## Требования и проверка

Frontend требует Node.js/npm; точный `engines` в manifest не закреплён.
Node 24.21.0 выполнил release tests в аудите. Используйте `npm ci` с lockfile.
Native Windows требует Rust/Cargo, MSVC C++ Build Tools/Windows SDK и WebView2.
Точный MSRV не закреплён; dependencies фиксирует Cargo.lock. Default packaging
target — NSIS current-user. Credential store, Explorer и process helpers
ориентированы на Windows; macOS/Linux acceptance не подтверждена.

Из `platform/launcher`:

```powershell
npm ci
npm test
npm run test:release
npm run build
cargo test --manifest-path src-tauri/Cargo.toml --locked
```

`npm test` запускает тесты компонентов и сервисов, `npm run test:release` проверяет сценарии выпуска, `npm run build` проверяет типы и собирает интерфейс.

После сборки можно проверить первый вход в Chrome вместе с [проверкой сайта](../website/tests/landing.cjs). Обе проверки используют Playwright Core из временного каталога и перехватывают сетевые запросы. Для другого Chromium укажите путь к исполняемому файлу в `CHROME_PATH`.

```powershell
$qa = Join-Path $env:TEMP 'recreated-site-tests'
npm install --prefix $qa --no-save --no-package-lock --ignore-scripts playwright-core@1.66.0
$env:NODE_PATH = Join-Path $qa 'node_modules'
node scripts/onboarding.cjs
node ../website/tests/landing.cjs
```

Проверка лаунчера открывает интерфейс размером 980×700 с имитацией команд Tauri. Она проходит регистрацию, чтение правил, смену пароля и оба подтверждения до кнопки «Играть». Настоящее окно Tauri, получение сообщений в Telegram, запуск Minecraft и подключение к серверу проверяются отдельно.

### Проверки вспомогательных скриптов

```powershell
python -B -m unittest discover -s scripts -p test_release_workflow.py
```

Нужны Python 3/OpenSSL в PATH. На Windows client symlink tests пропускаются;
полный helper suite требует изолированного Linux staging. Test-команды не
публикуют release и не перезапускают сервер.

## Локальная разработка

После отдельного запуска dev backend:

```powershell
$env:VITE_ACCOUNT_API_BASE_URL = 'http://127.0.0.1:8080'
npm run dev -- --host 127.0.0.1
# Для запуска настольного приложения в отдельном сеансе вместо Vite
npm run tauri dev
```

Vite слушает 1420 и проксирует `/account-api` в указанный origin.
`VITE_ACCOUNT_API_BASE_URL` — public build-time origin: HTTPS или loopback HTTP,
без credentials/path/query/fragment. `.env.local` настраивает Vite, но не Rust:
native debug получает compile-time environment процесса. Browser UI не запускает
Minecraft и не заменяет native trusted-device flow.

[build.rs](src-tauri/build.rs) для **release** закрепляет следующие public
values и отклоняет несовпадающие overrides:

| Параметр | Значение |
| --- | --- |
| `VITE_ACCOUNT_API_BASE_URL` | `https://api.recreated.ru` |
| `RECREATED_GAME_TLS_HOST` | `api.recreated.ru` |
| `RECREATED_GAME_TLS_PORT` | `25565` |
| `RECREATED_GAME_SERVER_ID` | `recreated-alpha` |

Frontend Vite build требует согласованного public environment. Эти адреса
описывают код, не проверенную доступность сегодня. Native game debug требует
согласованных `RECREATED_GAME_*`, backend/CCEC/TLS; dev frontend не создаёт их.
Не помещайте bot/backend/game service secrets в VITE, bundle или repository.

## Данные и identity

Game/runtime/settings — `%LOCALAPPDATA%\Recreated`; alpha instance отделён от
мира сервера. Preferences — `launcher-settings.json`, device secret — Windows
Credential Manager с endpoint-scoped target. Self-updater имеет отдельный
`%LOCALAPPDATA%\RE-CREATED Launcher Updater`. Не удаляйте saves/config/logs ради
«чистой» сборки.

Backend выдаёт стабильный `cs…` join name и offline UUID отдельно от platform
username. Password login сам по себе не авторизует запуск: требуется trusted
device. Display preferences не меняют identity/город. Legacy username helper
не доказывает, что текущий flow передаёт platform username напрямую в Minecraft.

## Релизы — отдельная операция

Быстрый deploy текущего CCEC на сервер и в игровые каналы Windows/macOS: из корня `./Deploy.ps1`. Подготовка без публикации — `./Deploy.ps1 -DryRun`. Версия релиза и источники выбираются автоматически, подробности пишутся в лог; [инструкция и продолжение после сбоя](../docs/quick-deploy.md).

[Release.ps1](scripts/Release.ps1): `dry-run`, `server-deploy`, `publish`,
`server-rollback`. Обычный dry-run может читать live manifest/сервер по сети;
локальный вариант — `dry-run -Offline` с ранее проверенным signed `-Previous`.
`server-deploy` меняет server files и проверяет readiness, `publish` переключает
client channel, rollback требует отдельный backup contract.

Inputs `release-input/client` и `release-input/server` — локальные allowlisted
источники, не гарантированно включённые в checkout. Private signing key не
хранится в Git. Build/commit/push сами по себе ничего не развёртывают.
См. [controlled release](../docs/controlled-release-workflow.md),
[distribution](../docs/launcher-distribution.md),
[self-update](../docs/launcher-self-update.md).

## Защита обновления CCEC — 2026-11-04

`Release.ps1 dry-run/server-deploy` проверяет Economy/Cargo SavedData по metadata из фактического кандидатного CCEC JAR. Read-only `inspect-server.mjs` передаёт JAR в память Python через SSH stdin; production файлы не записываются. Deploy повторяет проверку после graceful final save до установки.

```text
python -B scripts/test_save_compatibility.py
python -B scripts/test_release_workflow.py
```

Новый набор: 12 regression tests PASS; прежний набор на Windows: 11 PASS / 8 Linux-only skips. Это не сборка installer и не live acceptance. При неподдерживаемом downgrade rollback останавливается; legacy JAR без metadata требует ручного восстановления.
