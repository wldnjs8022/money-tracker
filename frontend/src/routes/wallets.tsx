import { useSuspenseQueries } from "@tanstack/react-query";
import { Suspense } from "react";
import { transactionsQuery, walletsQuery } from "@/api/queries";
import { useDocumentTitle } from "@/app/document-title";
import { LedgerSkeleton } from "@/components/wallets/ledger-skeleton";
import { WalletsView } from "@/components/wallets/wallets-view";
import { monthOf, todayKST } from "@/lib/dates";

/*
 * 계좌: wallet list (grouped by kind, net worth at the bottom) | the selected wallet's detail.
 * The selection lives in ?id= and changes on the client without a request, so the page loads this
 * month's records for every wallet once and the view filters them per wallet (the same rows
 * GET /api/transactions?month=&walletId= returns: records from or to that wallet).
 */
export function WalletsRoute() {
  useDocumentTitle("계좌");
  return (
    <Suspense fallback={<LedgerSkeleton label="계좌" />}>
      <WalletsContent />
    </Suspense>
  );
}

function WalletsContent() {
  const today = todayKST();
  const month = monthOf(today);
  const [{ data: wallets }, { data: records }] = useSuspenseQueries({
    queries: [walletsQuery(true), transactionsQuery({ month })],
  });
  return <WalletsView wallets={wallets} records={records} month={month} today={today} />;
}
