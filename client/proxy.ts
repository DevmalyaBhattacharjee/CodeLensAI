import { NextResponse, type NextRequest } from "next/server";
import { loginPath } from "@/lib/auth-navigation";

export function proxy(request: NextRequest) {
  const url = request.nextUrl;
  const api = new URL(process.env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8080", url);
  // For separate hosts only the API can see its HttpOnly session cookie.
  if (api.hostname === url.hostname && !request.cookies.get("CODELENSAI_SESSION")?.value) {
    return NextResponse.redirect(new URL(loginPath(url.pathname + url.search), url));
  }
  const response = NextResponse.next();
  response.headers.set("Cache-Control", "private, no-store");
  return response;
}

export const config = {
  matcher: ["/dashboard/:path*", "/overview/:path*", "/settings/:path*", "/chat/:path*"],
};
