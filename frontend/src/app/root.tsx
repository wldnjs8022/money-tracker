import { QueryClientProvider } from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";
import { Outlet, useLocation } from "react-router";
import { queryClient } from "@/api/query-client";
import { Toaster } from "@/components/ui/sonner";
import { TooltipProvider } from "@/components/ui/tooltip";
import { ThemeProvider } from "@/lib/theme";

/** Providers every route shares: server state, theme, tooltips and toasts. */
export function Root() {
  return (
    <QueryClientProvider client={queryClient}>
      <ThemeProvider>
        <TooltipProvider delayDuration={300}>
          <Outlet />
          <Toaster position="bottom-right" closeButton />
          <RouteAnnouncer />
        </TooltipProvider>
      </ThemeProvider>
    </QueryClientProvider>
  );
}

/**
 * Says the new page's name after a client navigation (the title each route sets), the way a full
 * page load would. Search-param changes within a page (a filter, a month) aren't announced.
 */
function RouteAnnouncer() {
  const { pathname } = useLocation();
  const [message, setMessage] = useState("");
  const announced = useRef(pathname);
  useEffect(() => {
    if (announced.current === pathname) return; // the first load, or StrictMode's second run
    announced.current = pathname;
    // After the page's own effect has set document.title.
    const timer = setTimeout(() => setMessage(document.title), 50);
    return () => clearTimeout(timer);
  }, [pathname]);
  return (
    <p aria-live="assertive" aria-atomic="true" className="sr-only">
      {message}
    </p>
  );
}
