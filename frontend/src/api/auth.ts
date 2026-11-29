import { randomUuid } from "@/lib/uuid";
import { api, getJson, toApiError } from "./client";
import type { AuthResponse, CurrentUser } from "./types";

// ───────────────────────── Requests ─────────────────────────

export function fetchMe(): Promise<CurrentUser> {
  return getJson<CurrentUser>("/auth/me");
}

async function post<T>(url: string, body?: unknown): Promise<T> {
  try {
    const response = await api.post<T>(url, body);
    return response.data;
  } catch (error) {
    throw toApiError(error);
  }
}

/** Signs in as the guest this UUID belongs to, creating it (with default wallets and categories) the first time. */
export function continueAsGuest(guestId: string): Promise<AuthResponse> {
  return post<AuthResponse>("/auth/guest", { guestId });
}

/** The stored guest id goes along, so a guest's records become the new account's. */
export function signUp(input: { name: string; email: string; password: string }): Promise<AuthResponse> {
  return post<AuthResponse>("/auth/signup", { ...input, guestId: readGuestId() ?? undefined });
}

/** The stored guest id goes along, so a guest's records merge into the account. */
export function logIn(input: { email: string; password: string }): Promise<AuthResponse> {
  return post<AuthResponse>("/auth/login", { ...input, guestId: readGuestId() ?? undefined });
}

export async function logOut(): Promise<void> {
  await post<unknown>("/auth/logout");
}

// ───────────────────────── Guest id (localStorage) ─────────────────────────

/**
 * The guest's only key, kept in this browser. The server stores just its hash, so losing it loses the
 * guest's records; signing up or logging in carries them into an account and the id is forgotten.
 */
const GUEST_KEY = "mt.guestId";
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function readGuestId(): string | null {
  try {
    const id = localStorage.getItem(GUEST_KEY);
    return id && UUID.test(id) ? id.toLowerCase() : null;
  } catch {
    return null; // storage blocked (private mode, site data off)
  }
}

/** The stored guest id, or a new one (stored when storage allows). */
export function ensureGuestId(): string {
  const existing = readGuestId();
  if (existing) return existing;
  const id = randomUuid();
  try {
    localStorage.setItem(GUEST_KEY, id);
  } catch {
    // Without storage the guest still works for this session; the cookie carries it.
  }
  return id;
}

export function forgetGuestId() {
  try {
    localStorage.removeItem(GUEST_KEY);
  } catch {
    // nothing stored, nothing to forget
  }
}

/**
 * The guest signed out on purpose (게스트 나가기). Its id stays, so /login can offer it again, but
 * nothing signs it back in by itself until someone signs in from /login. In localStorage, so every
 * open tab and the next visit see it; an expired cookie alone leaves no mark and resumes quietly.
 */
const GUEST_LEFT_KEY = "mt.guestLeft";

export function markGuestLeft() {
  try {
    localStorage.setItem(GUEST_LEFT_KEY, "1");
  } catch {
    // storage blocked: then no guest id is stored either, so nothing resumes anyway
  }
}

export function clearGuestLeft() {
  try {
    localStorage.removeItem(GUEST_LEFT_KEY);
  } catch {
    // nothing stored
  }
}

/** The stored guest id the app may sign back in without asking: none after 게스트 나가기. */
export function resumableGuestId(): string | null {
  try {
    if (localStorage.getItem(GUEST_LEFT_KEY) !== null) return null;
  } catch {
    return null;
  }
  return readGuestId();
}

// ───────────────────────── One-time notices across a full load ─────────────────────────

const FLASH_KEY = "mt.flash";
const LOGIN_NOTICE_KEY = "mt.loginNotice";

function put(key: string, message: string) {
  try {
    sessionStorage.setItem(key, message);
  } catch {
    // best effort
  }
}

function take(key: string): string | null {
  try {
    const message = sessionStorage.getItem(key);
    if (message) sessionStorage.removeItem(key);
    return message;
  } catch {
    return null;
  }
}

/** A toast for the next page: sign-in reloads the app, so it can't show one itself. */
export function setFlash(message: string) {
  put(FLASH_KEY, message);
}

export function takeFlash(): string | null {
  return take(FLASH_KEY);
}

/**
 * Why the app sent this tab to /login instead of resuming the guest (the server's own sentence).
 * /login reads it while rendering and clears it once shown, so a render that never reaches the
 * screen doesn't lose it.
 */
export function setLoginNotice(message: string) {
  put(LOGIN_NOTICE_KEY, message);
}

export function peekLoginNotice(): string | null {
  try {
    return sessionStorage.getItem(LOGIN_NOTICE_KEY);
  } catch {
    return null;
  }
}

export function clearLoginNotice() {
  take(LOGIN_NOTICE_KEY);
}
