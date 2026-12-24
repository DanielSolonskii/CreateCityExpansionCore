import { useEffect, useState } from "react";

function greeting(date: Date) {
  if (date.getMonth() === 11) return "С наступающим Новым годом";
  if (date.getMonth() === 0 && date.getDate() <= 10) return "С Новым годом";
  return null;
}

export function useNewYear() {
  const [message, setMessage] = useState(() => greeting(new Date()));

  useEffect(() => {
    let timer: number;
    function sync() {
      window.clearTimeout(timer);
      const now = new Date();
      setMessage(greeting(now));
      const midnight = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1);
      timer = window.setTimeout(sync, midnight.getTime() - now.getTime());
    }

    sync();
    document.addEventListener("visibilitychange", sync);
    window.addEventListener("focus", sync);
    return () => {
      window.clearTimeout(timer);
      document.removeEventListener("visibilitychange", sync);
      window.removeEventListener("focus", sync);
    };
  }, []);

  return message;
}
