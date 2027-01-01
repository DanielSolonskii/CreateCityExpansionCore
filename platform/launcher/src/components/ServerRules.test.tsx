import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { RegisterModal } from "./RegisterModal";
import { accountApi } from "../services/accountApi";
import { showServerRules } from "../services/rules";
import { openRules } from "../../../website/public/rules.js";

afterEach(() => { cleanup(); vi.restoreAllMocks(); });

it("blocks submit without explicit consent and resets it on close", () => {
  const register = vi.spyOn(accountApi, "register");
  const props = {onClose: vi.fn(), onLogin: vi.fn(), onSuccess: vi.fn()};
  const view = render(<RegisterModal open {...props}/>);
  fireEvent.change(screen.getByPlaceholderText("3–32 символа, начиная с буквы"), {target:{value:"engineer"}});
  fireEvent.change(screen.getByPlaceholderText("Минимум 12 символов"), {target:{value:"test-password-123"}});
  const submit = screen.getByText("Продолжить в Telegram") as HTMLButtonElement;
  expect(submit.disabled).toBe(true);
  fireEvent.submit(submit.form!);
  expect(register).not.toHaveBeenCalled();
  const check = () => screen.getByLabelText("Я принимаю правила сервера") as HTMLInputElement;
  fireEvent.click(check());
  expect(submit.disabled).toBe(false);
  view.rerender(<RegisterModal open={false} {...props}/>);
  view.rerender(<RegisterModal open {...props}/>);
  expect(check().checked).toBe(false);
});

it("ships the full searchable rules offline with the agreed time limits", async () => {
  const dialog = HTMLDialogElement.prototype;
  const original = dialog.showModal;
  dialog.showModal = function () { this.open = true; };
  try {
    await showServerRules();
    const root = screen.getByRole("dialog");
    expect(root.querySelectorAll("article")).toHaveLength(20);
    expect(root.querySelectorAll("section")).toHaveLength(7);
    expect(root.textContent).toContain("24 часа для его устранения");
    expect(root.textContent).toContain("в течение 5 календарных дней");
    expect(root.textContent).toContain("вступают в силу после утверждения");
    fireEvent.change(screen.getByRole("searchbox"), { target: {value: "15.3."} });
    fireEvent.input(screen.getByRole("searchbox"));
    const results = root.querySelectorAll("article:not([hidden])");
    expect(results).toHaveLength(1);
    expect(results[0].textContent).toContain("10 календарных дней");
    const search = screen.getByRole("searchbox");
    const chapter = screen.getByRole("button", { name: /Мирный статус/ });
    fireEvent.click(chapter);
    fireEvent.input(search, { target: { value: "  ТЕРРИТОРИИ,  экономика и инфраструктура " } });
    expect(root.querySelector("section:not([hidden]) h3")?.textContent).toContain("Глава 2.");
    fireEvent.input(search, { target: { value: "" } });
    expect(chapter.getAttribute("aria-pressed")).toBe("true");
    expect(root.querySelector("section:not([hidden]) h3")?.textContent).toContain("Глава 5.");
  } finally {
    dialog.showModal = original;
    document.getElementById("server-rules")?.remove();
  }
});

it("offers retry instead of displaying a proxy error, and cancels a stalled rules request", async () => {
  const dialog = HTMLDialogElement.prototype;
  const original = dialog.showModal;
  dialog.showModal = function () { this.open = true; };
  vi.useFakeTimers();
  try {
    const request = vi.fn().mockResolvedValueOnce(new Response("<html>nginx upstream error</html>"))
      .mockImplementationOnce((_, options) => new Promise((_, reject) => {
        options.signal.addEventListener("abort", () => reject(new Error("timeout")));
      }));
    vi.stubGlobal("fetch", request);
    await openRules();
    const root = screen.getByRole("dialog");
    expect(root.textContent).not.toContain("nginx");
    expect(screen.getByRole("button", { name: "Повторить" })).toBeTruthy();
    root.remove();
    const stalled = openRules();
    await vi.advanceTimersByTimeAsync(12000);
    await stalled;
    expect(request.mock.calls[1][1].signal.aborted).toBe(true);
    expect(screen.getByRole("status").textContent).toContain("Не удалось загрузить правила");
  } finally {
    dialog.showModal = original;
    document.getElementById("server-rules")?.remove();
    vi.unstubAllGlobals();
    vi.useRealTimers();
  }
});
