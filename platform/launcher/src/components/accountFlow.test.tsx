import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { accountApi, AccountError } from "../services/accountApi";
import { RegisterModal } from "./RegisterModal";
import { LoginModal } from "./LoginModal";
import { authGateway } from "../services/authGateway";
import { deviceGateway } from "../services/deviceGateway";
const registration = { registrationId: "12345678-1234-1234-1234-123456789abc", pollingToken: "p".repeat(43), telegramDeepLink: `https://t.me/recreating_bot?start=${"v".repeat(43)}`, expiresAt: "2099-01-01T00:00:00Z", verificationCode: "ABCDE-FGHJK" };
afterEach(() => { cleanup(); vi.restoreAllMocks(); vi.useRealTimers(); });
it("recovers a password from the login dialog and returns to sign-in without authenticating", async () => {
  const reset = { launcherToken: "p".repeat(43), telegramDeepLink: `https://t.me/recreating_bot?start=pw_${"v".repeat(43)}`, expiresAt: "2099-01-01T00:00:00Z" };
  const start = vi.spyOn(accountApi, "startPasswordReset").mockResolvedValue(reset);
  const complete = vi.spyOn(accountApi, "completePasswordReset").mockResolvedValue(undefined);
  const success = vi.fn();
  render(<LoginModal open initialUsername="engineer" onClose={vi.fn()} onRegister={vi.fn()} onSuccess={success} />);
  fireEvent.click(screen.getByRole("button", { name: "Забыли пароль?" }));
  fireEvent.click(screen.getByRole("button", { name: "Продолжить" }));
  await screen.findByRole("button", { name: "Открыть Telegram" });
  expect(start).toHaveBeenCalledWith("engineer", expect.any(AbortSignal));
  fireEvent.change(screen.getByLabelText("Код из Telegram"), { target: { value: "AB123-ABC45" } });
  fireEvent.change(screen.getByLabelText("Новый пароль", { exact: true }), { target: { value: "new-test-password" } });
  fireEvent.change(screen.getByLabelText("Повторите новый пароль"), { target: { value: "new-test-password" } });
  fireEvent.click(screen.getByRole("button", { name: "Сохранить новый пароль" }));
  await screen.findByRole("status");
  expect(complete).toHaveBeenCalledWith(reset, "AB123-ABC45", "new-test-password", expect.any(AbortSignal));
  expect(success).not.toHaveBeenCalled();
});
it("first login shows phone QR, clears password and waits for explicit device confirmation", async () => {
  vi.useFakeTimers();
  const enrollment={ telegramDeepLink:`https://t.me/recreating_bot?start=d_${"v".repeat(43)}`, expiresAt:"2099-01-01T00:00:00Z" };
  vi.spyOn(authGateway,"login").mockResolvedValue(enrollment);
  const polling=vi.spyOn(authGateway,"finishDevice").mockResolvedValueOnce(null).mockResolvedValueOnce({status:"AUTHENTICATED",username:"engineer",platformUserId:registration.registrationId});
  vi.spyOn(deviceGateway,"cancel").mockResolvedValue(undefined);
  const success=vi.fn();
  render(<LoginModal open onClose={vi.fn()} onRegister={vi.fn()} onSuccess={success} />);
  fireEvent.change(screen.getByPlaceholderText("Имя пользователя"),{target:{value:"engineer"}});
  fireEvent.change(screen.getByPlaceholderText("••••••••"),{target:{value:"test-password-123"}});
  await act(async()=>fireEvent.click(screen.getByText("Войти в аккаунт")));
  expect(screen.getByRole("img",{name:"QR-код подтверждения устройства"})).toBeTruthy();
  expect(screen.queryByPlaceholderText("••••••••")).toBeNull();
  expect(document.body.textContent).not.toContain("v".repeat(43));
  expect(success).not.toHaveBeenCalled();
  await act(async()=>vi.advanceTimersByTimeAsync(3000));
  expect(polling).toHaveBeenCalledTimes(2); expect(success).toHaveBeenCalledTimes(1);
  expect((screen.getByPlaceholderText("••••••••") as HTMLInputElement).value).toBe("");
  expect(deviceGateway.cancel).not.toHaveBeenCalled();
});
it("keeps the device QR and polls at normal intervals when the PC clock is ahead", async () => {
  vi.useFakeTimers();
  vi.setSystemTime(new Date("2026-12-21T19:00:00Z"));
  vi.spyOn(authGateway, "login").mockResolvedValue({
    telegramDeepLink: `https://t.me/recreating_bot?start=d_${"v".repeat(43)}`,
    expiresAt: "2026-12-21T16:15:00Z",
  });
  const poll = vi.spyOn(authGateway, "finishDevice").mockResolvedValueOnce(null)
    .mockRejectedValueOnce(new AccountError("RATE_LIMITED", 429))
    .mockResolvedValueOnce({status:"AUTHENTICATED",username:"engineer",platformUserId:registration.registrationId});
  const success = vi.fn();
  render(<LoginModal open initialUsername="engineer" onClose={vi.fn()} onRegister={vi.fn()} onSuccess={success} />);
  fireEvent.change(screen.getByPlaceholderText("••••••••"), {target:{value:"test-password-123"}});
  await act(async () => fireEvent.click(screen.getByText("Войти в аккаунт")));
  expect(screen.getByRole("img", {name:"QR-код подтверждения устройства"})).toBeTruthy();
  expect(screen.queryByText(/истёк/)).toBeNull();
  await act(async () => vi.advanceTimersByTimeAsync(2999));
  expect(poll).toHaveBeenCalledTimes(1);
  vi.setSystemTime(new Date("2026-12-22T19:00:00Z"));
  await act(async () => vi.advanceTimersByTimeAsync(15000));
  expect(poll).toHaveBeenCalledTimes(2);
  expect(success).not.toHaveBeenCalled();
  await act(async () => vi.advanceTimersByTimeAsync(1));
  expect(success).toHaveBeenCalledTimes(1);
  expect(poll).toHaveBeenCalledTimes(3);
});
it("server expiry removes the device QR, stops polling and allows a fresh login", async()=>{
  vi.useFakeTimers();
  vi.spyOn(authGateway,"login").mockResolvedValue({telegramDeepLink:`https://t.me/recreating_bot?start=d_${"v".repeat(43)}`,expiresAt:"2099-01-01T00:00:00Z"});
  const polling=vi.spyOn(authGateway,"finishDevice").mockResolvedValueOnce(null)
    .mockRejectedValueOnce(new AccountError("DEVICE_EXPIRED", 410));
  vi.spyOn(deviceGateway,"cancel").mockResolvedValue(undefined);
  render(<LoginModal open onClose={vi.fn()} onRegister={vi.fn()} onSuccess={vi.fn()} />);
  fireEvent.change(screen.getByPlaceholderText("Имя пользователя"),{target:{value:"engineer"}});
  fireEvent.change(screen.getByPlaceholderText("••••••••"),{target:{value:"test-password-123"}});
  await act(async () => fireEvent.click(screen.getByText("Войти в аккаунт")));
  await act(async () => vi.advanceTimersByTimeAsync(30000));
  expect(screen.getByText(/Запрос устройства истёк/)).toBeTruthy();
  expect(screen.queryByRole("img", {name:"QR-код подтверждения устройства"})).toBeNull();
  expect(polling).toHaveBeenCalledTimes(2);
  await act(async () => fireEvent.click(screen.getByText("Отменить / войти заново")));
  expect(deviceGateway.cancel).toHaveBeenCalled();
  expect(screen.getByPlaceholderText("Имя пользователя")).toBeTruthy();
});
function fillRegistration() {
  expect(screen.queryByLabelText("Альфа-ключ")).toBeNull();
  fireEvent.change(screen.getByPlaceholderText("3–32 символа, начиная с буквы"), { target: { value: "engineer" } });
  fireEvent.change(screen.getByPlaceholderText("Минимум 12 символов"), { target: { value: "test-password-123" } });
  fireEvent.click(screen.getByText("Создать профиль"));
}
it("shows Telegram link, polls PENDING to COMPLETED and requires explicit login", async () => {
  vi.useFakeTimers();
  vi.spyOn(accountApi, "register").mockResolvedValue(registration);
  const status = vi.spyOn(accountApi, "status").mockResolvedValueOnce({ state: "PENDING", expiresAt: registration.expiresAt })
    .mockResolvedValueOnce({ state: "COMPLETED", expiresAt: registration.expiresAt, platformUserId: registration.registrationId });
  const success = vi.fn();
  render(<RegisterModal open onClose={vi.fn()} onLogin={vi.fn()} onSuccess={success} />);
  await act(async () => fillRegistration());
  expect(accountApi.register).toHaveBeenCalledWith("engineer", "test-password-123", expect.any(AbortSignal));
  expect(screen.getByRole("img", { name: "QR-код подтверждения регистрации" })).toBeTruthy();
  expect(screen.getByText(registration.verificationCode)).toBeTruthy();
  expect(document.body.textContent).not.toContain("v".repeat(43));
  expect(screen.queryByText("Открыть Telegram")).toBeNull();
  expect(success).not.toHaveBeenCalled();
  await act(async () => vi.advanceTimersByTimeAsync(3000));
  expect(status).toHaveBeenCalledTimes(2);
  fireEvent.click(screen.getByText("Перейти ко входу"));
  expect(success).toHaveBeenCalledWith("engineer");
  expect(authGateway.getSessionUsername()).toBeNull();
  await act(async () => vi.advanceTimersByTimeAsync(6000));
  expect(status).toHaveBeenCalledTimes(2);
});
it("expired verification is visible and stops polling", async () => {
  vi.spyOn(accountApi, "register").mockResolvedValue(registration);
  vi.spyOn(accountApi, "status").mockResolvedValue({ state: "EXPIRED", expiresAt: registration.expiresAt });
  render(<RegisterModal open onClose={vi.fn()} onLogin={vi.fn()} onSuccess={vi.fn()} />);
  fillRegistration();
  await waitFor(() => expect(screen.getByText(/Срок подтверждения истёк/)).toBeTruthy());
  expect(screen.queryByText("Открыть Telegram")).toBeNull();
});
it.each([410, 409])("ends verification after HTTP %i without offering another code", async status => {
  const login = vi.fn(), success = vi.fn();
  vi.spyOn(accountApi, "register").mockResolvedValue(registration);
  const poll = vi.spyOn(accountApi, "status");
  const restart = vi.spyOn(accountApi, "restart");
  if (status === 410) poll.mockRejectedValue(new AccountError("REGISTRATION_EXPIRED", 410));
  else {
    poll.mockResolvedValue({ state: "EXPIRED", expiresAt: registration.expiresAt });
    restart.mockRejectedValue(new AccountError("REGISTRATION_UNAVAILABLE", 409));
  }
  render(<RegisterModal open onClose={vi.fn()} onLogin={login} onSuccess={success}/>);
  fillRegistration();
  if (status === 409) fireEvent.click(await screen.findByText("Получить новый QR/код"));
  const signIn = await screen.findByText("Перейти ко входу");
  expect(screen.queryByText("Получить новый QR/код")).toBeNull();
  expect(screen.queryByText(/Запросите новый код/)).toBeNull();
  expect(restart).toHaveBeenCalledTimes(status === 409 ? 1 : 0);
  fireEvent.click(signIn);
  expect(login).toHaveBeenCalledTimes(1);
  expect(success).not.toHaveBeenCalled();
});
it("closing verification aborts polling and never completes a hidden modal", async () => {
  vi.spyOn(accountApi, "register").mockResolvedValue(registration);
  let signal: AbortSignal | undefined;
  vi.spyOn(accountApi, "status").mockImplementation(async (_, value) => { signal = value; return new Promise(() => {}); });
  const props = { onClose: vi.fn(), onLogin: vi.fn(), onSuccess: vi.fn() };
  const view = render(<RegisterModal open {...props} />);
  fillRegistration();
  await waitFor(() => expect(signal).toBeDefined());
  view.rerender(<RegisterModal open={false} {...props} />);
  expect(signal?.aborted).toBe(true);
  expect(props.onSuccess).not.toHaveBeenCalled();
});
it("shows login backend errors and clears password", async () => {
  vi.spyOn(authGateway, "login").mockRejectedValue(new AccountError("INVALID_LOGIN", 401));
  const success = vi.fn();
  render(<LoginModal open onClose={vi.fn()} onRegister={vi.fn()} onSuccess={success} />);
  fireEvent.change(screen.getByPlaceholderText("Имя пользователя"), { target: { value: "engineer" } });
  fireEvent.change(screen.getByPlaceholderText("••••••••"), { target: { value: "test-password-123" } });
  fireEvent.click(screen.getByText("Войти в аккаунт"));
  await waitFor(() => expect(screen.getByText(/Неверный логин\/пароль/)).toBeTruthy());
  expect((screen.getByPlaceholderText("••••••••") as HTMLInputElement).value).toBe("");
  expect(success).not.toHaveBeenCalled();
});
it("network polling errors pause and the explicit retry resumes verification", async () => {
  vi.spyOn(accountApi, "register").mockResolvedValue(registration);
  const status = vi.spyOn(accountApi, "status").mockRejectedValueOnce(new AccountError("NETWORK_ERROR"))
    .mockResolvedValueOnce({ state: "COMPLETED", expiresAt: registration.expiresAt, platformUserId: registration.registrationId });
  render(<RegisterModal open onClose={vi.fn()} onLogin={vi.fn()} onSuccess={vi.fn()} />);
  fillRegistration();
  await waitFor(() => expect(screen.getByText("Повторить проверку")).toBeTruthy());
  expect(status).toHaveBeenCalledOnce();
  fireEvent.click(screen.getByText("Повторить проверку"));
  await waitFor(() => expect(screen.getByText("Перейти ко входу")).toBeTruthy());
  expect(status).toHaveBeenCalledTimes(2);
});
it("late registration response is discarded after closing the modal", async () => {
  let resolve: (value: typeof registration) => void = () => {};
  vi.spyOn(accountApi, "register").mockReturnValue(new Promise(done => { resolve = done; }));
  const status = vi.spyOn(accountApi, "status");
  const props = { onClose: vi.fn(), onLogin: vi.fn(), onSuccess: vi.fn() };
  const view = render(<RegisterModal open {...props} />);
  fillRegistration();
  view.rerender(<RegisterModal open={false} {...props} />);
  await act(async () => resolve(registration));
  view.rerender(<RegisterModal open {...props} />);
  expect(screen.queryByText("Открыть Telegram")).toBeNull();
  expect(status).not.toHaveBeenCalled();
  expect((screen.getByPlaceholderText("Минимум 12 символов") as HTMLInputElement).value).toBe("");
});
it("Backend state remains authoritative when the local clock is ahead", async () => {
  vi.spyOn(accountApi, "register").mockResolvedValue(registration);
  vi.spyOn(accountApi, "status").mockResolvedValue({ state: "PENDING", expiresAt: "2000-01-01T00:00:00Z" });
  render(<RegisterModal open onClose={vi.fn()} onLogin={vi.fn()} onSuccess={vi.fn()} />);
  fillRegistration();
  await waitFor(() => expect(screen.getByRole("img", { name: "QR-код подтверждения регистрации" })).toBeTruthy());
  expect(screen.queryByText(/Срок подтверждения истёк/)).toBeNull();
});

