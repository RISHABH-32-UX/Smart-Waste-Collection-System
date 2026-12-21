import { NextRequest, NextResponse } from "next/server";
import { isAuthBypassed } from "./lib/api";

// Optimistic route gate only. The backend JWT authorization remains authoritative.
const ROUTE_ROLES: Record<string, string[]> = {
  "/report": ["CITIZEN"],
  "/worker": ["WORKER"],
  "/supervisor": ["SUPERVISOR"],
  "/admin": ["ADMIN"],
};

const HOME_BY_ROLE: Record<string, string> = {
  CITIZEN: "/report",
  WORKER: "/worker",
  SUPERVISOR: "/supervisor",
  ADMIN: "/admin",
};

export function proxy(request: NextRequest) {
  if (isAuthBypassed()) return NextResponse.next();

  const { pathname } = request.nextUrl;
  const prefix = Object.keys(ROUTE_ROLES).find((route) => pathname === route || pathname.startsWith(`${route}/`));
  const role = request.cookies.get("sw_role")?.value;
  if (pathname === "/profile") {
    if (role) return NextResponse.next();
    const url = request.nextUrl.clone();
    url.pathname = "/login";
    url.searchParams.set("next", pathname);
    return NextResponse.redirect(url);
  }
  if (!prefix) return NextResponse.next();
  if (!role) {
    const url = request.nextUrl.clone();
    url.pathname = "/login";
    url.searchParams.set("next", pathname);
    return NextResponse.redirect(url);
  }
  if (!ROUTE_ROLES[prefix].includes(role)) {
    const url = request.nextUrl.clone();
    url.pathname = HOME_BY_ROLE[role] ?? "/";
    url.search = "";
    return NextResponse.redirect(url);
  }
  return NextResponse.next();
}

export const config = { matcher: ["/report/:path*", "/worker/:path*", "/supervisor/:path*", "/admin/:path*", "/profile"] };
