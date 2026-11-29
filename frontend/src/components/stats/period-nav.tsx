import { CaretLeftIcon, CaretRightIcon, WarningCircleIcon } from "@phosphor-icons/react";
import { useEffect, useEffectEvent, useId, useState } from "react";
import { Link, useNavigate } from "react-router";
import { Kbd } from "@/components/common";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { tabPillVariants } from "@/components/ui/tabs";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip";
import { DATE_RANGE_HINT, isCalendarDate, isValidDate, MAX_DATE, MIN_DATE } from "@/lib/dates";
import { useHotkeys } from "@/lib/hotkeys";
import { cn } from "@/lib/utils";
import {
  canGoNext,
  canGoPrev,
  clampRange,
  contains,
  CURRENT_WORD,
  nextPeriod,
  PERIOD_KINDS,
  PERIOD_LABEL,
  periodContaining,
  periodHref,
  prevPeriod,
  switchKind,
  type Period,
} from "./period";

const arrow =
  "flex h-full w-9 shrink-0 items-center justify-center text-ink-3 transition-colors duration-150 outline-none focus-ring first:rounded-l-[8px] last:rounded-r-[8px]";
const ARROW_HOVER = "hover:bg-muted hover:text-foreground";

/** Names of the ‹ and › steps, for their labels and tooltips. */
const STEP_LABEL: Record<Period["kind"], [string, string]> = {
  day: ["전날", "다음 날"],
  week: ["이전 주", "다음 주"],
  month: ["이전 달", "다음 달"],
  year: ["이전 해", "다음 해"],
  range: ["이전 기간", "다음 기간"],
};

/** 일 · 주 · 월 · 연 · 기간 as link pills (the URL holds the period), like the 기록 view tabs. */
export function PeriodTabs({ period, today }: { period: Period; today: string }) {
  return (
    <nav aria-label="기간 단위" className="flex flex-wrap gap-1.5">
      {PERIOD_KINDS.map((kind) => {
        const active = period.kind === kind;
        return (
          <Link
            key={kind}
            to={periodHref(switchKind(period, kind, today), today)}
            replace
            aria-current={active ? "page" : undefined}
            className={tabPillVariants({ active })}
          >
            {PERIOD_LABEL[kind]}
          </Link>
        );
      })}
    </nav>
  );
}

/**
 * ‹ period › in one hairline group with [ and ] shortcuts, and a link back to the period that holds
 * today when away (오늘 · 이번 주 · 이번 달 · 올해). A 기간 steps by its own length; › stops at today
 * and ‹ at 1900, the first year the API takes.
 */
export function PeriodStepper({ period, today, label }: { period: Period; today: string; label: string }) {
  const navigate = useNavigate();
  const prev = prevPeriod(period);
  const prevAllowed = canGoPrev(period);
  const next = nextPeriod(period, today);
  const nextAllowed = canGoNext(period, today);
  const nowKind = period.kind === "range" ? null : period.kind;
  const now = nowKind && !contains(period, today) ? periodContaining(nowKind, today) : null;
  const [prevLabel, nextLabel] = STEP_LABEL[period.kind];

  useHotkeys({
    "[": () => {
      if (prevAllowed) void navigate(periodHref(prev, today));
    },
    "]": () => {
      if (nextAllowed) void navigate(periodHref(next, today));
    },
  });

  return (
    <div className="flex items-center gap-1">
      <div className="flex h-10 items-center rounded-[9px] border border-line bg-card">
        {prevAllowed ? (
          <Tooltip>
            <TooltipTrigger asChild>
              <Link to={periodHref(prev, today)} aria-label={prevLabel} aria-keyshortcuts="[" className={cn(arrow, ARROW_HOVER)}>
                <CaretLeftIcon aria-hidden weight="bold" className="size-3.5" />
              </Link>
            </TooltipTrigger>
            <TooltipContent>
              {prevLabel} <Kbd>[</Kbd>
            </TooltipContent>
          </Tooltip>
        ) : (
          <span aria-hidden className={cn(arrow, "text-ink-4")}>
            <CaretLeftIcon weight="bold" className="size-3.5" />
          </span>
        )}
        <span className="min-w-[6.75rem] px-1 text-center text-sm font-bold tracking-[-0.02em] whitespace-nowrap tabular-nums">
          {label}
        </span>
        {nextAllowed ? (
          <Tooltip>
            <TooltipTrigger asChild>
              <Link to={periodHref(next, today)} aria-label={nextLabel} aria-keyshortcuts="]" className={cn(arrow, ARROW_HOVER)}>
                <CaretRightIcon aria-hidden weight="bold" className="size-3.5" />
              </Link>
            </TooltipTrigger>
            <TooltipContent>
              {nextLabel} <Kbd>]</Kbd>
            </TooltipContent>
          </Tooltip>
        ) : (
          <span aria-hidden className={cn(arrow, "text-ink-4")}>
            <CaretRightIcon weight="bold" className="size-3.5" />
          </span>
        )}
      </div>
      {nowKind && now && (
        <Link
          to={periodHref(now, today)}
          className="inline-flex h-10 items-center rounded-[9px] px-2.5 text-[13px] font-semibold text-ink-2 transition-colors duration-150 outline-none focus-ring hover:bg-muted hover:text-foreground"
        >
          {CURRENT_WORD[nowKind]}
        </Link>
      )}
    </div>
  );
}