it("copies only the short code and restarts an expired session without a new registration", async () => {
  const copy = vi.fn().mockResolvedValue(undefined);
  Object.defineProperty(navigator, "clipboard", { configurable: true, value: { writeText: copy } });
  vi.spyOn(accountApi, "register").mockResolvedValue(registration);
  const status = vi.spyOn(accountApi, "status").mockResolvedValue({ state: "PENDING", expiresAt: registration.expiresAt });
  const updated = { ...registration, pollingToken: "q".repeat(43), verificationCode: "23456-789AB" };
  const restart = vi.spyOn(accountApi, "restart").mockResolvedValue(updated);
  render(<RegisterModal open onClose={vi.fn()} onLogin={vi.fn()} onSuccess={vi.fn()} />);
  fillRegistration();
  await waitFor(() => expect(screen.getByText("Скопировать код")).toBeTruthy());
  fireEvent.click(screen.getByText("Скопировать код"));
  await waitFor(() => expect(screen.getByText("Код скопирован")).toBeTruthy());
  expect(copy).toHaveBeenCalledWith(registration.verificationCode);
  cleanup();
  status.mockResolvedValueOnce({ state: "EXPIRED", expiresAt: registration.expiresAt })
    .mockResolvedValue({ state: "PENDING", expiresAt: registration.expiresAt });
  render(<RegisterModal open onClose={vi.fn()} onLogin={vi.fn()} onSuccess={vi.fn()} />);
  fillRegistration();
  await waitFor(() => expect(screen.getByText("Получить новый QR/код")).toBeTruthy());
  fireEvent.click(screen.getByText("Получить новый QR/код"));
  await waitFor(() => expect(screen.getByText(updated.verificationCode)).toBeTruthy());
  expect(restart).toHaveBeenCalledWith(registration, expect.any(AbortSignal));
  expect(status).toHaveBeenLastCalledWith(updated, expect.any(AbortSignal));
  expect(JSON.stringify(localStorage)).not.toContain(updated.verificationCode);
});
it("clears the password when a username is taken", async () => {
  vi.spyOn(accountApi, "register").mockRejectedValue(new AccountError("USERNAME_UNAVAILABLE", 409));
  render(<RegisterModal open onClose={vi.fn()} onLogin={vi.fn()} onSuccess={vi.fn()} />);
  expect((screen.getByText("Создать профиль") as HTMLButtonElement).disabled).toBe(true);
  fillRegistration();
  await waitFor(() => expect(screen.getByText(/Этот логин уже занят/)).toBeTruthy());
  expect((screen.getByPlaceholderText("Минимум 12 символов") as HTMLInputElement).value).toBe("");
  expect(screen.queryByText("Открыть Telegram")).toBeNull();
  expect(JSON.stringify(localStorage)).not.toContain("test-password-123");
});

