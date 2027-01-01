import { ExternalLink } from "lucide-react";
import { QRCodeSVG } from "qrcode.react";
import { useState } from "react";
import { openTelegram } from "../services/accountApi";

export function TelegramPrompt({ link, device = false, resetExpiresAt }: {
  link: string; device?: boolean; resetExpiresAt?: string;
}) {
  const [failed, setFailed] = useState(false);
  const label = resetExpiresAt ? "QR-код восстановления пароля" :
    device ? "QR-код подтверждения устройства" : "QR-код подтверждения регистрации";
  return <div className={resetExpiresAt ? "telegram-prompt reset-prompt" : "telegram-prompt"}>
    <QRCodeSVG value={link} size={resetExpiresAt ? 144 : 160} marginSize={4} level="M" role="img" aria-label={label} />
    <div>
      {resetExpiresAt
        ? <p>Откройте бота и нажмите <strong>«Старт»</strong>. Введите код до {new Date(resetExpiresAt).toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" })}.</p>
        : <p>Откройте бота или отсканируйте QR-код телефоном. Нажмите <strong>«{device ? "Подтвердить устройство" : "Подтвердить регистрацию"}»</strong>.</p>}
      <button autoFocus={!resetExpiresAt} type="button" className="login-submit" onClick={async () => {
        setFailed(false);
        try { await openTelegram(link); } catch { setFailed(true); }
      }}>Открыть Telegram <ExternalLink size={16} aria-hidden="true" /></button>
      {failed && <small role="alert">Не удалось открыть Telegram. Отсканируйте QR-код.</small>}
    </div>
  </div>;
}
