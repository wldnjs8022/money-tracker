/**
 * The 통계 page's periods: 일 · 주 · 월 · 연 · 기간. Pure date math on "YYYY-MM-DD" strings (Korea
 * time), so the URL, the request and the labels all agree and tests can cover every edge.
 * Weeks run Monday to Sunday.
 */
import type { StatsUnit } from "../../api/types";
import { addDays, addMonths, daysInMonth, isValidDate, MAX_DATE, MIN_DATE, monthOf, weekdayKo } from "../../lib/dates";

export const PERIOD_KINDS = ["day", "week", "month", "year", "range"] as const;
export type PeriodKind = (typeof PERIOD_KINDS)[number];
export type CalendarKind = Exclude<PeriodKind, "range">;

export const PERIOD_LABEL: Record<PeriodKind, string> = { day: "일", week: "주", month: "월", year: "연", range: "기간" };

/** Inclusive on both ends. */
export type Period = { kind: PeriodKind; from: string; to: string };

/** The API answers at most this many days at once. */
export const MAX_RANGE_DAYS = 3700;

const DAY_MS = 86_400_000;
const utc = (date: string) => Date.parse(`${date}T00:00:00Z`);

/** Days from `from` to `to`, both counted ("2026-11-01".."2026-11-30" → 30). */
export function daysBetween(from: string, to: string): number {
  return Math.round((utc(to) - utc(from)) / DAY_MS) + 1;
}

/** The Monday on or before `date`. */
export function weekStart(date: string): string {
  const sundayFirst = new Date(utc(date)).getUTCDay();
  return addDays(date, -((sundayFirst + 6) % 7));
}

/**
 * The day, week, month or year that holds `date`, kept inside the years the API takes: the week
 * that holds 2999-12-31 stops there rather than ask for 3000-01-xx.
 */
export function periodContaining(kind: CalendarKind, date: string): Period {
  const within = ({ from, to }: { from: string; to: string }): Period =>
    to < MIN_DATE || from > MAX_DATE
      ? { kind, from, to } // wholly outside (one step past a bound): left as is, so canGoPrev can tell
      : { kind, from: from < MIN_DATE ? MIN_DATE : from, to: to > MAX_DATE ? MAX_DATE : to };
  switch (kind) {
    case "day":
      return within({ from: date, to: date });
    case "week": {
      const from = weekStart(date);
      return within({ from, to: addDays(from, 6) });
    }
    case "month": {
      const month = monthOf(date);
      return within({ from: `${month}-01`, to: `${month}-${String(daysInMonth(month)).padStart(2, "0")}` });
    }
    case "year": {
      const year = date.slice(0, 4);
      return within({ from: `${year}-01-01`, to: `${year}-12-31` });
    }
  }
}

/** Puts a hand-made range in order and inside what the API answers (keeping the end). */
export function clampRange(from: string, to: string): Period {
  const [start, end] = from <= to ? [from, to] : [to, from];
  const clampedStart = daysBetween(start, end) > MAX_RANGE_DAYS ? addDays(end, -(MAX_RANGE_DAYS - 1)) : start;
  return { kind: "range", from: clampedStart, to: end };
}

/** The default 기간: the 30 days up to today. */
export function defaultRange(today: string): Period {
  return { kind: "range", from: addDays(today, -29), to: today };
}

/**
 * The period a URL asks for. `?period=month&date=2026-11-03` (any day inside it) or
 * `?period=range&from=…&to=…`. Missing or broken values fall back to this month, or the last 30 days.
 */
export function parsePeriod(params: URLSearchParams, today: string): Period {
  const raw = params.get("period");
  const kind: PeriodKind = PERIOD_KINDS.includes(raw as PeriodKind) ? (raw as PeriodKind) : "month";
  if (kind === "range") {
    const from = params.get("from");
    const to = params.get("to");
    return isValidDate(from) && isValidDate(to) ? clampRange(from, to) : defaultRange(today);
  }
  const date = params.get("date");
  return periodContaining(kind, isValidDate(date) ? date : today);
}

