import { NextResponse } from "next/server";

export const dynamic = "force-dynamic";
export async function GET() {
  return NextResponse.json({
    status: "online",
    app: "VULKANX AGEN",
    version: "Vulkanx Intelligence 1.1",
    timestamp: new Date().toISOString(),
    gatewayConfigured: Boolean(process.env.KYIO_BASE_URL || "https://api.kyio.web.id"),
    sharedStorageConfigured: Boolean(process.env.BLOB_READ_WRITE_TOKEN || (process.env.BLOB_STORE_ID && process.env.VERCEL_OIDC_TOKEN)),
    adminBootstrapConfigured: Boolean(process.env.ADMIN_USERNAME && process.env.ADMIN_PASSWORD_HASH && process.env.SESSION_SECRET)
  });
}
