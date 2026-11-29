import { useEffect, useLayoutEffect, useRef, type RefObject } from "react";
import { useLocation } from "react-router";

/**
 * Where a scrolled element was left, and what it showed then: a pane that shows one record (or one
 * list) names it in `data-scroll-key`, so its offset only comes back while it shows the same one.
 */
type Spot = { top: number; key: string | null };

/**
 * Where each page was left while the app stays loaded: per pathname, the spot of every element under
 * <main> that scrolled (the page column, a pane), found again by its child-index path. A full load (a
 * reload, signing in or out) starts empty.
 */
const memory = new Map<string, Map<string, Spot>>();

/** Spots of the page just shown that wait for their content, by path. */
const waiting = new Map<string, Spot>();

/** How long a page that comes back may take to show its content before its old place is dropped. */
const RESTORE_WINDOW_MS = 2000;

/** The user taking over: their own scroll, click or key wins over a position still on its way. */
const TAKEOVER = ["wheel", "touchstart", "pointerdown", "keydown"] as const;

/** Elements just put back (until the user takes over), so a mount-time scrollIntoView leaves them. */
const restoredNow = new Set<Element>();

/**
 * Whether the pane holding `el` was just put back where it was left. A list keeps the selected row in
 * view with scrollIntoView, which would otherwise undo that the moment the page mounts.
 */
export function isScrollRestored(el: Element): boolean {
  for (const pane of restoredNow) if (pane.contains(el)) return true;
  return false;
}

/** "0.1.0": the child indices from `root` down to `el`, or null when `el` isn't under it. */
function pathTo(root: Element, el: Element): string | null {
  const steps: number[] = [];
  for (let node = el; node !== root; ) {
    const parent = node.parentElement;
    if (!parent) return null;
    steps.push(Array.prototype.indexOf.call(parent.children, node));
    node = parent;
  }
  return steps.reverse().join(".");
}

function elementAt(root: Element, path: string): Element | null {
  let node: Element | null = root;
  for (const step of path.split(".")) node = node?.children.item(Number(step)) ?? null;
  return node;
}

const keyOf = (el: Element) => el.getAttribute("data-scroll-key");

/**
 * A page skeleton (data-skeleton: stand-in content before the first load) is the element, holds it or
 * wraps it, so its offsets aren't the page's. A page dimmed while its next data loads (aria-busy) is
 * not one: it shows real content, so scrolling it counts.
 */
const isLoading = (el: Element) => el.closest("[data-skeleton]") !== null || el.querySelector("[data-skeleton]") !== null;

/** Not laid out (display: none: a tab that isn't open, a pane hidden at this width): it can't scroll. */
const isHidden = (el: Element) => el.getClientRects().length === 0;

function spotsOf(pathname: string) {
  let spots = memory.get(pathname);
  if (!spots) memory.set(pathname, (spots = new Map()));
  return spots;
}

/**
 * Puts back each waiting spot whose element is there, shows the same content, has loaded and is
 * shown. One that is still too short goes as far as it can and keeps waiting to grow.
 */
function restore(main: Element) {
  for (const [path, spot] of waiting) {
    const el = elementAt(main, path);
    if (!el || keyOf(el) !== spot.key || isLoading(el) || isHidden(el)) continue;
    const max = el.scrollHeight - el.clientHeight;
    el.scrollTop = Math.min(spot.top, Math.max(0, max));
    restoredNow.add(el);
    if (max >= spot.top) waiting.delete(path);
  }
}

/**
 * The page is leaving, still on screen: every pane it has a spot for is noted where it shows now,
 * scrolled or not (a pane shown later in the visit, a record selected since, content that came back
 * at its top), so the next visit opens exactly as the user last saw it. A pane that is hidden now
 * keeps its spot for a visit that shows it; one that is gone, or never showed its content, loses it;
 * a restore still on its way keeps its spot.
 */
function snapshot(main: Element, pathname: string) {
  const spots = memory.get(pathname);
  if (!spots) return;
  for (const [path] of spots) {
    if (waiting.has(path)) continue;
    const el = elementAt(main, path);
    if (el && isHidden(el)) continue;
    if (el && !isLoading(el)) spots.set(path, { top: el.scrollTop, key: keyOf(el) });
    else spots.delete(path);
  }
}

/**
 * Notes where the page around it was left. Rendered beside the page and keyed with it (by pathname),
 * so leaving unmounts it with the page, and React runs its layout cleanup before the page's DOM goes.
 */
export function ScrollSnapshot({ mainRef, pathname }: { mainRef: RefObject<HTMLElement | null>; pathname: string }) {
  useLayoutEffect(() => {
    const main = mainRef.current;
    return () => {
      if (main) snapshot(main, pathname);
    };
  }, [mainRef, pathname]);
  return null;
}

/**
 * Brings a page back where it was left when it mounts again, the way v2's kept-alive routes did: the
 * page column and every pane in <main> scroll back to their last position on that page. Content that
 * isn't there yet (the page's data was dropped from the cache, so a skeleton shows first) gets its
 * place once it arrives, for a couple of seconds and until the user scrolls, clicks or types. Its own
 * component, so a navigation re-renders only this, not the shell around the page.
 */
export function ScrollMemory({ mainRef }: { mainRef: RefObject<HTMLElement | null> }) {
  const { pathname } = useLocation();
  const page = useRef(pathname);

  useEffect(() => {
    const main = mainRef.current;
    if (!main) return;
    // Scroll events don't bubble, so <main> listens in the capture phase. One that lands after its
    // page has gone (the element is no longer under <main>), comes from a skeleton or hits a spot
    // still waiting to be put back isn't the user's place.
    const onScroll = (event: Event) => {
      const el = event.target;
      if (!(el instanceof Element) || el === main) return;
      const path = pathTo(main, el);
      if (path === null || waiting.has(path) || isLoading(el)) return;
      spotsOf(page.current).set(path, { top: el.scrollTop, key: keyOf(el) });
    };
    // Content arriving (or a pane's key changing) may be what a waiting spot was waiting for.
    const observer = new MutationObserver(() => {
      if (waiting.size > 0) restore(main);
    });
    main.addEventListener("scroll", onScroll, { capture: true, passive: true });
    observer.observe(main, { childList: true, subtree: true, attributes: true, attributeFilter: ["data-scroll-key"] });
    return () => {
      main.removeEventListener("scroll", onScroll, { capture: true });
      observer.disconnect();
    };
  }, [mainRef]);

  // Another page mounted: put it back before paint where its content is already there (cached data
  // renders at once), and wait for the rest. Where the wait ends without a spot coming back, the page
  // keeps what it shows; ScrollSnapshot notes that when the page is left.
  useLayoutEffect(() => {
    page.current = pathname;
    const main = mainRef.current;
    waiting.clear();
    restoredNow.clear();
    for (const [path, spot] of memory.get(pathname) ?? new Map<string, Spot>()) waiting.set(path, spot);
    if (!main || waiting.size === 0) return;
    const stop = () => {
      waiting.clear();
      restoredNow.clear();
      clearTimeout(timer);
      for (const type of TAKEOVER) window.removeEventListener(type, stop, true);
    };
    const timer = setTimeout(stop, RESTORE_WINDOW_MS);
    for (const type of TAKEOVER) window.addEventListener(type, stop, { capture: true, passive: true });
    restore(main);
    return stop;
  }, [mainRef, pathname]);

  return null;
}
