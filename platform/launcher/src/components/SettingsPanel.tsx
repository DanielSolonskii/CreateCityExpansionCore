import { Check, FolderOpen, HardDrive, X } from "lucide-react";
import { useEffect, useState } from "react";
import { launcherSettings, type LauncherSettings, type MemoryInfo } from "../services/launcherSettings";
import { DiscordPresenceSetting } from "./DiscordPresenceSetting";
import { useOverlay } from "./useOverlay";
import { ModSettings } from "./ModSettings";
import { invoke } from "@tauri-apps/api/core";

function Switch({ label, hint, value, disabled, onChange }: {
  label: string; hint?: string; value: boolean; disabled?: boolean; onChange: () => void;
}) {
  return <button type="button" role="switch" aria-checked={value} aria-label={label} disabled={disabled}
    className="setting-row" onClick={onChange}>
    <span><strong>{label}</strong>{hint && <small>{hint}</small>}</span>
    <span className={`toggle ${value ? "is-on" : ""}`} aria-hidden="true"><i/></span>
  </button>;
}

type DesktopSettings = Record<"startup" | "server" | "friends" | "updates", boolean>;

function TraySettings({ disabled, onSaving }: { disabled: boolean; onSaving: (value: boolean) => void }) {
  const [values, setValues] = useState<DesktopSettings>();
  const [error, setError] = useState("");
  const [attempt, retry] = useState(0);
  useEffect(() => {
    let active = true;
    setError("");
    void invoke<DesktopSettings>("desktop_settings").then(result => {
      if (active) setValues(result);
    }).catch(() => { if (active) setError("Не удалось загрузить настройки трея."); });
    return () => { active = false; };
  }, [attempt]);
  if (!values) return error ? <section><p role="alert">{error}</p>
    <button className="text-button" onClick={() => retry(n => n + 1)}>Повторить</button></section>
    : <p className="settings-note">Загрузка настроек трея…</p>;

  async function toggle(setting: keyof DesktopSettings) {
    if (!values || disabled) return;
    const enabled = !values[setting];
    onSaving(true);
    setError("");
    try {
      await invoke("set_desktop_setting", { setting, enabled });
      setValues({ ...values, [setting]: enabled });
    } catch { setError("Не удалось сохранить настройку. Попробуйте ещё раз."); }
    finally { onSaving(false); }
  }
  const row = (key: keyof DesktopSettings, label: string, hint?: string) =>
    <Switch label={label} hint={hint} value={values[key]} disabled={disabled} onChange={() => void toggle(key)}/>;
  return <>
    <section><h3>Автозапуск</h3>
      {row("startup", "Запускать при входе в Windows", "В трее, без открытия окна и запуска игры")}
    </section>
    <section><h3>Фоновые уведомления</h3>
      {row("server", "Сервер снова доступен")}
      {row("friends", "Друзья входят в игру", "Без имён игроков в уведомлении")}
      {row("updates", "Обновления готовы", "Для лаунчера и сборки Minecraft")}
      <p className="settings-note">Уведомления приходят в фоне. О входе друзей и доступности сервера сообщаем не чаще раза в 5 минут для каждого типа.</p>
      {error && <p className="settings-note" role="alert">{error}</p>}
    </section>
  </>;
}

