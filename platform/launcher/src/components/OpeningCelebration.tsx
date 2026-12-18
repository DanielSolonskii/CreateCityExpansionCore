import { PartyPopper } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { celebrate } from "../../../website/public/confetti.js";

let celebrated = false;

export function OpeningCelebration() {
  const [animated] = useState(() => !celebrated);
  const layer = useRef<HTMLDivElement>(null);
  useEffect(() => {
    celebrated = true;
    if (animated && layer.current && document.documentElement.dataset.motion !== "minimal") {
      return celebrate(layer.current);
    }
  }, [animated]);

  return <>
    <div ref={layer} className="opening-confetti" aria-hidden="true" />
    <strong className="opening-stamp"><PartyPopper size={18} aria-hidden="true" />Сервер открыт!</strong>
  </>;
}
