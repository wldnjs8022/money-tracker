import { useEffect, useState } from "react";
import { useLocation } from "react-router";

/**
 * Screens that keep their selection in state mirror it into the address bar (?id=) without going
 * through the router, so a reload or a copied link opens the same row while a key press never costs
 * a router navigation. These helpers are the one way to do that write.
 */

/** The shortest gap between two writes of one screen's mirror. */
export const MIRROR_DELAY_MS = 250;

/**
 * Sets (or, with null, removes) search params in place, only while the address bar is on `path`,
 * keeping the router's own history state so it doesn't lose track of the entry. Says whether it
 * wrote history (nothing to change, another page, or a throttled write is no write).
 */
export function writeAddressBar(path: string, patch: Record<string, string | null>): boolean {
  try {
    const url = new URL(window.location.href);
    if (url.pathname !== path) return false;
    let changed = false;
    for (const [key, value] of Object.entries(patch)) {
      if (url.searchParams.get(key) === value) continue;
      changed = true;
      if (value === null) url.searchParams.delete(key);
      else url.searchParams.set(key, value);
    }
    if (!changed) return false;
    window.history.replaceState(window.history.state, "", url);
    return true;
  } catch {
    // Browsers throttle history writes (WebKit throws after 100 in 10 s; Chrome drops them). The
    // selection lives in state, so a dropped write only leaves the address bar behind until the next.
    return false;
  }
}

/** One screen's mirror: what to write and when (see useAddressBarMirror). Apart from React, for tests. */
export type Mirror = {
  /** The screen shows `id` on the history entry `entryKey`; nothing is written while `enabled` is false. */
  update(id: string | null, entryKey: string, enabled: boolean): void;
  /** The screen goes: a write still due would land on the next page's entry, so it is dropped. */
  dispose(): void;
};

/**
 * The timing of a mirror. The first write after a quiet spell goes out at once, so a navigation right
 * after a single move (J, then G D) still leaves the entry on that row; further moves within
 * MIRROR_DELAY_MS collapse into one write of the latest row at the end of it, which keeps a held J
 * far under the browsers' history-write limits. A new entry (any router navigation) gets its own
 * write, and one still due for the entry just left is dropped: history already points past it.
 * `write` says whether it wrote history; a no-op doesn't hold back the next write.
 */
export function createMirror(write: (id: string | null) => boolean, clock: () => number = () => performance.now()): Mirror {
  let last = Number.NEGATIVE_INFINITY;
  let timer: ReturnType<typeof setTimeout> | undefined;
  let entry: string | undefined;
  let current: string | null = null;
  let on = false;
  const flush = () => {
    timer = undefined;
    if (on && write(current)) last = clock();
  };
  return {
    update(id, entryKey, enabled) {
      current = id;
      on = enabled;
      if (entry !== entryKey) {
        entry = entryKey;
        clearTimeout(timer);
        timer = undefined;
      }
      if (!enabled || timer !== undefined) return; // a write already due takes the latest id
      const wait = last + MIRROR_DELAY_MS - clock();
      if (wait <= 0) flush();
      else timer = setTimeout(flush, wait);
    },
    dispose() {
      clearTimeout(timer);
      timer = undefined;
    },
  };
}

/**
 * Keeps ?id= on the selected row while the screen at `path` shows (`enabled`), timed by createMirror.
 * Every router navigation writes the router's own URL, which has no id, so each entry gets its write;
 * `version` (the screen's data) writes again after a refetch.
 */
export function useAddressBarMirror(
  path: string,
  id: string | null,
  { enabled = true, version }: { enabled?: boolean; version?: unknown } = {},
) {
  const { key, search } = useLocation();
  const [mirror] = useState(() => createMirror((value) => writeAddressBar(path, { id: value })));
  useEffect(() => {
    mirror.update(id, key, enabled);
  }, [mirror, id, key, enabled, version, search]);
  useEffect(() => () => mirror.dispose(), [mirror]);
}
