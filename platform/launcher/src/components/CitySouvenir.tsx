import { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { invoke } from "@tauri-apps/api/core";
import { Download, Mail, X } from "lucide-react";
import { drawCityCard, type PostcardCity } from "../../../website/public/city-card.js";
import { useOverlay } from "./useOverlay";
import "./city-souvenir.css";

interface Props { city: PostcardCity; player: string; imageUrl: string }

export function CitySouvenir(props: Props) {
  const [open, setOpen] = useState(false);
  return <>
    <button className="souvenir-open" type="button" aria-haspopup="dialog" onClick={() => setOpen(true)}>
      <Mail size={17} aria-hidden="true"/> Моя открытка
    </button>
    {open && createPortal(<PostcardPreview {...props}
      key={JSON.stringify([props.city.id, props.city.name, props.city.colorRgb, props.imageUrl, props.player])}
      close={() => setOpen(false)}/>, document.body)}
  </>;
}

function PostcardPreview({ city, player, imageUrl, close }: Props & {close: () => void}) {
  const ref = useOverlay<HTMLElement>(true, close);
  const [png, setPng] = useState("");
  const [busy, setBusy] = useState(false);
  const [signed, setSigned] = useState(true);
  const [failed, setFailed] = useState(false);
  const [note, setNote] = useState("Рисуем открытку…");
  const [attempt, setAttempt] = useState(0);
  const card = useRef(city);
  useEffect(() => {
    let active = true;
    setNote("Рисуем открытку…");
    setFailed(false);
    drawCityCard(card.current, imageUrl, signed ? player : "").then(canvas => {
      if (!active) return;
      const src = canvas.toDataURL("image/png");
      if (!src.startsWith("data:image/png;base64,")) throw Error();
      setPng(src);
      setNote("");
    }).catch(() => {
      if (active) {
        setFailed(true);
        setNote("Не удалось нарисовать открытку.");
      }
    });
    return () => { active = false; };
  }, [player, imageUrl, signed, attempt]);

  async function save() {
    if (!png || busy) return;
    setBusy(true);
    setNote("Сохраняем…");
    try {
      const file = await invoke<string>("save_city_souvenir", { png });
      setNote("Открытка в папке «Загрузки» · " + file);
    } catch {
      setNote("Не удалось сохранить. Проверьте свободное место и доступ к папке «Загрузки».");
    } finally { setBusy(false); }
  }

  return <div className="souvenir-layer" onClick={e => { if (e.target === e.currentTarget) close(); }}>
    <section ref={ref} role="dialog" aria-modal="true" aria-labelledby="souvenir-heading">
      <header>
        <h2 id="souvenir-heading">На память о городе</h2>
        <button type="button" onClick={close} aria-label="Закрыть открытку"><X size={20}/></button>
      </header>
      {png && <img src={png} alt={signed ? city.name + " · Житель города " + player : city.name} />}
      <footer>
        <div>
          <label><input type="checkbox" checked={signed} disabled={busy}
            onChange={event => { setPng(""); setSigned(event.target.checked); }}/> Добавить моё игровое имя</label>
          <div role="status">{note}</div>
        </div>
        {png ? <button type="button" disabled={busy} onClick={save}><Download size={17}/> Сохранить</button>
          : failed && <button type="button" onClick={() => setAttempt(n => n+1)}>Повторить</button>}
      </footer>
    </section>
  </div>;
}