/** Search string for a period, without the "?". This month, the page's default, is just "". */
export function periodSearch(period: Period, today: string): string {
  const params = new URLSearchParams({ period: period.kind });
  if (period.kind === "range") {
    params.set("from", period.from);
    params.set("to", period.to);
  } else if (period.kind === "month" && contains(period, today)) {
    return "";
  } else {
    params.set("date", period.from);
  }
  return params.toString();
}

export function periodHref(period: Period, today: string): string {
  const search = periodSearch(period, today);
  return search ? `/stats?${search}` : "/stats";
}

export function contains(period: Period, date: string): boolean {
  return period.from <= date && date <= period.to;
}

/** One step back (-1) or ahead (1): a day, week, month or year; a 기간 moves by its own length. */
export function shiftPeriod(period: Period, delta: 1 | -1): Period {
  switch (period.kind) {
    case "day":
      return periodContaining("day", addDays(period.from, delta));
    case "week":
      return periodContaining("week", addDays(period.from, 7 * delta));
    case "month":
      return periodContaining("month", `${addMonths(monthOf(period.from), delta)}-01`);
    case "year":
      return periodContaining("year", `${Number(period.from.slice(0, 4)) + delta}-01-01`);
    case "range": {
      const length = daysBetween(period.from, period.to);
      return { kind: "range", from: addDays(period.from, length * delta), to: addDays(period.to, length * delta) };
    }
  }
}

/**
 * Stepping ahead stops at the period that holds today: nothing is recorded after it yet. A 기간
 * that reaches today (or a typed end after it) has nothing ahead either.
 */
export function canGoNext(period: Period, today: string): boolean {
  return shiftPeriod(period, 1).from <= today;
}

/**
 * The › step. A 기간 that would run past today ends at today instead, keeping its length, so it never
 * asks for days that haven't happened (a day, week, month or year is cut at today when requested).
 */
export function nextPeriod(period: Period, today: string): Period {
  const next = shiftPeriod(period, 1);
  if (next.kind !== "range" || next.to <= today) return next;
  return { kind: "range", from: addDays(today, -(daysBetween(period.from, period.to) - 1)), to: today };
}

/**
 * The ‹ step. A 기간 that would start before the first day the API takes starts on it instead,
 * keeping its length; a day, week, month or year before it doesn't exist (see canGoPrev).
 */
export function prevPeriod(period: Period): Period {
  const prev = shiftPeriod(period, -1);
  if (prev.kind !== "range" || prev.from >= MIN_DATE) return prev;
  return { kind: "range", from: MIN_DATE, to: addDays(MIN_DATE, daysBetween(period.from, period.to) - 1) };
}

/** Stepping back stops at 1900, the first year the API takes (‹ and [ are off there). */
export function canGoPrev(period: Period): boolean {
  const prev = prevPeriod(period);
  return prev.from >= MIN_DATE && prev.from < period.from;
}

/**
 * The same kind of period around the one being looked at: today when it's inside, else where the
 * current one starts. A 기간 starts as the days on screen: a period under way stops at today.
 */
export function switchKind(period: Period, kind: PeriodKind, today: string): Period {
  if (kind === "range") return { kind, ...requestRange(period, today) };
  return periodContaining(kind, contains(period, today) ? today : period.from);
}

/** The period that holds today, for the "back to now" link: 오늘 · 이번 주 · 이번 달 · 올해. */
export const CURRENT_WORD: Record<CalendarKind, string> = { day: "오늘", week: "이번 주", month: "이번 달", year: "올해" };

/**
 * The days actually asked for. A period still under way stops at today, so it is compared with the
 * same number of days before it, not with a whole period. A 기간 keeps the dates it was given.
 */
export function requestRange(period: Period, today: string): { from: string; to: string } {
  if (period.kind !== "range" && contains(period, today)) return { from: period.from, to: today };
  return { from: period.from, to: period.to };
}

