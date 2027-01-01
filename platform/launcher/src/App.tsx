import { OpeningCelebration } from "./components/OpeningCelebration";
import { MilitaryPreview } from "./components/MilitaryPreview";
import { useSocial, type Tab } from "./components/SocialPanel";
import { PlayersPage } from "./components/PlayersPage";
import { CitiesPage } from "./components/CitiesPage";
import { cityId, cityName, type CityRef } from "./services/cityInvites";
import { FriendStrip } from "./components/FriendStrip";
import { ChatDrafts } from "./components/CommunityChat";
import { QuickSearch, SearchButton } from "./components/QuickSearch";
import { WelcomeIntro } from "./components/WelcomeIntro";
import { CommunityIcon } from "./components/CommunityIcon";
import { TelemetrySurvey } from "./components/TelemetrySurvey";
import {CommunityLinks} from './components/CommunityLinks';
import './profile-readable.css';
import { readLook } from "./services/profileLook";
import { useGameJob, type GameAction } from "./services/useGameJob";
import { useStarterRoute } from "./services/starterRoute";
import { StarterHint, StarterTicket, StarterTicketDialog } from "./components/StarterTicket";
import { LaunchBar } from "./components/LaunchBar";
import {roleLabel,playtime} from "./services/profileGateway";
import {usePlayerProfile} from "./services/usePlayerProfile";
import {PlayerAvatar} from "./components/PlayerAvatar";
import { WindowControls } from "./components/WindowControls";
import { LauncherUpdate } from "./LauncherUpdate";
import { isTauri } from "@tauri-apps/api/core";
import { useEffect, useLayoutEffect, useState, useRef } from "react";
import cityArt from "./assets/community-city.svg";
import winterArt from "./assets/winter-city.svg";
import { useNewYear } from "./services/useNewYear";
import "./game.css";
import "./profile-update.css";
import { AboutPage } from "./components/AboutPage";
import { BrandMark } from "./components/BrandMark";
import { EditProfileModal } from "./components/EditProfileModal";
import { NewsRail } from "./components/NewsRail";
import { NewsPage } from "./components/NewsPage";
import { ChangelogModal } from "./components/ChangelogModal";
import { GameUpdatePanel } from "./components/GameUpdatePanel";
import { getNews, markReleaseSeen, type NewsPost } from "./services/newsGateway";
import "./news-update.css";
import { CompanionProfile } from "./components/CompanionProfile";
import { BanNotice } from "./components/BanNotice";
import { showServerRules } from "./services/rules";
import { LoginModal } from "./components/LoginModal";
import { RegisterModal } from "./components/RegisterModal";
import { ServerCard } from "./components/ServerCard";
import { SettingsPanel } from "./components/SettingsPanel";

import { useServerStatus } from "./services/useServerStatus";
import { useTrayNotices } from "./services/useTrayNotices";
import { authGateway } from "./services/authGateway";
import type { DeviceEnrollment } from "./services/deviceGateway";

import { gameGateway } from "./services/gameGateway";

const pages = [
  { id: "home", title: "Главная", icon: "home" },
  { id: "news", title: "Новости", icon: "notifications" },
  { id: "profile", title: "Профиль", icon: "profile" },
  { id: "players", title: "Игроки", icon: "friends" },
  { id: "cities", title: "Города", icon: "city" },
  { id: "about", title: "О сервере", icon: "statistics" },
] as const;
type Page = typeof pages[number]["id"];

