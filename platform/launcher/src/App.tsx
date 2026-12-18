import { OpeningCelebration } from "./components/OpeningCelebration";
import { MilitaryPreview } from "./components/MilitaryPreview";
import { useSocial } from "./components/SocialPanel";
import { PlayersPage } from "./components/PlayersPage";
import { WelcomeIntro } from "./components/WelcomeIntro";
import { CommunityIcon } from "./components/CommunityIcon";
import { TelemetrySurvey } from "./components/TelemetrySurvey";
import {CommunityLinks} from './components/CommunityLinks';
import './profile-readable.css';
import { readLook } from "./services/profileLook";
import { useGameJob, type GameAction } from "./services/useGameJob";
import { LaunchBar } from "./components/LaunchBar";
import {roleLabel,playtime} from "./services/profileGateway";
import {usePlayerProfile} from "./services/usePlayerProfile";
import {PlayerAvatar} from "./components/PlayerAvatar";
import { ArrowUpRight, Users, UserRound } from "lucide-react";
import { WindowControls } from "./components/WindowControls";
import { LauncherUpdate } from "./LauncherUpdate";
import { isTauri } from "@tauri-apps/api/core";
import { useEffect, useLayoutEffect, useState, useRef } from "react";
import cityArt from "./assets/industrial-city.jpg";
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
import { LoginModal } from "./components/LoginModal";
import { RegisterModal } from "./components/RegisterModal";
import { ServerCard } from "./components/ServerCard";
import { SettingsPanel } from "./components/SettingsPanel";

import { useServerStatus } from "./services/useServerStatus";
import { useTrayNotices } from "./services/useTrayNotices";
import { authGateway } from "./services/authGateway";

import { gameGateway } from "./services/gameGateway";

type Page = "home" | "news" | "profile" | "players" | "about";

