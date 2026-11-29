import { ArrowClockwiseIcon, WarningCircleIcon } from "@phosphor-icons/react";
import { useQueryClient, type Query } from "@tanstack/react-query";
import { useEffect } from "react";
import { isRouteErrorResponse, useLocation, useRouteError } from "react-router";
import { ApiError, isUnauthorized, UNREACHABLE } from "@/api/client";
import { navItemFor } from "@/components/app/nav";
import { EmptyState, LogoMark } from "@/components/common";
import { Button } from "@/components/ui/button";
import { useDocumentTitle } from "./document-title";
import { leaveSignedInApp } from "./session";

/** What went wrong, in one sentence, for the error screens. */
function describe(error: unknown): { title: string; description: string } {
  if (error instanceof ApiError) {
    // No answer, or an answer without the server's own sentence (the dev proxy when the API is down).
    return error.message === UNREACHABLE
      ? { title: "서버에 닿지 못했어요", description: "연결을 확인하고 다시 해 주세요." }
      : { title: "불러오지 못했어요", description: error.message };
  }
  if (isRouteErrorResponse(error) && error.status === 404) {
    return { title: "없는 페이지예요", description: "주소를 확인해 주세요." };
  }
  return { title: "화면을 그리다 문제가 생겼어요", description: "새로고침하면 대부분 괜찮아져요." };
}

/** A 401 reached the screen: the session is gone, so leave the way session.ts decides. */
function useLeaveOnUnauthorized(error: unknown) {
  const unauthorized = isUnauthorized(error);
  useEffect(() => {
    if (unauthorized) leaveSignedInApp();
  }, [unauthorized]);
  return unauthorized;
}

function RetryButton() {
  return (
    <Button variant="outline" onClick={() => window.location.reload()}>
      <ArrowClockwiseIcon aria-hidden />
      다시 시도
    </Button>
  );
}

/**
 * A failed first load leaves its query in the cache as an error, and TanStack Query won't refetch a
 * query that threw to an error boundary when it mounts again (nothing here resets the boundary), so
 * every later visit would rethrow the same error without asking the server. Once the page is down,
 * drop those queries (no data, nothing watching them) so the next visit loads afresh. One that
 * something else still watches (entry-context, which the entry layer keeps open) can't be dropped,
 * so it is asked again instead, once per error screen. Queries that still hold data after a failed
 * refetch stay as they are: they show it.
 */
function useForgetFailedLoads(error: unknown) {
  const queryClient = useQueryClient();
  useEffect(() => {
    const failedFirstLoad = (query: Query) => query.state.status === "error" && query.state.data === undefined;
    queryClient.removeQueries({ predicate: (query) => failedFirstLoad(query) && query.getObserversCount() === 0 });
    void queryClient.refetchQueries({ predicate: (query) => failedFirstLoad(query) && query.getObserversCount() > 0 });
  }, [queryClient, error]);
}

/** A page failed inside the shell: the rail and top bar stay, the page area says what happened. */
export function PageError() {
  const error = useRouteError();
  const leaving = useLeaveOnUnauthorized(error);
  useForgetFailedLoads(error);
  // The page threw before its own title effect ran, so the tab still had the previous page's name.
  useDocumentTitle(navItemFor(useLocation().pathname)?.label ?? null);
  if (leaving) return <div aria-busy="true" />;
  const { title, description } = describe(error);
  return (
    <div>
      <EmptyState icon={<WarningCircleIcon />} title={title} description={description} action={<RetryButton />} className="py-24" />
    </div>
  );
}

/** The shell itself couldn't load (the API is down on the first visit): a calm page on the dot grid. */
export function RootError() {
  const error = useRouteError();
  const leaving = useLeaveOnUnauthorized(error);
  const { title, description } = describe(error);
  return (
    <main className="page-grid flex min-h-dvh items-center justify-center p-4">
      {!leaving && (
        <div className="w-full max-w-[400px] rounded-3xl border border-line bg-card px-7 py-9 text-card-foreground shadow-window">
          <LogoMark className="size-10 rounded-[10px]" />
          <EmptyState
            icon={<WarningCircleIcon />}
            title={title}
            description={description}
            action={<RetryButton />}
            className="px-0 pt-8 pb-0"
          />
        </div>
      )}
    </main>
  );
}
