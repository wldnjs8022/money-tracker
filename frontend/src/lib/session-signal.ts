/**
 * Sign-in and sign-out reach other open tabs through localStorage: the tab that signs in or out
 * writes the time under one key, and every other tab of the signed-in app gets a `storage` event
 * for it and reloads (its session check then lands on /login or on the new account). Without it, a
 * tab that never sees a 401 would keep showing the previous account, or carry on with its cached data
 * under someone else's cookie. The writing tab gets no event of its own, so this can't loop.
 */
export const SESSION_SIGNAL_KEY = "mt.session";

export function signalSessionChange(storage?: Pick<Storage, "setItem">, now: number = Date.now()) {
  try {
    // Inside the try: with site data blocked, even reading `localStorage` throws.
    (storage ?? localStorage).setItem(SESSION_SIGNAL_KEY, String(now));
  } catch {
    // Storage blocked: other tabs find out on their next request (a 401).
  }
}

/** Whether a `storage` event is another tab signing in or out. */
export function isSessionSignal(event: Pick<StorageEvent, "key" | "newValue">): boolean {
  return event.key === SESSION_SIGNAL_KEY && event.newValue !== null;
}