it.each(["login", "register"])("restores masking when reopening %s", (form) => {
  const view = (open: boolean) => form === "login"
    ? <LoginModal open={open} onClose={vi.fn()} onRegister={vi.fn()} onSuccess={vi.fn()} />
    : <RegisterModal open={open} onClose={vi.fn()} onLogin={vi.fn()} onSuccess={vi.fn()} />;
  const { rerender } = render(view(true));
  const password = screen.getByPlaceholderText(form === "login" ? "••••••••" : "Минимум 12 символов") as HTMLInputElement;
  fireEvent.change(password, { target: { value: "private-password" } });
  fireEvent.click(screen.getByRole("button", { name: "Показать пароль" }));
  expect(password.type).toBe("text");
  expect(screen.getByRole("button", { name: "Скрыть пароль" })).toBeTruthy();
  rerender(view(false));
  rerender(view(true));
  expect(password.value).toBe("");
  expect(password.type).toBe("password");
});

it("clears a temporary device error, then stops checking after revocation", async () => {
  vi.useFakeTimers();
  vi.spyOn(authGateway, "login").mockResolvedValue(registration);
  vi.spyOn(deviceGateway, "cancel").mockResolvedValue(undefined);
  const poll = vi.spyOn(authGateway, "finishDevice")
    .mockRejectedValueOnce(new AccountError("NETWORK_ERROR"))
    .mockResolvedValueOnce(null)
    .mockRejectedValueOnce(new AccountError("INVALID_DEVICE", 401));
  render(<LoginModal open initialUsername="engineer" onClose={vi.fn()} onRegister={vi.fn()} onSuccess={vi.fn()} />);
  fireEvent.change(screen.getByPlaceholderText("••••••••"), { target: { value: "test-password-123" } });
  await act(async () => fireEvent.click(screen.getByText("Войти в аккаунт")));
  expect(screen.getByRole("alert").textContent).toContain("Нет связи");
  await act(async () => vi.advanceTimersByTimeAsync(3000));
  expect(screen.queryByRole("alert")).toBeNull();
  expect(screen.getByRole("img", { name: "QR-код подтверждения устройства" })).toBeTruthy();
  await act(async () => vi.advanceTimersByTimeAsync(30000));
  expect(screen.getByRole("alert").textContent).toContain("отозвано");
  expect(screen.queryByRole("img", { name: "QR-код подтверждения устройства" })).toBeNull();
  expect(poll).toHaveBeenCalledTimes(3);
});