export function SettingsPanel({ open, onClose, onRepair, busy = false }: {
  open: boolean; onClose: () => void; onRepair?: () => void; busy?: boolean;
}) {
  const overlay = useOverlay<HTMLElement>(open, () => requestExit("close"));
  const [tab, setTab] = useState<"main" | "mods" | "tray">("main");
  const [savingTray, setSavingTray] = useState(false);
  const [pendingExit, setPendingExit] = useState<"close" | "repair" | null>(null);
  const [saved, setSaved] = useState<LauncherSettings | null>(null);
  const [draft, setDraft] = useState<LauncherSettings | null>(null);
  const [ram, setRam] = useState<MemoryInfo | null>(null);
  const [folder, setFolder] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [savingPresence, setSavingPresence] = useState(false);
  const [loadError, setLoadError] = useState("");
  const [attempt, retry] = useState(0);
  const [message, setMessage] = useState("");
  const [minimal, setMinimal] = useState(false);
  useEffect(() => {
    if (!open) { setTab("main"); setPendingExit(null); return; }
    let active = true;
    setSaved(null); setDraft(null); setRam(null); setMessage(""); setLoadError("");
    setMinimal(document.documentElement.dataset.motion === "minimal");
    setFolder(null);
    void launcherSettings.folderPath().then(path => {
      if (active) setFolder(path);
    }).catch(() => { if (active) setFolder(""); });
    void launcherSettings.memory().then(info => { if (active) setRam(info); }).catch(() => {
      if (active) setLoadError(current => current || "Не удалось определить объём памяти.");
    });
    void launcherSettings.load().then(settings => {
      if (!active) return;
      const value = { ...settings, autoStart: settings.autoStart !== false, diagnosticsEnabled: settings.diagnosticsEnabled !== false };
      setSaved(value); setDraft(value);
    }).catch(() => { if (active) setLoadError("Не удалось загрузить настройки игры."); });
    return () => { active = false; };
  }, [open, attempt]);

  const writing = saving || savingPresence || savingTray;
  const locked = !draft || !ram || ram.maxGb < 4 || saving;
  const memoryError = ram && draft && ram.maxGb < 4
    ? "Для игры нужно выделить не менее 4 ГБ памяти."
    : ram && draft && draft.memoryGb > ram.maxGb
      ? `В разделе «Основные» выберите до ${ram.maxGb} ГБ памяти.` : "";
  const dirty = draft && saved && (Object.keys(draft) as (keyof LauncherSettings)[]).some(key =>
    key === "disabledMods"
      ? [...(draft.disabledMods ?? [])].sort().join() !== [...(saved.disabledMods ?? [])].sort().join()
      : draft[key] !== saved[key]);
  function change(values: Partial<LauncherSettings>) {
    setMessage(""); setPendingExit(null);
    setDraft(current => current && { ...current, ...values });
  }
  function requestExit(action: "close" | "repair") {
    if (writing) return;
    if (dirty) {
      setMessage("");
      setPendingExit(pendingExit === action ? null : action);
    } else if (action === "repair") onRepair?.();
    else onClose();
  }
  async function save() {
    if (!draft || !dirty || writing || locked || memoryError) return;
    setSaving(true);
    try {
      await launcherSettings.save(draft);
      setSaved(draft); setMessage("Сохранено. Применится при следующем запуске игры.");
      if (pendingExit === "close") onClose();
      if (pendingExit === "repair") onRepair?.();
    } catch { setMessage("Не удалось сохранить настройки."); }
    finally { setSaving(false); setPendingExit(null); }
  }
  function toggleMotion() {
    try {
      localStorage.setItem("recreated.motion", minimal ? "normal" : "minimal");
      setMinimal(!minimal);
      document.documentElement.dataset.motion = minimal ? "normal" : "minimal";
      window.dispatchEvent(new Event("profile-appearance"));
    } catch { setMessage("Не удалось сохранить настройку движения."); }
  }

  return <>
    <div className={`settings-backdrop${open ? " is-open" : ""}`} onClick={open ? () => requestExit("close") : undefined} aria-hidden="true"/>
    <aside ref={overlay} role="dialog" aria-modal="true" aria-label="Настройки лаунчера" aria-hidden={!open}
      className={`settings-panel ${open ? "is-open" : ""}`}>
      <header><h2>Настройки</h2><button className="icon-button" disabled={writing} aria-label="Закрыть настройки" onClick={() => requestExit("close")}><X size={20}/></button></header>
      <div className="settings-tabs" role="group" aria-label="Раздел настроек">
        <button disabled={writing} aria-pressed={tab === "main"} onClick={() => setTab("main")}>Основные</button>
        <button disabled={writing} aria-pressed={tab === "mods"} onClick={() => setTab("mods")}>Моды</button>
        {/Win/i.test(navigator.platform) && "__TAURI_INTERNALS__" in window &&
          <button disabled={writing} aria-pressed={tab === "tray"} onClick={() => setTab("tray")}>Трей</button>}
      </div>
      {tab === "tray" ? <TraySettings disabled={writing} onSaving={setSavingTray}/> :
        tab === "mods" ? <ModSettings loaded={!!draft} disabled={draft?.disabledMods ?? []} totalGb={ram?.totalGb} locked={locked}
        onChange={disabledMods => change({ disabledMods })}/> : <>
      <section><h3>Игра</h3>{draft && <><div className="settings-group" data-changed={draft.memoryGb !== saved?.memoryGb}>
        <label className="setting-label" htmlFor="game-memory">Память для игры <strong>{draft ? draft.memoryGb + " ГБ" : "—"}</strong></label>
        <input id="game-memory" aria-label="Память для игры" disabled={locked} type="range" min="4" max={Math.max(4, ram?.maxGb ?? 4)}
          step="1" value={draft?.memoryGb ?? 4} onChange={e => change({ memoryGb: Number(e.target.value) })}/>
        {ram && <small>Установлено {ram.totalGb} ГБ · минимум для игры 4 ГБ</small>}
        {ram && draft.memoryGb >= 4 && draft.memoryGb <= ram.maxGb && ram.totalGb - draft.memoryGb < (ram.totalGb >= 12 ? 4 : 2) &&
          <small role="alert">Windows может не хватить памяти. Игра и другие программы могут зависнуть.</small>}
        {ram && ram.maxGb >= 4 && <button className="text-button" disabled={locked} onClick={() => change({ memoryGb: ram.recommendedGb })}>Рекомендуется {ram.recommendedGb} ГБ · применить</button>}
      </div>
      <label className="setting-row" data-changed={draft?.width !== saved?.width || draft?.height !== saved?.height}><span><strong>Разрешение</strong><small>Размер окна Minecraft</small></span>
        <select aria-label="Разрешение" disabled={locked} value={draft ? draft.width + "x" + draft.height : "1280x720"} onChange={e => {
          const [width, height] = e.target.value.split("x").map(Number); change({ width, height });
        }}>{["1280x720","1600x900","1920x1080"].map(r => <option key={r} value={r}>{r.replace("x"," × ")}</option>)}</select></label></>}
      <button className="setting-row" onClick={() => void launcherSettings.openFolder().catch(() => setMessage("Не удалось открыть папку игры."))}>
        <FolderOpen size={18}/>
        <span><strong>Папка игры</strong>
          <small style={{ overflowWrap: "anywhere", whiteSpace: "pre-wrap" }}>
            {folder === null ? "Определяем путь…" : folder || "Не удалось определить путь"}
          </small>
        </span>
        <span>Открыть</span>
      </button>
      {draft && <Switch label="Запускать игру после подготовки" disabled={locked} value={draft.autoStart !== false} onChange={() => change({ autoStart: !draft.autoStart })}/>}
      {draft && <Switch label="Быстрый запуск (экспериментальный)" disabled={locked}
        hint="ModernFix загружает модели по мере необходимости. Если пропадают текстуры, отключите режим и перезапустите игру."
        value={!!draft.dynamicResources} onChange={() => change({ dynamicResources: !draft.dynamicResources })}/>}
      </section><section><h3>Лаунчер</h3>
      {draft && <Switch label="Скрывать лаунчер" hint="После запуска Minecraft" disabled={locked} value={draft.hideAfterLaunch} onChange={() => change({ hideAfterLaunch: !draft.hideAfterLaunch })}/>}
      <Switch label="Минимальные анимации" hint="На этом устройстве · применяется сразу" value={minimal} onChange={toggleMotion}/>
      <DiscordPresenceSetting open={open} disabled={saving} onSavingChange={setSavingPresence}/>
      </section><section><h3>Диагностика</h3>
      {draft && <Switch label="Диагностика и обратная связь" hint="Этапы запуска, версии, параметры компьютера и игры, FPS, сбои и добровольные опросы. Для игры изменения вступят в силу при следующем запуске." disabled={locked} value={draft.diagnosticsEnabled !== false} onChange={() => change({ diagnosticsEnabled: !draft.diagnosticsEnabled })}/>}
      {onRepair && <button className="setting-row" disabled={writing || busy} onClick={() => requestExit("repair")}><HardDrive size={18}/><span><strong>Полная проверка и восстановление</strong><small>Проверить файлы игры и загруженные ресурсы</small></span></button>}
      </section></>}
      {(tab !== "tray" || dirty || pendingExit) && <div className="settings-save">
        {(loadError || memoryError) && <p className="settings-note" role="alert">{loadError || memoryError}</p>}
        {loadError ? <button className="text-button" onClick={() => retry(n => n + 1)}>Повторить загрузку</button> :
          <button className="job-primary" disabled={!dirty || locked || writing || !!memoryError || (pendingExit === "repair" && busy)} onClick={save}>
            <Check size={16}/>{saving ? "Сохранение…" : pendingExit === "close" ? "Сохранить и закрыть" :
              pendingExit === "repair" ? "Сохранить и проверить" : "Сохранить настройки"}
          </button>}
        {pendingExit && <div className="settings-choice">
          <button className="text-button" disabled={writing} autoFocus onClick={() => setPendingExit(null)}>Остаться</button>
          <button className="text-button" disabled={writing || (pendingExit === "repair" && busy)}
            onClick={pendingExit === "repair" ? onRepair : onClose}>
            {pendingExit === "repair" ? "Проверить без сохранения" : "Закрыть без сохранения"}
          </button>
        </div>}
        <p className="settings-note" role="status">{message || (dirty ? "Есть несохранённые изменения." :
          loadError ? "" : !draft || !ram ? "Загрузка настроек…" : "Настройки хранятся на этом устройстве.")}</p>
      </div>}
    </aside>
  </>;
}
