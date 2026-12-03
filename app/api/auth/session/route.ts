import { NextResponse } from "next/server";
import { getAdminSession } from "@/lib/auth";

export const runtime = "nodejs";
export async function GET() {
  try {
    const session = await getAdminSession();
    return NextResponse.json({ authenticated: Boolean(session), username: session?.username ?? null, expiresAt: session?.expiresAt ?? null });
  } catch {
    return NextResponse.json({ authenticated: false });
  }
}
