import { Check, ChevronRight, Ticket, X } from "lucide-react";
import explore from "../../../website/public/assets/route-explore.png";
import city from "../../../website/public/assets/route-city.png";
import community from "../../../website/public/assets/route-community.png";
import { starterRoutes, type StarterRoute } from "../services/starterRoute";
import { useOverlay } from "./useOverlay";
import "./starter-ticket.css";

const destinations = {
  explore: {
    title: "Исследовать Моржеград", key: "F9", image: explore,
    start: "Нажмите «Играть». В мире откройте журнал мест клавишей F9.",
    hint: "Откройте журнал мест, выберите первую остановку и идите к метке на карте.",
  },
  city: {
    title: "Основать город", key: "F8", image: city,
    start: "Нажмите «Играть». В мире откройте «Первые шаги» клавишей F8.",
    hint: "Откройте «Первые шаги» и узнайте, как заложить свой город.",
  },
  community: {
    title: "Найти компанию", key: "O", image: community,
    start: "Нажмите «Играть». В мире откройте сообщество клавишей O.",
    hint: "Посмотрите, кто в игре, и договоритесь о совместной стройке.",
  },
};

export function StarterHint({ route }: { route?: StarterRoute }) {
  return <p>{route ? destinations[route].start : "Выберите первую цель на билете или сразу нажмите «Играть»."}</p>;
}

export function StarterTicket({ route, temporary, disabled, onOpen }: {
  route?: StarterRoute; temporary: boolean; disabled: boolean; onOpen: () => void;
}) {
  const selected = route && destinations[route];
  return <button type="button" className="starter-ticket" aria-haspopup="dialog"
    disabled={disabled} onClick={onOpen}>
    <img alt="" src={selected?.image ?? explore} />
    <span className="starter-ticket__copy">
      <strong>{selected?.title ?? "Билет в Моржеград"}</strong>
      <small>{selected ? <><kbd>{selected.key}</kbd> в игре · Изменить</> : "Выбрать первую цель"}</small>
      {temporary && <small role="status">Только до выхода из лаунчера</small>}
    </span>
    <span className="starter-ticket__stub"><ChevronRight aria-hidden="true" size={20}/></span>
  </button>;
}

export function StarterTicketDialog({ name, route, onChoose, onClose }: {
  name: string; route?: StarterRoute; onChoose: (route: StarterRoute | null) => void; onClose: () => void;
}) {
  const overlay = useOverlay<HTMLElement>(true, onClose);
  return <div className="starter-shade" onClick={event => { if (event.target === event.currentTarget) onClose(); }}>
    <section ref={overlay} className="starter-dialog" role="dialog" aria-modal="true" aria-labelledby="starter-title">
      <header>
        <div>
          <span className="starter-passenger"><Ticket size={19} aria-hidden="true"/> Билет для {name}</span>
          <h2 id="starter-title">С чего начнём?</h2>
        </div>
        <button type="button" aria-label="Закрыть билет" onClick={onClose}><X aria-hidden="true" size={21}/></button>
      </header>
      <div className="starter-destinations">
        {starterRoutes.map(id => {
          const item = destinations[id];
          return <button type="button" key={id} aria-pressed={route === id}
            aria-labelledby={`starter-${id}`} aria-describedby={`starter-${id}-hint`} onClick={() => onChoose(id)}>
            <img src={item.image} alt="" />
            <strong id={`starter-${id}`}>{item.title}</strong>
            <span className="starter-hint" id={`starter-${id}-hint`}>{item.hint}</span>
            <span className="starter-key">
              <kbd>{item.key}</kbd> в игре
              {route === id && <span>Выбрано <Check size={16} aria-hidden="true"/></span>}
            </span>
          </button>;
        })}
      </div>
      <footer>
        <span>Цель можно сменить до первого входа в игру.</span>
        <button type="button" aria-pressed={!route} onClick={() => onChoose(null)}>Без маршрута</button>
      </footer>
    </section>
  </div>;
}
