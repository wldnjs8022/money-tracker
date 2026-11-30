/**
 * The REST API's JSON shapes (Spring Boot backend, see docs/api.md).
 * Dates are "YYYY-MM-DD" strings in Korea time; timestamps are ISO-8601 strings in UTC.
 * Amounts are whole won. Ids are lowercase UUID strings.
 */

export type WalletKind = "cash" | "bank" | "card" | "invest" | "other";
export type CategoryKind = "income" | "expense";
export type TxnType = "income" | "expense" | "transfer";
export type ReviewReason = "ai" | "new_place" | "uncategorized";
export type EntryOrigin = "form" | "quick" | "ai";

/** What every mutation helper in api/actions.ts resolves to, so components can show `error` inline. */
export type ActionResult<T = null> = { ok: true; data: T } | { ok: false; error: string };

// ───────────────────────── Auth ─────────────────────────

export type CurrentUser = {
  id: string;
  name: string;
  /** null for a guest */
  email: string | null;
  guest: boolean;
};

export type AuthResponse = {
  user: CurrentUser;
  /** Guest records carried into this account by the request (0 when there were none). */
  merged: number;
};

// ───────────────────────── Wallets & categories ─────────────────────────

export type WalletWithBalance = {
  id: string;
  name: string;
  kind: WalletKind;
  color: string;
  openingBalance: number;
  archived: boolean;
  sortOrder: number;
  balance: number;
  txnCount: number;
};

export type WalletInput = {
  name: string;
  kind: WalletKind;
  openingBalance?: number;
  color?: string;
  archived?: boolean;
};

export type CategoryRow = {
  id: string;
  kind: CategoryKind;
  name: string;
  icon: string;
  color: string;
  keywords: string[];
  sortOrder: number;
  txnCount: number;
};

export type CategoryInput = {
  kind: CategoryKind;
  name: string;
  icon?: string;
  color?: string;
  keywords?: string[];
};

/** Data the quick-entry box, transaction form and inbox pickers need. Active wallets only. */
export type EntryContext = {
  aiEnabled: boolean;
  wallets: { id: string; name: string; kind: WalletKind; color: string }[];
  categories: { id: string; name: string; kind: CategoryKind; icon: string; color: string; keywords: string[] }[];
  defaultWalletId: string | null;
};

// ───────────────────────── Transactions ─────────────────────────

/** One record with its wallet and category, as every transaction list returns it. */
export type TransactionRow = {
  id: string;
  type: TxnType;
  amount: number;
  date: string;
  memo: string;
  tags: string[];
  walletId: string;
  toWalletId: string | null;
  categoryId: string | null;
  walletName: string;
  walletColor: string;
  toWalletName: string | null;
  categoryName: string | null;
  categoryIcon: string | null;
  categoryColor: string | null;
  /** ISO timestamp */
  createdAt: string;
  reviewReason: ReviewReason | null;
  /** ISO timestamp */
  reviewedAt: string | null;
  pending: boolean;
  /** The original quick-entry line, or "" */
  sourceText: string;
};

export type TransactionView = "all" | "review" | "transfer";

export type TransactionInput = {
  type: TxnType;
  amount: number;
  date: string;
  walletId: string;
  toWalletId?: string | null;
  categoryId?: string | null;
  memo?: string;
  tags?: string[];
};

/** Where the record came from and the line it was typed as. Only creating takes these. */
export type CreateTransactionInput = TransactionInput & { origin?: EntryOrigin; sourceText?: string };

/** Fields the inline editor may change one at a time. The type never changes in place. */
export type TransactionPatch = Partial<
  Pick<TransactionInput, "amount" | "date" | "walletId" | "toWalletId" | "categoryId" | "memo" | "tags">
>;

/**
 * Everything a delete removed, so a restore can put the record back exactly as it was:
 * same id, creation time (so list order holds), review state and source line.
 */
export type DeletedTransaction = TransactionInput & {
  id: string;
  createdAt: string;
  reviewReason: ReviewReason | null;
  reviewedAt: string | null;
  sourceText: string;
};

/** The fields of a month's records the inbox insights need. */
export type StatRow = Pick<TransactionRow, "id" | "type" | "amount" | "date" | "memo" | "categoryId">;

export type MonthStats = {
  rows: StatRow[];
  /** Category id → usual monthly total (average of the 3 full months before, months with records only). */
  usual: Record<string, number>;
};

/** GET /api/inbox: everything the 기록 page needs for one URL state. */
export type InboxData = {
  rows: TransactionRow[];
  /** Keyed by YYYY-MM: the viewed month, or every month the review view's records fall in. */
  stats: Record<string, MonthStats>;
  reviewCount: number;
};

// ───────────────────────── Dashboard (홈) ─────────────────────────

export type Dashboard = {
  month: string;
  isCurrentMonth: boolean;
  dayOfMonth: number;
  summary: { income: number; expense: number };
  prevExpense: number;
  byCategory: {
    categoryId: string | null;
    name: string | null;
    icon: string | null;
    color: string | null;
    total: number;
    count: number;
  }[];
  trend: { month: string; income: number; expense: number }[];
  cumulative: { day: number; current: number | null; previous: number | null }[];
  days: { date: string; expense: number; future: boolean }[];
  netTrend: { month: string; netWorth: number }[];
  topExpenses: TransactionRow[];
  wallets: WalletWithBalance[];
  activeNetWorth: number;
  activeAssets: number;
  activeDebts: number;
  recent: TransactionRow[];
  reviewCount: number;
};

// ───────────────────────── Stats (통계) ─────────────────────────

export type StatsUnit = "day" | "week" | "month";

export type StatsTotals = { income: number; expense: number };

export type StatsCategory = {
  categoryId: string | null;
  name: string | null;
  icon: string | null;
  color: string | null;
  total: number;
  count: number;
};

/** GET /api/stats?from&to&unit — `to` is inclusive. */
export type Stats = {
  from: string;
  to: string;
  unit: StatsUnit;
  /** Days in the range */
  days: number;
  summary: StatsTotals;
  /** The same number of days right before `from`, for comparison. */
  previous: StatsTotals & { from: string; to: string };
  /** Weeks start on Monday; a bucket is clipped to the range. */
  buckets: {
    start: string;
    end: string;
    income: number;
    expense: number;
    /** Net worth (every wallet, archived included) at the end of the bucket */
    netWorth: number;
  }[];
  /** Net worth at the end of the day before `from` */
  openingNetWorth: number;
  /** Biggest first */
  expenseCategories: StatsCategory[];
  incomeCategories: StatsCategory[];
};

// ───────────────────────── AI quick entry ─────────────────────────

/** One parsed transaction draft (same shape as the rule parser's QEResult). */
export type ParsedEntry = {
  type: TxnType;
  amount: number | null;
  date: string;
  walletId: string | null;
  toWalletId: string | null;
  categoryId: string | null;
  memo: string;
  tags: string[];
};

export type KeywordSuggestion = { categoryId: string; categoryName: string; keyword: string };

export type AiParseResult = { transactions: ParsedEntry[]; suggestions: KeywordSuggestion[]; note: string | null };