it("revokes a device when confirmation races with closing the login dialog", async () => {
  vi.spyOn(authGateway, "login").mockResolvedValue(registration);
  const logout = vi.spyOn(deviceGateway, "logout").mockResolvedValue(undefined);
  let resolve!: (account: Awaited<ReturnType<typeof deviceGateway.poll>>) => void;
  const poll = vi.spyOn(deviceGateway, "poll").mockReturnValue(new Promise(done => { resolve = done; }));
  const props = { initialUsername: "engineer", onClose: vi.fn(), onRegister: vi.fn(), onSuccess: vi.fn() };
  const view = render(<LoginModal open {...props} />);
  fireEvent.change(screen.getByPlaceholderText("••••••••"), { target: { value: "test-password-123" } });
  fireEvent.click(screen.getByText("Войти в аккаунт"));
  await waitFor(() => expect(poll).toHaveBeenCalledOnce());
  view.rerender(<LoginModal open={false} {...props} />);
  expect(logout).toHaveBeenCalledOnce();
  await act(async () => resolve({ status: "AUTHENTICATED", username: "engineer", platformUserId: registration.registrationId }));
  expect(props.onSuccess).not.toHaveBeenCalled();
  expect(authGateway.getSessionUsername()).toBeNull();
});

it("keeps clipboard failures separate from polling and discards late results after close", async () => {
  let finish!: () => void;
  const copy = vi.fn().mockRejectedValueOnce(new Error()).mockReturnValueOnce(new Promise<void>(done => { finish = done; }));
  Object.defineProperty(navigator, "clipboard", { configurable: true, value: { writeText: copy } });
  vi.spyOn(accountApi, "register").mockResolvedValue(registration);
  vi.spyOn(accountApi, "status").mockResolvedValue({ state: "PENDING", expiresAt: registration.expiresAt });
  const props = { onClose: vi.fn(), onLogin: vi.fn(), onSuccess: vi.fn() };
  const view = render(<RegisterModal open {...props} />);
  fillRegistration();
  fireEvent.click(await screen.findByText("Скопировать код"));
  await screen.findByText(/Не удалось скопировать/);
  expect(screen.queryByText("Повторить проверку")).toBeNull();
  fireEvent.click(screen.getByText("Скопировать код"));
  view.rerender(<RegisterModal open={false} {...props} />);
  view.rerender(<RegisterModal open {...props} />);
  fillRegistration();
  await screen.findByText("Скопировать код");
  await act(async () => finish());
  expect(screen.queryByText("Код скопирован")).toBeNull();
  expect(screen.queryByText(/Не удалось скопировать/)).toBeNull();
});

