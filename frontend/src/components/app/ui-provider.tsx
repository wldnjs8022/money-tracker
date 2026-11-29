import { createContext, use, useCallback, useEffect, useEffectEvent, useMemo, useState } from "react";
import { useNavigate } from "react-router";
import { fetchMe } from "@/api/auth";
import { isUnauthorized } from "@/api/client";
import { leaveSignedInApp } from "@/app/session";
import { CHORD_ROUTES } from "@/components/app/nav";
import {
  endChord,
  findPageSearch,
  hotkeyName,
  isChordPending,
  isKeyHandled,
  isOverlayOpen,
  shouldIgnoreHotkey,
  startChord,
} from "@/lib/hotkeys";

export type TransactionDraft = {
  type: "income" | "expense" | "transfer";
  amount: number | null;
  date: string;
  walletId: string | null;
  toWalletId: string | null;
  categoryId: string | null;
  memo: string;
  tags: string[];
};

/** A record opened in the full form. The names let an archived wallet still show what it was. */
export type EditableTransaction = TransactionDraft & {
  id: string;
  walletName?: string | null;
  toWalletName?: string | null;
};

type FormState =
  | { open: false }
  | { open: true; mode: "create"; draft?: Partial<TransactionDraft> }
  | { open: true; mode: "edit"; transaction: EditableTransaction };

type UIContextValue = {
  quickEntryOpen: boolean;
  setQuickEntryOpen: (open: boolean) => void;
  paletteOpen: boolean;
  setPaletteOpen: (open: boolean) => void;
  helpOpen: boolean;
  setHelpOpen: (open: boolean) => void;
  form: FormState;
  openNewTransaction: (draft?: Partial<TransactionDraft>) => void;
  openEditTransaction: (transaction: EditableTransaction) => void;
  closeForm: () => void;
};

const UIContext = createContext<UIContextValue | null>(null);

export function useUI() {
  const value = use(UIContext);
  if (!value) throw new Error("useUI must be used inside <UIProvider>");
  return value;
}

// A bare modifier keydown (e.g. Shift) is not a key press of its own and must not end a pending chord.
const MODIFIER_KEYS = new Set(["Shift", "Control", "Alt", "Meta", "CapsLock"]);

// Session check cadence: hourly while the tab stays open, and on coming back at most every 10 minutes.
// The server only re-issues the cookie once it is a day old, so most checks are a single lookup.
const SESSION_CHECK_INTERVAL_MS = 60 * 60 * 1000;
const SESSION_CHECK_MIN_GAP_MS = 10 * 60 * 1000;

export function UIProvider({ children }: { children: React.ReactNode }) {
  const navigate = useNavigate();
  const [quickEntryOpen, setQuickEntryOpen] = useState(false);
  const [paletteOpen, setPaletteOpen] = useState(false);
  const [helpOpen, setHelpOpen] = useState(false);
  const [form, setForm] = useState<FormState>({ open: false });

  const openNewTransaction = useCallback((draft?: Partial<TransactionDraft>) => {
    setQuickEntryOpen(false);
    setPaletteOpen(false);
    setForm({ open: true, mode: "create", draft });
  }, []);
  const openEditTransaction = useCallback((transaction: EditableTransaction) => {
    setForm({ open: true, mode: "edit", transaction });
  }, []);
  const closeForm = useCallback(() => setForm({ open: false }), []);

  // Global shortcuts. ⌘K anywhere (but never on top of another dialog); N, ?, / and "G then D/T/W/C/S"
  // only when nothing is focused for typing and no overlay is open. Page shortcuts (useHotkeys) run
  // first and preventDefault() what they handle, so a handled key is skipped here.
  const onKeyDown = useEffectEvent((event: KeyboardEvent) => {
    if ((event.metaKey || event.ctrlKey) && !event.altKey && !event.shiftKey && hotkeyName(event) === "k") {
      event.preventDefault();
      if (paletteOpen) setPaletteOpen(false);
      else if (!isOverlayOpen()) setPaletteOpen(true);
      return;
    }
    if (isKeyHandled(event) || shouldIgnoreHotkey(event) || MODIFIER_KEYS.has(event.key)) return;
    const key = hotkeyName(event);

    if (isChordPending()) {
      // Whatever comes next ends the chord; only D/T/W/C/S navigate.
      endChord();
      const href = CHORD_ROUTES[key];
      if (href) {
        event.preventDefault();
        void navigate(href);
      }
      return;
    }
    if (key === "g") {
      startChord();
      return;
    }
    if (key === "n") {
      event.preventDefault(); // keep the "n" out of the quick entry input that opens with focus
      setQuickEntryOpen(true);
      return;
    }
    if (event.key === "?") {
      event.preventDefault();
      setHelpOpen(true);
      return;
    }
    if (event.key === "/") {
      event.preventDefault();
      const pageSearch = findPageSearch();
      if (pageSearch) {
        pageSearch.focus();
        if (pageSearch instanceof HTMLInputElement) pageSearch.select();
      } else {
        setPaletteOpen(true);
      }
    }
  });

  useEffect(() => {
    const listener = (event: KeyboardEvent) => onKeyDown(event);
    window.addEventListener("keydown", listener);
    return () => window.removeEventListener("keydown", listener);
  }, []);

  // Keeps the 30-day session sliding for a tab left open: any read re-issues the cookie once it is
  // a day old (docs/api.md), and a page sitting idle makes no requests of its own, so ask now and then.
  useEffect(() => {
    let lastCheck = 0;
    const check = () => {
      if (document.visibilityState !== "visible" || Date.now() - lastCheck < SESSION_CHECK_MIN_GAP_MS) return;
      lastCheck = Date.now();
      fetchMe().catch((error: unknown) => {
        // Signed out elsewhere or expired: leave now rather than on the next failed save.
        if (isUnauthorized(error)) leaveSignedInApp();
        // Offline or server down: a later check tries again.
      });
    };
    check();
    const timer = window.setInterval(check, SESSION_CHECK_INTERVAL_MS);
    document.addEventListener("visibilitychange", check);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", check);
    };
  }, []);

  const value = useMemo(
    () => ({
      quickEntryOpen,
      setQuickEntryOpen,
      paletteOpen,
      setPaletteOpen,
      helpOpen,
      setHelpOpen,
      form,
      openNewTransaction,
      openEditTransaction,
      closeForm,
    }),
    [quickEntryOpen, paletteOpen, helpOpen, form, openNewTransaction, openEditTransaction, closeForm],
  );

  return <UIContext value={value}>{children}</UIContext>;
}
