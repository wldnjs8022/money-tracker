import { QueryClient } from "@tanstack/react-query";
import { toApiError } from "./client";

/**
 * Server state for the whole app. Pages read through it, and every mutation in api/actions.ts
 * invalidates it and waits for the refetch, the way refresh() used to re-render the page.
 */
export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      // A 4xx (signed out, not found, bad input) won't change on its own; a dropped connection may.
      retry: (failureCount, error) => {
        const status = toApiError(error).status;
        return (status === null || status >= 500) && failureCount < 1;
      },
    },
  },
});

/** Refetches everything on screen and marks the rest stale; resolves once the screen has new data. */
export function invalidateAll(): Promise<void> {
  return queryClient.invalidateQueries();
}
