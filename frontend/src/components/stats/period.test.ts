import { describe, expect, it } from "vitest";
import {
  bucketTick,
  bucketTitle,
  canGoNext,
  canGoPrev,
  clampRange,
  daysBetween,
  MAX_RANGE_DAYS,
  nextPeriod,
  parsePeriod,
  periodContaining,
  periodHref,
  periodTitle,
  prevPeriod,
  previousWord,
  rangeKo,
  requestRange,
  shiftPeriod,
  switchKind,
  unitFor,
  weekStart,
} from "./period";

const TODAY = "2026-11-22"; // a Sunday

describe("periodContaining", () => {
  it("runs weeks Monday to Sunday", () => {
    expect(weekStart("2026-11-22")).toBe("2026-11-16"); // Sunday → the Monday before
    expect(weekStart("2026-11-16")).toBe("2026-11-16"); // a Monday is its own start
    expect(periodContaining("week", "2026-11-19")).toEqual({ kind: "week", from: "2026-11-16", to: "2026-11-22" });
  });

  it("crosses months and years for a week", () => {
    expect(periodContaining("week", "2026-01-01")).toEqual({ kind: "week", from: "2025-12-29", to: "2026-01-04" });
  });

  it("knows month lengths, leap February included", () => {
    expect(periodContaining("month", "2028-02-10")).toEqual({ kind: "month", from: "2028-02-01", to: "2028-02-29" });
    expect(periodContaining("month", "2026-02-10").to).toBe("2026-02-28");
    expect(periodContaining("year", "2026-07-04")).toEqual({ kind: "year", from: "2026-01-01", to: "2026-12-31" });
    expect(periodContaining("day", "2026-07-04")).toEqual({ kind: "day", from: "2026-07-04", to: "2026-07-04" });
  });
});

describe("parsePeriod", () => {
  const parse = (search: string) => parsePeriod(new URLSearchParams(search), TODAY);

  it("defaults to this month", () => {
    expect(parse("")).toEqual({ kind: "month", from: "2026-11-01", to: "2026-11-30" });
    expect(parse("period=nonsense&date=2026-02-30")).toEqual({ kind: "month", from: "2026-11-01", to: "2026-11-30" });
  });

  it("takes any day inside a period", () => {
    expect(parse("period=week&date=2026-11-04")).toEqual({ kind: "week", from: "2026-11-02", to: "2026-11-08" });
    expect(parse("period=year&date=2025-05-05")).toEqual({ kind: "year", from: "2025-01-01", to: "2025-12-31" });
    expect(parse("period=day&date=bad")).toEqual({ kind: "day", from: TODAY, to: TODAY });
  });

  it("orders a range and falls back to the last 30 days", () => {
    expect(parse("period=range&from=2026-11-10&to=2026-09-01")).toEqual({ kind: "range", from: "2026-09-01", to: "2026-11-10" });
    expect(parse("period=range&from=2026-11-10")).toEqual({ kind: "range", from: "2026-10-24", to: TODAY });
  });

  it("treats years the API refuses (outside 1900–2999) like any broken date", () => {
    expect(parse("period=day&date=9999-12-31")).toEqual({ kind: "day", from: TODAY, to: TODAY });
    expect(parse("period=month&date=0000-01-01")).toEqual({ kind: "month", from: "2026-11-01", to: "2026-11-30" });
    expect(parse("period=range&from=1899-12-31&to=2026-11-10")).toEqual({ kind: "range", from: "2026-10-24", to: TODAY });
    expect(parse("period=year&date=2999-06-01")).toEqual({ kind: "year", from: "2999-01-01", to: "2999-12-31" });
  });
});

describe("clampRange", () => {
  it("keeps the end and at most the API's span", () => {
    const range = clampRange("2000-01-01", "2026-11-22");
    expect(range.to).toBe("2026-11-22");
    expect(daysBetween(range.from, range.to)).toBe(MAX_RANGE_DAYS);
  });
});

describe("periodHref", () => {
  it("leaves this month out of the URL and names any other period", () => {
    expect(periodHref(periodContaining("month", TODAY), TODAY)).toBe("/stats");
    expect(periodHref(periodContaining("month", "2026-10-03"), TODAY)).toBe("/stats?period=month&date=2026-10-01");
    expect(periodHref(periodContaining("week", TODAY), TODAY)).toBe("/stats?period=week&date=2026-11-16");
    expect(periodHref({ kind: "range", from: "2026-09-01", to: "2026-11-10" }, TODAY)).toBe(
      "/stats?period=range&from=2026-09-01&to=2026-11-10",
    );
  });
});