it("protects the pending registration on Escape and on switching to login", async () => {
  vi.spyOn(accountApi, "register").mockResolvedValue(registration);
  const status = vi.spyOn(accountApi, "status").mockResolvedValue({ state: "PENDING", expiresAt: registration.expiresAt });
  const props = { onClose: vi.fn(), onLogin: vi.fn(), onSuccess: vi.fn() };
  render(<RegisterModal open {...props} />);
  fillRegistration();
  await screen.findByText(registration.verificationCode);
  fireEvent.keyDown(document, { key: "Escape" });
  expect(props.onClose).not.toHaveBeenCalled();
  expect(screen.getByText("Прервать регистрацию?")).toBeTruthy();
  fireEvent.click(screen.getByText("Продолжить регистрацию"));
  expect(screen.getByText(registration.verificationCode)).toBeTruthy();
  expect(status.mock.calls[0][1]?.aborted).toBe(false);
  expect(accountApi.register).toHaveBeenCalledOnce();
  fireEvent.click(screen.getByText("Войти"));
  expect(props.onLogin).not.toHaveBeenCalled();
  fireEvent.click(screen.getByText("Перейти ко входу"));
  expect(props.onLogin).toHaveBeenCalledOnce();
});

it("does not display an unremembered login after reopening", () => {
  vi.spyOn(authGateway, "getRememberedUsername").mockReturnValue("");
  const props = { onClose: vi.fn(), onRegister: vi.fn(), onSuccess: vi.fn() };
  const view = render(<LoginModal open {...props} />);
  fireEvent.change(screen.getByPlaceholderText("Имя пользователя"), { target: { value: "private-name" } });
  fireEvent.click(screen.getByText("Запомнить логин"));
  view.rerender(<LoginModal open={false} {...props} />);
  view.rerender(<LoginModal open {...props} />);
  expect((screen.getByPlaceholderText("Имя пользователя") as HTMLInputElement).value).toBe("");
});
