import axios from "axios";

/**
 * The one Axios instance for the Spring Boot API (docs/api.md). Same origin: Vite proxies /api in
 * development, so the HttpOnly session cookie rides along. Every request carries
 * X-Requested-With, which the server requires on writes (its CSRF guard).
 */
export const api = axios.create({
  baseURL: "/api",
  withCredentials: true,
  headers: { "X-Requested-With": "XMLHttpRequest" },
  // AI parsing can take several seconds; everything else answers in milliseconds.
  timeout: 60_000,
});

export const UNREACHABLE = "서버에 닿지 못했어요. 연결을 확인하고 다시 해 주세요.";

let onUnauthorized: (() => void) | null = null;

/**
 * What to do when the session is gone under an open page (it expired, or was signed out elsewhere).
 * /auth/* requests are left out: they are how the app finds that out in the first place.
 */
export function setUnauthorizedHandler(handler: () => void) {
  onUnauthorized = handler;
}

api.interceptors.response.use(undefined, (error: unknown) => {
  if (axios.isAxiosError(error) && error.response?.status === 401 && !error.config?.url?.startsWith("/auth/")) {
    onUnauthorized?.();
  }
  return Promise.reject(error);
});

/** A failed request: the server's own sentence when it sent one, else UNREACHABLE. */
export class ApiError extends Error {
  /** HTTP status, or null when no answer came (offline, server down, timeout). */
  readonly status: number | null;

  constructor(message: string, status: number | null) {
    super(message);
    this.name = "ApiError";
    this.status = status;
  }
}

export function toApiError(error: unknown): ApiError {
  if (error instanceof ApiError) return error;
  if (axios.isAxiosError(error)) {
    const status = error.response?.status ?? null;
    const data: unknown = error.response?.data;
    const text =
      data && typeof data === "object" && "error" in data && typeof data.error === "string" && data.error.trim()
        ? data.error
        : null;
    // The dev proxy answers 502/504 without a body when the API isn't running.
    return new ApiError(text ?? UNREACHABLE, status);
  }
  return new ApiError(UNREACHABLE, null);
}

/** The sentence to show for a failed request. */
export function errorMessage(error: unknown): string {
  return toApiError(error).message;
}

export function isUnauthorized(error: unknown): boolean {
  return toApiError(error).status === 401;
}

/** GET that resolves to the body or throws an ApiError. */
export async function getJson<T>(url: string, params?: Record<string, string | number | boolean | undefined>): Promise<T> {
  try {
    const response = await api.get<T>(url, { params: params && dropEmpty(params) });
    return response.data;
  } catch (error) {
    throw toApiError(error);
  }
}

/** Leaves undefined and "" out of the query string, so defaults stay out of the URL. */
function dropEmpty(params: Record<string, string | number | boolean | undefined>) {
  return Object.fromEntries(Object.entries(params).filter(([, v]) => v !== undefined && v !== ""));
}
