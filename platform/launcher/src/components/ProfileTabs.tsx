import { useState, type ReactNode } from "react";
import { Medal, Sparkles, UserRound } from "lucide-react";
import "./profile-tabs.css";

const alpha = {
  id: "alpha_player",
  title: "Альфа-игрок",
  description: "Спасибо, что играли с нами с первых дней!",
  pixels: [
    ".+++......+++.",
    "..+++....+++..",
    "...+++..+++...",
    "....++++++....",
    "....######....",
    "..##......##..",
    ".##...##...##.",
    ".#...#..#...#.",
    "##..#....#..##",
    "##..######..##",
    "##..#....#..##",
    ".#..#....#..#.",
    ".##........##.",
    "..##......##..",
    "....######...."
  ],
};
const medals = [alpha];

function MedalArt({ pixels }: { pixels: string[] }) {
  return <svg className="award-icon" viewBox="0 0 16 16" shapeRendering="crispEdges" aria-hidden="true">
    {pixels.flatMap((row, y) => Array.from(row, (ink, x) => ink === "." ? null :
      <rect key={y * 16 + x} x={x + 1} y={y} width="1" height="1" fill={ink === "#" ? "#ffcf85" : "#83c8bb"}/>))}
  </svg>;
}

export function ProfileTabs({ achievements, children, review }: { achievements?: string[]; children: ReactNode; review?: ReactNode }) {
  const [section, setSection] = useState<"overview" | "awards" | "year">("overview");
  const known = medals.filter(medal => Array.isArray(achievements) && achievements.includes(medal.id));
  return <>
    <div className="profile-sections" role="group" aria-label="Разделы профиля">
      <button type="button" aria-pressed={section === "overview"} onClick={() => setSection("overview")}>
        <UserRound size={16}/>Обзор
      </button>
      <button type="button" aria-pressed={section === "awards"} onClick={() => setSection("awards")}>
        <Medal size={17}/>Достижения
      </button>
      {review && <button type="button" aria-pressed={section === "year"} onClick={() => setSection("year")}>
        <Sparkles size={16}/>Итоги года
      </button>}
    </div>
    <div hidden={section !== "overview"}>{children}</div>
    {section === "year" && review}
    {section === "awards" && <section className="profile-awards" aria-label="Достижения игрока">
      {!Array.isArray(achievements) ? <p role="status">Достижения пока недоступны. Обновите профиль позже.</p>
        : !achievements.length ? <p>Пока нет достижений.</p>
        : known.map(medal => <div key={medal.id} className="profile-award">
          <MedalArt pixels={medal.pixels}/>
          <div><h3>{medal.title}</h3><p>{medal.description}</p></div>
        </div>)}
      {Array.isArray(achievements) && achievements.some(id => !medals.some(medal => medal.id === id)) &&
        <p>Обновите лаунчер, чтобы увидеть новые награды.</p>}
    </section>}
  </>;
}
