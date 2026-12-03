import { NextResponse } from "next/server";
import { createAdminSession, verifyAdminCredentials } from "@/lib/auth";
import { rateLimit, requestIp } from "@/lib/rate-limit";
import { notifyAdminLoginAttempt } from "@/lib/admin-alert";

export const runtime = "nodejs";

export async function POST(request: Request) {
  const ip = requestIp(request);
  const gate = rateLimit(`admin-login:${ip}`, 5, 10 * 60_000);
  if (!gate.allowed) return NextResponse.json({ error: "Terlalu banyak percobaan. Coba lagi setelah 10 menit." }, { status: 429 });
  try {
    const body = await request.json() as { username?: unknown; password?: unknown };
    if (typeof body.username !== "string" || typeof body.password !== "string" || body.username.length > 80 || body.password.length > 256) {
      return NextResponse.json({ error: "Username atau password tidak valid." }, { status: 400 });
    }
    const valid = await verifyAdminCredentials(body.username, body.password);
    if (body.username === process.env.ADMIN_USERNAME) {
      await notifyAdminLoginAttempt({ username: body.username, success: valid, ip });
    }
    if (!valid) return NextResponse.json({ error: "Kredensial tidak cocok." }, { status: 401 });
    await createAdminSession();
    return NextResponse.json({ authenticated: true, username: process.env.ADMIN_USERNAME });
  } catch (error) {
    return NextResponse.json({ error: error instanceof Error ? error.message.slice(0, 260) : "Login gagal." }, { status: 503 });
  }
}
