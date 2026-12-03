import "server-only";
import { SignJWT, jwtVerify } from "jose";
import bcrypt from "bcryptjs";
import { cookies } from "next/headers";

const COOKIE_NAME = "vulkanx_admin";
const TOKEN_TTL = "8h";
function secretKey() {
  const value = process.env.SESSION_SECRET;
  if (!value || value.length < 32) throw new Error("SESSION_SECRET belum diatur atau kurang dari 32 karakter.");
  return new TextEncoder().encode(value);
}

export async function verifyAdminCredentials(username: string, password: string) {
  const expectedUser = process.env.ADMIN_USERNAME;
  const hash = process.env.ADMIN_PASSWORD_HASH;
  if (!expectedUser || !hash || !hash.startsWith("$2")) throw new Error("Admin bootstrap belum dikonfigurasi. Isi ADMIN_USERNAME dan ADMIN_PASSWORD_HASH.");
  if (username !== expectedUser || password.length > 256) return false;
  return bcrypt.compare(password, hash);
}

export async function createAdminSession() {
  const token = await new SignJWT({ role: "admin", version: 1 })
    .setProtectedHeader({ alg: "HS256" })
    .setSubject(process.env.ADMIN_USERNAME || "admin")
    .setIssuedAt()
    .setExpirationTime(TOKEN_TTL)
    .sign(secretKey());
  const store = await cookies();
  store.set(COOKIE_NAME, token, {
    httpOnly: true,
    secure: process.env.NODE_ENV === "production",
    sameSite: "strict",
    path: "/",
    maxAge: 60 * 60 * 8
  });
}

export async function getAdminSession() {
  const store = await cookies();
  const token = store.get(COOKIE_NAME)?.value;
  if (!token) return null;
  try {
    const { payload } = await jwtVerify(token, secretKey());
    if (payload.role !== "admin" || payload.sub !== process.env.ADMIN_USERNAME) return null;
    return { username: payload.sub, expiresAt: payload.exp ?? 0 };
  } catch { return null; }
}

export async function clearAdminSession() {
  const store = await cookies();
  store.set(COOKIE_NAME, "", { httpOnly: true, secure: process.env.NODE_ENV === "production", sameSite: "strict", path: "/", maxAge: 0 });
}
