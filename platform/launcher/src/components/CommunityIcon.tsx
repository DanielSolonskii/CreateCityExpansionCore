import type { CSSProperties } from "react";

const images = import.meta.glob<string>("../assets/community/*/*.png", {
  eager: true, import: "default",
});

type IconName = "home" | "notifications" | "profile" | "city" | "settings" | "statistics" | "representative" | "check"
  | "friends" | "refresh" | "next" | "projects" | "messages";

export function CommunityIcon({ name }: { name: IconName }) {
  const url = (state: string) => `url(${images[`../assets/community/${state}/${name}.png`]})`;
  return <span aria-hidden="true" className="game-glyph" style={{
    "--glyph": url("idle"), "--glyph-active": url("active"),
  } as CSSProperties}/>;
}
