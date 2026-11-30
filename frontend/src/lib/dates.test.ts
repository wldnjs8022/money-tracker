import { describe, expect, it } from "vitest";
import { addDays, addMonths, isValidDate, isValidMonth, todayKST } from "./dates";

describe("isValidDate", () => {
  it("takes whole calendar dates", () => {
    expect(isValidDate("2026-11-22")).toBe(true);
    expect(isValidDate("2028-02-29")).toBe(true);
    expect(isValidDate("2026-02-29")).toBe(false);
    expect(isValidDate("2026-11-31")).toBe(false);
    expect(isValidDate("2026-1-05")).toBe(false);
    expect(isValidDate("2026-11-22T00:00")).toBe(false);
    expect(isValidDate(20261122)).toBe(false);
    expect(isValidDate(null)).toBe(false);
  });

  it("only in the years the API takes, 1900 to 2999", () => {
    expect(isValidDate("1900-01-01")).toBe(true);
    expect(isValidDate("2999-12-31")).toBe(true);
    expect(isValidDate("1899-12-31")).toBe(false);
    expect(isValidDate("3000-01-01")).toBe(false);
    expect(isValidDate("9999-12-31")).toBe(false);
    expect(isValidDate("0000-01-01")).toBe(false);
    expect(isValidDate("0002-11-22")).toBe(false); // a year typed digit by digit
  });
});

describe("isValidMonth", () => {
  it("takes YYYY-MM in the years the API takes", () => {
    expect(isValidMonth("2026-11")).toBe(true);
    expect(isValidMonth("1900-01")).toBe(true);
    expect(isValidMonth("2999-12")).toBe(true);
    expect(isValidMonth("2026-13")).toBe(false);
    expect(isValidMonth("2026-00")).toBe(false);
    expect(isValidMonth("1899-12")).toBe(false);
    expect(isValidMonth("3000-01")).toBe(false);
    expect(isValidMonth("9999-12")).toBe(false);
    expect(isValidMonth("0000-01")).toBe(false);
    expect(isValidMonth("2026-11-01")).toBe(false);
  });
});

describe("date math", () => {
  it("steps days and months across year ends", () => {
    expect(addDays("2026-12-31", 1)).toBe("2027-01-01");
    expect(addDays("2028-03-01", -1)).toBe("2028-02-29");
    expect(addMonths("2026-01", -1)).toBe("2025-12");
    expect(addMonths("2026-11", 2)).toBe("2027-01");
  });

  it("names today in Korea time, not UTC", () => {
    // 23:30 UTC on Nov 21 is 08:30 on Nov 22 in Seoul.
    expect(todayKST(new Date("2026-11-21T23:30:00Z"))).toBe("2026-11-22");
    expect(todayKST(new Date("2026-11-22T14:59:59Z"))).toBe("2026-11-22");
    expect(todayKST(new Date("2026-11-22T15:00:00Z"))).toBe("2026-11-23");
  });
});