export default function App() {
  const greeting = useNewYear();
  const { status: server, checking, refresh } = useServerStatus();
  const [loginName, setLoginName] = useState("");
  const [loginDevice, setLoginDevice] = useState<DeviceEnrollment>();
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [searchOpen, setSearchOpen] = useState(false);
  const [welcomeOpen, setWelcomeOpen] = useState(false);
  const [loginOpen, setLoginOpen] = useState(false);
  useEffect(() => {
    if (!loginOpen) { setLoginDevice(undefined); setLoginName(""); }
  }, [loginOpen]);
  const [accountName, setAccountName] = useState<string | null>(() => authGateway.getSessionUsername());
  const [restoring, setRestoring] = useState(() => !accountName && "__TAURI_INTERNALS__" in window);
  const [restoreFailed, setRestoreFailed] = useState(false);
  const restore = useRef<ReturnType<typeof authGateway.restore> | null>(null);
  const repairAfterLogin = useRef(false);
  const [signingOut, setSigningOut] = useState(false);
  const sessionMessage = restoring ? "Входим в аккаунт…" : signingOut ? "Выходим из аккаунта…" : "";
  const authenticated = accountName !== null;
  const owner = authenticated ? authGateway.getPlatformUserId() ?? "" : "";
  const { result: official, error: profileError, busy: refreshing, retry } = usePlayerProfile(owner);
  const firstVisit = !!owner && official?.profile.minecraftUuid === null;
  const ticket = useStarterRoute(firstVisit ? owner : "", official?.profile.starterRoute);
  const [pickedCity, pickCity] = useState<{ owner: string; city: CityRef | null }>();
  const [guestCity, setGuestCity] = useState<string>();
  const registrationCity = official?.profile.starterCity;
  const registrationName = official?.profile.starterCityName;
  const invitation = pickedCity?.owner === owner ? pickedCity.city
    : cityId(registrationCity) && cityName(registrationName) ? { id: registrationCity, name: registrationName } : null;
  const inviteCity = firstVisit || (!official && !!owner && pickedCity?.owner === owner) ? invitation?.id : undefined;
  const [ticketFor, setTicketFor] = useState("");
  const ticketOpen = firstVisit && ticketFor === owner;
  const [logoutError, setLogoutError] = useState("");
  const [page, setPage] = useState<Page>("home");
  const [playersStart, setPlayersStart] = useState<{ tab: Tab; peer?: string; visit: number }>({tab: "online", visit: 0});
  const currentPage = pages.find(item => item.id === page)!;
  const scrollPositions = useRef<Partial<Record<Page, number>>>({});
  function navigate(next: Page, target?: { tab: Tab; peer?: string }) {
    const main = document.querySelector("main");
    scrollPositions.current[page] = main?.scrollTop ?? 0;
    if (next === "players" && (target || page !== next)) {
      setPlayersStart(previous => ({ tab: target?.tab ?? "online", peer: target?.peer, visit: previous.visit + 1 }));
      if (target) scrollPositions.current.players = 0;
    }
    setPage(next);
    requestAnimationFrame(() => { if (main) main.scrollTop = scrollPositions.current[next] ?? 0; });
  }
  function openPlayers(tab: Tab, peer?: string) {
    navigate("players", { tab, peer });
  }
  useLayoutEffect(() => {
    function restoreAppearance() {
      let minimal = false, colour = "#b58b60";
      try {
        const account = authGateway.getPlatformUserId();
        const value = readLook(accountName && account ? account : "");
        const motion = localStorage.getItem("recreated.motion");
        minimal = motion === null ? value.minimal === true : motion === "minimal";
        colour = value.colour;
      } catch { /* Storage is optional. */ }
      document.documentElement.dataset.motion = minimal ? "minimal" : "normal";
      document.documentElement.style.setProperty("--profile-accent", colour);
    }
    restoreAppearance();
    window.addEventListener("profile-appearance", restoreAppearance);
    return () => window.removeEventListener("profile-appearance", restoreAppearance);
  }, [accountName, owner]);
  const [registerOpen, setRegisterOpen] = useState(false);
  const [editProfileOpen, setEditProfileOpen] = useState(false);
  const { game, update, lastAction, run } = useGameJob();
  const [launcherUpdateRequired, setLauncherUpdateRequired] = useState(false);
  const [launcherChecking, setLauncherChecking] = useState(isTauri);
  const [pendingPlay, setPendingPlay] = useState<{ owner: string; until: number }>();
  const gameBusy = game.state === "STARTING" || game.state === "RUNNING";
  const [news, setNews] = useState<NewsPost[]>([]);
  const [newsLoading, setNewsLoading] = useState(true);
  const [newsError, setNewsError] = useState("");
  const [newsAttempt, setNewsAttempt] = useState(0);
  const [changelog, setChangelog] = useState<NewsPost | null>(null);
  const [updateOpen, setUpdateOpen] = useState(false);
  useEffect(() => {
    let active = true;
    setNewsLoading(true); setNewsError("");
    void getNews().then(posts => {
      if (active) { setNews(posts);  }
    }).catch(() => { if (active) setNewsError("Не удалось загрузить новости. Проверьте подключение и попробуйте ещё раз."); })
      .finally(() => { if (active) setNewsLoading(false); });
    return () => { active = false; };
  }, [newsAttempt]);

  useEffect(() => {
    if (!restoring) return;
    let active = true;
    // Rust serializes device transitions. Do not start a second restore on effect replay.
    restore.current ??= authGateway.restore();
    void restore.current.then(account => {
      if (active && account) {
        handleAuthenticated(account.username);
        setWelcomeOpen(true);
      }
    }).catch(() => {
      if (active) setRestoreFailed(true);
    }).finally(() => {
      if (active) { restore.current = null; setRestoring(false); }
    });
    return () => { active = false; };
  }, [restoring]);

  function handlePlay(action: GameAction) {
    if (sessionMessage || pendingPlay) return;
    if (!authenticated) {
      repairAfterLogin.current = action === "check";
      setUpdateOpen(false);
      setLoginOpen(true);
      return;
    }
    if (action === "launch" && (launcherUpdateRequired || launcherChecking)) return;
    // Let a fast Play click use the initial profile already in flight. No extra request.
    if (action === "launch" && owner && !official && refreshing && !profileError && !gameBusy) {
      setPendingPlay({ owner, until: performance.now() + 1200 });
      return;
    }
    void run(action, ticket.route, inviteCity);
  }

  useEffect(() => {
    if (!pendingPlay) return;
    if (pendingPlay.owner !== owner || sessionMessage || gameBusy || launcherChecking || launcherUpdateRequired) {
      setPendingPlay(undefined);
      return;
    }
    const start = () => {
      setPendingPlay(undefined);
      if (authGateway.getPlatformUserId() === pendingPlay.owner) void run("launch", ticket.route, inviteCity);
    };
    const remaining = pendingPlay.until - performance.now();
    if (official || profileError || remaining <= 0) {
      start();
      return;
    }
    // A slow or unreachable profile service must never hold up the game indefinitely.
    const timer = window.setTimeout(start, remaining);
    return () => window.clearTimeout(timer);
  }, [pendingPlay, owner, sessionMessage, gameBusy, launcherChecking, launcherUpdateRequired, official, profileError, ticket.route, inviteCity, run]);

  async function handleLogout() {
    if (signingOut) return;
    setSigningOut(true);
    setLogoutError("");
    try {
      await gameGateway.logout();
    } catch {
      setSigningOut(false);
      setLogoutError("Не удалось выйти из игры. Попробуйте ещё раз.");
      return;
    }
    try { await authGateway.logout(); }
    catch { setLogoutError("Вы вышли из лаунчера. Проверьте, отключён ли этот компьютер в Telegram → Аккаунт → Устройства."); }
    finally {
      setEditProfileOpen(false); setWelcomeOpen(false); setLoginName("");
      setAccountName(null); setSigningOut(false); navigate("profile");
    }
  }

  function handleAuthenticated(username: string) {
    setAccountName(username);
    setRestoreFailed(false);
    setLogoutError("");
    setLoginOpen(false);
    setRegisterOpen(false);
    if (repairAfterLogin.current) {
      repairAfterLogin.current = false;
      setUpdateOpen(true);
    }
  }

  function closeAccountDialogs() {
    repairAfterLogin.current = false;
    setLoginOpen(false);
    setRegisterOpen(false);
  }


  const character = official?.profile;
  const social = useSocial(character?.minecraftUuid ? owner : "");
  const myCities = character?.cityState === "CURRENT"
    ? [character.city, ...(character.cities ?? []).map(city => city.name)].filter(Boolean) : [];
  useTrayNotices(character?.minecraftUuid ? owner : "", server.state, social.snapshot?.contacts,
    lastAction === "check" ? update : undefined);
  const name = character?.username || accountName || "Гость";
  const pending = profileError ? "Нет данных" : "Загрузка…";
  const activeProfile = {
    id: accountName ?? "",
    verified: authenticated && profileError !== "denied",
    subtitle: accountName ?? "",
    role: character?.role ? roleLabel(character.role) : "Без городской роли",
    joinedAt: character ? new Date(character.registeredAt).toLocaleDateString("ru-RU") : pending,
    playtime: character ? playtime(character.playTicks) : pending,
    displayName: name,
    initials: name.slice(0, 2).toUpperCase(),
    accountId: owner,
    city: !character ? pending : !character.minecraftUuid ? "Ожидает первого входа"
      : character.cityState === "UNKNOWN" ? "Ожидаем данные города"
      : character.city || (character.cityState === "STALE" ? "Город не подтверждён" : "Без города"),
    skinData: official?.skinData,
  };

  return (
    <div className="app-shell companion-shell" data-season={greeting ? "new-year" : undefined}
      style={{ "--hero-image": `url(${greeting ? winterArt : cityArt})` } as React.CSSProperties}>
      {welcomeOpen && accountName && <WelcomeIntro username={official?.profile.username ?? accountName}
        skin={official?.skinData} onDismiss={setWelcomeOpen} />}
      <aside className="companion-sidebar">
        <div className="launcher-brand" data-tauri-drag-region><BrandMark />RE:CREATED</div>
        <button className="companion-account" disabled={!!sessionMessage}
          onClick={() => authenticated ? navigate("profile") : setLoginOpen(true)}>
          <span className="companion-account__avatar">
            {authenticated ? <PlayerAvatar skin={activeProfile.skinData} initials={activeProfile.initials}/> : <CommunityIcon name="profile"/>}
          </span>
          <span><strong title={activeProfile.displayName}>{activeProfile.displayName}</strong>
            <small title={authenticated ? activeProfile.city : undefined}>{authenticated ? activeProfile.city : "Войти"}</small>
          </span>
          <CommunityIcon name="next"/>
        </button>
        <nav aria-label="Основная навигация">
          {pages.map(({ id, title, icon }) => (
            <button key={id} aria-label={id === "home" ? "Главная страница" : undefined}
              aria-current={page === id ? "page" : undefined} onClick={() => navigate(id)}>
              <CommunityIcon name={icon}/><span>{title}</span>
              {id === "players" && social.unread > 0 && <b className="social-count">{social.unread}</b>}
            </button>
          ))}
          <button type="button" aria-haspopup="dialog" onClick={showServerRules}>
            <CommunityIcon name="projects"/><span>Правила</span>
          </button>
        </nav>
        <div className="companion-sidebar__bottom">
          <span className="companion-sidebar__caption">Сообщество</span><CommunityLinks/>
          <button className="companion-settings" onClick={()=>setSettingsOpen(true)}><CommunityIcon name="settings"/><span>Настройки</span></button>
        </div>
      </aside>
      <header className="titlebar" data-tauri-drag-region>
        <div className="companion-breadcrumb" data-tauri-drag-region>
          <CommunityIcon name={currentPage.icon}/>{currentPage.title}
        </div>
        <SearchButton onOpen={() => setSearchOpen(true)}/>
        <WindowControls />
      </header>

      {searchOpen && <QuickSearch pages={pages.map(({id, icon, title}) => ({
          icon, title, keywords: id === "players" ? "онлайн" : id === "cities" ? "приглашения набор открытка" : undefined,
          open: () => id === "players" ? openPlayers("online") : navigate(id),
        }))}
        onSettings={() => setSettingsOpen(true)} onPlayers={openPlayers}
        social={character?.minecraftUuid && !sessionMessage ? social : undefined}
        posts={news} onPost={setChangelog} onClose={() => setSearchOpen(false)}/>}

      <main className={`companion-main ${page !== "home" ? "main--inner" : ""}`}>
        <ChatDrafts key={`drafts-${owner}`}>
        <div className="page-transition" key={page}>
        {restoreFailed && !sessionMessage && <div className="session-notice" role="alert">
          <span>Не удалось войти автоматически.</span>
          <button className="text-button" onClick={() => setLoginOpen(true)}>Войти вручную</button>
          <button className="text-button" aria-label="Скрыть сообщение о входе" onClick={() => setRestoreFailed(false)}>Скрыть</button>
        </div>}
        {page === "home" ? <>
        <div className="world-home">
          {!sessionMessage && <BanNotice expiresAt={character?.banExpiresAt} stale={!!profileError}/>}
          <MilitaryPreview>
            <section className="world-cover">
              {greeting && <div className="winter-snow" aria-hidden="true"/>}
              <div className="world-cover__copy">
                {greeting ? (
                  <h1 className="winter-greeting">
                    {greeting}{authenticated ? <>, <span style={{ "--letters": name.length + 1 } as React.CSSProperties}>{name}!</span></> : "!"}
                  </h1>
                ) : <h1>RE:CREATED</h1>}
                {!authenticated ? <p>Постройте город с друзьями и пустите поезд к соседям.</p>
                  : firstVisit ? <StarterHint route={ticket.route}/>
                  : !greeting && <p>Стройте города, соединяйте их железными дорогами и развивайте производство.</p>}
                {server.state === "online" && <OpeningCelebration />}
              </div>
            </section>
          </MilitaryPreview>
          <div className="world-overview">
            <ServerCard status={server} checking={checking} onRefresh={refresh}
              onPlayers={authenticated && !sessionMessage ? () => openPlayers("online") : undefined}/>
            {firstVisit ? <StarterTicket route={ticket.route} temporary={ticket.temporary}
              disabled={gameBusy || !!sessionMessage} onOpen={() => setTicketFor(owner)}/>
              : authenticated ? <button className="world-identity" onClick={() => navigate("profile")}>
              <CommunityIcon name="statistics"/>
              <span><strong>Мой профиль</strong><small>Время в игре · {activeProfile.playtime}</small></span>
              <CommunityIcon name="next"/>
            </button> : <section className="world-guest">
              <CommunityIcon name="representative"/>
              <div><strong>Впервые здесь?</strong><p>Нужен Telegram</p></div>
              <button className="register-link" disabled={restoring} onClick={() => setRegisterOpen(true)}>
                Создать аккаунт
              </button>
            </section>}
          </div>
          {firstVisit && (invitation || (pickedCity?.owner !== owner && cityId(registrationCity))) &&
            <button type="button" className="city-invite-home" onClick={() => {
              scrollPositions.current.cities = 0;
              navigate("cities");
            }}>
              <CommunityIcon name="city"/>
              <span>{invitation ? <>{pickedCity?.owner === owner ? "Выбрано для игры" : "Выбрано на сайте"} · <strong>{invitation.name}</strong></> : "Приглашения от городов"}</span>
              <span>Посмотреть</span><CommunityIcon name="next"/>
            </button>}
          {!sessionMessage && <FriendStrip social={social} onPlayers={openPlayers}/>}
        </div>
        <NewsRail items={news} loading={newsLoading} error={newsError} onOpenPost={setChangelog}
            onOpenNews={() => navigate("news")} onRetry={() => setNewsAttempt(n => n + 1)}/>
        </> : page === "news" ? <NewsPage items={news} loading={newsLoading} error={newsError} onRetry={() => setNewsAttempt(n => n + 1)} onBack={() => navigate("home")} /> : page==="profile" ? <>
          {logoutError && <p role="alert">{logoutError}</p>}
          {sessionMessage ? <p role="status">{sessionMessage}</p> : authenticated ? <CompanionProfile key={owner} profile={activeProfile} serverProfile={character}
            error={profileError} refreshing={refreshing} onRefresh={retry}
            onEdit={() => setEditProfileOpen(true)} onLogout={() => void handleLogout()}/>
            : <section className="companion-guest"><CommunityIcon name="profile"/><h2>Личный кабинет</h2>
              <p>Войдите, чтобы увидеть своего персонажа, города и игровую статистику.</p>
              <button onClick={() => setLoginOpen(true)}>Войти в аккаунт</button></section>}
        </> : page === "cities" ? sessionMessage ? <p role="status">{sessionMessage}</p> :
          <CitiesPage key={owner} authenticated={authenticated} player={name}
            selected={inviteCity} guestCity={guestCity} onLogin={id => { setGuestCity(id); setLoginOpen(true); }}
            onPick={city => pickCity({ owner, city })}/>
          : page==="players" ? sessionMessage ? <p role="status">{sessionMessage}</p> :
          <PlayersPage key={`${owner}:${playersStart.visit}`} social={social} self={character?.minecraftUuid}
            initialTab={playersStart.tab} initialPeer={playersStart.peer} myCities={myCities}
            authenticated={authenticated} login={()=>setLoginOpen(true)} /> : <AboutPage onBack={() => navigate("home")} />}
        </div>
        </ChatDrafts>
      </main>
      {ticketOpen && <StarterTicketDialog name={name} route={ticket.route}
        onChoose={route => { ticket.choose(route); setTicketFor(""); }} onClose={() => setTicketFor("")}/>}
      {updateOpen && <GameUpdatePanel progress={update} game={game}
        onCheck={authenticated && !sessionMessage ? () => handlePlay("check") : undefined}
        retryLaunch={lastAction === "launch" && !launcherUpdateRequired && !launcherChecking}
        onRetry={() => handlePlay(launcherUpdateRequired || launcherChecking ? "check" : lastAction)} onClose={() => setUpdateOpen(false)} />}
      <ChangelogModal post={changelog} onClose={() => { if (changelog?.releaseVersion) markReleaseSeen(changelog.id); setChangelog(null); }} />
      <LaunchBar authenticated={authenticated} game={game} update={update} required={launcherUpdateRequired}
        checkingLauncher={launcherChecking} sessionMessage={sessionMessage || (pendingPlay ? "Готовим игру…" : "")}
        lastAction={lastAction} onAction={handlePlay} onDetails={() => setUpdateOpen(true)}>
        <LauncherUpdate onRequired={setLauncherUpdateRequired} onChecking={setLauncherChecking}/>
      </LaunchBar>

      <LoginModal
        open={loginOpen} initialUsername={loginName} initialEnrollment={loginDevice}
        onClose={closeAccountDialogs}
        onSuccess={() => { const username = authGateway.getSessionUsername(); if (username) handleAuthenticated(username); }}
        onRegister={() => { setLoginOpen(false); setRegisterOpen(true); }}
      />
      <RegisterModal
        open={registerOpen}
        onClose={closeAccountDialogs}
        onLogin={username => {
          setLoginName(typeof username === "string" ? username.trim() : "");
          setRegisterOpen(false);
          setLoginOpen(true);
        }}
        onSuccess={(username, device) => {
          setLoginName(username); setLoginDevice(device); setRegisterOpen(false); setLoginOpen(true);
        }}
      />
      <EditProfileModal key={owner} open={editProfileOpen && authenticated} account={owner}
        onClose={() => setEditProfileOpen(false)}/>
      <TelemetrySurvey key={`survey-${owner}`} enabled={authenticated && !sessionMessage && !welcomeOpen &&
        !settingsOpen && !searchOpen && !ticketOpen && !updateOpen && !changelog && !editProfileOpen && !gameBusy}/>
      <SettingsPanel open={settingsOpen} onClose={() => setSettingsOpen(false)} busy={!!sessionMessage || gameBusy} onRepair={()=>{
        setSettingsOpen(false);
        if (authenticated) setUpdateOpen(true);
        handlePlay("check");
      }}/>
    </div>
  );
}
