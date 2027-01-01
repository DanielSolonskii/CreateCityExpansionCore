import { invoke } from "@tauri-apps/api/core";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AccountApi, AccountError, createTransport, validateEndpoint, validateDeepLink, type Registration } from "./accountApi";
vi.mock("@tauri-apps/api/core", () => ({ invoke: vi.fn() }));
const id = "12345678-1234-1234-1234-123456789abc";
const registration: Registration = { registrationId: id, pollingToken: "p".repeat(43), telegramDeepLink: `https://t.me/recreating_bot?start=${"v".repeat(43)}`, expiresAt: "2099-01-01T00:00:00Z", verificationCode: "ABCDE-FGHJK" };
afterEach(() => { vi.unstubAllGlobals(); vi.clearAllMocks(); Reflect.deleteProperty(window, "__TAURI_INTERNALS__"); });
describe("account contract", () => {
  it("uses the server's reset deadline even when the computer clock is ahead", async () => {
    const transport = vi.fn().mockResolvedValueOnce({ status: 400, body: { code: "INVALID_PASSWORD_RESET" } });
    const api = new AccountApi(transport);
    const reset = { ...registration, launcherToken: "a".repeat(43), expiresAt: "2001-01-01T00:00:00Z" };
    await expect(api.completePasswordReset(reset, "abcd1-234ef", "new-test-password"))
      .rejects.toMatchObject({ code: "INVALID_PASSWORD_RESET", status: 400 });
    expect(transport).toHaveBeenCalledExactlyOnceWith({
      operation: "resetcomplete", reset: { launcherToken: reset.launcherToken, code: "ABCD1-234EF", password: "new-test-password" },
    }, undefined);
  });
  it("registers and polls in Windows with no frontend endpoint configured", async () => {
    Object.defineProperty(window, "__TAURI_INTERNALS__", { value: {}, configurable: true });
    const fetchMock = vi.fn(); vi.stubGlobal("fetch", fetchMock);
    const native = vi.mocked(invoke);
    native.mockResolvedValueOnce({ status: 201, body: registration })
      .mockResolvedValueOnce({ status: 200, body: { state: "PENDING", expiresAt: registration.expiresAt } });
    const api = new AccountApi(createTransport(""));
    const created = await api.register("Second_Player", "test-password-123", true);
    expect(created).toEqual(registration);
    await expect(api.status(created)).resolves.toMatchObject({ state: "PENDING" });
    expect(native).toHaveBeenNthCalledWith(1, "account_request", { request: {
      operation: "register", body: { username: "Second_Player", password: "test-password-123", rulesAccepted: true }
    } });
    expect(native).toHaveBeenNthCalledWith(2, "account_request", { request: {
      operation: "status", registrationId: id, pollingToken: registration.pollingToken
    } });
    expect(fetchMock).not.toHaveBeenCalled();
  });
  it("keeps native transport failures sanitized and never falls back to browser fetch", async () => {
    Object.defineProperty(window, "__TAURI_INTERNALS__", { value: {}, configurable: true });
    const fetchMock = vi.fn(); vi.stubGlobal("fetch", fetchMock);
    vi.mocked(invoke).mockRejectedValueOnce(new Error("password=private"));
    await expect(createTransport("")({ operation: "status", registrationId: id, pollingToken: registration.pollingToken }))
      .rejects.toMatchObject({ code: "NETWORK_ERROR" });
    expect(fetchMock).not.toHaveBeenCalled();
  });
  it("still rejects an unconfigured browser endpoint before sending credentials", async () => {
    const fetchMock = vi.fn(); vi.stubGlobal("fetch", fetchMock);
    await expect(createTransport("")({ operation: "login", body: { username: "name", password: "private" } }))
      .rejects.toMatchObject({ code: "NOT_CONFIGURED" });
    expect(fetchMock).not.toHaveBeenCalled();
  });
  it("restarts with polling credential, validates rotated response and never sends password", async () => {
    const next = { ...registration, pollingToken: "q".repeat(43), verificationCode: "23456-789AB" };
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify(next), { status: 200 }));
    vi.stubGlobal("fetch", fetchMock);
    const api = new AccountApi(createTransport("http://127.0.0.1:18080"));
    expect(await api.restart(registration)).toEqual(next);
    expect(fetchMock.mock.calls[0][0]).toBe(`/account-api/api/registrations/${id}/restart`);
    expect(fetchMock.mock.calls[0][1]).toMatchObject({ method: "POST", headers: { Authorization: `Bearer ${registration.pollingToken}` } });
    expect(fetchMock.mock.calls[0][1].body).toBeUndefined();
    await expect(new AccountApi(async () => ({ status: 200, body: { ...next, verificationCode: "secret" } })).restart(registration))
      .rejects.toMatchObject({ code: "INVALID_RESPONSE" });
  });
  it("posts username/password only for registration and polls with the distinct secret", async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(new Response(JSON.stringify(registration), { status: 201 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ state: "PENDING", expiresAt: registration.expiresAt }), { status: 200 }));
    vi.stubGlobal("fetch", fetchMock);
    const api = new AccountApi(createTransport("http://127.0.0.1:18080"));
    const result = await api.register(" Engineer_1 ", "test-password-123", true);
    expect(fetchMock.mock.calls[0][0]).toBe("/account-api/api/registrations");
    expect(JSON.parse(fetchMock.mock.calls[0][1].body)).toEqual({ username: "Engineer_1", password: "test-password-123", rulesAccepted: true });
    await api.status(result);
    expect(fetchMock.mock.calls[1][0]).toBe(`/account-api/api/registrations/${id}`);
    expect(fetchMock.mock.calls[1][1].headers).toEqual({ Authorization: `Bearer ${registration.pollingToken}` });
    expect(fetchMock.mock.calls[1][1].body).toBeUndefined();
    expect(fetchMock.mock.calls[0][1]).toMatchObject({ cache: "no-store", credentials: "omit", redirect: "error" });
    expect(JSON.stringify(localStorage)).not.toContain("test-password-123");
  });
  it("login calls backend and requires AUTHENTICATED with a platform UUID", async () => {
    const transport = vi.fn().mockResolvedValue({ status: 200, body: { status: "AUTHENTICATED", platformUserId: id, username: "engineer" } });
    expect((await new AccountApi(transport).login("engineer", "test-password-123")).platformUserId).toBe(id);
    expect(transport).toHaveBeenCalledWith({ operation: "login", body: { username: "engineer", password: "test-password-123" } }, undefined);
    transport.mockResolvedValue({ status: 200, body: { status: "PENDING", platformUserId: id } });
    await expect(new AccountApi(transport).login("engineer", "test-password-123")).rejects.toMatchObject({ code: "INVALID_RESPONSE" });
  });
  it.each([400, 401, 404, 409, 410, 429, 503, 500])("maps HTTP %s without exposing raw server messages", async status => {
    const api = new AccountApi(async () => ({ status, body: { message: "password=DO-NOT-EXPOSE" } }));
    try { await api.status(registration); throw new Error("Expected failure"); }
    catch (error) { expect(error).toBeInstanceOf(AccountError); expect((error as Error).message).not.toContain("DO-NOT-EXPOSE"); }
  });
  it("preserves safe backend error codes", async () => {
    const api = new AccountApi(async () => ({ status: 409, body: { code: "TELEGRAM_ALREADY_LINKED" } }));
    await expect(api.status(registration)).rejects.toMatchObject({ code: "TELEGRAM_ALREADY_LINKED" });
  });
  it.each(["constructor", "toString", "INTERNAL_DB_FAILURE"])("never renders an unknown error code %s", async code => {
    const api = new AccountApi(async () => ({ status: 500, body: { code, message: "private diagnostic" } }));
    await expect(api.status(registration)).rejects.toMatchObject({
      code: "BACKEND_ERROR", message: "Сейчас не получается подключиться. Попробуйте позже."
    });
  });
  it("validates unicode password code points/UTF-8 bytes and username", async () => {
    const transport = vi.fn().mockResolvedValue({ status: 201, body: registration });
    const api = new AccountApi(transport);
    await expect(api.register("name", "test-password-123", false)).rejects.toMatchObject({ code: "RULES_REQUIRED" });
    await expect(api.register("1name", "test-password-123", true)).rejects.toMatchObject({ code: "INVALID_USERNAME" });
    await expect(api.register("name", "😀".repeat(11), true)).rejects.toMatchObject({ code: "INVALID_PASSWORD" });
    await expect(api.register("name", "😀".repeat(19), true)).rejects.toMatchObject({ code: "INVALID_PASSWORD" });
    expect(transport).not.toHaveBeenCalled();
    await api.register("name", "😀".repeat(12), true);
    expect(transport).toHaveBeenCalledOnce();
  });
  it("rejects malformed registration/status and unsafe deep links", async () => {
    const transport = vi.fn().mockResolvedValue({ status: 201, body: { ...registration, telegramDeepLink: "javascript:alert(1)" } });
    const api = new AccountApi(transport);
    await expect(api.register("name", "test-password-123", true)).rejects.toMatchObject({ code: "INVALID_RESPONSE" });
    transport.mockResolvedValue({ status: 200, body: { state: "COMPLETED", expiresAt: registration.expiresAt } });
    await expect(api.status(registration)).rejects.toMatchObject({ code: "INVALID_RESPONSE" });
  });
  it("sanitizes connection errors and honors cancellation", async () => {
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new Error("password=secret URL=token")));
    const api = new AccountApi(createTransport("https://api.example.test"));
    await expect(api.login("name", "test-password-123")).rejects.toMatchObject({ code: "NETWORK_ERROR" });
    const controller = new AbortController(); controller.abort();
    await expect(api.status(registration, controller.signal)).rejects.toMatchObject({ name: "AbortError" });
  });
  it.each(["", "http://186.246.28.214:8080", "https://user:password@example.test", "https://example.test/api", "https://example.test?secret=x"])("fails closed for endpoint %s", value => {
    expect(() => validateEndpoint(value)).toThrow(AccountError);
  });
  it("allows HTTPS and loopback dev only, validates Telegram URL", () => {
    expect(validateEndpoint("https://api.example.test/")).toBe("https://api.example.test");
    expect(validateEndpoint("http://127.0.0.1:18080")).toBe("http://127.0.0.1:18080");
    expect(validateDeepLink(registration.telegramDeepLink)).toBe(true);
    expect(validateDeepLink(registration.telegramDeepLink + "&other=x")).toBe(false);
    expect(validateDeepLink(registration.telegramDeepLink.replace("t.me", "evil.test"))).toBe(false);
  });
  it("submits without an invitation even with an old system clock", async () => {
    const transport = vi.fn().mockResolvedValue({ status: 201, body: registration });
    const clock = vi.spyOn(Date, "now").mockReturnValue(0);
    try {
      await new AccountApi(transport).register("engineer", "test-password-123", true);
      expect(transport).toHaveBeenCalledWith({ operation: "register", body: { username: "engineer", password: "test-password-123", rulesAccepted: true } }, undefined);
    } finally { clock.mockRestore(); }
  });
});
