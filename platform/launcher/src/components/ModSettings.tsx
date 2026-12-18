import { invoke } from "@tauri-apps/api/core";
import { ChevronDown, Cpu, Gauge, Scale, Sparkles } from "lucide-react";
import { useEffect, useState } from "react";
import type { ModId } from "../services/launcherSettings";
import "./mod-settings.css";

interface Hardware { cpu?: string; cores?: number; gpus: string[]; versions?: Partial<Record<ModId, string>> }
interface ModInfo {
  id: ModId;
  name: string;
  summary: string;
  details: string;
  load: [number, number, number, number];
  tool?: boolean;
}
const mods: ModInfo[] = [
  { id: "iris", name: "Iris Shaders", summary: "Поддержка шейдеров", load: [1,3,2,1],
    details: "Шейдерпак выбирается в игре. Нагрузка указана с шейдерами и зависит от пакета. Для дальних пейзажей нужен пакет с поддержкой Distant Horizons. IrisVeil переключается вместе с Iris." },
  { id: "horizons", name: "Distant Horizons", summary: "Города и рельеф вдали", load: [3,2,3,3],
    details: "Показывает упрощённые модели далёких чанков. При исследовании мира процессор строит модели, а кэш на диске растёт." },
  { id: "rain", name: "Particle Rain", summary: "Объёмный дождь и снег", load: [2,2,1,1],
    details: "Добавляет отдельные частицы осадков и брызг. Больше всего влияет на частоту кадров в непогоду." },
  { id: "skins", name: "3D Skin Layers", summary: "Объёмные детали скинов", load: [1,1,1,1],
    details: "Придаёт объём верхнему слою скина. Нагрузка растёт рядом с большим числом игроков." },
  { id: "sound", name: "Sound Physics Remastered", summary: "Эхо и приглушение звука", load: [2,1,1,1],
    details: "Учитывает стены и форму помещений. В шумных местах процессор обрабатывает больше источников звука." },
  { id: "worldedit", name: "WorldEdit", summary: "Редактирование мира", load: [1,1,1,1], tool: true,
    details: "Выделение областей и крупные строительные операции. Для команд нужны права на сервере. Оценка дана для режима ожидания." },
  { id: "replay", name: "ReForgedPlayMod", summary: "Запись повторов", load: [2,1,2,3], tool: true,
    details: "Сохраняет события для повторов и съёмки с другой точки обзора. Долгие записи требуют свободного места на диске." },
];
const presets = [
  { name: "Производительность", icon: Gauge, off: ["iris","horizons","rain","skins","sound"] },
  { name: "Баланс", icon: Scale, off: ["iris","horizons"] },
  { name: "Кинематографичный", icon: Sparkles, off: [] },
] satisfies { name: string; icon: typeof Gauge; off: ModId[] }[];

export function recommend(hardware: Hardware | null, ram?: number) {
  if (!hardware?.cores || !ram || !hardware.gpus.length) return null;
  const graphics = hardware.gpus.join(" ");
  if (ram < 12 || hardware.cores < 4 || !/GeForce|Radeon (?:RX|Pro)|Intel.*Arc|Quadro/i.test(graphics)) return 0;
  if (ram >= 24 && hardware.cores >= 6 && /RTX (?:30[789]|40[6789]|50[6789])0|RX (?:6[789]|7[789]|90)\d0/i.test(graphics)) return 2;
  return 1;
}

export function ModSettings({ disabled, locked, loaded = true, totalGb, onChange }: {
  disabled: ModId[]; locked: boolean; loaded?: boolean; totalGb?: number; onChange: (mods: ModId[]) => void;
}) {
  const [hardware, setHardware] = useState<Hardware | null>(null);
  const [checking, setChecking] = useState(true);
  const [expanded, setExpanded] = useState<ModId | null>(null);
  const [category, setCategory] = useState("Все");
  useEffect(() => {
    let active = true;
    void invoke<Hardware>("mod_hardware").then(info => { if (active) setHardware(info); })
      .catch(() => {}).finally(() => { if (active) setChecking(false); });
    return () => { active = false; };
  }, []);
  const recommended = recommend(hardware, totalGb);
  const active = presets.findIndex(({ off }: {off: ModId[]}) =>
    mods.every(mod => mod.tool || disabled.includes(mod.id) === off.includes(mod.id)));
  const specs = [hardware?.cpu, ...(hardware?.gpus ?? []), totalGb && totalGb + " ГБ ОЗУ"].filter(Boolean);
  return <section className="mod-settings">
    <div className="mod-machine"><Cpu size={18}/><span>{checking ? "Определяем оборудование…" : specs.join(" · ") || "Оборудование недоступно"}</span></div>
    <div className="mod-caption"><strong>Графика и звук</strong>{loaded && active < 0 && <span>Пользовательский</span>}</div>
    <div className="mod-presets">{presets.map(({name, icon: Icon, off}, index) =>
      <button key={name} disabled={locked || !loaded} aria-pressed={loaded && index === active} onClick={() =>
        onChange([...off, ...mods.filter(m => m.tool && disabled.includes(m.id)).map(m => m.id)])}>
        <Icon size={17}/>{name}{index === recommended && <small>Рекомендуем</small>}
      </button>)}</div>
    <div className="mod-filter">{["Все","Графика и звук","Инструменты"].map(label =>
      <button key={label} aria-pressed={category === label} onClick={() => setCategory(label)}>{label}</button>)}</div>
    {mods.filter(mod => category === "Все" || Boolean(mod.tool) === (category === "Инструменты")).map(mod => {
      const enabled = !disabled.includes(mod.id);
      const open = expanded === mod.id;
      return <div key={mod.id} className="mod-item" data-open={open}>
        <div className="mod-line">
          <button className="mod-description" aria-expanded={open} aria-controls={"info-" + mod.id}
            onClick={() => setExpanded(open ? null : mod.id)}>
            <img alt="" src={new URL(`../assets/mods/${mod.id}.png`, import.meta.url).href}/>
            <span><strong>{mod.name}</strong><small>{mod.summary}</small></span><ChevronDown size={16}/>
          </button>
          {loaded && <button className="mod-switch" role="switch" aria-label={mod.name} aria-checked={enabled} disabled={locked}
            onClick={() => onChange(enabled ? [...disabled, mod.id] : disabled.filter(id => id !== mod.id))}>
            <span className={enabled ? "toggle is-on" : "toggle"}><i/></span>
          </button>}
        </div>
        <div className="mod-details" id={"info-" + mod.id} aria-hidden={!open}><div>
          <p>{mod.details}</p>
          {hardware?.versions?.[mod.id] && <p>Версия {hardware.versions[mod.id]}</p>}
          <div className="mod-load">{["Процессор","Видеокарта","Память","Диск"].map((label,i) =>
            <div key={label}>{label}<span data-level={mod.load[i]}>{["","Низкая","Средняя","Высокая"][mod.load[i]]}</span></div>)}</div>
        </div></div>
      </div>;
    })}
    <p className="mod-hint">Нагрузка ориентировочная. Изменения вступят в силу при следующем запуске игры.</p>
  </section>;
}