describe("shiftPeriod", () => {
  it("steps by the period's own size", () => {
    expect(shiftPeriod(periodContaining("day", "2026-03-01"), -1).from).toBe("2026-02-28");
    expect(shiftPeriod(periodContaining("week", "2026-11-16"), 1).from).toBe("2026-11-23");
    expect(shiftPeriod(periodContaining("month", "2026-01-15"), -1)).toEqual({ kind: "month", from: "2025-12-01", to: "2025-12-31" });
    expect(shiftPeriod(periodContaining("year", "2026-01-15"), -1).from).toBe("2025-01-01");
    expect(shiftPeriod({ kind: "range", from: "2026-11-01", to: "2026-11-10" }, -1)).toEqual({
      kind: "range",
      from: "2026-10-22",
      to: "2026-10-31",
    });
  });

  it("stops ahead at the period that holds today", () => {
    expect(canGoNext(periodContaining("month", TODAY), TODAY)).toBe(false);
    expect(canGoNext(periodContaining("month", "2026-10-10"), TODAY)).toBe(true);
    expect(canGoNext(periodContaining("day", TODAY), TODAY)).toBe(false);
    expect(canGoNext(periodContaining("week", "2026-11-10"), TODAY)).toBe(true);
    // A 기간 that reaches today, or was typed to end after it, has nothing ahead.
    expect(canGoNext({ kind: "range", from: "2026-11-16", to: TODAY }, TODAY)).toBe(false);
    expect(canGoNext({ kind: "range", from: "2026-11-01", to: "2026-12-31" }, TODAY)).toBe(false);
    expect(canGoNext({ kind: "range", from: "2026-11-15", to: "2026-11-21" }, TODAY)).toBe(true);
  });

  it("ends a 기간 stepped ahead at today, keeping its length", () => {
    const next = nextPeriod({ kind: "range", from: "2026-11-15", to: "2026-11-21" }, TODAY);
    expect(next).toEqual({ kind: "range", from: "2026-11-16", to: TODAY });
    expect(canGoNext(next, TODAY)).toBe(false);
    expect(nextPeriod({ kind: "range", from: "2026-10-02", to: "2026-10-31" }, TODAY)).toEqual({
      kind: "range",
      from: "2026-10-24",
      to: TODAY,
    });
    // Entirely in the past: a plain step.
    expect(nextPeriod({ kind: "range", from: "2026-10-01", to: "2026-10-10" }, TODAY)).toEqual({
      kind: "range",
      from: "2026-10-11",
      to: "2026-10-20",
    });
    // A calendar period steps whole; the request stops it at today.
    expect(nextPeriod(periodContaining("month", "2026-10-10"), TODAY)).toEqual(periodContaining("month", TODAY));
  });
});

describe("the years the API takes (1900–2999)", () => {
  it("cuts the week that holds 2999-12-31 at it, so nothing asks for 3000", () => {
    expect(periodContaining("week", "2999-12-31")).toEqual({ kind: "week", from: "2999-12-30", to: "2999-12-31" });
    expect(parsePeriod(new URLSearchParams("period=week&date=2999-12-31"), TODAY)).toEqual({
      kind: "week",
      from: "2999-12-30",
      to: "2999-12-31",
    });
    expect(switchKind(periodContaining("day", "2999-12-31"), "week", TODAY).to).toBe("2999-12-31");
    expect(periodContaining("week", "1900-01-03")).toEqual({ kind: "week", from: "1900-01-01", to: "1900-01-07" });
  });

  it("stops stepping back at 1900", () => {
    expect(canGoPrev(periodContaining("day", "1900-01-01"))).toBe(false);
    expect(canGoPrev(periodContaining("week", "1900-01-01"))).toBe(false);
    expect(canGoPrev(periodContaining("month", "1900-01-15"))).toBe(false);
    expect(canGoPrev(periodContaining("year", "1900-06-01"))).toBe(false);
    expect(canGoPrev(periodContaining("month", "1900-02-15"))).toBe(true);
    expect(prevPeriod(periodContaining("month", "1900-02-15"))).toEqual(periodContaining("month", "1900-01-01"));
    expect(canGoPrev(periodContaining("month", TODAY))).toBe(true);
  });

  it("starts a 기간 stepped back past 1900 on its first day, keeping the length", () => {
    expect(prevPeriod({ kind: "range", from: "1900-01-05", to: "1900-01-10" })).toEqual({
      kind: "range",
      from: "1900-01-01",
      to: "1900-01-06",
    });
    expect(canGoPrev({ kind: "range", from: "1900-01-05", to: "1900-01-10" })).toBe(true);
    expect(canGoPrev({ kind: "range", from: "1900-01-01", to: "1900-01-10" })).toBe(false);
  });
});

