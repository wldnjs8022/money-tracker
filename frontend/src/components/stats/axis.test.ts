import { describe, expect, it } from "vitest";
import { axisKRW, niceCeil, niceRound, sqrtTicks } from "./axis";

describe("square-root axis ticks", () => {
  it("rounds the top up and spreads the ticks", () => {
    expect(niceCeil(24_500)).toBe(25_000);
    expect(niceCeil(3_200_000)).toBe(4_000_000);
    expect(niceRound(2_778)).toBe(3_000);
    expect(sqrtTicks(24_500)).toEqual([0, 3_000, 10_000, 25_000]);
    expect(sqrtTicks(0)).toEqual([0]);
  });

  it("never repeats a tick", () => {
    for (const max of [1, 7, 99, 1_234, 55_555, 3_200_000, 987_654_321]) {
      const ticks = sqrtTicks(max);
      expect(new Set(ticks.map(axisKRW)).size).toBe(ticks.length);
      expect(ticks.at(-1)).toBeGreaterThanOrEqual(max);
    }
  });
});

describe("axisKRW", () => {
  it("writes won compactly without collapsing neighbours", () => {
    expect(axisKRW(3_000)).toBe("3,000");
    expect(axisKRW(10_000)).toBe("1만");
    expect(axisKRW(15_000)).toBe("1.5만");
    expect(axisKRW(1_250_000)).toBe("125만");
    expect(axisKRW(120_000_000)).toBe("1.2억");
    expect(axisKRW(-25_000)).toBe("−2.5만");
  });
});
