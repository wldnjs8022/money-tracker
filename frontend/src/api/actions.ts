/**
 * Mutations, with the names and results the screens used when these were server actions.
 * Each resolves to an ActionResult and never throws: a failed request becomes { ok: false } with
 * the server's sentence (or UNREACHABLE). A success invalidates the query cache and waits for the
 * screen's data to come back, so an optimistic edit inside a transition hands over to fresh rows
 * without flashing the old ones.
 */
import { api, errorMessage } from "./client";
import { invalidateAll } from "./query-client";
import type {
  ActionResult,
  AiParseResult,
  CategoryInput,
  CreateTransactionInput,
  DeletedTransaction,
  TransactionInput,
  TransactionPatch,
  WalletInput,
} from "./types";

async function run<T>(request: () => Promise<T>, { invalidate = true } = {}): Promise<ActionResult<T>> {
  let data: T;
  try {
    data = await request();
  } catch (error) {
    return { ok: false, error: errorMessage(error) };
  }
  if (invalidate) await invalidateAll();
  return { ok: true, data };
}

const path = (base: string, id: string, rest = "") => `${base}/${encodeURIComponent(id)}${rest}`;
const none = () => null;

// ───────────────────────── Transactions ─────────────────────────

export function createTransaction(input: CreateTransactionInput): Promise<ActionResult<{ id: string }>> {
  return run(() => api.post<{ id: string }>("/transactions", input).then((r) => r.data));
}

/** Full edit from the form dialog. Saving a pending record also confirms it. */
export function updateTransaction(id: string, input: TransactionInput): Promise<ActionResult> {
  return run(() => api.put(path("/transactions", id), input).then(none));
}

/**
 * Changes some fields of a stored record (the inline detail editor). Only the keys present are sent
 * (`null` clears). Picking a category, or passing `confirm`, also confirms a pending record.
 */
export function patchTransaction(id: string, patch: TransactionPatch, opts?: { confirm?: boolean }): Promise<ActionResult> {
  return run(() => api.patch(path("/transactions", id), { patch, confirm: opts?.confirm === true }).then(none));
}

/** Marks a pending record as reviewed. Confirming a record that isn't pending is a no-op. */
export function confirmTransaction(id: string): Promise<ActionResult> {
  return run(() => api.post(path("/transactions", id, "/confirm")).then(none));
}

/** Undo of confirmTransaction: puts the record back in the review queue. */
export function unconfirmTransaction(id: string): Promise<ActionResult> {
  return run(() => api.post(path("/transactions", id, "/unconfirm")).then(none));
}

/** Copies a record into a new one dated today. The copy never needs review. */
export function duplicateTransaction(id: string): Promise<ActionResult<{ id: string }>> {
  return run(() => api.post<{ id: string }>(path("/transactions", id, "/duplicate")).then((r) => r.data));
}

/** Returns the deleted record so the client can offer "되돌리기" (restoreTransaction). */
export function deleteTransaction(id: string): Promise<ActionResult<DeletedTransaction>> {
  return run(() => api.delete<DeletedTransaction>(path("/transactions", id)).then((r) => r.data));
}

/** Undo of deleteTransaction: same id, creation time, review state and source line. */
export function restoreTransaction(snapshot: DeletedTransaction): Promise<ActionResult<{ id: string }>> {
  return run(() => api.post<{ id: string }>("/transactions/restore", snapshot).then((r) => r.data));
}

// ───────────────────────── Wallets ─────────────────────────

export function createWallet(input: WalletInput): Promise<ActionResult<{ id: string }>> {
  return run(() => api.post<{ id: string }>("/wallets", input).then((r) => r.data));
}

export function updateWallet(id: string, input: WalletInput): Promise<ActionResult> {
  return run(() => api.put(path("/wallets", id), input).then(none));
}

export function deleteWallet(id: string): Promise<ActionResult> {
  return run(() => api.delete(path("/wallets", id)).then(none));
}

// ───────────────────────── Categories ─────────────────────────

export function createCategory(input: CategoryInput): Promise<ActionResult<{ id: string }>> {
  return run(() => api.post<{ id: string }>("/categories", input).then((r) => r.data));
}

export function updateCategory(id: string, input: CategoryInput): Promise<ActionResult> {
  return run(() => api.put(path("/categories", id), input).then(none));
}

/** Adds one quick-entry keyword (an AI or inbox suggestion, or the categories screen). */
export function addCategoryKeyword(id: string, keyword: string): Promise<ActionResult> {
  return run(() => api.post(path("/categories", id, "/keywords"), { keyword }).then(none));
}

/** Records in this category become 미분류. */
export function deleteCategory(id: string): Promise<ActionResult> {
  return run(() => api.delete(path("/categories", id)).then(none));
}

// ───────────────────────── AI quick entry ─────────────────────────

/** Reads a line with the model. Nothing is saved, so nothing is refetched. */
export function aiParseQuickEntry(input: string): Promise<ActionResult<AiParseResult>> {
  return run(() => api.post<AiParseResult>("/ai/parse", { text: input }).then((r) => r.data), { invalidate: false });
}
