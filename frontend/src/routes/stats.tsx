import { ChartBarIcon, ReceiptIcon } from "@phosphor-icons/react";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { useSearchParams } from "react-router";
import { fetchStats, fetchTransactions } from "@/api/queries";
import type { Stats, TransactionRow } from "@/api/types";
import { useDocumentTitle } from "@/app/document-title";
import { BigWon, EmptyState, PageHeader } from "@/components/common";
import { Figure, Panel, PanelLink } from "@/components/dashboard/panel";
import { RecordRow } from "@/components/dashboard/recent-records";
import { CategoryShare } from "@/components/stats/category-share";
import { PeriodStepper, PeriodTabs, RangeFields } from "@/components/stats/period-nav";
import {
  bucketTick,
  bucketTitle,
  parsePeriod,
  periodTitle,
  previousWord,
  rangeKo,
  requestRange,
  unitFor,
  type Period,
} from "@/components/stats/period";
import { BarKey, FlowChart, WorthChart, type FlowPoint, type WorthPoint } from "@/components/stats/stats-charts";
import { StatsKpis } from "@/components/stats/stats-kpis";
import { Skeleton } from "@/components/ui/skeleton";
import { formatDateKo, monthOf, todayKST } from "@/lib/dates";
import { josa } from "@/lib/josa";
import { formatKRW } from "@/lib/money";
import { cn } from "@/lib/utils";

/*
 * 통계: one period at a time (일 · 주 · 월 · 연 · 기간) inside the window's default scrolling column.
 * Header (period + its controls) → KPI strip → 수입·지출 비교 | 카테고리별 비중 → 잔액 추이.
 * A day lists its records instead of a one-bar chart. The URL holds the period; while the next one
 * loads, the last one stays on screen, dimmed.
 */
export function StatsRoute() {
  useDocumentTitle("통계");
  const [searchParams] = useSearchParams();
  const today = todayKST();
  const period = parsePeriod(searchParams, today);
  const range = requestRange(period, today);
  const unit = unitFor(period);

  const page = useQuery({
    queryKey: ["stats-page", period.kind, range.from, range.to, unit],
    queryFn: async () => {
      const [stats, records] = await Promise.all([
        fetchStats(range.from, range.to, unit),
        period.kind === "day" ? fetchTransactions({ from: period.from, to: period.to }) : Promise.resolve(null),
      ]);
      return { period, stats, records };
    },
    placeholderData: keepPreviousData,
    // Nothing to show at all (the first load failed): the page's error screen. A failed refetch keeps the last data.
    throwOnError: (_error, query) => query.state.data === undefined,
  });

  const year = today.slice(0, 4);
  const clipped = range.to !== period.to;
  const description =
    period.kind === "day"
      ? ["오늘", "어제"].includes(formatDateKo(period.from, today))
        ? formatDateKo(period.from, today)
        : undefined
      : `${rangeKo(range.from, range.to, year)}${clipped ? " · 오늘까지" : ""}`;

  return (
    <div className="@container">
      <PageHeader title={periodTitle(period, today)} description={description}>
        <div className="flex flex-wrap items-center justify-end gap-2">
          <PeriodTabs period={period} today={today} />
          <PeriodStepper period={period} today={today} label={stepperLabel(period, today)} />
        </div>
      </PageHeader>
      {period.kind === "range" && (
        <div className="mt-4">
          <RangeFields period={period} today={today} />
        </div>
      )}

      {page.data ? (
        <div
          aria-busy={page.isPlaceholderData || undefined}
          className={cn("transition-opacity duration-150", page.isPlaceholderData && "opacity-60")}
        >
          <StatsBody period={page.data.period} stats={page.data.stats} records={page.data.records} today={today} />
        </div>
      ) : (
        <StatsSkeleton />
      )}
    </div>
  );
}

/** The middle of ‹ › says which period it is, with the year: "2026년 11월", "11월 16일 – 22일". */
function stepperLabel(period: Period, today: string) {
  if (period.kind === "month") {
    const [y, m] = period.from.split("-");
    return `${y}년 ${Number(m)}월`;
  }
  return periodTitle(period, today);
}

function StatsBody({
  period,
  stats,
  records,
  today,
}: {
  period: Period;
  stats: Stats;
  records: TransactionRow[] | null;
  today: string;
}) {
  const inOneMonth = monthOf(stats.from) === monthOf(stats.to);
  return (
    <>
      <StatsKpis stats={stats} previousWord={previousWord(period.kind, stats.days)} />

      <div className="mt-4 grid gap-4 @3xl:grid-cols-[minmax(0,7fr)_minmax(0,5fr)]">
        {period.kind === "day" ? (
          <DayRecords rows={records ?? []} date={period.from} today={today} />
        ) : (
          <FlowPanel stats={stats} period={period} today={today} />
        )}
        <CategoryShare
          expense={stats.expenseCategories}
          income={stats.incomeCategories}
          month={inOneMonth ? monthOf(stats.from) : null}
        />
      </div>

      <WorthPanel stats={stats} period={period} today={today} className="mt-4" />
    </>
  );
}

/** The unit word for a bucket in a sentence: 날 · 주 · 달. */
const UNIT_WORD = { day: "날", week: "주", month: "달" } as const;

