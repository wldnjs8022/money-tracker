import { useCallback } from "react";
import { logOut, markGuestLeft, readGuestId } from "@/api/auth";
import { signalSessionChange } from "@/lib/session-signal";

/**
 * Signs out, then loads /login as a fresh document, so nothing from the signed-in app (cached
 * queries, amounts and memos included) survives into the next account. `replace` keeps Back from
 * returning to the signed-in page. Other open tabs reload too (they would otherwise keep showing
 * this account). A guest keeps its id in this browser and can come back to it from /login
 * (게스트로 이어서 쓰기), but no other tab or later visit signs it back in on its own.
 */
export function useSignOut() {
  return useCallback(async () => {
    if (readGuestId()) markGuestLeft();
    try {
      await logOut();
    } catch {
      // Offline: the cookie stays, but /login still lets the user sign in as someone else.
    }
    // Once the request has settled, whatever it answered: the server clears the cookie first, so even
    // a failed logout may have signed this browser out. A tab whose cookie still works reloads onto it.
    signalSessionChange();
    window.location.replace("/login");
  }, []);
}