export default function App() {
  const { status: server, checking, refresh } = useServerStatus();
  const [loginName, setLoginName] = useState("");
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [welcomeOpen, setWelcomeOpen] = useState(false);
  const [loginOpen, setLoginOpen] = useState(false);
  const [accountName, setAccountName] = useState<string | null>(() => authGateway.getSessionUsername());
  const [restoring, setRestoring] = useState(() => !accountName && "__TAURI_INTERNALS__" in window);
  const restore = useRef<ReturnType<typeof authGateway.restore> | null>(null);
  const [signingOut, setSigningOut] = useState(false);
  const sessionMessage = restoring ? "Входим в аккаунт…" : signingOut ? "Выходим из аккаунта…" : "";
  const authenticated = accountName !== null;
  const owner = authenticated ? authGateway.getPlatformUserId() ?? "" : "";
  const { result: official, error: profileError, busy: refreshing, retry } = usePlayerProfile(owner);
  const [logoutError, setLogoutError] = useState("");
  const [page, setPage] = useState<Page>("home");
  const scrollPositions = useRef<Partial<Record<Page, number>>>({});
  function navigate(next: Page) {
    const main = document.querySelector("main");
    scrollPositions.current[page] = main?.scrollTop ?? 0;
    setPage(next);
    requestAnimationFrame(() => { if (main) main.scrollTop = scrollPositions.current[next] ?? 0; });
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
      if (active) setLogoutError("Не удалось войти автоматически. Проверьте подключение или войдите вручную.");
    }).finally(() => {
      if (active) { restore.current = null; setRestoring(false); }
    });
    return () => { active = false; };
  }, [restoring]);

  function handlePlay(action: GameAction) {
    if (sessionMessage) return;
    if (!authenticated) {
      setUpdateOpen(false);
      setLoginOpen(true);
      return;
    }
    if (action === "launch" && (launcherUpdateRequired || launcherChecking)) return;
    void run(action);
  }

  async function handleLogout() {
    if (signingOut) return;
    setSigningOut(true);
    setLogoutError("");
    try {
      await gameGateway.logout();
    } catch {
      setSigningOut(false);
      setLogoutError("Не удалось завершить игровую сессию. Повторите выход.");
      return;
    }
    try { await authGateway.logout(); }
    catch { setLogoutError("Вы вышли локально. Проверьте доверенные устройства в Telegram."); }
    finally {
      setEditProfileOpen(false); setWelcomeOpen(false); setLoginName("");
      setAccountName(null); setSigningOut(false); navigate("profile");
    }
  }

  function handleAuthenticated(username: string) {
    setAccountName(username);
    setLogoutError("");
    setLoginOpen(false);
    setRegisterOpen(false);
  }


  const character = official?.profile;
  const social = useSocial(character?.minecraftUuid ? owner : "");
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
    <div className="app-shell companion-shell" style={{ "--hero-image": `url(${cityArt})` } as React.CSSProperties}>
      {welcomeOpen && accountName && <WelcomeIntro username={official?.profile.username ?? accountName}
        skin={official?.skinData} onDismiss={setWelcomeOpen} />}
      <aside className="companion-sidebar">
        <BrandMark />

        <nav aria-label="Основная навигация" style={{ "--active-row": ["home", "news", "profile", "players", "about"].indexOf(page) } as React.CSSProperties}>
          <button aria-label="Главная страница" aria-current={page==="home"?"page":undefined} className={page==="home"?"is-active":""} onClick={()=>navigate("home")}><CommunityIcon name="home"/><span>Главная</span></button>
          <button aria-current={page==="news"?"page":undefined} className={page==="news"?"is-active":""} onClick={()=>navigate("news")}><CommunityIcon name="notifications"/><span>Новости</span></button>
          <button aria-current={page==="profile"?"page":undefined} className={page==="profile"?"is-active":""} onClick={()=>navigate("profile")}><CommunityIcon name="profile"/><span>Профиль</span></button>
          <button aria-current={page==="players"?"page":undefined} className={page==="players"?"is-active":""} onClick={()=>navigate("players")}><Users size={20}/><span>Игроки</span>{social.unread>0 && <b className="social-count">{social.unread}</b>}</button>
          <button aria-current={page==="about"?"page":undefined} className={page==="about"?"is-active":""} onClick={()=>navigate("about")}><CommunityIcon name="city"/><span>О сервере</span></button>
        </nav>
        <div className="companion-sidebar__bottom">
          <span className="companion-sidebar__caption">Сообщество</span><CommunityLinks/>
          <button className="companion-settings" onClick={()=>setSettingsOpen(true)}><CommunityIcon name="settings"/><span>Настройки</span></button>
          {authenticated && <button className="companion-account" onClick={()=>authenticated?navigate("profile"):setLoginOpen(true)}>
            <span className="companion-account__avatar">{authenticated?<PlayerAvatar skin={activeProfile.skinData} initials={activeProfile.initials}/>:<UserRound size={23}/>}</span>
            <span><strong>{authenticated?activeProfile.displayName:"Войти в аккаунт"}</strong><small>{authenticated?"Профиль RE:CREATED":"Для запуска игры"}</small></span>
          </button>}
        </div>
      </aside>
      <header className="titlebar" data-tauri-drag-region>
        <div className="companion-breadcrumb"><span>RE:CREATED /</span><strong>{({home:"Главная",news:"Новости",profile:"Профиль",players:"Игроки",about:"О сервере"})[page]}</strong></div>
        <WindowControls />
      </header>


      <main className={`companion-main ${page !== "home" ? "main--inner" : ""}`}>
        <div className="page-transition" key={page}>
        {page === "home" ? <>
        <div className="world-home">
          <MilitaryPreview>
            <section className="world-cover">
              <div className="world-cover__copy">
                <span>Minecraft 1.21.1 <i aria-hidden="true"/> Create</span>
                <h1>RE:CREATED</h1>
                {server.state === "online" ? <OpeningCelebration /> : <p>Стройте города, соединяйте их железными дорогами и развивайте производство.</p>}
              </div>
            </section>
          </MilitaryPreview>
          <div className="world-overview">
            <ServerCard status={server} checking={checking} onRefresh={refresh}/>
            {authenticated ? <button className="world-identity" onClick={() => navigate("profile")}>
              <PlayerAvatar skin={activeProfile.skinData} initials={activeProfile.initials}/>
              <span><strong>{activeProfile.displayName}</strong><small>{activeProfile.city}</small></span>
              <ArrowUpRight size={17} aria-hidden="true"/>
            </button> : <section className="world-guest">
              <strong>Первый раз здесь?</strong>
              <p>Для регистрации понадобится Telegram.</p>
              <button className="text-button register-link" disabled={restoring} onClick={() => setRegisterOpen(true)}>
                Создать аккаунт <ArrowUpRight size={16} aria-hidden="true"/>
              </button>
            </section>}
          </div>
        </div>
        <NewsRail items={news} loading={newsLoading} error={newsError} onOpenPost={setChangelog}
            onOpenNews={() => navigate("news")} onRetry={() => setNewsAttempt(n => n + 1)}/>
        </> : page === "news" ? <NewsPage items={news} loading={newsLoading} error={newsError} onRetry={() => setNewsAttempt(n => n + 1)} onBack={() => navigate("home")} /> : page==="profile" ? <>
          {logoutError && <p role="alert">{logoutError}</p>}
          {sessionMessage ? <p role="status">{sessionMessage}</p> : authenticated ? <CompanionProfile key={owner} profile={activeProfile} serverProfile={character}
            error={profileError} refreshing={refreshing} onRefresh={retry}
            onEdit={() => setEditProfileOpen(true)} onLogout={() => void handleLogout()}/>
            : <section className="companion-guest"><UserRound size={32}/><h2>Личный кабинет</h2>
              <p>Войдите, чтобы увидеть своего персонажа, города и игровую статистику.</p>
              <button onClick={() => setLoginOpen(true)}>Войти в аккаунт</button></section>}
        </> : page==="players" ? sessionMessage ? <p role="status">{sessionMessage}</p> : <PlayersPage social={social} self={character?.minecraftUuid} key={owner} authenticated={authenticated} login={()=>setLoginOpen(true)} /> : <AboutPage onBack={() => navigate("home")} />}
        </div>
      </main>
      {updateOpen && <GameUpdatePanel progress={update} game={game}
        onCheck={authenticated && !sessionMessage ? () => handlePlay("check") : undefined}
        retryLaunch={lastAction === "launch" && !launcherUpdateRequired && !launcherChecking}
        onRetry={() => handlePlay(launcherUpdateRequired || launcherChecking ? "check" : lastAction)} onClose={() => setUpdateOpen(false)} />}
      <ChangelogModal post={changelog} onClose={() => { if (changelog?.releaseVersion) markReleaseSeen(changelog.id); setChangelog(null); }} />
      <LaunchBar authenticated={authenticated} game={game} update={update} required={launcherUpdateRequired}
        checkingLauncher={launcherChecking} sessionMessage={sessionMessage}
        lastAction={lastAction} onAction={handlePlay} onDetails={() => setUpdateOpen(true)}>
        <LauncherUpdate onRequired={setLauncherUpdateRequired} onChecking={setLauncherChecking}/>
      </LaunchBar>

      <LoginModal
        open={loginOpen} initialUsername={loginName}
        onClose={() => setLoginOpen(false)}
        onSuccess={() => { const username = authGateway.getSessionUsername(); if (username) handleAuthenticated(username); }}
        onRegister={() => { setLoginOpen(false); setRegisterOpen(true); }}
      />
      <RegisterModal
        open={registerOpen}
        onClose={() => setRegisterOpen(false)}
        onLogin={() => { setRegisterOpen(false); setLoginOpen(true); }}
        onSuccess={username => { setLoginName(username); setRegisterOpen(false); setLoginOpen(true); }}
      />
      <EditProfileModal key={owner} open={editProfileOpen && authenticated} account={owner}
        onClose={() => setEditProfileOpen(false)}/>
      <TelemetrySurvey key={`survey-${owner}`} enabled={authenticated && !sessionMessage && !welcomeOpen &&
        !settingsOpen && !updateOpen && !changelog && !editProfileOpen && !gameBusy}/>
      <SettingsPanel open={settingsOpen} onClose={() => setSettingsOpen(false)} busy={!!sessionMessage || gameBusy} onRepair={()=>{
        setSettingsOpen(false);
        if (!authenticated) { setLoginOpen(true); return; }
        setUpdateOpen(true);
        handlePlay("check");
      }}/>
    </div>
  );
}
