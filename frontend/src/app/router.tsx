import { createBrowserRouter, redirect } from "react-router";
import { canonicalPath } from "@/lib/paths";
import { AppShell } from "./app-shell";
import { Root } from "./root";
import { PageError, RootError } from "./route-error";
import { requireSession } from "./session";

/*
 * One spelling per page: another case or trailing slashes (/Wallets/, from a bookmark or a hand-typed
 * URL) become the canonical path in place before the router reads it, since the screens compare their
 * path exactly (?id=, ?new=1 and the address-bar mirror all go by it). Search and hash stay. In-app
 * links always use the canonical path, so the first load is the only way another spelling gets in.
 */
{
  const { pathname, search, hash } = window.location;
  const canonical = canonicalPath(pathname);
  if (canonical !== pathname) window.history.replaceState(window.history.state, "", `${canonical}${search}${hash}`);
}

/**
 * /login is public. Everything else sits in the signed-in shell, whose loader finds the session (or a
 * stored guest) before anything renders. Unknown paths go home. Each page is its own chunk, loaded
 * on the way to it, so the charts only download for the pages that draw them.
 */
export const router = createBrowserRouter([
  {
    element: <Root />,
    errorElement: <RootError />,
    // Shown while the first page's chunk (and the session check) load: just the dot-grid frame.
    hydrateFallbackElement: <div className="page-grid min-h-dvh" />,
    children: [
      { path: "/login", lazy: async () => ({ Component: (await import("@/routes/login")).LoginRoute }) },
      {
        id: "app",
        loader: requireSession,
        // The session is checked once per load; pages refetch their own data, and a 401 from any of
        // them sends the user back through /login (see route-error.tsx).
        shouldRevalidate: () => false,
        element: <AppShell />,
        errorElement: <RootError />,
        hydrateFallbackElement: <div className="page-grid h-dvh" />,
        children: [
          {
            index: true,
            lazy: async () => ({ Component: (await import("@/routes/home")).HomeRoute }),
            errorElement: <PageError />,
          },
          {
            path: "transactions",
            lazy: async () => ({ Component: (await import("@/routes/transactions")).TransactionsRoute }),
            errorElement: <PageError />,
          },
          {
            path: "wallets",
            lazy: async () => ({ Component: (await import("@/routes/wallets")).WalletsRoute }),
            errorElement: <PageError />,
          },
          {
            path: "categories",
            lazy: async () => ({ Component: (await import("@/routes/categories")).CategoriesRoute }),
            errorElement: <PageError />,
          },
          {
            path: "stats",
            lazy: async () => ({ Component: (await import("@/routes/stats")).StatsRoute }),
            errorElement: <PageError />,
          },
        ],
      },
      { path: "*", loader: () => redirect("/") },
    ],
  },
]);
