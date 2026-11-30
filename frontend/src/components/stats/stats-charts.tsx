import { useId } from "react";
import { Area, Bar, BarChart, CartesianGrid, ComposedChart, Tooltip, XAxis, YAxis } from "recharts";
import { ChartContainer, type ChartConfig } from "@/components/ui/chart";
import { formatKRW, formatSignedKRW } from "@/lib/money";
import { cn } from "@/lib/utils";
import { axisKRW, sqrtTicks } from "./axis";

export type FlowPoint = { key: string; tick: string; title: string; income: number; expense: number };
export type WorthPoint = { key: string; tick: string; title: string; netWorth: number };

const tooltipBox =
  "grid min-w-44 gap-1.5 rounded-lg border border-line bg-popover px-3 py-2.5 text-xs text-popover-foreground shadow-overlay";

/**
 * 수입·지출 per bucket: spending in ink, income in the income green, side by side. The value axis is
 * a square-root scale, so one big day (rent, payday) doesn't flatten every other bar. The chart is
 * one image for assistive tech; `ariaLabel` carries the numbers.
 */
export function FlowChart({ data, ariaLabel, className }: { data: FlowPoint[]; ariaLabel: string; className?: string }) {
  const config = {
    spend: { label: "지출", color: "var(--chart-1)" },
    earn: { label: "수입", color: "var(--chart-2)" },
  } satisfies ChartConfig;
  const rows = data.map((p) => ({ ...p, spend: p.expense, earn: p.income }));
  // Thin bars when there are many buckets (a month of days), so the gaps still read.
  const barSize = data.length > 20 ? 6 : data.length > 10 ? 10 : 16;
  // Round values placed evenly along the square-root axis, so each label sits apart from the next.
  const ticks = sqrtTicks(Math.max(0, ...data.flatMap((p) => [p.income, p.expense])));

  return (
    <ChartContainer config={config} role="img" aria-label={ariaLabel} className={cn("aspect-auto h-[240px] w-full", className)}>
      <BarChart data={rows} margin={{ top: 12, right: 8, bottom: 0, left: 0 }} barGap={2} accessibilityLayer={false}>
        <CartesianGrid vertical={false} stroke="var(--line-soft)" />
        <XAxis dataKey="tick" axisLine={false} tickLine={false} tickMargin={8} interval="preserveStartEnd" minTickGap={10} />
        <YAxis
          scale="sqrt"
          domain={[0, ticks.at(-1) ?? 0]}
          ticks={ticks}
          interval={0}
          width={48}
          axisLine={false}
          tickLine={false}
          tickFormatter={axisKRW}
        />
        <Tooltip
          cursor={{ fill: "var(--muted)" }}
          isAnimationActive={false}
          content={({ active, payload }) => <FlowTooltip active={active} point={payload?.[0]?.payload as FlowPoint | undefined} />}
        />
        <Bar dataKey="spend" fill="var(--color-spend)" radius={[3, 3, 0, 0]} barSize={barSize} isAnimationActive={false} />
        <Bar dataKey="earn" fill="var(--color-earn)" radius={[3, 3, 0, 0]} barSize={barSize} isAnimationActive={false} />
      </BarChart>
    </ChartContainer>
  );
}

function FlowTooltip({ active, point }: { active: boolean; point: FlowPoint | undefined }) {
  if (!active || !point) return null;
  const net = point.income - point.expense;
  return (
    <div className={tooltipBox}>
      <p className="font-semibold text-ink-3">{point.title}</p>
      <TooltipRow swatch="bg-ink" label="지출" value={formatKRW(point.expense)} />
      <TooltipRow swatch="bg-income" label="수입" value={formatKRW(point.income)} />
      <div className="mt-0.5 flex items-center gap-2 border-t border-line-soft pt-1.5">
        <span className="text-ink-3">순수입</span>
        <span className="num ml-auto text-[13px] font-bold text-foreground">{formatSignedKRW(net)}</span>
      </div>
    </div>
  );
}

function TooltipRow({ swatch, label, value }: { swatch: string; label: string; value: string }) {
  return (
    <div className="flex items-center gap-2">
      <span aria-hidden className={cn("size-2.5 shrink-0 rounded-[3px]", swatch)} />
      <span className="num text-[13px] font-bold text-foreground">{value}</span>
      <span className="ml-auto pl-3 text-ink-3">{label}</span>
    </div>
  );
}

/** A small square that keys a bar series in a legend. */
export function BarKey({ className }: { className: string }) {
  return <span aria-hidden className={cn("size-2.5 shrink-0 rounded-[3px]", className)} />;
}

/**
 * Net worth at the start and at the end of each bucket: an ink line with a faint wash, hairline grid,
 * no axis rules. A plain linear scale: net worth can go below zero (card debt), where a square root
 * has no meaning.
 */
export function WorthChart({ data, ariaLabel, className }: { data: WorthPoint[]; ariaLabel: string; className?: string }) {
  const fillId = `worth-fill-${useId().replace(/[^a-zA-Z0-9_-]/g, "")}`;
  const config = { worth: { label: "순자산", color: "var(--chart-1)" } } satisfies ChartConfig;
  const rows = data.map((p) => ({ ...p, worth: p.netWorth }));

  return (
    <ChartContainer config={config} role="img" aria-label={ariaLabel} className={cn("aspect-auto h-[220px] w-full", className)}>
      <ComposedChart data={rows} margin={{ top: 16, right: 12, bottom: 0, left: 0 }} accessibilityLayer={false}>
        <defs>
          <linearGradient id={fillId} x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor="var(--color-worth)" stopOpacity={0.1} />
            <stop offset="100%" stopColor="var(--color-worth)" stopOpacity={0} />
          </linearGradient>
        </defs>
        <CartesianGrid vertical={false} stroke="var(--line-soft)" />
        <XAxis dataKey="tick" axisLine={false} tickLine={false} tickMargin={8} interval="preserveStartEnd" minTickGap={10} />
        <YAxis
          width={56}
          axisLine={false}
          tickLine={false}
          tickCount={4}
          domain={["auto", "auto"]}
          tickFormatter={axisKRW}
        />
        <Tooltip
          cursor={{ stroke: "var(--line)", strokeWidth: 1 }}
          isAnimationActive={false}
          content={({ active, payload }) => {
            const point = payload?.[0]?.payload as WorthPoint | undefined;
            if (!active || !point) return null;
            return (
              <div className={tooltipBox}>
                <p className="font-semibold text-ink-3">{point.title}</p>
                <p className="num text-[13px] font-bold text-foreground">{formatKRW(point.netWorth)}</p>
              </div>
            );
          }}
        />
        <Area
          dataKey="worth"
          type="monotone"
          stroke="var(--color-worth)"
          strokeWidth={2}
          strokeLinejoin="round"
          fill={`url(#${fillId})`}
          dot={data.length <= 14 ? { r: 2.5, fill: "var(--color-worth)", strokeWidth: 0 } : false}
          activeDot={{ r: 4, fill: "var(--color-worth)", stroke: "var(--card)", strokeWidth: 2 }}
          isAnimationActive={false}
        />
      </ComposedChart>
    </ChartContainer>
  );
}
