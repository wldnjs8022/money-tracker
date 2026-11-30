import { createContext, use, useCallback, useEffect, useMemo, useState, useSyncExternalStore } from "react";

/**
 * Light / dark / system theme for the SPA: the `dark` or `light` class on <html> (globals.css keys
 * the dark tokens on `.dark`), stored under "theme" in localStorage. index.html sets the class before
 * the first paint with the same rules, so a dark-mode user never sees a white flash.
 */
export type ThemeSetting = "light" | "dark" | "system";

type ThemeContextValue = {
  /** What the user picked */
  theme: ThemeSetting;
  setTheme: (theme: string) => void;
  /** What is on screen: the system's choice when `theme` is "system" */
  resolvedTheme: "light" | "dark";
};

const STORAGE_KEY = "theme";
const DARK_QUERY = "(prefers-color-scheme: dark)";

const ThemeContext = createContext<ThemeContextValue | null>(null);

function readStored(): ThemeSetting {
  try {
    const value = localStorage.getItem(STORAGE_KEY);
    return value === "light" || value === "dark" ? value : "system";
  } catch {
    return "system";
  }
}

function subscribeSystem(onChange: () => void) {
  const media = window.matchMedia(DARK_QUERY);
  media.addEventListener("change", onChange);
  return () => media.removeEventListener("change", onChange);
}

const systemIsDark = () => window.matchMedia(DARK_QUERY).matches;

/** Switches the class without every element animating its colours on the way. */
function applyTheme(resolved: "light" | "dark") {
  const root = document.documentElement;
  const pause = document.createElement("style");
  pause.textContent = "*,*::before,*::after{transition:none!important}";
  document.head.appendChild(pause);
  root.classList.remove("light", "dark");
  root.classList.add(resolved);
  root.style.colorScheme = resolved;
  // Force a style flush before transitions come back.
  void window.getComputedStyle(root).opacity;
  requestAnimationFrame(() => pause.remove());
}

export function ThemeProvider({ children }: { children: React.ReactNode }) {
  const [theme, setThemeState] = useState<ThemeSetting>(readStored);
  const systemDark = useSyncExternalStore(subscribeSystem, systemIsDark);
  const resolvedTheme = theme === "system" ? (systemDark ? "dark" : "light") : theme;

  useEffect(() => applyTheme(resolvedTheme), [resolvedTheme]);

  // Another tab changed it.
  useEffect(() => {
    const onStorage = (event: StorageEvent) => {
      if (event.key === STORAGE_KEY) setThemeState(readStored());
    };
    window.addEventListener("storage", onStorage);
    return () => window.removeEventListener("storage", onStorage);
  }, []);

  const setTheme = useCallback((next: string) => {
    const value: ThemeSetting = next === "light" || next === "dark" ? next : "system";
    setThemeState(value);
    try {
      if (value === "system") localStorage.removeItem(STORAGE_KEY);
      else localStorage.setItem(STORAGE_KEY, value);
    } catch {
      // Not remembered, but still applied for this visit.
    }
  }, []);

  const value = useMemo(() => ({ theme, setTheme, resolvedTheme }), [theme, setTheme, resolvedTheme]);
  return <ThemeContext value={value}>{children}</ThemeContext>;
}

export function useTheme(): ThemeContextValue {
  const value = use(ThemeContext);
  if (!value) throw new Error("useTheme must be used inside <ThemeProvider>");
  return value;
}
