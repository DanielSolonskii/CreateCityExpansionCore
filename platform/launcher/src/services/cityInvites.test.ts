import { describe, it, expect } from "vitest";
import { boardError, cityId, parseBoard, validNote, canRecruit } from "./cityInvites";

const id = "40fffceb-a1d4-48b3-aafa-944dc2ec8e85";
const city = { id, name: "Порт", level: 2, residents: 12, colorRgb: 0, specialty: "community", expiresAt: 1800000000000 };
const board = { current: true, cities: [city], mine: [{ ...city, role: "OWNER" }],
  applied: [id], starterCity: id, hasCharacter: true };

describe("City board contract", () => {
  it("discards private details in guest responses and hides outdated actions", () => {
    expect(parseBoard(board, false)).toEqual({ current: true, cities: [city],
      mine: [], applied: [], starterCity: null, hasCharacter: false });
    expect(parseBoard({ ...board, current: false }, true)).toMatchObject({ cities: [], mine: [], applied: [] });
    expect(parseBoard(board, true)).toEqual(board);
  });
  it("allows closed cities only in the player's memberships", () => {
    const closed = { ...city, role: "RESIDENT", specialty: null, expiresAt: null };
    expect(parseBoard({ ...board, mine: [closed] }, true).mine).toEqual([closed]);
    expect(() => parseBoard({ ...board, cities: [closed] }, true)).toThrow();
  });
  it("rejects malformed or oversized responses before rendering", () => {
    for (const patch of [{id: id.toUpperCase()}, {id: id + "/post"}, {name: " "}, {level: -1}, {residents: 2.5},
      {colorRgb: 0x1000000}, {specialty: "constructor"}, {expiresAt: "never"}]) {
      expect(() => parseBoard({ ...board, cities: [{ ...city, ...patch }] }, true)).toThrow();
    }
    expect(() => parseBoard({ ...board, cities: Array(1001).fill(city) }, false)).toThrow();
    expect(() => parseBoard({ ...board, applied: [123] }, true)).toThrow();
    expect(cityId("{" + id + "}")).toBe(false);
    expect(boardError("private log and paths")).not.toContain("private");
  });
  it("enforces the application limits and the three management roles", () => {
    expect(validNote("🚂".repeat(80))).toBe(true);
    for (const value of ["", "  ", "два\nслова", "§c", "текст\u200b", "🚂".repeat(81)]) expect(validNote(value)).toBe(false);
    for (const role of ["OWNER", "ADMIN", "BUILDER"]) expect(canRecruit(role)).toBe(true);
    for (const role of ["RESIDENT", "ENGINEER", "TREASURER", "OPERATOR_MANAGER", "unknown"]) expect(canRecruit(role)).toBe(false);
  });
});