/** Bucket size: 주·월 by day, 연 by month, 기간 by day up to 31 days, by week up to 185, else by month. */
export function unitFor(period: Period): StatsUnit {
  switch (period.kind) {
    case "day":
    case "week":
    case "month":
      return "day";
    case "year":
      return "month";
    case "range": {
      const days = daysBetween(period.from, period.to);
      return days <= 31 ? "day" : days <= 185 ? "week" : "month";
    }
  }
}

// ───────────────────────── Words ─────────────────────────

function md(date: string) {
  const [, m, d] = date.split("-").map(Number);
  return { m, d };
}

/** "11월 3일", with the year when it isn't `year`. */
function dateKo(date: string, year: string) {
  const { m, d } = md(date);
  return `${date.slice(0, 4) === year ? "" : `${Number(date.slice(0, 4))}년 `}${m}월 ${d}일`;
}

/** "11월 17일 – 23일", "11월 30일 – 12월 6일", "2025년 12월 29일 – 2026년 1월 4일". */
export function rangeKo(from: string, to: string, currentYear: string): string {
  if (from === to) return dateKo(from, currentYear);
  const [fromYear, toYear] = [from.slice(0, 4), to.slice(0, 4)];
  const a = md(from);
  const b = md(to);
  if (fromYear !== toYear) return `${Number(fromYear)}년 ${a.m}월 ${a.d}일 – ${Number(toYear)}년 ${b.m}월 ${b.d}일`;
  const prefix = fromYear === currentYear ? "" : `${Number(fromYear)}년 `;
  return a.m === b.m ? `${prefix}${a.m}월 ${a.d}일 – ${b.d}일` : `${prefix}${a.m}월 ${a.d}일 – ${b.m}월 ${b.d}일`;
}

/** The page title for a period: "11월 22일 토요일", "11월 17일 – 23일", "11월", "2026년", or the 기간. */
export function periodTitle(period: Period, today: string): string {
  const year = today.slice(0, 4);
  switch (period.kind) {
    case "day":
      return `${dateKo(period.from, year)} ${weekdayKo(period.from)}요일`;
    case "week":
      return rangeKo(period.from, period.to, year);
    case "month": {
      const [y, m] = period.from.split("-");
      return y === year ? `${Number(m)}월` : `${y}년 ${Number(m)}월`;
    }
    case "year":
      return `${period.from.slice(0, 4)}년`;
    case "range":
      return rangeKo(period.from, period.to, year);
  }
}

/**
 * What the comparison is against: the API's `previous` is the same number of days right before. A
 * single day reads 전날 and a whole week 전주; anything else names its length (직전 22일).
 */
export function previousWord(kind: PeriodKind, days: number): string {
  if (days === 1) return "전날";
  if (kind === "week" && days === 7) return "전주";
  return `직전 ${days.toLocaleString("ko-KR")}일`;
}

/** Axis label of a bucket: "3" (day of month), "월" (weekday) in a week, "11/17" for a week, "11월" or "26.11". */
export function bucketTick(start: string, unit: StatsUnit, kind: PeriodKind): string {
  const { m, d } = md(start);
  if (unit === "day") return kind === "week" ? weekdayKo(start) : kind === "month" ? String(d) : `${m}/${d}`;
  if (unit === "week") return `${m}/${d}`;
  return kind === "range" ? `${start.slice(2, 4)}.${m}` : `${m}월`; // a range can span years
}

/** Tooltip title of a bucket: "11월 3일 (월)", "11월 17일 – 23일", "2026년 11월". */
export function bucketTitle(start: string, end: string, unit: StatsUnit, currentYear: string): string {
  if (unit === "day") return `${dateKo(start, currentYear)} (${weekdayKo(start)})`;
  if (unit === "week") return rangeKo(start, end, currentYear);
  const [y, m] = start.split("-");
  return `${y}년 ${Number(m)}월`;
}