describe("switchKind", () => {
  it("keeps today when it is inside, else the period's start", () => {
    expect(switchKind(periodContaining("month", TODAY), "week", TODAY)).toEqual(periodContaining("week", TODAY));
    expect(switchKind(periodContaining("month", "2026-09-10"), "day", TODAY)).toEqual(periodContaining("day", "2026-09-01"));
    expect(switchKind(periodContaining("month", "2026-09-10"), "range", TODAY)).toEqual({
      kind: "range",
      from: "2026-09-01",
      to: "2026-09-30",
    });
  });

  it("starts a 기간 from the days on screen, so one under way stops at today", () => {
    expect(switchKind(periodContaining("month", TODAY), "range", TODAY)).toEqual({
      kind: "range",
      from: "2026-11-01",
      to: TODAY,
    });
    expect(switchKind(periodContaining("year", TODAY), "range", TODAY)).toEqual({
      kind: "range",
      from: "2026-01-01",
      to: TODAY,
    });
    // Already a 기간 (even one typed to end later): it stays as it is.
    const typed = { kind: "range", from: "2026-11-01", to: "2026-12-31" } as const;
    expect(switchKind(typed, "range", TODAY)).toEqual(typed);
  });
});

describe("requestRange and unitFor", () => {
  it("stops a period under way at today, so it compares like with like", () => {
    expect(requestRange(periodContaining("month", TODAY), TODAY)).toEqual({ from: "2026-11-01", to: TODAY });
    expect(requestRange(periodContaining("month", "2026-10-01"), TODAY)).toEqual({ from: "2026-10-01", to: "2026-10-31" });
    expect(requestRange({ kind: "range", from: "2026-11-01", to: "2026-12-31" }, TODAY).to).toBe("2026-12-31");
  });

  it("buckets by day, week or month", () => {
    expect(unitFor(periodContaining("week", TODAY))).toBe("day");
    expect(unitFor(periodContaining("month", TODAY))).toBe("day");
    expect(unitFor(periodContaining("year", TODAY))).toBe("month");
    expect(unitFor({ kind: "range", from: "2026-11-01", to: "2026-12-01" })).toBe("day"); // 31 days
    expect(unitFor({ kind: "range", from: "2026-11-01", to: "2026-12-02" })).toBe("week");
    expect(unitFor({ kind: "range", from: "2026-01-01", to: "2026-07-04" })).toBe("week"); // 185 days
    expect(unitFor({ kind: "range", from: "2026-01-01", to: "2026-07-05" })).toBe("month");
  });
});

describe("words", () => {
  it("titles each kind of period", () => {
    expect(periodTitle(periodContaining("day", TODAY), TODAY)).toBe("11월 22일 일요일");
    expect(periodTitle(periodContaining("week", TODAY), TODAY)).toBe("11월 16일 – 22일");
    expect(periodTitle(periodContaining("week", "2026-12-01"), TODAY)).toBe("11월 30일 – 12월 6일");
    expect(periodTitle(periodContaining("month", TODAY), TODAY)).toBe("11월");
    expect(periodTitle(periodContaining("month", "2025-03-03"), TODAY)).toBe("2025년 3월");
    expect(periodTitle(periodContaining("year", TODAY), TODAY)).toBe("2026년");
    expect(periodTitle(periodContaining("day", "2025-12-31"), TODAY)).toBe("2025년 12월 31일 수요일");
  });

  it("writes ranges across months and years", () => {
    expect(rangeKo("2025-12-29", "2026-01-04", "2026")).toBe("2025년 12월 29일 – 2026년 1월 4일");
    expect(rangeKo("2025-03-01", "2025-03-09", "2026")).toBe("2025년 3월 1일 – 9일");
    expect(rangeKo("2026-03-01", "2026-03-01", "2026")).toBe("3월 1일");
  });

  it("names the comparison honestly", () => {
    expect(previousWord("day", 1)).toBe("전날");
    expect(previousWord("week", 7)).toBe("전주");
    expect(previousWord("week", 6)).toBe("직전 6일");
    expect(previousWord("year", 1365)).toBe("직전 1,365일");
  });

  it("labels buckets", () => {
    expect(bucketTick("2026-11-17", "day", "week")).toBe("화");
    expect(bucketTick("2026-11-17", "day", "month")).toBe("17");
    expect(bucketTick("2026-11-17", "day", "range")).toBe("11/17");
    expect(bucketTick("2026-11-16", "week", "range")).toBe("11/16");
    expect(bucketTick("2026-11-01", "month", "year")).toBe("11월");
    expect(bucketTick("2025-11-01", "month", "range")).toBe("25.11");
    expect(bucketTitle("2026-11-17", "2026-11-17", "day", "2026")).toBe("11월 17일 (화)");
    expect(bucketTitle("2026-11-16", "2026-11-22", "week", "2026")).toBe("11월 16일 – 22일");
    expect(bucketTitle("2026-11-01", "2026-11-30", "month", "2026")).toBe("2026년 11월");
  });
});
