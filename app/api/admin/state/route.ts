import { NextResponse } from "next/server";
import { get, put } from "@vercel/blob";
import { getAdminSession } from "@/lib/auth";

export const runtime = "nodejs";
export const maxDuration = 30;
const PATH = "vulkanx-agen/private/admin-state.json";
const blobConfigured = Boolean(
  process.env.BLOB_READ_WRITE_TOKEN ||
  (process.env.BLOB_STORE_ID && process.env.VERCEL_OIDC_TOKEN)
);

export async function GET() {
  if (!await getAdminSession()) return NextResponse.json({ error: "Unauthorized." }, { status: 401 });
  if (!blobConfigured) return NextResponse.json({ enabled: false, state: null, message: "Private Blob belum dikonfigurasi; admin settings hanya berada di browser ini." });
  try {
    const result = await get(PATH, { access: "private", useCache: false });
    if (!result) return NextResponse.json({ enabled: true, state: null });
    const body = await new Response(result.stream).text();
    return NextResponse.json({ enabled: true, state: JSON.parse(body), etag: result.blob.etag });
  } catch (error) {
    return NextResponse.json({ error: error instanceof Error ? error.message.slice(0, 260) : "Blob read failed." }, { status: 502 });
  }
}

export async function PUT(request: Request) {
  if (!await getAdminSession()) return NextResponse.json({ error: "Unauthorized." }, { status: 401 });
  if (!blobConfigured) return NextResponse.json({ error: "Private Blob belum dikonfigurasi." }, { status: 503 });
  try {
    const body = await request.json();
    const serialized = JSON.stringify(body);
    if (serialized.length > 900_000) return NextResponse.json({ error: "Admin state melebihi batas 900 KB." }, { status: 413 });
    const current = await get(PATH, { access: "private", useCache: false });
    const blob = await put(PATH, serialized, {
      access: "private",
      addRandomSuffix: false,
      allowOverwrite: true,
      ...(current ? { ifMatch: current.blob.etag } : {}),
      contentType: "application/json"
    });
    return NextResponse.json({ saved: true, etag: blob.etag });
  } catch (error) {
    return NextResponse.json({ error: error instanceof Error ? error.message.slice(0, 260) : "Blob write failed." }, { status: 409 });
  }
}
