const API_URL = process.env.NEXT_PUBLIC_API_URL ?? "http://localhost:8080/api/v1";

export type Role = "CITIZEN" | "WORKER" | "SUPERVISOR" | "ADMIN";
export type Session = { accessToken: string; role: Role; userId: string };

// Mirrors the user's single role into a cookie so middleware.ts can gate
// role-specific routes before a page renders. Not a security token.
const ROLE_COOKIE = "sw_role";

export const ROLE_HOME: Record<Role, string> = {
  CITIZEN: "/report",
  WORKER: "/worker",
  SUPERVISOR: "/supervisor",
  ADMIN: "/admin",
};

/**
 * Checks whether frontend authentication bypass is enabled for development/testing.
 * Reads NEXT_PUBLIC_BYPASS_AUTH (or BYPASS_AUTH as fallback).
 * Defaults safely to false (authentication enabled) if missing or invalid.
 */
export function isAuthBypassed(): boolean {
  const flag = process.env.NEXT_PUBLIC_BYPASS_AUTH ?? "false";
  return flag?.trim().toLowerCase() === "true";
}

export function getAccessToken() { return typeof window === "undefined" ? null : sessionStorage.getItem("accessToken"); }

export function getSession(): Session | null {
  if (typeof window === "undefined") return null;
  const raw = sessionStorage.getItem("smartWasteSession");
  return raw ? JSON.parse(raw) as Session : null;
}

export function setSession(session: Session) {
  sessionStorage.setItem("smartWasteSession", JSON.stringify(session));
  sessionStorage.setItem("accessToken", session.accessToken);
  document.cookie = `${ROLE_COOKIE}=${session.role}; path=/; samesite=lax`;
  window.dispatchEvent(new Event("smart-waste-session"));
}

export function clearSession() {
  sessionStorage.removeItem("smartWasteSession");
  sessionStorage.removeItem("accessToken");
  document.cookie = `${ROLE_COOKIE}=; path=/; max-age=0`;
  window.dispatchEvent(new Event("smart-waste-session"));
}

function fallbackErrorMessage(status: number) {
  if (status === 400) return "Please check the report details and try again.";
  if (status === 401) return "Your session has expired. Please sign in and try again.";
  if (status === 403) return "You do not have permission to perform this action.";
  if (status === 404) return "The requested item could not be found.";
  if (status === 409) return "This item changed before your request could be completed. Please refresh and try again.";
  if (status >= 500) return "The server could not process your request. Please try again.";
  return "The request could not be completed. Please try again.";
}

async function responseErrorMessage(response: Response) {
  const body = await response.text();
  try {
    const parsed: unknown = JSON.parse(body);
    if (typeof parsed === "object" && parsed !== null && "message" in parsed && typeof parsed.message === "string" && parsed.message.trim()) {
      return parsed.message;
    }
  } catch {
    // Non-JSON errors use the safe status-specific fallback below.
  }
  return fallbackErrorMessage(response.status);
}

export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const token = getAccessToken() ?? getSession()?.accessToken;
  const response = await fetch(`${API_URL}${path}`, {
    ...init,
    headers: { ...(init.body instanceof FormData ? {} : { "Content-Type": "application/json" }), ...(token ? { Authorization: `Bearer ${token}` } : {}), ...init.headers },
  });
  if (!response.ok) throw new Error(await responseErrorMessage(response));
  return response.status === 204 ? (undefined as T) : response.json() as Promise<T>;
}

// Images are protected resources, so a normal <img> URL cannot be used: it
// cannot attach the JWT authorization header. Fetch the image as a Blob first
// and render the returned object URL instead.
export async function authorizedBlob(path: string): Promise<Blob> {
  const token = getAccessToken() ?? getSession()?.accessToken;
  const response = await fetch(`${API_URL}${path}`, {
    headers: token ? { Authorization: `Bearer ${token}` } : {},
  });
  if (!response.ok) throw new Error(await responseErrorMessage(response));
  return response.blob();
}
