import { type NextRequest, NextResponse } from "next/server";
import { buildCsp } from "@/config/securityHeaders";

const apiUrl = process.env.NEXT_PUBLIC_API_URL ?? "";
// WebSocket de tempo real (ver useRealtimeSocket.ts) vai direto pro backend, nunca pelo proxy
// same-origin de `/api` — precisa da própria entrada no connect-src.
const wsUrl = process.env.NEXT_PUBLIC_WS_URL ?? "";

export function proxy(request: NextRequest) {
  const nonce = Buffer.from(crypto.randomUUID()).toString("base64");
  const csp = buildCsp({
    nonce,
    apiUrl,
    wsUrl,
    isDev: process.env.NODE_ENV !== "production",
  });

  const requestHeaders = new Headers(request.headers);
  requestHeaders.set("x-nonce", nonce);
  requestHeaders.set("Content-Security-Policy", csp);

  const response = NextResponse.next({
    request: { headers: requestHeaders },
  });
  response.headers.set("Content-Security-Policy", csp);

  return response;
}

export const config = {
  matcher: ["/((?!api|_next/static|_next/image|favicon.ico|icon.png|ocr).*)"],
};