function FlowPanel({ stats, period, today }: { stats: Stats; period: Period; today: string }) {
  const year = today.slice(0, 4);
  const points: FlowPoint[] = stats.buckets.map((b) => ({
    key: b.start,
    tick: bucketTick(b.start, stats.unit, period.kind),
    title: bucketTitle(b.start, b.end, stats.unit, year),
    income: b.income,
    expense: b.expense,
  }));
  const empty = stats.summary.income === 0 && stats.summary.expense === 0;
  const peak = points.reduce<FlowPoint | null>((best, p) => (p.expense > (best?.expense ?? 0) ? p : best), null);
  const unitTopic = josa(UNIT_WORD[stats.unit], "은", "는");
  const peakSentence = peak ? `지출이 가장 많았던 ${unitTopic} ${peak.title}, ${formatKRW(peak.expense)}` : null;

  return (
    <Panel
      id="stats-flow"
      title="수입·지출 비교"
      description={
        peak ? (
          <>
            지출이 가장 많았던 {unitTopic} {peak.title}, <Figure>{formatKRW(peak.expense)}</Figure>이에요
          </>
        ) : undefined
      }
      meta={
        <>
          <span className="flex items-center gap-1.5">
            <BarKey className="bg-ink" />
            지출
          </span>
          <span className="flex items-center gap-1.5">
            <BarKey className="bg-income" />
            수입
          </span>
        </>
      }
    >
      {empty ? (
        <EmptyState
          icon={<ChartBarIcon />}
          title="이 기간엔 기록이 없어요"
          description="수입이나 지출을 적으면 여기서 나란히 보여 드려요"
          className="flex-1 py-10"
        />
      ) : (
        <div className="px-3 pb-4">
          <FlowChart
            data={points}
            ariaLabel={`수입 ${formatKRW(stats.summary.income)}, 지출 ${formatKRW(stats.summary.expense)}${peakSentence ? `. ${peakSentence}` : ""}`}
          />
        </div>
      )}
    </Panel>
  );
}

function DayRecords({ rows, date, today }: { rows: TransactionRow[]; date: string; today: string }) {
  return (
    <Panel
      id="stats-day-records"
      title="이날 기록"
      meta={<PanelLink href={`/transactions?month=${monthOf(date)}`}>기록에서 보기</PanelLink>}
    >
      {rows.length === 0 ? (
        <EmptyState
          icon={<ReceiptIcon />}
          title="이날은 기록이 없어요"
          description="N을 누르고 한 줄로 적으면 여기에 쌓여요"
          className="flex-1 py-10"
        />
      ) : (
        <ul className="divide-y divide-muted border-t border-muted">
          {rows.map((row) => (
            <li key={row.id}>
              <RecordRow row={row} today={today} />
            </li>
          ))}
        </ul>
      )}
    </Panel>
  );
}

function WorthPanel({ stats, period, today, className }: { stats: Stats; period: Period; today: string; className?: string }) {
  const closing = stats.buckets.at(-1)?.netWorth ?? stats.openingNetWorth;
  const change = closing - stats.openingNetWorth;
  const description =
    change === 0 ? (
      "순자산이 그대로예요"
    ) : (
      <>
        순자산이 <Figure>{formatKRW(Math.abs(change))}</Figure> {change > 0 ? "늘었어요" : "줄었어요"}
      </>
    );

  return (
    <Panel
      id="stats-worth"
      title="잔액 추이"
      description={description}
      meta={<span className="num font-semibold">{formatKRW(closing)}</span>}
      className={className}
    >
      {period.kind === "day" ? (
        <div className="grid gap-px border-t border-line-soft bg-line-soft @md:grid-cols-2">
          <div className="bg-card px-5 py-4">
            <p className="text-xs font-bold text-ink-3">하루를 시작할 때</p>
            <BigWon value={stats.openingNetWorth} className="mt-2 block text-[24px] leading-[1.15]" />
          </div>
          <div className="bg-card px-5 py-4">
            <p className="text-xs font-bold text-ink-3">하루를 마칠 때</p>
            <BigWon value={closing} className="mt-2 block text-[24px] leading-[1.15]" />
          </div>
        </div>
      ) : (
        <div className="px-3 pb-4">
          <WorthChart
            data={worthPoints(stats, period, today)}
            ariaLabel={`순자산: 처음 ${formatKRW(stats.openingNetWorth)}, 마지막 ${formatKRW(closing)}`}
          />
        </div>
      )}
    </Panel>
  );
}

/** Where net worth stood before the period, then at the end of each bucket. */
function worthPoints(stats: Stats, period: Period, today: string): WorthPoint[] {
  return [
    { key: "start", tick: "시작", title: "시작할 때", netWorth: stats.openingNetWorth },
    ...stats.buckets.map((b) => ({
      key: b.start,
      tick: bucketTick(b.start, stats.unit, period.kind),
      title: `${formatDateKo(b.end, today)} 기준`,
      netWorth: b.netWorth,
    })),
  ];
}

/** The body's frame while the first period loads, so nothing jumps when it arrives. */
function StatsSkeleton() {
  return (
    <div aria-busy="true" aria-label="통계 불러오는 중" data-skeleton="">
      <div className="mt-6 grid gap-px overflow-hidden rounded-xl border border-line bg-line-soft @md:grid-cols-3">
        {Array.from({ length: 3 }, (_, i) => (
          <div key={i} className="flex min-h-[136px] flex-col bg-card px-5 py-4">
            <Skeleton className="h-3.5 w-16" />
            <Skeleton className="mt-3 h-7 w-32" />
            <Skeleton className="mt-auto h-3.5 w-40" />
          </div>
        ))}
      </div>
      <div className="mt-4 grid gap-4 @3xl:grid-cols-[minmax(0,7fr)_minmax(0,5fr)]">
        <PanelSkeleton className="h-[320px]" />
        <PanelSkeleton className="h-[320px]" />
      </div>
      <PanelSkeleton className="mt-4 h-[300px]" />
    </div>
  );
}

function PanelSkeleton({ className }: { className?: string }) {
  return (
    <div className={cn("rounded-xl border border-line p-5", className)}>
      <Skeleton className="h-4 w-24" />
      <Skeleton className="mt-2 h-3.5 w-48" />
    </div>
  );
}
