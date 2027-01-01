# RE:CREATED Companion

Open the Telegram bot and tap **Приложение**. The app sends Telegram initData
to the backend for verification. Start registration on recreated.ru or in the
Windows launcher. The Mini App does not ask for a password.

The app uses the launcher's local Minecraft typeface and warm color palette.
On phones, the four main tabs sit at the bottom. From 860 px they move to the
left. Home shows the player, server capacity and three recent posts. Search
the online list by player name, or filter news by text and release version.
The app loads a post's media only when the reader opens it.

Players can view
reports, manage trusted devices and notifications, and open **Мои города**
to see their city map, residents and announcements. Players without a city
can apply to join one. Engineers can inspect projects, treasurers can inspect
the treasury and administrators can inspect both in **Рабочий кабинет**.

**Кабинет мэра** opens from the owner's city card or a bot link such as
`/companion/?mayor=mine`. Links may also specify a city UUID, section and
item UUID. The backend checks membership and role. City changes require
fresh server data even when the owner is offline. The client sends each
decision once, polls its status by request UUID and shows outcomes in the
journal. If confirmation is missing, check the journal before retrying.

## Local development

Node 24 (or supported Node 22.12+) required by test tooling.

```powershell
npm ci
npm test -- --maxWorkers=1
npm run build
npm run dev
```

At `http://127.0.0.1:1430/companion/` a browser without Telegram initData shows
the launch instructions. For a dashboard preview with sample data, run

```powershell
$env:VITE_MINI_APP_DEMO='true'
npm run dev
```

Demo is gated by `import.meta.env.DEV`; a production build cannot enable it.
Never put bot tokens/proofs in VITE variables. The development proxy sends `/api`
to local `127.0.0.1:8080`; use a local Backend with its own test bot for real auth.

## Deployment

Serve `dist/` under `/companion/` on the existing HTTPS origin and proxy
`/api/mini-app/` to the backend on that origin. The build does not deploy.
