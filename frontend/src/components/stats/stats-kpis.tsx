import type { Stats } from "@/api/types";
import { BigWon } from "@/components/common";
import { KPI } from "@/components/dashboard/kpi-strip";
import { Figure } from "@/components/dashboard/panel";
import { josa } from "@/lib/josa";
import { formatKRW } from "@/lib/money";
import { cn } from "@/lib/utils";

/**
 * One hairline panel, three cells: spending, income and what was left (income − spending, with the
 * savings rate). Each compares with the same number of days right before (`previous`), named by
 * `previousWord` (전날, 전주, 직전 22일).
 */
export function StatsKpis({ stats, previousWord }: { stats: Stats; previousWord: string }) {
  return (
    <section aria-label="기간 요약" className="mt-6 overflow-hidden rounded-xl border border-line">
      <div className="grid gap-px bg-line-soft @md:grid-cols-3">
        <ExpenseCell stats={stats} previousWord={previousWord} />
        <IncomeCell stats={stats} previousWord={previousWord} />
        <NetCell stats={stats} previousWord={previousWord} />
      </div>
    </section>
  );
}

type CellProps = { stats: Stats; previousWord: string };

function ExpenseCell({ stats, previousWord }: CellProps) {
  const { expense } = stats.summary;
  const before = stats.previous.expense;
  const diff = expense - before;
  const perDay = stats.days > 1 && expense > 0 ? Math.round(expense / stats.days) : null;

  let sentence: React.ReactNode;
  if (before === 0) sentence = expense === 0 ? "쓴 돈이 없어요" : `${previousWord}엔 지출 기록이 없어요`;
  else if (diff === 0) sentence = `${josa(previousWord, "과", "와")} 똑같이 썼어요`;
  else
    sentence = (
      <>
        {previousWord}보다 <Figure>{formatKRW(Math.abs(diff))}</Figure> {diff < 0 ? "덜" : "더"} 썼어요
      </>
    );

  return (
    <div className={KPI.cell}>
      <p className={KPI.label}>
        지출
        {perDay !== null && <span className="num ml-auto min-w-0 truncate font-semibold">하루 평균 {formatKRW(perDay)}</span>}
      </p>
      <BigWon value={expense} className={KPI.value} />
      <p className={KPI.note}>{sentence}</p>
    </div>
  );
}

function IncomeCell({ stats, previousWord }: CellProps) {
  const { income } = stats.summary;
  const before = stats.previous.income;
  const diff = income - before;

  let sentence: React.ReactNode;
  if (income === 0) sentence = before === 0 ? "들어온 돈이 없어요" : `${previousWord}엔 ${formatKRW(before)} 들어왔어요`;
  else if (before === 0) sentence = `${previousWord}엔 수입 기록이 없어요`;
  else if (diff === 0) sentence = `${josa(previousWord, "과", "와")} 똑같이 들어왔어요`;
  else
    sentence = (
      <>
        {previousWord}보다 <Figure>{formatKRW(Math.abs(diff))}</Figure> {diff > 0 ? "더" : "덜"} 들어왔어요
      </>
    );

  return (
    <div className={KPI.cell}>
      <p className={KPI.label}>수입</p>
      <BigWon value={income} className={cn(KPI.value, income > 0 && "text-income")} />
      <p className={KPI.note}>{sentence}</p>
    </div>
  );
}

function NetCell({ stats, previousWord }: CellProps) {
  const { income, expense } = stats.summary;
  const net = income - expense;
  const before = stats.previous.income - stats.previous.expense;
  const hadBefore = stats.previous.income > 0 || stats.previous.expense > 0;
  const diff = net - before;
  // Share of income kept. Only meaningful when something came in.
  const rate = income > 0 ? Math.round((net / income) * 100) : null;

  let sentence: React.ReactNode;
  if (income === 0 && expense === 0) sentence = "기록이 생기면 남은 돈을 알려 드려요";
  else if (net < 0)
    sentence = (
      <>
        번 돈보다 <Figure>{formatKRW(-net)}</Figure> 더 썼어요
      </>
    );
  else if (!hadBefore) sentence = "쓰고 남은 돈이에요";
  else if (diff === 0) sentence = `${josa(previousWord, "과", "와")} 똑같이 남았어요`;
  else
    sentence = (
      <>
        {previousWord}보다 <Figure>{formatKRW(Math.abs(diff))}</Figure> {diff > 0 ? "더" : "덜"} 남았어요
      </>
    );

  return (
    <div className={KPI.cell}>
      <p className={KPI.label}>
        순수입
        {rate !== null && (
          <span className="num ml-auto min-w-0 truncate font-semibold">
            저축률 {rate < 0 ? "−" : ""}
            {Math.abs(rate)}%
          </span>
        )}
      </p>
      <BigWon value={net} className={KPI.value} />
      <p className={KPI.note}>{sentence}</p>
    </div>
  );
}
