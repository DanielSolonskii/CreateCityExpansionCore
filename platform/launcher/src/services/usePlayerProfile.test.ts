import { act, cleanup, renderHook, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { loadProfile } from "./profileGateway";
import { usePlayerProfile } from "./usePlayerProfile";

const invoke = vi.hoisted(() => vi.fn());
vi.mock("@tauri-apps/api/core", () => ({ invoke }));
afterEach(() => { cleanup(); invoke.mockReset(); });

const first = "12345678-1234-1234-1234-123456789abc";
const second = "12345678-1234-1234-1234-123456789abd";
const profile = {
  platformUserId: first, username: "Engineer", minecraftUuid: "12345678-1234-1234-1234-123456789abe",
  registeredAt: "2026-10-01T08:00:00Z", cityState: "CURRENT", city: "Порт", role: "ENGINEER",
  cityObservedAt: "2026-11-01T09:00:00Z", statsObservedAt: null, playTicks: null,
  cities: [{ name: "Порт", role: "ENGINEER", residents: 8, level: 3, plots: 12, blocks: 700 }],
};

it("rejects a different owner and malformed city or observation data", async () => {
  invoke.mockResolvedValueOnce({ profile });
  await expect(loadProfile(second)).rejects.toThrow("PROFILE_UNAUTHORIZED");
  for (const delta of [{cities:[{...profile.cities[0], residents:-1}]}, {statsObservedAt:"bad"}, {about: "x".repeat(181)}]) {
    invoke.mockResolvedValueOnce({ profile: {...profile, ...delta} });
    await expect(loadProfile(first)).rejects.toThrow();
  }
});

it("ignores a late profile after changing accounts", async () => {
  let finish!: (value: unknown) => void;
  invoke.mockReturnValueOnce(new Promise(resolve => { finish = resolve; }));
  invoke.mockResolvedValueOnce({profile:{...profile, platformUserId:second, username:"Resident"}});
  const view = renderHook(owner => usePlayerProfile(owner), {initialProps:first});
  view.rerender(second);
  await waitFor(() => expect(view.result.current.result?.profile.username).toBe("Resident"));
  await act(async () => finish({profile}));
  expect(view.result.current.result?.profile.username).toBe("Resident");
  view.rerender("");
  expect(view.result.current.result).toBeUndefined();
});

it("keeps data during a temporary outage and clears it on revocation", async () => {
  invoke.mockResolvedValueOnce({profile}).mockRejectedValueOnce("offline").mockRejectedValueOnce("PROFILE_UNAUTHORIZED");
  const { result } = renderHook(() => usePlayerProfile(first));
  await waitFor(() => expect(result.current.result?.profile).toEqual(profile));
  act(() => result.current.retry());
  await waitFor(() => expect(result.current.error).toBe("offline"));
  expect(result.current.result?.profile).toEqual(profile);
  act(() => result.current.retry());
  await waitFor(() => expect(result.current.error).toBe("denied"));
  expect(result.current.result).toBeUndefined();
});
