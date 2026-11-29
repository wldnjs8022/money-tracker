import { redirect } from "react-router";
import { continueAsGuest, resumableGuestId, setLoginNotice } from "@/api/auth";
import { isUnauthorized, toApiError } from "@/api/client";
import { keys, meQuery } from "@/api/queries";
import { queryClient } from "@/api/query-client";
import type { CurrentUser } from "@/api/types";

/**
 * Loader of the signed-in shell: every page below it can assume a session. Without one, a guest id
 * stored in this browser silently signs that guest back in (the cookie expired, the guest stays),
 * unless the guest left on purpose (게스트 나가기); otherwise the visitor goes to /login. Anything
 * else (the API down) reaches the error screen.
 */
export async function requireSession(): Promise<CurrentUser> {
  try {
    return await queryClient.fetchQuery({ ...meQuery, staleTime: 60_000 });
  } catch (error) {
    if (!isUnauthorized(error)) throw toApiError(error);
  }
  const guestId = resumableGuestId();
  if (guestId) {
    try {
      const { user } = await continueAsGuest(guestId);
      queryClient.setQueryData(keys.me, user);
      return user;
    } catch (error) {
      const failure = toApiError(error);
      // A refused id (bad shape, gone) means a fresh start at /login; a dead server is an error.
      if (failure.status === null || failure.status >= 500) throw failure;
      // Too many requests: /login says so, rather than looking like the guest is simply gone.
      if (failure.status === 429) setLoginNotice(failure.message);
    }
  }
  throw redirect("/login");
}

let leaving = false;

/**
 * The session ended under an open page. A guest id stored in this browser signs that guest back in on
 * a reload (the loader above does it), unless the guest left on purpose in some tab; otherwise
 * /login. Once per page, and at most once a minute across reloads, so a server that keeps refusing
 * can't loop the page.
 */
export function leaveSignedInApp() {
  if (leaving || window.location.pathname === "/login") return;
  leaving = true;
  const KEY = "mt.reauth";
  let recent = true; // without storage, take the safe way out
  try {
    recent = Date.now() - Number(sessionStorage.getItem(KEY) ?? 0) < 60_000;
    sessionStorage.setItem(KEY, String(Date.now()));
  } catch {
    // storage blocked
  }
  window.location.replace(resumableGuestId() && !recent ? window.location.href : "/login");
}
