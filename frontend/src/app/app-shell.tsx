import { useQuery } from "@tanstack/react-query";
import { Fragment, Suspense, useEffect, useRef, type RefObject } from "react";
import { Outlet, useLocation } from "react-router";
import { toast } from "sonner";
import { takeFlash } from "@/api/auth";
import { reviewCountQuery, useMe } from "@/api/queries";
import { EntryLayer } from "@/components/app/entry-layer";
import { IconRail, RailBadge } from "@/components/app/icon-rail";
import { TopBar } from "@/components/app/top-bar";
import { UIProvider } from "@/components/app/ui-provider";
import { UserMenu } from "@/components/app/user-menu";
import { Skeleton } from "@/components/ui/skeleton";
import { isSessionSignal } from "@/lib/session-signal";
import { ScrollMemory, ScrollSnapshot } from "./scroll-memory";

/*
 * Dot-grid page → one white window (16px inset and rounded from 1024px up) → top bar + (rail | main).
 * The window never scrolls; see the `[data-slot="app-main"]` rule in globals.css for how pages scroll
 * (a padded column by default, or their own panes when the page root is <FullBleed>).
 *
 * The route's loader (requireSession) has already found a session (and cached the user), so the
 * shell renders at once. Pages load behind their own <Suspense>; the rail badge and the global
 * dialogs appear when their data does and never hold up or take down the shell.
 */
export function AppShell() {
  const mainRef = useRef<HTMLElement>(null);
  return (
    <UIProvider>
      <a
        href="#main-content"
        className="sr-only z-50 rounded-[9px] bg-primary text-sm font-bold text-primary-foreground focus:not-sr-only focus:fixed focus:top-3 focus:left-3 focus:px-3 focus:py-2"
      >
        본문으로 건너뛰기
      </a>
      {/* Positioned, like <main> and every pane that scrolls, so an absolutely positioned descendant
          (the sr-only "확인할 것" in a row) is clipped with them instead of growing the document.
          overflow-clip rather than hidden: a clipped box isn't a scroll container, so not even a
          focus() or scrollIntoView can move the window; only its panes (and the rail) scroll. */}
      <div className="page-grid relative h-dvh overflow-clip lg:p-4">
        <div className="flex h-full flex-col overflow-clip bg-card text-card-foreground lg:rounded-3xl lg:border lg:border-line lg:shadow-window">
          <TopBar />
          <div className="flex min-h-0 flex-1">
            <IconRail
              reviewCountSlot={<ReviewCountBadge />}
              userSlot={
                <Suspense fallback={<Skeleton className="m-1.5 size-8 rounded-full" />}>
                  <CurrentUserMenu />
                </Suspense>
              }
            />
            {/*
             * Not focusable on purpose: a tabIndex here would take focus on every click in the
             * content and stop Space/PageDown/arrows from scrolling the pane under the pointer.
             * The skip link still works: following #main-content moves the Tab starting point here.
             */}
            <main ref={mainRef} id="main-content" data-slot="app-main" className="relative min-h-0 min-w-0 flex-1 overflow-clip">
              <PageOutlet mainRef={mainRef} />
            </main>
          </div>
        </div>
      </div>
      <ScrollMemory mainRef={mainRef} />
      <EntryLayer />
      <FlashToast />
      <FollowOtherTabs />
    </UIProvider>
  );
}

/**
 * The page, keyed by its path with a ScrollSnapshot beside it: leaving the page unmounts both, and
 * the snapshot notes where the page was left while it is still on screen. Its own component, so a
 * navigation re-renders only this, not the shell.
 */
function PageOutlet({ mainRef }: { mainRef: RefObject<HTMLElement | null> }) {
  const { pathname } = useLocation();
  return (
    <Fragment key={pathname}>
      <ScrollSnapshot mainRef={mainRef} pathname={pathname} />
      <Outlet />
    </Fragment>
  );
}

function CurrentUserMenu() {
  const user = useMe();
  return <UserMenu user={user} />;
}

/** Nothing until the count arrives, and nothing if it can't (the page says what's wrong). */
function ReviewCountBadge() {
  const { data: count } = useQuery(reviewCountQuery);
  return count === undefined ? null : <RailBadge count={count} />;
}

/**
 * Another tab signed in or out (src/lib/session-signal.ts): reload, so the session check lands on
 * /login or on the new account instead of this tab carrying on with the old one's screen and data.
 */
function FollowOtherTabs() {
  useEffect(() => {
    const onStorage = (event: StorageEvent) => {
      if (isSessionSignal(event)) window.location.reload();
    };
    window.addEventListener("storage", onStorage);
    return () => window.removeEventListener("storage", onStorage);
  }, []);
  return null;
}

/** Shows a notice the sign-in page left for the first screen after it (e.g. merged guest records). */
function FlashToast() {
  useEffect(() => {
    // Taken once: under StrictMode the effect runs twice and the second finds nothing.
    const message = takeFlash();
    // After the Toaster mounts, so the toast isn't dropped.
    if (message) setTimeout(() => toast.success(message), 0);
  }, []);
  return null;
}
