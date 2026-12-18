import { Pause, Play } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import cannon from "../assets/siege-cannon.svg";

// Coordinates in the 768 × 512 artwork. The cannon sprite's muzzle is at (14, 18).
const guns = [{ x: 551, y: 247, scale: .94 }, { x: 427, y: 266, scale: 1.04 }];
const fort = { x: 326, y: 120 };
// Match BattleMapFx's three staggered impacts and 360 ms flight.
const volley = [
  { gun: 1, start: 0, x: 208, y: 139 },
  { gun: 0, start: 620, x: 312, y: 129 },
  { gun: null, start: 1610, x: 595, y: 378 },
];
const cycle = 3000;
const flight = 360;

function burst(ctx: CanvasRenderingContext2D, x: number, y: number, age: number, size: number) {
  const heat = age < 90 ? .26 + .74 * age / 90 : Math.max(0, 1 - (age - 90) / 375);
  if (heat > 0) {
    const r = size * heat;
    const fire = ctx.createRadialGradient(x, y, 0, x, y, r * 2.4);
    fire.addColorStop(0, "#fffce0");
    fire.addColorStop(.15, "#ffeabe");
    fire.addColorStop(.3, "#ffbd55");
    fire.addColorStop(.46, "#ff682dce");
    fire.addColorStop(1, "#eb522000");
    ctx.fillStyle = fire;
    ctx.fillRect(x - 3 * r, y - 3 * r, 6 * r, 6 * r);
  }
  if (age < 560) {
    const t = age / 560;
    ctx.globalAlpha = .85 * (1 - t);
    ctx.strokeStyle = "#ffeabe";
    ctx.lineWidth = 2;
    ctx.beginPath();
    ctx.arc(x, y, size * (.15 + 1.1 * t * (2 - t)), 0, Math.PI * 2);
    ctx.stroke();
  }
  for (let i = 0; i < 4; i++) {
    const t = (age - 75 - i * 65) / 1160;
    if (t <= 0 || t >= 1) continue;
    const r = Math.round(size * (.16 + .33 * t + i * .027));
    const px = Math.round(x + size * ((i % 2 ? .27 : -.24) + t * .42));
    const py = Math.round(y - size * (.05 + t * (i % 2 ? .84 : 1.12)));
    ctx.globalAlpha = .85 * (1 - t) * Math.min(1, t * 5);
    ctx.fillStyle = "#261f19";
    ctx.fillRect(px - r, py - .55 * r, 2 * r, 1.1 * r);
    ctx.fillRect(px - .65 * r, py - r, 1.3 * r, 1.85 * r);
    ctx.fillStyle = "#918271bb";
    ctx.fillRect(px - .7 * r, py - 1.1 * r, 1.45 * r, 1.25 * r);
  }
  if (age < 780) {
    const t = age / 780;
    ctx.globalAlpha = 1 - t;
    for (let i = 0; i < 12; i++) {
      const distance = size * (.35 + (i * 7 % 5) * .16) * t * 2.35;
      const angle = i * Math.PI / 6;
      const dx = Math.cos(angle) * distance;
      const dy = Math.sin(angle) * distance + size * (1.16 * t * t - .72 * t);
      ctx.fillStyle = i % 3 ? "#ffbd55" : "#261f19";
      ctx.fillRect(Math.round(x + dx), Math.round(y + dy), 4, 4);
    }
  }
  ctx.globalAlpha = 1;
}

function drawVolley(ctx: CanvasRenderingContext2D, sprites: HTMLImageElement[], elapsed: number) {
  ctx.clearRect(0, 0, 768, 512);
  for (const shot of volley) {
    const age = (elapsed - shot.start + cycle) % cycle;
    const gun = shot.gun === null ? null : guns[shot.gun];
    if (shot.gun !== null) {
      const recoil = Math.min(1, age / 55) * Math.max(0, 1 - age / flight) ** 2;
      sprites[shot.gun].style.transform = recoil
        ? `translate(${12 * recoil}%, ${9 * recoil}%) rotate(${-6 * recoil}deg)` : "";
    }
    if (age > flight + 1430) continue;
    if (age < flight) {
      const ax = gun ? gun.x + 14 * gun.scale : fort.x;
      const ay = gun ? gun.y + 18 * gun.scale : fort.y;
      burst(ctx, ax, ay, age * 2, 26);
      for (let j = 7; j >= 0; j--) {
        const t = (age - j * 13) / flight;
        if (t < 0) continue;
        const x = ax + (shot.x - ax) * t;
        const y = ay + (shot.y - ay) * t - (gun ? 175 : 420) * t * (1 - t);
        ctx.globalAlpha = 1 - j / 8;
        ctx.fillStyle = j ? "#ffbd55" : "#ffeabe";
        const r = j ? 3 : 5;
        ctx.fillRect(Math.round(x) - r, Math.round(y) - r, 2 * r, 2 * r);
      }
    } else {
      burst(ctx, shot.x, shot.y, age - flight, gun ? 44 : 36);
    }
  }
}

export function BattleScene() {
  const [paused, setPaused] = useState(false);
  const scene = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const root = scene.current;
    if (!root || !window.matchMedia) return;
    const ctx = root.querySelector("canvas")?.getContext("2d");
    if (!ctx) return;
    const sprites = Array.from(root.querySelectorAll("img"));
    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)");
    let frame = 0;
    let last = 0;
    const start = performance.now();
    const animate = (now: number) => {
      if (now - last >= 1000 / 30) {
        drawVolley(ctx, sprites, Math.max(0, now - start));
        last = now;
      }
      frame = requestAnimationFrame(animate);
    };
    const sync = () => {
      cancelAnimationFrame(frame);
      ctx.clearRect(0, 0, 768, 512);
      for (const sprite of sprites) sprite.style.transform = "";
      if (!paused && !document.hidden && !reduced.matches && document.documentElement.dataset.motion !== "minimal") {
        frame = requestAnimationFrame(animate);
      }
    };
    sync();
    reduced.addEventListener("change", sync);
    document.addEventListener("visibilitychange", sync);
    window.addEventListener("profile-appearance", sync);
    return () => {
      cancelAnimationFrame(frame);
      reduced.removeEventListener("change", sync);
      document.removeEventListener("visibilitychange", sync);
      window.removeEventListener("profile-appearance", sync);
    };
  }, [paused]);

  const label = paused ? "Продолжить анимацию" : "Приостановить анимацию";
  return <>
    <div className="battle-scene" ref={scene} aria-hidden="true">
      {guns.map(({ x, y, scale }) => <img key={x} alt="" src={cannon} draggable={false} style={{
        left: `${100 * x / 768}%`, top: `${100 * y / 512}%`,
        width: `${100 * 160 * scale / 768}%`, height: `${100 * 120 * scale / 512}%`,
      }} />)}
      <canvas width="768" height="512" />
    </div>
    <button className="battle-pause" aria-label={label} title={label} onClick={() => setPaused(!paused)}>
      {paused ? <Play size={15} /> : <Pause size={15} />}
    </button>
  </>;
}
