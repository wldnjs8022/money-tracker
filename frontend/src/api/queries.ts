import { queryOptions, useSuspenseQuery } from "@tanstack/react-query";
import { fetchMe } from "./auth";
import { getJson } from "./client";
import type {
  CategoryRow,
  Dashboard,
  EntryContext,
  InboxData,
  Stats,
  StatsUnit,
  TransactionRow,
  TransactionView,
  WalletWithBalance,
} from "./types";

/** What the 기록 page reads from its URL, the selected id aside (selection never refetches). */
export type InboxParams = {
  view: TransactionView;
  /** YYYY-MM. The review view spans every month and ignores it. */
  month: string;
  type?: "income" | "expense";
  wallet?: string;
  /** A category id, or "none" */
  category?: string;
  q?: string;
};

/** A transaction list: one month, or an inclusive date range. */
export type TransactionFilters = (
  | { month: string; from?: never; to?: never }
  | { from: string; to: string; month?: never }
) & {
  view?: TransactionView;
  /** The API filters on 수입 or 지출 only; transfers are listed with `view: "transfer"`. */
  type?: "income" | "expense";
  walletId?: string;
  categoryId?: string;
  q?: string;
};

export const keys = {
  me: ["me"] as const,
  entryContext: ["entry-context"] as const,
  reviewCount: ["review-count"] as const,
  dashboard: (month: string) => ["dashboard", month] as const,
  inbox: (p: InboxParams) =>
    ["inbox", p.view, p.view === "review" ? "" : p.month, p.type ?? "", p.wallet ?? "", p.category ?? "", p.q ?? ""] as const,
  wallets: (includeArchived: boolean) => ["wallets", includeArchived] as const,
  categories: ["categories"] as const,
  usual: (month: string) => ["categories", "usual", month] as const,
  transactions: (f: TransactionFilters) => ["transactions", f] as const,
  stats: (from: string, to: string, unit: StatsUnit) => ["stats", from, to, unit] as const,
};

export const meQuery = queryOptions({ queryKey: keys.me, queryFn: fetchMe });

export const entryContextQuery = queryOptions({
  queryKey: keys.entryContext,
  queryFn: () => getJson<EntryContext>("/entry-context"),
});

export const reviewCountQuery = queryOptions({
  queryKey: keys.reviewCount,
  queryFn: () => getJson<{ count: number }>("/review-count").then((r) => r.count),
});

export const dashboardQuery = (month: string) =>
  queryOptions({ queryKey: keys.dashboard(month), queryFn: () => getJson<Dashboard>("/dashboard", { month }) });

/** One 기록 page: the data and the URL state it answers, which may lag the address bar while a new one loads. */
export type InboxPage = { params: InboxParams; data: InboxData };

export const inboxQuery = (p: InboxParams) =>
  queryOptions({
    queryKey: keys.inbox(p),
    queryFn: async (): Promise<InboxPage> => ({
      params: p,
      data: await getJson<InboxData>("/inbox", {
        view: p.view === "all" ? undefined : p.view,
        month: p.view === "review" ? undefined : p.month,
        type: p.type,
        wallet: p.wallet,
        category: p.category,
        q: p.q,
      }),
    }),
  });

export const walletsQuery = (includeArchived = true) =>
  queryOptions({
    queryKey: keys.wallets(includeArchived),
    queryFn: () => getJson<WalletWithBalance[]>("/wallets", { includeArchived }),
  });

export const categoriesQuery = queryOptions({
  queryKey: keys.categories,
  queryFn: () => getJson<CategoryRow[]>("/categories"),
});

export const usualQuery = (month: string) =>
  queryOptions({
    queryKey: keys.usual(month),
    queryFn: () => getJson<Record<string, number>>("/categories/usual", { month }),
  });

export function fetchTransactions(f: TransactionFilters): Promise<TransactionRow[]> {
  return getJson<TransactionRow[]>("/transactions", {
    month: f.month,
    from: f.from,
    to: f.to,
    view: f.view,
    type: f.type,
    walletId: f.walletId,
    categoryId: f.categoryId,
    q: f.q,
  });
}

export const transactionsQuery = (f: TransactionFilters) =>
  queryOptions({ queryKey: keys.transactions(f), queryFn: () => fetchTransactions(f) });

export function fetchStats(from: string, to: string, unit: StatsUnit): Promise<Stats> {
  return getJson<Stats>("/stats", { from, to, unit });
}

export const statsQuery = (from: string, to: string, unit: StatsUnit) =>
  queryOptions({ queryKey: keys.stats(from, to, unit), queryFn: () => fetchStats(from, to, unit) });

/** The signed-in user. The shell's loader has cached it, so this never waits inside the app. */
export const useMe = () => useSuspenseQuery(meQuery).data;
