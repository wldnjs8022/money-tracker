import { keepPreviousData, usePrefetchQuery, useQuery, useSuspenseQueries } from "@tanstack/react-query";
import { Suspense } from "react";
import { useSearchParams } from "react-router";
import { entryContextQuery, inboxQuery, walletsQuery, type InboxParams } from "@/api/queries";
import { useDocumentTitle } from "@/app/document-title";
import { parseInboxView } from "@/components/app/nav";
import { Inbox, type WalletBalance } from "@/components/inbox/inbox";
import { InboxSkeleton } from "@/components/inbox/inbox-skeleton";
import { isValidMonth, monthOf, todayKST } from "@/lib/dates";

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** 기록함: list · detail · side panes. The URL holds the view, month, filters and the selected id. */
export function TransactionsRoute() {
  useDocumentTitle("기록");
  return (
    <Suspense fallback={<InboxSkeleton />}>
      <TransactionsInbox />
    </Suspense>
  );
}

/** The inbox's URL state, cleaned up the way the server reads it (unknown values fall back). */
function parseInboxParams(sp: URLSearchParams, currentMonth: string) {
  const view = parseInboxView(sp.get("view"));
  const monthParam = sp.get("month");
  const month = isValidMonth(monthParam) ? monthParam : currentMonth;
  // 지출/수입 and the category don't apply to transfers, so the transfer view ignores them.
  const typeParam = sp.get("type");
  const type = view !== "transfer" && (typeParam === "income" || typeParam === "expense") ? typeParam : undefined;
  const walletParam = sp.get("wallet");
  const wallet = walletParam && UUID.test(walletParam) ? walletParam.toLowerCase() : undefined;
  const categoryParam = sp.get("category");
  const category =
    view !== "transfer" && categoryParam && (categoryParam === "none" || UUID.test(categoryParam))
      ? categoryParam.toLowerCase()
      : undefined;
  const q = sp.get("q")?.trim().slice(0, 100) || undefined;
  const params: InboxParams = { view, month, type, wallet, category, q };
  return params;
}

function TransactionsInbox() {
  const [searchParams] = useSearchParams();
  const today = todayKST();
  const currentMonth = monthOf(today);
  const params = parseInboxParams(searchParams, currentMonth);

  // The record the router's URL names: the one the page opens on, or one back/forward or a link
  // brings later. In between, the selection is the inbox's own state, mirrored back into ?id=
  // without going through the router (so those writes never come back through here).
  const idParam = searchParams.get("id");
  const requestedId = idParam && UUID.test(idParam) ? idParam.toLowerCase() : null;

  // All three requests start together. The list keeps showing the last view, dimmed, while a new
  // view, month, filter or search loads (the page only waits on a skeleton the first time).
  usePrefetchQuery(inboxQuery(params));
  const [{ data: ctx }, { data: walletRows }] = useSuspenseQueries({
    queries: [entryContextQuery, walletsQuery(true)],
  });
  const inbox = useQuery({
    ...inboxQuery(params),
    placeholderData: keepPreviousData,
    // No rows to show at all (the first load failed): the page's error screen. A failed refetch keeps the last rows.
    throwOnError: (_error, query) => query.state.data === undefined,
  });

  if (!inbox.data) return <InboxSkeleton />;
  const { data } = inbox.data;
  // While the last view stands in, its own URL state goes with it (tabs, month and filters match the
  // rows). Otherwise the address bar's: a cached 확인할 것 list may have been loaded from another month.
  const shown = inbox.isPlaceholderData ? inbox.data.params : params;

  const wallets: WalletBalance[] = walletRows.map(({ id, name, kind, color, balance, archived }) => ({
    id,
    name,
    kind,
    color,
    balance,
    archived,
  }));

  return (
    <Inbox
      query={shown}
      requestedId={requestedId}
      rows={data.rows}
      stats={data.stats}
      ctx={ctx}
      reviewCount={data.reviewCount}
      wallets={wallets}
      today={today}
      navigating={inbox.isPlaceholderData}
    />
  );
}