/**
 * 기간's two dates. The URL follows a settled edit (half a second, or leaving the field), so typing
 * a year digit by digit doesn't load every year on the way. A settled date outside the years the API
 * takes stays in its field with a line saying why, and the period on screen stays as it was.
 */
export function RangeFields({ period, today }: { period: Period; today: string }) {
  const navigate = useNavigate();
  const id = useId();
  const [from, setFrom] = useState(period.from);
  const [to, setTo] = useState(period.to);
  const [outside, setOutside] = useState(false);
  const [seen, setSeen] = useState(period);
  if (seen.from !== period.from || seen.to !== period.to) {
    // Stepped with ‹ › or a link: the fields show the new dates.
    setSeen(period);
    setFrom(period.from);
    setTo(period.to);
    setOutside(false);
  }

  /**
   * Follows the fields once both hold whole dates in the years the API takes. `typing` is the settle
   * timer, while a year may still be on its way (Chrome passes through 0002, 0020 and 0202 as 2025 is
   * typed), so only a four-digit year outside them is called out then; leaving a field or Enter
   * checks fully.
   */
  const commit = (typing = false) => {
    const outsideYears = (value: string) => {
      const year = Number(value.slice(0, 4));
      return isCalendarDate(value) && !isValidDate(value) && (!typing || year >= 1000);
    };
    const bad = outsideYears(from) || outsideYears(to);
    setOutside(bad);
    if (!isValidDate(from) || !isValidDate(to)) return;
    const next = clampRange(from, to);
    if (next.from === period.from && next.to === period.to) return;
    void navigate(periodHref(next, today), { replace: true });
  };
  const commitSettled = useEffectEvent(() => commit(true));
  const commitOnEnter = (event: React.KeyboardEvent) => {
    if (event.key === "Enter") commit();
  };
  useEffect(() => {
    const timer = setTimeout(() => commitSettled(), 500);
    return () => clearTimeout(timer);
  }, [from, to]);

  return (
    <div className="flex flex-wrap items-end gap-2">
      <div className="space-y-1.5">
        <Label htmlFor={`${id}-from`}>시작</Label>
        <Input
          id={`${id}-from`}
          type="date"
          value={from}
          // The same bounds on both fields: a bound taken from the other field makes Chrome wrap the
          // year on ↑/↓ (2026 → 2999). clampRange puts the two dates in order anyway.
          min={MIN_DATE}
          max={MAX_DATE}
          aria-invalid={outside && isCalendarDate(from) && !isValidDate(from) ? true : undefined}
          onChange={(event) => {
            setFrom(event.target.value);
            setOutside(false);
          }}
          onBlur={() => commit()}
          onKeyDown={commitOnEnter}
          className="h-10 w-[150px]"
        />
      </div>
      <span aria-hidden className="pb-2.5 text-ink-3">
        –
      </span>
      <div className="space-y-1.5">
        <Label htmlFor={`${id}-to`}>끝</Label>
        <Input
          id={`${id}-to`}
          type="date"
          value={to}
          min={MIN_DATE}
          max={MAX_DATE}
          aria-invalid={outside && isCalendarDate(to) && !isValidDate(to) ? true : undefined}
          onChange={(event) => {
            setTo(event.target.value);
            setOutside(false);
          }}
          onBlur={() => commit()}
          onKeyDown={commitOnEnter}
          className="h-10 w-[150px]"
        />
      </div>
      {outside && (
        <p role="alert" className="flex basis-full items-start gap-1.5 text-[13px] font-medium text-destructive">
          <WarningCircleIcon aria-hidden weight="bold" className="mt-px size-4 shrink-0" />
          {DATE_RANGE_HINT}
        </p>
      )}
    </div>
  );
}
