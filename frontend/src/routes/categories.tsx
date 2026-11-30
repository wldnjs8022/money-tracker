import { useSuspenseQueries } from "@tanstack/react-query";
import { Suspense } from "react";
import { categoriesQuery, transactionsQuery, usualQuery } from "@/api/queries";
import { useDocumentTitle } from "@/app/document-title";
import { CategoriesView } from "@/components/categories/categories-view";
import { LedgerSkeleton } from "@/components/wallets/ledger-skeleton";
import { monthOf, todayKST } from "@/lib/dates";

/*
 * 카테고리: 지출 / 수입 list with this month's amounts | the selected category's detail.
 * The selection lives in ?id= and changes on the client without a request, so the page loads this
 * month's records once and the view splits them per category.
 */
export function CategoriesRoute() {
  useDocumentTitle("카테고리");
  return (
    <Suspense fallback={<LedgerSkeleton label="카테고리" />}>
      <CategoriesContent />
    </Suspense>
  );
}

function CategoriesContent() {
  const today = todayKST();
  const month = monthOf(today);
  const [{ data: categories }, { data: usual }, { data: records }] = useSuspenseQueries({
    queries: [categoriesQuery, usualQuery(month), transactionsQuery({ month })],
  });
  return <CategoriesView categories={categories} usual={usual} records={records} month={month} today={today} />;
}
