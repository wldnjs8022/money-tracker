import { ChartBarHorizontalIcon, DotsThreeIcon } from "@phosphor-icons/react";
import { useState } from "react";
import { Link } from "react-router";
import type { StatsCategory } from "@/api/types";
import { EmptyState } from "@/components/common";
import { sqrtShare } from "@/components/dashboard/format";
import { Panel } from "@/components/dashboard/panel";
import { CategoryIcon } from "@/components/icons";
import { tabPillVariants } from "@/components/ui/tabs";
import { josa } from "@/lib/josa";
import { formatKRW } from "@/lib/money";
import { cn } from "@/lib/utils";

const MAX_ROWS = 6;
const UNCATEGORIZED = "분류 없음";
type Kind = "expense" | "income";
const KIND_LABEL: Record<Kind, string> = { expense: "지출", income: "수입" };

type Row = {
  key: string;
  name: string;
  icon: string | null;
  color: string | null;
  total: number;
  categoryId: string | null;
  rest?: boolean;
};

/**
 * Where the period's money went (or came from): one row per category with an ink bar on a muted
 * track, square-root scaled so one large category doesn't flatten the rest, the amount and share
 * beside it. Past six rows the tail folds into "그 외". Rows open their records in 기록 when the
 * period sits inside one month (`month`); across months they're plain rows.
 */
export function CategoryShare({
  expense,
  income,
  month,
}: {
  expense: StatsCategory[];
  income: StatsCategory[];
  /** YYYY-MM when the whole period falls in one month: rows then open that month in 기록. */
  month: string | null;
}) {
  const [kind, setKind] = useState<Kind>("expense");
  const list = kind === "expense" ? expense : income;
  const total = list.reduce((sum, c) => sum + c.total, 0);
  const count = list.reduce((sum, c) => sum + c.count, 0);

  const all: Row[] = list.map((c) => ({
    key: c.categoryId ?? "none",
    name: c.name ?? UNCATEGORIZED,
    icon: c.icon,
    color: c.color,
    total: c.total,
    categoryId: c.categoryId,
  }));
  const rows: Row[] =
    all.length > MAX_ROWS
      ? [
          ...all.slice(0, MAX_ROWS - 1),
          {
            key: "rest",
            name: `그 외 ${all.length - (MAX_ROWS - 1)}개`,
            icon: null,
            color: null,
            total: all.slice(MAX_ROWS - 1).reduce((sum, r) => sum + r.total, 0),
            categoryId: null,
            rest: true,
          },
        ]
      : all;
  const max = Math.max(0, ...rows.map((r) => r.total));

  const top = list[0];
  const topShare = top && total > 0 ? Math.round((top.total / total) * 100) : 0;
  const description = !top
    ? undefined
    : `${josa(top.name ?? UNCATEGORIZED, "이", "가")} ${topShare}%로 가장 많아요${count > 0 ? ` · ${count.toLocaleString("ko-KR")}건` : ""}`;

  const hrefFor = (row: Row) => {
    if (!month) return null;
    const monthQuery = `month=${month}`;
    if (row.rest) return `/transactions?${monthQuery}&type=${kind}`;
    // "none" alone also lists the other kind's uncategorized records; this row is one kind only.
    return `/transactions?${monthQuery}&type=${kind}&category=${row.categoryId ?? "none"}`;
  };

  return (
    <Panel
      id="stats-categories"
      title="카테고리별 비중"
      description={description}
      meta={
        <div role="group" aria-label="지출 또는 수입" className="flex gap-1">
          {(["expense", "income"] as const).map((k) => (
            <button
              key={k}
              type="button"
              aria-pressed={kind === k}
              onClick={() => setKind(k)}
              className={cn(tabPillVariants({ active: kind === k }), "h-8 px-2.5 text-[13px]")}
            >
              {KIND_LABEL[k]}
            </button>
          ))}
        </div>
      }
    >
      {rows.length === 0 ? (
        <EmptyState
          icon={<ChartBarHorizontalIcon />}
          title={`${KIND_LABEL[kind]} 기록이 없어요`}
          description={kind === "expense" ? "지출을 적으면 어디에 썼는지 나눠 보여 드려요" : "수입을 적으면 어디서 들어왔는지 보여 드려요"}
          className="flex-1 py-10"
        />
      ) : (
        <ul className="flex flex-col gap-0.5 px-3 pb-3">
          {rows.map((row) => {
            const share = total > 0 ? (row.total / total) * 100 : 0;
            const href = hrefFor(row);
            const body = (
              <>
                {row.rest ? (
                  <span aria-hidden className="flex size-8 items-center justify-center rounded-[27%] bg-muted text-ink-3">
                    <DotsThreeIcon weight="bold" className="size-4" />
                  </span>
                ) : (
                  <CategoryIcon icon={row.icon ?? "❔"} color={row.color} className="size-8" />
                )}
                <span className="min-w-0">
                  <span className="flex items-baseline gap-3">
                    <span className="truncate font-semibold">{row.name}</span>
                    <span className="num ml-auto shrink-0 text-[13px] font-bold">{formatKRW(row.total)}</span>
                  </span>
                  <span className="mt-1.5 flex items-center gap-2.5">
                    <span className="h-1.5 flex-1 overflow-hidden rounded-full bg-muted transition-colors duration-150 group-hover:bg-line-soft">
                      <span
                        className={cn("block h-full rounded-full", kind === "income" ? "bg-income" : "bg-ink")}
                        style={{ width: `${Math.max(sqrtShare(row.total, max) * 100, 1.5)}%` }}
                      />
                    </span>
                    <span className="num w-9 shrink-0 text-right text-xs text-ink-3">
                      {share > 0 && share < 1 ? "<1%" : `${Math.round(share)}%`}
                    </span>
                  </span>
                </span>
              </>
            );
            const rowClass = "group grid grid-cols-[auto_minmax(0,1fr)] items-center gap-3 rounded-lg px-2 py-2";
            return (
              <li key={row.key}>
                {href ? (
                  <Link
                    to={href}
                    className={cn(rowClass, "-outline-offset-2 transition-colors duration-150 hover:bg-muted")}
                  >
                    {body}
                  </Link>
                ) : (
                  <div className={rowClass}>{body}</div>
                )}
              </li>
            );
          })}
        </ul>
      )}
    </Panel>
  );
}
